package com.lnvqntx.altaria

import android.content.ComponentName
import androidx.annotation.OptIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.MoreExecutors
import kotlinx.coroutines.delay

/** [key] tells apart two entries of the same song. */
data class QueueEntry(val key: String, val song: Song)

/** What the screen shows about the player, kept in step with the playback service. */
@OptIn(UnstableApi::class)
class PlayerState(private val player: Player) {
    var song by mutableStateOf<Song?>(null)
        private set

    /** Set when playback stopped because of a problem. */
    var error by mutableStateOf<PlaybackException?>(null)
        private set
    var title by mutableStateOf("")
        private set
    var artist by mutableStateOf("")
        private set
    var showPlay by mutableStateOf(true)
        private set
    var isPlaying by mutableStateOf(false)
        private set
    var hasNext by mutableStateOf(false)
        private set
    var hasPrevious by mutableStateOf(false)
        private set
    var durationMs by mutableLongStateOf(0)
        private set
    var positionMs by mutableLongStateOf(0)
        private set

    var queue by mutableStateOf<List<QueueEntry>>(emptyList())
        private set
    var currentIndex by mutableIntStateOf(0)
        private set
    var shuffle by mutableStateOf(false)
        private set
    var repeatMode by mutableIntStateOf(Player.REPEAT_MODE_OFF)
        private set

    fun refreshAll() {
        refreshQueue()
        refresh()
    }

    private fun refreshQueue() {
        queue = (0 until player.mediaItemCount).mapNotNull { index ->
            val item = player.getMediaItemAt(index)
            item.toSong()?.let { song ->
                val id = item.mediaMetadata.extras?.getLong(EXTRA_QUEUE_ID)
                QueueEntry(key = id?.toString() ?: "index $index", song = song)
            }
        }
    }

    fun onEvents(events: Player.Events) {
        if (events.contains(Player.EVENT_TIMELINE_CHANGED)) refreshQueue()
        refresh()
    }

    private fun refresh() {
        song = player.currentMediaItem?.toSong()
        error = player.playerError
        title = player.mediaMetadata.title?.toString().orEmpty()
        artist = player.mediaMetadata.artist?.toString().orEmpty()
        showPlay = Util.shouldShowPlayButton(player)
        isPlaying = player.isPlaying
        hasNext = player.hasNextMediaItem()
        hasPrevious = player.hasPreviousMediaItem()
        currentIndex = player.currentMediaItemIndex
        shuffle = player.shuffleModeEnabled
        repeatMode = player.repeatMode
        // A restored song is not opened until it is played; its listed length does until then.
        durationMs = player.duration.takeIf { it != C.TIME_UNSET }
            ?: player.currentMediaItem?.mediaMetadata?.extras?.getLong(EXTRA_DURATION_MS)
            ?: 0
        refreshPosition()
    }

    fun refreshPosition() {
        positionMs = player.currentPosition
    }

    fun play(songs: List<Song>, index: Int) {
        player.setMediaItems(songs.map(Song::toMediaItem), index, 0)
        player.prepare()
        player.play()
    }

    /** From the first song, or shuffled from any. Turns shuffle on or off to match. */
    fun playAll(songs: List<Song>, shuffled: Boolean) {
        if (songs.isEmpty()) return
        player.shuffleModeEnabled = shuffled
        play(songs, if (shuffled) songs.indices.random() else 0)
    }

    fun playNext(song: Song) {
        val index = if (player.mediaItemCount == 0) 0 else player.currentMediaItemIndex + 1
        player.addMediaItem(index, song.toMediaItem())
    }

    /** Returns the key of the new entry, for [removeFromQueue]. */
    fun addToQueue(song: Song): String {
        val item = song.toMediaItem()
        player.addMediaItem(item)
        return item.mediaMetadata.extras?.getLong(EXTRA_QUEUE_ID).toString()
    }

    fun playQueueEntry(key: String) = withIndex(key) { index ->
        player.seekToDefaultPosition(index)
        player.prepare()
        player.play()
    }

    fun removeFromQueue(key: String) = withIndex(key) { player.removeMediaItem(it) }

    fun moveInQueue(key: String, newIndex: Int) = withIndex(key) { index ->
        player.moveMediaItem(index, newIndex)
    }

    private fun withIndex(key: String, action: (Int) -> Unit) {
        val index = queue.indexOfFirst { it.key == key }
        if (index >= 0) action(index)
    }

    fun toggleShuffle() {
        player.shuffleModeEnabled = !player.shuffleModeEnabled
    }

    fun cycleRepeat() {
        player.repeatMode = when (player.repeatMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
    }

    fun playPause() {
        Util.handlePlayPauseButtonAction(player)
    }

    /** Tries the song that failed again, from where it stopped. */
    fun retry() {
        player.prepare()
        player.play()
    }

    fun next() {
        player.seekToNext()
        recover()
    }

    /** Unlike [previous], never restarts the current song. */
    fun previousSong() {
        player.seekToPreviousMediaItem()
        recover()
    }

    fun previous() {
        player.seekToPrevious()
        recover()
    }

    /** After a problem the player stays stopped until it is told to load again. */
    private fun recover() {
        if (player.playerError != null) player.prepare()
    }

    fun seekTo(positionMs: Long) {
        // With the index, this also works for a restored song that was not played yet.
        player.seekTo(player.currentMediaItemIndex, positionMs)
        refreshPosition()
    }
}

/**
 * Connects to the playback service while the app is visible. Null until first connected; after
 * that the last state stays on screen while reconnecting, so the player does not flicker.
 */
@Composable
fun rememberPlayerState(): PlayerState? {
    val context = LocalContext.current.applicationContext
    var controller by remember { mutableStateOf<MediaController?>(null) }

    LifecycleStartEffect(Unit) {
        val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
        val future = MediaController.Builder(context, token).buildAsync()
        future.addListener(
            { runCatching { future.get() }.onSuccess { controller = it } },
            MoreExecutors.directExecutor(),
        )
        onStopOrDispose {
            MediaController.releaseFuture(future)
        }
    }

    val player = controller ?: return null
    val state = remember(player) { PlayerState(player).apply { refreshAll() } }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onEvents(player: Player, events: Player.Events) = state.onEvents(events)
        }
        player.addListener(listener)
        state.refreshAll()
        onDispose { player.removeListener(listener) }
    }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(state, state.isPlaying, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (state.isPlaying) {
                state.refreshPosition()
                delay(500)
            }
        }
    }
    return state
}
