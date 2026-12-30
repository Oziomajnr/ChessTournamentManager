package com.chunkymonkey.chess.tournament.following

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.core.util.AtomicFile
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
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

internal class FollowingModel(
    app: Application,
    private val saved: SavedStateHandle,
    private val store: FollowingStore,
    private val read: (String) -> ReadResult
) : AndroidViewModel(app) {
    constructor(app: Application, saved: SavedStateHandle) : this(
        app, saved, FollowingStore(app.noBackupFilesDir.resolve("following")), PublicReader::fetch
    )

    // Writes outlive a finishing activity. The next model queues its initial read
    // behind any pending write, including a follow immediately followed by exit.
    private companion object {
        val writes = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        val disk = Mutex()
    }

    private var refreshJob: Job? = null
    var bookmarks by mutableStateOf(emptyList<Bookmark>())
        private set
    var viewer by mutableStateOf<Viewer?>(null)
        private set
    var selected by mutableStateOf<Long?>(null)
        private set
    var storageError by mutableStateOf(false)
        private set
    var tab by mutableIntStateOf(saved.get<Int>("tab") ?: 0)
        private set
    var overOrganizer by mutableStateOf(saved.get<Boolean>("overOrganizer") ?: false)
        private set
    var invalid by mutableStateOf(false)
        private set

    init {
        viewModelScope.launch {
            disk.withLock { bookmarks = withContext(Dispatchers.IO) { store.list() } }
        }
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
        selected = saved["player-$code"]
        viewer = Viewer(code)
    }

    fun close() {
        refreshJob?.cancel()
        saved.remove<String>("event")
        viewer = null
        selected = null
    }

    fun refresh() {
        val initial = viewer ?: return
        val code = initial.code
        refreshJob?.cancel()
        viewer = initial.copy(busy = true, error = null)
        refreshJob = viewModelScope.launch {
            if (initial.event == null) {
                disk.withLock {
                    val follow = bookmarks.find { it.code == code }
                    selected = follow?.selected ?: selected
                    if (follow != null) {
                        val cached = withContext(Dispatchers.IO) { store.read(code) }
                        viewer = Viewer(code, cached, cached = cached != null)
                    }
                }
            }
            val result = withContext(Dispatchers.IO) {
                try { read(code) } catch (_: Exception) { ReadResult.Unavailable }
            }
            val old = viewer?.event
            val following = bookmarks.find { it.code == code }
            viewer = when (result) {
                is ReadResult.Loaded -> {
                    if (result.event.player(selected) == null) {
                        selected = null
                        saved.remove<Long>("player-$code")
                    }
                    if (following != null) save(code, result.event)
                    Viewer(code, result.event, busy = false)
                }
                ReadResult.Missing -> {
                    if (following != null) persist(code) { store.save(following, null) }
                    Viewer(code, busy = false, error = "Tournament not found. Check the link or code.")
                }
                ReadResult.Invalid -> Viewer(code, old, false, old != null, "Invalid published tournament.")
                ReadResult.Unavailable -> Viewer(code, old, false, old != null, "Couldn’t refresh. Check your connection.")
            }
        }
    }

    fun choose(id: Long?) {
        val current = viewer ?: return
        selected = id
        saved["player-${current.code}"] = id
        if (bookmarks.any { it.code == current.code }) current.event?.let { save(current.code, it) }
    }

    fun follow() {
        val current = viewer ?: return
        current.event?.let { save(current.code, it) }
    }

    fun unfollow(code: String) {
        bookmarks = bookmarks.filterNot { it.code == code }
        saved.remove<Long>("player-$code")
        if (viewer?.code == code) selected = null
        persist(code) { store.remove(code) }
    }

    private fun save(code: String, event: PublishedEvent) {
        val item = Bookmark(code, event.name, selected)
        bookmarks = (bookmarks.filterNot { it.code == code } + item).sortedBy { it.name }
        persist(code) { store.save(item, event) }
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
