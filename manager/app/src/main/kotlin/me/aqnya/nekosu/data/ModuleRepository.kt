package me.aqnya.nekosu.data

import android.content.Context
import android.net.Uri

/**
 * Module management operations used by the UI layer. Keeping them behind one small repository
 * makes the screen logic independent from the concrete shell/import/update implementations.
 */
class ModuleRepository(
    private val loader: (suspend () -> List<ModuleEntry>?)? = null,
) {
    suspend fun load(): List<ModuleEntry>? = (loader?.invoke() ?: ModuleStore.load())?.distinctBy { it.id }

    suspend fun setEnabled(
        id: String,
        enabled: Boolean,
    ): Boolean = ModuleStore.setEnabled(id, enabled)

    suspend fun uninstall(id: String): Boolean = ModuleStore.uninstall(id)

    suspend fun runAction(id: String): Boolean = ModuleStore.runAction(id)

    suspend fun runActionStreaming(
        id: String,
        onLine: (String) -> Unit,
    ): RootShellResult = ModuleStore.runActionStreaming(id, onLine)

    suspend fun undoUninstall(id: String): Boolean = ModuleStore.undoUninstall(id)

    fun refreshUpdates(modules: List<ModuleEntry>) {
        ModuleUpdates.refresh(modules)
    }

    suspend fun importModules(
        context: Context,
        uris: List<Uri>,
    ): List<StagedModule> = LocalModuleImport.stageAll(context, uris)

    suspend fun downloadUpdate(
        context: Context,
        module: ModuleEntry,
        info: ModuleUpdateInfo,
        onProgress: (Float) -> Unit,
    ): StagedModule = ModuleUpdate.download(context, module, info, onProgress)
}
