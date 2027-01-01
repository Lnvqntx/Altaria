package com.lnvqntx.altaria

import android.Manifest
import android.app.Application
import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import kotlin.random.Random
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val MIN_DURATION_MS = 30_000

/** Extras on a queue item. */
const val EXTRA_QUEUE_ID = "queueId"
const val EXTRA_DURATION_MS = "durationMs"

val AudioPermission: String =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        Manifest.permission.READ_MEDIA_AUDIO
    } else {
        Manifest.permission.READ_EXTERNAL_STORAGE
    }

data class Song(
    val id: Long,
    val title: String,
    val artist: String,
    val durationMs: Long,
    val addedAt: Long,
    val folder: String,
) {
    /** Each call makes a separate queue entry, so a song can be in the queue twice. */
    fun toMediaItem(): MediaItem = MediaItem.Builder()
        .setMediaId(id.toString())
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(title)
                .setArtist(artist)
                .setExtras(
                    Bundle().apply {
                        putLong(EXTRA_QUEUE_ID, Random.nextLong())
                        putLong(EXTRA_DURATION_MS, durationMs)
                    },
                )
                .build(),
        )
        .build()
}

fun songUri(id: Long): Uri =
    ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id)

enum class SongSort(@StringRes val label: Int, val order: Comparator<Song>) {
    Title(R.string.sort_title, compareBy(String.CASE_INSENSITIVE_ORDER) { it.title }),
    Artist(
        R.string.sort_artist,
        compareBy<Song, String>(String.CASE_INSENSITIVE_ORDER) { it.artist }
            .thenBy(String.CASE_INSENSITIVE_ORDER) { it.title },
    ),
    Recent(R.string.sort_recent, compareByDescending { it.addedAt }),
}

/** The Songs tab's list, with the search and sort that made it. */
data class SongResults(val songs: List<Song>, val query: String, val sort: SongSort)

data class PlaylistWithSongs(val id: Long, val name: String, val songs: List<Song>)

data class Folder(val path: String, val songCount: Int, val hidden: Boolean)

class LibraryViewModel(application: Application) : AndroidViewModel(application) {
    private val dao = AltariaDatabase.get(application).library()
    private val settings = application.getSharedPreferences("settings", Context.MODE_PRIVATE)

    /** Null until the first load finishes. The flows below stay null until then too. */
    private val allSongs = MutableStateFlow<List<Song>?>(null)

    private val visibleSongs: Flow<List<Song>> =
        combine(allSongs.filterNotNull(), dao.hiddenFolders()) { songs, hidden ->
            val hiddenSet = hidden.toSet()
            songs.filter { it.folder !in hiddenSet }
        }

    var query by mutableStateOf("")
        private set
    private val queryFlow = MutableStateFlow("")

    private val sort = MutableStateFlow(
        SongSort.entries.find { it.name == settings.getString("sort", null) } ?: SongSort.Title,
    )

    var theme by mutableStateOf(
        AppTheme.entries.find { it.name == settings.getString("theme", null) } ?: AppTheme.Sky,
    )
        private set
    init { println("DBG vm " + theme + " " + settings.all + " " + application.dataDir) }

    val results: StateFlow<SongResults?> =
        combine(visibleSongs, queryFlow, sort) { songs, query, sort ->
            val text = query.trim()
            val matches = songs.filter {
                it.title.contains(text, ignoreCase = true) ||
                    it.artist.contains(text, ignoreCase = true)
            }
            SongResults(matches.sortedWith(sort.order), query, sort)
        }.state()

    val likedIds: StateFlow<Set<Long>?> = dao.likedIds().map { it.toSet() }.state()

    val likedSongs: StateFlow<List<Song>?> =
        combine(visibleSongs, dao.likedIds()) { songs, ids ->
            val byId = songs.associateBy { it.id }
            ids.mapNotNull(byId::get)
        }.state()

    val playlists: StateFlow<List<PlaylistWithSongs>?> =
        combine(visibleSongs, dao.playlists(), dao.playlistSongs()) { songs, playlists, entries ->
            val byId = songs.associateBy { it.id }
            val byPlaylist = entries.groupBy { it.playlistId }
            playlists.map { playlist ->
                PlaylistWithSongs(
                    playlist.id,
                    playlist.name,
                    byPlaylist[playlist.id].orEmpty().mapNotNull { byId[it.songId] },
                )
            }
        }.state()

    val folders: StateFlow<List<Folder>?> =
        combine(allSongs.filterNotNull(), dao.hiddenFolders()) { songs, hidden ->
            songs.groupingBy { it.folder }.eachCount()
                .map { (path, count) -> Folder(path, count, path in hidden) }
                .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.path })
        }.state()

    private fun <T> Flow<T>.state(): StateFlow<T?> =
        flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** Needs the audio permission. */
    fun load() {
        viewModelScope.launch {
            allSongs.value = withContext(Dispatchers.IO) { querySongs(getApplication()) }
        }
    }

    fun search(text: String) {
        query = text
        queryFlow.value = text
    }

    fun sortBy(newSort: SongSort) {
        sort.value = newSort
        settings.edit().putString("sort", newSort.name).apply()
    }

    fun chooseTheme(newTheme: AppTheme) {
        println("DBG choose " + newTheme + Throwable().stackTraceToString().take(3000))
        theme = newTheme
        settings.edit().putString("theme", newTheme.name).apply()
    }

    fun toggleLike(songId: Long) = edit { toggleLike(songId) }

    fun createPlaylist(name: String, firstSong: Song? = null) = edit {
        val id = createPlaylist(Playlist(name = name))
        if (firstSong != null) addToPlaylist(id, firstSong.id)
    }

    fun renamePlaylist(id: Long, name: String) = edit { renamePlaylist(id, name) }

    fun deletePlaylist(id: Long) = edit { deletePlaylist(id) }

    fun addToPlaylist(id: Long, song: Song) = edit { addToPlaylist(id, song.id) }

    fun removeFromPlaylist(id: Long, song: Song) = edit { removeFromPlaylist(id, song.id) }

    fun reorderPlaylist(id: Long, songs: List<Song>) =
        edit { reorderPlaylist(id, songs.map { it.id }) }

    fun setFolderHidden(path: String, hidden: Boolean) =
        edit { if (hidden) hideFolder(HiddenFolder(path)) else showFolder(path) }

    private fun edit(block: suspend LibraryDao.() -> Unit) {
        viewModelScope.launch { dao.block() }
    }
}

/** Needs the audio permission. */
fun querySongs(context: Context): List<Song> {
    val unknownArtist = context.getString(R.string.unknown_artist)
    val songs = mutableListOf<Song>()
    context.contentResolver.query(
        MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
        arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.DATE_ADDED,
            // Deprecated for opening files, but still the full path, which is all we need.
            @Suppress("DEPRECATION") MediaStore.Audio.Media.DATA,
        ),
        "${MediaStore.Audio.Media.DURATION} >= ?",
        arrayOf(MIN_DURATION_MS.toString()),
        null,
    )?.use { cursor ->
        while (cursor.moveToNext()) {
            val artist = cursor.getString(2)
            songs += Song(
                id = cursor.getLong(0),
                title = cursor.getString(1).orEmpty(),
                // MediaStore reports a missing artist as "<unknown>".
                artist = if (artist.isNullOrBlank() || artist == "<unknown>") unknownArtist else artist,
                durationMs = cursor.getLong(3),
                addedAt = cursor.getLong(4),
                folder = cursor.getString(5).orEmpty().substringBeforeLast('/', ""),
            )
        }
    }
    return songs
}
