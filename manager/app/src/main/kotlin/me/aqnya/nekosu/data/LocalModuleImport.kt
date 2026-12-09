package me.aqnya.nekosu.data

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.zip.ZipFile

data class StagedModule(
    val file: File,
    val displayName: String,
    val size: Long,
)

object LocalModuleImport {
    private const val MAX_BYTES = 512L * 1024 * 1024

    suspend fun stageAll(
        context: Context,
        uris: List<Uri>,
    ): List<StagedModule> =
        withContext(Dispatchers.IO) {
            require(uris.isNotEmpty()) { "No file selected" }
            val app = context.applicationContext
            val dir = File(app.cacheDir, "module_import").apply { mkdirs() }
            dir.listFiles()?.forEach { it.delete() }

            uris.mapIndexed { index, uri ->
                val name = displayName(app.contentResolver, uri) ?: "module-$index.zip"
                val target = File(dir, "imported-$index.zip")
                val bytes = copy(app.contentResolver, uri, target)
                if (bytes <= 4) {
                    target.delete()
                    throw IOException("$name is empty")
                }
                if (bytes > MAX_BYTES) {
                    target.delete()
                    throw IOException("$name exceeds 512 MB; make sure it is a module package")
                }
                if (!looksLikeZip(target)) {
                    target.delete()
                    throw IOException("$name is not a ZIP package")
                }
                StagedModule(target, name, bytes)
            }
        }

    private fun copy(
        resolver: ContentResolver,
        uri: Uri,
        target: File,
    ): Long {
        val input = resolver.openInputStream(uri) ?: throw IOException("Could not read the selected file")
        input.use { source ->
            target.outputStream().use { output ->
                val buffer = ByteArray(64 * 1024)
                var total = 0L
                while (true) {
                    val count = source.read(buffer)
                    if (count < 0) break
                    total += count
                    if (total > MAX_BYTES) throw IOException("File exceeds 512 MB")
                    output.write(buffer, 0, count)
                }
                return total
            }
        }
    }

    internal fun looksLikeZip(file: File): Boolean =
        runCatching {
            file.inputStream().use { input ->
                val head = ByteArray(2)
                input.read(head) == 2 && head[0] == 'P'.code.toByte() && head[1] == 'K'.code.toByte()
            }
        }.getOrDefault(false)

    internal fun moduleId(file: File): String? =
        runCatching {
            ZipFile(file).use { zip ->
                val entry = zip.getEntry("module.prop") ?: return@use null
                zip.getInputStream(entry).bufferedReader().useLines { lines ->
                    lines
                        .map { it.trim() }
                        .firstOrNull { it.startsWith("id=") }
                        ?.substringAfter('=')
                        ?.trim()
                }
            }
        }.getOrNull()?.takeIf { MODULE_ID.matches(it) }

    private val MODULE_ID = Regex("^[a-zA-Z][a-zA-Z0-9._-]+$")

    private fun displayName(
        resolver: ContentResolver,
        uri: Uri,
    ): String? =
        runCatching {
            resolver
                .query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }
        }.getOrNull()
            ?.takeIf { it.isNotBlank() }
}
