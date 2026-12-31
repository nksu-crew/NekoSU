package me.aqnya.nekosu.data.installer

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.system.Os
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import me.aqnya.nekosu.data.RootShell
import java.io.File
import kotlin.random.Random

object InitBootInstaller {
    private const val INIT_LIB_NAME = "libinit.so"

    private const val KO_ASSET_DIR = "ko"

    private const val SOURCE_IMAGE_NAME = "init_boot.source.img"
    private const val LOCAL_KO_NAME = "local_nksu.ko"

    private const val OUTPUT_PREFIX = "nekosu_"
    private const val OUTPUT_SUFFIX = "_init_boot.img"
    private const val RANDOM_TOKEN_LENGTH = 8
    private const val RANDOM_ALPHABET = "abcdefghijklmnopqrstuvwxyz0123456789"

    private const val DD_BLOCK_SIZE = 1_048_576L
    private const val PATCH_TIMEOUT_SECONDS = 120L
    private const val PATH_PREFIX = "PATH=/sbin:/system/sbin:/system/bin:/system/xbin; export PATH; "

    private val ANDROID_TAG = Regex("-android(\\d+)")

    fun installDir(context: Context): File = File(context.filesDir, "initboot-install").apply { mkdirs() }

    fun initPath(context: Context): File = File(context.applicationInfo.nativeLibraryDir, INIT_LIB_NAME)

    fun koCandidates(context: Context): List<String> =
        (context.assets.list(KO_ASSET_DIR) ?: emptyArray())
            .filter { it.endsWith("_nksu.ko") }
            .sorted()

    fun kernelRelease(): String? = runCatching { Os.uname().release }.getOrNull()?.takeIf { it.isNotBlank() }

    private fun kernelVersion(): String? {
        val release = kernelRelease() ?: return null
        val parts = release.split('.', limit = 3)
        val major = parts.getOrNull(0)?.takeWhile(Char::isDigit)?.toIntOrNull() ?: return null
        val minor = parts.getOrNull(1)?.takeWhile(Char::isDigit)?.toIntOrNull() ?: return null
        return "$major.$minor"
    }

    fun currentKmi(): String? {
        val release = kernelRelease() ?: return null
        val android = ANDROID_TAG.find(release)?.groupValues?.getOrNull(1) ?: return null
        val version = kernelVersion() ?: return null
        return "android$android-$version"
    }

    private fun kmiOf(koName: String): String = koName.removeSuffix("_nksu.ko")

    private fun matchKo(
        candidates: List<String>,
        kmi: String?,
    ): String? {
        if (candidates.isEmpty()) return null
        if (kmi != null) {
            candidates.firstOrNull { kmiOf(it) == kmi }?.let { return it }
        }
        val version = kernelVersion()
        if (version != null) {
            candidates.firstOrNull { kmiOf(it).endsWith("-$version") }?.let { return it }
        }
        return candidates.first()
    }

    fun autoKo(context: Context): String? = matchKo(koCandidates(context), currentKmi())

    fun newOutputImageName(): String = "$OUTPUT_PREFIX${randomToken()}$OUTPUT_SUFFIX"

    fun currentSlotSuffix(): String? =
        runCatching {
            val clazz = Class.forName("android.os.SystemProperties")
            val get = clazz.getMethod("get", String::class.java)
            (get.invoke(null, "ro.boot.slot_suffix") as? String)?.trim().orEmpty()
        }.getOrDefault("")
            .takeIf { it == "_a" || it == "_b" }

    private const val COLLECT_TIMEOUT_SECONDS = 120L

    private suspend fun writeFlashScript(
        context: Context,
        image: File,
        partition: String,
    ): File {
        val size = partitionSize(partition)
        if (size != null && image.length() > size) {
            throw IllegalStateException("image (${image.length()}B) exceeds partition ($size B)")
        }

        val script = File(installDir(context), "flash.sh")
        script.writeText(
            buildString {
                appendLine("#!/system/bin/sh")
                appendLine("set -e")
                appendLine("dd if=${quote(image.absolutePath)} of=${quote(partition)} bs=$DD_BLOCK_SIZE")
                appendLine("sync")
                appendLine("echo ${quote(partition)}")
            },
        )
        return script
    }

