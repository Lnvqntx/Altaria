package com.lnvqntx.altaria

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.media.ThumbnailUtils
import android.net.Uri
import android.os.Build
import java.io.File
import java.util.UUID
import kotlin.math.max
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val PHOTO_PX = 720

/** Small copies of the photos chosen as playlist covers, so they stay when the original goes. */
class PlaylistPhotos(private val context: Context) {
    /** The name of the copy, or null if [photo] can't be read. */
    suspend fun save(photo: Uri): String? = withContext(Dispatchers.IO) {
        val name = "${UUID.randomUUID()}.jpg"
        val file = fileOf(context, name)
        try {
            val picture = read(photo) ?: return@withContext null
            val side = minOf(picture.width, picture.height, PHOTO_PX)
            file.parentFile?.mkdirs()
            file.outputStream().use {
                ThumbnailUtils.extractThumbnail(picture, side, side)
                    .compress(Bitmap.CompressFormat.JPEG, 90, it)
            }
            name
        } catch (_: Exception) {
            // Anything can be behind the address of a photo. All failures mean the same here.
            file.delete()
            null
        }
    }

    suspend fun delete(name: String?) {
        if (name != null) withContext(Dispatchers.IO) { fileOf(context, name).delete() }
    }

    private fun read(photo: Uri): Bitmap? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val source = ImageDecoder.createSource(context.contentResolver, photo)
            return ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val smaller = minOf(info.size.width, info.size.height) / PHOTO_PX
                decoder.setTargetSampleSize(max(1, smaller))
            }
        }
        val bytes = context.contentResolver.openInputStream(photo)?.use { it.readBytes() }
        return bytes?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }
    }

    companion object {
        fun fileOf(context: Context, name: String) = File(File(context.filesDir, "covers"), name)
    }
}
