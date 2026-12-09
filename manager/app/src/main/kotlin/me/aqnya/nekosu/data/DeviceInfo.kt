package me.aqnya.nekosu.data

import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import android.system.Os
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

data class DeviceInfo(
    val model: String,
    val system: String,
    val managerVersion: String,
    val selinuxStatus: String,
    val seccompStatus: Int,
    val kernel: String,
    val fingerprint: String,
)

object DeviceInfoRepository : PreloadRepository(tag = "NekoSU/DeviceInfo", timeoutMs = 3_000L) {
    private const val PR_GET_SECCOMP = 21
    private const val SHELL_TIMEOUT_MS = 300L

    private val SELINUX_STATES = setOf("Enforcing", "Permissive", "Disabled")

    private const val SAMSUNG_FLOATING_FEATURE_CLASS = "com.samsung.android.feature.SemFloatingFeature"
    private const val SAMSUNG_KEY = "SEC_FLOATING_FEATURE_SETTINGS_CONFIG_BRAND_NAME"
    private val SAMSUNG_FILES =
        listOf("/vendor/etc/floating_feature.xml", "/system/etc/floating_feature.xml")

    @Volatile
    private var cached: DeviceInfo? = null

    fun current(): DeviceInfo? = cached

    override suspend fun onPreload(appContext: Context) {
        if (cached != null) return
        cached = loadNow(appContext)
    }

    override fun onTimeout(appContext: Context) {
        if (cached == null) {
            cached = loadNow(appContext)
        }
    }

    fun loadNow(context: Context): DeviceInfo =
        DeviceInfo(
            model = resolveDeviceName(),
            system = systemVersion(),
            managerVersion = managerVersion(context),
            selinuxStatus = readSELinuxStatus(),
            seccompStatus = readSeccompStatus(),
            kernel = kernelVersion(),
            fingerprint = Build.FINGERPRINT?.takeIf { it.isNotBlank() } ?: "unknown",
        )

    suspend fun load(context: Context): DeviceInfo =
        withContext(Dispatchers.IO) {
            current() ?: loadNow(context).also { cached = it }
        }

    fun resolveDeviceName(): String {
        val marketName =
            when (Build.MANUFACTURER.orEmpty().lowercase(Locale.ROOT)) {
                "samsung", "samsung electronics" -> {
                    samsungProductName()
                }

                "xiaomi", "redmi", "poco" -> {
                    listOf(
                        "ro.product.marketname",
                        "ro.product.odm.marketname",
                        "ro.product.vendor.marketname",
                        "ro.product.system.marketname",
                    ).firstNotNullOfOrNull { prop(it).validName() }
                }

                "oppo", "oneplus", "realme", "oplus" -> {
                    prop("ro.vendor.oplus.market.name").validName()
                }

                "vivo", "iqoo" -> {
                    prop("ro.vivo.market.name").validName()
                }

                "honor", "huawei" -> {
                    prop("ro.config.marketing_name").validName()
                }

                "zte", "nubia" -> {
                    prop("ro.vendor.product.ztename").validName()
                }

                else -> {
                    null
                }
            }
        if (marketName != null) return marketName

        val parts =
            listOf(Build.MANUFACTURER, Build.BRAND, Build.MODEL)
                .mapNotNull { it?.trim()?.takeIf(String::isNotEmpty) }
        val unique = ArrayList<String>(parts.size)
        for (part in parts) {
            if (unique.none { it.equals(part, ignoreCase = true) }) unique += part
        }
        return unique.joinToString(" ").ifBlank { "unknown" }
    }

    @SuppressLint("PrivateApi")
    private fun samsungProductName(): String? {
        val byReflection =
            runCatching {
                val clazz = Class.forName(SAMSUNG_FLOATING_FEATURE_CLASS)
                val instance = clazz.getMethod("getInstance").invoke(null)
                clazz.getMethod("getString", String::class.java).invoke(instance, SAMSUNG_KEY) as? String
            }.getOrNull()
        val name = byReflection.validName() ?: samsungProductNameFromFile()
        return name?.let { if (it.startsWith("Samsung", ignoreCase = true)) it else "Samsung $it" }
    }

    private fun samsungProductNameFromFile(): String? {
        val pattern = Regex("<$SAMSUNG_KEY>\\s*(.*?)\\s*</$SAMSUNG_KEY>", RegexOption.DOT_MATCHES_ALL)
        return SAMSUNG_FILES.firstNotNullOfOrNull { path ->
            runCatching { pattern.find(File(path).readText())?.groupValues?.getOrNull(1) }.getOrNull().validName()
        }
    }

    private fun String?.validName(): String? =
        this?.trim()?.takeIf {
            it.isNotEmpty() && !it.equals(Build.UNKNOWN, ignoreCase = true) && !it.equals("null", ignoreCase = true)
        }

