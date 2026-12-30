package com.chunkymonkey.chess.tournament.following

import com.chunkymonkey.chess.tournament.web.FirebaseConfig
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

internal sealed interface ReadResult {
    data class Loaded(val event: PublishedEvent) : ReadResult
    object Missing : ReadResult
    object Invalid : ReadResult
    object Unavailable : ReadResult
}

internal object PublicReader {
    private val fields = listOf(
        "name", "type", "timeControl", "currentRound", "totalRounds", "status",
        "updatedAt", "tiebreakConfig", "players", "pairings"
    )

    fun fetch(code: String): ReadResult {
        require(TournamentLinks.fromInput(code) == code)
        if (!FirebaseConfig.isConfigured || "${FirebaseConfig.projectId}.web.app" != TournamentLinks.HOST) {
            return ReadResult.Unavailable
        }
        // Public documents also have a writeKey. Exclude it at the server.
        val mask = fields.joinToString("") { "&mask.fieldPaths=$it" }
        val url = FirebaseConfig.firestoreUrl("tournaments/$code") + mask
        return read(URL(url).openConnection() as HttpURLConnection)
    }

    internal fun read(connection: HttpURLConnection): ReadResult {
        return try {
            connection.instanceFollowRedirects = false
            connection.useCaches = false
            connection.connectTimeout = 10_000
            connection.readTimeout = 15_000
            when (connection.responseCode) {
                404 -> ReadResult.Missing
                200 -> {
                    val text = connection.inputStream.bufferedReader().use { it.readText() }
                    runCatching { ReadResult.Loaded(decode(JSONObject(text).getJSONObject("fields"))) }
                        .getOrDefault(ReadResult.Invalid)
                }
                else -> ReadResult.Unavailable
            }
        } finally {
            connection.disconnect()
        }
    }

    private fun JSONObject.string(key: String): String =
        if (has(key)) getJSONObject(key).get("stringValue") as String else ""

    private fun JSONObject.integer(key: String): Long =
        getJSONObject(key).get("integerValue").toString().toLong()

    private fun JSONObject.intIn(key: String, range: IntRange): Int =
        integer(key).also { require(it in range.first.toLong()..range.last.toLong()) }.toInt()

    private fun JSONObject.number(key: String): Double {
        val value = getJSONObject(key)
        val number = if (value.has("doubleValue")) (value.get("doubleValue") as Number).toDouble()
            else integer(key).toDouble()
        require(number.isFinite() && number >= 0)
        return number
    }

    private fun <T> JSONObject.rows(key: String, parse: (JSONObject) -> T): List<T> {
        // Firestore omits values for an empty array.
        val array = getJSONObject(key).getJSONObject("arrayValue")
        if (!array.has("values")) return emptyList()
        val rows = array.getJSONArray("values")
        return List(rows.length()) { parse(rows.getJSONObject(it).getJSONObject("mapValue").getJSONObject("fields")) }
    }

    fun decode(doc: JSONObject): PublishedEvent {
        val total = doc.intIn("totalRounds", 1..Int.MAX_VALUE)
        val round = doc.intIn("currentRound", 0..total)
        val headers = tieBreakHeaders(doc.string("tiebreakConfig"))
        val players = doc.rows("players") { p ->
            val status = p.string("status")
            require(status in setOf("ACTIVE", "WITHDRAWN", "LATE_ENTRY"))
            PublishedPlayer(
                p.integer("id").also { require(it > 0) },
                p.string("name").also { require(it.isNotBlank()) },
                p.intIn("rating", 0..Int.MAX_VALUE), p.string("fideId"),
                status == "WITHDRAWN", p.number("score").also { require(it <= round) },
                List(headers.size) { p.number(if (it == 0) "tiebreak" else "tiebreak${it + 1}") }
            )
        }
        val ids = players.map { it.id }.toSet()
        require(ids.size == players.size)
        val boards = mutableSetOf<Pair<Int, Int>>()
        val assignments = mutableSetOf<Pair<Int, Long>>()
        val games = doc.rows("pairings") { g ->
            val result = Result.valueOf(g.string("result"))
            val white = g.integer("whitePlayerId")
            val black = if (result == Result.BYE) {
                require(!g.has("blackPlayerId") || g.getJSONObject("blackPlayerId").has("nullValue"))
                null
            } else g.integer("blackPlayerId")
            val number = g.intIn("roundNumber", 1..round)
            val board = g.intIn("board", 1..players.size)
            require(boards.add(number to board))
            require(white in ids && assignments.add(number to white))
            require(black == null || (black in ids && assignments.add(number to black)))
            Game(number, board, white, black, result)
        }
        val status = doc.string("status")
        require(status in setOf("CREATED", "IN_PROGRESS", "COMPLETED"))
        return PublishedEvent(
            doc.string("name").also { require(it.isNotBlank()) },
            when (doc.string("type")) {
                "SWISS" -> "Swiss"
                "ROUND_ROBIN" -> "Round Robin"
                else -> error("Unknown format")
            },
            doc.string("timeControl"), round, total, status.replace('_', ' '),
            if (doc.has("updatedAt")) doc.integer("updatedAt").also { require(it > 0) } else 0L,
            headers, players, games
        )
    }
}

// A compact, versioned copy of the display model. No Firestore document, keys or arbitrary fields.
internal fun PublishedEvent.encode(): String = JSONObject().apply {
    put("v", 1)
    put("name", name)
    put("type", type)
    put("time", timeControl)
    put("round", round)
    put("total", total)
    put("status", status)
    put("published", published)
    put("headers", JSONArray(tieBreaks))
    put("players", JSONArray().apply {
        for (p in players) put(JSONArray().put(p.id).put(p.name).put(p.rating).put(p.fideId)
            .put(p.withdrawn).put(p.points).put(JSONArray(p.breaks)))
    })
    put("games", JSONArray().apply {
        for (g in games) put(JSONArray().put(g.round).put(g.board).put(g.white)
            .put(g.black ?: JSONObject.NULL).put(g.result.name))
    })
}.toString()

private fun <T> JSONArray.valuesOf(read: JSONArray.(Int) -> T) = List(length()) { read(it) }

internal fun decodeCache(text: String): PublishedEvent = with(JSONObject(text)) {
    require(getInt("v") == 1)
    PublishedEvent(
        getString("name"), getString("type"), getString("time"), getInt("round"), getInt("total"),
        getString("status"), getLong("published"), getJSONArray("headers").valuesOf { getString(it) },
        getJSONArray("players").valuesOf {
            val p = getJSONArray(it)
            PublishedPlayer(p.getLong(0), p.getString(1), p.getInt(2), p.getString(3),
                p.getBoolean(4), p.getDouble(5), p.getJSONArray(6).valuesOf { getDouble(it) })
        },
        getJSONArray("games").valuesOf {
            val g = getJSONArray(it)
            Game(g.getInt(0), g.getInt(1), g.getLong(2), if (g.isNull(3)) null else g.getLong(3),
                Result.valueOf(g.getString(4)))
        }
    )
}
