package me.aqnya.nekosu.ui.miuix

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import me.aqnya.nekosu.R
import me.aqnya.nekosu.data.AppGroup
import me.aqnya.nekosu.data.SuCapabilities
import me.aqnya.nekosu.data.SuCapabilityCategories
import me.aqnya.nekosu.data.SuGroups
import me.aqnya.nekosu.data.SuProfile
import me.aqnya.nekosu.data.SuProfileStore
import me.aqnya.nekosu.data.isValidSelinuxContext
import me.aqnya.nekosu.ui.common.rememberHideKeyboard
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.CheckboxPreference
import top.yukonga.miuix.kmp.glass.GlassDropdownPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
fun MiuixAppProfileScreen(
    group: AppGroup,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val store by SuProfileStore.profiles.collectAsState()
    val default = SuProfile.default(group.primary.packageName, group.uid)
    val profile = store[group.uid] ?: default
    val backdrop = LocalMiuixBackdrop.current

    val groupDescriptions = HashMap<Int, String>(SuGroups.size)
    for (suGroup in SuGroups) groupDescriptions[suGroup.gid] = stringResource(suGroup.descRes)

    fun update(next: SuProfile) = SuProfileStore.save(next)

    MiuixPage(
        title = group.title,
        subtitle = if (group.shared) stringResource(R.string.group_shared_uid, group.uid) else group.primary.packageName,
        onBack = onBack,
    ) {
        item(key = "header") { MiuixProfileHeader(group) }

        if (group.shared) {
            item(key = "shared") {
                MiuixSection(title = stringResource(R.string.profile_section_shared)) {
                    group.apps.forEach { member ->
                        ArrowPreference(
                            title = member.label,
                            summary = member.packageName,
                            startAction = { MiuixAppIcon(member.packageName, member.label, 28.dp) },
                        )
                    }
                }
            }
            item(key = "shared-hint") {
                Text(
                    text = stringResource(R.string.profile_shared_hint, group.uid),
                    modifier = Modifier.padding(horizontal = 4.dp),
                    style = MiuixTheme.textStyles.footnote1,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
            }
        }

        item(key = "access") {
            MiuixSection(title = stringResource(R.string.profile_section_access)) {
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
                    GlassDropdownPreference(
                        title = stringResource(R.string.profile_namespace),
                        backdrop = backdrop,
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
                        onClick = { update(default.copy(allowSu = true)) },
                    )
                }
            }
        }
    }
}