    private fun systemVersion(): String {
        val android = "Android ${Build.VERSION.RELEASE}"
        val rom =
            hyperOsVersion()?.let { "HyperOS $it" }
                ?: miuiVersion()?.let { "MIUI $it" }
        return if (rom == null) android else "$rom · $android"
    }

    private fun hyperOsVersion(): String? {
        val raw = prop("ro.mi.os.version.name").ifBlank { prop("ro.mi.os.version.incremental") }
        return versionHead(raw)
    }

    private fun miuiVersion(): String? = versionHead(prop("ro.miui.ui.version.name"))

    private fun versionHead(raw: String): String? {
        if (raw.isBlank()) return null
        val text = raw.trim().removePrefix("OS").removePrefix("V")
        val numbers = text.split('.', '-', '_').takeWhile { it.isNotEmpty() && it.all(Char::isDigit) }
        return numbers.take(4).joinToString(".").ifBlank { text }
    }

    private fun managerVersion(context: Context): String {
        val pm = context.packageManager
        val info =
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.getPackageInfo(context.packageName, PackageManager.PackageInfoFlags.of(0L))
                } else {
                    @Suppress("DEPRECATION")
                    pm.getPackageInfo(context.packageName, 0)
                }
            }.getOrNull()
        val name = info?.versionName ?: "unknown"
        val code = info?.let(::versionCodeOf) ?: 0L
        return "$name ($code)"
    }

    @Suppress("DEPRECATION")
    private fun versionCodeOf(info: PackageInfo): Long =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) info.longVersionCode else info.versionCode.toLong()

    private fun readSELinuxStatus(): String {
        val shell = exec("getenforce")
        if (shell != null) {
            val stdout = shell.stdout.trim()
            if (shell.code == 0 && stdout in SELINUX_STATES) return stdout
            if (shell.code != 0 && shell.stderr.trim().endsWith("Permission denied")) return "Enforcing"
        }
        when (readFile("/sys/fs/selinux/enforce")?.trim()) {
            "1" -> return "Enforcing"
            "0" -> return "Permissive"
        }
        return if (File("/sys/fs/selinux").exists()) "Unknown" else "Disabled"
    }

    private fun readSeccompStatus(): Int = runCatching { Os.prctl(PR_GET_SECCOMP, 0, 0, 0, 0) }.getOrDefault(-1)

    private fun kernelVersion(): String =
        runCatching { Os.uname().release }.getOrNull()?.takeIf { it.isNotBlank() }
            ?: readFile("/proc/version")
                ?.let { Regex("""Linux version (\S+)""").find(it)?.groupValues?.getOrNull(1) }
            ?: System.getProperty("os.version")?.takeIf { it.isNotBlank() }
            ?: "unknown"

    private object Props {
        private val override = ConcurrentHashMap<String, String>()

        private val table: Map<String, String> by lazy { readTable() }

        fun get(key: String): String {
            override[key]?.let { return it }
            val value = byReflection(key)
            if (value != null) {
                override[key] = value
                return value
            }
            return table[key].orEmpty()
        }

        @SuppressLint("PrivateApi")
        private fun byReflection(key: String): String? =
            runCatching {
                Class
                    .forName("android.os.SystemProperties")
                    .getMethod("get", String::class.java)
                    .invoke(null, key) as? String
            }.getOrNull()?.trim()?.takeIf(String::isNotEmpty)

        private fun readTable(): Map<String, String> {
            val output = exec("getprop")?.stdout ?: return emptyMap()
            val map = HashMap<String, String>()
            val pattern = Regex("""^\[(.+?)\.?\]: \[(.*)]$""")
            for (line in output.lineSequence()) {
                val match = pattern.find(line.trim()) ?: continue
                val key = match.groupValues[1]
                map[key] = match.groupValues[2]
            }
            return map
        }
    }

    private fun prop(key: String): String = Props.get(key)
}

private class ShellResult(
    val code: Int,
    val stdout: String,
    val stderr: String,
)

@SuppressLint("PrivateApi")
private fun exec(command: String): ShellResult? =
    runCatching {
        val process = ProcessBuilder(command).redirectErrorStream(false).start()
        val finished =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                process.waitFor(300L, TimeUnit.MILLISECONDS)
            } else {
                process.waitFor()
                true
            }
        if (!finished) {
            process.destroyForcibly()
            return null
        }
        val stdout = process.inputStream.bufferedReader().use { it.readText() }
        val stderr = process.errorStream.bufferedReader().use { it.readText() }
        ShellResult(process.exitValue(), stdout, stderr)
    }.getOrNull()

private fun readFile(path: String): String? =
    runCatching {
        val file = File(path)
        if (!file.canRead()) return null
        file.readText()
    }.getOrNull()
