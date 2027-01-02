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
import java.io.IOException
import kotlin.random.Random
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val MIN_DURATION_MS = 30_000

/** Songs in one row of Home. */
private const val ROW_LENGTH = 20

/** Asks for more than a row, as some may have been deleted or hidden since. */
private const val HISTORY_ROWS = 60

/** Extras on a queue item. */
const val EXTRA_QUEUE_ID = "queueId"
const val EXTRA_DURATION_MS = "durationMs"
private const val EXTRA_ARTIST_ID = "artistId"
private const val EXTRA_COVERS = "covers"
private const val EXTRA_PERMALINK = "permalink"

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
    /** Null for a song on the phone. */
    val audius: AudiusInfo? = null,
    /** The rest is only known for songs on the phone, and not for those in the queue. */
    val album: String = "",
    val albumId: Long = 0,
    /** Place on the album. Later discs count from 2000, 3000 and so on. */
    val track: Int = 0,
) {
    /** Each call makes a separate queue entry, so a song can be in the queue twice. */
    fun toMediaItem(): MediaItem = MediaItem.Builder()
        .setMediaId(id.toString())
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(title)
                .setArtist(artist)
                // For the lock screen and notification. Phone songs have theirs in the file.
                .setArtworkUri(audius?.covers?.firstOrNull()?.let(Uri::parse))
                .setExtras(
                    Bundle().apply {
                        putLong(EXTRA_QUEUE_ID, Random.nextLong())
                        putLong(EXTRA_DURATION_MS, durationMs)
                        audius?.let {
                            putString(EXTRA_ARTIST_ID, it.artistId)
                            putStringArrayList(EXTRA_COVERS, ArrayList(it.covers))
                            putString(EXTRA_PERMALINK, it.permalink)
                        }
                    },
                )
                .build(),
        )
        .build()
}

/** The song a queue item was made from, or null if it was not made by this app. */
fun MediaItem.toSong(): Song? {
    val id = mediaId.toLongOrNull() ?: return null
    val extras = mediaMetadata.extras ?: Bundle.EMPTY
    return Song(
        id = id,
        title = mediaMetadata.title?.toString().orEmpty(),
        artist = mediaMetadata.artist?.toString().orEmpty(),
        durationMs = extras.getLong(EXTRA_DURATION_MS),
        addedAt = 0,
        folder = "",
        audius = if (isAudius(id)) {
            AudiusInfo(
                artistId = extras.getString(EXTRA_ARTIST_ID).orEmpty(),
                covers = extras.getStringArrayList(EXTRA_COVERS).orEmpty(),
                permalink = extras.getString(EXTRA_PERMALINK).orEmpty(),
            )
        } else {
            null
        },
    )
}

fun songUri(id: Long): Uri = if (isAudius(id)) {
    Audius.streamUri(id)
} else {
    ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id)
}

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

data class PlaylistWithSongs(
    val id: Long,
    val name: String,
    val songs: List<Song>,
    /** See [Playlist.cover]. */
    val cover: String? = null,
)

/** [artist] is null when the songs are by different ones. */
data class Album(val id: Long, val title: String, val artist: String?, val songs: List<Song>)

data class Artist(val name: String, val songs: List<Song>)

data class Folder(val path: String, val songCount: Int, val hidden: Boolean)

class LibraryViewModel(application: Application) : AndroidViewModel(application) {
    private val dao = AltariaDatabase.get(application).library()
    private val history = HistoryDatabase.get(application).history()
    private val photos = PlaylistPhotos(application)
    private val settings = settingsOf(application)

    /** Null until the first load finishes. The flows below stay null until then too. */
    private val allSongs = MutableStateFlow<List<Song>?>(null)

    private val visibleSongs: Flow<List<Song>> =
        combine(allSongs.filterNotNull(), dao.hiddenFolders()) { songs, hidden ->
            val hiddenSet = hidden.toSet()
            songs.filter { it.folder !in hiddenSet }
        }

