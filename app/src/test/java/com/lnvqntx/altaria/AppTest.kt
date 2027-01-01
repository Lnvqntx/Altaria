package com.lnvqntx.altaria

import android.app.Application
import android.content.ComponentName
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Intent
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Looper
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.time.Duration
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ServiceController
import org.robolectric.annotation.Config

/** Runs the real app and service against a pretend phone with four songs. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "w400dp-h900dp")
class AppTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val app = ApplicationProvider.getApplicationContext<Application>()
    private var service: ServiceController<PlaybackService>? = null
    private var controller: MediaController? = null

    @Before
    fun setUp() {
        FakeMediaStore.ids = listOf(1, 2, 3, 4)
        Robolectric.buildContentProvider(FakeMediaStore::class.java).create("media")
        shadowOf(app).grantPermissions(AudioPermission)
        // Opening it takes a while the first time, which would outlast the waits below.
        AltariaDatabase.get(app).openHelper.writableDatabase
        startService()
    }

    @After
    fun tearDown() {
        stopService()
        AltariaDatabase.closeForTest()
    }

    private fun startService() {
        val started = Robolectric.buildService(PlaybackService::class.java).create()
        service = started
        val name = ComponentName(app, PlaybackService::class.java)
        val intent = Intent("androidx.media3.session.MediaSessionService").setComponent(name)
        shadowOf(app).setComponentNameAndServiceForBindService(name, started.get().onBind(intent))
        settle()
    }

    private fun stopService() {
        controller?.release()
        controller = null
        service?.destroy()
        service = null
        settle()
    }

    private fun connect(): MediaController {
        val token = SessionToken(app, ComponentName(app, PlaybackService::class.java))
        val future = MediaController.Builder(app, token).buildAsync()
        waitFor { future.isDone }
        return future.get().also { controller = it }
    }

    /** Lets background work, and the delayed save, finish. */
    private fun settle() {
        repeat(20) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50))
            Thread.sleep(20)
        }
    }

    private fun waitFor(condition: () -> Boolean) {
        repeat(200) {
            shadowOf(Looper.getMainLooper()).idle()
            if (condition()) return
            Thread.sleep(20)
        }
        throw AssertionError("Timed out")
    }

    private fun Player.ids() = List(mediaItemCount) { getMediaItemAt(it).mediaId }

    private fun items(vararg ids: Long) =
        ids.map { Song(it, "Song $it", "Artist", 60_000, 0, "/music").toMediaItem() }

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

    private fun waitForText(text: String) = compose.waitUntil(10_000) {
        shadowOf(Looper.getMainLooper()).idle()
        compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
    }

    private fun waitForNoText(text: String) = compose.waitUntil(10_000) {
        shadowOf(Looper.getMainLooper()).idle()
        compose.onAllNodesWithText(text).fetchSemanticsNodes().isEmpty()
    }

    @Test
    fun searchLikePlaylistQueueAndFoldersWork() {
        // Not through the name dialog: Compose tests never go idle with a text field in a dialog.
        runBlocking { AltariaDatabase.get(app).library().createPlaylist(Playlist(name = "Mix")) }
        ActivityScenario.launch(MainActivity::class.java).use {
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
            compose.onNodeWithContentDescription("Queue").performClick()
            waitForText("Queue")
            compose.onNodeWithContentDescription("Remove Song 2 from queue").performClick()
            waitForText("The queue is empty. Tap a song to start.")

            compose.onNodeWithText("Songs").performClick()
            waitForText("Song 1")
            compose.onNodeWithContentDescription("Folders").performClick()
            waitForText("odd")
            compose.onAllNodesWithText("odd").onFirst().performClick()
            compose.onNodeWithContentDescription("Back").performClick()
            waitForNoText("Song 1")
            compose.onNodeWithText("Song 2").assertIsDisplayed()
        }
    }

    class FakeMediaStore : ContentProvider() {
        override fun onCreate() = true

        override fun query(
            uri: Uri,
            projection: Array<out String>?,
            selection: String?,
            selectionArgs: Array<out String>?,
            sortOrder: String?,
        ): Cursor = MatrixCursor(projection).apply {
            for (id in ids) {
                val folder = if (id % 2 == 0L) "even" else "odd"
                addRow(arrayOf<Any>(id, "Song $id", "Artist $id", 60_000L, id, "/music/$folder/$id.mp3"))
            }
        }

        override fun getType(uri: Uri): String? = null
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
        override fun update(
            uri: Uri,
            values: ContentValues?,
            selection: String?,
            selectionArgs: Array<out String>?,
        ) = 0

        companion object {
            var ids = emptyList<Long>()
        }
    }
}
