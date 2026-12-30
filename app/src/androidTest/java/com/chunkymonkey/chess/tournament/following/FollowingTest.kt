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
import androidx.lifecycle.SavedStateHandle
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

    private fun event(type: String = "SWISS") = PublicReader.decode(JSONObject("""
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
    """))

    private fun waitFor(text: String) {
        ui.waitUntil(8000) { ui.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty() }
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
        ui.onNodeWithContentDescription("Create Tournament").assertExists()
        for (code in listOf("ABcd3456", "GHjk7892", "ABcd3456")) {
            send("t/$code")
            ui.waitUntil(5000) { model.viewer?.code == code }
            ui.onNodeWithContentDescription("Back to Following").assertExists()
            ui.onNodeWithContentDescription("Create Tournament").assertDoesNotExist()
        }
        ui.onNodeWithContentDescription("Back to Following").performClick()
        waitFor("Open tournament")
        send("privacy.html")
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
