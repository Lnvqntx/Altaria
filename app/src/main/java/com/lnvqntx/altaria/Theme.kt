package com.lnvqntx.altaria

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val NightSky = Color(0xFF0B1630)
val DeepBlue = Color(0xFF1F4E8C)
private val SkyBlue = Color(0xFF6EC1F5)
private val CloudWhite = Color(0xFFF4F8FF)

private val SkyColors = darkColorScheme(
    primary = SkyBlue,
    onPrimary = NightSky,
    background = NightSky,
    onBackground = CloudWhite,
    surface = NightSky,
    onSurface = CloudWhite,
    onSurfaceVariant = Color(0xFFBFD0E8),
    secondaryContainer = DeepBlue,
    onSecondaryContainer = CloudWhite,
    surfaceContainer = Color(0xFF12213F),
    surfaceContainerHigh = Color(0xFF182B4F),
    surfaceContainerHighest = Color(0xFF213760),
)

@Composable
fun AltariaTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = SkyColors, content = content)
}
