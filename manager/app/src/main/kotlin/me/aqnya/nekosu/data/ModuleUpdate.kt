package me.aqnya.nekosu.data

import android.content.Context
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

private const val TAG = "NekoSU/ModuleUpdate"

data class ModuleUpdateInfo(
    val version: String,
    val versionCode: Long,
    val zipUrl: String,
    val changelog: String,
)

data class ModuleProp(
    val versionCode: Long,
    val updateJson: String,
)

object ModuleUpdate {
    private const val CONNECT_TIMEOUT_MS = 20_000
    private const val READ_TIMEOUT_MS = 30_000

    private const val MAX_MANIFEST_BYTES = 1L * 1024 * 1024

    suspend fun check(
        module: ModuleEntry,
        propFallback: suspend (String) -> ModuleProp? = ::readProp,
    ): CheckResult {
        val updateJson =
            module.updateJson.ifBlank {
                propFallback(module.id)?.updateJson.orEmpty()
            }
        if (updateJson.isBlank()) return CheckResult.NoUpdateUrl

        val currentVersionCode =
            module.versionCode.takeIf { it > 0 } ?: propFallback(module.id)?.versionCode ?: 0L

        val info =
            try {
                fetchManifest(updateJson)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                return CheckResult.Failed(e.message ?: "Network error")
            }
        return decide(info, currentVersionCode)
    }

    internal fun decide(
        info: ModuleUpdateInfo?,
        currentVersionCode: Long,
    ): CheckResult =
        when {
            info == null -> {
                CheckResult.Failed("Could not parse updateJson")
            }

            info.zipUrl.isBlank() -> {
                CheckResult.Failed("updateJson has no zipUrl")
            }

            currentVersionCode > 0 && info.versionCode <= currentVersionCode -> {
                CheckResult.UpToDate(info.version)
            }

            else -> {
                CheckResult.Available(info)
            }
        }

    sealed interface CheckResult {
        data class Available(
            val info: ModuleUpdateInfo,
        ) : CheckResult

        data class UpToDate(
            val version: String,
        ) : CheckResult

        data object NoUpdateUrl : CheckResult

        data class Failed(
            val message: String,
        ) : CheckResult
    }

    suspend fun readProp(id: String): ModuleProp? {
        val result =
            runCatching { RootShell.exec("cat -- '/data/adb/modules/${quote(id)}/module.prop'") }
                .onFailure { Log.w(TAG, "read module.prop failed", it) }
                .getOrNull() ?: return null
        if (result.exitCode != 0) return null
        return parseProp(result.output)
    }

    suspend fun download(
        context: Context,
        module: ModuleEntry,
        info: ModuleUpdateInfo,
        onProgress: (Float) -> Unit,
    ): StagedModule =
        withContext(Dispatchers.IO) {
            val dir = File(context.cacheDir, "module_update").apply { mkdirs() }
            val temp = File(dir, "${module.id}.part")
            val target = File(dir, "${module.id}.zip")
            temp.delete()
            target.delete()
            try {
                fetchZip(info.zipUrl, temp, onProgress)
                if (!LocalModuleImport.looksLikeZip(temp)) throw IOException("Downloaded content is not a module package")
                if (!temp.renameTo(target)) {
                    temp.copyTo(target, overwrite = true)
                    temp.delete()
                }
                StagedModule(target, "${module.name} ${info.version}".trim(), target.length())
            } catch (e: Throwable) {
                temp.delete()
                if (e is CancellationException) throw e
                throw IOException("Download failed: ${e.message}", e)
            }
        }

    internal fun parseManifest(raw: String): ModuleUpdateInfo? =
        runCatching {
            val json = JSONObject(raw.trim())
            ModuleUpdateInfo(
                version = json.optString("version"),
                versionCode = json.optLong("versionCode"),
                zipUrl = json.optString("zipUrl"),
                changelog = json.optString("changelog"),
            )
        }.getOrNull()?.takeIf { it.zipUrl.isNotBlank() }

    internal fun parseProp(raw: String): ModuleProp {
        var versionCode = 0L
        var updateJson = ""
        for (line in raw.lineSequence()) {
            val trimmed = line.trim()
            if (trimmed.isEmpty() || trimmed.startsWith("#")) continue
            val key = trimmed.substringBefore('=', "").trim()
            val value = trimmed.substringAfter('=', "").trim()
            when (key) {
                "versionCode" -> versionCode = value.toLongOrNull() ?: 0L
                "updateJson" -> updateJson = value
            }
        }
        return ModuleProp(versionCode, updateJson)
    }

    private suspend fun fetchManifest(url: String): ModuleUpdateInfo? =
        withContext(Dispatchers.IO) {
            val connection = openConnection(url)
            try {
                val code = connection.responseCode
                if (code !in 200..299) throw IOException("HTTP $code")
                val text =
                    connection.inputStream.use { input ->
                        val out = java.io.ByteArrayOutputStream()
                        val chunk = ByteArray(8 * 1024)
                        var total = 0
                        while (total < MAX_MANIFEST_BYTES) {
                            val read = input.read(chunk, 0, minOf(chunk.size, (MAX_MANIFEST_BYTES - total).toInt()))
                            if (read < 0) break
                            out.write(chunk, 0, read)
                            total += read
                        }
                        String(out.toByteArray(), Charsets.UTF_8)
                    }
                parseManifest(text)
            } finally {
                connection.disconnect()
            }
        }

    private suspend fun fetchZip(
        url: String,
        target: File,
        onProgress: (Float) -> Unit,
    ) {
        val connection = openConnection(url)
        try {
            val code = connection.responseCode
            if (code !in 200..299) throw IOException("HTTP $code")
            val total = connection.contentLengthLong.takeIf { it > 0 } ?: 0L
            connection.inputStream.use { input ->
                target.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var written = 0L
                    var lastReported = -1
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        written += read
                        if (total > 0) {
                            val percent = ((written * 100) / total).toInt().coerceIn(0, 100)
                            if (percent != lastReported) {
                                lastReported = percent
                                onProgress(percent / 100f)
                            }
                        }
                    }
                }
            }
        } finally {
            connection.disconnect()
        }
    }

    private fun openConnection(url: String): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "NekoSU-Manager")
        }

    private fun quote(value: String): String = value.replace("'", "'\\''")
}
