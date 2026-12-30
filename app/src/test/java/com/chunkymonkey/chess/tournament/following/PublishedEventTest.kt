package com.chunkymonkey.chess.tournament.following

import org.junit.Assert.*
import org.junit.Test

class PublishedEventTest {
    private val a = PublishedPlayer(90, "Lee", 1300, "101", false, 2.5, listOf(2.5))
    private val b = a.copy(id = 7, rating = 2100, fideId = "102")
    private val c = a.copy(id = 42, name = "Sam", withdrawn = true)
    private val event = PublishedEvent(
        "Open", "Swiss", "10+5", 4, 5, "IN PROGRESS", 0, listOf("BH"), listOf(a, b, c),
        listOf(
            Game(4, 2, 42, null, Result.BYE),
            Game(4, 1, 7, 90, Result.PENDING),
            Game(3, 1, 90, 7, Result.FORFEIT_BLACK),
            Game(1, 1, 90, 7, Result.FORFEIT_WHITE),
            Game(2, 1, 7, 90, Result.DRAW)
        )
    )

    @Test fun tiesDuplicateNamesAndReversedBoardsFollowPublishedIds() {
        assertEquals(1, event.ranks[a.id])
        assertEquals(2, event.ranks[b.id])
        assertEquals(b, event.player(7))
        assertEquals(1, event.currentGame(90)?.board)
        assertEquals(Result.BYE, event.currentGame(42)?.result)
        assertNull(event.currentGame(null))
        assertEquals(listOf(1, 2), event.rounds.getValue(4).map { it.board })
        assertEquals("1 ½ 0", event.cell(0, 1))
        assertEquals("0 ½ 1", event.cell(1, 0))
        assertEquals("X", event.cell(2, 2))
        assertEquals("", event.cell(2, 1))
        assertEquals("", event.cell(0, 2))
    }

    @Test fun correctionsReplaceGamesAndReindexInBothDirections() {
        val first = event.copy(type = "Round Robin", games = listOf(Game(1, 1, 7, 90, Result.WHITE_WINS)))
        val fixed = first.copy(players = listOf(c, b, a), games = listOf(Game(1, 1, 7, 90, Result.BLACK_WINS)))
        assertEquals("1", first.cell(1, 0))
        assertEquals("0", fixed.cell(1, 2))
        assertEquals("1", fixed.cell(2, 1))
        assertEquals("", fixed.cell(1, 0))
        assertEquals(3, fixed.ranks[a.id])
        assertNull(fixed.currentGame(90))
    }

    @Test fun sparseLargeTournamentKeepsLastColumnAndConfiguredBreaks() {
        val many = event.copy(players = List(10_000) { a.copy(id = it.toLong()) },
            games = listOf(Game(1, 1, 9999, 0, Result.WHITE_WINS)))
        assertEquals("0", many.cell(0, 9999))
        assertEquals("1", many.cell(9999, 0))
        assertEquals("X", many.cell(9999, 9999))
        assertEquals(listOf("BH"), tieBreakHeaders(""))
        assertEquals(listOf("W", "BC1", "KY", "SB"),
            tieBreakHeaders("WINS, BUCHHOLZ_CUT1,KOYA,SONNEBORN_BERGER,BLACK_WINS"))
        assertEquals("2.5", a.points.display())
        assertEquals("3.25", 3.25.display())
        assertEquals("4.75", 4.75.display())
        assertEquals("10", 10.0.display())
    }

    @Test fun onlyExactPublicLinksAndManualCodesAreAccepted() {
        val host = TournamentLinks.HOST
        val code = "Afg3Ab9Z"
        val url = "https://$host/t/$code"
        assertEquals(code, TournamentLinks.fromLink(url))
        assertEquals(code, TournamentLinks.fromInput(" $url "))
        assertEquals(code, TournamentLinks.fromInput(code))
        assertNull(TournamentLinks.fromLink(code))
        for (value in listOf(
            "", "ab12", "abcdefgh9", "http://$host/t/$code", "https://$host.evil/t/$code",
            "https://evil@$host/t/$code", "https://$host@evil/t/$code", "https://$host/privacy.html",
            "https://$host/t/%2F$code", "https://$host/other/$code", "$url/other", "$url?key=1", "$url#fragment"
        )) assertNull(TournamentLinks.fromInput(value))
    }
}
