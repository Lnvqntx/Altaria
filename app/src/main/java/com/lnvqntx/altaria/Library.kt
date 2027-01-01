package com.lnvqntx.altaria

import android.app.Application
import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val MIN_DURATION_MS = 30_000

data class Song(
    val id: Long,
    val title: String,
    val artist: String,
    val durationMs: Long,
) {
    fun toMediaItem(): MediaItem = MediaItem.Builder()
        .setMediaId(id.toString())
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(title)
                .setArtist(artist)
                .build(),
        )
        .build()
}

fun songUri(id: Long): Uri =
    ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id)

class LibraryViewModel(application: Application) : AndroidViewModel(application) {
    /** Null until the first load finishes. */
    var songs by mutableStateOf<List<Song>?>(null)
        private set

    /** Needs the audio permission. */
    fun load() {
        viewModelScope.launch {
            songs = withContext(Dispatchers.IO) { querySongs(getApplication()) }
        }
    }
}

private fun querySongs(context: Context): List<Song> {
    val unknownArtist = context.getString(R.string.unknown_artist)
    val songs = mutableListOf<Song>()
    context.contentResolver.query(
        MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
        arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.DURATION,
        ),
        "${MediaStore.Audio.Media.DURATION} >= ?",
        arrayOf(MIN_DURATION_MS.toString()),
        "${MediaStore.Audio.Media.TITLE} COLLATE NOCASE ASC",
    )?.use { cursor ->
        while (cursor.moveToNext()) {
            val artist = cursor.getString(2)
            songs += Song(
                id = cursor.getLong(0),
                title = cursor.getString(1).orEmpty(),
                // MediaStore reports a missing artist as "<unknown>".
                artist = if (artist.isNullOrBlank() || artist == "<unknown>") unknownArtist else artist,
                durationMs = cursor.getLong(3),
            )
        }
    }
    return songs
}
