package me.aqnya.nekosu.ui.common

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import kotlinx.collections.immutable.persistentListOf
import me.aqnya.nekosu.R
import ui.feice.mochi.basic.MochiDialog
import ui.feice.mochi.basic.MochiDialogAction
import ui.feice.mochi.basic.MochiDialogActionRole

@Composable
internal fun InitBootInstallConfirmDialog(
    targetPartition: String,
    inactiveTarget: Boolean,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val message = stringResource(R.string.installer_direct_confirm_message, targetPartition)
    MochiDialog(
        visible = true,
        onDismissRequest = onDismiss,
        title = stringResource(R.string.installer_direct_confirm_title),
        message =
            if (inactiveTarget) {
                "$message\n\n${stringResource(R.string.installer_direct_inactive_note)}"
            } else {
                message
            },
        actions =
            persistentListOf(
                MochiDialogAction(
                    stringResource(android.R.string.cancel),
                    MochiDialogActionRole.Cancel,
                    onClick = onDismiss,
                ),
                MochiDialogAction(
                    stringResource(R.string.installer_direct_confirm),
                    MochiDialogActionRole.Primary,
                    onClick = onConfirm,
                ),
            ),
    )
}