@Composable
private fun MiuixProfileHeader(group: AppGroup) {
    val app = group.primary
    Column(
        modifier = Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        MiuixAppIcon(app.packageName, app.label, 64.dp)
        Text(
            text = group.title,
            style = MiuixTheme.textStyles.title2,
            color = MiuixTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
        )
        val meta =
            buildList {
                add("UID ${group.uid}")
                if (group.userId != 0) add("USER ${group.userId}")
                if (group.shared) add(stringResource(R.string.group_contains_apps, group.apps.size))
            }.joinToString(" · ")
        Text(
            text = meta,
            style = MiuixTheme.textStyles.footnote1,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun MiuixNumberRow(
    title: String,
    value: Int,
    onChange: (Int) -> Unit,
) {
    var editing by remember { mutableStateOf(false) }
    var draft by remember(value) { mutableStateOf(value.toString()) }
    val parsed = draft.toIntOrNull()
    ArrowPreference(title = title, summary = value.toString(), onClick = { editing = true })
    if (editing) {
        OverlayDialog(
            show = true,
            title = title,
            onDismissRequest = {
                editing = false
                draft = value.toString()
            },
        ) {
            TextField(
                value = draft,
                onValueChange = { draft = it.filter(Char::isDigit) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth(),
            )
            Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                TextButton(
                    text = stringResource(android.R.string.cancel),
                    onClick = {
                        editing = false
                        draft = value.toString()
                    },
                    modifier = Modifier.weight(1f),
                )
                TextButton(
                    text = stringResource(android.R.string.ok),
                    onClick = {
                        parsed?.let(onChange)
                        editing = false
                    },
                    enabled = parsed != null && parsed >= 0,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun MiuixTextRow(
    title: String,
    value: String,
    onChange: (String) -> Unit,
) {
    var editing by remember { mutableStateOf(false) }
    var draft by remember(value) { mutableStateOf(value) }
    val valid = remember(draft) { isValidSelinuxContext(draft) }
    ArrowPreference(title = title, summary = value, onClick = { editing = true })
    if (editing) {
        OverlayDialog(
            show = true,
            title = title,
            summary = stringResource(R.string.profile_selinux_hint),
            onDismissRequest = {
                editing = false
                draft = value
            },
        ) {
            TextField(
                value = draft,
                onValueChange = { draft = it.trim() },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii),
                modifier = Modifier.fillMaxWidth(),
            )
            Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                TextButton(
                    text = stringResource(android.R.string.cancel),
                    onClick = {
                        editing = false
                        draft = value
                    },
                    modifier = Modifier.weight(1f),
                )
                TextButton(
                    text = stringResource(android.R.string.ok),
                    onClick = {
                        onChange(draft)
                        editing = false
                    },
                    enabled = valid,
                    modifier = Modifier.weight(1f),
                )
            }
        }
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
    var open by remember { mutableStateOf(false) }
    var draft by remember(selected) { mutableStateOf(selected) }
    ArrowPreference(title = title, summary = summary, onClick = { open = true })
    if (open) {
        OverlayDialog(
            show = true,
            title = title,
            onDismissRequest = {
                open = false
                draft = selected
            },
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                options.forEach { option ->
                    val on = option in draft
                    CheckboxPreference(
                        title = label(option),
                        summary = description(option),
                        checked = on,
                        onCheckedChange = { draft = if (on) draft - option else draft + option },
                    )
                }
            }
            Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                TextButton(
                    text = stringResource(android.R.string.cancel),
                    onClick = {
                        open = false
                        draft = selected
                    },
                    modifier = Modifier.weight(1f),
                )
                TextButton(
                    text = stringResource(android.R.string.ok),
                    onClick = {
                        onConfirm(draft)
                        open = false
                    },
                    modifier = Modifier.weight(1f),
                )
            }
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
    var open by remember { mutableStateOf(false) }
    var draft by remember(selected) { mutableStateOf(selected) }
    var query by remember { mutableStateOf("") }
    val hideKeyboard = rememberHideKeyboard()
    val capabilityDescriptions = HashMap<String, String>(SuCapabilities.size)
    for (capability in SuCapabilities) {
        capabilityDescriptions[capability.name] = stringResource(capability.descRes)
    }
    ArrowPreference(title = title, summary = summary, onClick = { open = true })
    if (open) {
        OverlayDialog(
            show = true,
            title = title,
            onDismissRequest = {
                open = false
                draft = selected
                query = ""
            },
        ) {
            TextField(
                value = query,
                onValueChange = { query = it },
                label = stringResource(R.string.profile_capabilities_search),
                useLabelAsPlaceholder = true,
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { hideKeyboard() }),
                modifier = Modifier.fillMaxWidth(),
            )
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(text = stringResource(R.string.capabilities_default), onClick = { draft = SuProfile.DEFAULT_CAPABILITIES })
                TextButton(text = stringResource(R.string.select_all), onClick = { draft = SuCapabilities.map { it.name }.toSet() })
                TextButton(text = stringResource(R.string.clear_all), onClick = { draft = emptySet() })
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
                    text = stringResource(R.string.mochi_no_results),
                    style = MiuixTheme.textStyles.footnote1,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp),
                    textAlign = TextAlign.Center,
                )
            }
            SuCapabilityCategories.forEach { categoryRes ->
                val group = matches.filter { it.categoryRes == categoryRes }
                if (group.isEmpty()) return@forEach
                Text(
                    text = stringResource(categoryRes),
                    style = MiuixTheme.textStyles.footnote1,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    modifier = Modifier.padding(start = 4.dp, top = 8.dp, bottom = 4.dp),
                )
                group.forEach { cap ->
                    val on = cap.name in draft
                    CheckboxPreference(
                        title = cap.name.removePrefix("CAP_"),
                        summary = capabilityDescriptions[cap.name].orEmpty(),
                        checked = on,
                        onCheckedChange = { draft = if (on) draft - cap.name else draft + cap.name },
                    )
                }
            }
            Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                TextButton(
                    text = stringResource(android.R.string.cancel),
                    onClick = {
                        open = false
                        draft = selected
                        query = ""
                    },
                    modifier = Modifier.weight(1f),
                )
                TextButton(
                    text = stringResource(android.R.string.ok),
                    onClick = {
                        onConfirm(draft)
                        open = false
                        query = ""
                    },
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}
