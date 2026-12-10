package me.aqnya.nekosu.data.registry

import android.content.Context
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import me.aqnya.nekosu.data.LocalModuleImport
import me.aqnya.nekosu.data.RootShell
import me.aqnya.nekosu.data.StreamingShell
import me.aqnya.nekosu.neko.Ncore
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import kotlin.coroutines.coroutineContext

private const val TAG = "NekoSU/ModuleRepo"

class FileRegistryCache(
    private val dir: File,
) : RegistryCache {
    init {
        dir.mkdirs()
    }

    override fun read(key: String): String? =
        runCatching {
            val file = File(dir, key)
            if (file.isFile) file.readText() else null
        }.getOrNull()

    override fun write(
        key: String,
        value: String,
    ) {
        try {
            val file = File(dir, key)
            val temp = File(dir, "$key.tmp")
            temp.writeText(value)
            if (!temp.renameTo(file)) {
                file.writeText(value)
                temp.delete()
            }
        } catch (e: Exception) {
            // A stale cache costs one refetch, so the failure is logged rather than propagated.
            Log.w(TAG, "cache write failed key=$key", e)
        }
    }
}

data class DownloadedModule(
    val file: File,
    val fromCache: Boolean,
)

object RepoDownloads {
    private const val CONNECT_TIMEOUT_MS = 20_000
    private const val READ_TIMEOUT_MS = 60_000

    suspend fun download(
        release: RepoRelease,
        dir: File,
        onProgress: (Float) -> Unit,
    ): DownloadedModule =
        withContext(Dispatchers.IO) {
            dir.mkdirs()
            val target = File(dir, "${release.sha256}.zip")
            if (target.isFile && verify(target, release.zipSize, release.sha256)) {
                onProgress(1f)
                return@withContext DownloadedModule(target, fromCache = true)
            }
            val temp = File(dir, "${release.sha256}.part")
            temp.delete()
            try {
                fetch(release.zipUrl, temp, release.zipSize, onProgress)
                requireIntegrity(temp, release)
                if (!temp.renameTo(target)) {
                    temp.copyTo(target, overwrite = true)
                    temp.delete()
                }
                DownloadedModule(target, fromCache = false)
            } catch (e: Throwable) {
                temp.delete()
                if (e is CancellationException) throw e
                throw if (e is RegistryIntegrityException) e else IOException("Download failed: ${e.message}", e)
            }
        }

    private suspend fun fetch(
        url: String,
        target: File,
        expectedSize: Long,
        onProgress: (Float) -> Unit,
    ) {
        val connection =
            (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "NekoSU-Manager")
            }
        try {
            val code = connection.responseCode
            if (code !in 200..299) throw IOException("HTTP $code")
            val total = connection.contentLengthLong.takeIf { it > 0 } ?: expectedSize
            connection.inputStream.use { input ->
                target.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var written = 0L
                    var lastReported = -1
                    while (true) {
                        coroutineContext.ensureActive()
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

    fun verify(
        file: File,
        expectedSize: Long,
        expectedSha256: String,
    ): Boolean {
        if (!file.isFile) return false
        if (expectedSize > 0 && file.length() != expectedSize) return false
        return sha256(file).equals(expectedSha256, ignoreCase = true)
    }

    fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun requireIntegrity(
        file: File,
        release: RepoRelease,
    ) {
        if (!verify(file, release.zipSize, release.sha256)) {
            val actual = if (file.isFile) file.length() else -1L
            throw RegistryIntegrityException(
                "${release.zipName} failed the integrity check (expected ${release.zipSize} bytes, got $actual)",
            )
        }
    }
}

sealed interface InstallOutcome {
    data class Success(
        val output: String,
    ) : InstallOutcome

    data class Failure(
        val message: String,
        val output: String = "",
    ) : InstallOutcome
}

object ModuleInstaller {
    private const val TIMEOUT_SECONDS = 120L

    private const val STREAM_TIMEOUT_SECONDS = 300L

    suspend fun needsReboot(zip: File): Boolean {
        val id = LocalModuleImport.moduleId(zip) ?: return true
        return try {
            val probe = "[ -d /data/adb/modules/$id ] && [ ! -e /data/adb/modules/$id/update ]"
            RootShell.exec(probe, 20L).exitCode != 0
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Log.w(TAG, "reboot probe failed", e)
            true
        }
    }

    suspend fun install(zip: File): InstallOutcome {
        val log = StringBuilder()
        val outcome = installStreaming(zip, onLine = { log.append(it).append('\n') })
        return when (outcome) {
            is InstallOutcome.Success -> InstallOutcome.Success(outcome.output.ifBlank { log.toString() })
            is InstallOutcome.Failure -> InstallOutcome.Failure(outcome.message, log.toString())
        }
    }

    suspend fun installStreaming(
        zip: File,
        onStart: (StreamingShell) -> Unit = {},
        onLine: (String) -> Unit,
    ): InstallOutcome =
        withContext(Dispatchers.IO) {
            if (!zip.isFile) {
                onLine("! Package not found: ${zip.name}")
                return@withContext InstallOutcome.Failure("Package not found: ${zip.name}")
            }

            onLine("$ ncore module install ${zip.name}")
            val result =
                try {
                    Ncore.moduleInstallStreaming(
                        zip,
                        STREAM_TIMEOUT_SECONDS,
                        onStart = onStart,
                        onLine = onLine,
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    return@withContext InstallOutcome.Failure("Could not run ncore: ${e.message}")
                }
            if (result.exitCode == 0) {
                InstallOutcome.Success("Installation complete")
            } else {
                Log.w(TAG, "ncore install failed exit=${result.exitCode}")
                InstallOutcome.Failure("Installation failed (exit code ${result.exitCode})", result.output)
            }
        }
}

interface ModuleRepoSource {
    suspend fun catalog(): RepoCatalog

    suspend fun detail(module: RepoModule): RepoModuleDetail
}

interface ModuleInstallService {
    suspend fun download(
        release: RepoRelease,
        onProgress: (Float) -> Unit = {},
    ): DownloadedModule

    suspend fun install(zip: File): InstallOutcome
}

class ModuleRepoRepository private constructor(
    private val context: Context,
) : ModuleRepoSource,
    ModuleInstallService {
    private val client: RegistryClient by lazy {
        RegistryClient(
            baseUrl = RegistryUrls.BASE_URL,
            fetcher = HttpRegistryFetcher(),
            cache = FileRegistryCache(File(context.filesDir, "module_registry")),
        )
    }

    override suspend fun catalog(): RepoCatalog = withContext(Dispatchers.IO) { client.loadCatalog().catalog }

    override suspend fun detail(module: RepoModule): RepoModuleDetail = withContext(Dispatchers.IO) { client.loadDetail(module).detail }

    override suspend fun download(
        release: RepoRelease,
        onProgress: (Float) -> Unit,
    ): DownloadedModule = RepoDownloads.download(release, File(context.cacheDir, "module_downloads"), onProgress)

    override suspend fun install(zip: File): InstallOutcome = ModuleInstaller.install(zip)

    val iconDir: File
        get() = File(context.filesDir, "module_registry/icons")

    companion object {
        @Volatile
        private var instance: ModuleRepoRepository? = null

        fun get(context: Context): ModuleRepoRepository =
            instance ?: synchronized(this) {
                instance ?: ModuleRepoRepository(context.applicationContext).also { instance = it }
            }

        internal fun resetForTests() {
            instance = null
        }
    }
}
