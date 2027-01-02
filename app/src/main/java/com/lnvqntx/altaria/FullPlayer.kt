package com.lnvqntx.altaria

import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.FloatState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

const val PLAYER_CLOUD_STRENGTH = 0.65f

private const val FLING_DP_PER_SECOND = 400
private val SleepMinutes = listOf(15, 30, 60)

/** How far the full-screen player is pulled up: 0 is closed, 1 fills the screen. */
@Stable
class PlayerSheetState(private val scope: CoroutineScope, startOpen: Boolean) {
    var isOpen by mutableStateOf(startOpen)
        private set
    private val progress = Animatable(if (startOpen) 1f else 0f).apply { updateBounds(0f, 1f) }

    /** Changes on every frame of a swipe, so read it only while drawing. */
    val fraction: Float get() = progress.value
    val isVisible by derivedStateOf { progress.value > 0f }
    val coversScreen by derivedStateOf { progress.value >= 1f }

    fun open() = settleAt(true)

    fun close() = settleAt(false)

    fun dragBy(fractionUp: Float) {
        scope.launch { progress.snapTo(progress.value + fractionUp) }
    }

    /** A flick decides by its direction; a slow drag has to go a fifth of the way. */
    fun release(flingUp: Boolean?) {
        scope.launch { settleAt(flingUp ?: if (isOpen) fraction > 0.8f else fraction > 0.2f) }
    }

    private fun settleAt(open: Boolean) {
        isOpen = open
        scope.launch {
            progress.animateTo(
                if (open) 1f else 0f,
                spring(stiffness = Spring.StiffnessMediumLow, visibilityThreshold = 0.0005f),
            )
        }
    }
}

@Composable
fun rememberPlayerSheetState(): PlayerSheetState {
    val scope = rememberCoroutineScope()
    return rememberSaveable(
        saver = Saver(save = { it.isOpen }, restore = { PlayerSheetState(scope, it) }),
    ) { PlayerSheetState(scope, startOpen = false) }
}

/** Lets a vertical swipe pull the full-screen player up or down. */
fun Modifier.playerSheetDrag(sheet: PlayerSheetState): Modifier = composed {
    val resources = LocalContext.current.resources
    val screenHeight = LocalView.current.rootView.height
        .takeIf { it > 0 } ?: resources.displayMetrics.heightPixels
    val fling = FLING_DP_PER_SECOND * resources.displayMetrics.density
    draggable(
        state = rememberDraggableState { sheet.dragBy(-it / screenHeight) },
        orientation = Orientation.Vertical,
        onDragStopped = { velocity ->
            sheet.release(
                when {
                    velocity < -fling -> true
                    velocity > fling -> false
                    else -> null
                },
            )
        },
    )
}

