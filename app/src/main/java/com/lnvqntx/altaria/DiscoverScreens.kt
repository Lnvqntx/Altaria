package com.lnvqntx.altaria

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/** How close to the end to scroll before the next page is fetched. */
private const val LOAD_AHEAD = 8

@Composable
fun DiscoverScreen(
    discover: DiscoverViewModel,
    actions: SongActions,
    onArtist: (String) -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        Header(stringResource(R.string.discover))
        SearchField(
            query = discover.query,
            hint = stringResource(R.string.search_audius),
            onSearch = discover::search,
        )
        val search = discover.search
        if (search != null) {
            key(search) { SearchResults(search, actions, onArtist) }
        } else {
            GenreChips(discover.genre, onChoose = discover::chooseGenre)
            key(discover.trending) {
                PagedSongs(
                    songs = discover.trending,
                    actions = actions,
                    emptyText = stringResource(R.string.no_trending),
                ) {
                    item { SectionTitle(stringResource(R.string.trending)) }
                }
            }
        }
    }
}

@Composable
private fun GenreChips(current: String?, onChoose: (String?) -> Unit) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(listOf(null) + Audius.Genres) { genre ->
            AppChip(
                genre ?: stringResource(R.string.all_genres),
                selected = genre == current,
                onClick = { onChoose(genre) },
            )
        }
    }
}

@Composable
private fun SearchResults(
    search: DiscoverSearch,
    actions: SongActions,
    onArtist: (String) -> Unit,
) {
    val artistRow = rememberLazyListState()
    LoadWhenNeeded(search.artists, artistRow)
    PagedSongs(
        songs = search.songs,
        actions = actions,
        emptyText = stringResource(R.string.no_results),
        onRetry = {
            if (search.artists.hasFailed) search.artists.retry()
        },
    ) {
        if (search.artists.items.isNotEmpty()) {
            item { SectionTitle(stringResource(R.string.artists)) }
            item {
                LazyRow(state = artistRow, contentPadding = PaddingValues(horizontal = 12.dp)) {
                    items(search.artists.items, key = { it.id }) { artist ->
                        ArtistBubble(artist, onClick = { onArtist(artist.id) })
                    }
                }
            }
        }
        if (search.songs.items.isNotEmpty()) {
            item { SectionTitle(stringResource(R.string.songs)) }
        }
    }
}

@Composable
private fun ArtistBubble(artist: AudiusArtist, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .width(96.dp)
            .clip(RoundedCornerShape(20.dp))
            .clickable(onClick = onClick)
            .padding(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        ArtistPicture(artist, Modifier.size(72.dp))
        Text(
            text = artist.name,
            style = MaterialTheme.typography.bodySmall,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun AudiusArtistScreen(
    discover: DiscoverViewModel,
    artistId: String,
    actions: SongActions,
    onBack: () -> Unit,
) {
    val page = remember(artistId) { discover.artistPage(artistId) }
    LaunchedEffect(page) { discover.loadArtist(page) }
    val listState = rememberLazyListState()
    val artist = page.artist
    val songs = page.songs.items
    val name = artist?.name.orEmpty()
    DetailPage(
        title = name,
        tint = songs.firstOrNull()?.let { tintOf(it) } ?: LocalSky.current.glow,
        listState = listState,
        onBack = onBack,
    ) {
        PagedSongs(
            songs = page.songs,
            actions = actions,
            emptyText = stringResource(R.string.no_artist_songs),
            listState = listState,
            onRetry = { discover.loadArtist(page) },
        ) {
            if (artist != null) {
                item {
                    DetailHeader(
                        listState,
                        name,
                        listOfNotNull(
                            "@${artist.handle}",
                            // Only known for certain once the last page is in.
                            if (page.songs.isComplete && songs.isNotEmpty()) songsAndLength(songs) else null,
                        ),
                        onPlay = { actions.onPlayAll(songs, false) },
                        onShuffle = { actions.onPlayAll(songs, true) },
                        canPlay = songs.isNotEmpty(),
                    ) { ArtistPicture(artist, it) }
                }
            }
        }
    }
}

/** Songs that load as they are scrolled, under whatever [top] adds. */
@Composable
private fun PagedSongs(
    songs: PagedList<Song>,
    actions: SongActions,
    emptyText: String,
    listState: LazyListState = rememberLazyListState(),
    onRetry: () -> Unit = {},
    top: LazyListScope.() -> Unit,
) {
    LoadWhenNeeded(songs, listState)
    LazyColumn(Modifier.fillMaxSize(), state = listState) {
        top()
        itemsIndexed(songs.items, key = { _, song -> song.id }) { index, song ->
            SongRow(song, actions, onClick = { actions.onPlay(songs.items, index) })
        }
        item {
            when {
                songs.hasFailed -> AudiusProblem(
                    onRetry = {
                        songs.retry()
                        onRetry()
                    },
                )
                songs.items.isEmpty() && songs.isComplete -> Text(
                    text = emptyText,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(32.dp),
                )
                songs.items.isEmpty() -> PlaceholderRows()
                !songs.isComplete -> Box(
                    Modifier
                        .fillMaxWidth()
                        .padding(24.dp),
                    contentAlignment = Alignment.Center,
                ) { CircularProgressIndicator() }
            }
        }
    }
}

@Composable
private fun LoadWhenNeeded(list: PagedList<*>, listState: LazyListState) {
    LaunchedEffect(list, listState) {
        snapshotFlow {
            val last = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            // Also runs again when a page arrives, in case it did not fill the screen.
            val needed = last + LOAD_AHEAD >= list.items.size && !list.isLoading
            needed to list.items.size
        }.collect { (needed, _) -> if (needed) list.loadMore() }
    }
}

@Composable
private fun AudiusProblem(onRetry: () -> Unit) {
    val context = LocalContext.current
    val online = remember { isOnline(context) }
    CloudNotice(stringResource(if (online) R.string.audius_down else R.string.offline)) {
        Button(onClick = onRetry) { Text(stringResource(R.string.try_again)) }
    }
}
