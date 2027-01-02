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
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.pow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.withContext

private const val SMALL_PX = 168
private const val MEDIUM_PX = 480
private const val LARGE_PX = 1080
private const val ARTIST_PX = 320
private const val MAX_TINT_LUMINANCE = 0.07f
private const val MEDIUM_CACHE_BYTES = 32 * 1024 * 1024
private const val SMALL_CACHE_BYTES = 24 * 1024 * 1024

/** A song's cover. [image] is null when its file has none. [tint] is its overall colour. */
class Art(val image: ImageBitmap?, val tint: Color)

/** Covers in memory. Songs without one are remembered too, so files are not opened again. */
object ArtCache {
    private val small = object : LruCache<Long, Art>(SMALL_CACHE_BYTES) {
        override fun sizeOf(key: Long, value: Art) =
            value.image?.let { it.width * it.height * 4 } ?: 64
    }
    private val medium = object : LruCache<Long, ImageBitmap>(MEDIUM_CACHE_BYTES) {
        override fun sizeOf(key: Long, value: ImageBitmap) = value.width * value.height * 4
    }
    private val large = LruCache<Long, ImageBitmap>(3)
    private val photos = LruCache<String, ImageBitmap>(8)
    private val artists = LruCache<String, ImageBitmap>(40)

    /** A few at a time. Rows scrolled past before their turn cancel their request. */
    @OptIn(ExperimentalCoroutinesApi::class)
    private val dispatcher = Dispatchers.IO.limitedParallelism(3)

    /** Separate, so a slow connection never holds up the covers on the phone. */
    @OptIn(ExperimentalCoroutinesApi::class)
    private val webDispatcher = Dispatchers.IO.limitedParallelism(4)

    fun small(songId: Long): Art? = small.get(songId)

    fun medium(songId: Long): ImageBitmap? = medium.get(songId)

    fun large(songId: Long): ImageBitmap? = large.get(songId)

    suspend fun loadSmall(context: Context, song: Song): Art = small.get(song.id)
        ?: withContext(if (song.audius != null) webDispatcher else dispatcher) {
            val picture = if (song.audius != null) {
                readWeb(song.audius.covers, SMALL_PX)
            } else {
                readThumbnail(context, song.id, SMALL_PX)
            }
            val bitmap = picture?.squared(SMALL_PX)
            Art(bitmap?.asImageBitmap(), bitmap?.overallColor() ?: coverTint(song.id)).also {
                // A cover that did not arrive may do so next time.
                if (bitmap != null || song.audius?.covers.isNullOrEmpty()) small.put(song.id, it)
            }
        }

    /** For cards. Null when the song has no cover. */
    suspend fun loadMedium(context: Context, song: Song): ImageBitmap? = medium.get(song.id)
        ?: withContext(if (song.audius != null) webDispatcher else dispatcher) {
            val picture = if (song.audius != null) {
                readWeb(song.audius.covers, MEDIUM_PX)
            } else {
                readThumbnail(context, song.id, MEDIUM_PX)
            }
            picture?.squared(MEDIUM_PX)?.asImageBitmap()?.also { medium.put(song.id, it) }
        }

    suspend fun loadPhoto(context: Context, name: String): ImageBitmap? = photos.get(name)
        ?: withContext(dispatcher) {
            orNull { BitmapFactory.decodeFile(PlaylistPhotos.fileOf(context, name).path) }
                ?.asImageBitmap()?.also { photos.put(name, it) }
        }

    fun photo(name: String): ImageBitmap? = photos.get(name)

    suspend fun loadLarge(context: Context, song: Song): ImageBitmap? = large.get(song.id)
        ?: withContext(if (song.audius != null) webDispatcher else dispatcher) {
            val picture = if (song.audius != null) {
                readWeb(song.audius.covers.map { it.replace("480x480", "1000x1000") }, LARGE_PX)
            } else {
                readEmbedded(context, song.id, LARGE_PX)
            }
            picture?.asImageBitmap()?.also { large.put(song.id, it) }
        }

    suspend fun loadArtist(artist: AudiusArtist): ImageBitmap? = artists.get(artist.id)
        ?: withContext(webDispatcher) {
            readWeb(artist.covers, ARTIST_PX)?.squared(ARTIST_PX)?.asImageBitmap()
                ?.also { artists.put(artist.id, it) }
        }

    fun artist(artistId: String): ImageBitmap? = artists.get(artistId)

    fun clear() {
        small.evictAll()
        medium.evictAll()
        large.evictAll()
        photos.evictAll()
        artists.evictAll()
    }
}

/** Android keeps its own small copies from version 10 on, which are much quicker to open. */
private fun readThumbnail(context: Context, songId: Long, px: Int): Bitmap? =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        orNull {
            context.contentResolver.loadThumbnail(songUri(songId), Size(px, px), null)
        }
    } else {
        readEmbedded(context, songId, px)
    }

private fun readEmbedded(context: Context, songId: Long, wantedPx: Int): Bitmap? = orNull {
    val retriever = MediaMetadataRetriever()
    val bytes = try {
        retriever.setDataSource(context, songUri(songId))
        retriever.embeddedPicture
    } finally {
        retriever.release()
    }
    bytes?.let { decode(it, wantedPx) }
}

private fun readWeb(addresses: List<String>, wantedPx: Int): Bitmap? =
    addresses.firstNotNullOfOrNull { address -> orNull { decode(Audius.fetch(address), wantedPx) } }

private fun Bitmap.squared(px: Int): Bitmap =
    minOf(px, width, height).let { ThumbnailUtils.extractThumbnail(this, it, it) }

