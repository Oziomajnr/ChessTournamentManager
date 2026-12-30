package com.chunkymonkey.chess.tournament.following

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.util.AtomicFile
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.chunkymonkey.chess.tournament.ChessTournamentApp
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal data class Bookmark(val code: String, val name: String, val selected: Long?)
internal data class Viewer(
    val code: String,
    val event: PublishedEvent? = null,
    val busy: Boolean = true,
    val cached: Boolean = false,
    val error: String? = null
)

// Keep the index and snapshot in one atomic file per follow. Listing reads only the header.
internal open class FollowingStore(private val directory: File) {
    private fun file(code: String): AtomicFile {
        require(TournamentLinks.fromInput(code) == code)
        return AtomicFile(directory.resolve(code))
    }

    fun contains(code: String) = file(code).baseFile.exists()

    fun list(): List<Bookmark> = directory.listFiles().orEmpty().mapNotNull { path ->
        runCatching {
            DataInputStream(file(path.name).openRead()).use {
                Bookmark(path.name, it.readUTF(), it.readUTF().toLongOrNull())
            }
        }.getOrNull()
    }.sortedBy { it.name }

    fun read(code: String): PublishedEvent? = runCatching {
        DataInputStream(file(code).openRead()).use {
            it.readUTF()
            it.readUTF()
            decodeCache(it.bufferedReader().readText())
        }
    }.getOrNull()

    open fun save(bookmark: Bookmark, event: PublishedEvent?) {
        val target = file(bookmark.code)
        val stream = target.startWrite()
        try {
            val out = DataOutputStream(stream)
            out.writeUTF(bookmark.name.take(1024))
            out.writeUTF(bookmark.selected?.toString().orEmpty())
            if (event != null) out.write(event.encode().toByteArray())
            target.finishWrite(stream)
        } catch (e: Exception) {
            target.failWrite(stream)
            throw e
        }
    }

    fun remove(code: String) {
        val target = file(code)
        target.delete()
        check(!target.baseFile.exists())
    }
}

// One application-owned library for all activities. Only the screen, in-flight read
// and transient spectator choice belong to the individual viewer.
internal class FollowingLibrary(private val store: FollowingStore) {
    private companion object {
        val writes = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val disk = Mutex()
    }

    var bookmarks by mutableStateOf(emptyList<Bookmark>())
        private set
    var storageError by mutableStateOf(false)
        private set

    init {
        writes.launch {
            disk.withLock { bookmarks = withContext(Dispatchers.IO) { store.list() } }
        }
    }

    fun find(code: String) = bookmarks.find { it.code == code }

    suspend fun cached(code: String): PublishedEvent? = disk.withLock {
        if (find(code) == null) null else withContext(Dispatchers.IO) { store.read(code) }
    }

    // A late response in a second task must not undo a newer refresh or follow.
    private var serial = 0L
    private val applied = mutableMapOf<String, Long>()
    fun nextRequest() = ++serial

    fun refresh(code: String, request: Long, event: PublishedEvent?) {
        val current = find(code) ?: return
        if (request < (applied[code] ?: 0L)) return
        applied[code] = request
        val item = current.copy(
            name = event?.name ?: current.name,
            selected = current.selected?.takeIf { event == null || event.player(it) != null }
        )
        update(item) { store.save(item, event) }
    }

    fun follow(code: String, event: PublishedEvent, selected: Long?) {
        if (find(code) != null) return
        applied[code] = nextRequest()
        val item = Bookmark(code, event.name, selected)
        update(item) { store.save(item, event) }
    }

    fun choose(code: String, id: Long?, event: PublishedEvent) {
        val current = find(code) ?: return
        val item = current.copy(selected = id)
        update(item) {
            // A choice in a stale viewer should not overwrite a newer publication.
            val latest = if (store.contains(code)) store.read(code) else event
            store.save(item, latest)
        }
    }

    fun unfollow(code: String) {
        applied.remove(code)
        bookmarks = bookmarks.filterNot { it.code == code }
        persist(code) { store.remove(code) }
    }

    private fun update(item: Bookmark, change: () -> Unit) {
        bookmarks = (bookmarks.filterNot { it.code == item.code } + item).sortedBy { it.name }
        persist(item.code, change)
    }

    private val pending = mutableMapOf<String, Any>()
    private val failed = mutableSetOf<String>()

