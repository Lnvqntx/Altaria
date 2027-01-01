package com.lnvqntx.altaria

import android.text.format.DateUtils
import androidx.annotation.DrawableRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

/** What every song row needs, whichever list it is in. */
class SongActions(
    val currentId: Long?,
    val likedIds: Set<Long>,
    val onPlay: (List<Song>, Int) -> Unit,
    val onLike: (Song) -> Unit,
    val onPlayNext: (Song) -> Unit,
    val onAddToQueue: (Song) -> Unit,
    val onAddToPlaylist: (Song) -> Unit,
    val onViewArtist: (AudiusInfo) -> Unit,
    val onViewOnAudius: (AudiusInfo) -> Unit,
)

@Composable
fun SongList(
    songs: List<Song>,
    actions: SongActions,
    listState: LazyListState = rememberLazyListState(),
) {
    LazyColumn(Modifier.fillMaxSize(), state = listState) {
        itemsIndexed(songs, key = { _, song -> song.id }) { index, song ->
            SongRow(song, actions, onClick = { actions.onPlay(songs, index) })
        }
    }
}

/** [onRemove] is for playlists; [dragHandle] goes at the start of the row. */
@Composable
fun SongRow(
    song: Song,
    actions: SongActions,
    onClick: () -> Unit,
    onRemove: (() -> Unit)? = null,
    dragHandle: @Composable () -> Unit = {},
) {
    TwoLineRow(
        title = song.title,
        subtitle = "${formatTime(song.durationMs)} · ${song.artist}",
        isCurrent = song.id == actions.currentId,
        onClick = onClick,
        leading = {
            dragHandle()
            RowArt(song)
        },
    ) {
        LikeButton(song.id in actions.likedIds, onClick = { actions.onLike(song) })
        OverflowMenu(song.title) { close ->
            MenuItem(R.string.play_next) { close(); actions.onPlayNext(song) }
            MenuItem(R.string.add_to_queue) { close(); actions.onAddToQueue(song) }
            MenuItem(R.string.add_to_playlist) { close(); actions.onAddToPlaylist(song) }
            song.audius?.let { audius ->
                MenuItem(R.string.view_artist) { close(); actions.onViewArtist(audius) }
                MenuItem(R.string.view_on_audius) { close(); actions.onViewOnAudius(audius) }
            }
            if (onRemove != null) {
                MenuItem(R.string.remove_from_playlist) { close(); onRemove() }
            }
        }
    }
}

/** A cover sized for the start of a row. */
@Composable
fun RowArt(song: Song) {
    SongArt(
        song,
        Modifier
            .padding(start = 8.dp)
            .size(48.dp),
    )
}

@Composable
fun TwoLineRow(
    title: String,
    subtitle: String,
    isCurrent: Boolean = false,
    onClick: () -> Unit,
    leading: @Composable () -> Unit = {},
    trailing: @Composable () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(if (isCurrent) colors.primary.copy(alpha = 0.14f) else Color.Transparent)
            .clickable(onClick = onClick)
            .heightIn(min = 68.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        leading()
        Column(
            Modifier
                .weight(1f)
                .padding(start = 12.dp, top = 8.dp, bottom = 8.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = if (isCurrent) colors.primary else colors.onBackground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        trailing()
    }
}

/** A list whose rows can be dragged by their handle. [onMoved] runs once, when a row is dropped. */
@Composable
fun <T> ReorderableList(
    items: List<T>,
    key: (T) -> Any,
    onMoved: (item: T, newIndex: Int, newOrder: List<T>) -> Unit,
    listState: LazyListState = rememberLazyListState(),
    row: @Composable (item: T, dragHandle: @Composable () -> Unit) -> Unit,
) {
    // The order on screen, which runs ahead of [items] during a drag.
    var shown by remember { mutableStateOf(items) }
    LaunchedEffect(items) { shown = items }
    val currentOnMoved by rememberUpdatedState(onMoved)

    val reorderState = rememberReorderableLazyListState(listState) { from, to ->
        if (from.index in shown.indices && to.index in shown.indices) {
            shown = shown.moved(from.index, to.index)
        }
    }
    LazyColumn(Modifier.fillMaxSize(), state = listState) {
        items(shown, key = key) { item ->
            ReorderableItem(reorderState, key = key(item)) {
                row(item) {
                    IconButton(
                        onClick = {},
                        modifier = Modifier.draggableHandle(
                            onDragStopped = {
                                val newIndex = shown.indexOfFirst { key(it) == key(item) }
                                if (newIndex >= 0) currentOnMoved(item, newIndex, shown)
                            },
                        ),
                    ) {
                        AppIcon(R.drawable.ic_drag, stringResource(R.string.reorder))
                    }
                }
            }
        }
    }
}

val MenuShape = RoundedCornerShape(20.dp)

/** The three-dot button of the row called [name]. */
@Composable
fun OverflowMenu(name: String, items: @Composable (close: () -> Unit) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) {
            AppIcon(R.drawable.ic_more, stringResource(R.string.more, name))
        }
        DropdownMenu(
            expanded = open,
            onDismissRequest = { open = false },
            shape = MenuShape,
        ) {
            items { open = false }
        }
    }
}

@Composable
fun MenuItem(label: Int, onClick: () -> Unit) {
    DropdownMenuItem(text = { Text(stringResource(label)) }, onClick = onClick)
}

@Composable
fun AppIcon(@DrawableRes icon: Int, description: String?) {
    Icon(painterResource(icon), contentDescription = description)
}

/** An empty screen: a faint cloud with [text] under it, and room for a button. */
@Composable
fun CloudMessage(text: String, button: @Composable () -> Unit = {}) {
    CloudNotice(
        text,
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        button,
    )
}

/** The same, but only as tall as it needs to be, for inside a list. */
@Composable
fun CloudNotice(
    text: String,
    modifier: Modifier = Modifier.fillMaxWidth(),
    button: @Composable () -> Unit = {},
) {
    val cloud = LocalSky.current.cloud
    val note = LocalSky.current.middle
    Column(
        modifier.padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(20.dp, Alignment.CenterVertically),
    ) {
        Canvas(Modifier.size(width = 150.dp, height = 110.dp)) {
            drawCloudAndNote(cloud.copy(alpha = 0.55f), note)
        }
        Text(
            text = text,
            style = MaterialTheme.typography.bodyLarge,
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(max = 320.dp),
        )
        button()
    }
}

fun formatTime(ms: Long): String = DateUtils.formatElapsedTime(ms / 1000)
