package com.lnvqntx.altaria

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.media.ThumbnailUtils
import android.os.Build
import android.util.LruCache
import android.util.Size
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.pow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.withContext

private const val SMALL_PX = 168
private const val LARGE_PX = 1080
private const val MAX_TINT_LUMINANCE = 0.07f
private const val SMALL_CACHE_BYTES = 24 * 1024 * 1024

/** A song's cover. [image] is null when its file has none. [tint] is its overall colour. */
class Art(val image: ImageBitmap?, val tint: Color)

/** Covers in memory. Songs without one are remembered too, so files are not opened again. */
object ArtCache {
    private val small = object : LruCache<Long, Art>(SMALL_CACHE_BYTES) {
        override fun sizeOf(key: Long, value: Art) =
            value.image?.let { it.width * it.height * 4 } ?: 64
    }
    private val large = LruCache<Long, ImageBitmap>(3)

    /** A few at a time. Rows scrolled past before their turn cancel their request. */
    @OptIn(ExperimentalCoroutinesApi::class)
    private val dispatcher = Dispatchers.IO.limitedParallelism(3)

    fun small(songId: Long): Art? = small.get(songId)

    fun large(songId: Long): ImageBitmap? = large.get(songId)

    suspend fun loadSmall(context: Context, songId: Long): Art = small.get(songId)
        ?: withContext(dispatcher) {
            val bitmap = readThumbnail(context, songId)?.let {
                ThumbnailUtils.extractThumbnail(it, minOf(SMALL_PX, it.width), minOf(SMALL_PX, it.height))
            }
            Art(bitmap?.asImageBitmap(), bitmap?.overallColor() ?: coverTint(songId))
                .also { small.put(songId, it) }
        }

    suspend fun loadLarge(context: Context, songId: Long): ImageBitmap? = large.get(songId)
        ?: withContext(dispatcher) {
            readEmbedded(context, songId, LARGE_PX)?.asImageBitmap()?.also { large.put(songId, it) }
        }

    fun clear() {
        small.evictAll()
        large.evictAll()
    }
}

/** Android keeps its own small copies from version 10 on, which are much quicker to open. */
private fun readThumbnail(context: Context, songId: Long): Bitmap? =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        orNull {
            context.contentResolver.loadThumbnail(songUri(songId), Size(SMALL_PX, SMALL_PX), null)
        }
    } else {
        readEmbedded(context, songId, SMALL_PX)
    }

private fun readEmbedded(context: Context, songId: Long, wantedPx: Int): Bitmap? = orNull {
    val retriever = MediaMetadataRetriever()
    val bytes = try {
        retriever.setDataSource(context, songUri(songId))
        retriever.embeddedPicture
    } finally {
        retriever.release()
    } ?: return@orNull null
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
    val side = minOf(options.outWidth, options.outHeight)
    options.inSampleSize = Integer.highestOneBit((side / wantedPx).coerceAtLeast(1))
    options.inJustDecodeBounds = false
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
}

/** Missing, deleted and broken files all fail in their own way, and all just mean no cover. */
private fun orNull(read: () -> Bitmap?): Bitmap? = try {
    read()
} catch (_: Exception) {
    null
}

/** The average colour, with vivid pixels counting for more so it does not turn grey. */
private fun Bitmap.overallColor(): Color {
    val side = 16
    val readable = if (config == Bitmap.Config.ARGB_8888) this else copy(Bitmap.Config.ARGB_8888, false)
    val pixels = IntArray(side * side)
    Bitmap.createScaledBitmap(readable, side, side, true).getPixels(pixels, 0, side, 0, 0, side, side)
    var red = 0f
    var green = 0f
    var blue = 0f
    var total = 0f
    for (pixel in pixels) {
        val color = Color(pixel)
        val weight = 0.05f + maxOf(color.red, color.green, color.blue) -
            minOf(color.red, color.green, color.blue)
        red += color.red * weight
        green += color.green * weight
        blue += color.blue * weight
        total += weight
    }
    return Color(red / total, green / total, blue / total)
}

