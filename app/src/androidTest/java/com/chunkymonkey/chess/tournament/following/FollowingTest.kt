package com.chunkymonkey.chess.tournament.following

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.setContent
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.launch
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.SavedStateHandle
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.cancel
import androidx.lifecycle.ViewModelProvider
import com.chunkymonkey.chess.tournament.ChessTournamentApp
import com.chunkymonkey.chess.tournament.MainActivity
import com.chunkymonkey.chess.tournament.ui.theme.ChessTournamentTheme
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.util.UUID
import java.util.concurrent.atomic.AtomicReference

class FollowingTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()
    private val app by lazy { ui.activity.application as ChessTournamentApp }

    private fun event(type: String = "SWISS") = PublicReader.decode(fields(type))

    private fun fields(type: String = "SWISS") = JSONObject("""
        {
          "writeKey":{"stringValue":"never-cache-this"},
          "name":{"stringValue":"Winter Open"},
          "type":{"stringValue":"$type"},
          "timeControl":{"stringValue":"15+10"},
          "status":{"stringValue":"IN_PROGRESS"},
          "totalRounds":{"integerValue":"7"},
          "currentRound":{"integerValue":"1"},
          "tiebreakConfig":{"stringValue":"WINS,KOYA,BLACK_WINS,MEDIAN_BUCHHOLZ,BUCHHOLZ"},
          "updatedAt":{"integerValue":"1700000000000"},
          "players":{"arrayValue":{"values":[
            {"mapValue":{"fields":{"id":{"integerValue":"31"},"name":{"stringValue":"Alex"},
              "rating":{"integerValue":"1400"},"score":{"doubleValue":0.5},"tiebreak":{"doubleValue":1.0},
              "private":{"stringValue":"never-cache-this"}}}},
            {"mapValue":{"fields":{"id":{"integerValue":"12"},"name":{"stringValue":"Alex"},
              "rating":{"integerValue":"2000"},"fideId":{"stringValue":"1234"},"score":{"doubleValue":0.5}}}},
            {"mapValue":{"fields":{"id":{"integerValue":"19"},"name":{"stringValue":"Jo"},
              "status":{"stringValue":"WITHDRAWN"}}}}
          ]}},
          "pairings":{"arrayValue":{"values":[
            {"mapValue":{"fields":{"roundNumber":{"integerValue":"1"},"board":{"integerValue":"2"},
              "whitePlayerId":{"integerValue":"19"},"blackPlayerId":{"nullValue":null},"result":{"stringValue":"BYE"}}}},
            {"mapValue":{"fields":{"roundNumber":{"integerValue":"1"},"board":{"integerValue":"1"},
              "whitePlayerId":{"integerValue":"31"},"blackPlayerId":{"integerValue":"12"},"result":{"stringValue":"DRAW"}}}}
          ]}}
        }
    """)

    private fun waitFor(text: String) {
        ui.waitUntil(8000) { ui.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun response(status: Int, fields: JSONObject = fields()): ReadResult {
        val connection = object : HttpURLConnection(URL("https://example.invalid")) {
            var closed = false
            override fun connect() = Unit
            override fun usingProxy() = false
            override fun disconnect() { closed = true }
            override fun getResponseCode() = status
            override fun getInputStream() = JSONObject().put("fields", fields).toString().byteInputStream()
        }
        val result = PublicReader.read(connection)
        assertTrue(connection.closed)
        assertFalse(connection.instanceFollowRedirects)
        assertFalse(connection.useCaches)
        assertEquals("GET", connection.requestMethod)
        return result
    }

    @Test fun malformedRefreshPreservesLastGoodCopyAndMissingClearsItUntilRecovery() {
        val root = app.cacheDir.resolve(UUID.randomUUID().toString())
        val store = FollowingStore(root)
        val malformed = fields().apply {
            for (key in listOf("players", "pairings")) {
                getJSONObject(key).getJSONObject("arrayValue").put("values", "wrong type")
            }
        }
        val empty = fields().apply {
            for (key in listOf("players", "pairings")) {
                getJSONObject(key).getJSONObject("arrayValue").remove("values")
            }
        }
        val result = AtomicReference(response(200))
        val model = FollowingModel(app, SavedStateHandle(), store) { result.get() }
        ui.runOnUiThread {
            ui.activity.setContent {
                ChessTournamentTheme {
                    val current = model.viewer
                    if (current == null) FollowingScreen(model) else PlayerScreen(model, current)
                }
            }
        }
        ui.onNode(hasSetTextAction()).performTextInput("Test2345")
        ui.onNodeWithText("Open tournament").performClick()
        waitFor("Winter Open")
        ui.onNodeWithText("Follow").performClick()
        ui.onNodeWithText("Choose my name").performClick()
        ui.onNodeWithText("#3  Jo").performClick()
        waitFor("Round 1 · Bye")
        ui.onNodeWithText("Change player").performClick()
        ui.onNodeWithText("Just watching").performClick()
        ui.runOnIdle { assertNull(model.selected) }

        result.set(response(200, malformed))
        ui.activityRule.scenario.moveToState(Lifecycle.State.STARTED)
        ui.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        waitFor("Invalid published")
        waitFor("Saved copy")
        result.set(response(503))
        ui.onNodeWithContentDescription("Back to Following").performClick()
        ui.onNodeWithText("Winter Open").performClick()
        waitFor("Couldn’t refresh")
        waitFor("Winter Open")
        assertEquals(event(), store.read("Test2345"))

        result.set(response(404))
        ui.onNodeWithText("Retry").performClick()
        waitFor("Tournament not found")
        ui.onNodeWithText("Winter Open").assertDoesNotExist()
        result.set(response(503))
        ui.onNodeWithContentDescription("Back to Following").performClick()
        ui.onNodeWithText("Winter Open").performClick()
        waitFor("Couldn’t refresh")
        ui.onNodeWithText("Winter Open").assertDoesNotExist()
        assertNull(store.read("Test2345"))
        result.set(response(200, empty))
        ui.onNodeWithText("Retry").performClick()
        waitFor("No players yet")
        ui.onNodeWithText("Rounds").performClick()
        waitFor("No rounds yet")
        ui.onNodeWithText("Unfollow").performClick()
        ui.waitUntil(5000) { root.listFiles().orEmpty().isEmpty() }
        root.delete()
    }

    @Test fun pendingChangesSurviveViewModelTeardownAndImmediateReopen() {
        val root = app.cacheDir.resolve(UUID.randomUUID().toString())
        val code = "Exit3456"
        val snapshot = event()
        fun launch(result: ReadResult) = FollowingModel(app, SavedStateHandle(), FollowingStore(root)) { result }
            .apply { open(code); refresh() }
        val first = ui.runOnIdle { launch(ReadResult.Loaded(snapshot)) }
        ui.waitUntil(5000) { first.viewer?.busy == false }
        val second = ui.runOnIdle {
            first.follow()
            first.choose(12)
            first.viewModelScope.cancel()
            launch(ReadResult.Unavailable)
        }
        ui.waitUntil(5000) { second.viewer?.busy == false }
        assertEquals(snapshot, second.viewer?.event)
        assertEquals(12L, second.selected)
        val last = ui.runOnIdle {
            second.choose(31)
            second.unfollow(code)
            second.viewModelScope.cancel()
            launch(ReadResult.Unavailable)
        }
        ui.waitUntil(5000) { last.viewer?.busy == false }
        assertTrue(last.bookmarks.isEmpty())
        assertNull(last.viewer?.event)
        root.delete()
    }

    @Test fun largeTableCanScrollToTheLastIndexedOpponent() {
        val first = event()
        val large = first.copy(players = List(3000) { first.players.first().copy(id = it.toLong()) },
            games = listOf(Game(1, 1, 2999, 0, Result.DRAW)))
        lateinit var last: () -> Unit
        ui.runOnUiThread {
            ui.activity.setContent {
                val scroll = rememberScrollState()
                val scope = rememberCoroutineScope()
                last = { scope.launch { scroll.scrollTo(scroll.maxValue) } }
                TableRow(large, 0, null, true, scroll)
            }
        }
        waitFor("X")
        ui.runOnIdle { last() }
        waitFor("½")
        ui.onNodeWithText("½").assertIsDisplayed()
    }

    @Test fun publicFormatAndCachePreserveOnlyDisplayFields() {
        for (type in listOf("ROUND_ROBIN", "SWISS")) {
            val e = event(type)
            assertEquals(if (type == "SWISS") "Swiss" else "Round Robin", e.type)
            assertEquals(listOf("W", "KY", "BW", "MBH"), e.tieBreaks)
            assertEquals("1234", e.players[1].fideId)
            assertTrue(e.players.last().withdrawn)
            assertEquals("½", e.cell(0, 1))
            assertEquals(Result.BYE, e.currentGame(19)?.result)
            val text = e.encode()
            assertFalse(text.contains("never-cache-this"))
            assertFalse(text.contains("writeKey"))
            assertEquals(e, decodeCache(text))
        }
    }

    @Test fun followReopenOfflineCorrectAndUnfollowWithoutOrganizerWrites() {
        val root = app.cacheDir.resolve(UUID.randomUUID().toString())
        val store = FollowingStore(root)
        val db = app.database
        fun managed() = runBlocking {
            db.playerDao().getAllPlayersOnce() to db.tournamentDao().getAllTournamentsOnce()
        }
        val before = managed()
        val code = "Test2345"
        val snapshot = event()
        val result = AtomicReference<ReadResult>(ReadResult.Loaded(snapshot))
        val model = FollowingModel(app, SavedStateHandle(), store) { result.get() }
        ui.runOnUiThread {
            model.open(code)
            ui.activity.setContent {
                ChessTournamentTheme {
                    val current = model.viewer
                    if (current == null) FollowingScreen(model) else PlayerScreen(model, current)
                }
            }
        }
        waitFor("Winter Open")
        ui.onNodeWithText("Follow").performClick()
        ui.onNodeWithText("Choose my name").performClick()
        ui.onNodeWithText("#2  Alex").performClick()
        waitFor("Board 1 · Black vs Alex")
        ui.onNodeWithText("View pairing ›").performClick()
        waitFor("½–½")
        ui.onNodeWithContentDescription("Back to Following").performClick()
        ui.waitUntil(5000) { store.list().singleOrNull()?.selected == 12L }
        assertEquals(snapshot, store.read(code))
        result.set(ReadResult.Unavailable)
        ui.onNodeWithText("Winter Open").performClick()
        waitFor("Saved copy")
        waitFor("Retry")
        waitFor("Board 1 · Black vs Alex")
        result.set(ReadResult.Loaded(snapshot.copy(name = "Corrected", players = snapshot.players.reversed())))
        ui.onNodeWithText("Retry").performClick()
        waitFor("Corrected")
        ui.onNodeWithText("Cross-table").performClick()
        waitFor("X")
        ui.onNodeWithText("Unfollow").performClick()
        ui.onNodeWithContentDescription("Back to Following").performClick()
        waitFor("Tap Follow")
        ui.waitUntil(5000) { store.list().isEmpty() }
        assertNull(store.read(code))
        assertEquals(before, managed())
        root.delete()
    }

    @Test fun subsequentLinksOpenOnlyTheViewerAndBackGoesToFollowing() {
        val model = ViewModelProvider(ui.activity)[FollowingModel::class.java]
        fun send(path: String) {
            ui.runOnUiThread {
                ui.activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://${TournamentLinks.HOST}/$path"),
                    ui.activity, MainActivity::class.java))
            }
        }
        ui.onNodeWithText("Tournaments").performClick()
        ui.onNodeWithContentDescription("Create Tournament").performClick()
        waitFor("Tournament Name")
        ui.onNodeWithText("Tournament Name").performTextInput("Draft Open")
        send("privacy.html")
        send("t/bad")
        ui.waitForIdle()
        ui.onNodeWithText("Draft Open").assertExists()
        assertEquals(1, model.tab)
        for (code in listOf("ABcd3456", "GHjk7892", "ABcd3456")) {
            send("t/$code")
            ui.waitUntil(5000) { model.viewer?.code == code }
            ui.onNodeWithContentDescription("Back to Following").assertExists()
            ui.onNodeWithContentDescription("Create Tournament").assertDoesNotExist()
        }
        ui.onNodeWithContentDescription("Back to Following").performClick()
        waitFor("Open tournament")
        ui.onNode(hasSetTextAction()).performTextInput("bad")
        ui.onNodeWithText("Open tournament").performClick()
        waitFor("Enter a valid")
        assertNull(model.viewer)
        ui.onNodeWithText("Players").performClick()
        ui.onNodeWithContentDescription("Add Player").assertExists()
    }
}

class ColdLinkTest {
    @Test fun launchFromAValidatedPublicUrlStartsReadOnly() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val link = Intent(Intent.ACTION_VIEW, Uri.parse("https://${TournamentLinks.HOST}/t/Code9876"),
            instrumentation.targetContext, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            .putExtra("android-support-nav:controller:deepLinkIds", intArrayOf(1, 2))
        val activity = instrumentation.startActivitySync(link) as MainActivity
        instrumentation.runOnMainSync {
            try {
                val model = ViewModelProvider(activity)[FollowingModel::class.java]
                assertEquals(2, model.tab)
                assertEquals("Code9876", model.viewer?.code)
                assertNull(activity.intent.extras)
                assertNull(activity.intent.data)
            } finally {
                activity.finish()
            }
        }
        instrumentation.waitForIdleSync()
    }
}
