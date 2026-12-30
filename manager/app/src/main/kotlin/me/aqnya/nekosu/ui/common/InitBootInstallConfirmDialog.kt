package me.aqnya.nekosu.ui.common

import ui.feice.mochi.basic.MochiDialog
import ui.feice.mochi.basic.MochiDialogAction
import ui.feice.mochi.basic.MochiDialogActionRole
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import me.aqnya.nekosu.R

@Composable
internal fun InitBootInstallConfirmDialog(
    targetPartition: String,
    inactiveTarget: Boolean,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    MochiDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.installer_direct_confirm_title)) },
        text = {
            androidx.compose.foundation.layout.Column {
                Text(stringResource(R.string.installer_direct_confirm_message, targetPartition))
                if (inactiveTarget) {
                    Text(stringResource(R.string.installer_direct_inactive_note))
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(stringResource(R.string.installer_direct_confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(android.R.string.cancel))
            }
        },
    )
}
