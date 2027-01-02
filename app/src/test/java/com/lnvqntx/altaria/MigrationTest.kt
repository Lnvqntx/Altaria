package com.lnvqntx.altaria

import android.app.Application
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class MigrationTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()

    @After
    fun close() = AltariaDatabase.closeForTest()

    /** Updates a database as version 0.4 of the app left it. */
    @Test
    fun everythingSavedBeforeAudiusIsKept() = runBlocking {
        val file = app.getDatabasePath(DATABASE_NAME).apply { parentFile?.mkdirs() }
        SQLiteDatabase.openOrCreateDatabase(file, null).use { old ->
            for (statement in VERSION_1) old.execSQL(statement)
            old.version = 1
        }
        val database = AltariaDatabase.get(app)
        val library = database.library()
        assertEquals(listOf(12L, 11L), library.likedIds().first())
        assertEquals(listOf("Mix"), library.playlists().first().map { it.name })
        assertEquals(listOf(13L, 11L), library.playlistSongIds(1))
        assertEquals(listOf("/music/hidden"), library.hiddenFolders().first())
        val (songs, state) = withContext(Dispatchers.IO) {
            database.queue().songs() to database.queue().state()
        }
        assertEquals(listOf(11L, 13L), songs.map { it.songId })
        assertEquals(42_000L, state?.positionMs)
        assertTrue(library.audiusSongs().first().isEmpty())
    }

    /** Updates a database as version 0.5 of the app left it. */
    @Test
    fun everythingSavedBeforePlaylistPhotosIsKept() = runBlocking {
        val file = app.getDatabasePath(DATABASE_NAME).apply { parentFile?.mkdirs() }
        SQLiteDatabase.openOrCreateDatabase(file, null).use { old ->
            for (statement in VERSION_1 + ADDED_IN_2) old.execSQL(statement)
            old.version = 2
        }
        val library = AltariaDatabase.get(app).library()
        assertEquals(listOf(-77L, 12L, 11L), library.likedIds().first())
        assertEquals(listOf(Playlist(1, "Mix", null)), library.playlists().first())
        assertEquals(listOf(13L, 11L, -77L), library.playlistSongIds(1))
        assertEquals(listOf("/music/hidden"), library.hiddenFolders().first())
        assertEquals(listOf("Stream"), library.audiusSongs().first().map { it.title })
        library.setPlaylistCover(1, "photo.jpg")
        assertEquals("photo.jpg", library.playlistCover(1))
    }

    private companion object {
        val VERSION_1 = listOf(
            "CREATE TABLE `liked_songs` (`songId` INTEGER NOT NULL, `likedAt` INTEGER NOT NULL, PRIMARY KEY(`songId`))",
            "CREATE TABLE `playlists` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL)",
            "CREATE TABLE `playlist_songs` (`playlistId` INTEGER NOT NULL, `songId` INTEGER NOT NULL, `position` INTEGER NOT NULL, PRIMARY KEY(`playlistId`, `songId`), FOREIGN KEY(`playlistId`) REFERENCES `playlists`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
            "CREATE TABLE `hidden_folders` (`path` TEXT NOT NULL, PRIMARY KEY(`path`))",
            "CREATE TABLE `queue_songs` (`position` INTEGER NOT NULL, `songId` INTEGER NOT NULL, `originalOrder` INTEGER, PRIMARY KEY(`position`))",
            "CREATE TABLE `playback_state` (`id` INTEGER NOT NULL, `queueIndex` INTEGER NOT NULL, `positionMs` INTEGER NOT NULL, `shuffle` INTEGER NOT NULL, `repeatMode` INTEGER NOT NULL, PRIMARY KEY(`id`))",
            "INSERT INTO liked_songs VALUES (11, 100), (12, 200)",
            "INSERT INTO playlists VALUES (1, 'Mix')",
            "INSERT INTO playlist_songs VALUES (1, 13, 0), (1, 11, 1)",
            "INSERT INTO hidden_folders VALUES ('/music/hidden')",
            "INSERT INTO queue_songs VALUES (0, 11, NULL), (1, 13, NULL)",
            "INSERT INTO playback_state VALUES (0, 1, 42000, 0, 0)",
        )
        val ADDED_IN_2 = listOf(
            "CREATE TABLE `audius_songs` (`songId` INTEGER NOT NULL, `title` TEXT NOT NULL, `artist` TEXT NOT NULL, `artistId` TEXT NOT NULL, `durationMs` INTEGER NOT NULL, `covers` TEXT NOT NULL, `permalink` TEXT NOT NULL, `available` INTEGER NOT NULL, PRIMARY KEY(`songId`))",
            "INSERT INTO audius_songs VALUES (-77, 'Stream', 'Artist', 'a', 1000, '', '/a/b', 1)",
            "INSERT INTO liked_songs VALUES (-77, 300)",
            "INSERT INTO playlist_songs VALUES (1, -77, 2)",
        )
    }
}