    private fun persist(code: String, change: () -> Unit) {
        val token = Any()
        pending[code] = token
        writes.launch {
            disk.withLock {
                val success = withContext(Dispatchers.IO) { runCatching(change).isSuccess }
                if (success) {
                    failed.remove(code)
                } else {
                    val original = withContext(Dispatchers.IO) { store.list().find { it.code == code } }
                    // Roll back only this bookmark, and only if no newer edit supersedes it.
                    if (pending[code] === token) {
                        bookmarks = (bookmarks.filterNot { it.code == code } + listOfNotNull(original))
                            .sortedBy { it.name }
                        failed.add(code)
                    }
                }
                if (pending[code] === token) pending.remove(code)
                storageError = failed.isNotEmpty()
            }
        }
    }
}

internal class FollowingModel(
    app: Application,
    private val saved: SavedStateHandle,
    private val library: FollowingLibrary,
    private val read: (String) -> ReadResult
) : AndroidViewModel(app) {
    constructor(app: Application, saved: SavedStateHandle) : this(
        app, saved, (app as ChessTournamentApp).followingLibrary, PublicReader::fetch
    )

    val bookmarks get() = library.bookmarks
    val storageError get() = library.storageError
    private var guest by mutableStateOf<Long?>(null)
    val selected: Long?
        get() {
            val item = viewer?.let { library.find(it.code) }
            return if (item == null) guest else item.selected
        }

    private var refreshJob: Job? = null
    var viewer by mutableStateOf<Viewer?>(null)
        private set
    var tab by mutableIntStateOf(saved.get<Int>("tab") ?: 0)
        private set
    var overOrganizer by mutableStateOf(saved.get<Boolean>("overOrganizer") ?: false)
        private set
    var invalid by mutableStateOf(false)
        private set

    init {
        saved.get<String>("event")?.let { open(it) }
    }

    fun clearInvalid() { invalid = false }

    fun selectTab(index: Int) {
        tab = index
        saved["tab"] = index
        invalid = false
    }

    var request by mutableIntStateOf(0)
        private set

    fun openLink(code: String) {
        // Keep the organizer destination, including unsaved Compose state, mounted.
        overOrganizer = tab != 2
        saved["overOrganizer"] = overOrganizer
        open(code)
    }

    fun returnToOrganizer() {
        close()
        overOrganizer = false
        saved["overOrganizer"] = false
        invalid = false
    }

    fun openInput(text: String) {
        val code = TournamentLinks.fromInput(text)
        if (code == null) invalid = true else open(code)
    }

    fun open(code: String) {
        require(TournamentLinks.fromInput(code) == code)
        close()
        if (!overOrganizer) selectTab(2) else invalid = false
        request++
        saved["event"] = code
        viewer = Viewer(code)
    }

    fun close() {
        refreshJob?.cancel()
        saved.remove<String>("event")
        viewer = null
        guest = null
    }

    fun refresh() {
        val initial = viewer ?: return
        val code = initial.code
        refreshJob?.cancel()
        viewer = initial.copy(busy = true, error = null)
        val ticket = library.nextRequest()
        refreshJob = viewModelScope.launch {
            if (initial.event == null) {
                val cached = library.cached(code)
                viewer = Viewer(code, cached, cached = cached != null)
            }
            val result = withContext(Dispatchers.IO) {
                try { read(code) } catch (_: Exception) { ReadResult.Unavailable }
            }
            val old = viewer?.event
            viewer = when (result) {
                is ReadResult.Loaded -> {
                    if (result.event.player(guest) == null) guest = null
                    library.refresh(code, ticket, result.event)
                    Viewer(code, result.event, busy = false)
                }
                ReadResult.Missing -> {
                    library.refresh(code, ticket, null)
                    Viewer(code, busy = false, error = "Tournament not found. Check the link or code.")
                }
                ReadResult.Invalid -> Viewer(code, old, false, old != null, "Invalid published tournament.")
                ReadResult.Unavailable -> Viewer(code, old, false, old != null, "Couldn’t refresh. Check your connection.")
            }
        }
    }

    fun choose(id: Long?) {
        val current = viewer ?: return
        val event = current.event ?: return
        if (library.find(current.code) == null) guest = id
        else library.choose(current.code, id, event)
    }

    fun follow() {
        val current = viewer ?: return
        val event = current.event ?: return
        library.follow(current.code, event, guest)
        guest = null
    }

    fun unfollow(code: String) {
        if (viewer?.code == code) guest = null
        library.unfollow(code)
    }
}
