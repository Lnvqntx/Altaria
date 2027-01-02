package com.lnvqntx.altaria

import android.graphics.Bitmap
import android.net.Uri
import android.os.Looper
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.swipeRight
import androidx.test.core.app.ActivityScenario
import java.io.File
import java.time.Duration
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.Shadows.shadowOf

class HomeTest : PhoneTest() {
    private val history get() = HistoryDatabase.get(app).history()

    private fun phoneSong(id: Long) = Song(id, "Song $id", "Artist $id", 60_000, 0, "/music")

    /** Each pair is a song and how long it was heard, oldest first. */
    private suspend fun listen(vararg plays: Pair<Song, Long>) = withContext(Dispatchers.IO) {
        plays.forEachIndexed { index, (song, ms) -> history.save(Play(index + 1L, song.id, ms), song.toPlayedSong()) }
    }

    private fun waitWithCompose(condition: () -> Boolean) {
        compose.waitUntil(10_000) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50))
            condition()
        }
        compose.waitForIdle()
        settle()
    }

    @Test
    fun onlyPlaysOfThirtySecondsCount() = runBlocking {
        val stream = Audius.songs(listOf("t3")).single()
        listen(
            phoneSong(1) to 40_000,
            phoneSong(1) to 31_000,
            stream to 30_000,
            phoneSong(2) to 29_999,
            phoneSong(3) to 90_000,
        )
        assertEquals(listOf(3L, stream.id, 1L), history.recentlyPlayed(10).first().map { it.songId })
        assertEquals(listOf(1L), history.mostPlayed(10).first().map { it.songId })
        assertEquals(stream, history.recentlyPlayed(10).first()[1].toAudiusSong())
        // Short listens are not plays, but the time still counts for the stats.
        assertEquals(5, history.plays().size)

        history.setAvailable(listOf(stream.id), false)
        assertEquals(listOf(3L, 1L), history.recentlyPlayed(10).first().map { it.songId })
        clearHistory(app)
        assertTrue(history.plays().isEmpty())
    }

    @Test
    fun homeWorksOfflineAndHistoryCanBeCleared() {
        runBlocking { listen(phoneSong(2) to 60_000, Audius.songs(listOf("t3")).single() to 60_000) }
        FakeAudius.isDown = true
        ActivityScenario.launch(MainActivity::class.java).use {
            waitForText("Recently played")
            waitForText("Jump back in")
            compose.onAllNodesWithText("Stream 3").onFirst().assertIsDisplayed()
            waitForNoText("Most played")
            waitForNoText("Trending on Audius")

            compose.onNodeWithContentDescription("Settings").performClick()
            compose.onNodeWithText("Clear listening history").performClick()
            compose.onNodeWithText("Clear").performClick()
            compose.onNodeWithContentDescription("Back").performClick()
            waitForNoText("Recently played")
            waitForText("Recently added")
        }
    }

    @Test
    fun swipingASongAddsItToTheQueueWithUndo() {
        val player = connect()
        player.setMediaItems(items(1, 2), 0, 0)
        ActivityScenario.launch(MainActivity::class.java).use {
            compose.onNodeWithText("Library").performClick()
            waitForText("Song 3")
            compose.onNodeWithText("Song 3").performTouchInput { swipeRight() }
            waitFor { player.mediaItemCount == 3 }
            assertEquals("3", player.getMediaItemAt(2).mediaId)
            compose.onNodeWithText("Undo").performClick()
            waitFor { player.mediaItemCount == 2 }
        }
    }

    @Test
    fun swipingTheBigCoverChangesTheSong() {
        val player = connect()
        player.setMediaItems(items(1, 2, 3), 1, 0)
        ActivityScenario.launch(MainActivity::class.java).use {
            waitForDescription("Queue")
            compose.onNodeWithText("Artist").performClick()
            waitForDescription("Close full-screen player")
            val root = compose.onNodeWithContentDescription("Close full-screen player")
            fun swipeCover(by: Float) = root.performTouchInput {
                swipe(center.copy(x = 200f, y = 400f), center.copy(x = 200f + by, y = 400f))
            }
            swipeCover(-180f)
            waitWithCompose { player.currentMediaItemIndex == 2 }
            swipeCover(180f)
            waitWithCompose { player.currentMediaItemIndex == 1 }
        }
    }

    @Test
    fun sleepTimerPausesAndGivesTheVolumeBack() {
        val player = connect()
        player.setMediaItems(items(1, 2), 0, 0)
        player.play()
        settle()
        SleepTimer.startMinutes(15)
        fun pass(time: Duration) = repeat(20) { shadowOf(Looper.getMainLooper()).idleFor(time.dividedBy(20)) }
        pass(Duration.ofMinutes(14))
        settle()
        assertTrue(player.playWhenReady)
        assertEquals(1f, player.volume)
        pass(Duration.ofSeconds(70))
        settle()
        assertFalse(player.playWhenReady)
        assertEquals(1f, player.volume)
        assertNull(SleepTimer.state.value)
    }

    @Test
    fun aChosenPhotoBecomesThePlaylistCover() {
        val photo = File.createTempFile("photo", ".png")
        photo.outputStream().use {
            Bitmap.createBitmap(900, 600, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, it)
        }
        val dao = AltariaDatabase.get(app).library()
        runBlocking {
            val photos = PlaylistPhotos(app)
            val id = dao.createPlaylist(Playlist(name = "Mix"))
            val name = photos.save(Uri.fromFile(photo))
            assertNotNull(name)
            dao.setPlaylistCover(id, name)
            assertEquals(600, ArtCache.loadPhoto(app, dao.playlistCover(id)!!)?.width)
            photos.delete(name)
            assertFalse(PlaylistPhotos.fileOf(app, name!!).exists())
            assertNull(photos.save(Uri.parse("file:///nothing/here.png")))
        }
    }

    @Test
    fun lyricsNextToTheSongAreShown() {
        val song = File.createTempFile("song", ".mp3")
        File(song.path.removeSuffix(".mp3") + ".lrc").writeText("[00:00.00]Over the clouds\n[00:30.00]And down again")
        FakeMediaStore.paths = mapOf(1L to song.path)
        val player = connect()
        player.setMediaItems(items(1), 0, 0)
        ActivityScenario.launch(MainActivity::class.java).use {
            waitForDescription("Queue")
            compose.onAllNodesWithText("Artist").onLast().performClick()
            waitForDescription("Lyrics")
            compose.onNodeWithContentDescription("Lyrics").performClick()
            waitForText("Over the clouds")
            compose.onNodeWithText("And down again").performClick()
            compose.waitForIdle()
            settle()
            assertEquals(30_000, player.currentPosition)
        }
    }
}
