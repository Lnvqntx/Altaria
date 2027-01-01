package com.lnvqntx.altaria

import android.net.Uri
import java.io.File
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList
import org.json.JSONArray
import org.json.JSONObject

/** Answers the app's requests the way Audius does, without any internet. */
object FakeAudius {
    val requests = CopyOnWriteArrayList<Uri>()
    var tracks = emptyList<JSONObject>()
    var artists = emptyList<JSONObject>()
    var isDown = false

    /** Cover pictures by track or artist id. */
    var covers = emptyMap<String, File>()

    fun install() {
        requests.clear()
        isDown = false
        covers = emptyMap()
        artists = listOf(artist("artA", "Nova Lune"), artist("artB", "Tide & Ember"))
        tracks = (1..40).map { track("t$it", "Stream $it", artists[it % 2]) }
        Audius.fetch = ::answer
    }

    fun artist(id: String, name: String) = JSONObject()
        .put("id", id)
        .put("name", name)
        .put("handle", id.lowercase())
        .put("is_deactivated", false)
        .put("is_available", true)
        .put("profile_picture", pictures(id))

    fun track(id: String, title: String, artist: JSONObject) = JSONObject()
        .put("id", id)
        .put("title", title)
        .put("duration", 187)
        .put("genre", "House")
        .put("permalink", "/${artist.getString("handle")}/$id")
        .put("user", artist)
        .put("artwork", pictures(id))
        .put("is_streamable", true)
        .put("is_available", true)
        .put("is_delete", false)
        .put("is_unlisted", false)
        .put("is_stream_gated", false)
        .put("allowed_api_keys", JSONObject.NULL)
        .put("access", JSONObject().put("stream", true).put("download", true))

    private fun pictures(id: String) = JSONObject()
        .put("150x150", "https://covers.test/$id/150x150.jpg")
        .put("480x480", "https://covers.test/$id/480x480.jpg")
        .put("1000x1000", "https://covers.test/$id/1000x1000.jpg")
        .put("mirrors", JSONArray(listOf("https://mirror.test")))

    private fun answer(url: String): ByteArray {
        val uri = Uri.parse(url)
        requests += uri
        if (isDown) throw IOException("Down")
        if (uri.host != "api.audius.co") {
            return covers[uri.pathSegments.first()]?.readBytes() ?: throw IOException("No cover")
        }
        val path = uri.pathSegments.drop(1)
        val data: Any = when {
            path == listOf("tracks", "trending") -> uri.getQueryParameter("genre").let { genre ->
                page(uri, tracks.filter { genre == null || it.getString("genre") == genre })
            }
            path == listOf("tracks", "search") -> page(uri, matching(uri, tracks, "title"))
            path == listOf("users", "search") -> page(uri, matching(uri, artists, "name"))
            path == listOf("tracks") -> uri.getQueryParameters("id").let { ids ->
                JSONArray(tracks.filter { it.getString("id") in ids })
            }
            path.last() == "tracks" ->
                page(uri, tracks.filter { it.getJSONObject("user").getString("id") == path[1] })
            else -> artists.single { it.getString("id") == path[1] }
        }
        return JSONObject().put("data", data).toString().toByteArray()
    }

    private fun matching(uri: Uri, all: List<JSONObject>, field: String) =
        all.filter { it.getString(field).contains(uri.getQueryParameter("query")!!, ignoreCase = true) }

    private fun page(uri: Uri, all: List<JSONObject>) = JSONArray(
        all.drop(uri.getQueryParameter("offset")!!.toInt())
            .take(uri.getQueryParameter("limit")!!.toInt()),
    )
}
