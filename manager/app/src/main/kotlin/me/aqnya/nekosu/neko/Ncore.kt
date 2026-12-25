package me.aqnya.nekosu.neko

import me.aqnya.nekosu.data.RootShell
import me.aqnya.nekosu.data.RootShellResult
import java.io.File

object Ncore {
    const val BOOT_PATH = "/data/adb/ncore"

    suspend fun exec(
        args: String,
        timeoutSeconds: Long = 120L,
    ): RootShellResult = RootShell.exec("$BOOT_PATH $args", timeoutSeconds)

    suspend fun moduleInstall(zip: File): RootShellResult = exec("module install ${quote(zip.absolutePath)}", timeoutSeconds = 180L)

    suspend fun moduleInstallStreaming(
        zip: File,
        timeoutSeconds: Long = 300L,
        onStart: (me.aqnya.nekosu.data.StreamingShell) -> Unit = {},
        onLine: (String) -> Unit,
    ): RootShellResult =
        RootShell.execStreaming(
            command = "$BOOT_PATH module install ${quote(zip.absolutePath)}",
            timeoutSeconds = timeoutSeconds,
            onStart = onStart,
            onLine = onLine,
        )

    suspend fun moduleUninstall(id: String): RootShellResult = exec("module uninstall ${quote(id)}", 90L)

    suspend fun moduleUndoUninstall(id: String): RootShellResult = exec("module undo-uninstall ${quote(id)}", 90L)

    suspend fun moduleEnable(id: String): RootShellResult = exec("module enable ${quote(id)}", 90L)

    suspend fun moduleDisable(id: String): RootShellResult = exec("module disable ${quote(id)}", 90L)

    suspend fun moduleAction(id: String): RootShellResult = exec("module action ${quote(id)}", 90L)

    suspend fun moduleActionStreaming(
        id: String,
        onLine: (String) -> Unit,
    ): RootShellResult = RootShell.execStreaming("$BOOT_PATH module action ${quote(id)}", 90L, onLine = onLine)

    suspend fun moduleListJson(): RootShellResult = exec("module list --json", 60L)

    private fun quote(value: String): String = "'" + value.replace("'", "'\\''") + "'"
}
