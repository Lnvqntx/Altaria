package com.lnvqntx.altaria

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@Composable
fun Header(
    title: String,
    onBack: (() -> Unit)? = null,
    actions: @Composable () -> Unit = {},
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) {
            IconButton(onClick = onBack) {
                AppIcon(R.drawable.ic_back, stringResource(R.string.back))
            }
        }
        Text(
            text = title,
            style = MaterialTheme.typography.headlineMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = if (onBack == null) 20.dp else 8.dp),
        )
        actions()
    }
}

enum class LibrarySection(@StringRes val label: Int) {
    Songs(R.string.songs),
    Liked(R.string.liked),
    Playlists(R.string.playlists),
    Artists(R.string.artists),
    Albums(R.string.albums),
}

/** [noAccess] takes the place of the songs on the phone when the app may not read them. */
@Composable
fun LibraryScreen(
    library: LibraryViewModel,
    actions: SongActions,
    onOpen: (Page) -> Unit,
    noAccess: (@Composable () -> Unit)?,
) {
    var section by rememberSaveable { mutableStateOf(LibrarySection.Songs) }
    var creating by rememberSaveable { mutableStateOf(false) }
    val results by library.results.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxSize()) {
        Header(stringResource(R.string.library)) {
            when (section) {
                LibrarySection.Songs -> SortMenu(results?.sort, onSort = library::sortBy)
                LibrarySection.Playlists -> IconButton(onClick = { creating = true }) {
                    AppIcon(R.drawable.ic_add, stringResource(R.string.new_playlist))
                }
                else -> Unit
            }
            IconButton(onClick = { onOpen(Page(PageKind.Settings)) }) {
                AppIcon(R.drawable.ic_settings, stringResource(R.string.settings))
            }
        }
        val chips = rememberLazyListState()
        LaunchedEffect(section) {
            // Brings one that is half off the screen into view.
            val shown = chips.layoutInfo.visibleItemsInfo.find { it.index == section.ordinal }
            val end = chips.layoutInfo.viewportEndOffset
            if (shown == null || shown.offset < 0 || shown.offset + shown.size > end) {
                chips.animateScrollToItem(section.ordinal)
            }
        }
        LazyRow(
            state = chips,
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(bottom = 4.dp),
        ) {
            items(LibrarySection.entries) { item ->
                AppChip(stringResource(item.label), item == section, onClick = { section = item })
            }
        }
        // Each list keeps its place while another one is open.
        val lists = rememberSaveableStateHolder()
        Crossfade(section, label = "section") { shown ->
            lists.SaveableStateProvider(shown.name) {
                when (shown) {
                    LibrarySection.Liked -> LikedList(library, actions)
                    LibrarySection.Playlists -> PlaylistList(library, onOpen)
                    LibrarySection.Songs -> if (noAccess != null) noAccess() else SongsList(library, actions)
                    LibrarySection.Artists -> if (noAccess != null) noAccess() else ArtistList(library, onOpen)
                    LibrarySection.Albums -> if (noAccess != null) noAccess() else AlbumGrid(library, onOpen)
                }
            }
        }
    }
    if (creating) {
        NameDialog(
            title = stringResource(R.string.new_playlist),
            onDismiss = { creating = false },
            onSave = { library.createPlaylist(it) },
        )
    }
}

/** One of several choices above a list. */
@Composable
fun AppChip(text: String, selected: Boolean, onClick: () -> Unit) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(text) },
        shape = CircleShape,
        colors = FilterChipDefaults.filterChipColors(
            labelColor = MaterialTheme.colorScheme.onSurface,
        ),
    )
}

@Composable
private fun SongsList(library: LibraryViewModel, actions: SongActions) {
    val results by library.results.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxSize()) {
        SearchField(
            query = library.query,
            hint = stringResource(R.string.search),
            onSearch = library::search,
        )
        val shown = results
        if (shown == null) {
            PlaceholderRows()
            return@Column
        }
        // A new search or sort starts at the top again.
        val listState = rememberSaveable(shown.query, shown.sort, saver = LazyListState.Saver) {
            LazyListState()
        }
        when {
            shown.songs.isNotEmpty() -> SongList(shown.songs, actions, listState)
            shown.query.isBlank() -> CloudMessage(stringResource(R.string.no_songs))
            else -> CloudMessage(stringResource(R.string.no_results))
        }
    }
}

