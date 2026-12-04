package me.aqnya.nekosu.data

data class ModuleEntry(
    val id: String,
    val name: String,
    val version: String,
    val author: String,
    val description: String,
    val enabled: Boolean = true,
    val remove: Boolean = false,
    val metaModule: Boolean = false,
    val hasAction: Boolean = false,
    val hasWebUi: Boolean = false,
    val hasUpdate: Boolean = false,
    val versionCode: Long = 0L,
    val updateJson: String = "",
)
