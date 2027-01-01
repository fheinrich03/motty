package dev.motty.features.chat

import android.content.ContentResolver
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Reads what the photo picker, the file picker and the camera hand over. */
object AttachmentSource {
    /** The name, type and size of [uri]; [fallbackMime] stands in when the provider reports no type. */
    @Throws(IOException::class)
    fun describe(resolver: ContentResolver, uri: Uri, fallbackMime: String? = null): Attachment {
        var name: String? = null
        var size = -1L
        try {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME).takeIf { it >= 0 && !cursor.isNull(it) }?.let { name = cursor.getString(it) }
                    cursor.getColumnIndex(OpenableColumns.SIZE).takeIf { it >= 0 && !cursor.isNull(it) }?.let { size = cursor.getLong(it) }
                }
            }
        } catch (e: SecurityException) {
            throw IOException("no access to it", e)
        }
        if (name == null) name = uri.lastPathSegment
        return Attachments.create(uri.toString(), name, resolver.getType(uri) ?: fallbackMime, size)
    }

    /** A new file for the camera to write to, and the content URI it is shared under. */
    fun newCameraTarget(context: Context): Uri {
        val dir = File(context.cacheDir, "camera").apply { mkdirs() }
        dir.listFiles()?.filter { it.lastModified() < System.currentTimeMillis() - CAMERA_KEEP_MS }?.forEach { it.delete() }
        val stamp = SimpleDateFormat("yyyy-MM-dd-HHmmss", Locale.ROOT).format(Date())
        val file = File(dir, "photo-$stamp.jpg")
        return FileProvider.getUriForFile(context, "${context.packageName}.files", file)
    }

    /** A small preview of an image, or null when it cannot be decoded (other formats, a file that is gone). */
    suspend fun thumbnail(context: Context, uri: String, sidePx: Int): Bitmap? = withContext(Dispatchers.IO) {
        runCatching {
            val resolver = context.contentResolver
            val parsed = Uri.parse(uri)
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            resolver.openInputStream(parsed)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            var sample = 1
            while (bounds.outWidth / (sample * 2) >= sidePx && bounds.outHeight / (sample * 2) >= sidePx) sample *= 2
            val options = BitmapFactory.Options().apply { inSampleSize = sample }
            resolver.openInputStream(parsed)?.use { BitmapFactory.decodeStream(it, null, options) }
        }.getOrNull()
    }

    private const val CAMERA_KEEP_MS = 24L * 60 * 60 * 1000
}
