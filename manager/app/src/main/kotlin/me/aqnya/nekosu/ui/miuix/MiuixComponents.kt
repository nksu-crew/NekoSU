package me.aqnya.nekosu.ui.miuix

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import me.aqnya.nekosu.R
import me.aqnya.nekosu.ui.common.rememberHideKeyboard
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.InfiniteProgressIndicator
import top.yukonga.miuix.kmp.basic.InputField
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.PullToRefresh
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.ScrollBehavior
import top.yukonga.miuix.kmp.basic.SearchClearButton
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.blur.LayerBackdrop
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.glass.GlassDialog
import top.yukonga.miuix.kmp.glass.GlassSearchOverlay
import top.yukonga.miuix.kmp.glass.GlassSearchOverlayDefaults
import top.yukonga.miuix.kmp.glass.GlassTopAppBar
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Back
import top.yukonga.miuix.kmp.icon.symbol.Search
import top.yukonga.miuix.kmp.material.isRuntimeShaderSupported
import top.yukonga.miuix.kmp.overlay.OverlayDialog
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.overScrollVertical
import top.yukonga.miuix.kmp.utils.scrollEndHaptic

internal val LocalMiuixGlassEnabled = compositionLocalOf { false }
internal val LocalMiuixBackdrop = compositionLocalOf<LayerBackdrop?> { null }
internal val LocalMiuixBottomPadding = compositionLocalOf { 0.dp }