    private suspend fun dumpPartition(
        context: Context,
        partition: String,
        onOutput: (String) -> Unit,
    ): File {
        val dir = File(context.cacheDir, "initboot-install").apply { mkdirs() }
        val out = File(dir, "init_boot.current.img").apply { delete() }
        onOutput("Dumping $partition…")

        val script = File(dir, "dump.sh")
        script.writeText(
            buildString {
                appendLine("#!/system/bin/sh")
                appendLine("set -e")
                appendLine("dd if=${quote(partition)} of=${quote(out.absolutePath)} bs=$DD_BLOCK_SIZE")
                appendLine("sync")
                appendLine("echo ${quote(out.absolutePath)}")
            },
        )

        val result = RootShell.exec("sh ${quote(script.absolutePath)}", COLLECT_TIMEOUT_SECONDS)
        script.delete()
        if (result.exitCode != 0) {
            out.delete()
            throw IllegalStateException(
                "dump failed (exit ${result.exitCode}): ${result.output.trim()}",
            )
        }
        if (!out.isFile || out.length() == 0L) {
            out.delete()
            throw IllegalStateException("dump produced no output image")
        }
        onOutput("Dumped ${out.length()}B to ${out.absolutePath}")
        return out
    }

    suspend fun installImage(
        context: Context,
        imageUri: Uri?,
        koName: String?,
        koUri: Uri?,
        onOutput: (String) -> Unit,
        auto: Boolean,
        targetInactive: Boolean = false,
    ): String =
        withContext(Dispatchers.IO) {
            val dir = installDir(context)
            var staged: File? = null
            val output = File(dir, newOutputImageName())
            var koFile: File? = null
            try {
                val targetSlot =
                    if (auto) {
                        val activeSlot = currentSlotSuffix()
                        when {
                            !targetInactive -> {
                                activeSlot.orEmpty()
                            }

                            activeSlot == "_a" -> {
                                "_b"
                            }

                            activeSlot == "_b" -> {
                                "_a"
                            }

                            else -> {
                                throw IllegalStateException(
                                    "cannot determine the active A/B slot; inactive-slot install is unavailable",
                                )
                            }
                        }
                    } else {
                        ""
                    }
                val targetPartition =
                    if (auto) {
                        findViaShell("init_boot", targetSlot, allowSlotless = targetSlot.isEmpty())
                            ?: throw IllegalStateException(
                                "init_boot partition not found for slot '${targetSlot.ifEmpty { "(slotless)" }}'",
                            )
                    } else {
                        null
                    }
                staged =
                    if (auto) {
                        val partition = requireNotNull(targetPartition)
                        onOutput("Reading init_boot partition $partition…")
                        dumpPartition(context, partition, onOutput)
                    } else {
                        val uri =
                            imageUri
                                ?: throw IllegalStateException("no image was selected")
                        stageImage(context, uri)
                    }

                val init = requireInit(context)
                koFile = requireKo(context, koName, koUri)
                onOutput("Patching init_boot image…")
                output.delete()
                patchWithNcore(context, staged, koFile, init, output)
                if (!output.isFile || output.length() == 0L) {
                    throw IllegalStateException("the patcher produced no output image")
                }

                if (auto) {
                    onOutput("Flashing to partition…")
                    val script =
                        writeFlashScript(context, output, requireNotNull(targetPartition))
                    val result =
                        RootShell.exec(
                            "sh ${quote(script.absolutePath)}",
                            COLLECT_TIMEOUT_SECONDS,
                        )
                    script.delete()
                    if (result.exitCode != 0) {
                        throw IllegalStateException(
                            "flash failed (exit ${result.exitCode}): ${result.output.trim()}",
                        )
                    }
                    onOutput("Flashed successfully")
                    result.output
                        .lineSequence()
                        .map { it.trim() }
                        .firstOrNull { it.isNotEmpty() }
                        ?: "flashed"
                } else {
                    onOutput("Exporting ${output.name}…")
                    val exported = exportToDownload(context, output)
                    onOutput("Exported to ${exported.absolutePath}")
                    exported.absolutePath
                }
            } finally {
                staged?.delete()
                output.delete()
                koFile?.delete()
            }
        }

    suspend fun hasRoot(): Boolean = RootShell.isRootAvailable()

    private suspend fun patchWithNcore(
        context: Context,
        image: File,
        module: File,
        init: File,
        output: File,
    ) {
        val ncore = NcoreBoot.bundledNcorePath(context)
        if (!ncore.isFile) {
            throw IllegalStateException("bundled ncore is missing: ${ncore.absolutePath}")
        }
        val result =
            RootShell.execAsUser(
                buildString {
                    append(quote(ncore.absolutePath))
                    append(" init-boot patch ")
                    append(quote(image.absolutePath)).append(' ')
                    append(quote(module.absolutePath)).append(' ')
                    append(quote(init.absolutePath)).append(' ')
                    append(quote(output.absolutePath))
                },
                PATCH_TIMEOUT_SECONDS,
            )
        if (result.exitCode != 0) {
            val message =
                result.output.trim().ifEmpty {
                    "ncore init-boot patch failed (exit ${result.exitCode})"
                }
            throw IllegalStateException(message)
        }
    }

