package com.lnvqntx.altaria

import android.app.PendingIntent
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.database.sqlite.SQLiteException
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.ShuffleOrder
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import java.io.FileNotFoundException
import java.util.concurrent.Executors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield

private const val SAVE_DELAY_MS = 300L
private const val SAVE_INTERVAL_MS = 5_000L

/**
 * One thread, so saves and the restore happen in the order they were asked for. It outlives the
 * service so the last save can finish.
 */
val saveDispatcher = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
val saveScope = CoroutineScope(SupervisorJob() + saveDispatcher)

/**
 * Kept on each queue item. [originalOrder] is its place before shuffling. It is null when the
 * queue is not shuffled, and for songs added since it was.
 */
private class QueueTag(var originalOrder: Int?)

/**
 * Owns the player, so music keeps going when the app is in the background.
 * Media3 builds the notification and lock screen controls from the session.
 *
 * Shuffle reorders the queue itself. The player's own shuffle order always matches the queue, so
 * the queue screen shows what really plays next and can be rearranged.
 */
@OptIn(UnstableApi::class)
class PlaybackService : MediaSessionService() {
    private val scope = MainScope()
    private var session: MediaSession? = null
    private lateinit var player: ExoPlayer

    private lateinit var history: RecordHistory

    private var restored = false
    private var queueChanged = false
    private var pendingSave: Job? = null

    override fun onCreate() {
        super.onCreate()
        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()
        val http = DefaultHttpDataSource.Factory().setUserAgent("Altaria")
        // Checked every time the phone is about to fetch more of a song.
        val gatedHttp = ResolvingDataSource.Factory(http) { request ->
            if (!mayStream(this)) throw WifiOnlyException()
            request
        }
        player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(
                DefaultMediaSourceFactory(DefaultDataSource.Factory(this, gatedHttp)),
            )
            // Audio focus: pauses for calls and resumes after them.
            .setAudioAttributes(audioAttributes, true)
            // Pauses when headphones disconnect.
            .setHandleAudioBecomingNoisy(true)
            // Keeps the CPU awake while playing with the screen locked.
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .build()
        player.setShuffleOrder(ShuffleOrder.UnshuffledShuffleOrder(0))
        player.addListener(SkipUnplayable(player))
        player.addListener(ShuffleQueue())
        player.addListener(SaveChanges())
        player.addListener(KeepAwake(player))
        history = RecordHistory(this, player, scope).also(player::addListener)
        settingsOf(this).registerOnSharedPreferenceChangeListener(wifiOnlyListener)

        val openApp = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        session = MediaSession.Builder(this, player)
            .setSessionActivity(openApp)
            .setCallback(ResolveSongs)
            .build()
        scope.launch { restore() }
        scope.launch { player.followSleepTimer() }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    /** Switching "Wi-Fi only" on stops a song that is streaming over mobile data. */
    private val wifiOnlyListener =
        SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            val streaming = player.currentMediaItem?.mediaId?.toLongOrNull()?.let(::isAudius) == true
            if (key == SETTING_WIFI_ONLY && streaming && !mayStream(this)) {
                player.pause()
                player.stop()
            }
        }

    override fun onDestroy() {
        settingsOf(this).unregisterOnSharedPreferenceChangeListener(wifiOnlyListener)
        save()
        history.startOver()
        SleepTimer.turnOff()
        scope.cancel()
        session?.run {
            player.release()
            release()
        }
        session = null
        super.onDestroy()
    }

    /** Brings back the last queue, paused. Songs deleted since then are left out. */
    private suspend fun restore() {
        val dao = AltariaDatabase.get(this).queue()
        val (state, savedSongs) = withContext(saveDispatcher) { dao.state() to dao.songs() }
        val hasPhoneSongs = savedSongs.any { !isAudius(it.songId) }
        val canRead = checkSelfPermission(AudioPermission) == PackageManager.PERMISSION_GRANTED
        // Without the permission, restoring only the Audius songs would lose the others for good.
        val songs = if (hasPhoneSongs && !canRead) {
            emptyMap()
        } else {
            val audius = withContext(saveDispatcher) { dao.audiusSongs() }.map(AudiusSong::toSong)
            val phone = if (hasPhoneSongs) {
                withContext(Dispatchers.IO) { querySongs(this@PlaybackService) }
            } else {
                emptyList()
            }
            (phone + audius).associateBy { it.id }
        }
        if (state != null) {
            player.repeatMode = state.repeatMode
            player.shuffleModeEnabled = state.shuffle
            // Lets ShuffleQueue see the empty queue, not the one below: that is shuffled already.
            yield()
            val items = savedSongs.mapNotNull { saved ->
                songs[saved.songId]?.toMediaItem()?.playable(saved.originalOrder)
            }
            // Something may have been played while this was loading; that wins.
            if (items.isNotEmpty() && player.mediaItemCount == 0) {
                val before = savedSongs.take(state.queueIndex).count { it.songId in songs }
                val current = savedSongs.getOrNull(state.queueIndex)?.songId
                player.setMediaItems(
                    items,
                    before.coerceAtMost(items.lastIndex),
                    if (current in songs) state.positionMs else 0,
                )
            }
        }
        restored = true
        if (queueChanged) scheduleSave()
    }