private fun decode(bytes: ByteArray, wantedPx: Int): Bitmap? {
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
    val side = minOf(options.outWidth, options.outHeight)
    options.inSampleSize = Integer.highestOneBit((side / wantedPx).coerceAtLeast(1))
    options.inJustDecodeBounds = false
    return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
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
fun rememberArt(song: Song): Art? {
    val context = LocalContext.current.applicationContext
    var art by remember(song.id) { mutableStateOf(ArtCache.small(song.id)) }
    LaunchedEffect(song.id) {
        if (art == null) art = ArtCache.loadSmall(context, song)
    }
    return art
}

@Composable
fun SongArt(song: Song, modifier: Modifier = Modifier, corner: Dp = 12.dp) {
    val art = rememberArt(song)
    Box(modifier) {
        ArtFrame(Modifier.fillMaxSize(), corner) {
            when {
                art == null -> Unit
                art.image == null -> DrawnCover(art.tint)
                else -> CoverImage(art.image)
            }
        }
        if (song.audius != null) AudiusBadge(18.dp, Modifier.align(Alignment.BottomEnd))
    }
}

/** For cards and headers: a sharper picture than [SongArt], which it shows until that is ready. */
@Composable
fun CardArt(song: Song, modifier: Modifier = Modifier, corner: Dp = 18.dp, badge: Boolean = true) {
    val context = LocalContext.current.applicationContext
    val art = rememberArt(song)
    var sharp by remember(song.id) { mutableStateOf(ArtCache.medium(song.id)) }
    LaunchedEffect(song.id, art) {
        if (sharp == null && art?.image != null) sharp = ArtCache.loadMedium(context, song)
    }
    Box(modifier) {
        ArtFrame(Modifier.fillMaxSize(), corner) {
            val image = sharp ?: art?.image
            when {
                image != null -> CoverImage(image)
                art != null -> DrawnCover(art.tint)
            }
        }
        if (badge && song.audius != null) {
            AudiusBadge(
                24.dp,
                Modifier
                    .align(Alignment.BottomEnd)
                    .padding(6.dp),
            )
        }
    }
}

/** The chosen photo, or the covers of the first four songs, or of the first when there are less. */
@Composable
fun PlaylistCover(
    playlistId: Long,
    songs: List<Song>,
    photo: String?,
    modifier: Modifier = Modifier,
    corner: Dp = 12.dp,
) {
    val context = LocalContext.current.applicationContext
    var picture by remember(photo) { mutableStateOf(photo?.let(ArtCache::photo)) }
    LaunchedEffect(photo) {
        if (photo != null && picture == null) picture = ArtCache.loadPhoto(context, photo)
    }
    ArtFrame(modifier, corner) {
        val shown = picture
        when {
            shown != null -> CoverImage(shown)
            songs.isEmpty() -> DrawnCover(coverTint(playlistId))
            songs.size < 4 -> CardArt(songs[0], Modifier.fillMaxSize(), corner = 0.dp, badge = false)
            else -> Column {
                for (pair in songs.take(4).chunked(2)) {
                    Row(Modifier.weight(1f)) {
                        for (song in pair) {
                            CardArt(
                                song,
                                Modifier
                                    .weight(1f)
                                    .fillMaxHeight(),
                                corner = 0.dp,
                                badge = false,
                            )
                        }
                    }
                }
            }
        }
    }
}

/** The cover of the liked songs: a heart in the evening sky of the theme. */
@Composable
fun LikedCover(modifier: Modifier = Modifier, corner: Dp = 12.dp) {
    val colors = MaterialTheme.colorScheme
    ArtFrame(modifier, corner) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Brush.linearGradient(listOf(colors.secondaryContainer, colors.primary))),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painterResource(R.drawable.ic_favorite),
                contentDescription = null,
                tint = colors.onPrimary,
                modifier = Modifier.fillMaxSize(0.5f),
            )
        }
    }
}

/** For the full-screen player: shows the small cover until the sharp one is ready. */
@Composable
fun LargeSongArt(song: Song, modifier: Modifier = Modifier, corner: Dp = 28.dp) {
    val context = LocalContext.current.applicationContext
    val art = rememberArt(song)
    var sharp by remember(song.id) { mutableStateOf(ArtCache.large(song.id)) }
    LaunchedEffect(song.id) {
        if (sharp == null) sharp = ArtCache.loadLarge(context, song)
    }
    Box(modifier) {
        ArtFrame(Modifier.fillMaxSize(), corner) {
            val image = sharp ?: art?.image
            when {
                image != null -> CoverImage(image)
                art != null -> DrawnCover(art.tint)
            }
        }
        if (song.audius != null) {
            AudiusBadge(
                36.dp,
                Modifier
                    .align(Alignment.BottomEnd)
                    .padding(12.dp),
            )
        }
    }
}

/** The small cloud that marks a streamed song. */
@Composable
private fun AudiusBadge(size: Dp, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    Icon(
        painterResource(R.drawable.ic_cloud),
        contentDescription = stringResource(R.string.from_audius),
        tint = colors.primary,
        modifier = modifier
            .background(colors.surface, CircleShape)
            .padding(size * 0.14f)
            .size(size * 0.72f),
    )
}

@Composable
fun ArtistPicture(artist: AudiusArtist, modifier: Modifier = Modifier) {
    var image by remember(artist.id) { mutableStateOf(ArtCache.artist(artist.id)) }
    LaunchedEffect(artist.id) {
        if (image == null) image = ArtCache.loadArtist(artist)
    }
    Box(
        modifier
            .clip(CircleShape)
            .background(LocalSky.current.cloud.copy(alpha = 0.10f)),
    ) {
        val picture = image
        if (picture != null) CoverImage(picture) else DrawnCover(coverTint(artist.id.hashCode().toLong()))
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
fun CoverImage(image: ImageBitmap) {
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