@Composable
private fun LikedList(library: LibraryViewModel, actions: SongActions) {
    val liked by library.likedSongs.collectAsStateWithLifecycle()
    val songs = liked
    when {
        songs == null -> PlaceholderRows()
        songs.isEmpty() -> CloudMessage(stringResource(R.string.no_liked))
        else -> SongList(songs, actions)
    }
}

@Composable
private fun ArtistList(library: LibraryViewModel, onOpen: (Page) -> Unit) {
    val artists by library.artists.collectAsStateWithLifecycle()
    val shown = artists
    when {
        shown == null -> PlaceholderRows()
        shown.isEmpty() -> CloudMessage(stringResource(R.string.no_artists))
        else -> LazyColumn(Modifier.fillMaxSize()) {
            items(shown, key = { it.name }) { artist ->
                TwoLineRow(
                    title = artist.name,
                    subtitle = songCount(artist.songs.size),
                    onClick = { onOpen(Page(PageKind.Artist, artist.name)) },
                    leading = {
                        SongArt(
                            artist.songs[0],
                            Modifier
                                .padding(start = 8.dp)
                                .size(52.dp),
                            corner = ROUND,
                        )
                    },
                ) { }
            }
        }
    }
}

@Composable
private fun AlbumGrid(library: LibraryViewModel, onOpen: (Page) -> Unit) {
    val albums by library.albums.collectAsStateWithLifecycle()
    val shown = albums
    when {
        shown == null -> PlaceholderRows()
        shown.isEmpty() -> CloudMessage(stringResource(R.string.no_albums))
        else -> LazyVerticalGrid(
            GridCells.Adaptive(152.dp),
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            items(shown, key = { it.id }) { album ->
                Box(contentAlignment = Alignment.Center) {
                    Card(
                        title = album.title,
                        subtitle = artistOf(album),
                        onClick = { onOpen(Page(PageKind.Album, album.id.toString())) },
                        width = null,
                    ) { CardArt(album.songs[0], it) }
                }
            }
        }
    }
}

@Composable
fun SearchField(query: String, hint: String, onSearch: (String) -> Unit) {
    val fieldColor = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.75f)
    TextField(
        value = query,
        onValueChange = onSearch,
        placeholder = { Text(hint) },
        singleLine = true,
        trailingIcon = {
            if (query.isNotEmpty()) {
                IconButton(onClick = { onSearch("") }) {
                    AppIcon(R.drawable.ic_close, stringResource(R.string.clear_search))
                }
            }
        },
        shape = CircleShape,
        colors = TextFieldDefaults.colors(
            focusedContainerColor = fieldColor,
            unfocusedContainerColor = fieldColor,
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent,
        ),
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
    )
}

@Composable
private fun SortMenu(current: SongSort?, onSort: (SongSort) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) {
            AppIcon(R.drawable.ic_sort, stringResource(R.string.sort))
        }
        DropdownMenu(
            expanded = open,
            onDismissRequest = { open = false },
            shape = MenuShape,
        ) {
            SongSort.entries.forEach { sort ->
                DropdownMenuItem(
                    text = { Text(stringResource(sort.label)) },
                    leadingIcon = { RadioButton(selected = sort == current, onClick = null) },
                    onClick = {
                        open = false
                        onSort(sort)
                    },
                )
            }
        }
    }
}

@Composable
private fun PlaylistList(library: LibraryViewModel, onOpen: (Page) -> Unit) {
    val playlists by library.playlists.collectAsStateWithLifecycle()
    val shown = playlists
    when {
        shown == null -> PlaceholderRows()
        shown.isEmpty() -> CloudMessage(stringResource(R.string.no_playlists))
        else -> LazyColumn(Modifier.fillMaxSize()) {
            items(shown, key = { it.id }) { playlist ->
                TwoLineRow(
                    title = playlist.name,
                    subtitle = songCount(playlist.songs.size),
                    onClick = { onOpen(Page(PageKind.Playlist, playlist.id.toString())) },
                    leading = {
                        PlaylistCover(
                            playlist.id,
                            playlist.songs,
                            playlist.cover,
                            Modifier
                                .padding(start = 8.dp)
                                .size(56.dp),
                        )
                    },
                ) { PlaylistMenu(library, playlist) }
            }
        }
    }
}