    private fun scheduleSave() {
        pendingSave?.cancel()
        pendingSave = scope.launch {
            delay(SAVE_DELAY_MS)
            save()
        }
    }

    private fun save() {
        // An empty queue that nobody emptied means there was nothing to restore, for example
        // because the audio permission is missing. Keep what is saved.
        if (!restored || (player.mediaItemCount == 0 && !queueChanged)) return
        val state = PlaybackState(
            queueIndex = player.currentMediaItemIndex,
            positionMs = if (player.playbackState == Player.STATE_ENDED) 0 else player.currentPosition,
            shuffle = player.shuffleModeEnabled,
            repeatMode = player.repeatMode,
        )
        val items = queueItems()
        val songs = if (queueChanged) {
            items.mapIndexed { index, item ->
                QueueSong(index, item.mediaId.toLong(), item.queueTag?.originalOrder)
            }
        } else {
            null
        }
        val audius = if (queueChanged) items.mapNotNull { it.toSong()?.toAudiusSong() } else emptyList()
        queueChanged = false
        val dao = AltariaDatabase.get(this).queue()
        saveScope.launch {
            try {
                dao.save(state, songs, audius.distinctBy { it.songId })
            } catch (e: SQLiteException) {
                // Such as a full disk. Not worth stopping the music for.
                Log.w("Altaria", "Could not save the queue", e)
            }
        }
    }

    private fun queueItems(): List<MediaItem> =
        List(player.mediaItemCount) { player.getMediaItemAt(it) }

    private inner class SaveChanges : Player.Listener {
        private var whilePlaying: Job? = null

        override fun onTimelineChanged(timeline: Timeline, reason: Int) {
            if (reason == Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED) queueChanged = true
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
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

        override fun onEvents(player: Player, events: Player.Events) {
            if (
                events.containsAny(
                    Player.EVENT_TIMELINE_CHANGED,
                    Player.EVENT_MEDIA_ITEM_TRANSITION,
                    Player.EVENT_POSITION_DISCONTINUITY,
                    Player.EVENT_IS_PLAYING_CHANGED,
                    Player.EVENT_SHUFFLE_MODE_ENABLED_CHANGED,
                    Player.EVENT_REPEAT_MODE_CHANGED,
                )
            ) {
                scheduleSave()
            }
        }
    }

    private inner class ShuffleQueue : Player.Listener {
        override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
            // Not right here: the session can't cope with the queue changing while it is still
            // being told about the shuffle mode.
            scope.launch { if (shuffleModeEnabled) shuffle() else unshuffle() }
        }

        private fun shuffle() {
            val items = queueItems()
            // A list that was started with shuffle on is in shuffled order already.
            if (items.any { it.queueTag?.originalOrder != null }) return
            if (items.isNotEmpty()) {
                items.forEachIndexed { index, item -> item.queueTag?.originalOrder = index }
                val current = player.currentMediaItemIndex
                rearrange(items, listOf(current) + (items.indices - current).shuffled())
            }
        }

        private fun unshuffle() {
            val items = queueItems()
            val originalOrders = items.map { it.queueTag?.originalOrder }
            if (originalOrders.any { it != null }) {
                items.forEach { it.queueTag?.originalOrder = null }
                rearrange(items, unshuffledIndices(originalOrders))
            }
        }

        /** Replaces everything around the current song, which keeps playing. */
        private fun rearrange(items: List<MediaItem>, order: List<Int>) {
            val current = player.currentMediaItemIndex
            val ordered = order.map(items::get)
            val newIndex = order.indexOf(current)
            player.removeMediaItems(current + 1, items.size)
            player.removeMediaItems(0, current)
            player.addMediaItems(0, ordered.subList(0, newIndex))
            player.addMediaItems(ordered.subList(newIndex + 1, ordered.size))
        }
    }

