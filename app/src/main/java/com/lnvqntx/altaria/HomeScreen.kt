package com.lnvqntx.altaria

import androidx.annotation.StringRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.util.Calendar

private val CardWidth = 140.dp

@StringRes
fun greetingAt(hour: Int): Int = when (hour) {
    in 5..11 -> R.string.good_morning
    in 12..16 -> R.string.good_afternoon
    in 17..22 -> R.string.good_evening
    else -> R.string.good_night
}

/** [notice] is shown under the greeting, for example to ask for access to the songs. */
@Composable
fun HomeScreen(
    library: LibraryViewModel,
    discover: DiscoverViewModel,
    actions: SongActions,
    onOpen: (Page) -> Unit,
    notice: (@Composable () -> Unit)?,
) {
    val rows by library.home.collectAsStateWithLifecycle()
    var hour by remember { mutableIntStateOf(Calendar.getInstance()[Calendar.HOUR_OF_DAY]) }
    LifecycleStartEffect(Unit) {
        hour = Calendar.getInstance()[Calendar.HOUR_OF_DAY]
        discover.loadHome()
        onStopOrDispose { }
    }
    val trending = discover.homeTrending
    val isTrendingLoading = trending.isLoading && trending.items.isEmpty()

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 24.dp),
    ) {
        item {
            Greeting(
                stringResource(greetingAt(hour)),
                isDay = hour in 5..16,
                onSettings = { onOpen(Page(PageKind.Settings)) },
            )
        }
        if (notice != null) item { notice() }
        val home = rows
        if (home == null) {
            item { PlaceholderHome() }
            return@LazyColumn
        }
        if (home.jumpBackIn.isNotEmpty()) {
            item { RowTitle(stringResource(R.string.jump_back_in)) }
            items(home.jumpBackIn.chunked(2)) { pair ->
                Row(
                    Modifier.padding(horizontal = 16.dp, vertical = 5.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    for (tile in pair) {
                        JumpCard(tile, { onOpen(tile.page) }, Modifier.weight(1f))
                    }
                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
        fun row(@StringRes title: Int, songs: List<Song>) {
            if (songs.isNotEmpty()) {
                item(key = title) {
                    RowTitle(stringResource(title))
                    SongCards(songs, actions)
                }
            }
        }
        row(R.string.recently_played, home.recentlyPlayed)
        row(R.string.most_played, home.mostPlayed)
        row(R.string.recently_added, home.recentlyAdded)
        if (isTrendingLoading) {
            item(key = R.string.trending) {
                RowTitle(stringResource(R.string.trending))
                PlaceholderCards()
            }
        } else {
            row(R.string.trending, trending.items)
        }
        if (home.isEmpty && trending.items.isEmpty() && !isTrendingLoading && notice == null) {
            item { CloudNotice(stringResource(R.string.home_empty)) }
        }
    }
}

@Composable
private fun Greeting(text: String, isDay: Boolean, onSettings: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = 20.dp, top = 12.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.headlineLarge.copy(fontWeight = FontWeight.Light),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .weight(1f)
                .semantics { heading() },
        )
        SunOrMoon(isDay, Modifier.size(48.dp))
        IconButton(onClick = onSettings) {
            AppIcon(R.drawable.ic_settings, stringResource(R.string.settings))
        }
    }
}

/** The sun by day and a crescent moon by night, with a soft glow. */
@Composable
private fun SunOrMoon(isDay: Boolean, modifier: Modifier) {
    val sky = LocalSky.current
    Canvas(modifier) {
        val radius = size.minDimension * 0.25f
        drawCircle(Brush.radialGradient(listOf(sky.glow.copy(alpha = 0.5f), Color.Transparent)))
        val disc = Path().apply { addOval(Rect(center, radius)) }
        if (!isDay) {
            val shadow = Path().apply {
                addOval(Rect(center + Offset(radius * 0.55f, -radius * 0.4f), radius * 0.92f))
            }
            disc.op(disc, shadow, PathOperation.Difference)
        }
        drawPath(disc, sky.cloud)
    }
}

/** The name of a row of cards. */
@Composable
fun RowTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleLarge,
        modifier = Modifier
            .padding(start = 20.dp, top = 24.dp, end = 20.dp, bottom = 10.dp)
            .semantics { heading() },
    )
}

@Composable
private fun JumpCard(tile: JumpTile, onClick: () -> Unit, modifier: Modifier) {
    val title = tile.title ?: stringResource(R.string.liked_songs)
    val cover = Modifier.size(60.dp)
    Row(
        modifier
            .clip(RoundedCornerShape(18.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.85f))
            .clickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        when (tile.page.kind) {
            PageKind.Liked -> LikedCover(cover, corner = 0.dp)
            PageKind.Playlist ->
                PlaylistCover(tile.page.key.toLong(), tile.songs, tile.photo, cover, corner = 0.dp)
            else -> CardArt(tile.songs[0], cover, corner = 0.dp, badge = false)
        }
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 10.dp),
        )
    }
}

@Composable
private fun SongCards(songs: List<Song>, actions: SongActions) {
    CardRow(songs, key = { it.id }) { song ->
        var menuOpen by remember { mutableStateOf(false) }
        Box {
            Card(
                title = song.title,
                subtitle = song.artist,
                isCurrent = song.id == actions.currentId,
                onClick = { actions.onPlay(songs, songs.indexOf(song)) },
                onLongClick = { menuOpen = true },
            ) { CardArt(song, it) }
            DropdownMenu(menuOpen, onDismissRequest = { menuOpen = false }, shape = MenuShape) {
                SongMenuItems(song, actions, close = { menuOpen = false })
            }
        }
    }
}

@Composable
fun <T> CardRow(items: List<T>, key: (T) -> Any, card: @Composable (T) -> Unit) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        items(items, key = key) { card(it) }
    }
}

/** A cover with two lines under it. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Card(
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    isCurrent: Boolean = false,
    /** Null fills the space there is. */
    width: Dp? = CardWidth,
    cover: @Composable (Modifier) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Column(
        Modifier
            .clip(RoundedCornerShape(24.dp))
            .combinedClickable(onLongClick = onLongClick, onClick = onClick)
            .padding(6.dp)
            .then(if (width != null) Modifier.width(width) else Modifier.fillMaxWidth()),
    ) {
        cover(
            Modifier
                .fillMaxWidth()
                .aspectRatio(1f),
        )
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            color = if (isCurrent) colors.primary else colors.onBackground,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 4.dp, top = 8.dp, end = 4.dp),
        )
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = colors.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
    }
}

@Composable
private fun PlaceholderCards() {
    Row(
        Modifier.padding(horizontal = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        repeat(3) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Placeholder(Modifier.size(CardWidth), corner = 18.dp)
                Placeholder(
                    Modifier
                        .width(100.dp)
                        .height(12.dp),
                )
            }
        }
    }
}

@Composable
private fun PlaceholderHome() {
    Column(
        Modifier.padding(top = 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        repeat(3) {
            Row(
                Modifier.padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                repeat(2) {
                    Placeholder(
                        Modifier
                            .weight(1f)
                            .height(60.dp),
                        corner = 18.dp,
                    )
                }
            }
        }
        Spacer(Modifier.height(16.dp))
        PlaceholderCards()
    }
}
