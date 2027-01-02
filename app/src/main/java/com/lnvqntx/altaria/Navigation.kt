package com.lnvqntx.altaria

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue

enum class Tab(@StringRes val label: Int, @DrawableRes val icon: Int) {
    Home(R.string.home, R.drawable.ic_home),
    Discover(R.string.discover, R.drawable.ic_cloud),
    Library(R.string.library, R.drawable.ic_library),
}

enum class PageKind { Liked, Playlist, Album, Artist, AudiusArtist, Queue, Settings }

/** A screen opened from a tab. [key] is an id, or the name of an artist on the phone. */
data class Page(val kind: PageKind, val key: String = "") {
    /** These belong to the whole app, so changing tabs closes them. */
    val isGlobal: Boolean get() = kind == PageKind.Queue || kind == PageKind.Settings
}

/** What is on screen. [page] is null for the tab itself; [depth] counts the pages below. */
data class Destination(val tab: Tab, val depth: Int, val page: Page?)

/** Every tab remembers the pages that were opened in it. */
@Stable
class Navigator(startTab: Tab, startPages: Map<Tab, List<Page>>) {
    var tab by mutableStateOf(startTab)
        private set
    private var allPages by mutableStateOf(startPages)

    private val pages: List<Page> get() = allPages[tab].orEmpty()
    val current: Destination get() = Destination(tab, pages.size, pages.lastOrNull())
    val canGoBack: Boolean get() = pages.isNotEmpty() || tab != Tab.Home

    fun open(page: Page) {
        if (pages.lastOrNull() != page) setPages(pages.filterNot(Page::isGlobal) + page)
    }

    fun back() {
        if (pages.isEmpty()) tab = Tab.Home else setPages(pages.dropLast(1))
    }

    /** Choosing the open tab again goes back to its first screen. */
    fun select(newTab: Tab) {
        setPages(if (newTab == tab && pages.none(Page::isGlobal)) emptyList() else pages.filterNot(Page::isGlobal))
        tab = newTab
    }

    fun toggleQueue() {
        if (pages.lastOrNull()?.kind == PageKind.Queue) back() else open(Page(PageKind.Queue))
    }

    private fun setPages(newPages: List<Page>) {
        allPages = allPages + (tab to newPages)
    }

    companion object {
        val Saver = listSaver<Navigator, String>(
            save = { navigator ->
                listOf(navigator.tab.name) + navigator.allPages.flatMap { (tab, pages) ->
                    pages.flatMap { listOf(tab.name, it.kind.name, it.key) }
                }
            },
            restore = { saved ->
                val pages = saved.drop(1).chunked(3).groupBy(
                    { (tab, _, _) -> Tab.valueOf(tab) },
                    { (_, kind, key) -> Page(PageKind.valueOf(kind), key) },
                )
                Navigator(Tab.valueOf(saved.first()), pages)
            },
        )
    }
}

@Composable
fun rememberNavigator(): Navigator =
    rememberSaveable(saver = Navigator.Saver) { Navigator(Tab.Home, emptyMap()) }