    /** Keeps the processor awake with the screen locked, and Wi-Fi too while streaming. */
    private class KeepAwake(private val player: ExoPlayer) : Player.Listener {
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            val streaming = mediaItem?.mediaId?.toLongOrNull()?.let(::isAudius) == true
            player.setWakeMode(if (streaming) C.WAKE_MODE_NETWORK else C.WAKE_MODE_LOCAL)
        }
    }

    /**
     * A broken or deleted song moves on to the next one instead of stopping the music. When it is
     * the internet that is missing, other Audius songs would fail too, so only a phone song will
     * do. Without one, playback waits where it is for the listener to try again.
     */
    private class SkipUnplayable(private val player: Player) : Player.Listener {
        private var failures = 0

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (isPlaying) failures = 0
        }

        override fun onPlayerError(error: PlaybackException) {
            failures++
            // Repeat all would otherwise go round forever when no file can be played.
            val songIds = List(player.mediaItemCount) {
                player.getMediaItemAt(it).mediaId.toLongOrNull() ?: 0
            }
            val current = player.currentMediaItemIndex
            val next = nextToTry(
                songIds,
                current,
                wrap = player.repeatMode == Player.REPEAT_MODE_ALL,
                phoneOnly = isAudius(songIds.getOrElse(current) { 0 }) && error.isConnectionProblem(),
            )
            if (failures < songIds.size && next != null) {
                player.seekToDefaultPosition(next)
                player.prepare()
            } else {
                failures = 0
            }
        }
    }

    /**
     * Looks up each song's file from its MediaStore id. The service is open to other apps
     * (Bluetooth and system controls need that), so it never plays an address they supply.
     */
    private object ResolveSongs : MediaSession.Callback {
        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: List<MediaItem>,
        ): ListenableFuture<List<MediaItem>> = resolve(mediaItems) { it }

        override fun onSetMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: List<MediaItem>,
            startIndex: Int,
            startPositionMs: Long,
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> =
            resolve(mediaItems) { items ->
                if (mediaSession.player.shuffleModeEnabled && items.isNotEmpty()) {
                    items.forEachIndexed { index, item -> item.queueTag?.originalOrder = index }
                    val first = startIndex.coerceIn(items.indices)
                    val shuffled = (listOf(first) + (items.indices - first).shuffled()).map(items::get)
                    MediaSession.MediaItemsWithStartPosition(shuffled, 0, startPositionMs)
                } else {
                    MediaSession.MediaItemsWithStartPosition(items, startIndex, startPositionMs)
                }
            }

        private fun <T> resolve(
            mediaItems: List<MediaItem>,
            result: (List<MediaItem>) -> T,
        ): ListenableFuture<T> {
            val unknown = mediaItems.find { it.mediaId.toLongOrNull() == null }
            if (unknown != null) {
                return Futures.immediateFailedFuture(
                    IllegalArgumentException("Not a song id: ${unknown.mediaId}"),
                )
            }
            return Futures.immediateFuture(result(mediaItems.map { it.playable(null) }))
        }
    }
}

/** Counts as a missing file, which the player does not waste time trying again. */
private class WifiOnlyException : FileNotFoundException("Streaming is set to Wi-Fi only")

/** True when nothing is wrong with the song itself. */
@OptIn(UnstableApi::class)
private fun PlaybackException.isConnectionProblem(): Boolean {
    if (
        errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED ||
        errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT
    ) {
        return true
    }
    return generateSequence<Throwable>(this) { it.cause }.any {
        it is WifiOnlyException ||
            // Audius itself is in trouble, or wants fewer requests.
            (it is HttpDataSource.InvalidResponseCodeException &&
                (it.responseCode >= 500 || it.responseCode == 429))
    }
}

private val MediaItem.queueTag: QueueTag?
    get() = localConfiguration?.tag as? QueueTag

private fun MediaItem.playable(originalOrder: Int?): MediaItem = buildUpon()
    .setUri(songUri(mediaId.toLong()))
    .setTag(QueueTag(originalOrder))
    .build()
