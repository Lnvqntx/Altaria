package com.lnvqntx.altaria

import android.os.Looper
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.media3.common.Player
import androidx.test.core.app.ActivityScenario
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.Shadows.shadowOf

class AppTest : PhoneTest() {
    private fun Player.ids() = List(mediaItemCount) { getMediaItemAt(it).mediaId }

    @Test
    fun queueIsRestoredPausedWithoutDeletedSongs() {
        connect().apply {
            setMediaItems(items(1, 2, 3, 4), 2, 12_000)
            repeatMode = Player.REPEAT_MODE_ALL
        }
        settle()
        stopService()

        FakeMediaStore.ids = listOf(1, 3, 4)
        startService()
        val restored = connect()
        waitFor { restored.mediaItemCount > 0 }
        assertEquals(listOf("1", "3", "4"), restored.ids())
        assertEquals("3", restored.currentMediaItem?.mediaId)
        assertEquals(12_000, restored.currentPosition)
        assertEquals(Player.REPEAT_MODE_ALL, restored.repeatMode)
        assertFalse(restored.playWhenReady)
    }

    @Test
    fun shuffleKeepsTheCurrentSongAndCanBeUndone() {
        val player = connect()
        player.setMediaItems(items(1, 2, 3, 4), 1, 5_000)
        settle()
        player.shuffleModeEnabled = true
        settle()
        assertEquals("2", player.ids().first())
        assertEquals(setOf("1", "2", "3", "4"), player.ids().toSet())
        assertEquals("2", player.currentMediaItem?.mediaId)
        assertEquals(5_000, player.currentPosition)

        player.addMediaItem(1, items(9).single())
        settle()
        assertEquals("9", player.getMediaItemAt(player.nextMediaItemIndex).mediaId)
        val shuffled = player.ids()

        // A restart keeps the shuffled order, and still knows the original one.
        player.removeMediaItem(1)
        settle()
        stopService()
        startService()
        val restored = connect()
        waitFor { restored.mediaItemCount > 0 }
        assertEquals(shuffled - "9", restored.ids())
        assertTrue(restored.shuffleModeEnabled)
        restored.shuffleModeEnabled = false
        settle()
        assertEquals(listOf("1", "2", "3", "4"), restored.ids())
        assertEquals(1, restored.currentMediaItemIndex)
    }

    @Test
    fun startingAListWithShuffleOnPlaysTheTappedSongFirst() {
        val player = connect()
        player.shuffleModeEnabled = true
        player.setMediaItems(items(1, 2, 3, 4), 2, 0)
        settle()
        assertEquals("3", player.ids().first())
        assertEquals(0, player.currentMediaItemIndex)
        assertEquals(4, player.ids().toSet().size)
    }

    @Test
    fun playlistsKeepTheirOrderAndAreDeletedWhole() = runBlocking {
        val dao = AltariaDatabase.get(app).library()
        val id = dao.createPlaylist(Playlist(name = "Mix"))
        for (song in listOf(1L, 2L, 3L, 2L)) dao.addToPlaylist(id, song)
        assertEquals(listOf(1L, 2L, 3L), dao.playlistSongIds(id))

        dao.reorderPlaylist(id, listOf(3, 1, 2))
        dao.removeFromPlaylist(id, 1)
        dao.addToPlaylist(id, 4)
        assertEquals(listOf(3L, 2L, 4L), dao.playlistSongIds(id))

        dao.deletePlaylist(id)
        assertEquals(emptyList<Long>(), dao.playlistSongIds(id))
    }

    @Test
    fun searchLikePlaylistQueueAndFoldersWork() {
        // Not through the name dialog: Compose tests never go idle with a text field in a dialog.
        runBlocking { AltariaDatabase.get(app).library().createPlaylist(Playlist(name = "Mix")) }
        ActivityScenario.launch(MainActivity::class.java).use {
            compose.onNodeWithText("Library").performClick()
            waitForText("Song 1")

            compose.onNodeWithText("Search title or artist").performTextInput("artist 2")
            waitForNoText("Song 1")
            compose.onNodeWithText("Song 2").assertIsDisplayed()
            compose.onNodeWithContentDescription("Like").performClick()
            compose.onNodeWithContentDescription("Clear search").performClick()
            waitForText("Song 1")

            compose.onNodeWithText("Liked").performClick()
            waitForText("Song 2")
            waitForNoText("Song 1")

            compose.onNodeWithContentDescription("More options for Song 2").performClick()
            compose.onNodeWithText("Add to playlist").performClick()
            waitForText("Mix")
            compose.onNodeWithText("Mix").performClick()
            compose.onNodeWithText("Playlists").performClick()
            waitForText("1 song")
            compose.onNodeWithText("Mix").performClick()
            waitForText("Song 2")

            compose.onNodeWithContentDescription("More options for Song 2").performClick()
            compose.onNodeWithText("Add to queue").performClick()
            compose.waitUntil(10_000) {
                shadowOf(Looper.getMainLooper()).idle()
                compose.onAllNodesWithContentDescription("Queue").fetchSemanticsNodes().isNotEmpty()
            }
            // Tapping the mini player opens the full-screen one, which hides the rest.
            compose.onNodeWithContentDescription("Previous").assertIsDisplayed()
            compose.onAllNodesWithText("Artist 2").onLast().performClick()
            waitForDescription("Close full-screen player")
            compose.onNodeWithText("Artist 2").performTouchInput {
                swipe(center, center.copy(y = center.y + 500f))
            }
            waitForNoDescription("Close full-screen player")
            compose.onAllNodesWithText("Artist 2").onLast().performTouchInput {
                swipe(center, center.copy(y = center.y - 500f))
            }
            waitForDescription("Close full-screen player")
            compose.onNodeWithContentDescription("Shuffle is off").performClick()
            waitForDescription("Shuffle is on")
            compose.onNodeWithContentDescription("Repeat is off").performClick()
            waitForDescription("Repeat all")
            compose.onNodeWithContentDescription("Queue").performClick()
            waitForText("Queue")
            compose.onNodeWithContentDescription("Remove Song 2 from queue").performClick()
            waitForText("The queue is empty. Tap a song to start.")

            compose.onNodeWithText("Library").performClick()
            // Still on the playlist that was open there.
            compose.onNodeWithText("Library").performClick()
            compose.onNodeWithText("Songs").performClick()
            waitForText("Song 1")
            compose.onNodeWithContentDescription("Settings").performClick()
            waitForText("odd")
            compose.onAllNodesWithText("odd").onFirst().performClick()
            compose.onNodeWithText("Shiny").performClick()
            compose.onNodeWithContentDescription("Back").performClick()
            waitForNoText("Song 1")
            compose.onNodeWithText("Song 2").assertIsDisplayed()
        }
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { assertEquals(AppTheme.Shiny, it.library().theme) }
        }
    }
}
