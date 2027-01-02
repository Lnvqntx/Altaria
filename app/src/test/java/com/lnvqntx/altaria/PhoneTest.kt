package com.lnvqntx.altaria

import android.app.Application
import android.content.ComponentName
import android.content.ContentProvider
import android.content.ContentUris
import android.content.ContentValues
import android.content.Intent
import android.content.res.AssetFileDescriptor
import android.database.Cursor
import android.database.MatrixCursor
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Bundle
import android.os.CancellationSignal
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.lifecycle.ViewModelProvider
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.File
import java.io.FileNotFoundException
import java.time.Duration
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ServiceController
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowNetworkCapabilities

/** The real app and service on a pretend phone with a few songs. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "w400dp-h900dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
abstract class PhoneTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    protected val app = ApplicationProvider.getApplicationContext<Application>()
    private var service: ServiceController<PlaybackService>? = null
    private var controller: MediaController? = null

    @Before
    fun setUp() {
        FakeMediaStore.reset()
        Robolectric.buildContentProvider(FakeMediaStore::class.java).create("media")
        FakeAudius.install()
        connectTo(NetworkCapabilities.TRANSPORT_CELLULAR)
        shadowOf(app).grantPermissions(AudioPermission)
        // Opening it takes a while the first time, which would outlast the waits below.
        AltariaDatabase.get(app).openHelper.writableDatabase
        HistoryDatabase.get(app).openHelper.writableDatabase
        startService()
    }

    @After
    fun tearDown() {
        stopService()
        AltariaDatabase.closeForTest()
        HistoryDatabase.closeForTest()
        ArtCache.clear()
        Audius.fetch = Audius::download
    }

    protected fun connectTo(transport: Int) {
        val manager = app.getSystemService(ConnectivityManager::class.java)
        val network = ShadowNetworkCapabilities.newInstance()
        shadowOf(network).addTransportType(transport)
        shadowOf(network).addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        shadowOf(manager).setNetworkCapabilities(manager.activeNetwork, network)
    }

    protected fun startService() {
        val started = Robolectric.buildService(PlaybackService::class.java).create()
        service = started
        val name = ComponentName(app, PlaybackService::class.java)
        val intent = Intent("androidx.media3.session.MediaSessionService").setComponent(name)
        shadowOf(app).setComponentNameAndServiceForBindService(name, started.get().onBind(intent))
        settle()
    }

    protected fun stopService() {
        controller?.release()
        controller = null
        service?.destroy()
        service = null
        settle()
    }

    protected fun connect(): MediaController {
        val token = SessionToken(app, ComponentName(app, PlaybackService::class.java))
        val future = MediaController.Builder(app, token).buildAsync()
        waitFor { future.isDone }
        return future.get().also { controller = it }
    }

    /** Lets background work, and the delayed save, finish. */
    protected fun settle() {
        repeat(20) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50))
            Thread.sleep(20)
        }
    }

    protected fun waitFor(condition: () -> Boolean) {
        repeat(200) {
            shadowOf(Looper.getMainLooper()).idle()
            if (condition()) return
            Thread.sleep(20)
        }
        throw AssertionError("Timed out")
    }

    protected fun items(vararg ids: Long) =
        ids.map { Song(it, "Song $it", "Artist", 60_000, 0, "/music").toMediaItem() }

    protected fun MainActivity.discover() = ViewModelProvider(this)[DiscoverViewModel::class.java]

    protected fun MainActivity.library() = ViewModelProvider(this)[LibraryViewModel::class.java]

    protected fun waitForText(text: String) = compose.waitUntil(10_000) {
        // Moves the clock too, for things that happen after a pause.
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50))
        compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
    }

    protected fun waitForDescription(text: String) = compose.waitUntil(10_000) {
        shadowOf(Looper.getMainLooper()).idle()
        compose.onAllNodesWithContentDescription(text).fetchSemanticsNodes().size == 1
    }

    protected fun waitForNoDescription(text: String) = compose.waitUntil(10_000) {
        shadowOf(Looper.getMainLooper()).idle()
        compose.onAllNodesWithContentDescription(text).fetchSemanticsNodes().isEmpty()
    }

    protected fun waitForNoText(text: String) = compose.waitUntil(10_000) {
        shadowOf(Looper.getMainLooper()).idle()
        compose.onAllNodesWithText(text).fetchSemanticsNodes().isEmpty()
    }

    class FakeMediaStore : ContentProvider() {
        override fun onCreate() = true

        override fun query(
            uri: Uri,
            projection: Array<out String>?,
            selection: String?,
            selectionArgs: Array<out String>?,
            sortOrder: String?,
        ): Cursor = MatrixCursor(projection).apply {
            val wanted = uri.lastPathSegment?.toLongOrNull()
            for (id in ids) {
                if (wanted != null && id != wanted) continue
                val folder = if (id % 2 == 0L) "even" else "odd"
                val row = mapOf(
                    MediaStore.Audio.Media._ID to id,
                    MediaStore.Audio.Media.TITLE to (titles[id] ?: "Song $id"),
                    MediaStore.Audio.Media.ARTIST to (artists[id] ?: "Artist $id"),
                    MediaStore.Audio.Media.DURATION to 60_000L + id * 17_000,
                    MediaStore.Audio.Media.DATE_ADDED to id,
                    MediaStore.Audio.Media.ALBUM to (albums[id] ?: "Album $id"),
                    MediaStore.Audio.Media.ALBUM_ID to (albums[id]?.hashCode()?.toLong() ?: id),
                    MediaStore.Audio.Media.TRACK to id,
                    @Suppress("DEPRECATION") MediaStore.Audio.Media.DATA to
                        (paths[id] ?: "/music/$folder/$id.mp3"),
                )
                addRow(projection!!.map { row.getValue(it) })
            }
        }

        override fun openTypedAssetFile(
            uri: Uri,
            mimeTypeFilter: String,
            opts: Bundle?,
            signal: CancellationSignal?,
        ): AssetFileDescriptor {
            val cover = covers[ContentUris.parseId(uri)] ?: throw FileNotFoundException()
            val file = ParcelFileDescriptor.open(cover, ParcelFileDescriptor.MODE_READ_ONLY)
            return AssetFileDescriptor(file, 0, AssetFileDescriptor.UNKNOWN_LENGTH)
        }

        override fun getType(uri: Uri): String? = null
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
        override fun update(
            uri: Uri,
            values: ContentValues?,
            selection: String?,
            selectionArgs: Array<out String>?,
        ) = 0

        companion object {
            var ids = emptyList<Long>()
            var titles = emptyMap<Long, String>()
            var artists = emptyMap<Long, String>()
            var albums = emptyMap<Long, String>()
            var paths = emptyMap<Long, String>()

            /** Cover pictures, for the songs that have one. */
            var covers = emptyMap<Long, File>()

            fun reset() {
                ids = listOf(1, 2, 3, 4)
                titles = emptyMap()
                artists = emptyMap()
                albums = emptyMap()
                paths = emptyMap()
                covers = emptyMap()
            }
        }
    }
}
