package com.lnvqntx.altaria

import android.content.Context
import android.database.sqlite.SQLiteException
import android.os.SystemClock
import android.util.Log
import androidx.annotation.VisibleForTesting
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Listening this long counts as a play. Shorter listens are kept too, for the time they took. */
const val PLAY_COUNTS_AFTER_MS = 30_000L

private const val SHORTEST_LISTEN_MS = 1_000L
private const val SAVE_INTERVAL_MS = 5_000L

/** One song from when it started until something else did. */
@Entity(tableName = "plays", indices = [Index("songId")])
data class Play(
    /** When it started, in milliseconds since 1970. No two listens start at the same moment. */
    @PrimaryKey val startedAt: Long,
    val songId: Long,
    /** Only the time that music was really playing. */
    val listenedMs: Long,
)

/** Details of each song that was played, so history still makes sense once the song is gone. */
@Entity(tableName = "played_songs")
data class PlayedSong(
    @PrimaryKey val songId: Long,
    /** "phone" or "audius". */
    val source: String,
    val title: String,
    val artist: String,
    val durationMs: Long,
    val artistId: String,
    /** One web address per line. */
    val covers: String,
    val permalink: String,
    /** False once Audius says the song is gone or locked. */
    val available: Boolean,
) {
    /** Null for a phone song: those are looked up in MediaStore, in case they were deleted. */
    fun toAudiusSong(): Song? = if (!isAudius(songId)) {
        null
    } else {
        AudiusSong(songId, title, artist, artistId, durationMs, covers, permalink, available).toSong()
    }
}

fun Song.toPlayedSong() = PlayedSong(
    songId = id,
    source = if (audius != null) "audius" else "phone",
    title = title,
    artist = artist,
    durationMs = durationMs,
    artistId = audius?.artistId.orEmpty(),
    covers = audius?.covers.orEmpty().joinToString("\n"),
    permalink = audius?.permalink.orEmpty(),
    available = true,
)

@Dao
interface HistoryDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun savePlay(play: Play)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun saveSong(song: PlayedSong)

    @Transaction
    fun save(play: Play, song: PlayedSong) {
        saveSong(song)
        savePlay(play)
    }

    /** Newest first, each song once. */
    @Query(
        "SELECT s.* FROM played_songs s INNER JOIN " +
            "(SELECT songId, MAX(startedAt) AS last FROM plays " +
            "WHERE listenedMs >= $PLAY_COUNTS_AFTER_MS GROUP BY songId) p " +
            "ON p.songId = s.songId WHERE s.available ORDER BY p.last DESC LIMIT :limit",
    )
    fun recentlyPlayed(limit: Int): Flow<List<PlayedSong>>

    /** Songs played at least twice; with single plays this would only repeat the recent ones. */
    @Query(
        "SELECT s.* FROM played_songs s INNER JOIN " +
            "(SELECT songId, COUNT(*) AS plays, MAX(startedAt) AS last FROM plays " +
            "WHERE listenedMs >= $PLAY_COUNTS_AFTER_MS GROUP BY songId HAVING COUNT(*) >= 2) p " +
            "ON p.songId = s.songId WHERE s.available " +
            "ORDER BY p.plays DESC, p.last DESC LIMIT :limit",
    )
    fun mostPlayed(limit: Int): Flow<List<PlayedSong>>

    @Query("SELECT * FROM plays ORDER BY startedAt")
    suspend fun plays(): List<Play>

    @Query("SELECT songId FROM played_songs WHERE source = 'audius'")
    suspend fun audiusSongIds(): List<Long>

    @Query("UPDATE played_songs SET available = :available WHERE songId IN (:songIds)")
    suspend fun setAvailable(songIds: List<Long>, available: Boolean)

    @Query("DELETE FROM plays")
    fun deletePlays()

    @Query("DELETE FROM played_songs")
    fun deleteSongs()

    @Transaction
    fun clear() {
        deletePlays()
        deleteSongs()
    }
}

/**
 * Apart from the main database because Android's backup would otherwise copy it to the cloud.
 * The files in res/xml leave this one out.
 */
@Database(entities = [Play::class, PlayedSong::class], version = 1, exportSchema = false)
abstract class HistoryDatabase : RoomDatabase() {
    abstract fun history(): HistoryDao

    companion object {
        @Volatile
        private var instance: HistoryDatabase? = null

        fun get(context: Context): HistoryDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(
                context.applicationContext,
                HistoryDatabase::class.java,
                "history.db",
            ).build().also { instance = it }
        }

        @VisibleForTesting
        fun closeForTest() {
            instance?.close()
            instance = null
        }
    }
}

/** Goes up when history is cleared, so that the song playing then is not written back. */
@Volatile
private var clearCount = 0

suspend fun clearHistory(context: Context) = withContext(saveDispatcher) {
    clearCount++
    HistoryDatabase.get(context).history().clear()
}

/** Adds up how long a song is really heard. The times given to it may be from any steady clock. */
class ListenClock(val song: Song) {
    /** Null until the music starts. */
    var startedAt: Long? = null
        private set
    private var total = 0L
    private var playingSince: Long? = null

    fun setPlaying(playing: Boolean, now: Long, wallClock: Long) {
        if (playing == (playingSince != null)) return
        if (playing) {
            if (startedAt == null) startedAt = wallClock
            playingSince = now
        } else {
            total = listened(now)
            playingSince = null
        }
    }

    fun listened(now: Long): Long = total + (playingSince?.let { now - it } ?: 0)
}

/** Writes what is heard to the history, every few seconds in case the app is stopped. */
class RecordHistory(
    private val context: Context,
    private val player: Player,
    private val scope: CoroutineScope,
) : Player.Listener {
    private var clock: ListenClock? = null
    private var clearsSeen = clearCount
    private var whilePlaying: Job? = null

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) = startOver()

    override fun onPlaybackStateChanged(playbackState: Int) {
        // Playing the last song again after it ended is a new listen.
        if (playbackState == Player.STATE_ENDED) startOver()
    }

    override fun onIsPlayingChanged(isPlaying: Boolean) {
        update(isPlaying)
        save()
        whilePlaying?.cancel()
        if (isPlaying) {
            whilePlaying = scope.launch {
                while (true) {
                    delay(SAVE_INTERVAL_MS)
                    save()
                }
            }
        }
    }

    /** Ends the current listen. */
    fun startOver() {
        save()
        clock = null
        update(player.isPlaying)
    }

    private fun update(isPlaying: Boolean) {
        val current = clock
            ?: player.currentMediaItem?.toSong()?.let(::ListenClock)?.also { clock = it }
        current?.setPlaying(isPlaying, SystemClock.elapsedRealtime(), System.currentTimeMillis())
    }

    private fun save() {
        if (clearsSeen != clearCount) {
            clearsSeen = clearCount
            clock = null
            update(player.isPlaying)
        }
        val current = clock ?: return
        val startedAt = current.startedAt ?: return
        val listened = current.listened(SystemClock.elapsedRealtime())
        if (listened < SHORTEST_LISTEN_MS) return
        val clears = clearsSeen
        val history = HistoryDatabase.get(context).history()
        saveScope.launch {
            if (clears != clearCount) return@launch
            try {
                history.save(Play(startedAt, current.song.id, listened), current.song.toPlayedSong())
            } catch (e: SQLiteException) {
                // Such as a full disk. Not worth stopping the music for.
                Log.w("Altaria", "Could not save the history", e)
            }
        }
    }
}
