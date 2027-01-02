package com.lnvqntx.altaria

import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color as AndroidColor
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarData
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.PlaybackException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val PROBLEM_DELAY_MS = 400L

class MainActivity : ComponentActivity() {
    private val library: LibraryViewModel by viewModels()
    private val discover: DiscoverViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        // Both themes are dark, so the clock and battery icons are always light.
        val bars = SystemBarStyle.dark(AndroidColor.TRANSPARENT)
        enableEdgeToEdge(bars, bars)
        setContent {
            LaunchedEffect(library.theme) { applyToWindow(library.theme) }
            AltariaTheme(library.theme) {
                App()
            }
        }
    }

    private fun applyToWindow(theme: AppTheme) {
        window.setBackgroundDrawable(ColorDrawable(theme.sky.middle.toArgb()))
        // Android shows the splash screen before the app runs, so it has to know in advance.
        // Before Android 12 there is no way to tell it, and the splash is always blue.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            splashScreen.setSplashScreenTheme(
                when (theme) {
                    AppTheme.Sky -> R.style.Theme_Altaria_Splash
                    AppTheme.Shiny -> R.style.Theme_Altaria_Splash_Shiny
                },
            )
        }
    }

    private fun hasAudioPermission() =
        checkSelfPermission(AudioPermission) == PackageManager.PERMISSION_GRANTED

    private fun openAppSettings() {
        startActivity(
            Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", packageName, null),
            ),
        )
    }

    private fun openOnAudius(audius: AudiusInfo) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Audius.pageUri(audius)))
        } catch (_: ActivityNotFoundException) {
            toast(getString(R.string.no_browser))
        }
    }

    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_SHORT).show()

    @Composable
    private fun App() {
        var granted by remember { mutableStateOf(hasAudioPermission()) }
        var requested by rememberSaveable { mutableStateOf(false) }
        // Android stops showing the dialog after repeated denials; only settings helps then.
        var canAskAgain by rememberSaveable { mutableStateOf(true) }
        val askPermission = rememberLauncherForActivityResult(
            ActivityResultContracts.RequestPermission(),
        ) { allowed ->
            granted = allowed
            canAskAgain = shouldShowRequestPermissionRationale(AudioPermission)
            if (allowed) library.load()
        }

        LaunchedEffect(Unit) {
            if (!granted && !requested) {
                requested = true
                askPermission.launch(AudioPermission)
            }
        }
        // Runs on every return to the app, so it notices a change made in settings and new files.
        LifecycleStartEffect(Unit) {
            granted = hasAudioPermission()
            if (granted) library.load() else library.withoutPhoneSongs()
            library.checkAudiusSongs()
            onStopOrDispose { }
        }

        val player = rememberPlayerState()
        val likedIds = library.likedIds.collectAsStateWithLifecycle().value.orEmpty()
        val navigator = rememberNavigator()
        val sheet = rememberPlayerSheetState()
        val song = player?.song
        var addingToPlaylist by remember { mutableStateOf<Song?>(null) }
        val messages = remember { SnackbarHostState() }
        val scope = rememberCoroutineScope()

        BackHandler(navigator.canGoBack) { navigator.back() }
        BackHandler(sheet.isOpen && song != null) { sheet.close() }
        // An emptied queue leaves nothing to show.
        LaunchedEffect(player, song) {
            if (player != null && song == null) sheet.close()
        }

        fun openPage(page: Page) {
            sheet.close()
            navigator.open(page)
        }
        val onQueue = {
            if (sheet.isOpen) openPage(Page(PageKind.Queue)) else navigator.toggleQueue()
        }
        val actions = SongActions(
            currentId = song?.id,
            likedIds = likedIds,
            onPlay = { songs, index -> player?.play(songs, index) },
            onPlayAll = { songs, shuffled -> player?.playAll(songs, shuffled) },
            onLike = { library.toggleLike(it) },
            onPlayNext = { chosen ->
                player?.let {
                    it.playNext(chosen)
                    toast(getString(R.string.added_next))
                }
            },
            onAddToQueue = { chosen ->
                player?.let {
                    val key = it.addToQueue(chosen)
                    scope.launch {
                        messages.currentSnackbarData?.dismiss()
                        val answer = messages.showSnackbar(
                            getString(R.string.added_to_queue),
                            actionLabel = getString(R.string.undo),
                            duration = SnackbarDuration.Short,
                        )
                        if (answer == SnackbarResult.ActionPerformed) it.removeFromQueue(key)
                    }
                }
            },
            onAddToPlaylist = { addingToPlaylist = it },
            onViewArtist = { chosen ->
                openPage(
                    if (chosen.audius != null) {
                        Page(PageKind.AudiusArtist, chosen.audius.artistId)
                    } else {
                        Page(PageKind.Artist, chosen.artist)
                    },
                )
            },
            onViewAlbum = { chosen ->
                library.findSong(chosen.id)?.let { openPage(Page(PageKind.Album, it.albumId.toString())) }
            },
            onViewOnAudius = ::openOnAudius,
        )
        val noAccess: (@Composable () -> Unit)? = if (granted) {
            null
        } else {
            {
                PermissionMessage(
                    canAskAgain = canAskAgain,
                    onTryAgain = { askPermission.launch(AudioPermission) },
                    onOpenSettings = ::openAppSettings,
                )
            }
        }

        val tiles = rememberCloudTiles()
        val drift = rememberCloudDrift()
        val covered = sheet.coversScreen && song != null

        Box(
            Modifier
                .fillMaxSize()
                // Nothing to draw, or to read out, behind the full-screen player.
                .graphicsLayer { alpha = if (covered) 0f else 1f }
                .then(if (covered) Modifier.clearAndSetSemantics { } else Modifier),
        ) {
            SkyBackground(tiles, drift)
            Scaffold(
                modifier = Modifier
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)),
                containerColor = Color.Transparent,
                contentColor = MaterialTheme.colorScheme.onBackground,
                snackbarHost = { SnackbarHost(messages) { AppSnackbar(it) } },
                bottomBar = {
                    Column {
                        if (player != null && song != null) {
                            MiniPlayer(
                                state = player,
                                song = song,
                                liked = song.id in likedIds,
                                onLike = { library.toggleLike(song) },
                                onQueue = onQueue,
                                sheet = sheet,
                            )
                        }
                        NavigationBar(containerColor = Color.Transparent) {
                            Tab.entries.forEach { item ->
                                NavigationBarItem(
                                    selected = item == navigator.tab,
                                    onClick = { navigator.select(item) },
                                    icon = { AppIcon(item.icon, null) },
                                    label = { Text(stringResource(item.label)) },
                                )
                            }
                        }
                    }
                },
            ) { padding ->
                // Keeps each screen's scroll position while another one is open.
                val screens = rememberSaveableStateHolder()
                AnimatedContent(
                    targetState = navigator.current,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(padding)
                        .consumeWindowInsets(padding)
                        .imePadding(),
                    transitionSpec = { pageChange() },
                    label = "screen",
                ) { shown ->
                    screens.SaveableStateProvider(shown.toString()) {
                        Screen(shown, navigator, player, actions, noAccess)
                    }
                }
            }
        }

        if (player != null && song != null && sheet.isVisible) {
            FullPlayer(
                state = player,
                song = song,
                liked = song.id in likedIds,
                actions = actions,
                onQueue = onQueue,
                sheet = sheet,
                tiles = tiles,
                drift = drift,
            )
        }

        PlaybackProblem(player)

        addingToPlaylist?.let { chosen ->
            AddToPlaylist(chosen, onDone = { addingToPlaylist = null })
        }
    }

    /** [shown] can be a screen that is just leaving, so this must not look at where we are now. */
    @Composable
    private fun Screen(
        shown: Destination,
        navigator: Navigator,
        player: PlayerState?,
        actions: SongActions,
        noAccess: (@Composable () -> Unit)?,
    ) {
        val page = shown.page
        val onBack = { navigator.back() }
        val onOpen = { next: Page -> navigator.open(next) }
        when (page?.kind) {
            null -> when (shown.tab) {
                Tab.Home -> HomeScreen(library, discover, actions, onOpen, noAccess)
                Tab.Discover -> DiscoverScreen(
                    discover,
                    actions,
                    onArtist = { onOpen(Page(PageKind.AudiusArtist, it)) },
                )
                Tab.Library -> LibraryScreen(library, actions, onOpen, noAccess)
            }
            PageKind.Queue -> QueueScreen(player, onBack)
            PageKind.Settings -> SettingsScreen(library, onBack)
            PageKind.AudiusArtist -> AudiusArtistScreen(discover, page.key, actions, onBack)
            PageKind.Liked -> {
                val liked by library.likedSongs.collectAsStateWithLifecycle()
                Loaded(liked, onBack) { LikedPage(it, actions, onBack) }
            }
            PageKind.Playlist -> {
                val playlists by library.playlists.collectAsStateWithLifecycle()
                Loaded(playlists?.find { it.id.toString() == page.key }, onBack) {
                    PlaylistPage(library, it, actions, onBack)
                }
            }
            PageKind.Album -> {
                val albums by library.albums.collectAsStateWithLifecycle()
                Loaded(albums?.find { it.id.toString() == page.key }, onBack) {
                    AlbumPage(it, actions, onBack)
                }
            }
            PageKind.Artist -> {
                val artists by library.artists.collectAsStateWithLifecycle()
                val albums by library.albums.collectAsStateWithLifecycle()
                Loaded(artists?.find { it.name.equals(page.key, ignoreCase = true) }, onBack) { artist ->
                    val ids = artist.songs.map { it.id }.toSet()
                    ArtistPage(
                        artist,
                        albums.orEmpty().filter { album -> album.songs.any { it.id in ids } },
                        actions,
                        onAlbum = { onOpen(Page(PageKind.Album, it.id.toString())) },
                        onBack = onBack,
                    )
                }
            }
        }
    }

    /** A page that is still loading, or whose songs were deleted, only has a way back. */
    @Composable
    private fun <T : Any> Loaded(content: T?, onBack: () -> Unit, page: @Composable (T) -> Unit) {
        if (content != null) page(content) else Header("", onBack = onBack)
    }

    /** Says why the music stopped, over whichever screen is open. */
    @Composable
    private fun PlaybackProblem(player: PlayerState?) {
        val messages = remember { SnackbarHostState() }
        val error = player?.error
        LaunchedEffect(player, error) {
            if (player == null || error == null) return@LaunchedEffect
            // Not worth a message when the next song starts right away.
            delay(PROBLEM_DELAY_MS)
            val message = when {
                player.song?.audius == null -> R.string.cannot_play
                !isOnline(this@MainActivity) -> R.string.offline
                !mayStream(this@MainActivity) -> R.string.needs_wifi
                error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED ||
                    error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT ->
                    R.string.audius_down
                else -> R.string.cannot_stream
            }
            val answer = messages.showSnackbar(
                getString(message),
                actionLabel = getString(R.string.try_again),
                withDismissAction = true,
                duration = SnackbarDuration.Indefinite,
            )
            if (answer == SnackbarResult.ActionPerformed) player.retry()
        }
        Box(
            Modifier
                .fillMaxSize()
                .safeDrawingPadding(),
            contentAlignment = Alignment.TopCenter,
        ) {
            SnackbarHost(messages) {
                AppSnackbar(it)
            }
        }
    }

    @Composable
    private fun AddToPlaylist(song: Song, onDone: () -> Unit) {
        val playlists by library.playlists.collectAsStateWithLifecycle()
        var naming by remember { mutableStateOf(false) }
        fun added(name: String) = toast(getString(R.string.added_to_playlist, name))

        if (naming) {
            NameDialog(
                title = stringResource(R.string.new_playlist),
                onDismiss = onDone,
                onSave = {
                    library.createPlaylist(it, song)
                    added(it)
                },
            )
        } else {
            ChoosePlaylistDialog(
                playlists = playlists.orEmpty(),
                onDismiss = onDone,
                onChoose = {
                    library.addToPlaylist(it.id, song)
                    added(it.name)
                    onDone()
                },
                onNew = { naming = true },
            )
        }
    }
}

