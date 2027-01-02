package com.lnvqntx.altaria

import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

// Small vibrations. All of them follow the touch feedback setting of the phone.

fun View.vibrateForLike() {
    performHapticFeedback(
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            HapticFeedbackConstants.CONFIRM
        } else {
            HapticFeedbackConstants.VIRTUAL_KEY
        },
    )
}

fun View.vibrateForPickUp() {
    performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
}

fun View.vibrateForStep() {
    performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
}

private val SwipeDistance = 88.dp

/** Lets a row be pulled to the right, which adds its song to the queue. */
@Composable
fun SwipeToQueue(onQueue: () -> Unit, row: @Composable () -> Unit) {
    val view = LocalView.current
    val distance = with(LocalDensity.current) { SwipeDistance.toPx() }
    val colors = MaterialTheme.colorScheme
    val currentOnQueue by rememberUpdatedState(onQueue)
    // Only read while drawing, so a swipe does not compose the row again.
    var offset by remember { mutableFloatStateOf(0f) }
    Box(
        Modifier.draggable(
            state = rememberDraggableState { change ->
                val wasFar = offset >= distance
                // Pulls harder once it is far enough.
                offset = (offset + if (wasFar) change * 0.3f else change).coerceAtLeast(0f)
                if (!wasFar && offset >= distance) view.vibrateForStep()
            },
            orientation = Orientation.Horizontal,
            onDragStopped = {
                if (offset >= distance) currentOnQueue()
                animate(offset, 0f, animationSpec = tween(220)) { value, _ -> offset = value }
            },
        ),
    ) {
        Box(
            Modifier
                .matchParentSize()
                .padding(horizontal = 8.dp, vertical = 4.dp)
                .drawBehind {
                    if (offset > 0f) {
                        val strength = (offset / distance).coerceAtMost(1f)
                        drawRoundRect(
                            colors.primary.copy(alpha = 0.10f + 0.25f * strength),
                            size = Size(offset.coerceAtMost(size.width), size.height),
                            cornerRadius = CornerRadius(20.dp.toPx()),
                        )
                    }
                },
            contentAlignment = Alignment.CenterStart,
        ) {
            Icon(
                painterResource(R.drawable.ic_queue),
                contentDescription = null,
                tint = colors.onSurface,
                modifier = Modifier
                    .padding(start = 28.dp)
                    .graphicsLayer {
                        val strength = (offset / distance).coerceAtMost(1f)
                        alpha = strength
                        scaleX = 0.6f + 0.4f * strength
                        scaleY = scaleX
                    },
            )
        }
        Box(Modifier.graphicsLayer { translationX = offset }) { row() }
    }
}

/** A soft shape that breathes slowly, in the place of something that is still loading. */
@Composable
fun Placeholder(modifier: Modifier, corner: Dp = 8.dp) {
    val breath by rememberInfiniteTransition(label = "placeholder").animateFloat(
        initialValue = 0.5f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1100, easing = LinearEasing), RepeatMode.Reverse),
        label = "breath",
    )
    Box(
        modifier
            .graphicsLayer { alpha = breath }
            .background(LocalSky.current.cloud.copy(alpha = 0.14f), RoundedCornerShape(corner)),
    )
}

/** Stands in for a list of songs. */
@Composable
fun PlaceholderRows(count: Int = 8) {
    Column(Modifier.fillMaxWidth()) {
        repeat(count) { index ->
            Row(
                Modifier
                    .height(68.dp)
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Placeholder(Modifier.size(48.dp), corner = 12.dp)
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Placeholder(
                        Modifier
                            .width(if (index % 2 == 0) 180.dp else 140.dp)
                            .height(14.dp),
                    )
                    Placeholder(
                        Modifier
                            .width(if (index % 3 == 0) 90.dp else 120.dp)
                            .height(11.dp),
                    )
                }
            }
        }
    }
}
