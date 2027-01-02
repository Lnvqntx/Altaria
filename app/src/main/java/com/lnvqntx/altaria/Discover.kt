package com.lnvqntx.altaria

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val TYPING_PAUSE_MS = 450L

/** Pages to go through in a row when everything on them is hidden. */
private const val MAX_EMPTY_PAGES = 5

/** A list that is fetched a page at a time, as it is scrolled. */
class PagedList<T>(
    private val scope: CoroutineScope,
    private val idOf: (T) -> Any,
    private val load: suspend (offset: Int) -> AudiusPage<T>,
) {
    var items by mutableStateOf<List<T>>(emptyList())
        private set
    var isLoading by mutableStateOf(false)
        private set
    var hasFailed by mutableStateOf(false)
        private set
    var isComplete by mutableStateOf(false)
        private set
    private var offset = 0
    private var job: Job? = null

    /** Does nothing while loading, after the last page, or after a failure: see [retry]. */
    fun loadMore() {
        if (isLoading || isComplete || hasFailed) return
        isLoading = true
        job = scope.launch {
            try {
                val before = items.size
                var pages = 0
                while (items.size == before && !isComplete) {
                    val page = load(offset)
                    offset += page.fetched
                    // The list can shift between two pages, which would repeat songs.
                    items = (items + page.items).distinctBy(idOf)
                    isComplete = page.fetched < Audius.PAGE_SIZE ||
                        (++pages == MAX_EMPTY_PAGES && items.size == before)
                }
            } catch (_: IOException) {
                hasFailed = true
            } finally {
                isLoading = false
            }
        }
    }

    fun retry() {
        hasFailed = false
        loadMore()
    }

    fun cancel() {
        job?.cancel()
    }
}

/** What was searched for, and the two lists of what was found. */
class DiscoverSearch(val query: String, val songs: PagedList<Song>, val artists: PagedList<AudiusArtist>)

/** An artist's page. [artist] is null until their details arrive; the songs don't wait for it. */
class AudiusArtistPage(val id: String, val songs: PagedList<Song>) {
    var artist by mutableStateOf<AudiusArtist?>(null)
}

class DiscoverViewModel(application: Application) : AndroidViewModel(application) {
    var query by mutableStateOf("")
        private set

    /** Null for all genres. */
    var genre by mutableStateOf<String?>(null)
        private set
    var trending by mutableStateOf(trendingIn(null))
        private set

    /** The first page of this is on Home, whatever genre is chosen here. */
    val homeTrending = trendingIn(null)

    /** Without internet, Home simply goes without this row. */
    fun loadHome() {
        if (homeTrending.items.isNotEmpty() || !isOnline(getApplication())) return
        if (homeTrending.hasFailed) homeTrending.retry() else homeTrending.loadMore()
    }

    /** Null while the search box is empty. */
    var search by mutableStateOf<DiscoverSearch?>(null)
        private set
    private var typing: Job? = null
    private var artistPage: AudiusArtistPage? = null

    private fun songList(load: suspend (Int) -> AudiusPage<Song>) =
        PagedList(viewModelScope, { it.id }, load)

    private fun trendingIn(genre: String?) = songList { Audius.trending(genre, it) }

    fun chooseGenre(newGenre: String?) {
        if (newGenre == genre) return
        genre = newGenre
        trending.cancel()
        trending = trendingIn(newGenre)
    }

    /** Waits for a pause in typing, so that only whole words are looked up. */
    fun search(text: String) {
        query = text
        typing?.cancel()
        val wanted = text.trim()
        if (wanted.isEmpty()) {
            show(null)
        } else if (wanted != search?.query) {
            typing = viewModelScope.launch {
                delay(TYPING_PAUSE_MS)
                show(
                    DiscoverSearch(
                        wanted,
                        songList { Audius.searchSongs(wanted, it) },
                        PagedList(viewModelScope, { it.id }) { Audius.searchArtists(wanted, it) },
                    ),
                )
            }
        }
    }

    private fun show(newSearch: DiscoverSearch?) {
        search?.songs?.cancel()
        search?.artists?.cancel()
        search = newSearch
    }

    fun artistPage(id: String): AudiusArtistPage = artistPage?.takeIf { it.id == id }
        ?: AudiusArtistPage(id, songList { Audius.artistSongs(id, it) }).also {
            artistPage?.songs?.cancel()
            artistPage = it
        }

    fun loadArtist(page: AudiusArtistPage) {
        if (page.artist != null) return
        viewModelScope.launch {
            try {
                page.artist = Audius.artist(page.id)
            } catch (_: IOException) {
                // The song list shows the problem, and its retry button asks for this again.
            }
        }
    }
}
