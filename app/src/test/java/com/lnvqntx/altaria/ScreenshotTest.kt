package com.lnvqntx.altaria

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ImageDecoder
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ActivityScenario
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Test
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

/** Saves pictures of the main screens to app/build/screenshots, which the build uploads. */
@Config(qualifiers = "w400dp-h860dp-xhdpi")
class ScreenshotTest : PhoneTest() {
    private val titles = listOf(
        "Above the Quiet Rain", "Blue Hour", "Cotton Skies", "Drift", "Evening Feathers",
        "Far From the Ground", "Gentle Weather", "Half a Moon", "In the Slow Wind",
        "A Very Long Song Title That Does Not Fit on One Line of the Player", "Kites", "Lanterns",
    )
    private val artists = listOf("Mira Vale", "The Paper Boats", "Oslo Morning")

    @Before
    fun addSongs() {
        val ids = (1L..titles.size)
        FakeMediaStore.ids = ids.toList()
        FakeMediaStore.titles = ids.associateWith { titles[it.toInt() - 1] }
        FakeMediaStore.artists = ids.associateWith { artists[it.toInt() % artists.size] }
        FakeMediaStore.covers = mapOf(
            1L to cover(0xFFE8575A, 0xFFF7C873),
            3L to cover(0xFFFFFFFF, 0xFFE6F0FF),
            4L to cover(0xFF2FB98E, 0xFF124559),
            6L to cover(0xFF9B5DE5, 0xFFF15BB5),
        )
        // The simulator crashes if its image decoder is first used by several threads at once.
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(FakeMediaStore.covers.getValue(1)))
        val names = listOf("Night Ferry", "Slow Aurora", "Glass Harbor", "Paper Moons", "Low Tide")
        FakeAudius.tracks = (1..40).map {
            FakeAudius.track("t$it", names[it % 5], FakeAudius.artists[it % 2])
        }
        FakeAudius.covers = mapOf(
            "t1" to cover(0xFF1B3A6B, 0xFF62C6E8),
            "t2" to cover(0xFFF4A261, 0xFF7B2D5B),
            "t4" to cover(0xFF87E0C0, 0xFF2A6F97),
            "artA" to cover(0xFFF6D365, 0xFFE76F51),
        )
        runBlocking {
            AltariaDatabase.get(app).library().apply {
                for (id in listOf(2L, 3L, 6L, 9L)) toggleLike(id)
                val mix = createPlaylist(Playlist(name = "Falling asleep"))
                for (id in listOf(4L, 2L, 8L, 1L)) addToPlaylist(mix, id)
                createPlaylist(Playlist(name = "Train rides"))
                val stream = Audius.songs(listOf("t2")).single()
                toggleLike(stream)
                addToPlaylist(mix, stream)
            }
        }
    }

    /** A made-up album cover. */
    private fun cover(from: Long, to: Long): File {
        val bitmap = Bitmap.createBitmap(600, 600, Bitmap.Config.ARGB_8888)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.shader =
            LinearGradient(0f, 0f, 600f, 600f, from.toInt(), to.toInt(), Shader.TileMode.CLAMP)
        Canvas(bitmap).apply {
            drawRect(0f, 0f, 600f, 600f, paint)
            paint.shader = null
            paint.color = 0x55FFFFFF
            drawCircle(380f, 240f, 150f, paint)
        }
        return File.createTempFile("cover", ".png").also { file ->
            file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    @Test
    fun sky() = takeAll(AppTheme.Sky)

    @Test
    fun shiny() = takeAll(AppTheme.Shiny)

    @Test
    @Config(qualifiers = "w860dp-h400dp-xhdpi")
    fun landscape() {
        connect().setMediaItems(queue(), 3, 20_000)
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { it.library().chooseTheme(AppTheme.Sky) }
            waitForDescription("Queue")
            compose.onAllNodesWithText("Drift").onLast().performClick()
            waitForDescription("Close full-screen player")
            scenario.save("sky-player-landscape")
        }
    }

    private fun queue() = titles.indices.map { index ->
        Song(
            index + 1L,
            titles[index],
            artists[(index + 1) % artists.size],
            214_000,
            0,
            "/music",
        ).toMediaItem()
    }

    private fun takeAll(theme: AppTheme) {
        val player = connect()
        player.setMediaItems(queue(), 3, 83_000)
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity {
                it.library().chooseTheme(theme)
                it.library().streamOnWifiOnly(false)
            }
            fun save(name: String) = scenario.save("${theme.name.lowercase()}-$name")
            waitForDescription("Queue")
            waitForText("Blue Hour")
            save("songs")
            compose.onNodeWithText("Search title or artist").performTextInput("zzz")
            waitForText("No songs match your search.")
            save("no-results")
            compose.onNodeWithContentDescription("Clear search").performClick()
            compose.onNodeWithText("Liked").performClick()
            save("liked")
            compose.onNodeWithText("Playlists").performClick()
            save("playlists")
            compose.onNodeWithContentDescription("More options for Falling asleep").performClick()
            compose.onNodeWithText("Delete").performClick()
            save("dialog")
            compose.onNodeWithText("Cancel").performClick()
            compose.onNodeWithText("Falling asleep").performClick()
            save("playlist")
            compose.onNodeWithContentDescription("Queue").performClick()
            save("queue")
            compose.onNodeWithText("Songs").performClick()
            compose.onNodeWithContentDescription("Settings").performClick()
            save("settings")
            compose.onNodeWithContentDescription("Back").performClick()
            compose.onNodeWithText("Discover").performClick()
            compose.waitUntil(10_000) { compose.onAllNodesWithText("Slow Aurora").fetchSemanticsNodes().isNotEmpty() }
            save("discover")
            scenario.onActivity { it.discover().search("o") }
            waitForText("Artists")
            save("search")
            compose.onNodeWithText("Nova Lune").performClick()
            waitForText("@arta")
            save("artist")
            compose.onNodeWithContentDescription("Back").performClick()
            FakeAudius.isDown = true
            scenario.onActivity { it.discover().search("offline") }
            waitForText("Try again")
            save("problem")
            FakeAudius.isDown = false
            compose.onAllNodesWithText("Drift").onLast().performClick()
            waitForDescription("Close full-screen player")
            save("player")
            player.seekTo(9, 0)
            settle()
            save("player-no-art")
            player.setMediaItem(runBlocking { Audius.songs(listOf("t2")) }.single().toMediaItem())
            settle()
            save("player-audius")
        }
    }

    private fun ActivityScenario<MainActivity>.save(name: String) {
        compose.waitForIdle()
        settle()
        compose.waitForIdle()
        onActivity { activity ->
            val screen = activity.window.decorView
            val picture = Bitmap.createBitmap(screen.width, screen.height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(picture)
            screen.draw(canvas)
            ShadowDialog.getLatestDialog()?.takeIf { it.isShowing }?.window?.decorView?.let {
                canvas.drawColor(0x99000000.toInt())
                canvas.translate((screen.width - it.width) / 2f, (screen.height - it.height) / 2f)
                it.draw(canvas)
            }
            val file = File("build/screenshots/$name.jpg").apply { parentFile?.mkdirs() }
            file.outputStream().use { picture.compress(Bitmap.CompressFormat.JPEG, 80, it) }
        }
    }
}
