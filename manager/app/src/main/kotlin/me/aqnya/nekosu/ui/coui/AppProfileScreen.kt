package me.aqnya.nekosu.ui.coui

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.twotone.Check
import androidx.compose.material.icons.twotone.Close
import androidx.compose.material.icons.twotone.Group
import androidx.compose.material.icons.twotone.Language
import androidx.compose.material.icons.twotone.Person
import androidx.compose.material.icons.twotone.Refresh
import androidx.compose.material.icons.twotone.Security
import androidx.compose.material.icons.twotone.Tune
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.suqi8.coui.kmp.basic.BasicComponent
import io.github.suqi8.coui.kmp.basic.BasicComponentDefaults
import io.github.suqi8.coui.kmp.basic.Button
import io.github.suqi8.coui.kmp.basic.Icon
import io.github.suqi8.coui.kmp.basic.IconButton
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.basic.TextField
import io.github.suqi8.coui.kmp.basic.TextFieldMode
import io.github.suqi8.coui.kmp.layout.DialogButtonBarAction
import io.github.suqi8.coui.kmp.layout.ListDialogItem
import io.github.suqi8.coui.kmp.overlay.OverlayBottomSheet
import io.github.suqi8.coui.kmp.overlay.OverlayInputDialog
import io.github.suqi8.coui.kmp.overlay.OverlayMultiChoiceDialog
import io.github.suqi8.coui.kmp.preference.CheckboxPreference
import io.github.suqi8.coui.kmp.theme.COUITheme
import me.aqnya.nekosu.R
import me.aqnya.nekosu.data.AppGroup
import me.aqnya.nekosu.data.SuCapabilities
import me.aqnya.nekosu.data.SuCapabilityCategories
import me.aqnya.nekosu.data.SuGroups
import me.aqnya.nekosu.data.SuProfile
import me.aqnya.nekosu.data.isValidSelinuxContext
import me.aqnya.nekosu.ui.common.rememberHideKeyboard
import me.aqnya.nekosu.ui.mochi.TileColors
import me.aqnya.nekosu.ui.viewmodel.AppProfileViewModel
import me.aqnya.nekosu.ui.viewmodel.appViewModel

private enum class ProfileEditField {
    Uid,
    Gid,
    Context,
}

