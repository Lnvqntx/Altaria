package com.lnvqntx.altaria

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect

private val AudioPermission =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        Manifest.permission.READ_MEDIA_AUDIO
    } else {
        Manifest.permission.READ_EXTERNAL_STORAGE
    }

class MainActivity : ComponentActivity() {
    private val library: LibraryViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            AltariaTheme {
                HomeScreen()
            }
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

        Scaffold(
            modifier = Modifier
                .background(Brush.verticalGradient(listOf(NightSky, DeepBlue)))
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)),
            containerColor = Color.Transparent,
            contentColor = MaterialTheme.colorScheme.onBackground,
            topBar = {
                Text(
                    text = stringResource(R.string.app_name),
                    style = MaterialTheme.typography.headlineMedium,
                    modifier = Modifier
                        .statusBarsPadding()
                        .padding(16.dp),
                )
            },
            bottomBar = {
                if (player?.songId != null) MiniPlayer(player)
            },
        ) { padding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                contentAlignment = Alignment.Center,
            ) {
                val songs = library.songs
                when {
                    !granted -> PermissionMessage(
                        canAskAgain = canAskAgain,
                        onTryAgain = { askPermission.launch(AudioPermission) },
                        onOpenSettings = ::openAppSettings,
                    )
                    songs == null -> Unit
                    songs.isEmpty() -> Text(stringResource(R.string.no_songs))
                    else -> SongList(
                        songs = songs,
                        currentId = player?.songId,
                        onPlay = { index -> player?.play(songs, index) },
                    )
                }
            }
        }
    }
}

@Composable
private fun PermissionMessage(
    canAskAgain: Boolean,
    onTryAgain: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    Column(
        modifier = Modifier.padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(stringResource(R.string.permission_message), textAlign = TextAlign.Center)
        Button(onClick = if (canAskAgain) onTryAgain else onOpenSettings) {
            Text(stringResource(if (canAskAgain) R.string.try_again else R.string.open_settings))
        }
    }
}

@Composable
private fun SongList(songs: List<Song>, currentId: String?, onPlay: (Int) -> Unit) {
    LazyColumn(Modifier.fillMaxSize()) {
        itemsIndexed(songs, key = { _, song -> song.id }) { index, song ->
            SongRow(
                song = song,
                isCurrent = song.id.toString() == currentId,
                onClick = { onPlay(index) },
            )
        }
    }
}

@Composable
private fun SongRow(song: Song, isCurrent: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val faded = colors.onBackground.copy(alpha = 0.7f)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                text = song.title,
                style = MaterialTheme.typography.bodyLarge,
                color = if (isCurrent) colors.primary else colors.onBackground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = song.artist,
                style = MaterialTheme.typography.bodyMedium,
                color = faded,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Text(
            text = formatTime(song.durationMs),
            style = MaterialTheme.typography.bodyMedium,
            color = faded,
        )
    }
}
