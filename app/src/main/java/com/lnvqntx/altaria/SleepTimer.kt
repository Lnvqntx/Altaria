package com.lnvqntx.altaria

import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest

private const val FADE_MS = 15_000L
private const val FADE_STEP_MS = 100L
private const val WAIT_STEP_MS = 1_000L

sealed interface Sleep {
    /** [at] is on the clock that counts from when the phone started. */
    data class At(val at: Long) : Sleep {
        val remainingMs: Long get() = at - SystemClock.elapsedRealtime()
    }

    data object EndOfSong : Sleep
}

/** Set by the full-screen player, carried out by the playback service. Null when off. */
object SleepTimer {
    private val mutable = MutableStateFlow<Sleep?>(null)
    val state: StateFlow<Sleep?> = mutable.asStateFlow()

    fun startMinutes(minutes: Int) {
        mutable.value = Sleep.At(SystemClock.elapsedRealtime() + minutes * 60_000L)
    }

    fun stopAfterSong() {
        mutable.value = Sleep.EndOfSong
    }

    fun turnOff() {
        mutable.value = null
    }
}

/** From 1 down to 0 over the last seconds. Squared, because that is how ears hear loudness. */
fun sleepVolume(remainingMs: Long): Float {
    val left = (remainingMs.toFloat() / FADE_MS).coerceIn(0f, 1f)
    return left * left
}

/** Runs until cancelled. */
@OptIn(UnstableApi::class)
suspend fun ExoPlayer.followSleepTimer() {
    SleepTimer.state.collectLatest { sleep ->
        try {
            when (sleep) {
                null -> Unit
                is Sleep.At -> fadeOutAt(sleep)
                Sleep.EndOfSong -> fadeOutWithSong()
            }
        } finally {
            // Also when the timer is changed or turned off halfway through the fade.
            volume = 1f
            pauseAtEndOfMediaItems = false
        }
    }
}

private suspend fun ExoPlayer.fadeOutAt(sleep: Sleep.At) {
    while (sleep.remainingMs > 0) {
        volume = sleepVolume(sleep.remainingMs)
        delay(if (sleep.remainingMs > FADE_MS + WAIT_STEP_MS) WAIT_STEP_MS else FADE_STEP_MS)
    }
    pause()
    SleepTimer.turnOff()
}

@OptIn(UnstableApi::class)
private suspend fun ExoPlayer.fadeOutWithSong() {
    var ended = false
    val listener = object : Player.Listener {
        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            if (reason == Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM) ended = true
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_ENDED) ended = true
        }
    }
    addListener(listener)
    try {
        pauseAtEndOfMediaItems = true
        while (!ended) {
            // Read every time, so it still works after skipping to another song.
            volume = if (duration == C.TIME_UNSET) 1f else sleepVolume(duration - currentPosition)
            delay(if (isPlaying) FADE_STEP_MS else WAIT_STEP_MS)
        }
        pause()
        SleepTimer.turnOff()
    } finally {
        removeListener(listener)
    }
}
