package me.aqnya.nekosu.ui.install

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toPersistentList
import me.aqnya.nekosu.R
import me.aqnya.nekosu.data.NekoStatus
import me.aqnya.nekosu.data.NekoStatusRepository
import me.aqnya.nekosu.data.installer.InitBootInstallSession
import me.aqnya.nekosu.data.installer.InitBootInstaller
import me.aqnya.nekosu.ui.log.LogScreen
import me.aqnya.nekosu.ui.mochi.Tile
import me.aqnya.nekosu.ui.mochi.TileColors
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.Text
import ui.feice.mochi.list.MochiListPickerRow
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.navigation.MochiBackButton
import ui.feice.mochi.navigation.MochiLazyLargeTitleScaffold
import ui.feice.mochi.theme.MochiTheme

private const val TAG = "NekoSU/InitBoot"

@Composable
fun InitBootInstallScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val installMethodNames =
        listOf(
            stringResource(R.string.install_method_auto),
            stringResource(R.string.install_method_manual),
        )
    val status by NekoStatusRepository.state.collectAsState()
    val context = LocalContext.current
    val session by InitBootInstallSession.state.collectAsState()

    var imageUri by remember { mutableStateOf<Uri?>(null) }
    var imageName by remember { mutableStateOf<String?>(null) }
    var localKoUri by remember { mutableStateOf<Uri?>(null) }
    var localKoName by remember { mutableStateOf<String?>(null) }
    var autoKo by remember { mutableStateOf<String?>(null) }
    var currentKmi by remember { mutableStateOf<String?>(null) }
    var koCandidates by remember { mutableStateOf<List<String>>(emptyList()) }
    var selectedKmiIndex by remember { mutableIntStateOf(0) }
    var selectedInstallMethodIndex by remember {
        mutableIntStateOf(if (status.phase == NekoStatus.Phase.Active) 0 else 1)
    }
    val pickImage =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) {
                persistRead(context, uri)
                imageUri = uri
                imageName = displayName(context, uri)
            }
        }
    val pickKo =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) {
                persistRead(context, uri)
                localKoUri = uri
                localKoName = displayName(context, uri)
            }
        }

    LaunchedEffect(Unit) {
        val candidates = InitBootInstaller.koCandidates(context)
        val kmi = InitBootInstaller.currentKmi()
        autoKo = InitBootInstaller.autoKo(context)
        currentKmi = kmi
        koCandidates = candidates
        val defaultIndex =
            candidates
                .indexOfFirst { it.removeSuffix("_nksu.ko") == kmi }
                .takeIf { it >= 0 }
                ?: candidates.indexOf(autoKo).takeIf { it >= 0 }
                ?: 0
        selectedKmiIndex = defaultIndex
    }

    fun leave() {
        if (session.running) return
        InitBootInstallSession.dismiss()
        onBack()
    }

    if (session.running || session.log.isNotEmpty()) {
        LogScreen(
            title = logTitleOf(session),
            text = session.log,
            running = session.running,
            onExit = { leave() },
            modifier = modifier,
            saveFileNamePrefix = "NekoSU_init_boot",
            footer = { InstallResult(session) },
        )
        return
    }

    val kmiNames = koCandidates.map { it.removeSuffix("_nksu.ko") }
    val koName =
        if (localKoUri != null) {
            null
        } else {
            kmiNames.getOrNull(selectedKmiIndex)?.let { kmi ->
                koCandidates.firstOrNull { it.removeSuffix("_nksu.ko") == kmi }
            } ?: autoKo
        }
    val canPatch =
        (selectedInstallMethodIndex == 0 || imageUri != null) &&
            (localKoUri != null || koName != null) &&
            !session.running

    MochiLazyLargeTitleScaffold(
        title = stringResource(R.string.installer_title),
        modifier = modifier,
        navigationIcon = { MochiBackButton(onClick = { leave() }) },
    ) {
        item(key = "module") {
            MochiListSection(
                header = stringResource(R.string.installer_section_module),
            ) {
                if (status.phase == NekoStatus.Phase.Active) {
                    MochiListPickerRow(
                        stringResource(R.string.installer_method),
                        options = installMethodNames.toPersistentList(),
                        selectedIndex = selectedInstallMethodIndex,
                        onSelect = { selectedInstallMethodIndex = it },
                    )
                }
                MochiListRow(
                    stringResource(R.string.installer_module),
                    value = localKoName ?: koName ?: stringResource(R.string.installer_module_missing),
                    leading = { Tile("cube", TileColors.Indigo) },
                    chevron = true,
                    onClick = { pickKo.launch(arrayOf("*/*")) },
                )
                if (localKoUri == null && kmiNames.isNotEmpty()) {
                    MochiListPickerRow(
                        stringResource(R.string.installer_kmi),
                        options = persistentListOf(*kmiNames.toTypedArray()),
                        selectedIndex = selectedKmiIndex,
                        onSelect = { selectedKmiIndex = it },
                        leading = { Tile("chevron-expand", TileColors.Teal) },
                    )
                }
            }
        }
        if (selectedInstallMethodIndex != 0) {
            item(key = "image") {
                MochiListSection(header = stringResource(R.string.installer_section_image)) {
                    MochiListRow(
                        stringResource(R.string.installer_image),
                        value = imageName ?: stringResource(R.string.installer_image_none),
                        subtitle = stringResource(R.string.installer_fastboot),
                        leading = { Tile("document-attach", TileColors.Green) },
                        chevron = true,
                        onClick = { pickImage.launch(arrayOf("*/*")) },
                    )
                }
            }
        }
        item(key = "patch") {
            MochiButton(
                onClick = {
                    InitBootInstallSession.startImage(
                        context,
                        imageUri,
                        koName,
                        localKoUri,
                        auto = if (selectedInstallMethodIndex == 0) true else false,
                    )
                },
                enabled = canPatch,
                style = MochiButtonStyle.Filled,
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (selectedInstallMethodIndex == 0) {
                    Text(stringResource(R.string.start_install))
                } else {
                    Text(stringResource(R.string.installer_generate))
                }
            }
        }
    }
}

@Composable
private fun logTitleOf(session: InitBootInstallSession.State): String =
    stringResource(
        when {
            session.running -> R.string.installer_running
            session.success == true -> R.string.installer_success_title
            session.done -> R.string.installer_failed
            else -> R.string.installer_title
        },
    )

@Composable
private fun InstallResult(session: InitBootInstallSession.State) {
    Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
        session.result?.let { result ->
            Text(
                stringResource(R.string.installer_success, result),
                style = MochiTheme.textStyles.footnote,
                color = MochiTheme.colorScheme.primary,
            )
        }
        if (session.done && session.success == false) {
            Text(
                stringResource(R.string.installer_failed),
                style = MochiTheme.textStyles.footnote,
                color = MochiTheme.colorScheme.error,
            )
        }
    }
}

private fun persistRead(
    context: Context,
    uri: Uri,
) {
    try {
        context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
    } catch (e: Exception) {
        Log.w(TAG, "cannot keep read access to $uri across reboots", e)
    }
}

private fun displayName(
    context: Context,
    uri: Uri,
): String {
    if (uri.scheme == "content") {
        runCatching {
            context.contentResolver
                .query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) cursor.getString(0) else null
                }
        }.getOrNull()?.takeIf { it.isNotBlank() }?.let { return it }
    }
    return uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() } ?: "init_boot.img"
}
