package com.lnvqntx.altaria

import android.content.ComponentName
import androidx.annotation.OptIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.MoreExecutors
import kotlinx.coroutines.delay

/** What the screen shows about the player, kept in step with the playback service. */
@OptIn(UnstableApi::class)
class PlayerState(private val player: Player) {
    var songId by mutableStateOf<String?>(null)
        private set
    var title by mutableStateOf("")
        private set
    var showPlay by mutableStateOf(true)
        private set
    var isPlaying by mutableStateOf(false)
        private set
    var hasNext by mutableStateOf(false)
        private set
    var durationMs by mutableLongStateOf(0)
        private set
    var positionMs by mutableLongStateOf(0)
        private set

    fun refresh() {
        songId = player.currentMediaItem?.mediaId
        title = player.mediaMetadata.title?.toString().orEmpty()
        showPlay = Util.shouldShowPlayButton(player)
        isPlaying = player.isPlaying
        hasNext = player.hasNextMediaItem()
        durationMs = player.duration.takeIf { it != C.TIME_UNSET } ?: 0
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

    fun playPause() {
        Util.handlePlayPauseButtonAction(player)
    }

    fun next() = player.seekToNext()

    fun previous() = player.seekToPrevious()

    fun seekTo(positionMs: Long) {
        player.seekTo(positionMs)
        refreshPosition()
    }
}

/** Connects to the playback service while the app is visible. Null until connected. */
@Composable
fun rememberPlayerState(): PlayerState? {
    val context = LocalContext.current.applicationContext
    var controller by remember { mutableStateOf<MediaController?>(null) }

    LifecycleStartEffect(Unit) {
        val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
        val future = MediaController.Builder(context, token).buildAsync()
        future.addListener(
            { controller = runCatching { future.get() }.getOrNull() },
            MoreExecutors.directExecutor(),
        )
        onStopOrDispose {
            MediaController.releaseFuture(future)
            controller = null
        }
    }

    val player = controller ?: return null
    val state = remember(player) { PlayerState(player).apply { refresh() } }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onEvents(player: Player, events: Player.Events) = state.refresh()
        }
        player.addListener(listener)
        state.refresh()
        onDispose { player.removeListener(listener) }
    }
    LaunchedEffect(state, state.isPlaying) {
        while (state.isPlaying) {
            state.refreshPosition()
            delay(500)
        }
    }
    return state
}
