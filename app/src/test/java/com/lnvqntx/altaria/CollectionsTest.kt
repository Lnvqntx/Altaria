package com.lnvqntx.altaria

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CollectionsTest {
    private fun song(id: Long, artist: String = "A", album: Long = id, track: Int = 0) =
        Song(id, "Song $id", artist, 60_000, id, "/music", album = "Album $album", albumId = album, track = track)

    @Test
    fun albumsFollowTheirTrackNumbers() {
        val albums = albumsOf(
            listOf(song(1, album = 7, track = 2001), song(2, album = 7, track = 1002), song(3, "B", 8)),
        )
        assertEquals(listOf(listOf(2L, 1L), listOf(3L)), albums.map { album -> album.songs.map { it.id } })
        assertEquals(listOf("A", "B"), albums.map { it.artist })
        assertNull(albumsOf(listOf(song(1, "A", 7), song(2, "B", 7))).single().artist)
    }

    @Test
    fun artistsAreTheSameInAnyCapitals() {
        val artists = artistsOf(listOf(song(1, "mira"), song(2, "Mira"), song(3, "Ann")))
        assertEquals(listOf("Ann", "mira"), artists.map { it.name })
        assertEquals(2, artists[1].songs.size)
    }

    @Test
    fun jumpBackInStartsWithWhatWasHeardLast() {
        val songs = listOf(song(1, album = 1), song(2, album = 9), song(3, album = 9), song(4, "B", 4))
        val playlists = listOf(
            PlaylistWithSongs(1, "Old", listOf(songs[0])),
            PlaylistWithSongs(2, "Empty", emptyList()),
            PlaylistWithSongs(3, "New", listOf(songs[3])),
        )
        val tiles = jumpBackIn(listOf(songs[3], songs[1], songs[2]), songs.take(1), playlists, albumsOf(songs))
        assertEquals(
            listOf(
                Page(PageKind.Liked),
                Page(PageKind.Playlist, "3"),
                Page(PageKind.Playlist, "1"),
                Page(PageKind.Artist, "B"),
                Page(PageKind.Album, "9"),
                Page(PageKind.Album, "4"),
            ),
            tiles.map { it.page },
        )
        assertEquals(emptyList<JumpTile>(), jumpBackIn(emptyList(), emptyList(), emptyList(), emptyList()))
    }

    @Test
    fun greetingFollowsTheClock() {
        assertEquals(
            listOf(R.string.good_night, R.string.good_morning, R.string.good_afternoon, R.string.good_evening, R.string.good_night),
            listOf(3, 5, 12, 17, 23).map(::greetingAt),
        )
    }

    @Test
    fun everyTabRemembersItsPages() {
        val navigator = Navigator(Tab.Home, emptyMap())
        val album = Page(PageKind.Album, "7")
        navigator.select(Tab.Library)
        navigator.open(album)
        navigator.toggleQueue()
        assertEquals(Page(PageKind.Queue), navigator.current.page)
        navigator.select(Tab.Discover)
        navigator.select(Tab.Library)
        assertEquals(album, navigator.current.page)
        navigator.select(Tab.Library)
        assertNull(navigator.current.page)
        navigator.back()
        assertEquals(Tab.Home, navigator.tab)
        assertEquals(false, navigator.canGoBack)
    }

    @Test
    fun onlyRealListeningCounts() {
        val clock = ListenClock(song(1))
        assertNull(clock.startedAt)
        clock.setPlaying(true, now = 1_000, wallClock = 500_000)
        clock.setPlaying(true, now = 5_000, wallClock = 504_000)
        clock.setPlaying(false, now = 11_000, wallClock = 510_000)
        assertEquals(10_000, clock.listened(90_000))
        clock.setPlaying(true, now = 100_000, wallClock = 600_000)
        assertEquals(15_000, clock.listened(105_000))
        assertEquals(500_000L, clock.startedAt)
    }

    @Test
    fun sleepFadesOutSmoothly() {
        assertEquals(1f, sleepVolume(60_000))
        assertEquals(0f, sleepVolume(0))
        val volumes = (15_000L downTo 0L step 500).map(::sleepVolume)
        assertEquals(volumes.sortedDescending(), volumes)
    }
}
