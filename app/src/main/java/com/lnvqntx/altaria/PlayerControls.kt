package com.lnvqntx.altaria

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import androidx.media3.common.Player
import kotlinx.coroutines.launch

/** An icon button that lights up while [active]. */
@Composable
fun ControlButton(
    @DrawableRes icon: Int,
    @StringRes label: Int,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    active: Boolean = false,
    iconSize: Dp = 24.dp,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val color = if (active) colors.primary else colors.onSurface
    IconButton(onClick = onClick, enabled = enabled, modifier = modifier) {
        Icon(
            painterResource(icon),
            contentDescription = stringResource(label),
            tint = if (enabled) color else color.copy(alpha = 0.38f),
            modifier = Modifier.size(iconSize),
        )
    }
}

@Composable
fun ShuffleButton(state: PlayerState) = ControlButton(
    R.drawable.ic_shuffle,
    if (state.shuffle) R.string.shuffle_on else R.string.shuffle_off,
    active = state.shuffle,
    onClick = state::toggleShuffle,
)

@Composable
fun RepeatButton(state: PlayerState) {
    val (icon, label) = when (state.repeatMode) {
        Player.REPEAT_MODE_ONE -> R.drawable.ic_repeat_one to R.string.repeat_one
        Player.REPEAT_MODE_ALL -> R.drawable.ic_repeat to R.string.repeat_all
        else -> R.drawable.ic_repeat to R.string.repeat_off
    }
    ControlButton(
        icon,
        label,
        active = state.repeatMode != Player.REPEAT_MODE_OFF,
        onClick = state::cycleRepeat,
    )
}

/** A heart that pops when a song is liked. */
@Composable
fun LikeButton(liked: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val scope = rememberCoroutineScope()
    val view = LocalView.current
    val pop = remember { Animatable(1f) }
    IconButton(
        onClick = {
            view.vibrateForLike()
            if (!liked) {
                scope.launch {
                    pop.animateTo(1.4f, tween(110))
                    pop.animateTo(1f, spring(dampingRatio = 0.4f, stiffness = Spring.StiffnessMediumLow))
                }
            }
            onClick()
        },
        modifier = modifier,
    ) {
        Icon(
            painterResource(if (liked) R.drawable.ic_favorite else R.drawable.ic_favorite_border),
            contentDescription = stringResource(if (liked) R.string.unlike else R.string.like),
            tint = with(MaterialTheme.colorScheme) { if (liked) primary else onSurfaceVariant },
            modifier = Modifier.graphicsLayer {
                scaleX = pop.value
                scaleY = pop.value
            },
        )
    }
}

@Composable
fun PlayPauseButton(showPlay: Boolean, size: Dp, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val label = stringResource(if (showPlay) R.string.play else R.string.pause)
    val toPause by animateFloatAsState(if (showPlay) 0f else 1f, tween(260), label = "play to pause")
    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(colors.primary)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        val path = remember { Path() }
        Canvas(Modifier.size(size * 0.56f)) {
            val unit = this.size.width / 24f
            path.rewind()
            for ((play, pause) in PlayToPause) {
                for (corner in 0..3) {
                    val x = lerp(play[corner * 2], pause[corner * 2], toPause) * unit
                    val y = lerp(play[corner * 2 + 1], pause[corner * 2 + 1], toPause) * unit
                    if (corner == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                path.close()
            }
            drawPath(path, colors.onPrimary)
        }
    }
}

/** The play triangle cut in two, and the pause bar each half turns into. Corners as x, y pairs. */
private val PlayToPause = listOf(
    floatArrayOf(8f, 5f, 13.6f, 8.5f, 13.6f, 15.5f, 8f, 19f) to
        floatArrayOf(6f, 5f, 10f, 5f, 10f, 19f, 6f, 19f),
    floatArrayOf(13.4f, 8.4f, 19f, 12f, 19f, 12f, 13.4f, 15.6f) to
        floatArrayOf(14f, 5f, 18f, 5f, 18f, 19f, 14f, 19f),
)

/** [times] gets the position on the slider, which follows the finger during a drag. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SeekBar(state: PlayerState, modifier: Modifier = Modifier, times: @Composable (Long) -> Unit = {}) {
    // While a finger is on the slider it shows the finger's position, not the song's.
    var dragged by remember(state.song?.id) { mutableStateOf<Float?>(null) }
    val duration = state.durationMs.coerceAtLeast(1).toFloat()
    val position = (dragged ?: state.positionMs.toFloat()).coerceIn(0f, duration)
    val label = stringResource(R.string.seek)
    val color = MaterialTheme.colorScheme.primary
    val trackColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.22f)

    Slider(
        value = position,
        onValueChange = { dragged = it },
        onValueChangeFinished = {
            dragged?.let { state.seekTo(it.toLong()) }
            dragged = null
        },
        valueRange = 0f..duration,
        enabled = state.durationMs > 0,
        thumb = {
            Box(
                Modifier
                    .size(14.dp)
                    .background(color, CircleShape),
            )
        },
        track = { slider ->
            Canvas(
                Modifier
                    .fillMaxWidth()
                    .height(4.dp),
            ) {
                val played = slider.value / slider.valueRange.endInclusive * size.width
                fun line(until: Float, lineColor: Color) = drawLine(
                    lineColor,
                    Offset(0f, center.y),
                    Offset(until, center.y),
                    strokeWidth = size.height,
                    cap = StrokeCap.Round,
                )
                line(size.width, trackColor)
                line(played, color)
            }
        },
        modifier = modifier.semantics { contentDescription = label },
    )
    times(position.toLong())
}
