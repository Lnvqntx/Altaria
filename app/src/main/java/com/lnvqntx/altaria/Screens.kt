package com.lnvqntx.altaria

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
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

@Composable
fun SongsScreen(library: LibraryViewModel, actions: SongActions, onSettings: () -> Unit) {
    val results by library.results.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxSize()) {
        Header(stringResource(R.string.app_name)) {
            SortMenu(results?.sort, onSort = library::sortBy)
            IconButton(onClick = onSettings) {
                AppIcon(R.drawable.ic_settings, stringResource(R.string.settings))
            }
        }
        SearchField(
            query = library.query,
            hint = stringResource(R.string.search),
            onSearch = library::search,
        )
        val shown = results ?: return@Column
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
fun LikedScreen(library: LibraryViewModel, actions: SongActions) {
    val liked by library.likedSongs.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxSize()) {
        Header(stringResource(R.string.liked))
        val songs = liked ?: return@Column
        if (songs.isEmpty()) {
            CloudMessage(stringResource(R.string.no_liked))
        } else {
            SongList(songs, actions)
        }
    }
}

@Composable
fun PlaylistsScreen(library: LibraryViewModel, onOpen: (Long) -> Unit) {
    val playlists by library.playlists.collectAsStateWithLifecycle()
    var creating by rememberSaveable { mutableStateOf(false) }
    var renaming by remember { mutableStateOf<PlaylistWithSongs?>(null) }
    var deleting by remember { mutableStateOf<PlaylistWithSongs?>(null) }

    Column(Modifier.fillMaxSize()) {
        Header(stringResource(R.string.playlists)) {
            IconButton(onClick = { creating = true }) {
                AppIcon(R.drawable.ic_add, stringResource(R.string.new_playlist))
            }
        }
        val shown = playlists ?: return@Column
        if (shown.isEmpty()) {
            CloudMessage(stringResource(R.string.no_playlists))
        } else {
            LazyColumn(Modifier.fillMaxSize()) {
                items(shown, key = { it.id }) { playlist ->
                    TwoLineRow(
                        title = playlist.name,
                        subtitle = songCount(playlist.songs.size),
                        onClick = { onOpen(playlist.id) },
                        leading = {
                            val first = playlist.songs.firstOrNull()
                            if (first != null) RowArt(first) else EmptyPlaylistArt(playlist.id)
                        },
                    ) {
                        OverflowMenu(playlist.name) { close ->
                            MenuItem(R.string.rename) { close(); renaming = playlist }
                            MenuItem(R.string.delete) { close(); deleting = playlist }
                        }
                    }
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
    renaming?.let { playlist ->
        NameDialog(
            title = stringResource(R.string.rename),
            initialName = playlist.name,
            onDismiss = { renaming = null },
            onSave = { library.renamePlaylist(playlist.id, it) },
        )
    }
    deleting?.let { playlist ->
        DeleteDialog(
            name = playlist.name,
            onDismiss = { deleting = null },
            onDelete = { library.deletePlaylist(playlist.id) },
        )
    }
}

@Composable
private fun EmptyPlaylistArt(playlistId: Long) {
    DrawnCover(
        coverTint(playlistId),
        Modifier
            .padding(start = 8.dp)
            .size(48.dp)
            .clip(RoundedCornerShape(12.dp)),
    )
}

@Composable
fun PlaylistScreen(
    library: LibraryViewModel,
    playlistId: Long,
    actions: SongActions,
    onBack: () -> Unit,
) {
    val playlists by library.playlists.collectAsStateWithLifecycle()
    val playlist = playlists?.find { it.id == playlistId }
    Column(Modifier.fillMaxSize()) {
        Header(playlist?.name.orEmpty(), onBack = onBack)
        val songs = playlist?.songs ?: return@Column
        if (songs.isEmpty()) {
            CloudMessage(stringResource(R.string.empty_playlist))
        } else {
            ReorderableList(
                items = songs,
                key = { it.id },
                onMoved = { _, _, newOrder -> library.reorderPlaylist(playlistId, newOrder) },
            ) { song, dragHandle ->
                SongRow(
                    song = song,
                    actions = actions,
                    onClick = { actions.onPlay(songs, songs.indexOf(song).coerceAtLeast(0)) },
                    onRemove = { library.removeFromPlaylist(playlistId, song) },
                    dragHandle = dragHandle,
                )
            }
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
