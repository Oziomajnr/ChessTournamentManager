package com.chunkymonkey.chess.tournament.following

import java.util.Locale

internal object TournamentLinks {
    const val HOST = "chess-tournament-manager-cea30.web.app"
    private val code = Regex("[A-Za-z0-9]{8}")
    private const val prefix = "https://$HOST/t/"

    fun fromLink(value: String): String? =
        if (value.startsWith(prefix)) value.removePrefix(prefix).takeIf(code::matches) else null

    fun fromInput(value: String): String? = value.trim().let { it.takeIf(code::matches) ?: fromLink(it) }
}

internal data class PublishedPlayer(
    val id: Long,
    val name: String,
    val rating: Int,
    val fideId: String,
    val withdrawn: Boolean,
    val points: Double,
    val breaks: List<Double>
)

internal enum class Result(val label: String, val white: String? = null, val black: String? = null) {
    WHITE_WINS("1–0", "1", "0"),
    BLACK_WINS("0–1", "0", "1"),
    DRAW("½–½", "½", "½"),
    FORFEIT_WHITE("F 1–0", "1", "0"),
    FORFEIT_BLACK("F 0–1", "0", "1"),
    BYE("BYE"),
    PENDING("Pending")
}

internal data class Game(
    val round: Int,
    val board: Int,
    val white: Long,
    val black: Long?,
    val result: Result
) {
    fun involves(id: Long?) = id != null && (white == id || black == id)
}

internal data class PublishedEvent(
    val name: String,
    val type: String,
    val timeControl: String,
    val round: Int,
    val total: Int,
    val status: String,
    val published: Long,
    val tieBreaks: List<String>,
    val players: List<PublishedPlayer>,
    val games: List<Game>
) {
    // The publisher has already ranked these players, including any tied scores.
    val ranks = players.mapIndexed { index, player -> player.id to index + 1 }.toMap()
    val rounds = games.sortedWith(compareByDescending<Game> { it.round }.thenBy { it.board })
        .groupBy { it.round }

    fun player(id: Long?) = ranks[id]?.let { players[it - 1] }
    fun currentGame(id: Long?) = rounds[round]?.find { it.involves(id) }

    // Only store played cells. A large Swiss has many more empty cells than results.
    private val cells = buildMap<Pair<Long, Long>, String> {
        fun append(row: Long, column: Long, score: String) {
            val key = row to column
            put(key, get(key)?.let { "$it $score" } ?: score)
        }
        for (g in games.sortedBy { it.round }) {
            val black = g.black ?: continue
            g.result.white?.let { append(g.white, black, it) }
            g.result.black?.let { append(black, g.white, it) }
        }
    }

    fun cell(row: Int, column: Int): String = if (row == column) "X"
        else cells[players[row].id to players[column].id].orEmpty()
}

internal fun Double.display(): String =
    if (this % 1 == 0.0) toLong().toString() else String.format(Locale.ROOT, "%.1f", this)

internal fun tieBreakHeaders(config: String): List<String> {
    val names = mapOf(
        "BUCHHOLZ" to "BH", "BUCHHOLZ_CUT1" to "BC1", "MEDIAN_BUCHHOLZ" to "MBH",
        "SONNEBORN_BERGER" to "SB", "DIRECT_ENCOUNTER" to "DE", "WINS" to "W",
        "BLACK_WINS" to "BW", "KOYA" to "KY"
    )
    return config.ifBlank { "BUCHHOLZ" }.split(',', limit = 5).take(4).map {
        val key = it.trim()
        names[key] ?: key
    }
}
