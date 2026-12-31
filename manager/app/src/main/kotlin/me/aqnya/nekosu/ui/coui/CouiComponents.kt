package me.aqnya.nekosu.ui.coui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.suqi8.coui.kmp.basic.BasicComponent
import io.github.suqi8.coui.kmp.basic.Card
import io.github.suqi8.coui.kmp.basic.CardListGroup
import io.github.suqi8.coui.kmp.basic.CardListGroupScope
import io.github.suqi8.coui.kmp.basic.Icon
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.layout.DialogButtonBar
import io.github.suqi8.coui.kmp.layout.DialogButtonBarAction
import io.github.suqi8.coui.kmp.overlay.OverlayDialog
import io.github.suqi8.coui.kmp.overlay.OverlayLoadingDialog
import io.github.suqi8.coui.kmp.preference.ArrowPreference
import io.github.suqi8.coui.kmp.preference.OverlayDropdownPreference
import io.github.suqi8.coui.kmp.preference.PreferenceCategory
import io.github.suqi8.coui.kmp.preference.SwitchPreference
import io.github.suqi8.coui.kmp.theme.COUITheme
import me.aqnya.nekosu.ui.mochi.AppIcons

@Composable
fun CouiTile(
    icon: ImageVector,
    modifier: Modifier = Modifier,
    tint: Color = COUITheme.colorScheme.primary,
) {
    Box(
        modifier
            .size(30.dp)
            .clip(RoundedCornerShape(8.dp))
            .then(Modifier.background(tint.copy(alpha = 0.12f))),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(20.dp),
        )
    }
}

@Composable
fun CouiSection(
    header: String? = null,
    footer: String? = null,
    content: CardListGroupScope.() -> Unit,
) {
    val colors = COUITheme.colorScheme
    if (header != null) PreferenceCategory(header)
    Card(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 16.dp),
    ) {
        CardListGroup(content = content)
    }
    if (footer != null) {
        Text(
            text = footer,
            style = COUITheme.textStyles.bodyS,
            color = colors.labelSecondary,
            modifier = Modifier.padding(horizontal = 32.dp).padding(bottom = 16.dp),
        )
    }
}

@Composable
fun CouiSwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    summary: String? = null,
    icon: ImageVector? = null,
    enabled: Boolean = true,
) {
    SwitchPreference(
        checked = checked,
        onCheckedChange = onCheckedChange,
        title = title,
        summary = summary,
        startAction = icon?.let { { CouiTile(it) } },
        enabled = enabled,
    )
}

@Composable
fun CouiArrowRow(
    title: String,
    onClick: () -> Unit,
    summary: String? = null,
    icon: ImageVector? = null,
    value: String? = null,
    enabled: Boolean = true,
) {
    ArrowPreference(
        title = title,
        summary = summary,
        startAction = icon?.let { { CouiTile(it) } },
        endActions =
            if (value != null) {
                {
                    Text(
                        value,
                        style = COUITheme.textStyles.bodyS,
                        color = COUITheme.colorScheme.labelSecondary,
                    )
                }
            } else {
                {}
            },
        onClick = onClick,
        enabled = enabled,
    )
}

@Composable
fun CouiActionRow(
    title: String,
    onClick: () -> Unit,
    summary: String? = null,
    icon: ImageVector? = null,
    value: String? = null,
    enabled: Boolean = true,
) {
    BasicComponent(
        title = title,
        summary = summary,
        startAction = icon?.let { { CouiTile(it) } },
        endActions =
            if (value != null) {
                {
                    Text(
                        value,
                        style = COUITheme.textStyles.bodyS,
                        color = COUITheme.colorScheme.labelSecondary,
                    )
                }
            } else {
                null
            },
        onClick = onClick,
        enabled = enabled,
    )
}

@Composable
fun CouiPickerRow(
    title: String,
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    summary: String? = null,
    icon: ImageVector? = null,
    enabled: Boolean = true,
) {
    OverlayDropdownPreference(
        items = options,
        selectedIndex = selectedIndex.coerceAtLeast(0),
        title = title,
        summary = summary,
        startAction = icon?.let { { CouiTile(it) } },
        onSelectedIndexChange = onSelect,
        enabled = enabled,
    )
}

@Composable
fun CouiConfirmDialog(
    show: Boolean,
    title: String,
    message: String,
    confirmText: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    destructive: Boolean = false,
) {
    OverlayDialog(
        show = show,
        title = title,
        summary = message,
        onDismissRequest = onDismiss,
    ) {
        val confirm =
            DialogButtonBarAction(
                text = confirmText,
                recommended = !destructive,
                onClick = onConfirm,
            )
        if (destructive) {
            DialogButtonBar(
                negative = DialogButtonBarAction(stringResource(android.R.string.cancel), onClick = onDismiss),
                positive = null,
                neutral = confirm,
            )
        } else {
            DialogButtonBar(
                negative = DialogButtonBarAction(stringResource(android.R.string.cancel), onClick = onDismiss),
                positive = confirm,
            )
        }
    }
}

@Composable
fun CouiNoticeDialog(
    show: Boolean,
    title: String,
    message: String,
    onDismiss: () -> Unit,
) {
    OverlayDialog(
        show = show,
        title = title,
        summary = message,
        onDismissRequest = onDismiss,
    ) {
        DialogButtonBar(
            negative = null,
            positive =
                DialogButtonBarAction(
                    text = stringResource(android.R.string.ok),
                    recommended = true,
                    onClick = onDismiss,
                ),
        )
    }
}

@Composable
fun CouiProgressDialog(
    show: Boolean,
    title: String,
    message: String,
) {
    OverlayLoadingDialog(
        show = show,
        title = title,
        text = message,
        onDismissRequest = {},
    )
}

@Composable
fun CouiEmptyState(
    text: String,
    modifier: Modifier = Modifier,
) {
    Box(modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
        Text(text, style = COUITheme.textStyles.bodyM, color = COUITheme.colorScheme.labelSecondary)
    }
}

@Composable
fun CouiSectionSpinner() {
    CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
}

@Composable
fun CouiAppIcon(
    packageName: String,
    label: String,
    accent: Color,
    size: Dp = 36.dp,
) {
    key(packageName) {
        val context = LocalContext.current
        val icon by produceState<ImageBitmap?>(AppIcons.cached(packageName), packageName) {
            value = AppIcons.cached(packageName)
            if (value == null) value = AppIcons.load(context, packageName)
        }
        val shape = RoundedCornerShape(size * 0.26f)
        Box(
            Modifier.size(size).testTag("app-icon-$packageName"),
            contentAlignment = Alignment.Center,
        ) {
            val bitmap = icon
            if (bitmap != null) {
                Image(
                    bitmap = bitmap,
                    contentDescription = null,
                    modifier = Modifier.size(size).clip(shape),
                )
            } else {
                Box(
                    Modifier.size(size).clip(shape).background(accent),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = label.take(1),
                        color = Color.White,
                        style =
                            COUITheme.textStyles.bodyM.copy(
                                fontSize = (size.value * 0.42f).sp,
                                fontWeight = FontWeight.SemiBold,
                            ),
                    )
                }
            }
        }
    }
}