internal fun miuixGlassSupported(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && isRuntimeShaderSupported()

@Composable
internal fun MiuixPage(
    title: String,
    subtitle: String = "",
    expandable: Boolean = true,
    onBack: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    navigationIcon: @Composable () -> Unit = {},
    searchLabel: String? = null,
    searchExpanded: MutableState<Boolean> = rememberSaveable { mutableStateOf(false) },
    floatingActionButton: (@Composable () -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
    bottomBar: @Composable () -> Unit = { Spacer(Modifier.height(LocalMiuixBottomPadding.current)) },
    refreshing: Boolean = false,
    onRefresh: (() -> Unit)? = null,
    content: LazyListScope.(query: String?) -> Unit,
) {
    val behavior = MiuixScrollBehavior()
    val list = rememberLazyListState()
    val backdrop = LocalMiuixBackdrop.current
    var searching by searchExpanded
    Scaffold(
        modifier = modifier,
        bottomBar = bottomBar,
        floatingActionButton = { floatingActionButton?.invoke() },
        topBar = {
            val scrolled by remember(list) { derivedStateOf { list.canScrollBackward } }
            GlassTopAppBar(
                title = title,
                subtitle = subtitle,
                expandable = expandable,
                navigationIcon = {
                    if (onBack != null) {
                        MiuixBarButton(MiuixIcons.Symbol.Back.toImageVector(), stringResource(R.string.miuix_back), onClick = onBack)
                    } else {
                        navigationIcon()
                    }
                },
                actions = {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (searchLabel != null) {
                            MiuixBarButton(MiuixIcons.Symbol.Search.toImageVector(), searchLabel) { searching = true }
                        }
                        actions()
                    }
                },
                scrollBehavior = behavior,
                backdrop = backdrop,
                progressiveBlur = true,
                isContentScrolled = scrolled,
                backgroundAlpha = { if (scrolled) 1f else 0f },
            )
        },
    ) { padding ->
        val direction = LocalLayoutDirection.current
        val body: @Composable () -> Unit = {
            LazyColumn(
                state = list,
                modifier =
                    Modifier
                        .widthIn(max = 760.dp)
                        .fillMaxSize()
                        .scrollEndHaptic()
                        .then(if (onRefresh == null) Modifier.pageScroll(behavior) else Modifier),
                contentPadding =
                    PaddingValues(
                        start = padding.calculateStartPadding(direction) + 12.dp,
                        top = padding.calculateTopPadding(),
                        end = padding.calculateEndPadding(direction) + 12.dp,
                        bottom = padding.calculateBottomPadding() + if (floatingActionButton == null) 12.dp else 88.dp,
                    ),
                overscrollEffect = null,
                content = { content(null) },
            )
        }
        Box(
            modifier = Modifier.fillMaxSize().then(if (backdrop != null) Modifier.layerBackdrop(backdrop) else Modifier),
            contentAlignment = Alignment.TopCenter,
        ) {
            if (onRefresh == null) {
                body()
            } else {
                PullToRefresh(
                    isRefreshing = refreshing,
                    onRefresh = onRefresh,
                    contentPadding = padding,
                    topAppBarScrollBehavior = behavior,
                    refreshTexts =
                        listOf(
                            stringResource(R.string.miuix_pull),
                            stringResource(R.string.miuix_release),
                            stringResource(R.string.miuix_refreshing),
                        ),
                    content = body,
                )
            }
        }
    }
    if (searchLabel != null) {
        val results = rememberLazyListState()
        GlassSearchOverlay(
            expanded = searching,
            label = searchLabel,
            onDismissRequest = { searching = false },
            blurEnabled = backdrop != null,
            scrollOffset = {
                if (results.firstVisibleItemIndex > 0) Float.MAX_VALUE else results.firstVisibleItemScrollOffset.toFloat()
            },
        ) { query ->
            LaunchedEffect(query) { results.scrollToItem(0) }
            val bars = WindowInsets.systemBars.asPaddingValues()
            val direction = LocalLayoutDirection.current
            LazyColumn(
                state = results,
                modifier =
                    Modifier
                        .align(Alignment.CenterHorizontally)
                        .widthIn(max = 760.dp)
                        .fillMaxSize()
                        .scrollEndHaptic(),
                contentPadding =
                    PaddingValues(
                        start = bars.calculateStartPadding(direction) + 12.dp,
                        top =
                            bars.calculateTopPadding() + GlassSearchOverlayDefaults.BarHeight +
                                GlassSearchOverlayDefaults.VerticalPadding * 2,
                        end = bars.calculateEndPadding(direction) + 12.dp,
                        bottom = bars.calculateBottomPadding() + 12.dp,
                    ),
            ) { content(query) }
        }
    }
}

@Composable
private fun Modifier.pageScroll(behavior: ScrollBehavior): Modifier {
    val onOffsetChanged: (Float) -> Unit = remember(behavior) { { behavior.state.overscrollOffset = it } }
    return overScrollVertical(onOffsetChanged = onOffsetChanged).nestedScroll(behavior.nestedScrollConnection)
}

@Composable
internal fun MiuixSearch(
    query: String,
    placeholder: String,
    onQueryChange: (String) -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val hideKeyboard = rememberHideKeyboard()
    InputField(
        query = query,
        onQueryChange = onQueryChange,
        onSearch = { hideKeyboard() },
        label = placeholder,
        expanded = focused,
        onExpandedChange = { focused = it },
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp).onFocusChanged { focused = it.isFocused },
        leadingIcon = {
            Icon(
                MiuixIcons.Symbol.Search.toImageVector(),
                contentDescription = placeholder,
                modifier = Modifier.padding(start = 14.dp, end = 8.dp).size(20.dp),
                tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
        },
        trailingIcon = {
            if (query.isNotEmpty()) {
                SearchClearButton(
                    onClick = { onQueryChange("") },
                    modifier = Modifier.size(40.dp),
                    contentDescription = stringResource(R.string.clear_all),
                )
            }
        },
    )
}

@Composable
private fun MiuixSectionTitle(title: String) {
    SmallTitle(text = title, insideMargin = PaddingValues(start = 16.dp, top = 18.dp, end = 16.dp, bottom = 8.dp))
}

@Composable
internal fun MiuixSection(
    title: String? = null,
    footer: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        if (title != null) MiuixSectionTitle(title)
        Card(
            modifier = Modifier.fillMaxWidth().padding(top = if (title == null) 12.dp else 0.dp),
            content = content,
        )
        if (footer != null) {
            Text(
                text = footer,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 6.dp),
                style = MiuixTheme.textStyles.footnote1,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
        }
    }
}

