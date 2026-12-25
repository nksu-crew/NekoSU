package me.aqnya.nekosu.data

import android.util.Log
import me.aqnya.nekosu.neko.Ncore
import org.json.JSONArray
import org.json.JSONObject

object ModuleStore {
    private const val TAG = "NekoSU/Modules"

    suspend fun load(): List<ModuleEntry>? {
        val result =
            runCatching { Ncore.moduleListJson() }
                .onFailure { Log.w(TAG, "ncore exec failed", it) }
                .getOrNull()
                ?: return null
        if (result.exitCode != 0) {
            Log.w(TAG, "module list failed exit=${result.exitCode} out=${result.output.take(200)}")
            return null
        }
        return runCatching { parse(result.output) }
            .onFailure { Log.w(TAG, "parse module list failed", it) }
            .getOrNull()
    }

    suspend fun setEnabled(
        id: String,
        enabled: Boolean,
    ): Boolean {
        val result = if (enabled) Ncore.moduleEnable(id) else Ncore.moduleDisable(id)
        return result.exitCode == 0
    }

    suspend fun uninstall(id: String): Boolean = Ncore.moduleUninstall(id).exitCode == 0

    suspend fun undoUninstall(id: String): Boolean = Ncore.moduleUndoUninstall(id).exitCode == 0

    suspend fun runAction(id: String): Boolean = Ncore.moduleAction(id).exitCode == 0

    suspend fun runActionStreaming(
        id: String,
        onLine: (String) -> Unit,
    ): RootShellResult = Ncore.moduleActionStreaming(id, onLine)

    internal fun parse(raw: String): List<ModuleEntry> {
        val start = raw.indexOf('[')
        val end = raw.lastIndexOf(']')
        require(start >= 0 && end > start) { "Not a JSON array: ${raw.take(120)}" }
        val array = JSONArray(raw.substring(start, end + 1))
        return buildList {
            for (i in 0 until array.length()) {
                val item = array.optJSONObject(i) ?: continue
                val id = item.text("id")
                if (id.isBlank()) continue
                add(
                    ModuleEntry(
                        id = id,
                        name = item.text("name").ifBlank { id },
                        version = item.text("version"),
                        author = item.text("author"),
                        description = item.text("description"),
                        enabled = item.flag("enabled"),
                        remove = item.flag("remove"),
                        metaModule = item.flag("metamodule"),
                        hasAction = item.flag("action"),
                        hasWebUi = item.flag("web") || item.flag("hasWebUi"),
                        hasUpdate = item.flag("update"),
                        onUpdate = item.flag("onupdate"),
                        versionCode = item.optLong("versionCode"),
                        updateJson = item.text("updateJson"),
                    ),
                )
            }
        }
    }

    private fun JSONObject.text(key: String): String {
        if (isNull(key)) return ""
        return when (val value = opt(key)) {
            is String -> value
            null -> ""
            else -> value.toString()
        }
    }

    private fun JSONObject.flag(key: String): Boolean =
        when (val value = opt(key)) {
            is Boolean -> value
            is String -> value.equals("true", ignoreCase = true)
            else -> false
        }
}
