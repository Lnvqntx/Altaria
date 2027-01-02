package com.lnvqntx.altaria

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ImageDecoder
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.test.swipeUp
import androidx.test.core.app.ActivityScenario
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Before
import org.junit.Test
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

private val LYRICS = """
    [01:05.00]The city folds its lights away
    [01:10.00]The rooftops learn to float
    [01:16.00]A paper moon, a quiet sea
    [01:21.00]Drifting, drifting
    [01:27.00]Nobody asks us where we go
    [01:33.00]The wind already knows
    [01:39.00]Above the rain, below the stars
    [01:45.00]A slow and silver road
""".trimIndent()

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
        val albums = listOf("Cloud Atlas Road", "Quiet Weather", "Night Flights", "Paper Lanterns")
        FakeMediaStore.albums = ids.associateWith { albums[(it.toInt() - 1) / 3] }
        val file = File.createTempFile("drift", ".mp3")
        FakeMediaStore.paths = mapOf(4L to file.path)
        File(file.path.removeSuffix(".mp3") + ".lrc").writeText(LYRICS)
        FakeMediaStore.covers = mapOf(
            2L to cover(0xFF264653, 0xFFE9C46A),
            7L to cover(0xFF3A86FF, 0xFFB8E0FF),
            8L to cover(0xFF6D597A, 0xFFEAAC8B),
            10L to cover(0xFF0B6E4F, 0xFFC5E86C),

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
                val history = HistoryDatabase.get(app).history()
                withContext(Dispatchers.IO) {
                    val heard = querySongs(app).associateBy { it.id }
                    val order = listOf(3L, 8L, 3L, 1L, 10L, 1L, 6L, 4L, 7L, 8L, 1L)
                    order.forEachIndexed { index, id ->
                        history.save(Play(index + 1L, id, 60_000), heard.getValue(id).toPlayedSong())
                    }
                    history.save(Play(99, stream.id, 60_000), stream.toPlayedSong())
                }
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
            waitForText("Recently played")
            save("home")
            compose.onNode(hasScrollToNodeAction() and hasAnyDescendant(hasText("Recently played")))
                .performTouchInput { swipeUp() }
            save("home-more")
            compose.onNodeWithText("Library").performClick()
            waitForText("Search title or artist")
            save("songs")
            compose.onNodeWithText("Evening Feathers").performTouchInput { swipeRight() }
            waitForText("Undo")
            save("undo")
            compose.onNodeWithText("Undo").performClick()
            waitForNoText("Undo")
            compose.onNodeWithText("Search title or artist").performTextInput("zzz")
            waitForText("No songs match your search.")
            save("no-results")
            compose.onNodeWithContentDescription("Clear search").performClick()
            compose.onNodeWithText("Liked").performClick()
            save("liked")
            compose.onNodeWithText("Artists").performClick()
            save("artists")
            compose.onAllNodesWithText("The Paper Boats").onFirst().performClick()
            save("artist-page")
            compose.onNodeWithContentDescription("Back").performClick()
            compose.onNodeWithText("Albums").performClick()
            save("albums")
            compose.onNodeWithText("Night Flights").performClick()
            save("album-page")
            compose.onNodeWithContentDescription("Back").performClick()
            compose.onNodeWithText("Playlists").performClick()
            save("playlists")
            compose.onNodeWithContentDescription("More options for Falling asleep").performClick()
            compose.onNodeWithText("Delete").performClick()
            save("dialog")
            compose.onNodeWithText("Cancel").performClick()
            compose.onNodeWithText("Falling asleep").performClick()
            save("playlist")
            compose.onNodeWithText("Blue Hour").performTouchInput { swipeUp(endY = top - 500f) }
            save("playlist-scrolled")
            compose.onNodeWithContentDescription("Queue").performClick()
            save("queue")
            compose.onNodeWithText("Library").performClick()
            compose.onNodeWithContentDescription("Back").performClick()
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
            compose.onNodeWithContentDescription("Sleep timer").performClick()
            compose.onNodeWithText("End of song").performClick()
            SleepTimer.turnOff()
            compose.onNodeWithContentDescription("Lyrics").performClick()
            waitForText("Drifting, drifting")
            save("lyrics")
            compose.onNodeWithContentDescription("Hide lyrics").performClick()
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
