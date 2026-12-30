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

    private fun JSONObject.string(key: String) = optJSONObject(key)?.optString("stringValue").orEmpty()
    private fun JSONObject.integer(key: String) = getJSONObject(key).getLong("integerValue")
    private fun JSONObject.number(key: String): Double {
        val value = optJSONObject(key) ?: return 0.0
        return (if (value.has("doubleValue")) value.getDouble("doubleValue")
            else value.getDouble("integerValue")).also { require(it.isFinite()) }
    }

    private fun <T> JSONObject.rows(key: String, parse: (JSONObject) -> T): List<T> {
        // Firestore omits values for an empty array.
        val array = getJSONObject(key).getJSONObject("arrayValue")
        if (!array.has("values")) return emptyList()
        val rows = array.getJSONArray("values")
        return List(rows.length()) { parse(rows.getJSONObject(it).getJSONObject("mapValue").getJSONObject("fields")) }
    }

    fun decode(doc: JSONObject): PublishedEvent {
        val players = doc.rows("players") { p ->
            PublishedPlayer(
                p.integer("id"), p.string("name"), p.number("rating").toInt(), p.string("fideId"),
                p.string("status") == "WITHDRAWN", p.number("score"),
                listOf("tiebreak", "tiebreak2", "tiebreak3", "tiebreak4").map { p.number(it) }
            )
        }
        val ids = players.map { it.id }.toSet()
        require(ids.size == players.size)
        val games = doc.rows("pairings") { g ->
            val result = Result.valueOf(g.string("result"))
            val white = g.integer("whitePlayerId")
            val black = if (result == Result.BYE) null else g.integer("blackPlayerId")
            require(white in ids && (black == null || black in ids && black != white))
            Game(g.integer("roundNumber").toInt(), g.integer("board").toInt(), white, black, result)
        }
        return PublishedEvent(
            doc.string("name").also { require(it.isNotBlank()) },
            when (doc.string("type")) {
                "SWISS" -> "Swiss"
                "ROUND_ROBIN" -> "Round Robin"
                else -> error("Unknown format")
            },
            doc.string("timeControl"), doc.integer("currentRound").toInt(), doc.integer("totalRounds").toInt(),
            doc.string("status").replace('_', ' '), doc.number("updatedAt").toLong(),
            tieBreakHeaders(doc.string("tiebreakConfig")), players, games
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
