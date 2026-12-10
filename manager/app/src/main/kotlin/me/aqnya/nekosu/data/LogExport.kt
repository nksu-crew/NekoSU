package me.aqnya.nekosu.data

import android.content.ContentValues
import android.content.Context
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

object LogExport {
    private const val TAG = "NekoSU/LogExport"
    private const val FOLDER = "NekoSU"
    private const val MIME = "application/gzip"

    suspend fun save(
        context: Context,
        file: File,
        displayName: String,
        mime: String = MIME,
    ): String =
        withContext(Dispatchers.IO) {
            saveViaMediaStore(context, file, displayName, mime)
        }

    private fun saveViaMediaStore(
        context: Context,
        file: File,
        displayName: String,
        mime: String,
    ): String {
        val resolver = context.contentResolver
        val values =
            ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, displayName)
                put(MediaStore.Downloads.MIME_TYPE, mime)
                put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/$FOLDER")
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
        val uri =
            resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw IOException("Could not create a file in Downloads (MediaStore.insert returned null)")
        Log.d(TAG, "MediaStore insert uri=$uri srcBytes=${file.length()}")
        try {
            val written =
                resolver.openOutputStream(uri)?.use { out ->
                    file.inputStream().use { it.copyTo(out) }
                } ?: throw IOException("Could not write to Downloads (openOutputStream returned null)")
            if (written != file.length()) {
                throw IOException("Incomplete write: source ${file.length()} bytes, wrote $written bytes")
            }
            val cleared =
                resolver.update(uri, ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }, null, null)
            Log.d(TAG, "write done bytes=$written cleared=$cleared uri=$uri")
        } catch (e: Throwable) {
            Log.e(TAG, "write to downloads failed uri=$uri", e)
            try {
                resolver.delete(uri, null, null)
            } catch (cleanup: Throwable) {
                Log.w(TAG, "cleanup delete failed uri=$uri", cleanup)
            }
            throw e
        }
        return "${Environment.DIRECTORY_DOWNLOADS}/$FOLDER/$displayName"
    }
}