/** Darkens a colour enough for light text on top of it. */
fun Color.asNightTint(): Color {
    val luminance = luminance()
    if (luminance <= MAX_TINT_LUMINANCE) return this
    val scale = (MAX_TINT_LUMINANCE / luminance).pow(1 / 2.2f)
    return Color(red * scale, green * scale, blue * scale)
}

/** The colour of a drawn cover: always the same for one song, different between songs. */
fun coverTint(id: Long): Color =
    // Steps of the golden angle keep neighbouring ids far apart.
    Color.hsv(((id * 137.508) % 360 + 360).toFloat() % 360, 0.45f, 0.72f)

/** The small cover, or null while it loads. */
@Composable
fun rememberArt(songId: Long): Art? {
    val context = LocalContext.current.applicationContext
    var art by remember(songId) { mutableStateOf(ArtCache.small(songId)) }
    LaunchedEffect(songId) {
        if (art == null) art = ArtCache.loadSmall(context, songId)
    }
    return art
}

@Composable
fun SongArt(songId: Long, modifier: Modifier = Modifier, corner: Dp = 12.dp) {
    val art = rememberArt(songId)
    ArtFrame(modifier, corner) {
        when {
            art == null -> Unit
            art.image == null -> DrawnCover(art.tint)
            else -> CoverImage(art.image)
        }
    }
}

/** For the full-screen player: shows the small cover until the sharp one is ready. */
@Composable
fun LargeSongArt(songId: Long, modifier: Modifier = Modifier, corner: Dp = 28.dp) {
    val context = LocalContext.current.applicationContext
    val art = rememberArt(songId)
    var sharp by remember(songId) { mutableStateOf(ArtCache.large(songId)) }
    LaunchedEffect(songId) {
        if (sharp == null) sharp = ArtCache.loadLarge(context, songId)
    }
    ArtFrame(modifier, corner) {
        val image = sharp ?: art?.image
        when {
            image != null -> CoverImage(image)
            art != null -> DrawnCover(art.tint)
        }
    }
}

@Composable
private fun ArtFrame(modifier: Modifier, corner: Dp, content: @Composable () -> Unit) {
    Box(
        modifier
            .clip(RoundedCornerShape(corner))
            .background(LocalSky.current.cloud.copy(alpha = 0.10f)),
    ) { content() }
}

@Composable
private fun CoverImage(image: ImageBitmap) {
    Image(image, contentDescription = null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
}

// The app's own cloud and note, on a 108 by 108 grid. Same shapes as ic_cloud_note.xml.
private val CloudShape by lazy {
    PathParser()
        .parsePathString("M36,72 A12,12 0 0 1 34,48 A15,15 0 0 1 60,39 A13,13 0 0 1 77,50 A11.2,11.2 0 0 1 74,72 Z")
        .toPath()
}
private val NoteShape by lazy {
    PathParser()
        .parsePathString(
            "M53,46 L67,43 L67,61 A4.5,3.6 0 1 1 64,57.6 L64,49 L56,50.7 L56,64 A4.5,3.6 0 1 1 53,60.6 Z",
        )
        .toPath()
}

/** The cover for songs without one: a cloud with a note, in front of a sky of the song's colour. */
@Composable
fun DrawnCover(tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier.fillMaxSize()) {
        val deep = lerp(tint, Color(0xFF0A1024), 0.55f)
        drawRect(Brush.verticalGradient(listOf(deep, tint)))
        drawRect(
            Brush.radialGradient(
                listOf(Color.White.copy(alpha = 0.25f), Color.Transparent),
                center = center.copy(x = size.width * 0.8f, y = size.height * 0.1f),
                radius = size.minDimension * 0.6f,
            ),
        )
        drawCloudAndNote(Color.White.copy(alpha = 0.92f), deep)
    }
}

fun DrawScope.drawCloudAndNote(cloud: Color, note: Color) {
    // The shapes fill the middle 55 units of their grid; this makes them fill most of the canvas.
    scale(size.minDimension / 72f, pivot = center) {
        drawContext.transform.translate(center.x - 54f, center.y - 54f)
        drawPath(CloudShape, cloud)
        drawPath(NoteShape, note)
    }
}
