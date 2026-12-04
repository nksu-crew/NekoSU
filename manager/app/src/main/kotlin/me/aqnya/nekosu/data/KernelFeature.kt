package me.aqnya.nekosu.data

import me.aqnya.nekosu.neko.NekoNative

internal val FEATURE_WHITESPACE = Regex("\\s+")

object KernelFeature {
    const val SELINUX_HIDE = 1
    const val UMOUNT = 2

    data class Info(
        val id: Int,
        val name: String,
        val enabled: Boolean,
    )

    fun list(): List<Info> = parseFeatureTable(NekoNative.featureList())

    fun set(
        id: Int,
        enabled: Boolean,
    ): Boolean = NekoNative.featureSet(id, if (enabled) 1L else 0L)
}

internal fun parseFeatureTable(text: String?): List<KernelFeature.Info> =
    text
        ?.lineSequence()
        ?.mapNotNull { line ->
            val parts = line.trim().split(FEATURE_WHITESPACE)
            if (parts.size < 3) return@mapNotNull null
            val id = parts[0].toIntOrNull() ?: return@mapNotNull null
            KernelFeature.Info(
                id = id,
                name = parts[1],
                enabled = parts[2].toLongOrNull() != 0L,
            )
        }?.toList()
        .orEmpty()