@Composable
private fun PlaylistMenu(library: LibraryViewModel, playlist: PlaylistWithSongs, onDeleted: () -> Unit = {}) {
    val context = LocalContext.current
    var renaming by rememberSaveable { mutableStateOf(false) }
    var deleting by rememberSaveable { mutableStateOf(false) }
    val choosePhoto = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { photo ->
        if (photo != null) {
            library.setPlaylistPhoto(playlist.id, photo) {
                Toast.makeText(context, R.string.photo_failed, Toast.LENGTH_LONG).show()
            }
        }
    }
    OverflowMenu(playlist.name) { close ->
        MenuItem(R.string.rename) { close(); renaming = true }
        MenuItem(R.string.choose_photo) {
            close()
            choosePhoto.launch(
                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
            )
        }
        if (playlist.cover != null) {
            MenuItem(R.string.remove_photo) { close(); library.setPlaylistPhoto(playlist.id, null) }
        }
        MenuItem(R.string.delete) { close(); deleting = true }
    }
    if (renaming) {
        NameDialog(
            title = stringResource(R.string.rename),
            initialName = playlist.name,
            onDismiss = { renaming = false },
            onSave = { library.renamePlaylist(playlist.id, it) },
        )
    }
    if (deleting) {
        DeleteDialog(
            name = playlist.name,
            onDismiss = { deleting = false },
            onDelete = {
                library.deletePlaylist(playlist.id)
                onDeleted()
            },
        )
    }
}

@Composable
fun PlaylistPage(
    library: LibraryViewModel,
    playlist: PlaylistWithSongs,
    actions: SongActions,
    onBack: () -> Unit,
) {
    val songs = playlist.songs
    val listState = rememberLazyListState()
    DetailPage(
        title = playlist.name,
        tint = songs.firstOrNull()?.let { tintOf(it) } ?: coverTint(playlist.id),
        listState = listState,
        onBack = onBack,
        menu = { PlaylistMenu(library, playlist, onDeleted = onBack) },
    ) {
        ReorderableList(
            items = songs,
            key = { it.id },
            onMoved = { _, _, newOrder -> library.reorderPlaylist(playlist.id, newOrder) },
            listState = listState,
            header = {
                Column {
                    DetailHeader(
                        listState,
                        playlist.name,
                        listOf(
                            stringResource(R.string.playlist),
                            songsAndLength(songs),
                        ),
                        onPlay = { actions.onPlayAll(songs, false) },
                        onShuffle = { actions.onPlayAll(songs, true) },
                        canPlay = songs.isNotEmpty(),
                    ) { PlaylistCover(playlist.id, songs, playlist.cover, it, corner = 24.dp) }
                    if (songs.isEmpty()) {
                        Text(
                            text = stringResource(R.string.empty_playlist),
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(32.dp),
                        )
                    }
                }
            },
        ) { song, dragHandle ->
            SongRow(
                song = song,
                actions = actions,
                onClick = { actions.onPlay(songs, songs.indexOf(song).coerceAtLeast(0)) },
                onRemove = { library.removeFromPlaylist(playlist.id, song) },
                dragHandle = dragHandle,
            )
        }
    }
}

