package com.lnvqntx.altaria

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** How much of a page's header, its first item, has been scrolled away: from 0 to 1. */
private fun LazyListState.headerGone(): Float {
    if (firstVisibleItemIndex > 0) return 1f
    val height = layoutInfo.visibleItemsInfo.firstOrNull()?.size ?: return 0f
    return (firstVisibleItemScrollOffset / height.toFloat()).coerceIn(0f, 1f)
}

/**
 * The frame of an artist, album or playlist page. The colour of the cover glows behind the header,
 * and the title moves into the top bar once the header is scrolled away. [list] has to use
 * [listState] and start with a [DetailHeader].
 */
@Composable
fun DetailPage(
    title: String,
    tint: Color,
    listState: LazyListState,
    onBack: () -> Unit,
    menu: @Composable () -> Unit = {},
    list: @Composable () -> Unit,
) {
    val glow = tint.asNightTint()
    Column(
        Modifier
            .fillMaxSize()
            .drawBehind {
                // Starts above the page, to fill the space behind the clock too.
                val start = -120.dp.toPx()
                val end = 380.dp.toPx()
                drawRect(
                    Brush.verticalGradient(
                        listOf(glow.copy(alpha = 0.85f), Color.Transparent),
                        startY = start,
                        endY = end,
                    ),
                    topLeft = Offset(-size.width, start),
                    size = Size(size.width * 3, end - start),
                    alpha = 1f - 0.6f * listState.headerGone(),
                )
            },
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                AppIcon(R.drawable.ic_back, stringResource(R.string.back))
            }
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 8.dp)
                    .graphicsLayer { alpha = ((listState.headerGone() - 0.6f) / 0.25f).coerceIn(0f, 1f) },
            )
            menu()
        }
        list()
    }
}

