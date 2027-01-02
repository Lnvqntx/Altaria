package com.lnvqntx.altaria

import android.os.Looper
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import java.lang.reflect.Proxy
import java.time.Duration
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.Shadows.shadowOf

/** Listening that takes minutes, with a pretend player because the fake phone plays no sound. */
class ListeningTest : PhoneTest() {
    private class PretendPlayer {
        var item: MediaItem? = null
        var playing = false
        var position = 0L
        var duration = C.TIME_UNSET
        var volume = 1f
        var stopsAfterSong = false
        var pauses = 0
        val listeners = mutableListOf<Player.Listener>()

        val player = Proxy.newProxyInstance(
            ExoPlayer::class.java.classLoader,
            arrayOf(ExoPlayer::class.java),
        ) { _, method, arguments ->
            when (method.name) {
                "getCurrentMediaItem" -> item
                "isPlaying" -> playing
                "getCurrentPosition" -> position
                "getDuration" -> duration
                "setVolume" -> volume = arguments[0] as Float
                "setPauseAtEndOfMediaItems" -> stopsAfterSong = arguments[0] as Boolean
                "pause" -> pauses++
                "addListener" -> listeners += arguments[0] as Player.Listener
                "removeListener" -> listeners -= arguments[0] as Player.Listener
                else -> throw UnsupportedOperationException(method.name)
            }.takeIf { method.returnType != Void.TYPE }
        } as ExoPlayer

        fun setPlaying(value: Boolean) {
            playing = value
            listeners.toList().forEach { it.onIsPlayingChanged(value) }
        }

        fun moveTo(next: MediaItem, reason: Int) {
            item = next
            listeners.toList().forEach { it.onMediaItemTransition(next, reason) }
        }
    }

    private fun pass(seconds: Long) = repeat(seconds.toInt()) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
    }

    private fun plays() = runBlocking {
        withContext(Dispatchers.IO) { HistoryDatabase.get(app).history().plays() }
    }

    @Test
    fun realListeningIsWrittenDown() {
        val scope = MainScope()
        val pretend = PretendPlayer()
        pretend.listeners += RecordHistory(app, pretend.player, scope)
        val (first, second) = items(1, 2)
        pretend.moveTo(first, Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED)
        pretend.setPlaying(true)
        pass(20)
        pretend.setPlaying(false)
        // A long pause is not listening.
        pass(300)
        pretend.setPlaying(true)
        pass(15)
        Thread.sleep(5)
        pretend.moveTo(second, Player.MEDIA_ITEM_TRANSITION_REASON_AUTO)
        pass(40)
        Thread.sleep(5)
        // The same song on repeat is a new listen.
        pretend.moveTo(second, Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT)
        pass(10)
        pretend.setPlaying(false)
        settle()
        assertEquals(
            listOf(1L to 35L, 2L to 40L, 2L to 10L),
            plays().sortedBy { it.startedAt }.map { it.songId to it.listenedMs / 1_000 },
        )

        // What was heard before clearing must not come back.
        pretend.setPlaying(true)
        pass(40)
        settle()
        runBlocking { clearHistory(app) }
        pass(3)
        pretend.setPlaying(false)
        settle()
        assertTrue(plays().all { it.listenedMs < 10_000 })
        scope.cancel()
    }

    @Test
    fun sleepAtTheEndOfTheSongFadesAndStops() {
        val scope = MainScope()
        val pretend = PretendPlayer().apply {
            playing = true
            duration = 200_000
            position = 100_000
        }
        SleepTimer.stopAfterSong()
        scope.launch { pretend.player.followSleepTimer() }
        pass(2)
        assertTrue(pretend.stopsAfterSong)
        assertEquals(1f, pretend.volume)
        pretend.position = 195_000
        pass(2)
        assertTrue(pretend.volume < 0.2f)
        pretend.listeners.toList().forEach {
            it.onPlayWhenReadyChanged(false, Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM)
        }
        pass(2)
        assertEquals(1, pretend.pauses)
        assertNull(SleepTimer.state.value)
        assertEquals(1f, pretend.volume)
        assertFalse(pretend.stopsAfterSong)
        scope.cancel()
    }
}
