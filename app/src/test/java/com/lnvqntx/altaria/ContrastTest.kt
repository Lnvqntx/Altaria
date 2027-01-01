package com.lnvqntx.altaria

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertTrue
import org.junit.Test

/** Text must reach 4.5 to 1, the usual limit for easy reading, even on the thickest cloud. */
class ContrastTest {
    /** All the layers on top of each other. */
    private val thickest = 0.29f

    private fun contrast(text: Color, background: Color) =
        (text.luminance() + 0.05f) / (background.luminance() + 0.05f)

    private fun check(theme: AppTheme, background: Color, what: String, clouds: Float = 1f) {
        val cloudy = theme.sky.cloud.copy(alpha = thickest * clouds).compositeOver(background)
        for (text in listOf(theme.colors.onSurface, theme.colors.onSurfaceVariant)) {
            val ratio = contrast(text, cloudy)
            assertTrue("$theme, $what: $ratio", ratio >= 4.5f)
        }
    }

    @Test
    fun textIsReadableOverClouds() {
        for (theme in AppTheme.entries) {
            check(theme, theme.sky.middle, "middle")
            check(theme, theme.sky.bottom, "bottom")
        }
    }

    @Test
    fun textIsReadableOnAnyAlbumColour() {
        val covers = (0 until 360 step 10).map { Color.hsv(it.toFloat(), 1f, 1f) } + Color.White
        for (theme in AppTheme.entries) for (cover in covers) {
            check(theme, lerp(theme.sky.middle, cover.asNightTint(), 0.65f), "cover $cover", PLAYER_CLOUD_STRENGTH)
        }
    }
}
