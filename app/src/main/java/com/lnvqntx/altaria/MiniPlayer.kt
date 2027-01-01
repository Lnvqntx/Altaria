package com.lnvqntx.altaria

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/** A small card that opens the full-screen player when tapped or swiped up. */
@Composable
fun MiniPlayer(
    state: PlayerState,
    songId: Long,
    liked: Boolean,
    onLike: () -> Unit,
    onQueue: () -> Unit,
    sheet: PlayerSheetState,
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.92f),
        shape = RoundedCornerShape(24.dp),
        modifier = Modifier
            .padding(horizontal = 8.dp)
            .fillMaxWidth()
            .playerSheetDrag(sheet)
            .clickable(
                onClickLabel = stringResource(R.string.open_player),
                onClick = sheet::open,
            ),
    ) {
        Column(Modifier.padding(start = 12.dp, top = 10.dp, end = 4.dp, bottom = 2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SongArt(songId, Modifier.size(48.dp))
                Column(
                    Modifier
                        .weight(1f)
                        .padding(start = 12.dp),
                ) {
                    Text(
                        text = state.title,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = state.artist,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                LikeButton(liked, onLike)
                ControlButton(R.drawable.ic_queue, R.string.queue, onClick = onQueue)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                SeekBar(
                    state,
                    Modifier
                        .weight(1f)
                        .padding(end = 4.dp),
                )
                ControlButton(R.drawable.ic_previous, R.string.previous, onClick = state::previous)
                PlayPauseButton(state.showPlay, size = 40.dp, onClick = state::playPause)
                ControlButton(
                    R.drawable.ic_next,
                    R.string.next,
                    enabled = state.hasNext,
                    onClick = state::next,
                )
            }
        }
    }
}
