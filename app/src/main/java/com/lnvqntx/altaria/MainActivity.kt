package com.lnvqntx.altaria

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
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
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

private enum class Tab(@StringRes val label: Int, @DrawableRes val icon: Int) {
    Songs(R.string.songs, R.drawable.ic_note),
    Liked(R.string.liked, R.drawable.ic_favorite),
    Playlists(R.string.playlists, R.drawable.ic_list),
}

/** Screens that cover the tabs until closed. */
private enum class Overlay { Queue, Settings }

class MainActivity : ComponentActivity() {
    private val library: LibraryViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        // Both themes are dark, so the clock and battery icons are always light.
        val bars = SystemBarStyle.dark(AndroidColor.TRANSPARENT)
        enableEdgeToEdge(bars, bars)
        setContent {
            LaunchedEffect(library.theme) { applyToWindow(library.theme) }
            println("DBG compose " + library.theme + " " + this)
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
            if (granted) library.load()
            onStopOrDispose { }
        }

        val player = rememberPlayerState()
        val likedIds = library.likedIds.collectAsStateWithLifecycle().value.orEmpty()

        var tab by rememberSaveable { mutableStateOf(Tab.Songs) }
        var playlistId by rememberSaveable { mutableStateOf<Long?>(null) }
        var overlay by rememberSaveable { mutableStateOf<Overlay?>(null) }
        var addingToPlaylist by remember { mutableStateOf<Song?>(null) }

        BackHandler(tab == Tab.Playlists && playlistId != null) { playlistId = null }
        BackHandler(overlay != null) { overlay = null }

        val sheet = rememberPlayerSheetState()
        val songId = player?.songId?.toLongOrNull()
        val onQueue = {
            overlay = if (overlay == Overlay.Queue && !sheet.isOpen) null else Overlay.Queue
            sheet.close()
        }
        BackHandler(sheet.isOpen && songId != null) { sheet.close() }
        // An emptied queue leaves nothing to show.
        LaunchedEffect(player, songId) {
            if (player != null && songId == null) sheet.close()
        }

        val tiles = rememberCloudTiles()
        val drift = rememberCloudDrift()
        val covered = sheet.coversScreen && songId != null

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
                        if (player != null && songId != null) {
                            MiniPlayer(
                                state = player,
                                songId = songId,
                                liked = songId in likedIds,
                                onLike = { library.toggleLike(songId) },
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
                                        if (item == tab && overlay == null) playlistId = null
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
                    if (!granted) {
                        PermissionMessage(
                            canAskAgain = canAskAgain,
                            onTryAgain = { askPermission.launch(AudioPermission) },
                            onOpenSettings = ::openAppSettings,
                        )
                        return@Box
                    }
                    val actions = SongActions(
                        currentId = player?.songId,
                        likedIds = likedIds,
                        onPlay = { songs, index -> player?.play(songs, index) },
                        onLike = { library.toggleLike(it.id) },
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
                    )
                    val openPlaylist = playlistId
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
                        else -> screens.SaveableStateProvider(tab.name) {
                            when (tab) {
                                Tab.Songs -> SongsScreen(
                                    library,
                                    actions,
                                    onSettings = { overlay = Overlay.Settings },
                                )
                                Tab.Liked -> LikedScreen(library, actions)
                                Tab.Playlists -> PlaylistsScreen(library, onOpen = { playlistId = it })
                            }
                        }
                    }
                }
            }
        }

        if (player != null && songId != null && sheet.isVisible) {
            FullPlayer(
                state = player,
                songId = songId,
                liked = songId in likedIds,
                onLike = { library.toggleLike(songId) },
                onQueue = onQueue,
                sheet = sheet,
                tiles = tiles,
                drift = drift,
            )
        }

        addingToPlaylist?.let { song ->
            AddToPlaylist(song, onDone = { addingToPlaylist = null })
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
