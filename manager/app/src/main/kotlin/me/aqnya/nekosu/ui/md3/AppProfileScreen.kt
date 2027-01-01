package me.aqnya.nekosu.ui.md3

import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.twotone.*
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import me.aqnya.nekosu.R
import me.aqnya.nekosu.data.AppGroup
import me.aqnya.nekosu.data.SuCapabilities
import me.aqnya.nekosu.data.SuCapabilityCategories
import me.aqnya.nekosu.data.SuGroups
import me.aqnya.nekosu.data.SuProfile
import me.aqnya.nekosu.data.isValidSelinuxContext
import me.aqnya.nekosu.ui.common.rememberHideKeyboard
import me.aqnya.nekosu.ui.viewmodel.AppProfileViewModel
import me.aqnya.nekosu.ui.viewmodel.appViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun Md3AppProfileScreen(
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
    var showCapabilities by remember { mutableStateOf(false) }

    val groupDescriptions = HashMap<Int, String>(SuGroups.size)
    for (suGroup in SuGroups) groupDescriptions[suGroup.gid] = stringResource(suGroup.descRes)

    fun update(next: SuProfile) = viewModel.save(next)

    val cs = MaterialTheme.colorScheme
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()

    Scaffold(
        modifier = modifier.fillMaxSize().nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            group.title,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            if (group.shared) {
                                stringResource(R.string.group_shared_uid, group.uid)
                            } else {
                                group.primary.packageName
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                },
                navigationIcon = { Md3BackButton(onClick = onBack) },
                scrollBehavior = scrollBehavior,
                colors =
                    TopAppBarDefaults.topAppBarColors(
                        containerColor = cs.surfaceContainer,
                        scrolledContainerColor = cs.surfaceContainer,
                    ),
            )
        },
        containerColor = cs.surfaceContainer,
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding =
                PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    top = innerPadding.calculateTopPadding() + 8.dp,
                    bottom = innerPadding.calculateBottomPadding() + 28.dp,
                ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "header") {
                Md3ProfileHeader(group)
            }

            if (group.shared) {
                item(key = "shared") {
                    Md3SectionHeader(stringResource(R.string.profile_section_shared))
                    Md3GroupColumn {
                        group.apps.forEachIndexed { index, member ->
                            Md3GroupItem(index = index, count = group.apps.size) {
                                Md3PreferenceRow(
                                    title = member.label,
                                    subtitle = member.packageName,
                                    leading = { Md3AppIcon(member.packageName, member.label, cs.primary, size = 32.dp) },
                                )
                            }
                        }
                    }
                    Md3SectionFooter(stringResource(R.string.profile_shared_hint, group.uid))
                }
            }

            item(key = "access") {
                Md3SectionHeader(stringResource(R.string.profile_section_access))
                Md3GroupColumn {
                    Md3GroupItem(index = 0, count = 1) {
                        Md3PreferenceRow(
                            title = stringResource(R.string.profile_allow_su),
                            subtitle = stringResource(R.string.profile_allow_su_summary),
                            trailing = {
                                Switch(
                                    checked = profile.allowSu,
                                    onCheckedChange = { update(profile.copy(allowSu = it)) },
                                )
                            },
                            onClick = { update(profile.copy(allowSu = !profile.allowSu)) },
                        )
                    }
                }
            }

            if (profile.allowSu) {
                item(key = "identity") {
                    Md3SectionHeader(stringResource(R.string.profile_section_identity))
                    Md3GroupColumn {
                        Md3GroupItem(index = 0, count = 5) {
                            Md3NumberRow(stringResource(R.string.profile_uid), profile.runAsUid) {
                                update(profile.copy(runAsUid = it))
                            }
                        }
                        Md3GroupItem(index = 1, count = 5) {
                            Md3NumberRow(stringResource(R.string.profile_gid), profile.runAsGid) {
                                update(profile.copy(runAsGid = it))
                            }
                        }
                        Md3GroupItem(index = 2, count = 5) {
                            var open by remember { mutableStateOf(false) }
                            val summary =
                                profile.groups
                                    .mapNotNull { gid -> SuGroups.firstOrNull { it.gid == gid }?.name }
                                    .sorted()
                                    .joinToString(", ")
                            Md3PreferenceRow(
                                title = stringResource(R.string.profile_groups),
                                subtitle = summary.ifBlank { stringResource(R.string.profile_none) },
                                chevron = true,
                                onClick = { open = true },
                            )
                            if (open) {
                                Md3MultiSelectDialog(
                                    title = stringResource(R.string.profile_groups),
                                    options = SuGroups,
                                    selected = profile.groups.mapNotNull { gid -> SuGroups.firstOrNull { it.gid == gid } }.toSet(),
                                    label = { it.name },
                                    description = { "${it.gid} · ${groupDescriptions[it.gid].orEmpty()}" },
                                    onConfirm = { picked -> update(profile.copy(groups = picked.map { it.gid }.toSet())) },
                                    onDismiss = { open = false },
                                )
                            }
                        }
                        Md3GroupItem(index = 3, count = 5) {
                            var open by remember { mutableStateOf(false) }
                            val nsOptions =
                                listOf(
                                    stringResource(R.string.profile_namespace_inherit),
                                    stringResource(R.string.profile_namespace_global),
                                    stringResource(R.string.profile_namespace_individual),
                                )
                            val currentIdx = profile.namespace.coerceIn(0, 2)
                            Md3PreferenceRow(
                                title = stringResource(R.string.profile_namespace),
                                value = nsOptions[currentIdx],
                                chevron = true,
                                onClick = { open = true },
                            )
                            if (open) {
                                Md3PickerDialog(
                                    title = stringResource(R.string.profile_namespace),
                                    options = nsOptions,
                                    selectedIndex = currentIdx,
                                    onSelect = { update(profile.copy(namespace = it)) },
                                    onDismiss = { open = false },
                                )
                            }
                        }
                        Md3GroupItem(index = 4, count = 5) {
                            Md3SelinuxRow(stringResource(R.string.profile_selinux), profile.context) {
                                update(profile.copy(context = it))
                            }
                        }
                    }
                }

                item(key = "caps") {
                    Md3SectionHeader(stringResource(R.string.profile_capabilities))
                    Md3GroupColumn {
                        Md3GroupItem(index = 0, count = 1) {
                            Md3PreferenceRow(
                                title = stringResource(R.string.profile_capabilities_row),
                                subtitle =
                                    if (profile.capabilities.isEmpty()) {
                                        stringResource(R.string.profile_none)
                                    } else {
                                        profile.capabilities.sorted().joinToString(", ")
                                    },
                                chevron = true,
                                onClick = { showCapabilities = true },
                            )
                        }
                    }
                }
            }

            if (profile != default) {
                item(key = "reset") {
                    Md3GroupColumn {
                        Md3GroupItem(index = 0, count = 1) {
                            Md3PreferenceRow(
                                title = stringResource(R.string.profile_reset),
                                leading = {
                                    Icon(
                                        imageVector = Icons.TwoTone.Refresh,
                                        contentDescription = null,
                                        tint = cs.onSurfaceVariant,
                                        modifier = Modifier.size(24.dp),
                                    )
                                },
                                destructive = true,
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

    if (showCapabilities) {
        Md3CapabilitiesBottomSheet(
            selected = profile.capabilities,
            onConfirm = { picked -> update(profile.copy(capabilities = picked)) },
            onDismiss = { showCapabilities = false },
        )
    }
}

@Composable
private fun Md3ProfileHeader(group: AppGroup) {
    val cs = MaterialTheme.colorScheme
    val app = group.primary
    Column(
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Md3AppIcon(app.packageName, app.label, cs.primary, size = 72.dp)
        Text(
            text = group.title,
            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
            color = cs.onSurface,
            textAlign = TextAlign.Center,
        )
        val meta =
            buildList {
                add("UID ${group.uid}")
                if (group.userId != 0) add("USER ${group.userId}")
                if (group.shared) add(stringResource(R.string.group_contains_apps, group.apps.size))
            }.joinToString(" · ")
        Md3StatusChip(
            label = meta,
            containerColor = cs.surfaceContainerHigh,
            contentColor = cs.onSurfaceVariant,
        )
    }
}

@Composable
private fun Md3NumberRow(
    title: String,
    value: Int,
    onChange: (Int) -> Unit,
) {
    var editing by remember { mutableStateOf(false) }
    var draft by remember(value) { mutableStateOf(value.toString()) }
    val parsed = draft.toIntOrNull()
    Md3PreferenceRow(
        title = title,
        value = value.toString(),
        chevron = true,
        onClick = { editing = true },
    )
    if (editing) {
        AlertDialog(
            onDismissRequest = {
                editing = false
                draft = value.toString()
            },
            title = { Text(title) },
            text = {
                OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it.filter(Char::isDigit) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            dismissButton = {
                TextButton(onClick = {
                    editing = false
                    draft = value.toString()
                }) {
                    Text(stringResource(android.R.string.cancel))
                }
            },
            confirmButton = {
                TextButton(
                    enabled = parsed != null && parsed >= 0,
                    onClick = {
                        parsed?.let(onChange)
                        editing = false
                    },
                ) {
                    Text(stringResource(android.R.string.ok))
                }
            },
        )
    }
}

@Composable
private fun Md3SelinuxRow(
    title: String,
    value: String,
    onChange: (String) -> Unit,
) {
    var editing by remember { mutableStateOf(false) }
    var draft by remember(value) { mutableStateOf(value) }
    val valid = remember(draft) { isValidSelinuxContext(draft) }
    Md3PreferenceRow(
        title = title,
        value = value,
        chevron = true,
        onClick = { editing = true },
    )
    if (editing) {
        AlertDialog(
            onDismissRequest = {
                editing = false
                draft = value
            },
            title = { Text(title) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        stringResource(R.string.profile_selinux_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedTextField(
                        value = draft,
                        onValueChange = { draft = it.trim() },
                        singleLine = true,
                        isError = !valid,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    editing = false
                    draft = value
                }) {
                    Text(stringResource(android.R.string.cancel))
                }
            },
            confirmButton = {
                TextButton(
                    enabled = valid,
                    onClick = {
                        onChange(draft)
                        editing = false
                    },
                ) {
                    Text(stringResource(android.R.string.ok))
                }
            },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Md3CapabilitiesBottomSheet(
    selected: Set<String>,
    onConfirm: (Set<String>) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberBottomSheetState(initialValue = SheetValue.Hidden)
    var draft by remember(selected) { mutableStateOf(selected) }
    var query by remember { mutableStateOf("") }
    val hideKeyboard = rememberHideKeyboard()
    val capabilityDescriptions = HashMap<String, String>(SuCapabilities.size)
    for (capability in SuCapabilities) {
        capabilityDescriptions[capability.name] = stringResource(capability.descRes)
    }
    val cs = MaterialTheme.colorScheme

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = stringResource(R.string.profile_capabilities_row),
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = cs.onSurface,
                )
                FilledTonalIconButton(
                    onClick = {
                        onConfirm(draft)
                        onDismiss()
                    },
                ) {
                    Icon(
                        imageVector = Icons.TwoTone.Check,
                        contentDescription = stringResource(R.string.profile_capabilities_confirm),
                    )
                }
            }
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text(stringResource(R.string.profile_capabilities_search)) },
                singleLine = true,
                shape = RoundedCornerShape(24.dp),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { hideKeyboard() }),
                modifier = Modifier.fillMaxWidth(),
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilledTonalButton(onClick = { draft = SuProfile.DEFAULT_CAPABILITIES }) {
                    Text(stringResource(R.string.capabilities_default), style = MaterialTheme.typography.labelMedium)
                }
                FilledTonalButton(onClick = { draft = SuCapabilities.map { it.name }.toSet() }) {
                    Text(stringResource(R.string.select_all), style = MaterialTheme.typography.labelMedium)
                }
                FilledTonalButton(onClick = { draft = emptySet() }) {
                    Text(stringResource(R.string.clear_all), style = MaterialTheme.typography.labelMedium)
                }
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

            LazyColumn(
                modifier = Modifier.fillMaxWidth().weight(1f, fill = false),
                contentPadding = PaddingValues(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                if (matches.isEmpty()) {
                    item(key = "empty") {
                        Md3EmptyState(
                            title = stringResource(R.string.mochi_no_results),
                            icon = Icons.TwoTone.Search,
                        )
                    }
                } else {
                    SuCapabilityCategories.forEach { categoryRes ->
                        val group = matches.filter { it.categoryRes == categoryRes }
                        if (group.isEmpty()) return@forEach
                        item(key = "cat-$categoryRes") {
                            Md3SectionHeader(stringResource(categoryRes))
                        }
                        item(key = "group-$categoryRes") {
                            Md3GroupColumn {
                                group.forEachIndexed { idx, cap ->
                                    val on = cap.name in draft
                                    Md3GroupItem(
                                        index = idx,
                                        count = group.size,
                                        onClick = { draft = if (on) draft - cap.name else draft + cap.name },
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Checkbox(checked = on, onCheckedChange = null)
                                            Spacer(Modifier.width(10.dp))
                                            Column(Modifier.weight(1f)) {
                                                Text(
                                                    text = cap.name.removePrefix("CAP_"),
                                                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                                    color = cs.onSurface,
                                                )
                                                Text(
                                                    text = capabilityDescriptions[cap.name].orEmpty(),
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = cs.onSurfaceVariant,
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
            Spacer(Modifier.height(8.dp))
        }
    }
}
