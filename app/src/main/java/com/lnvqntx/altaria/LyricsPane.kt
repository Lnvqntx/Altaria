package com.lnvqntx.altaria

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest

private const val FOLLOW_STEP_MS = 150L

/** After scrolling by hand, the lyrics wait this long before they follow the song again. */
private const val READING_PAUSE_MS = 4_000L

@Composable
fun LyricsPane(state: PlayerState, song: Song, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var attempt by remember { mutableIntStateOf(0) }
    var isLoading by remember(song.id, attempt) { mutableStateOf(true) }
    var lyrics by remember(song.id, attempt) { mutableStateOf<Lyrics?>(null) }
    LaunchedEffect(song.id, attempt) {
        lyrics = loadLyrics(context.applicationContext, song)
        isLoading = false
    }
    val chooseFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { folder ->
        if (folder != null) {
            rememberLyricsFolder(context, folder)
            attempt++
        }
    }
    Box(modifier) {
        val found = lyrics
        when {
            isLoading -> Unit
            found != null -> LyricsText(state, found)
            song.audius != null -> CloudMessage(stringResource(R.string.no_lyrics_audius))
            else -> CloudMessage(stringResource(R.string.no_lyrics)) {
                Button(onClick = { chooseFolder.launch(null) }) {
                    Text(stringResource(R.string.lyrics_folder))
                }
            }
        }
    }
}

@Composable
private fun LyricsText(state: PlayerState, lyrics: Lyrics) {
    val listState = rememberLazyListState()
    val current by remember(lyrics) { derivedStateOf { lyrics.lineAt(state.positionMs) } }
    LaunchedEffect(state.isPlaying, lyrics) {
        while (state.isPlaying && lyrics.isTimed) {
            state.refreshPosition()
            delay(FOLLOW_STEP_MS)
        }
    }
    val isReading = rememberIsReading(listState)
    LaunchedEffect(current, isReading, lyrics) {
        if (lyrics.isTimed && current >= 0 && !isReading) listState.centerOn(current)
    }
    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .fadedEdges(),
    ) {
        LazyColumn(
            Modifier.fillMaxSize(),
            state = listState,
            // Lets the first and the last line reach the middle.
            contentPadding = PaddingValues(vertical = if (lyrics.isTimed) maxHeight * 0.4f else 32.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            itemsIndexed(lyrics.lines) { index, line ->
                val colors = MaterialTheme.colorScheme
                val color by animateColorAsState(
                    when {
                        !lyrics.isTimed -> colors.onSurface
                        index == current -> colors.primary
                        else -> colors.onSurfaceVariant.copy(alpha = 0.75f)
                    },
                    label = "line",
                )
                Text(
                    text = line.text.ifEmpty { if (lyrics.isTimed) "♪" else "" },
                    color = color,
                    style = with(MaterialTheme.typography) { if (lyrics.isTimed) headlineSmall else titleMedium },
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .then(
                            if (line.timeMs != null) {
                                Modifier.clickable { state.seekTo(line.timeMs) }
                            } else {
                                Modifier
                            },
                        )
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                )
            }
        }
    }
}

/** True from the moment a finger moves the list until a few seconds after it let go. */
@Composable
private fun rememberIsReading(listState: LazyListState): Boolean {
    var isReading by remember(listState) { mutableStateOf(false) }
    LaunchedEffect(listState) {
        listState.interactionSource.interactions.collectLatest { interaction ->
            if (interaction is DragInteraction.Start) {
                isReading = true
            } else if (interaction is DragInteraction.Stop || interaction is DragInteraction.Cancel) {
                delay(READING_PAUSE_MS)
                isReading = false
            }
        }
    }
    return isReading
}

private suspend fun LazyListState.centerOn(index: Int) {
    fun line() = layoutInfo.visibleItemsInfo.find { it.index == index }
    if (line() == null) scrollToItem(index)
    val line = line() ?: return
    val middle = (layoutInfo.viewportStartOffset + layoutInfo.viewportEndOffset) / 2
    animateScrollBy((line.offset + line.size / 2 - middle).toFloat())
}

/** Lines appear and disappear softly at the top and bottom. */
private fun Modifier.fadedEdges(): Modifier = drawWithContent {
    drawIntoCanvas { canvas ->
        canvas.saveLayer(Rect(Offset.Zero, size), Paint())
        drawContent()
        drawRect(
            Brush.verticalGradient(
                0f to Color.Transparent,
                0.1f to Color.Black,
                0.9f to Color.Black,
                1f to Color.Transparent,
            ),
            blendMode = BlendMode.DstIn,
        )
        canvas.restore()
    }
}
