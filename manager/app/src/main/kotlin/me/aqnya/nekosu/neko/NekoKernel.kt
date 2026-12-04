package me.aqnya.nekosu.neko

import android.util.Log
import me.aqnya.nekosu.data.SuProfile

object NekoKernel {
    private const val TAG = "NekoSU/Kernel"

    data class Profile(
        val uid: Int,
        val caps: Long,
        val namespace: Int,
        val rootUid: Int,
        val domain: String,
    )

    fun version(): String? = NekoNative.version()?.takeIf { it.isNotBlank() }

    val available: Boolean
        get() = version() != null

    fun profiles(): List<Profile>? {
        val text = NekoNative.listProfiles() ?: return null
        return parseAllowProfile(text).also { Log.d(TAG, "profiles count=${it.size}") }
    }

    fun removeProfile(uid: Int): Boolean = NekoNative.removeProfile(uid)

    fun setProfile(
        uid: Int,
        caps: Long,
        domain: String,
        namespace: Int,
        rootUid: Int,
    ): Boolean {
        return NekoNative.setProfile(uid, caps, domain, namespace, rootUid)
    }

    fun features(): Map<String, Long>? {
        val text = NekoNative.featureList() ?: return null
        return text.lineSequence()
            .mapNotNull { line ->
                val parts = line.trim().split(' ')
                if (parts.size < 3) return@mapNotNull null
                val value = parts[2].toULongOrNull()?.toLong() ?: return@mapNotNull null
                parts[1] to value
            }
            .toMap()
    }
}

private val PROFILE_WHITESPACE = Regex("\\s+")

internal fun parseAllowProfile(text: String): List<NekoKernel.Profile> =
    text.lineSequence()
        .mapNotNull { raw ->
            val line = raw.trim()
            if (line.isEmpty() || line.startsWith("#")) return@mapNotNull null
            val parts = line.split(PROFILE_WHITESPACE)
            if (parts.size < 3) return@mapNotNull null
            val uid = parts[0].toIntOrNull() ?: return@mapNotNull null
            val caps = parts[1].toULongOrNull(16)?.toLong() ?: return@mapNotNull null
            val ns = parts[2].toIntOrNull() ?: return@mapNotNull null
            val rootUid = if (parts.size >= 5) parts[3].toIntOrNull() ?: 0 else 0
            val domainRaw =
                when {
                    parts.size >= 5 -> parts[4]
                    parts.size == 4 -> parts[3]
                    else -> null
                }
            val domain = domainRaw?.takeIf { it.isNotEmpty() && it != "-" } ?: SuProfile.DEFAULT_CONTEXT
            NekoKernel.Profile(uid, caps, ns, rootUid, domain)
        }
        .toList()