@Composable
private fun AppSnackbar(data: SnackbarData) {
    val colors = MaterialTheme.colorScheme
    Snackbar(
        data,
        shape = MenuShape,
        containerColor = colors.surfaceContainerHigh,
        contentColor = colors.onSurface,
        actionColor = colors.primary,
        dismissActionContentColor = colors.onSurface,
    )
}

/** Pages slide in over what opened them, and back out again. Tabs just fade. */
private fun AnimatedContentTransitionScope<Destination>.pageChange(): ContentTransform {
    val direction = when {
        initialState.tab != targetState.tab -> 0
        else -> targetState.depth.compareTo(initialState.depth)
    }
    val enter = fadeIn(tween(260, delayMillis = 40)) +
        slideInHorizontally(tween(300)) { direction * it / 8 }
    val exit = fadeOut(tween(140)) + slideOutHorizontally(tween(300)) { -direction * it / 8 }
    // Not clipped, as some pages also colour the space behind the clock.
    return enter togetherWith exit using SizeTransform(clip = false)
}

@Composable
private fun PermissionMessage(
    canAskAgain: Boolean,
    onTryAgain: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    CloudNotice(stringResource(R.string.permission_message)) {
        Button(onClick = if (canAskAgain) onTryAgain else onOpenSettings) {
            Text(stringResource(if (canAskAgain) R.string.try_again else R.string.open_settings))
        }
    }
}