@Composable
fun QueueScreen(player: PlayerState?, onBack: () -> Unit) {
    Column(Modifier.fillMaxSize()) {
        Header(stringResource(R.string.queue), onBack = onBack)
        if (player == null) return@Column
        if (player.queue.isEmpty()) {
            CloudMessage(stringResource(R.string.empty_queue))
            return@Column
        }
        ReorderableList(
            items = player.queue,
            key = { it.key },
            onMoved = { entry, newIndex, _ -> player.moveInQueue(entry.key, newIndex) },
            listState = rememberLazyListState(initialFirstVisibleItemIndex = player.currentIndex),
        ) { entry, dragHandle ->
            TwoLineRow(
                title = entry.song.title,
                subtitle = entry.song.artist,
                isCurrent = entry.key == player.queue.getOrNull(player.currentIndex)?.key,
                onClick = { player.playQueueEntry(entry.key) },
                leading = {
                    dragHandle()
                    RowArt(entry.song)
                },
            ) {
                IconButton(onClick = { player.removeFromQueue(entry.key) }) {
                    AppIcon(
                        R.drawable.ic_close,
                        stringResource(R.string.remove_from_queue, entry.song.title),
                    )
                }
            }
        }
    }
}

@Composable
fun SettingsScreen(library: LibraryViewModel, onBack: () -> Unit) {
    val folders by library.folders.collectAsStateWithLifecycle()
    var clearing by rememberSaveable { mutableStateOf(false) }
    if (clearing) {
        ConfirmDialog(
            question = stringResource(R.string.clear_history_question),
            confirm = stringResource(R.string.clear),
            onDismiss = { clearing = false },
            onConfirm = library::clearHistory,
        )
    }
    Column(Modifier.fillMaxSize()) {
        Header(stringResource(R.string.settings), onBack = onBack)
        LazyColumn(Modifier.fillMaxSize()) {
            item {
                SectionTitle(stringResource(R.string.theme))
                Row(
                    Modifier
                        .padding(horizontal = 16.dp)
                        .selectableGroup(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    AppTheme.entries.forEach { theme ->
                        ThemeCard(
                            theme = theme,
                            selected = theme == library.theme,
                            onClick = { library.chooseTheme(theme) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                SectionTitle(stringResource(R.string.audius))
                TwoLineRow(
                    title = stringResource(R.string.wifi_only),
                    subtitle = stringResource(R.string.wifi_only_hint),
                    onClick = { library.streamOnWifiOnly(!library.wifiOnly) },
                ) {
                    Switch(
                        checked = library.wifiOnly,
                        onCheckedChange = library::streamOnWifiOnly,
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )
                }
                SectionTitle(stringResource(R.string.history))
                TwoLineRow(
                    title = stringResource(R.string.clear_history),
                    subtitle = stringResource(R.string.clear_history_hint),
                    onClick = { clearing = true },
                ) { }
                SectionTitle(stringResource(R.string.folders))
                Text(
                    text = stringResource(R.string.folders_hint),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 8.dp),
                )
            }
            items(folders.orEmpty(), key = { it.path }) { folder ->
                TwoLineRow(
                    title = folder.path.substringAfterLast('/'),
                    subtitle = "${songCount(folder.songCount)} · ${folder.path}",
                    onClick = { library.setFolderHidden(folder.path, !folder.hidden) },
                ) {
                    Switch(
                        checked = !folder.hidden,
                        onCheckedChange = { library.setFolderHidden(folder.path, !it) },
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )
                }
            }
        }
    }
}

@Composable
fun SectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 20.dp, top = 20.dp, bottom = 8.dp),
    )
}

/** A little picture of the theme's sky. */
@Composable
private fun ThemeCard(
    theme: AppTheme,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(24.dp)
    val sky = theme.sky
    Column(
        modifier = modifier
            .clip(shape)
            .background(Brush.verticalGradient(listOf(sky.top, sky.middle, sky.bottom)))
            .border(
                width = if (selected) 2.dp else 1.dp,
                color = theme.colors.primary.copy(alpha = if (selected) 1f else 0.3f),
                shape = shape,
            )
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Canvas(Modifier.size(width = 84.dp, height = 60.dp)) {
            drawCloudAndNote(sky.cloud, sky.middle)
        }
        Text(
            text = stringResource(theme.label),
            color = theme.colors.onSurface,
            style = MaterialTheme.typography.titleMedium,
        )
    }
}

@Composable
fun songCount(count: Int): String = pluralStringResource(R.plurals.song_count, count, count)