@Composable
fun FullPlayer(
    state: PlayerState,
    song: Song,
    liked: Boolean,
    actions: SongActions,
    onQueue: () -> Unit,
    sheet: PlayerSheetState,
    tiles: List<ImageBitmap>,
    drift: FloatState,
) {
    val onLike = { actions.onLike(song) }
    var showLyrics by rememberSaveable { mutableStateOf(false) }
    val sky = LocalSky.current
    val art = rememberArt(song)
    val tint by animateColorAsState(
        (art?.tint ?: coverTint(song.id)).asNightTint(),
        tween(900),
        label = "tint",
    )
    Surface(
        color = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier
            .fillMaxSize()
            // Before the layer that moves, or the swipe would be measured against itself.
            .playerSheetDrag(sheet)
            // Keeps taps from reaching the list underneath.
            .pointerInput(Unit) { detectTapGestures { } }
            .graphicsLayer { translationY = (1 - sheet.fraction) * size.height },
    ) {
        SkyBackground(
            tiles,
            drift,
            top = lerp(sky.top, tint, 0.55f),
            middle = lerp(sky.middle, tint, 0.65f),
            bottom = lerp(sky.bottom, tint, 0.30f),
            cloudStrength = PLAYER_CLOUD_STRENGTH,
        )
        BoxWithConstraints(
            Modifier
                .fillMaxSize()
                .safeDrawingPadding(),
        ) {
            val wide = maxWidth > maxHeight
            Column(Modifier.fillMaxSize()) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    ControlButton(R.drawable.ic_down, R.string.close_player, onClick = sheet::close)
                    Row {
                        ControlButton(
                            R.drawable.ic_lyrics,
                            if (showLyrics) R.string.hide_lyrics else R.string.lyrics,
                            active = showLyrics,
                            onClick = { showLyrics = !showLyrics },
                        )
                        SleepTimerButton()
                        ControlButton(R.drawable.ic_queue, R.string.queue, onClick = onQueue)
                        OverflowMenu(song.title) { close -> SongLinks(song, actions, close) }
                    }
                }
                if (wide) {
                    Row(
                        Modifier
                            .weight(1f)
                            .padding(start = 32.dp, end = 32.dp, bottom = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(32.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ArtOrLyrics(state, song, showLyrics, Modifier.weight(0.8f))
                        PlayerPanel(state, liked, onLike, Modifier.weight(1.2f))
                    }
                } else {
                    ArtOrLyrics(
                        state,
                        song,
                        showLyrics,
                        Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .padding(horizontal = 32.dp, vertical = 16.dp),
                    )
                    PlayerPanel(
                        state,
                        liked,
                        onLike,
                        Modifier.padding(start = 24.dp, end = 24.dp, bottom = 32.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun ArtOrLyrics(state: PlayerState, song: Song, showLyrics: Boolean, modifier: Modifier) {
    Crossfade(showLyrics, modifier, animationSpec = tween(350), label = "lyrics") { lyrics ->
        if (lyrics) {
            LyricsPane(state, song, Modifier.fillMaxSize())
        } else {
            PlayerArt(state, song, Modifier.fillMaxSize())
        }
    }
}

@Composable
private fun SleepTimerButton() {
    val sleep by SleepTimer.state.collectAsStateWithLifecycle()
    var open by remember { mutableStateOf(false) }
    Box {
        ControlButton(
            R.drawable.ic_moon,
            if (sleep == null) R.string.sleep_timer else R.string.sleep_timer_on,
            active = sleep != null,
            onClick = { open = true },
        )
        DropdownMenu(open, onDismissRequest = { open = false }, shape = MenuShape) {
            val current = sleep
            Text(
                text = when (current) {
                    null -> stringResource(R.string.sleep_timer)
                    is Sleep.At -> stringResource(
                        R.string.sleep_stops_in,
                        (current.remainingMs / 60_000 + 1).toInt(),
                    )
                    Sleep.EndOfSong -> stringResource(R.string.sleep_stops_after_song)
                },
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            )
            for (minutes in SleepMinutes) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.minutes, minutes)) },
                    onClick = {
                        open = false
                        SleepTimer.startMinutes(minutes)
                    },
                )
            }
            MenuItem(R.string.sleep_end_of_song) { open = false; SleepTimer.stopAfterSong() }
            if (current != null) {
                MenuItem(R.string.sleep_off) { open = false; SleepTimer.turnOff() }
            }
        }
    }
}

/** Swiping left plays the next song, and right the one before. */
@Composable
private fun PlayerArt(state: PlayerState, song: Song, modifier: Modifier) {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val shift = remember { Animatable(0f) }
    var width by remember { mutableIntStateOf(1) }
    var isSwiping by remember { mutableStateOf(false) }
    val fling = FLING_DP_PER_SECOND * context.resources.displayMetrics.density

    // So that a swipe does not bring in an empty picture.
    LaunchedEffect(state.currentIndex, state.queue) {
        for (index in listOf(state.currentIndex + 1, state.currentIndex - 1)) {
            state.queue.getOrNull(index)?.let { ArtCache.loadSmall(context, it.song) }
        }
    }

    suspend fun release(velocity: Float) {
        val goNext = shift.value < 0 && (velocity < -fling || shift.value < -width * 0.3f) && state.hasNext
        val goBack = shift.value > 0 && (velocity > fling || shift.value > width * 0.3f) && state.hasPrevious
        if (!goNext && !goBack) {
            shift.animateTo(0f, spring(stiffness = Spring.StiffnessMediumLow))
            return
        }
        val side = if (goNext) -1 else 1
        isSwiping = true
        try {
            shift.animateTo(side * width * 1.2f, tween(160))
            val before = state.currentIndex
            if (goNext) state.next() else state.previousSong()
            // The player answers a moment later.
            withTimeoutOrNull(500) { snapshotFlow { state.currentIndex }.first { it != before } }
            shift.snapTo(-side * width * 1.2f)
            shift.animateTo(0f, spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessMediumLow))
        } finally {
            isSwiping = false
        }
    }

    val scale by animateFloatAsState(
        if (state.showPlay) 0.88f else 1f,
        spring(dampingRatio = 0.7f, stiffness = Spring.StiffnessLow),
        label = "art size",
    )
    Box(
        modifier.onSizeChanged { width = it.width }.draggable(
            state = rememberDraggableState { change -> scope.launch { shift.snapTo(shift.value + change) } },
            orientation = Orientation.Horizontal,
            enabled = !isSwiping,
            onDragStopped = { velocity -> scope.launch { release(velocity) } },
        ),
        contentAlignment = Alignment.Center,
    ) {
        Crossfade(
            song,
            Modifier.graphicsLayer { translationX = shift.value },
            animationSpec = if (isSwiping) snap() else tween(500),
            label = "art",
        ) { shown ->
            LargeSongArt(
                shown,
                Modifier
                    .aspectRatio(1f)
                    .graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                    },
            )
        }
    }
}

@Composable
private fun PlayerPanel(
    state: PlayerState,
    liked: Boolean,
    onLike: () -> Unit,
    modifier: Modifier,
) {
    Column(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(
                Modifier
                    .weight(1f)
                    .padding(start = 8.dp),
            ) {
                Text(
                    text = state.title,
                    style = MaterialTheme.typography.headlineSmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = state.artist,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            LikeButton(liked, onLike)
        }
        Spacer(Modifier.height(12.dp))
        SeekBar(state, Modifier.padding(horizontal = 8.dp)) { position ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(formatTime(position), style = MaterialTheme.typography.labelMedium)
                Text(formatTime(state.durationMs), style = MaterialTheme.typography.labelMedium)
            }
        }
        Spacer(Modifier.height(12.dp))
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ShuffleButton(state)
            ControlButton(
                R.drawable.ic_previous,
                R.string.previous,
                iconSize = 36.dp,
                onClick = state::previous,
            )
            PlayPauseButton(state.showPlay, size = 72.dp, onClick = state::playPause)
            ControlButton(
                R.drawable.ic_next,
                R.string.next,
                enabled = state.hasNext,
                iconSize = 36.dp,
                onClick = state::next,
            )
            RepeatButton(state)
        }
    }
}