    private suspend fun findViaShell(
        partition: String,
        slot: String,
        allowSlotless: Boolean,
    ): String? {
        val candidates =
            buildList {
                for (base in listOf("/dev/block/by-name", "/dev/block/bootdevice/by-name")) {
                    add("$base/$partition$slot")
                    if (allowSlotless) add("$base/$partition")
                }
            }
        val script =
            "for f in ${candidates.joinToString(" ")}; do " +
                "[ -e \"\$f\" ] && { echo \"\$f\"; exit 0; }; done; exit 1"
        val result = RootShell.exec(sh(script), 20L)
        return result.output
            .lineSequence()
            .map { it.trim() }
            .firstOrNull { it.isNotEmpty() }
    }

    suspend fun partitionSize(partition: String): Long? =
        runCatching {
            val result = RootShell.exec(sh("blockdev --getsize64 ${quote(partition)} 2>/dev/null"), 20L)
            if (result.exitCode == 0) result.output.trim().toLongOrNull() else null
        }.getOrNull()

    private fun requireInit(context: Context): File {
        val init = initPath(context)
        if (!init.isFile) throw IllegalStateException("bundled init wrapper is missing: ${init.absolutePath}")
        return init
    }

    private fun stageImage(
        context: Context,
        uri: Uri,
    ): File {
        val out = File(installDir(context), "init_boot.target.img")
        out.delete()
        val copied =
            runCatching {
                context.contentResolver.openInputStream(uri)?.use { input ->
                    out.outputStream().use { output -> input.copyTo(output) }
                } != null
            }.getOrElse { e ->
                out.delete()
                throw IllegalStateException("could not read the selected image: ${e.message}", e)
            }
        if (!copied || out.length() == 0L) {
            out.delete()
            throw IllegalStateException("could not read the selected image")
        }
        return out
    }

    private fun requireKo(
        context: Context,
        koName: String?,
        koUri: Uri?,
    ): File {
        val dir = installDir(context)
        if (koUri != null) {
            val out = File(dir, LOCAL_KO_NAME).apply { delete() }
            context.contentResolver.openInputStream(koUri)?.use { input ->
                out.outputStream().use { output -> input.copyTo(output) }
            } ?: throw IllegalStateException("could not read the selected kernel module")
            if (out.length() == 0L) {
                out.delete()
                throw IllegalStateException("the selected kernel module is empty")
            }
            return out
        }

        val name =
            koName ?: throw IllegalStateException(
                "no kernel module was selected; pick a local .ko or install a build with bundled modules",
            )
        val out = File(dir, name).apply { delete() }
        val asset = "$KO_ASSET_DIR/$name"
        try {
            context.assets.open(asset).use { input ->
                out.outputStream().use { output -> input.copyTo(output) }
            }
        } catch (e: Exception) {
            out.delete()
            throw IllegalStateException("could not read bundled module $asset: ${e.message}", e)
        }
        if (out.length() == 0L) {
            out.delete()
            throw IllegalStateException("bundled module $asset is empty")
        }
        return out
    }

    private fun exportToDownload(
        context: Context,
        source: File,
    ): File {
        val resolver = context.contentResolver
        val collection = MediaStore.Downloads.EXTERNAL_CONTENT_URI
        val values =
            ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, source.name)
                put(MediaStore.MediaColumns.MIME_TYPE, "application/octet-stream")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
        val uri =
            resolver.insert(collection, values)
                ?: throw IllegalStateException("could not create a Download entry")
        try {
            resolver.openOutputStream(uri)?.use { out ->
                source.inputStream().use { input -> input.copyTo(out) }
            } ?: throw IllegalStateException("could not open the Download entry")
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            throw e
        }
        values.clear()
        values.put(MediaStore.MediaColumns.IS_PENDING, 0)
        resolver.update(uri, values, null, null)
        return File(
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
            source.name,
        )
    }

    private fun randomToken(): String =
        (1..RANDOM_TOKEN_LENGTH)
            .map { RANDOM_ALPHABET[Random.nextInt(RANDOM_ALPHABET.length)] }
            .joinToString("")

    private fun quote(value: String): String = "'" + value.replace("'", "'\\''") + "'"

    private fun sh(command: String): String = PATH_PREFIX + command
}
