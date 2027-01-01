package com.lnvqntx.altaria

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@Composable
private fun Header(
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
                .padding(horizontal = 16.dp),
        )
        actions()
    }
}

@Composable
fun SongsScreen(library: LibraryViewModel, actions: SongActions, onFolders: () -> Unit) {
    val results by library.results.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxSize()) {
        Header(stringResource(R.string.app_name)) {
            SortMenu(results?.sort, onSort = library::sortBy)
            IconButton(onClick = onFolders) {
                AppIcon(R.drawable.ic_folder, stringResource(R.string.folders))
            }
        }
        OutlinedTextField(
            value = library.query,
            onValueChange = library::search,
            label = { Text(stringResource(R.string.search)) },
            singleLine = true,
            trailingIcon = {
                if (library.query.isNotEmpty()) {
                    IconButton(onClick = { library.search("") }) {
                        AppIcon(R.drawable.ic_close, stringResource(R.string.clear_search))
                    }
                }
            },
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
        )
        val shown = results ?: return@Column
        // A new search or sort starts at the top again.
        val listState = rememberSaveable(shown.query, shown.sort, saver = LazyListState.Saver) {
            LazyListState()
        }
        when {
            shown.songs.isNotEmpty() -> SongList(shown.songs, actions, listState)
            shown.query.isBlank() -> CenteredMessage(stringResource(R.string.no_songs))
            else -> CenteredMessage(stringResource(R.string.no_results))
        }
    }
}

@Composable
private fun SortMenu(current: SongSort?, onSort: (SongSort) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) {
            AppIcon(R.drawable.ic_sort, stringResource(R.string.sort))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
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
            CenteredMessage(stringResource(R.string.no_liked))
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
            CenteredMessage(stringResource(R.string.no_playlists))
        } else {
            LazyColumn(Modifier.fillMaxSize()) {
                items(shown, key = { it.id }) { playlist ->
                    TwoLineRow(
                        title = playlist.name,
                        subtitle = songCount(playlist.songs.size),
                        onClick = { onOpen(playlist.id) },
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
            CenteredMessage(stringResource(R.string.empty_playlist))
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
            CenteredMessage(stringResource(R.string.empty_queue))
            return@Column
        }
        ReorderableList(
            items = player.queue,
            key = { it.key },
            onMoved = { entry, newIndex, _ -> player.moveInQueue(entry.key, newIndex) },
            listState = rememberLazyListState(initialFirstVisibleItemIndex = player.currentIndex),
        ) { entry, dragHandle ->
            TwoLineRow(
                title = entry.title,
                subtitle = entry.artist,
                isCurrent = entry.key == player.queue.getOrNull(player.currentIndex)?.key,
                onClick = { player.playQueueEntry(entry.key) },
                leading = dragHandle,
            ) {
                IconButton(onClick = { player.removeFromQueue(entry.key) }) {
                    AppIcon(
                        R.drawable.ic_close,
                        stringResource(R.string.remove_from_queue, entry.title),
                    )
                }
            }
        }
    }
}

@Composable
fun FoldersScreen(library: LibraryViewModel, onBack: () -> Unit) {
    val folders by library.folders.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxSize()) {
        Header(stringResource(R.string.folders), onBack = onBack)
        Text(
            text = stringResource(R.string.folders_hint),
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        )
        LazyColumn(Modifier.fillMaxSize()) {
            items(folders.orEmpty(), key = { it.path }) { folder ->
                TwoLineRow(
                    title = folder.path.substringAfterLast('/'),
                    subtitle = "${songCount(folder.songCount)}  ${folder.path}",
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
fun songCount(count: Int): String = pluralStringResource(R.plurals.song_count, count, count)
