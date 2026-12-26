package me.aqnya.nekosu.ui.miuix

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import me.aqnya.nekosu.ui.mochi.AppIcons
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
fun MiuixAppIcon(
    packageName: String,
    label: String,
    size: Dp = 36.dp,
) {
    key(packageName) {
        val context = LocalContext.current
        val icon by produceState<ImageBitmap?>(AppIcons.cached(packageName), packageName) {
            value = AppIcons.cached(packageName)
            if (value == null) value = AppIcons.load(context, packageName)
        }
        val shape = RoundedCornerShape(size * 0.26f)
        Box(Modifier.size(size), contentAlignment = Alignment.Center) {
            val bitmap = icon
            if (bitmap != null) {
                Image(
                    bitmap = bitmap,
                    contentDescription = null,
                    modifier = Modifier.size(size).clip(shape),
                )
            } else {
                Box(
                    modifier = Modifier.size(size).clip(shape).background(MiuixTheme.colorScheme.primary),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = label.take(1),
                        color = MiuixTheme.colorScheme.onPrimary,
                        fontSize = (size.value * 0.42f).sp,
                    )
                }
            }
        }
    }
}
