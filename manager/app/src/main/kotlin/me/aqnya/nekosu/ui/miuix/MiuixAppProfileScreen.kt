package me.aqnya.nekosu.ui.miuix

import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import me.aqnya.nekosu.R
import me.aqnya.nekosu.data.AppGroup
import me.aqnya.nekosu.data.SuCapabilities
import me.aqnya.nekosu.data.SuCapabilityCategories
import me.aqnya.nekosu.data.SuGroups
import me.aqnya.nekosu.data.SuProfile
import me.aqnya.nekosu.data.isValidSelinuxContext
import me.aqnya.nekosu.ui.viewmodel.AppProfileViewModel
import me.aqnya.nekosu.ui.viewmodel.appViewModel
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.CheckboxPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
fun MiuixAppProfileScreen(
    group: AppGroup,
    onBack: () -> Unit,
) {
    val viewModel =
        appViewModel<AppProfileViewModel>(key = "app-profile-${group.uid}") {
            AppProfileViewModel(group.uid, group.primary.packageName)
        }
    val default = SuProfile.default(group.primary.packageName, group.uid)
    val profile by viewModel.profile.collectAsState()

    val groupDescriptions = HashMap<Int, String>(SuGroups.size)
    for (suGroup in SuGroups) groupDescriptions[suGroup.gid] = stringResource(suGroup.descRes)

    fun update(next: SuProfile) = viewModel.save(next)

    MiuixPage(
        title = stringResource(R.string.miuix_profile),
        onBack = onBack,
    ) {
        item(key = "header") { MiuixProfileHeader(group) }

        if (group.shared) {
            miuixGroup(group.apps, { it.packageName }, R.string.profile_section_shared) { member ->
                BasicComponent(
                    title = member.label,
                    summary = member.packageName,
                    startAction = { MiuixAppIcon(member.packageName, member.label, 32.dp) },
                )
            }
            item(key = "shared-hint") {
                Text(
                    text = stringResource(R.string.profile_shared_hint, group.uid),
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    style = MiuixTheme.textStyles.footnote1,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
            }
        }

        item(key = "access") {
            MiuixSection {
                SwitchPreference(
                    title = stringResource(R.string.profile_allow_su),
                    summary = stringResource(R.string.profile_allow_su_summary),
                    checked = profile.allowSu,
                    onCheckedChange = { update(profile.copy(allowSu = it)) },
                )
            }
        }

        if (profile.allowSu) {
            item(key = "identity") {
                MiuixSection(title = stringResource(R.string.profile_section_identity)) {
                    MiuixNumberRow(stringResource(R.string.profile_uid), profile.runAsUid) {
                        update(profile.copy(runAsUid = it))
                    }
                    MiuixNumberRow(stringResource(R.string.profile_gid), profile.runAsGid) {
                        update(profile.copy(runAsGid = it))
                    }
                    MiuixMultiSelectRow(
                        title = stringResource(R.string.profile_groups),
                        summary =
                            profile.groups
                                .mapNotNull { gid -> SuGroups.firstOrNull { it.gid == gid }?.name }
                                .sorted()
                                .joinToString(", "),
                        options = SuGroups,
                        selected = profile.groups.mapNotNull { gid -> SuGroups.firstOrNull { it.gid == gid } }.toSet(),
                        label = { it.name },
                        description = { "${it.gid} · ${groupDescriptions[it.gid].orEmpty()}" },
                    ) { picked -> update(profile.copy(groups = picked.map { it.gid }.toSet())) }
                    MiuixDropdown(
                        title = stringResource(R.string.profile_namespace),
                        items =
                            listOf(
                                stringResource(R.string.profile_namespace_inherit),
                                stringResource(R.string.profile_namespace_global),
                                stringResource(R.string.profile_namespace_individual),
                            ),
                        selectedIndex = profile.namespace.coerceIn(0, 2),
                        onSelectedIndexChange = { update(profile.copy(namespace = it)) },
                    )
                    MiuixTextRow(stringResource(R.string.profile_selinux), profile.context) {
                        update(profile.copy(context = it))
                    }
                }
            }

            item(key = "caps") {
                MiuixSection(title = stringResource(R.string.profile_capabilities)) {
                    MiuixCapabilitySelectRow(
                        title = stringResource(R.string.profile_capabilities_row),
                        summary =
                            if (profile.capabilities.isEmpty()) {
                                stringResource(R.string.profile_none)
                            } else {
                                profile.capabilities.sorted().joinToString(", ")
                            },
                        selected = profile.capabilities,
                    ) { picked -> update(profile.copy(capabilities = picked)) }
                }
            }
        }

        if (profile != default) {
            item(key = "reset") {
                MiuixSection {
                    ArrowPreference(
                        title = stringResource(R.string.profile_reset),
                        onClick = viewModel::reset,
                    )
                }
            }
        }
    }
}

@Composable
private fun MiuixProfileHeader(group: AppGroup) {
    val app = group.primary
    Card(
        modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
        insideMargin = PaddingValues(start = 12.dp, end = 16.dp, top = 10.dp, bottom = 10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            MiuixAppIcon(app.packageName, app.label, 64.dp)
            Column(Modifier.padding(start = 12.dp).weight(1f)) {
                Text(group.title, modifier = Modifier.basicMarquee(), fontWeight = FontWeight(550), maxLines = 1, softWrap = false)
                Text(
                    text = if (group.shared) stringResource(R.string.group_contains_apps, group.apps.size) else app.packageName,
                    modifier = Modifier.basicMarquee(),
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    softWrap = false,
                )
                Text(
                    text = if (group.shared) stringResource(R.string.group_shared_uid, group.uid) else "UID ${group.uid}",
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                )
            }
            if (group.userId != 0) MiuixChip("USER ${group.userId}")
        }
    }
}

@Composable
private fun <T> MiuixEditRow(
    title: String,
    summary: String,
    initial: T,
    onConfirm: (T) -> Unit,
    editor: @Composable (T, (T) -> Unit) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    ArrowPreference(title = title, summary = summary, onClick = { open = true })
    if (!open) return
    var draft by remember(initial) { mutableStateOf(initial) }
    MiuixConfirmDialog(
        visible = true,
        title = title,
        confirmText = stringResource(android.R.string.ok),
        onDismissRequest = { open = false },
        onConfirm = {
            onConfirm(draft)
            open = false
        },
    ) { editor(draft) { draft = it } }
}

@Composable
private fun MiuixNumberRow(
    title: String,
    value: Int,
    onChange: (Int) -> Unit,
) {
    MiuixTextRow(title, value.toString(), numeric = true) { onChange(it.toInt()) }
}

@Composable
private fun MiuixTextRow(
    title: String,
    value: String,
    numeric: Boolean = false,
    onChange: (String) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    ArrowPreference(title = title, summary = value, onClick = { open = true })
    if (!open) return
    val field = remember(value) { TextFieldState(value) }
    val draft = field.text.toString().trim()
    MiuixConfirmDialog(
        visible = true,
        title = title,
        message = if (numeric) null else stringResource(R.string.profile_selinux_hint),
        confirmText = stringResource(android.R.string.ok),
        confirmEnabled = if (numeric) (draft.toIntOrNull() ?: -1) >= 0 else isValidSelinuxContext(draft),
        onDismissRequest = { open = false },
        onConfirm = {
            onChange(draft)
            open = false
        },
    ) {
        TextField(
            state = field,
            lineLimits = TextFieldLineLimits.SingleLine,
            inputTransformation =
                if (numeric) {
                    InputTransformation { if (!asCharSequence().all(Char::isDigit)) revertAllChanges() }
                } else {
                    null
                },
            keyboardOptions = KeyboardOptions(keyboardType = if (numeric) KeyboardType.Number else KeyboardType.Ascii),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun <T> MiuixMultiSelectRow(
    title: String,
    summary: String,
    options: List<T>,
    selected: Set<T>,
    label: (T) -> String,
    description: (T) -> String,
    onConfirm: (Set<T>) -> Unit,
) {
    MiuixEditRow(title, summary, selected, onConfirm = onConfirm) { draft, edit ->
        options.forEach { option ->
            CheckboxPreference(
                title = label(option),
                summary = description(option),
                checked = option in draft,
                onCheckedChange = { edit(if (it) draft + option else draft - option) },
            )
        }
    }
}

@Composable
private fun MiuixCapabilitySelectRow(
    title: String,
    summary: String,
    selected: Set<String>,
    onConfirm: (Set<String>) -> Unit,
) {
    MiuixEditRow(title, summary, selected, onConfirm = onConfirm) { draft, edit ->
        var query by remember { mutableStateOf("") }
        MiuixSearch(query, stringResource(R.string.profile_capabilities_search)) { query = it }
        FlowRow(
            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            TextButton(text = stringResource(R.string.capabilities_default), onClick = { edit(SuProfile.DEFAULT_CAPABILITIES) })
            TextButton(text = stringResource(R.string.select_all), onClick = { edit(SuCapabilities.map { it.name }.toSet()) })
            TextButton(text = stringResource(R.string.clear_all), onClick = { edit(emptySet()) })
        }
        val descriptions = SuCapabilities.associate { it.name to stringResource(it.descRes) }
        val term = query.trim()
        val matches =
            SuCapabilities
                .filter { it.name.contains(term, true) || descriptions.getValue(it.name).contains(term, true) }
                .groupBy { it.categoryRes }
        if (matches.isEmpty()) MiuixEmptyState(stringResource(R.string.mochi_no_results))
        SuCapabilityCategories.forEach { category ->
            val capabilities = matches[category] ?: return@forEach
            Text(
                text = stringResource(category),
                style = MiuixTheme.textStyles.footnote1,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                modifier = Modifier.padding(start = 4.dp, top = 8.dp, bottom = 4.dp),
            )
            capabilities.forEach { cap ->
                CheckboxPreference(
                    title = cap.name.removePrefix("CAP_"),
                    summary = descriptions.getValue(cap.name),
                    checked = cap.name in draft,
                    onCheckedChange = { edit(if (it) draft + cap.name else draft - cap.name) },
                )
            }
        }
    }
}
