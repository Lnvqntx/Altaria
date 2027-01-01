package com.lnvqntx.altaria

import android.content.Context
import androidx.annotation.VisibleForTesting
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

// Songs are stored by MediaStore id. Rows whose file is gone are left alone and simply not
// shown, so songs on an SD card come back with their likes when the card does.

@Entity(tableName = "liked_songs")
data class LikedSong(@PrimaryKey val songId: Long, val likedAt: Long)

@Entity(tableName = "playlists")
data class Playlist(@PrimaryKey(autoGenerate = true) val id: Long = 0, val name: String)

@Entity(
    tableName = "playlist_songs",
    primaryKeys = ["playlistId", "songId"],
    foreignKeys = [
        ForeignKey(
            entity = Playlist::class,
            parentColumns = ["id"],
            childColumns = ["playlistId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class PlaylistSong(val playlistId: Long, val songId: Long, val position: Int)

@Entity(tableName = "hidden_folders")
data class HiddenFolder(@PrimaryKey val path: String)

/** [originalOrder] is the song's place before shuffling; see [QueueTag]. */
@Entity(tableName = "queue_songs")
data class QueueSong(@PrimaryKey val position: Int, val songId: Long, val originalOrder: Int?)

/** A single row: where playback was when the app was last used. */
@Entity(tableName = "playback_state")
data class PlaybackState(
    @PrimaryKey val id: Int = 0,
    val queueIndex: Int,
    val positionMs: Long,
    val shuffle: Boolean,
    val repeatMode: Int,
)

@Dao
interface LibraryDao {
    @Query("SELECT songId FROM liked_songs ORDER BY likedAt DESC")
    fun likedIds(): Flow<List<Long>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun like(song: LikedSong)

    @Query("DELETE FROM liked_songs WHERE songId = :songId")
    suspend fun unlike(songId: Long): Int

    @Transaction
    suspend fun toggleLike(songId: Long) {
        if (unlike(songId) == 0) like(LikedSong(songId, System.currentTimeMillis()))
    }

    @Query("SELECT * FROM playlists ORDER BY name COLLATE NOCASE")
    fun playlists(): Flow<List<Playlist>>

    @Query("SELECT * FROM playlist_songs ORDER BY playlistId, position")
    fun playlistSongs(): Flow<List<PlaylistSong>>

    @Insert
    suspend fun createPlaylist(playlist: Playlist): Long

    @Query("UPDATE playlists SET name = :name WHERE id = :id")
    suspend fun renamePlaylist(id: Long, name: String)

    @Query("DELETE FROM playlists WHERE id = :id")
    suspend fun deletePlaylist(id: Long)

    /** Adds to the end. Does nothing if the song is already in the playlist. */
    @Query(
        "INSERT OR IGNORE INTO playlist_songs (playlistId, songId, position) " +
            "SELECT :playlistId, :songId, COALESCE(MAX(position) + 1, 0) " +
            "FROM playlist_songs WHERE playlistId = :playlistId",
    )
    suspend fun addToPlaylist(playlistId: Long, songId: Long)

    @Query("DELETE FROM playlist_songs WHERE playlistId = :playlistId AND songId = :songId")
    suspend fun removeFromPlaylist(playlistId: Long, songId: Long)

    @Query("SELECT songId FROM playlist_songs WHERE playlistId = :playlistId ORDER BY position")
    suspend fun playlistSongIds(playlistId: Long): List<Long>

    @Query(
        "UPDATE playlist_songs SET position = :position " +
            "WHERE playlistId = :playlistId AND songId = :songId",
    )
    suspend fun setPlaylistPosition(playlistId: Long, songId: Long, position: Int)

    /** [visibleIds] is the new order of the songs on screen; hidden ones keep their places. */
    @Transaction
    suspend fun reorderPlaylist(playlistId: Long, visibleIds: List<Long>) {
        mergeOrder(playlistSongIds(playlistId), visibleIds).forEachIndexed { position, songId ->
            setPlaylistPosition(playlistId, songId, position)
        }
    }

    @Query("SELECT path FROM hidden_folders")
    fun hiddenFolders(): Flow<List<String>>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun hideFolder(folder: HiddenFolder)

    @Query("DELETE FROM hidden_folders WHERE path = :path")
    suspend fun showFolder(path: String)
}

/** Not suspending: the playback service runs these in order on one background thread. */
@Dao
interface QueueDao {
    @Query("SELECT * FROM queue_songs ORDER BY position")
    fun songs(): List<QueueSong>

    @Query("SELECT * FROM playback_state WHERE id = 0")
    fun state(): PlaybackState?

    @Query("DELETE FROM queue_songs")
    fun clearSongs()

    @Insert
    fun insertSongs(songs: List<QueueSong>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun setState(state: PlaybackState)

    /** [songs] is null when only the state changed. */
    @Transaction
    fun save(state: PlaybackState, songs: List<QueueSong>?) {
        if (songs != null) {
            clearSongs()
            insertSongs(songs)
        }
        setState(state)
    }
}

// Changing a table needs a higher version and a Migration, or updates would lose saved data.
@Database(
    entities = [
        LikedSong::class,
        Playlist::class,
        PlaylistSong::class,
        HiddenFolder::class,
        QueueSong::class,
        PlaybackState::class,
    ],
    version = 1,
    exportSchema = false,
)
abstract class AltariaDatabase : RoomDatabase() {
    abstract fun library(): LibraryDao
    abstract fun queue(): QueueDao

    companion object {
        @Volatile
        private var instance: AltariaDatabase? = null

        fun get(context: Context): AltariaDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(
                context.applicationContext,
                AltariaDatabase::class.java,
                "altaria.db",
            ).build().also { instance = it }
        }

        /** Each test starts with an empty phone, so it needs a database of its own. */
        @VisibleForTesting
        fun closeForTest() {
            instance?.close()
            instance = null
        }
    }
}
