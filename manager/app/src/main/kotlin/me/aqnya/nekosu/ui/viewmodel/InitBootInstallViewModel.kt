package me.aqnya.nekosu.ui.viewmodel

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.aqnya.nekosu.data.installer.InitBootFiles
import me.aqnya.nekosu.data.installer.InitBootInstallSession
import me.aqnya.nekosu.data.installer.InitBootInstaller

data class InitBootUiState(
    val session: InitBootInstallSession.State = InitBootInstallSession.State(),
    val hasRoot: Boolean = false,
    val koCandidates: List<String> = emptyList(),
    val autoKo: String? = null,
    val currentKmi: String? = null,
    val currentSlotSuffix: String? = null,
    val selectedKmiIndex: Int = 0,
    val selectedMethodIndex: Int = 1,
    val targetInactive: Boolean = false,
    val imageUri: Uri? = null,
    val imageName: String? = null,
    val localKoUri: Uri? = null,
    val localKoName: String? = null,
) {
    val canChooseTargetSlot: Boolean
        get() = hasRoot && selectedMethodIndex == 0 && currentSlotSuffix != null

    val targetSlotSuffix: String
        get() {
            val activeSlot = currentSlotSuffix ?: return ""
            if (!targetInactive) return activeSlot
            return if (activeSlot == "_a") "_b" else "_a"
        }

    val targetPartitionName: String
        get() = "init_boot$targetSlotSuffix"

    val kmiNames: List<String>
        get() = koCandidates.map { it.removeSuffix("_nksu.ko") }

    val selectedKoName: String?
        get() =
            if (localKoUri != null) {
                null
            } else {
                kmiNames.getOrNull(selectedKmiIndex)?.let { kmi ->
                    koCandidates.firstOrNull { it.removeSuffix("_nksu.ko") == kmi }
                } ?: autoKo
            }

    val canPatch: Boolean
        get() =
            ((selectedMethodIndex == 0 && hasRoot) || (selectedMethodIndex != 0 && imageUri != null)) &&
                (localKoUri != null || selectedKoName != null) &&
                !session.running
}

private data class InitBootConfig(
    val hasRoot: Boolean = false,
    val koCandidates: List<String> = emptyList(),
    val autoKo: String? = null,
    val currentKmi: String? = null,
    val currentSlotSuffix: String? = null,
    val selectedKmiIndex: Int = 0,
    val selectedMethodIndex: Int = 1,
    val targetInactive: Boolean = false,
    val imageUri: Uri? = null,
    val imageName: String? = null,
    val localKoUri: Uri? = null,
    val localKoName: String? = null,
)

class InitBootInstallViewModel(
    context: Context,
) : ViewModel() {
    private val appContext = context.applicationContext
    private val config = MutableStateFlow(InitBootConfig())

    val state: StateFlow<InitBootUiState> =
        combine(InitBootInstallSession.state, config) { session, cfg ->
            InitBootUiState(
                session = session,
                hasRoot = cfg.hasRoot,
                koCandidates = cfg.koCandidates,
                autoKo = cfg.autoKo,
                currentKmi = cfg.currentKmi,
                currentSlotSuffix = cfg.currentSlotSuffix,
                selectedKmiIndex = cfg.selectedKmiIndex,
                selectedMethodIndex = cfg.selectedMethodIndex,
                targetInactive = cfg.targetInactive,
                imageUri = cfg.imageUri,
                imageName = cfg.imageName,
                localKoUri = cfg.localKoUri,
                localKoName = cfg.localKoName,
            )
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = InitBootUiState(),
        )

    init {
        viewModelScope.launch {
            val root = InitBootInstaller.hasRoot()
            val candidates = InitBootInstaller.koCandidates(appContext)
            val kmi = InitBootInstaller.currentKmi()
            val slotSuffix = InitBootInstaller.currentSlotSuffix()
            val autoKo = InitBootInstaller.autoKo(appContext)
            val defaultIndex =
                candidates
                    .indexOfFirst { it.removeSuffix("_nksu.ko") == kmi }
                    .takeIf { it >= 0 }
                    ?: candidates.indexOf(autoKo).takeIf { it >= 0 }
                    ?: 0
            config.update {
                it.copy(
                    hasRoot = root,
                    koCandidates = candidates,
                    currentKmi = kmi,
                    currentSlotSuffix = slotSuffix,
                    autoKo = autoKo,
                    selectedKmiIndex = defaultIndex,
                    selectedMethodIndex = if (root) 0 else it.selectedMethodIndex,
                )
            }
        }
    }

    fun selectMethod(index: Int) {
        config.update { it.copy(selectedMethodIndex = index) }
    }

    fun selectTargetInactive(inactive: Boolean) {
        config.update { it.copy(targetInactive = inactive) }
    }

    fun selectKmi(index: Int) {
        config.update { it.copy(selectedKmiIndex = index) }
    }

    fun setImage(uri: Uri) {
        viewModelScope.launch {
            val name =
                withContext(Dispatchers.IO) {
                    InitBootFiles.persistRead(appContext, uri)
                    InitBootFiles.displayName(appContext, uri)
                }
            config.update { it.copy(imageUri = uri, imageName = name) }
        }
    }

    fun setLocalKo(uri: Uri) {
        viewModelScope.launch {
            val name =
                withContext(Dispatchers.IO) {
                    InitBootFiles.persistRead(appContext, uri)
                    InitBootFiles.displayName(appContext, uri)
                }
            config.update { it.copy(localKoUri = uri, localKoName = name) }
        }
    }

    fun startPatch() {
        val current = state.value
        InitBootInstallSession.startImage(
            appContext,
            current.imageUri,
            current.selectedKoName,
            current.localKoUri,
            auto = current.selectedMethodIndex == 0,
            targetInactive = current.targetInactive,
        )
    }

    fun dismissSession() {
        InitBootInstallSession.dismiss()
    }
}
