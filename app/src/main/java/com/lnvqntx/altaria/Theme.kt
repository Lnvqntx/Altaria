package com.lnvqntx.altaria

import androidx.annotation.StringRes
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em

/** The sky behind every screen, from top to bottom, and the colour of its clouds and glow. */
@Immutable
data class SkyColors(val top: Color, val middle: Color, val bottom: Color, val cloud: Color, val glow: Color)

enum class AppTheme(@StringRes val label: Int, val sky: SkyColors, val colors: ColorScheme) {
    Sky(
        label = R.string.theme_sky,
        sky = SkyColors(
            top = Color(0xFF081128),
            middle = Color(0xFF10234A),
            bottom = Color(0xFF152E5A),
            cloud = Color(0xFFDCEBFF),
            glow = Color(0xFF6EC1F5),
        ),
        colors = nightColors(
            accent = Color(0xFF8CCFFA),
            onAccent = Color(0xFF0B1630),
            text = Color(0xFFF4F8FF),
            softText = Color(0xFFD6E2F4),
            selected = Color(0xFF2A548F),
            surface = Color(0xFF0B1630),
            raised = Color(0xFF172A50),
            outline = Color(0xFF8AA3C8),
        ),
    ),
    Shiny(
        label = R.string.theme_shiny,
        sky = SkyColors(
            top = Color(0xFF17100D),
            middle = Color(0xFF2C1D15),
            bottom = Color(0xFF3F2A1A),
            cloud = Color(0xFFFBE3B5),
            glow = Color(0xFFF0C56B),
        ),
        colors = nightColors(
            accent = Color(0xFFF0CB7C),
            onAccent = Color(0xFF2A1B0E),
            text = Color(0xFFFFF7E6),
            softText = Color(0xFFEFE0C4),
            selected = Color(0xFF74512B),
            surface = Color(0xFF1D1410),
            raised = Color(0xFF38261B),
            outline = Color(0xFFBDA37E),
        ),
    ),
}

private fun nightColors(
    accent: Color,
    onAccent: Color,
    text: Color,
    softText: Color,
    selected: Color,
    surface: Color,
    raised: Color,
    outline: Color,
) = darkColorScheme(
    primary = accent,
    onPrimary = onAccent,
    secondaryContainer = selected,
    onSecondaryContainer = text,
    background = surface,
    onBackground = text,
    surface = surface,
    onSurface = text,
    onSurfaceVariant = softText,
    surfaceContainer = raised,
    surfaceContainerHigh = raised,
    surfaceContainerHighest = raised,
    outline = outline,
    outlineVariant = outline.copy(alpha = 0.4f),
)

private val AiryTypography = Typography().run {
    copy(
        headlineMedium = headlineMedium.copy(fontWeight = FontWeight.Light, letterSpacing = 0.02.em),
        headlineSmall = headlineSmall.copy(fontWeight = FontWeight.Normal),
        titleMedium = titleMedium.copy(fontWeight = FontWeight.Medium),
    )
}

val LocalSky = staticCompositionLocalOf { AppTheme.Sky.sky }

@Composable
fun AltariaTheme(theme: AppTheme, content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalSky provides theme.sky) {
        MaterialTheme(colorScheme = theme.colors, typography = AiryTypography, content = content)
    }
}