    /** Liked and in playlists, these mix with the phone's songs. */
    private val savedSongs: Flow<Map<Long, Song>> =
        combine(visibleSongs, dao.audiusSongs()) { songs, audius ->
            (songs + audius.map(AudiusSong::toSong)).associateBy { it.id }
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
        combine(savedSongs, dao.likedIds()) { byId, ids ->
            ids.mapNotNull(byId::get)
        }.state()

    val playlists: StateFlow<List<PlaylistWithSongs>?> =
        combine(savedSongs, dao.playlists(), dao.playlistSongs()) { byId, playlists, entries ->
            val byPlaylist = entries.groupBy { it.playlistId }
            playlists.map { playlist ->
                PlaylistWithSongs(
                    playlist.id,
                    playlist.name,
                    byPlaylist[playlist.id].orEmpty().mapNotNull { byId[it.songId] },
                    playlist.cover,
                )
            }
        }.state()

    val albums: StateFlow<List<Album>?> = visibleSongs.map(::albumsOf).state()

    val artists: StateFlow<List<Artist>?> = visibleSongs.map(::artistsOf).state()

    /** Everything on Home that is on the phone. */
    val home: StateFlow<HomeRows?> = combine(
        combine(
            visibleSongs,
            // The history is written every few seconds, mostly without a change to these.
            history.recentlyPlayed(HISTORY_ROWS).distinctUntilChanged(),
            history.mostPlayed(HISTORY_ROWS).distinctUntilChanged(),
        ) { songs, recent, most ->
            val byId = songs.associateBy { it.id }
            fun row(played: List<PlayedSong>) =
                played.mapNotNull { it.toAudiusSong() ?: byId[it.songId] }.take(ROW_LENGTH)
            HomeRows(
                recentlyPlayed = row(recent),
                mostPlayed = row(most),
                recentlyAdded = songs.sortedWith(SongSort.Recent.order).take(ROW_LENGTH),
            )
        },
        likedSongs.filterNotNull(),
        playlists.filterNotNull(),
        albums.filterNotNull(),
    ) { rows, liked, playlists, albums ->
        rows.copy(jumpBackIn = jumpBackIn(rows.recentlyPlayed, liked, playlists, albums))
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

    /** Without the audio permission there are no phone songs, but Audius still works. */
    fun withoutPhoneSongs() {
        allSongs.value = emptyList()
    }

    private var checkedAudius = false

    /** Once per visit: hides saved Audius songs that are gone or locked, and updates the rest. */
    fun checkAudiusSongs() {
        if (checkedAudius || !isOnline(getApplication())) return
        checkedAudius = true
        viewModelScope.launch {
            try {
                for (ids in dao.audiusSongIds().chunked(Audius.MAX_IDS)) {
                    val found = Audius.songs(ids.map(::audiusIdOf))
                    // Not a single one left is more likely a fault at Audius.
                    if (found.isNotEmpty() || ids.size == 1) dao.updateAudiusSongs(ids, found)
                }
                for (ids in history.audiusSongIds().chunked(Audius.MAX_IDS)) {
                    val found = Audius.songs(ids.map(::audiusIdOf)).map { it.id }.toSet()
                    if (found.isEmpty() && ids.size > 1) continue
                    history.setAvailable(ids.filter { it in found }, true)
                    history.setAvailable(ids.filter { it !in found }, false)
                }
            } catch (_: IOException) {
                checkedAudius = false
            }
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
        theme = newTheme
        settings.edit().putString("theme", newTheme.name).apply()
    }

    var wifiOnly by mutableStateOf(settings.getBoolean(SETTING_WIFI_ONLY, false))
        private set

    /** The playback service watches this setting. */
    fun streamOnWifiOnly(only: Boolean) {
        wifiOnly = only
        settings.edit().putBoolean(SETTING_WIFI_ONLY, only).apply()
    }

    fun toggleLike(song: Song) = edit { toggleLike(song) }

    fun createPlaylist(name: String, firstSong: Song? = null) = edit {
        val id = createPlaylist(Playlist(name = name))
        if (firstSong != null) addToPlaylist(id, firstSong)
    }

    fun renamePlaylist(id: Long, name: String) = edit { renamePlaylist(id, name) }

    fun deletePlaylist(id: Long) = edit {
        val cover = playlistCover(id)
        deletePlaylist(id)
        photos.delete(cover)
    }

    /** [photo] is null to go back to the covers of the songs. */
    fun setPlaylistPhoto(id: Long, photo: Uri?, onFailed: () -> Unit = {}) = edit {
        val saved = photo?.let { photos.save(it) }
        if (photo != null && saved == null) {
            onFailed()
        } else {
            val old = playlistCover(id)
            setPlaylistCover(id, saved)
            photos.delete(old)
        }
    }

    fun clearHistory() {
        viewModelScope.launch { clearHistory(getApplication<Application>()) }
    }

    /** With its album, which songs in the queue don't know. */
    fun findSong(id: Long): Song? = allSongs.value?.find { it.id == id }

    fun addToPlaylist(id: Long, song: Song) = edit { addToPlaylist(id, song) }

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
    val unknownAlbum = context.getString(R.string.unknown_album)
    val songs = mutableListOf<Song>()
    context.contentResolver.query(
        MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
        arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.DATE_ADDED,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.ALBUM_ID,
            MediaStore.Audio.Media.TRACK,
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
                album = cursor.getString(5).let {
                    if (it.isNullOrBlank() || it == "<unknown>") unknownAlbum else it
                },
                albumId = cursor.getLong(6),
                track = cursor.getInt(7),
                folder = cursor.getString(8).orEmpty().substringBeforeLast('/', ""),
            )
        }
    }
    return songs
}