@Composable
fun AppProfileScreen(
    group: AppGroup,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val viewModel =
        appViewModel<AppProfileViewModel>(key = "app-profile-${group.uid}") {
            AppProfileViewModel(group.uid, group.primary.packageName)
        }
    val profile by viewModel.profile.collectAsState()
    val default = SuProfile.default(group.primary.packageName, group.uid)
    val groupDescriptions = HashMap<Int, String>(SuGroups.size)
    for (suGroup in SuGroups) groupDescriptions[suGroup.gid] = stringResource(suGroup.descRes)
    val namespaceOptions =
        listOf(
            stringResource(R.string.profile_namespace_inherit),
            stringResource(R.string.profile_namespace_global),
            stringResource(R.string.profile_namespace_individual),
        )

    var editingField by remember { mutableStateOf<ProfileEditField?>(null) }
    var fieldDraft by remember { mutableStateOf("") }
    var groupsOpen by remember { mutableStateOf(false) }
    var groupsDraft by remember { mutableStateOf(emptySet<Int>()) }
    var capabilitySheetOpen by remember { mutableStateOf(false) }

    fun update(next: SuProfile) = viewModel.save(next)

    fun beginEdit(field: ProfileEditField) {
        editingField = field
        fieldDraft =
            when (field) {
                ProfileEditField.Uid -> profile.runAsUid.toString()
                ProfileEditField.Gid -> profile.runAsGid.toString()
                ProfileEditField.Context -> profile.context
            }
    }

    CouiPage(
        title = group.title,
        subtitle = if (group.shared) stringResource(R.string.group_shared_uid, group.uid) else group.primary.packageName,
        modifier = modifier,
        onBack = onBack,
        overlays = {
            editingField?.let { field ->
                val isContext = field == ProfileEditField.Context
                val valid =
                    if (isContext) {
                        isValidSelinuxContext(fieldDraft)
                    } else {
                        fieldDraft.toIntOrNull()?.let { it >= 0 } == true
                    }
                OverlayInputDialog(
                    show = true,
                    value = fieldDraft,
                    onValueChange = { input ->
                        fieldDraft = if (isContext) input.trim() else input.filter(Char::isDigit)
                    },
                    title =
                        stringResource(
                            when (field) {
                                ProfileEditField.Uid -> R.string.profile_uid
                                ProfileEditField.Gid -> R.string.profile_gid
                                ProfileEditField.Context -> R.string.profile_selinux
                            },
                        ),
                    summary = if (isContext) stringResource(R.string.profile_selinux_hint) else null,
                    keyboardOptions = KeyboardOptions(keyboardType = if (isContext) KeyboardType.Ascii else KeyboardType.Number),
                    negative =
                        DialogButtonBarAction(
                            text = stringResource(android.R.string.cancel),
                            onClick = { editingField = null },
                        ),
                    positive =
                        DialogButtonBarAction(
                            text = stringResource(android.R.string.ok),
                            enabled = valid,
                            recommended = true,
                            onClick = {
                                when (field) {
                                    ProfileEditField.Uid -> {
                                        fieldDraft.toIntOrNull()?.let { update(profile.copy(runAsUid = it)) }
                                    }

                                    ProfileEditField.Gid -> {
                                        fieldDraft.toIntOrNull()?.let { update(profile.copy(runAsGid = it)) }
                                    }

                                    ProfileEditField.Context -> {
                                        if (isValidSelinuxContext(fieldDraft)) update(profile.copy(context = fieldDraft))
                                    }
                                }
                                editingField = null
                            },
                        ),
                    onDismissRequest = { editingField = null },
                )
            }
            if (groupsOpen) {
                val items =
                    SuGroups.map {
                        ListDialogItem(
                            text = it.name,
                            summary = "${it.gid} · ${groupDescriptions[it.gid].orEmpty()}",
                        )
                    }
                OverlayMultiChoiceDialog(
                    show = true,
                    title = stringResource(R.string.profile_groups),
                    items = items,
                    checked = SuGroups.map { it.gid in groupsDraft },
                    onCheckedChange = { index, checked ->
                        val gid = SuGroups[index].gid
                        groupsDraft = if (checked) groupsDraft + gid else groupsDraft - gid
                    },
                    negative =
                        DialogButtonBarAction(
                            text = stringResource(android.R.string.cancel),
                            onClick = {
                                groupsOpen = false
                                groupsDraft = profile.groups
                            },
                        ),
                    positive =
                        DialogButtonBarAction(
                            text = stringResource(android.R.string.ok),
                            recommended = true,
                            onClick = {
                                update(profile.copy(groups = groupsDraft))
                                groupsOpen = false
                            },
                        ),
                    onDismissRequest = {
                        groupsOpen = false
                        groupsDraft = profile.groups
                    },
                )
            }
            CapabilitySheet(
                show = capabilitySheetOpen,
                selected = profile.capabilities,
                onConfirm = { picked -> update(profile.copy(capabilities = picked)) },
                onDismiss = { capabilitySheetOpen = false },
            )
        },
    ) {
        item(key = "header") { ProfileHeader(group) }

        if (group.shared) {
            item(key = "shared") {
                CouiSection(
                    header = stringResource(R.string.profile_section_shared),
                    footer = stringResource(R.string.profile_shared_hint, group.uid),
                ) {
                    group.apps.forEach { member ->
                        item(key = "${member.packageName}-${member.uid}") {
                            BasicComponent(
                                title = member.label,
                                summary = member.packageName,
                                startAction = { CouiAppIcon(member.packageName, member.label, TileColors.Blue, 28.dp) },
                            )
                        }
                    }
                }
            }
        }

        item(key = "access") {
            CouiSection(header = stringResource(R.string.profile_section_access)) {
                item {
                    CouiSwitchRow(
                        title = stringResource(R.string.profile_allow_su),
                        summary = stringResource(R.string.profile_allow_su_summary),
                        checked = profile.allowSu,
                        onCheckedChange = { update(profile.copy(allowSu = it)) },
                        icon = Icons.TwoTone.Security,
                    )
                }
            }
        }

        if (profile.allowSu) {
            item(key = "identity") {
                CouiSection(header = stringResource(R.string.profile_section_identity)) {
                    item {
                        CouiArrowRow(
                            title = stringResource(R.string.profile_uid),
                            value = profile.runAsUid.toString(),
                            icon = Icons.TwoTone.Person,
                            onClick = { beginEdit(ProfileEditField.Uid) },
                        )
                    }
                    item {
                        CouiArrowRow(
                            title = stringResource(R.string.profile_gid),
                            value = profile.runAsGid.toString(),
                            icon = Icons.TwoTone.Group,
                            onClick = { beginEdit(ProfileEditField.Gid) },
                        )
                    }
                    item {
                        CouiArrowRow(
                            title = stringResource(R.string.profile_groups),
                            summary =
                                profile.groups
                                    .mapNotNull { gid -> SuGroups.firstOrNull { it.gid == gid }?.name }
                                    .sorted()
                                    .joinToString(", ")
                                    .ifEmpty { null },
                            icon = Icons.TwoTone.Group,
                            onClick = {
                                groupsDraft = profile.groups
                                groupsOpen = true
                            },
                        )
                    }
                    item {
                        CouiPickerRow(
                            title = stringResource(R.string.profile_namespace),
                            options = namespaceOptions,
                            selectedIndex = profile.namespace.coerceIn(0, 2),
                            onSelect = { update(profile.copy(namespace = it)) },
                            icon = Icons.TwoTone.Language,
                        )
                    }
                    item {
                        CouiArrowRow(
                            title = stringResource(R.string.profile_selinux),
                            value = profile.context,
                            icon = Icons.TwoTone.Security,
                            onClick = { beginEdit(ProfileEditField.Context) },
                        )
                    }
                }
            }

            item(key = "caps") {
                CouiSection(header = stringResource(R.string.profile_capabilities)) {
                    item {
                        CouiArrowRow(
                            title = stringResource(R.string.profile_capabilities_row),
                            summary =
                                if (profile.capabilities.isEmpty()) {
                                    stringResource(R.string.profile_none)
                                } else {
                                    profile.capabilities.sorted().joinToString(", ")
                                },
                            icon = Icons.TwoTone.Tune,
                            onClick = { capabilitySheetOpen = true },
                        )
                    }
                }
            }
        }

        if (profile != default) {
            item(key = "reset") {
                CouiSection {
                    item {
                        val colors = COUITheme.colorScheme
                        BasicComponent(
                            title = stringResource(R.string.profile_reset),
                            startAction = { CouiTile(Icons.TwoTone.Refresh, tint = colors.error) },
                            titleColor = BasicComponentDefaults.titleColor(color = colors.error),
                            onClick = {
                                viewModel.reset()
                                Toast.makeText(context, R.string.profile_reset, Toast.LENGTH_SHORT).show()
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ProfileHeader(group: AppGroup) {
    val app = group.primary
    val colors = COUITheme.colorScheme
    Column(
        Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        CouiAppIcon(app.packageName, app.label, TileColors.Blue, 64.dp)
        Text(
            group.title,
            style = COUITheme.textStyles.headlineM,
            color = colors.labelPrimary,
            textAlign = TextAlign.Center,
        )
        val meta =
            buildList {
                add("UID ${group.uid}")
                if (group.userId != 0) add("USER ${group.userId}")
                if (group.shared) add(stringResource(R.string.group_contains_apps, group.apps.size))
            }.joinToString(" · ")
        Text(
            meta,
            style = COUITheme.textStyles.bodyS,
            color = colors.labelSecondary,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun CapabilitySheet(
    show: Boolean,
    selected: Set<String>,
    onConfirm: (Set<String>) -> Unit,
    onDismiss: () -> Unit,
) {
    var draft by remember(selected) { mutableStateOf(selected) }
    var query by remember { mutableStateOf("") }
    val hideKeyboard = rememberHideKeyboard()
    val capabilityDescriptions = HashMap<String, String>(SuCapabilities.size)
    for (capability in SuCapabilities) {
        capabilityDescriptions[capability.name] = stringResource(capability.descRes)
    }
    val closeLabel = stringResource(R.string.profile_capabilities_close)
    val confirmLabel = stringResource(R.string.profile_capabilities_confirm)
    val colors = COUITheme.colorScheme

    LaunchedEffect(show) {
        if (show) {
            draft = selected
            query = ""
        }
    }

    OverlayBottomSheet(
        show = show,
        title = stringResource(R.string.profile_capabilities_row),
        showInMaxHeight = true,
        onDismissRequest = onDismiss,
        startAction = {
            IconButton(onClick = onDismiss) {
                Icon(
                    imageVector = Icons.TwoTone.Close,
                    contentDescription = closeLabel,
                    tint = colors.labelPrimary,
                )
            }
        },
        endAction = {
            IconButton(
                onClick = {
                    onConfirm(draft)
                    onDismiss()
                },
            ) {
                Icon(
                    imageVector = Icons.TwoTone.Check,
                    contentDescription = confirmLabel,
                    tint = colors.primary,
                )
            }
        },
    ) {
        Column(Modifier.fillMaxSize()) {
            TextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                backgroundMode = TextFieldMode.Line,
                label = stringResource(R.string.profile_capabilities_search),
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { hideKeyboard() }),
            )
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CapabilityActionButton(
                    text = stringResource(R.string.capabilities_default),
                    onClick = { draft = SuProfile.DEFAULT_CAPABILITIES },
                    modifier = Modifier.weight(1f),
                )
                CapabilityActionButton(
                    text = stringResource(R.string.select_all),
                    onClick = { draft = SuCapabilities.map { it.name }.toSet() },
                    modifier = Modifier.weight(1f),
                )
                CapabilityActionButton(
                    text = stringResource(R.string.clear_all),
                    onClick = { draft = emptySet() },
                    modifier = Modifier.weight(1f),
                )
            }
            val q = query.trim()
            val matches =
                if (q.isEmpty()) {
                    SuCapabilities
                } else {
                    SuCapabilities.filter {
                        it.name.contains(q, ignoreCase = true) ||
                            it.name.removePrefix("CAP_").contains(q, ignoreCase = true) ||
                            capabilityDescriptions[it.name].orEmpty().contains(q, ignoreCase = true)
                    }
                }
            if (matches.isEmpty()) {
                Text(
                    stringResource(R.string.mochi_no_results),
                    style = COUITheme.textStyles.bodyS,
                    color = colors.labelSecondary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp),
                )
            } else {
                LazyColumn(modifier = Modifier.fillMaxWidth().weight(1f)) {
                    SuCapabilityCategories.forEach { categoryRes ->
                        val group = matches.filter { it.categoryRes == categoryRes }
                        if (group.isNotEmpty()) {
                            item(key = "category-$categoryRes") {
                                CouiSection(header = stringResource(categoryRes)) {
                                    group.forEach { cap ->
                                        item(key = cap.name) {
                                            CheckboxPreference(
                                                title = cap.name.removePrefix("CAP_"),
                                                summary = capabilityDescriptions[cap.name].orEmpty(),
                                                checked = cap.name in draft,
                                                onCheckedChange = { on ->
                                                    draft = if (on) draft + cap.name else draft - cap.name
                                                },
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CapabilityActionButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Button(
        onClick = onClick,
        modifier = modifier,
        minWidth = 0.dp,
        minHeight = 32.dp,
        insideMargin = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
    ) {
        Text(
            text,
            style = COUITheme.textStyles.bodyS,
            color = Color.Unspecified,
        )
    }
}
