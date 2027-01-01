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
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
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

private enum class Tab(@StringRes val label: Int, @DrawableRes val icon: Int) {
    Songs(R.string.songs, R.drawable.ic_note),
    Discover(R.string.discover, R.drawable.ic_cloud),
    Liked(R.string.liked, R.drawable.ic_favorite),
    Playlists(R.string.playlists, R.drawable.ic_list),
}

private const val PROBLEM_DELAY_MS = 400L

/** Screens that cover the tabs until closed. */
private enum class Overlay { Queue, Settings }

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
                HomeScreen()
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
    private fun HomeScreen() {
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

        var tab by rememberSaveable { mutableStateOf(Tab.Songs) }
        var playlistId by rememberSaveable { mutableStateOf<Long?>(null) }
        var artistId by rememberSaveable { mutableStateOf<String?>(null) }
        var overlay by rememberSaveable { mutableStateOf<Overlay?>(null) }
        var addingToPlaylist by remember { mutableStateOf<Song?>(null) }

        BackHandler(tab == Tab.Playlists && playlistId != null) { playlistId = null }
        BackHandler(tab == Tab.Discover && artistId != null) { artistId = null }
        BackHandler(overlay != null) { overlay = null }

        val sheet = rememberPlayerSheetState()
        val song = player?.song
        val onViewArtist = { audius: AudiusInfo ->
            artistId = audius.artistId
            tab = Tab.Discover
            overlay = null
            sheet.close()
        }
        val onQueue = {
            overlay = if (overlay == Overlay.Queue && !sheet.isOpen) null else Overlay.Queue
            sheet.close()
        }
        BackHandler(sheet.isOpen && song != null) { sheet.close() }
        // An emptied queue leaves nothing to show.
        LaunchedEffect(player, song) {
            if (player != null && song == null) sheet.close()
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
                                    selected = item == tab,
                                    onClick = {
                                        // Tapping the open tab again goes back to its first screen.
                                        if (item == tab && overlay == null) {
                                            playlistId = null
                                            artistId = null
                                        }
                                        overlay = null
                                        tab = item
                                    },
                                    icon = { AppIcon(item.icon, null) },
                                    label = { Text(stringResource(item.label)) },
                                )
                            }
                        }
                    }
                },
            ) { padding ->
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(padding)
                        .consumeWindowInsets(padding)
                        .imePadding(),
                    contentAlignment = Alignment.Center,
                ) {
                    if (!granted && tab == Tab.Songs && overlay == null) {
                        PermissionMessage(
                            canAskAgain = canAskAgain,
                            onTryAgain = { askPermission.launch(AudioPermission) },
                            onOpenSettings = ::openAppSettings,
                        )
                        return@Box
                    }
                    val actions = SongActions(
                        currentId = song?.id,
                        likedIds = likedIds,
                        onPlay = { songs, index -> player?.play(songs, index) },
                        onLike = { library.toggleLike(it) },
                        onPlayNext = { song ->
                            player?.let {
                                it.playNext(song)
                                toast(getString(R.string.added_next))
                            }
                        },
                        onAddToQueue = { song ->
                            player?.let {
                                it.addToQueue(song)
                                toast(getString(R.string.added_to_queue))
                            }
                        },
                        onAddToPlaylist = { addingToPlaylist = it },
                        onViewArtist = onViewArtist,
                        onViewOnAudius = ::openOnAudius,
                    )
                    val openPlaylist = playlistId
                    val openArtist = artistId
                    // Keeps each screen's scroll position while another one is open.
                    val screens = rememberSaveableStateHolder()
                    when {
                        overlay == Overlay.Queue -> QueueScreen(player, onBack = { overlay = null })
                        overlay == Overlay.Settings -> SettingsScreen(library, onBack = { overlay = null })
                        tab == Tab.Playlists && openPlaylist != null ->
                            screens.SaveableStateProvider("playlist $openPlaylist") {
                                PlaylistScreen(
                                    library,
                                    openPlaylist,
                                    actions,
                                    onBack = { playlistId = null },
                                )
                            }
                        tab == Tab.Discover && openArtist != null ->
                            screens.SaveableStateProvider("artist $openArtist") {
                                ArtistScreen(
                                    discover,
                                    openArtist,
                                    actions,
                                    onBack = { artistId = null },
                                )
                            }
                        else -> screens.SaveableStateProvider(tab.name) {
                            when (tab) {
                                Tab.Songs -> SongsScreen(
                                    library,
                                    actions,
                                    onSettings = { overlay = Overlay.Settings },
                                )
                                Tab.Discover -> DiscoverScreen(
                                    discover,
                                    actions,
                                    onArtist = { artistId = it },
                                )
                                Tab.Liked -> LikedScreen(library, actions)
                                Tab.Playlists -> PlaylistsScreen(library, onOpen = { playlistId = it })
                            }
                        }
                    }
                }
            }
        }

        if (player != null && song != null && sheet.isVisible) {
            FullPlayer(
                state = player,
                song = song,
                liked = song.id in likedIds,
                onLike = { library.toggleLike(song) },
                onQueue = onQueue,
                onViewArtist = onViewArtist,
                onViewOnAudius = ::openOnAudius,
                sheet = sheet,
                tiles = tiles,
                drift = drift,
            )
        }

        PlaybackProblem(player)

        addingToPlaylist?.let { song ->
            AddToPlaylist(song, onDone = { addingToPlaylist = null })
        }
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
                Snackbar(
                    it,
                    shape = MenuShape,
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    actionColor = MaterialTheme.colorScheme.primary,
                    dismissActionContentColor = MaterialTheme.colorScheme.onSurface,
                )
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
private fun PermissionMessage(
    canAskAgain: Boolean,
    onTryAgain: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    CloudMessage(stringResource(R.string.permission_message)) {
        Button(onClick = if (canAskAgain) onTryAgain else onOpenSettings) {
            Text(stringResource(if (canAskAgain) R.string.try_again else R.string.open_settings))
        }
    }
}
