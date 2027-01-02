package com.lnvqntx.altaria

import android.net.NetworkCapabilities
import android.os.Looper
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import java.io.IOException
import java.time.Duration
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.Shadows.shadowOf

class AudiusTest : PhoneTest() {
    private fun streams(vararg numbers: Int): List<Song> = runBlocking {
        Audius.songs(numbers.map { "t$it" })
    }

    @Test
    fun idsTurnIntoNumbersAndBack() {
        for (id in listOf("Al6w0qR", "0", "00", "z", "zzzzzzzzzz", "A0")) {
            val songId = songIdOf(id)!!
            assertTrue(isAudius(songId))
            assertEquals(id, audiusIdOf(songId))
        }
        assertEquals(3, setOf(songIdOf("0"), songIdOf("00"), songIdOf("000")).size)
        for (id in listOf("", "a-b", "12345678901")) assertNull(songIdOf(id))
    }

    @Test
    fun songsThatCannotBePlayedAreHidden() = runBlocking {
        val artist = FakeAudius.artists[0]
        fun song(id: String, change: JSONObject.() -> Unit) =
            FakeAudius.track(id, id, artist).apply(change)
        FakeAudius.tracks = listOf(
            song("good") { },
            song("deleted") { put("is_delete", true) },
            song("private") { put("is_unlisted", true) },
            song("gone") { put("is_available", false) },
            song("paid") { put("is_stream_gated", true) },
            song("locked") { put("access", JSONObject().put("stream", false)) },
            song("blocked") { put("is_streamable", false) },
            song("otherApp") { put("allowed_api_keys", JSONArray(listOf("key"))) },
            song("left") { put("user", FakeAudius.artist("x", "X").put("is_deactivated", true)) },
        )
        val page = Audius.trending(null, 0)
        assertEquals(listOf("good"), page.items.map { it.title })
        assertEquals(9, page.fetched)
        assertEquals(
            listOf("https://covers.test/good/480x480.jpg", "https://mirror.test/good/480x480.jpg"),
            page.items[0].audius?.covers,
        )
        assertEquals(187_000, page.items[0].durationMs)
    }

    @Test
    fun requestsNameTheAppAndEscapeGenres() = runBlocking {
        Audius.trending("R&B/Soul", 30)
        val request = FakeAudius.requests.last()
        assertEquals("https://api.audius.co/v1/tracks/trending", request.toString().substringBefore('?'))
        assertEquals("R&B/Soul", request.getQueryParameter("genre"))
        assertEquals("30", request.getQueryParameter("offset"))
        assertEquals("Altaria", request.getQueryParameter("app_name"))
        assertEquals(
            "https://api.audius.co/v1/tracks/Al6w0qR/stream?app_name=Altaria",
            songUri(songIdOf("Al6w0qR")!!).toString(),
        )
        assertEquals("https://audius.co/arta/t2", Audius.pageUri(streams(2)[0].audius!!).toString())
    }

    @Test
    fun unreadableAnswersCountAsAProblemWithAudius() {
        Audius.fetch = { "<html>".toByteArray() }
        assertThrows(IOException::class.java) { runBlocking { Audius.trending(null, 0) } }
    }

    @Test
    fun likesPlaylistsAndTheQueueMixBothKinds() {
        val stream = streams(5).single()
        val phone = Song(2, "Song 2", "Artist 2", 94_000, 0, "/music/even")
        runBlocking {
            val dao = AltariaDatabase.get(app).library()
            dao.toggleLike(phone)
            dao.toggleLike(stream)
            val mix = dao.createPlaylist(Playlist(name = "Mix"))
            dao.addToPlaylist(mix, stream)
            dao.addToPlaylist(mix, phone)
            dao.reorderPlaylist(mix, listOf(phone.id, stream.id))
            assertEquals(listOf(phone.id, stream.id), dao.playlistSongIds(mix))
        }
        connect().setMediaItems(listOf(phone, stream).map(Song::toMediaItem), 1, 9_000)
        settle()
        stopService()

        // Without internet, everything saved is still there.
        FakeAudius.isDown = true
        startService()
        val restored = connect()
        waitFor { restored.mediaItemCount > 0 }
        assertEquals(stream.copy(), restored.currentMediaItem?.toSong())
        assertEquals(9_000, restored.currentPosition)
        ActivityScenario.launch(MainActivity::class.java).use {
            waitForText("Recently added")
            compose.onNodeWithText("Library").performClick()
            compose.onNodeWithText("Liked").performClick()
            waitForText("Song 2")
            compose.onNodeWithContentDescription("More options for Stream 5").performClick()
            compose.onNodeWithText("View on Audius").performClick()
            val opened = generateSequence { shadowOf(app).nextStartedActivity }
                .mapNotNull { it.dataString }
            assertTrue("https://audius.co/artb/t5" in opened.toList())
        }
    }