/** Keep the group outline while composing only the rows in the viewport. */
internal fun <T> LazyListScope.miuixGroup(
    rows: List<T>,
    key: (T) -> Any,
    titleRes: Int? = null,
    content: @Composable (T) -> Unit,
) {
    if (rows.isEmpty()) return
    if (titleRes != null) {
        item(key = "heading-$titleRes", contentType = "heading") {
            MiuixSectionTitle(stringResource(titleRes))
        }
    }
    itemsIndexed(rows, key = { _, row -> key(row) }, contentType = { _, _ -> "row" }) { index, row ->
        val top = if (index == 0) CardDefaults.CornerRadius else 0.dp
        val bottom = if (index == rows.lastIndex) CardDefaults.CornerRadius else 0.dp
        Box(
            Modifier
                .fillMaxWidth()
                .padding(top = if (index == 0 && titleRes == null) 12.dp else 0.dp)
                .clip(RoundedCornerShape(top, top, bottom, bottom))
                .background(MiuixTheme.colorScheme.surfaceContainer),
        ) { content(row) }
    }
}

@Composable
internal fun MiuixChip(
    text: String,
    containerColor: Color = MiuixTheme.colorScheme.secondaryContainer.copy(alpha = 0.8f),
    contentColor: Color = MiuixTheme.colorScheme.onSecondaryContainer,
) {
    Text(
        text = text,
        modifier = Modifier.background(containerColor, RoundedCornerShape(6.dp)).padding(horizontal = 4.dp, vertical = 2.dp),
        fontSize = 9.sp,
        fontWeight = FontWeight(750),
        softWrap = false,
        color = contentColor,
        maxLines = 1,
    )
}

@Composable
internal fun MiuixConfirmDialog(
    visible: Boolean,
    title: String,
    confirmText: String,
    onConfirm: () -> Unit,
    onDismissRequest: () -> Unit,
    message: String? = null,
    dismissText: String? = stringResource(android.R.string.cancel),
    confirmEnabled: Boolean = true,
    content: @Composable () -> Unit = {},
) {
    if (!visible) return
    val backdrop = LocalMiuixBackdrop.current
    val body: @Composable () -> Unit = {
        Column(Modifier.fillMaxWidth()) {
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                if (message != null) {
                    Text(
                        text = message,
                        style = MiuixTheme.textStyles.body1,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                }
                content()
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                if (dismissText != null) {
                    TextButton(
                        text = dismissText,
                        onClick = onDismissRequest,
                        modifier = Modifier.weight(1f),
                    )
                }
                TextButton(
                    text = confirmText,
                    onClick = onConfirm,
                    enabled = confirmEnabled,
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.textButtonColorsPrimary(),
                )
            }
        }
    }
    if (backdrop == null) {
        OverlayDialog(show = true, title = title, onDismissRequest = onDismissRequest, content = body)
    } else {
        GlassDialog(show = true, title = title, backdrop = backdrop, onDismissRequest = onDismissRequest, content = body)
    }
}

@Composable
internal fun MiuixLoading(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().padding(vertical = 48.dp), contentAlignment = Alignment.Center) {
        InfiniteProgressIndicator(color = MiuixTheme.colorScheme.primary)
    }
}

@Composable
internal fun MiuixEmptyState(
    title: String,
    icon: ImageVector? = null,
    message: String? = null,
) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(44.dp),
                tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
        }
        Text(
            text = title,
            style = MiuixTheme.textStyles.subtitle,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            textAlign = TextAlign.Center,
        )
        if (message != null) {
            Text(
                text = message,
                style = MiuixTheme.textStyles.footnote1,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                textAlign = TextAlign.Center,
            )
        }
    }
}
