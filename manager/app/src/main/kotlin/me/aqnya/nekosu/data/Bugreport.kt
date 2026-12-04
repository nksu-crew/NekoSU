package me.aqnya.nekosu.data

import android.content.Context
import android.os.Build
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class BugreportException(
    message: String,
    cause: Throwable? = null,
) : Exception(message, cause)

data class BugreportResult(
    val file: File,
    val rooted: Boolean,
    val missing: List<String>,
)

object Bugreport {
    private const val TAG = "NekoSU/Bugreport"
    private const val COLLECT_TIMEOUT_SECONDS = 150L
    private const val LOCAL_TIMEOUT_SECONDS = 150L
    private const val PACK_TIMEOUT_SECONDS = 120L

    suspend fun build(context: Context): BugreportResult =
        withContext(Dispatchers.IO) {
            context.cacheDir
                .listFiles { f -> f.isFile && f.name.startsWith("NekoSU_bugreport_") && f.name.endsWith(".tar.gz") }
                ?.forEach { it.delete() }

            val dir = File(context.cacheDir, "bugreport")
            dir.deleteRecursively()
            if (!dir.mkdirs()) throw BugreportException("Could not create the report directory")

            val script = File(dir, "collect.sh").apply { writeText(collectScript(dir)) }
            val rooted = RootShell.isRootAvailable()
            Log.d(TAG, "collect start rooted=$rooted dir=${dir.absolutePath}")
            val collected =
                if (rooted) {
                    RootShell.exec("sh ${quote(script.absolutePath)}", COLLECT_TIMEOUT_SECONDS)
                } else {
                    RootShell.execAsUser("sh ${quote(script.absolutePath)}", LOCAL_TIMEOUT_SECONDS)
                }
            Log.d(TAG, "collect done exit=${collected.exitCode} outChars=${collected.output.length}")
            if (collected.exitCode != 0) {
                throw BugreportException(
                    collected.output.ifBlank { "Collector script exited with code ${collected.exitCode}" },
                )
            }

            File(dir, "basic.txt").writeText(basicReport(context, rooted))
            if (!File(dir, "selinux.txt").isFile) {
                File(dir, "selinux.txt").writeText(DeviceInfoRepository.current()?.selinuxStatus.orEmpty())
            }
            val missing = pruneEmpty(dir)

            val target = File(context.cacheDir, bugreportName(Date()))
            val packCommand =
                "tar czf ${quote(target.absolutePath)} -C ${quote(dir.absolutePath)} ." +
                    " && chmod 0644 ${quote(target.absolutePath)}"
            val packed =
                if (rooted) {
                    RootShell.exec(packCommand, PACK_TIMEOUT_SECONDS)
                } else {
                    RootShell.execAsUser(packCommand, PACK_TIMEOUT_SECONDS)
                }
            Log.d(
                TAG,
                "pack done exit=${packed.exitCode} exists=${target.isFile} " +
                    "bytes=${if (target.isFile) target.length() else -1}",
            )
            if (packed.exitCode != 0 || !target.isFile || target.length() == 0L) {
                target.delete()
                throw BugreportException(packed.output.ifBlank { "Packaging failed with exit code ${packed.exitCode}" })
            }
            dir.deleteRecursively()
            BugreportResult(target, rooted, missing)
        }

    internal fun bugreportName(now: Date): String =
        "NekoSU_bugreport_${SimpleDateFormat("yyyy-MM-dd_HH_mm", Locale.US).format(now)}.tar.gz"

    internal fun pruneEmpty(dir: File): List<String> {
        val missing =
            dir.listFiles()
                .orEmpty()
                .filter { it.isFile && it.length() == 0L && it.name != "collect.sh" }
                .map { it.name }
                .sorted()
        missing.forEach { File(dir, it).delete() }
        if (missing.isNotEmpty()) {
            File(dir, "missing.txt").writeText(
                buildString {
                    appendLine("Not collected (zero-byte outputs were removed):")
                    missing.forEach { appendLine("- $it") }
                    appendLine()
                    appendLine("Without root, privileged paths such as dmesg, /data/adb, tombstones, and dropbox are missing; this is expected.")
                    appendLine("Some vendor ROMs also restrict logcat to this app's own records.")
                },
            )
        }
        return missing
    }

