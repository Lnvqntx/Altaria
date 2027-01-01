package com.lnvqntx.altaria

import android.net.Uri
import androidx.annotation.VisibleForTesting
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** What an Audius song has on top of a phone song's details. */
data class AudiusInfo(
    val artistId: String,
    /** Web addresses of the same 480 pixel cover on different servers, best first. */
    val covers: List<String>,
    /** The song's page on audius.co, starting with a slash. */
    val permalink: String,
)

data class AudiusArtist(val id: String, val name: String, val handle: String, val covers: List<String>)

/** [fetched] counts the hidden songs too, so the next page starts in the right place. */
data class AudiusPage<T>(val items: List<T>, val fetched: Int)

/**
 * Reads the public Audius catalogue. No key is needed for that, only the app's name.
 * Docs: https://docs.audius.org/api
 */
object Audius {
    const val PAGE_SIZE = 30

    /** The most ids to ask about in one request. */
    const val MAX_IDS = 50
    private const val API = "https://api.audius.co/v1"
    private const val APP_NAME = "Altaria"
    private const val TIMEOUT_MS = 12_000

    /** Genres that Audius uses, spelled its way. */
    val Genres = listOf(
        "Electronic", "Hip-Hop/Rap", "House", "Lo-Fi", "Pop", "R&B/Soul", "Rock", "Ambient",
        "Techno", "Trap", "Drum & Bass", "Dubstep", "Jazz", "Alternative", "Folk", "Acoustic",
        "Classical", "Latin", "Reggae", "Metal", "Punk", "Funk", "World", "Soundtrack",
        "Country", "Experimental",
    )

    /** Tests answer requests themselves. */
    @VisibleForTesting
    var fetch: (url: String) -> ByteArray = ::download

    fun download(url: String): ByteArray {
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = TIMEOUT_MS
            connection.readTimeout = TIMEOUT_MS
            connection.setRequestProperty("User-Agent", APP_NAME)
            if (connection.responseCode != HttpURLConnection.HTTP_OK) {
                throw IOException("Audius answered ${connection.responseCode}")
            }
            return connection.inputStream.use { it.readBytes() }
        } finally {
            connection.disconnect()
        }
    }

    suspend fun trending(genre: String?, offset: Int): AudiusPage<Song> =
        songPage("tracks/trending", offset, *listOfNotNull(genre?.let { "genre" to it }).toTypedArray())

    suspend fun searchSongs(query: String, offset: Int): AudiusPage<Song> =
        songPage("tracks/search", offset, "query" to query)

    suspend fun artistSongs(artistId: String, offset: Int): AudiusPage<Song> =
        songPage("users/$artistId/tracks", offset)

    suspend fun searchArtists(query: String, offset: Int): AudiusPage<AudiusArtist> {
        val data = getList("users/search", *page(offset), "query" to query)
        return AudiusPage(data.mapNotNull(::artistFrom), data.size)
    }

    suspend fun artist(artistId: String): AudiusArtist? =
        get("users/$artistId") { it.optJSONObject("data")?.let(::artistFrom) }

    /** The songs among [ids] that can still be played. */
    suspend fun songs(ids: List<String>): List<Song> =
        getList("tracks", *ids.map { "id" to it }.toTypedArray()).mapNotNull(::songFrom)

    private suspend fun songPage(
        path: String,
        offset: Int,
        vararg parameters: Pair<String, String>,
    ): AudiusPage<Song> {
        val data = getList(path, *page(offset), *parameters)
        return AudiusPage(data.mapNotNull(::songFrom), data.size)
    }

    private fun page(offset: Int) = arrayOf("limit" to "$PAGE_SIZE", "offset" to "$offset")

    private suspend fun getList(path: String, vararg parameters: Pair<String, String>) =
        get(path, *parameters) { it.optJSONArray("data").orEmpty() }

    /** Fails with an [IOException] when Audius can't be reached or its answer makes no sense. */
    private suspend fun <T> get(
        path: String,
        vararg parameters: Pair<String, String>,
        read: (JSONObject) -> T,
    ): T = withContext(Dispatchers.IO) {
        val url = Uri.parse("$API/$path").buildUpon().apply {
            for ((name, value) in parameters) appendQueryParameter(name, value)
            appendQueryParameter("app_name", APP_NAME)
        }
        try {
            read(JSONObject(String(fetch(url.toString()))))
        } catch (e: JSONException) {
            throw IOException("Audius sent something unreadable", e)
        }
    }

    fun streamUri(songId: Long): Uri =
        Uri.parse("$API/tracks/${audiusIdOf(songId)}/stream?app_name=$APP_NAME")

    fun pageUri(info: AudiusInfo): Uri = 
        Uri.parse("https://audius.co").buildUpon().encodedPath(info.permalink).build()
}

