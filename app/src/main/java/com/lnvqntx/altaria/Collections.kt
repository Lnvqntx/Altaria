package com.lnvqntx.altaria

// Turns the plain list of songs into albums, artists and what Home shows.

/** The songs of each album in the order of the album. Albums are sorted by title. */
fun albumsOf(songs: List<Song>): List<Album> = songs.groupBy { it.albumId }
    .map { (id, tracks) ->
        Album(
            id = id,
            title = tracks.first().album,
            artist = tracks.map { it.artist }.distinct().singleOrNull(),
            songs = tracks.sortedWith(compareBy<Song> { it.track }.then(SongSort.Title.order)),
        )
    }
    .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.title })

/** One artist can be spelled with different capitals in different files. */
fun artistsOf(songs: List<Song>): List<Artist> = songs.groupBy { it.artist.lowercase() }
    .map { (_, tracks) -> Artist(tracks.first().artist, tracks.sortedWith(SongSort.Title.order)) }
    .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })

data class HomeRows(
    val jumpBackIn: List<JumpTile> = emptyList(),
    val recentlyPlayed: List<Song> = emptyList(),
    val mostPlayed: List<Song> = emptyList(),
    val recentlyAdded: List<Song> = emptyList(),
) {
    val isEmpty: Boolean
        get() = jumpBackIn.isEmpty() && recentlyPlayed.isEmpty() &&
            mostPlayed.isEmpty() && recentlyAdded.isEmpty()
}

/** A shortcut on Home. [title] is null for the liked songs. */
data class JumpTile(
    val page: Page,
    val title: String?,
    /** The cover is made from these. */
    val songs: List<Song>,
    val photo: String? = null,
)

private const val JUMP_TILES = 6

/**
 * Liked songs, the playlists heard last, and the albums and artists of the songs heard last.
 * Other playlists and new albums fill up what is left.
 */
fun jumpBackIn(
    recent: List<Song>,
    liked: List<Song>,
    playlists: List<PlaylistWithSongs>,
    albums: List<Album>,
): List<JumpTile> {
    val lastHeard = recent.withIndex().associate { (index, song) -> song.id to index }
    val playlistTiles = playlists.filter { it.songs.isNotEmpty() }
        .sortedBy { playlist -> playlist.songs.minOf { lastHeard[it.id] ?: Int.MAX_VALUE } }
        .map {
            JumpTile(Page(PageKind.Playlist, it.id.toString()), it.name, it.songs.take(4), it.cover)
        }
    fun tile(album: Album) =
        JumpTile(Page(PageKind.Album, album.id.toString()), album.title, album.songs.take(1))

    val albumsById = albums.associateBy { it.id }
    val recentTiles = recent.map { song ->
        val album = albumsById[song.albumId]
        when {
            song.audius != null ->
                JumpTile(Page(PageKind.AudiusArtist, song.audius.artistId), song.artist, listOf(song))
            // A page with a single song on it is not much to jump back to.
            album != null && album.songs.size > 1 -> tile(album)
            else -> JumpTile(Page(PageKind.Artist, song.artist), song.artist, listOf(song))
        }
    }
    val newAlbums = albums.sortedByDescending { album -> album.songs.maxOf { it.addedAt } }.map(::tile)
    val likedTile = if (liked.isEmpty()) {
        emptyList()
    } else {
        listOf(JumpTile(Page(PageKind.Liked), null, emptyList()))
    }
    return (likedTile + playlistTiles.take(3) + recentTiles + playlistTiles.drop(3) + newAlbums)
        .distinctBy { it.page }
        .take(JUMP_TILES)
}
