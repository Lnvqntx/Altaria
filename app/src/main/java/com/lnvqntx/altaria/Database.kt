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
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

// Songs are stored by their id in the app: a MediaStore id, or a negative one for Audius.
// Rows whose file is gone are left alone and simply not shown, so songs on an SD card come back
// with their likes when the card does.

@Entity(tableName = "liked_songs")
data class LikedSong(@PrimaryKey val songId: Long, val likedAt: Long)

@Entity(tableName = "playlists")
data class Playlist(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    /** The file name of a photo chosen as the cover; see [PlaylistPhotos]. */
    val cover: String? = null,
)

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

/**
 * The details of each Audius song that is liked, in a playlist or in the queue, so that they can
 * be shown without internet. Phone songs get theirs from MediaStore.
 */
@Entity(tableName = "audius_songs")
data class AudiusSong(
    @PrimaryKey val songId: Long,
    val title: String,
    val artist: String,
    val artistId: String,
    val durationMs: Long,
    /** One web address per line. */
    val covers: String,
    val permalink: String,
    /** False once Audius says the song is gone or locked. It is hidden, and can come back. */
    val available: Boolean,
) {
    fun toSong() = Song(
        id = songId,
        title = title,
        artist = artist,
        durationMs = durationMs,
        addedAt = 0,
        folder = "",
        audius = AudiusInfo(artistId, covers.lines().filter(String::isNotEmpty), permalink),
    )
}

/** Null for a phone song. */
fun Song.toAudiusSong(): AudiusSong? = audius?.let {
    AudiusSong(id, title, artist, it.artistId, durationMs, it.covers.joinToString("\n"), it.permalink, true)
}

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

    /** Also keeps the details of an Audius song. */
    @Transaction
    suspend fun toggleLike(song: Song) {
        song.toAudiusSong()?.let { saveAudiusSong(it) }
        toggleLike(song.id)
    }

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveAudiusSong(song: AudiusSong)

    @Query("SELECT * FROM audius_songs WHERE available")
    fun audiusSongs(): Flow<List<AudiusSong>>

    @Query("SELECT songId FROM audius_songs")
    suspend fun audiusSongIds(): List<Long>

    @Query("UPDATE audius_songs SET available = 0 WHERE songId = :songId")
    suspend fun hideAudiusSong(songId: Long)

    /** Stores what Audius now says about [asked]. Songs it left out can't be played any more. */
    @Transaction
    suspend fun updateAudiusSongs(asked: List<Long>, found: List<Song>) {
        found.mapNotNull(Song::toAudiusSong).forEach { saveAudiusSong(it) }
        (asked - found.map { it.id }.toSet()).forEach { hideAudiusSong(it) }
    }

    @Query("SELECT * FROM playlists ORDER BY name COLLATE NOCASE")
    fun playlists(): Flow<List<Playlist>>

    @Query("SELECT * FROM playlist_songs ORDER BY playlistId, position")
    fun playlistSongs(): Flow<List<PlaylistSong>>

    @Insert
    suspend fun createPlaylist(playlist: Playlist): Long

    @Query("UPDATE playlists SET name = :name WHERE id = :id")
    suspend fun renamePlaylist(id: Long, name: String)

    @Query("UPDATE playlists SET cover = :cover WHERE id = :id")
    suspend fun setPlaylistCover(id: Long, cover: String?)

    @Query("SELECT cover FROM playlists WHERE id = :id")
    suspend fun playlistCover(id: Long): String?

    @Query("DELETE FROM playlists WHERE id = :id")
    suspend fun deletePlaylist(id: Long)

    /** Adds to the end. Does nothing if the song is already in the playlist. */
    @Query(
        "INSERT OR IGNORE INTO playlist_songs (playlistId, songId, position) " +
            "SELECT :playlistId, :songId, COALESCE(MAX(position) + 1, 0) " +
            "FROM playlist_songs WHERE playlistId = :playlistId",
    )
    suspend fun addToPlaylist(playlistId: Long, songId: Long)

    /** Also keeps the details of an Audius song. */
    @Transaction
    suspend fun addToPlaylist(playlistId: Long, song: Song) {
        song.toAudiusSong()?.let { saveAudiusSong(it) }
        addToPlaylist(playlistId, song.id)
    }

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

    @Query("SELECT * FROM audius_songs WHERE available")
    fun audiusSongs(): List<AudiusSong>

    /** Keeps what is there, so a song that was found to be gone does not come back. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    fun saveAudiusSongs(songs: List<AudiusSong>)

    @Query(
        "DELETE FROM audius_songs WHERE songId NOT IN (SELECT songId FROM liked_songs) " +
            "AND songId NOT IN (SELECT songId FROM playlist_songs) " +
            "AND songId NOT IN (SELECT songId FROM queue_songs)",
    )
    fun forgetUnusedAudiusSongs()

    /** [songs] is null when only the state changed. [audius] has details for those on Audius. */
    @Transaction
    fun save(state: PlaybackState, songs: List<QueueSong>?, audius: List<AudiusSong>) {
        if (songs != null) {
            clearSongs()
            insertSongs(songs)
            saveAudiusSongs(audius)
            forgetUnusedAudiusSongs()
        }
        setState(state)
    }
}

const val DATABASE_NAME = "altaria.db"

/** Only adds a table. Everything saved before stays as it is. */
private val AddAudiusSongs = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `audius_songs` (`songId` INTEGER NOT NULL, " +
                "`title` TEXT NOT NULL, `artist` TEXT NOT NULL, `artistId` TEXT NOT NULL, " +
                "`durationMs` INTEGER NOT NULL, `covers` TEXT NOT NULL, " +
                "`permalink` TEXT NOT NULL, `available` INTEGER NOT NULL, PRIMARY KEY(`songId`))",
        )
    }
}

/** Playlists can have a photo as their cover. Old ones have none. */
private val AddPlaylistCover = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `playlists` ADD COLUMN `cover` TEXT")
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
        AudiusSong::class,
    ],
    version = 3,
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
                DATABASE_NAME,
            ).addMigrations(AddAudiusSongs, AddPlaylistCover).build().also { instance = it }
        }

        /** Each test starts with an empty phone, so it needs a database of its own. */
        @VisibleForTesting
        fun closeForTest() {
            instance?.close()
            instance = null
        }
    }
}