    @Test
    fun savedSongsThatAreGoneAreHiddenButNotForgotten() = runBlocking {
        val dao = AltariaDatabase.get(app).library()
        val songs = streams(1, 2)
        songs.forEach { dao.toggleLike(it) }
        dao.updateAudiusSongs(songs.map { it.id }, listOf(songs[0]))
        assertEquals(listOf("Stream 1"), dao.audiusSongs().first().map { it.title })
        assertEquals(songs.map { it.id }.toSet(), dao.likedIds().first().toSet())
        dao.updateAudiusSongs(songs.map { it.id }, songs)
        assertEquals(2, dao.audiusSongs().first().size)
    }

    @Test
    fun discoverFindsSongsAndArtists() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            waitForText("Recently added")
            compose.onNodeWithText("Discover").performClick()
            waitForText("Stream 1")
            compose.onAllNodesWithContentDescription("From Audius").onFirst().assertIsDisplayed()

            // Only what is there once typing pauses is looked up.
            scenario.onActivity { activity ->
                for (text in listOf("n", "no", "nov", "nova")) {
                    activity.discover().search(text)
                    shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
                }
            }
            waitForText("Nova Lune")
            val searches = FakeAudius.requests.mapNotNull { it.getQueryParameter("query") }
            assertEquals(setOf("nova"), searches.toSet())

            compose.onNodeWithText("Nova Lune").performClick()
            waitForText("@arta")
            waitForText("Stream 2")
            waitForNoText("Stream 1")
            compose.onNodeWithContentDescription("More options for Stream 2").performClick()
            compose.onNodeWithText("Add to queue").performClick()
            waitForDescription("Queue")
        }
    }

    @Test
    fun longListsLoadAPageAtATime() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            var list: PagedList<Song>? = null
            scenario.onActivity { list = it.discover().trending.apply { loadMore() } }
            waitFor { list!!.items.size == Audius.PAGE_SIZE }
            scenario.onActivity { list!!.loadMore() }
            waitFor { list!!.isComplete }
            assertEquals(40, list!!.items.size)
        }
    }

    @Test
    fun aProblemCanBeRetriedWhilePhoneSongsKeepWorking() {
        FakeAudius.isDown = true
        ActivityScenario.launch(MainActivity::class.java).use {
            waitForText("Recently added")
            compose.onNodeWithText("Discover").performClick()
            waitForText("Audius isn't answering right now. Songs on your phone still play.")
            FakeAudius.isDown = false
            compose.onNodeWithText("Try again").performClick()
            waitForText("Stream 1")
            compose.onNodeWithText("Library").performClick()
            waitForText("Song 1")
        }
    }

    @Test
    fun wifiOnlyDependsOnTheConnection() {
        assertTrue(mayStream(app))
        settingsOf(app).edit().putBoolean(SETTING_WIFI_ONLY, true).commit()
        assertFalse(mayStream(app))
        connectTo(NetworkCapabilities.TRANSPORT_WIFI)
        assertTrue(mayStream(app))
    }

    /** The pretend phone is on mobile data. */
    @Test
    fun wifiOnlyStopsStreamingAndSaysWhy() {
        settingsOf(app).edit().putBoolean(SETTING_WIFI_ONLY, true).commit()
        val player = connect()
        player.setMediaItem(streams(1).single().toMediaItem())
        ActivityScenario.launch(MainActivity::class.java).use {
            waitForDescription("Queue")
            player.prepare()
            player.play()
            waitForText("Streaming is set to Wi-Fi only. Connect to Wi-Fi, or change this in Settings.")
        }
    }
}
