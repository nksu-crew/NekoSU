package me.aqnya.nekosu.ui.mochi

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.ColorUtils
import me.aqnya.nekosu.data.AppIcons
import ui.feice.mochi.basic.Text
import ui.feice.mochi.icons.MochiIonicon
import ui.feice.mochi.shape.MochiRoundedRectangle
import ui.feice.mochi.theme.MochiTheme

object TileColors {
    val Gray = Color(0xFF8E8E93)
    val Blue = Color(0xFF0A84FF)
    val Green = Color(0xFF30B158)
    val Orange = Color(0xFFFF9500)
    val Red = Color(0xFFFF3B30)
    val Indigo = Color(0xFF5E5CE6)
    val Teal = Color(0xFF30B0C7)
}

class TileTone(
    val container: Color,
    val content: Color,
)

private fun mochiTileTone(
    category: Color,
    primary: Color,
    error: Color,
    dark: Boolean,
): TileTone {
    val base =
        FloatArray(3).also {
            ColorUtils.colorToHSL((if (category == TileColors.Red) error else primary).toArgb(), it)
        }
    val (shift, sat) =
        when (category) {
            TileColors.Blue -> 0f to 1f
            TileColors.Indigo -> 26f to 0.9f
            TileColors.Teal -> -26f to 0.9f
            TileColors.Green -> -48f to 0.8f
            TileColors.Orange -> 48f to 0.85f
            TileColors.Red -> 0f to 1f
            else -> 0f to 0.18f
        }
    val hue = ((base[0] + shift) % 360f + 360f) % 360f
    val s = (base[1].coerceIn(0.35f, 0.75f) * sat).coerceIn(0.06f, 0.7f)

    fun hsl(
        saturation: Float,
        light: Float,
    ) = Color(ColorUtils.HSLToColor(floatArrayOf(hue, saturation.coerceIn(0f, 1f), light)))
    return if (dark) {
        TileTone(container = hsl(s * 0.55f, 0.26f), content = hsl(s * 1.1f, 0.80f))
    } else {
        TileTone(container = hsl(s * 0.9f, 0.89f), content = hsl(s * 1.15f, 0.36f))
    }
}

@Composable
fun rememberTileTone(category: Color = TileColors.Blue): TileTone {
    val scheme = MochiTheme.colorScheme
    return remember(category, scheme.primary, scheme.error, scheme.isDark) {
        mochiTileTone(category, scheme.primary, scheme.error, scheme.isDark)
    }
}

private val MochiTileShape = MochiRoundedRectangle(9.5.dp)

@Composable
fun Tile(
    icon: String,
    color: Color = TileColors.Gray,
    enabled: Boolean = true,
) {
    val tone = rememberTileTone(color)
    Box(
        Modifier
            .size(28.dp)
            .background(if (enabled) tone.container else tone.container.copy(alpha = 0.4f), MochiTileShape),
        contentAlignment = Alignment.Center,
    ) {
        MochiIonicon(
            icon,
            tint = if (enabled) tone.content else tone.content.copy(alpha = 0.6f),
            size = 16.dp,
        )
    }
}

@Composable
fun AppIcon(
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
        Box(
            Modifier.size(size).testTag("app-icon-$packageName"),
            contentAlignment = Alignment.Center,
        ) {
            val bitmap = icon
            if (bitmap != null) {
                Image(
                    bitmap = bitmap,
                    contentDescription = null,
                    modifier =
                        Modifier
                            .size(size)
                            .clip(MochiRoundedRectangle(size * 0.26f)),
                )
            } else {
                AppIconBadge(label, accent, size)
            }
        }
    }
}

@Composable
fun AppIconBadge(
    label: String,
    accent: Color,
    size: Dp = 36.dp,
) {
    val shape = MochiRoundedRectangle(size * 0.26f)
    Box(
        Modifier
            .size(size)
            .clip(shape)
            .background(accent),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label.take(1),
            color = Color.White,
            style = MochiTheme.textStyles.body.copy(fontSize = (size.value * 0.42f).sp, fontWeight = FontWeight.SemiBold),
        )
    }
}

fun shortKernelVersion(full: String): String =
    Regex("""^\d+\.\d+(\.\d+)?(-android\d+-\d+)?""").find(full)?.value?.takeIf { it.isNotEmpty() } ?: full