/** The big cover, which shrinks as the page is scrolled, with the details and buttons below. */
@Composable
fun DetailHeader(
    listState: LazyListState,
    title: String,
    details: List<String>,
    onPlay: () -> Unit,
    onShuffle: () -> Unit,
    canPlay: Boolean,
    cover: @Composable (Modifier) -> Unit,
) {
    val artSize = minOf(232.dp, (LocalConfiguration.current.screenHeightDp * 0.34f).dp)
    Column(
        Modifier
            .fillMaxWidth()
            .padding(start = 24.dp, end = 24.dp, bottom = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        cover(
            Modifier
                .padding(top = 4.dp)
                .size(artSize)
                .graphicsLayer {
                    // Shrinks by as much as is scrolled, so its top stays in view.
                    val left = if (listState.firstVisibleItemIndex > 0) {
                        0f
                    } else {
                        (1f - listState.firstVisibleItemScrollOffset / size.height).coerceIn(0f, 1f)
                    }
                    transformOrigin = TransformOrigin(0.5f, 1f)
                    scaleX = left
                    scaleY = left
                    alpha = (left * 2f).coerceAtMost(1f)
                },
        )
        Spacer(Modifier.height(20.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.headlineMedium,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        for (line in details) {
            Text(
                text = line,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
        PlayButtons(onPlay, onShuffle, canPlay, Modifier.padding(top = 18.dp))
    }
}

@Composable
fun PlayButtons(
    onPlay: () -> Unit,
    onShuffle: () -> Unit,
    enabled: Boolean,
    modifier: Modifier = Modifier,
) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Button(onClick = onPlay, enabled = enabled, modifier = Modifier.width(136.dp)) {
            ButtonLabel(R.drawable.ic_play, stringResource(R.string.play))
        }
        FilledTonalButton(onClick = onShuffle, enabled = enabled, modifier = Modifier.width(136.dp)) {
            ButtonLabel(R.drawable.ic_shuffle, stringResource(R.string.shuffle))
        }
    }
}

@Composable
private fun ButtonLabel(icon: Int, text: String) {
    Icon(painterResource(icon), contentDescription = null, Modifier.size(20.dp))
    Spacer(Modifier.size(ButtonDefaults.IconSpacing))
    Text(text, maxLines = 1)
}

/** "12 songs · 48 min" */
@Composable
fun songsAndLength(songs: List<Song>): String = if (songs.isEmpty()) {
    songCount(0)
} else {
    "${songCount(songs.size)} · ${lengthText(songs.sumOf { it.durationMs })}"
}

@Composable
fun lengthText(ms: Long): String {
    val minutes = ((ms + 30_000) / 60_000).toInt()
    return if (minutes < 60) {
        stringResource(R.string.minutes, minutes.coerceAtLeast(1))
    } else {
        stringResource(R.string.hours_minutes, minutes / 60, minutes % 60)
    }
}

/** A page with a fixed list of songs: an album, an artist or the liked songs. */
@Composable
private fun SongsPage(
    title: String,
    kind: String,
    songs: List<Song>,
    tint: Color,
    actions: SongActions,
    onBack: () -> Unit,
    numbered: Boolean = false,
    belowHeader: LazyListScope.() -> Unit = {},
    cover: @Composable (Modifier) -> Unit,
) {
    val listState = rememberLazyListState()
    DetailPage(title, tint, listState, onBack) {
        LazyColumn(Modifier.fillMaxSize(), state = listState) {
            item {
                DetailHeader(
                    listState,
                    title,
                    listOf(kind, songsAndLength(songs)),
                    onPlay = { actions.onPlayAll(songs, false) },
                    onShuffle = { actions.onPlayAll(songs, true) },
                    canPlay = songs.isNotEmpty(),
                    cover = cover,
                )
            }
            belowHeader()
            itemsIndexed(songs, key = { _, song -> song.id }) { index, song ->
                SongRow(
                    song,
                    actions,
                    onClick = { actions.onPlay(songs, index) },
                    number = if (numbered) index + 1 else null,
                )
            }
        }
    }
}

@Composable
fun LikedPage(songs: List<Song>, actions: SongActions, onBack: () -> Unit) {
    SongsPage(
        title = stringResource(R.string.liked_songs),
        kind = stringResource(R.string.playlist),
        songs = songs,
        tint = MaterialTheme.colorScheme.secondaryContainer,
        actions = actions,
        onBack = onBack,
    ) { LikedCover(it, corner = 24.dp) }
}

@Composable
fun AlbumPage(album: Album, actions: SongActions, onBack: () -> Unit) {
    SongsPage(
        title = album.title,
        kind = "${stringResource(R.string.album)} · ${artistOf(album)}",
        songs = album.songs,
        tint = tintOf(album.songs[0]),
        actions = actions,
        onBack = onBack,
        numbered = true,
    ) { CardArt(album.songs[0], it, corner = 24.dp) }
}

@Composable
fun ArtistPage(
    artist: Artist,
    albums: List<Album>,
    actions: SongActions,
    onAlbum: (Album) -> Unit,
    onBack: () -> Unit,
) {
    SongsPage(
        title = artist.name,
        kind = stringResource(R.string.artist),
        songs = artist.songs,
        tint = tintOf(artist.songs[0]),
        actions = actions,
        onBack = onBack,
        belowHeader = {
            if (albums.isNotEmpty()) {
                item {
                    RowTitle(stringResource(R.string.albums))
                    CardRow(albums, key = { it.id }) { album ->
                        Card(
                            title = album.title,
                            subtitle = songCount(album.songs.size),
                            onClick = { onAlbum(album) },
                        ) { CardArt(album.songs[0], it) }
                    }
                    RowTitle(stringResource(R.string.songs))
                }
            }
        },
    ) { CardArt(artist.songs[0], it, corner = ROUND) }
}

/** More than half of any cover, so it makes a circle. */
val ROUND: Dp = 200.dp

@Composable
fun tintOf(song: Song): Color = rememberArt(song)?.tint ?: coverTint(song.id)

@Composable
fun artistOf(album: Album): String = album.artist ?: stringResource(R.string.various_artists)
