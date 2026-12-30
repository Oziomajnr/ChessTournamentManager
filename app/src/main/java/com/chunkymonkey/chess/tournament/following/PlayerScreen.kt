package com.chunkymonkey.chess.tournament.following

import android.content.ActivityNotFoundException
import android.content.Intent
import androidx.core.net.toUri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

@Composable
internal fun LinkedTournament(model: FollowingModel) {
    Dialog(
        onDismissRequest = { if (model.viewer == null) model.returnToOrganizer() else model.close() },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        Surface(Modifier.fillMaxSize()) {
            val view = model.viewer
            if (view != null) PlayerScreen(model, view) else {
                Column(Modifier.safeDrawingPadding()) {
                    TextButton(onClick = model::returnToOrganizer) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, null)
                        Text("Return to organizer")
                    }
                    FollowingScreen(model)
                }
            }
        }
    }
}

@Composable
internal fun FollowingScreen(model: FollowingModel) {
    var input by rememberSaveable { mutableStateOf("") }
    LazyColumn(
        Modifier.fillMaxSize().imePadding(), contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text("Follow a tournament", style = MaterialTheme.typography.headlineSmall)
            Text("View published results without an account.", style = MaterialTheme.typography.bodyMedium)
        }
        item {
            OutlinedTextField(
                value = input, onValueChange = { input = it; model.clearInvalid() },
                label = { Text("Tournament link or code") }, singleLine = true,
                modifier = Modifier.fillMaxWidth(), isError = model.invalid,
                supportingText = { Text(if (model.invalid) "Enter a valid tournament link or 8-character code."
                    else "Use the link or code from the organizer.") }
            )
            Button(
                onClick = { model.openInput(input) },
                modifier = Modifier.fillMaxWidth(), enabled = input.isNotBlank()
            ) { Text("Open tournament") }
        }
        item {
            Text("Following", style = MaterialTheme.typography.titleLarge)
            if (model.storageError) Text("Couldn’t save changes on this device.", color = MaterialTheme.colorScheme.error)
            if (model.bookmarks.isEmpty()) Text("Tap Follow in a tournament to save it here.")
        }
        items(model.bookmarks, key = { it.code }) { bookmark ->
            OutlinedCard(onClick = { model.open(bookmark.code) }) {
                Row(Modifier.padding(16.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(bookmark.name, fontWeight = FontWeight.Bold)
                        Text(bookmark.code, style = MaterialTheme.typography.bodySmall)
                    }
                    TextButton(onClick = { model.unfollow(bookmark.code) }) { Text("Unfollow") }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PlayerScreen(model: FollowingModel, view: Viewer) {
    BackHandler { model.close() }
    LifecycleResumeEffect(model.request) {
        model.refresh()
        onPauseOrDispose { }
    }
    val followed = model.bookmarks.any { it.code == view.code }
    Scaffold(topBar = {
        TopAppBar(
            title = { Text("Following", style = MaterialTheme.typography.titleMedium) },
            navigationIcon = {
                IconButton(onClick = model::close) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back to Following") }
            },
            actions = {
                IconButton(onClick = model::refresh, enabled = !view.busy) {
                    Icon(Icons.Default.Refresh, "Refresh")
                }
                if (followed) TextButton(onClick = { model.unfollow(view.code) }) { Text("Unfollow") }
                else Button(onClick = model::follow, enabled = view.event != null) { Text("Follow") }
                Spacer(Modifier.width(8.dp))
            }
        )
    }) { padding ->
        Column(Modifier.padding(padding)) {
            if (view.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (model.storageError) Text("Couldn’t save changes on this device.", Modifier.padding(12.dp))
            view.error?.let {
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(it, Modifier.weight(1f), color = MaterialTheme.colorScheme.error)
                    TextButton(onClick = model::refresh) { Text("Retry") }
                }
            }
            if (view.event != null) key(view.code) {
                EventContent(view.event, model.selected, model::choose, view.cached)
            } else if (view.busy) Text("Loading tournament…", Modifier.padding(16.dp))
        }
    }
}

@Composable
internal fun EventContent(event: PublishedEvent, selected: Long?, choose: (Long?) -> Unit, cached: Boolean) {
    var picking by rememberSaveable { mutableStateOf(false) }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val list = rememberLazyListState()
    val standings = rememberScrollState()
    val cross = rememberScrollState()
    var collapsed by remember { mutableStateOf(emptySet<Int>()) }
    var jump by remember { mutableStateOf<Int?>(null) }
    val player = event.player(selected)
    val game = event.currentGame(selected)
    if (picking) PlayerPicker(event, { picking = false }) { choose(it); picking = false }

    val scope = rememberCoroutineScope()
    LaunchedEffect(tab, jump) {
        // Header, tabs, then one round header and its visible boards per round.
        val target = jump
        if (tab == 1 && target != null && game != null) {
            val previous = event.rounds.entries.takeWhile { it.key != game.round }
            val index = 3 + previous.sumOf { 1 + if (it.key in collapsed) 0 else it.value.size } +
                event.rounds.getValue(game.round).indexOf(game)
            list.scrollToItem(index)
            jump = null
        }
    }
    LazyColumn(Modifier.fillMaxSize(), state = list) {
        item {
            EventHeader(event, cached)
            if (event.players.isNotEmpty()) {
                Row(Modifier.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(player?.name ?: "Just watching", Modifier.weight(1f), fontWeight = FontWeight.Medium)
                    TextButton(onClick = { picking = true }) {
                        Text(if (player == null) "Choose my name" else "Change player")
                    }
                }
            }
            if (player != null) {
                Surface(
                    modifier = Modifier.padding(horizontal = 12.dp).fillMaxWidth()
                        .clickable(enabled = game != null) {
                            collapsed = collapsed - event.round
                            tab = 1
                            jump = game?.board
                        },
                    shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.tertiaryContainer
                ) {
                    Column(Modifier.padding(14.dp)) {
                        val summary = when {
                            game == null -> "No pairing for this round"
                            game.black == null -> "Round ${game.round} · Bye"
                            else -> {
                                val white = game.white == selected
                                val other = event.player(if (white) game.black else game.white)
                                "Board ${game.board} · ${if (white) "White" else "Black"} vs ${other?.name}"
                            }
                        }
                        Text(summary, fontWeight = FontWeight.Bold)
                        Text("Rank ${event.ranks[selected]} of ${event.players.size} · ${player.points.display()} pts")
                        if (game != null) Text("View pairing ›", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }
        item {
            TabRow(selectedTabIndex = tab) {
                listOf("Standings", "Rounds", "Cross-table").forEachIndexed { index, label ->
                    Tab(selected = tab == index, onClick = { tab = index; scope.launch { list.scrollToItem(0) } }, text = { Text(label) })
                }
            }
        }
        if (tab == 1) {
            if (event.rounds.isEmpty()) item { Text("No rounds yet", Modifier.padding(16.dp)) }
            event.rounds.forEach { (round, games) ->
                val hidden = round in collapsed
                item {
                    Surface(color = MaterialTheme.colorScheme.surfaceVariant, onClick = {
                        collapsed = if (hidden) collapsed - round else collapsed + round
                    }) {
                        Text("Round $round  ${if (hidden) "▸" else "▾"}",
                            Modifier.fillMaxWidth().padding(14.dp), fontWeight = FontWeight.Bold)
                    }
                }
                if (!hidden) items(games) { pairing -> BoardRow(event, pairing, selected) }
            }
        } else if (event.players.isEmpty()) {
            item { Text("No players yet", Modifier.padding(16.dp)) }
        } else {
            val scroll = if (tab == 0) standings else cross
            item { TableRow(event, -1, selected, tab == 2, scroll) }
            itemsIndexed(event.players) { i, _ -> TableRow(event, i, selected, tab == 2, scroll) }
        }
    }
}

@Composable
private fun EventHeader(event: PublishedEvent, cached: Boolean) {
    val context = LocalContext.current
    var noBrowser by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.primary).padding(16.dp)) {
        CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onPrimary) {
            Text(event.name, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Text(listOf(event.type, event.timeControl, "Round ${event.round} / ${event.total}", event.status)
                .filter { it.isNotBlank() }.joinToString("  ·  "), style = MaterialTheme.typography.bodyMedium)
            Row(verticalAlignment = Alignment.CenterVertically) {
                val date = if (event.published > 0) DateFormat.getDateTimeInstance(
                    DateFormat.MEDIUM, DateFormat.SHORT
                ).format(Date(event.published)) else "time unknown"
                Text("Published $date", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                TextButton(onClick = {
                    try {
                        context.startActivity(Intent(Intent.ACTION_VIEW,
                            "https://${TournamentLinks.HOST}/privacy.html".toUri()))
                    } catch (_: ActivityNotFoundException) { noBrowser = true }
                }) { Text("Privacy", color = MaterialTheme.colorScheme.onPrimary) }
            }
            if (noBrowser) Text("No browser available.")
            if (cached) Text("Saved copy · Offline results may be out of date", fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun PlayerPicker(event: PublishedEvent, dismiss: () -> Unit, choose: (Long?) -> Unit) {
    var query by remember { mutableStateOf("") }
    AlertDialog(onDismissRequest = dismiss, title = { Text("Choose my name") },
        text = {
            Column {
                OutlinedTextField(query, { query = it }, label = { Text("Search players") }, singleLine = true)
                LazyColumn(Modifier.heightIn(max = 340.dp)) {
                    items(event.players.filter { it.name.contains(query, ignoreCase = true) }) { p ->
                        Column(Modifier.fillMaxWidth().clickable { choose(p.id) }.padding(vertical = 12.dp)) {
                            Text("#${event.ranks[p.id]}  ${p.name}", fontWeight = FontWeight.Bold)
                            Text(listOfNotNull(p.rating.takeIf { it > 0 }?.let { "Rtg $it" },
                                p.fideId.takeIf { it.isNotBlank() }?.let { "FIDE $it" },
                                "${p.points.display()} pts").joinToString(" · "))
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { choose(null) }) { Text("Just watching") } },
        dismissButton = { TextButton(onClick = dismiss) { Text("Cancel") } }
    )
}