    internal fun collectScript(dir: File): String =
        """
        #!/system/bin/sh
        DIR='${dir.absolutePath}'
        cd "${'$'}DIR" || exit 1

        # Basic state: mostly world-readable, available without root
        getenforce > selinux.txt 2>/dev/null
        getprop > props.txt 2>/dev/null
        cat /proc/1/mountinfo > mounts.txt 2>/dev/null
        cat /proc/filesystems > filesystems.txt 2>/dev/null
        cat /proc/modules > proc_modules.txt 2>/dev/null
        cat /proc/version > proc_version.txt 2>/dev/null
        cat /proc/self/status > self_status.txt 2>/dev/null
        cat /proc/self/mountinfo > self_mounts.txt 2>/dev/null
        # When kptr_restrict is not 1, kallsyms addresses are all zero; enable temporarily and restore (fails silently without root)
        ORIG="${'$'}(cat /proc/sys/kernel/kptr_restrict 2>/dev/null)"
        echo 1 > /proc/sys/kernel/kptr_restrict 2>/dev/null
        cat /proc/kallsyms > kallsyms.txt 2>/dev/null
        [ -n "${'$'}ORIG" ] && echo "${'$'}ORIG" > /proc/sys/kernel/kptr_restrict 2>/dev/null
        cp /proc/bootconfig boot_config.txt 2>/dev/null
        cp /proc/config.gz defconfig.gz 2>/dev/null
        cp /data/system/packages.list packages.txt 2>/dev/null

        # Processes and logs: without root logcat only returns this app, and dmesg is usually denied
        (ps -A -o PID,TID,UID,COMM,CMDLINE,STAT,LABEL 2>/dev/null || ps -A 2>/dev/null) > process.txt
        (dmesg -r 2>/dev/null || dmesg 2>/dev/null) > dmesg.txt
        (logcat -b all -v uid -d 2>/dev/null || logcat -b all -d 2>/dev/null || logcat -d 2>/dev/null) > logcat.txt

        # Crash and vendor logs; left empty when the path does not exist
        tar -czf tombstones.tar.gz -C /data/tombstones . 2>/dev/null
        tar -czf dropbox.tar.gz -C /data/system/dropbox . 2>/dev/null
        tar -czf pstore.tar.gz -C /sys/fs/pstore . 2>/dev/null
        tar -czf diag.tar.gz -C /data/vendor/diag . --exclude=./minidump.gz 2>/dev/null
        tar -czf oplus.tar.gz -C /mnt/oplus/op2/media/log/boot_log . 2>/dev/null
        tar -czf ksu_log.tar.gz -C /data/adb/ksu/log . 2>/dev/null

        # KernelSU state
        (/data/adb/ksud --version 2>/dev/null || ksud --version 2>/dev/null) > ksud_version.txt
        cat /data/adb/ksu/.allowlist > allowlist.bin 2>/dev/null
        du -sh /data/adb/ksu/* > ksu_size.txt 2>/dev/null
        ls -alR /data/adb > adb_tree.txt 2>/dev/null
        ls -al /data/adb/modules > modules.txt 2>/dev/null

        exit 0
        """.trimIndent() + "\n"

    internal fun basicReport(
        context: Context,
        rooted: Boolean = false,
    ): String {
        val info = DeviceInfoRepository.current() ?: runCatching { DeviceInfoRepository.loadNow(context) }.getOrNull()
        val now = SimpleDateFormat("yyyy-MM-dd HH:mm:ss Z", Locale.US).format(Date())
        return buildString {
            appendLine("NekoSU Manager")
            appendLine("Time: $now")
            appendLine("Manager: ${info?.managerVersion ?: managerVersion(context)}")
            appendLine("Collected as: ${if (rooted) "root" else "app (no root)"}")
            appendLine("Root: ${if (rooted) "yes" else "no"}")
            appendLine("Android: ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT}, preview ${Build.VERSION.PREVIEW_SDK_INT})")
            appendLine("BRAND: ${Build.BRAND}")
            appendLine("MODEL: ${Build.MODEL}")
            appendLine("PRODUCT: ${Build.PRODUCT}")
            appendLine("DEVICE: ${Build.DEVICE}")
            appendLine("MANUFACTURER: ${Build.MANUFACTURER}")
            appendLine("FINGERPRINT: ${Build.FINGERPRINT}")
            appendLine("DeviceModel: ${info?.model ?: "Unknown"}")
            appendLine("System: ${info?.system ?: "Unknown"}")
            appendLine("Kernel: ${info?.kernel ?: System.getProperty("os.version").orEmpty()}")
            appendLine("SELinux: ${info?.selinuxStatus ?: "Unknown"}")
            appendLine("Seccomp: ${info?.seccompStatus ?: -1}")
        }
    }

    private fun managerVersion(context: Context): String =
        runCatching {
            val pkg = context.packageManager.getPackageInfo(context.packageName, 0)
            "${pkg.versionName} (${if (Build.VERSION.SDK_INT >= 28) pkg.longVersionCode else @Suppress("DEPRECATION") pkg.versionCode})"
        }.getOrDefault("Unknown")

    private fun quote(raw: String): String = "'" + raw.replace("'", "'\\''") + "'"
}
