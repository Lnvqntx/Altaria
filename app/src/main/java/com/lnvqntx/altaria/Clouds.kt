package com.lnvqntx.altaria

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.database.ContentObserver
import android.graphics.Bitmap
import android.graphics.Canvas as BitmapCanvas
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.animation.core.withInfiniteAnimationFrameNanos
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.FloatState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlin.math.ceil
import kotlin.random.Random
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** The drift is slow enough that drawing it more often than this would only cost battery. */
private const val FRAME_DELAY_MS = 24L
private const val TILE_PX = 512

/** One depth of clouds. Nearer ones are bigger, lower and faster. */
private class CloudLayer(
    val seed: Int,
    val count: Int,
    val width: ClosedFloatingPointRange<Float>,
    val height: ClosedFloatingPointRange<Float>,
    val alpha: Float,
    val dpPerSecond: Float,
) {
    /** A square tile that repeats sideways without a seam. */
    fun render(): ImageBitmap {
        val bitmap = Bitmap.createBitmap(TILE_PX, TILE_PX, Bitmap.Config.ARGB_8888)
        val canvas = BitmapCanvas(bitmap)
        val random = Random(seed)
        fun between(range: ClosedFloatingPointRange<Float>) =
            range.start + random.nextFloat() * (range.endInclusive - range.start)

        repeat(count) { index ->
            val centre = (index + random.nextFloat() * 0.6f) / count * TILE_PX
            val base = between(height) * TILE_PX
            val cloudWidth = between(width) * TILE_PX
            repeat(PUFFS) { puff ->
                // From -1 to 1 across the cloud, with the biggest puffs in the middle.
                val across = puff / (PUFFS - 1f) * 2 - 1
                val radius = cloudWidth * (0.30f - 0.16f * across * across) * (0.8f + random.nextFloat() * 0.4f)
                val x = centre + across * cloudWidth * 0.42f
                // The middle is heaped up, and the base stays nearly flat.
                val y = base - radius * (0.35f + random.nextFloat() * 0.55f * (1 - across * across))
                for (wrapped in listOf(x - TILE_PX, x, x + TILE_PX)) canvas.drawPuff(wrapped, y, radius)
            }
        }
        return bitmap.asImageBitmap()
    }

    private fun BitmapCanvas.drawPuff(x: Float, y: Float, radius: Float) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.shader = RadialGradient(
            x, y, radius,
            intArrayOf(0xA0FFFFFF.toInt(), 0x78FFFFFF, 0x00FFFFFF),
            floatArrayOf(0f, 0.55f, 1f),
            Shader.TileMode.CLAMP,
        )
        drawCircle(x, y, radius, paint)
    }

    private companion object {
        const val PUFFS = 7
    }
}

// The alphas stay low so text over the clouds is always easy to read.
private val Layers = listOf(
    CloudLayer(3, count = 4, width = 0.14f..0.22f, height = 0.10f..0.55f, alpha = 0.09f, dpPerSecond = 3f),
    CloudLayer(11, count = 4, width = 0.24f..0.34f, height = 0.35f..0.85f, alpha = 0.11f, dpPerSecond = 7f),
    CloudLayer(29, count = 5, width = 0.40f..0.55f, height = 0.92f..1.04f, alpha = 0.12f, dpPerSecond = 13f),
)

private class Star(val x: Float, val y: Float, val radiusDp: Float, val alpha: Float)

private val Stars = Random(7).let { random ->
    List(45) {
        Star(
            x = random.nextFloat(),
            y = random.nextFloat() * random.nextFloat() * 0.7f,
            radiusDp = 0.5f + random.nextFloat() * 0.6f,
            alpha = 0.15f + random.nextFloat() * 0.35f,
        )
    }
}

/** Seconds of drift so far. Read it only while drawing, so that nothing recomposes. */
@Composable
fun rememberCloudDrift(): FloatState {
    val seconds = remember { mutableFloatStateOf(0f) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val allowed = rememberDriftAllowed()
    LaunchedEffect(lifecycle, allowed) {
        if (!allowed) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            var last = withInfiniteAnimationFrameNanos { it }
            while (true) {
                delay(FRAME_DELAY_MS)
                withInfiniteAnimationFrameNanos { now ->
                    seconds.floatValue += (now - last) / 1_000_000_000f
                    last = now
                }
            }
        }
    }
    return seconds
}

/** False while the battery saver is on or animations are switched off in the phone's settings. */
@Composable
private fun rememberDriftAllowed(): Boolean {
    val context = LocalContext.current.applicationContext
    fun check() = !context.getSystemService(PowerManager::class.java).isPowerSaveMode &&
        Settings.Global.getFloat(
            context.contentResolver,
            Settings.Global.ANIMATOR_DURATION_SCALE,
            1f,
        ) > 0f

    var allowed by remember { mutableStateOf(check()) }
    DisposableEffect(context) {
        val powerSaver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                allowed = check()
            }
        }
        ContextCompat.registerReceiver(
            context,
            powerSaver,
            IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        val animations = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                allowed = check()
            }
        }
        context.contentResolver.registerContentObserver(
            Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE),
            false,
            animations,
        )
        allowed = check()
        onDispose {
            context.unregisterReceiver(powerSaver)
            context.contentResolver.unregisterContentObserver(animations)
        }
    }
    return allowed
}

/** The cloud tiles, drawn once in the background. They are white; each theme tints them. */
@Composable
fun rememberCloudTiles(): List<ImageBitmap> {
    val tiles by produceState(emptyList<ImageBitmap>()) {
        value = withContext(Dispatchers.Default) { Layers.map(CloudLayer::render) }
    }
    return tiles
}

/** The night sky. The full-screen player tints it, and thins the clouds to keep text readable. */
@Composable
fun SkyBackground(
    tiles: List<ImageBitmap>,
    drift: FloatState,
    modifier: Modifier = Modifier,
    top: Color = LocalSky.current.top,
    middle: Color = LocalSky.current.middle,
    bottom: Color = LocalSky.current.bottom,
    cloudStrength: Float = 1f,
) {
    val sky = LocalSky.current
    Box(
        modifier
            .fillMaxSize()
            .clipToBounds()
            .background(Brush.verticalGradient(listOf(top, middle, bottom)))
            .drawBehind {
                // Moonlight from beyond the top corner.
                drawRect(
                    Brush.radialGradient(
                        listOf(sky.glow.copy(alpha = 0.20f), Color.Transparent),
                        center = Offset(size.width * 0.85f, 0f),
                        radius = size.maxDimension * 0.5f,
                    ),
                )
                for (star in Stars) {
                    drawCircle(
                        sky.cloud.copy(alpha = star.alpha),
                        radius = star.radiusDp.dp.toPx(),
                        center = Offset(star.x * size.width, star.y * size.height),
                    )
                }
            },
    ) {
        tiles.forEachIndexed { index, tile ->
            val layer = Layers[index]
            Canvas(
                Modifier
                    .fillMaxSize()
                    // Moving the finished layer is much cheaper than drawing it again.
                    .graphicsLayer {
                        translationX = -(drift.floatValue * layer.dpPerSecond.dp.toPx()) % size.height
                    },
            ) {
                val side = size.height.toInt().coerceAtLeast(1)
                repeat(ceil(size.width / side).toInt() + 1) { column ->
                    drawImage(
                        tile,
                        dstOffset = IntOffset(column * side, 0),
                        dstSize = IntSize(side, side),
                        alpha = layer.alpha * cloudStrength,
                        colorFilter = ColorFilter.tint(sky.cloud),
                    )
                }
            }
        }
    }
}