private fun JSONArray?.orEmpty(): List<JSONObject> =
    if (this == null) emptyList() else List(length()) { optJSONObject(it) }.filterNotNull()

/** JSON null would otherwise come back as the word "null". */
private fun JSONObject.text(name: String): String = if (isNull(name)) "" else optString(name).trim()

private fun artistFrom(json: JSONObject): AudiusArtist? {
    val id = json.text("id")
    if (id.isEmpty() || json.optBoolean("is_deactivated") || !json.optBoolean("is_available", true)) {
        return null
    }
    return AudiusArtist(
        id = id,
        name = json.text("name").ifEmpty { json.text("handle") },
        handle = json.text("handle"),
        covers = coversFrom(json.optJSONObject("profile_picture")),
    )
}

/** Null for songs that are deleted, private, paid, locked or only for certain apps. */
private fun songFrom(json: JSONObject): Song? {
    val songId = songIdOf(json.text("id")) ?: return null
    val artist = json.optJSONObject("user")?.let(::artistFrom) ?: return null
    val permalink = json.text("permalink")
    val playable = json.optBoolean("is_streamable", true) &&
        json.optBoolean("is_available", true) &&
        json.optJSONObject("access")?.optBoolean("stream", true) != false &&
        !json.optBoolean("is_delete") &&
        !json.optBoolean("is_unlisted") &&
        !json.optBoolean("is_stream_gated") &&
        (json.optJSONArray("allowed_api_keys")?.length() ?: 0) == 0
    if (!playable || !permalink.startsWith("/")) return null
    return Song(
        id = songId,
        title = json.text("title"),
        artist = artist.name,
        durationMs = json.optLong("duration") * 1000,
        addedAt = 0,
        folder = "",
        audius = AudiusInfo(artist.id, coversFrom(json.optJSONObject("artwork")), permalink),
    )
}

private fun coversFrom(json: JSONObject?): List<String> {
    val cover = json?.text("480x480").orEmpty()
    if (!cover.startsWith("https://")) return emptyList()
    val path = Uri.parse(cover).path.orEmpty()
    val mirrors = json?.optJSONArray("mirrors")
    val others = List(mirrors?.length() ?: 0) { mirrors!!.optString(it).trimEnd('/') }
    return listOf(cover) + others.filter { it.startsWith("https://") }.map { it + path }
}

// Every song in the app has a number. Phone songs use their MediaStore id, which is positive.
// An Audius id is a short text, so it is turned into a negative number that can be turned back.

private const val ID_CHARACTERS = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz"

/** More would not fit in a Long. Real ids have about 7. */
private const val MAX_ID_LENGTH = 10

fun isAudius(songId: Long) = songId < 0

fun songIdOf(audiusId: String): Long? {
    if (audiusId.isEmpty() || audiusId.length > MAX_ID_LENGTH) return null
    return -audiusId.fold(0L) { number, character ->
        val digit = ID_CHARACTERS.indexOf(character)
        if (digit < 0) return null
        // Counting from 1 keeps "0" and "00" apart.
        number * (ID_CHARACTERS.length + 1) + digit + 1
    }
}

fun audiusIdOf(songId: Long): String = buildString {
    var number = -songId
    while (number > 0) {
        append(ID_CHARACTERS[(number % (ID_CHARACTERS.length + 1)).toInt() - 1])
        number /= ID_CHARACTERS.length + 1
    }
    reverse()
}
