package com.lnvqntx.altaria

import android.text.format.DateUtils
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player

@Composable
fun MiniPlayer(state: PlayerState, liked: Boolean, onLike: () -> Unit, onQueue: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surface) {
        Column(
            modifier = Modifier
                .padding(start = 16.dp, top = 8.dp, end = 16.dp),
        ) {
            Text(
                text = state.title,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                LikeButton(liked, onLike, Modifier.weight(1f))
                ControlButton(
                    R.drawable.ic_shuffle,
                    if (state.shuffle) R.string.shuffle_on else R.string.shuffle_off,
                    active = state.shuffle,
                    onClick = state::toggleShuffle,
                )
                ControlButton(R.drawable.ic_previous, R.string.previous, onClick = state::previous)
                if (state.showPlay) {
                    ControlButton(R.drawable.ic_play, R.string.play, onClick = state::playPause)
                } else {
                    ControlButton(R.drawable.ic_pause, R.string.pause, onClick = state::playPause)
                }
                ControlButton(
                    R.drawable.ic_next,
                    R.string.next,
                    enabled = state.hasNext,
                    onClick = state::next,
                )
                when (state.repeatMode) {
                    Player.REPEAT_MODE_ONE -> ControlButton(
                        R.drawable.ic_repeat_one,
                        R.string.repeat_one,
                        active = true,
                        onClick = state::cycleRepeat,
                    )
                    else -> {
                        val all = state.repeatMode == Player.REPEAT_MODE_ALL
                        ControlButton(
                            R.drawable.ic_repeat,
                            if (all) R.string.repeat_all else R.string.repeat_off,
                            active = all,
                            onClick = state::cycleRepeat,
                        )
                    }
                }
                ControlButton(R.drawable.ic_queue, R.string.queue, onClick = onQueue)
            }
            SeekBar(state)
        }
    }
}

@Composable
private fun RowScope.ControlButton(
    @DrawableRes icon: Int,
    @StringRes label: Int,
    enabled: Boolean = true,
    active: Boolean = false,
    onClick: () -> Unit,
) {
    val color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
    // Equal shares of the row, so all the buttons fit on narrow phones.
    Box(
        modifier = Modifier
            .weight(1f)
            .height(48.dp)
            .clip(CircleShape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painterResource(icon),
            contentDescription = stringResource(label),
            tint = if (enabled) color else color.copy(alpha = 0.38f),
        )
    }
}

@Composable
private fun SeekBar(state: PlayerState) {
    // While a finger is on the slider it shows the finger's position, not the song's.
    var dragged by remember(state.songId) { mutableStateOf<Float?>(null) }
    val duration = state.durationMs.coerceAtLeast(1).toFloat()
    val position = (dragged ?: state.positionMs.toFloat()).coerceIn(0f, duration)
    val label = stringResource(R.string.seek)

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(formatTime(position.toLong()), style = MaterialTheme.typography.labelMedium)
        Slider(
            value = position,
            onValueChange = { dragged = it },
            onValueChangeFinished = {
                dragged?.let { state.seekTo(it.toLong()) }
                dragged = null
            },
            valueRange = 0f..duration,
            enabled = state.durationMs > 0,
            colors = SliderDefaults.colors(
                inactiveTrackColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.25f),
            ),
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 12.dp)
                .semantics { contentDescription = label },
        )
        Text(formatTime(state.durationMs), style = MaterialTheme.typography.labelMedium)
    }
}

fun formatTime(ms: Long): String = DateUtils.formatElapsedTime(ms / 1000)
