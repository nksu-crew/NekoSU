package me.aqnya.nekosu.ui.webui

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.util.Log
import android.view.ViewGroup
import android.webkit.ConsoleMessage
import android.webkit.JsPromptResult
import android.webkit.JsResult
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebChromeClient.FileChooserParams
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.graphics.drawable.toBitmap
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.webkit.WebViewAssetLoader
import kotlinx.collections.immutable.persistentListOf
import me.aqnya.nekosu.data.AppTheme
import me.aqnya.nekosu.ui.theme.LocalAppTheme
import ui.feice.mochi.basic.MochiDialog
import ui.feice.mochi.basic.MochiDialogAction
import ui.feice.mochi.basic.MochiDialogActionRole
import ui.feice.mochi.basic.MochiTextField
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.ConcurrentHashMap

private const val WEBUI_DOMAIN = "mui.kernelsu.org"

private const val TAG = "NekoSU/WebUI"

private const val ICON_PX = 192

private val iconPngCache = ConcurrentHashMap<String, ByteArray>()
private const val ICON_CACHE_MAX = 512

private const val HOME_URL = "https://$WEBUI_DOMAIN/index.html"

@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun WebUIScreen(
    moduleId: String,
    onExit: () -> Unit,
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val layoutDirection = LocalLayoutDirection.current
    val systemBars = WindowInsets.systemBars

    val webRoot = remember(moduleId) { File("/data/adb/modules/$moduleId/webroot") }
    var loading by remember { mutableStateOf(true) }
    var urlLoaded by remember { mutableStateOf(false) }
    val currentInsets = remember { mutableStateOf(Insets(0, 0, 0, 0)) }
    val insetsEnabled = remember { mutableStateOf(false) }
    var pendingDialog by remember { mutableStateOf<JsDialog?>(null) }
    var fileCallback by remember { mutableStateOf<ValueCallback<Array<Uri>>?>(null) }

    val fileLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val uris: Array<Uri>? =
                if (result.resultCode == Activity.RESULT_OK) {
                    val data = result.data
                    data?.clipData?.let { clip -> Array(clip.itemCount) { i -> clip.getItemAt(i).uri } }
                        ?: data?.data?.let { arrayOf(it) }
                } else {
                    null
                }
            fileCallback?.onReceiveValue(uris)
            fileCallback = null
        }

    val webViewRef = remember { arrayOfNulls<WebView>(1) }

    val webView =
        remember(moduleId) {
            WebView(context).apply {
                layoutParams =
                    ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                    )
                setBackgroundColor(Color.TRANSPARENT)
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.allowFileAccess = false

                val assetLoader =
                    WebViewAssetLoader
                        .Builder()
                        .setDomain(WEBUI_DOMAIN)
                        .addPathHandler(
                            "/",
                            ModulePathHandler(
                                webRoot = webRoot,
                                insetsProvider = { currentInsets.value },
                                onInsetsRequested = { insetsEnabled.value = true },
                                colorsProvider = { MonetColorsProvider.getColorsCss() },
                            ),
                        ).build()

                webViewClient =
                    object : WebViewClient() {
                        override fun shouldInterceptRequest(
                            view: WebView,
                            request: WebResourceRequest,
                        ): WebResourceResponse? {
                            val url = request.url
                            if (url.scheme.equals("ksu", ignoreCase = true) &&
                                url.host.equals("icon", ignoreCase = true)
                            ) {
                                return iconResponse(context, url.path?.trimStart('/').orEmpty())
                            }
                            val response = assetLoader.shouldInterceptRequest(url)
                            if (response == null && url.host.equals(WEBUI_DOMAIN, ignoreCase = true)) {
                                Log.w(TAG, "asset missing url=$url")
                            }
                            return response
                        }

                        override fun onPageFinished(
                            view: WebView,
                            url: String,
                        ) {
                            loading = false
                            view.evaluateJavascript(
                                "(function(){try{var b=document.body;return (b?b.innerText.length:-1)+'/'+" +
                                    "(b?b.innerHTML.length:-1)+' viewport='+window.innerWidth+'x'+window.innerHeight;}catch(e){return 'err:'+e;}})()",
                            ) { result -> Log.d(TAG, "DOM evaluated result=$result") }
                        }

                        override fun onReceivedError(
                            view: WebView,
                            request: WebResourceRequest,
                            error: WebResourceError,
                        ) {
                            if (request.isForMainFrame) {
                                loading = false
                                Log.w(TAG, "load error desc=${error.description} url=${request.url}")
                            }
                        }
                    }

                webChromeClient =
                    object : WebChromeClient() {
                        override fun onJsAlert(
                            view: WebView,
                            url: String?,
                            message: String?,
                            result: JsResult?,
                        ): Boolean {
                            if (message == null || result == null) return false
                            pendingDialog = JsDialog.Alert(message, result)
                            return true
                        }

                        override fun onJsConfirm(
                            view: WebView,
                            url: String?,
                            message: String?,
                            result: JsResult?,
                        ): Boolean {
                            if (message == null || result == null) return false
                            pendingDialog = JsDialog.Confirm(message, result)
                            return true
                        }

                        override fun onJsPrompt(
                            view: WebView,
                            url: String?,
                            message: String?,
                            defaultValue: String?,
                            result: JsPromptResult?,
                        ): Boolean {
                            if (message == null || defaultValue == null || result == null) return false
                            pendingDialog = JsDialog.Prompt(message, defaultValue, result)
                            return true
                        }

                        override fun onShowFileChooser(
                            view: WebView,
                            callback: ValueCallback<Array<Uri>>?,
                            params: FileChooserParams?,
                        ): Boolean {
                            fileCallback?.onReceiveValue(null)
                            fileCallback = callback
                            val intent =
                                params?.createIntent()
                                    ?: Intent(Intent.ACTION_GET_CONTENT).apply { type = "*/*" }
                            if (params?.mode == FileChooserParams.MODE_OPEN_MULTIPLE) {
                                intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
                            }
                            fileLauncher.launch(intent)
                            return true
                        }

                        override fun onConsoleMessage(consoleMessage: ConsoleMessage?): Boolean {
                            Log.d(
                                TAG,
                                "console msg=${consoleMessage?.message()} " +
                                    "source=${consoleMessage?.sourceId()}:${consoleMessage?.lineNumber()}",
                            )
                            return true
                        }
                    }

                addJavascriptInterface(
                    WebViewBridge(
                        context = context,
                        moduleId = moduleId,
                        webViewProvider = { webViewRef[0] },
                        onExit = onExit,
                        onEdgeToEdge = { insetsEnabled.value = it },
                        onFullScreen = { enable -> applyFullScreen(context as? Activity, enable) },
                    ),
                    "ksu",
                )

                webViewRef[0] = this
            }
        }

    DisposableEffect(webView) {
        onDispose {
            (webView.parent as? ViewGroup)?.removeView(webView)
            webView.destroy()
        }
    }

    MonetColorsProvider.UpdateCss()

    LaunchedEffect(density, layoutDirection, systemBars, insetsEnabled.value) {
        if (!insetsEnabled.value) return@LaunchedEffect
        snapshotFlow {
            Insets(
                top = (systemBars.getTop(density) / density.density).toInt(),
                bottom = (systemBars.getBottom(density) / density.density).toInt(),
                left = (systemBars.getLeft(density, layoutDirection) / density.density).toInt(),
                right = (systemBars.getRight(density, layoutDirection) / density.density).toInt(),
            )
        }.collect { newInsets ->
            if (currentInsets.value != newInsets) {
                currentInsets.value = newInsets
                webView.evaluateJavascript(newInsets.js, null)
            }
        }
    }

    BackHandler(enabled = true) {
        if (webView.canGoBack()) webView.goBack() else onExit()
    }

    val contentModifier =
        if (insetsEnabled.value) {
            Modifier.fillMaxSize().padding(systemBars.asPaddingValues())
        } else {
            Modifier.fillMaxSize()
        }

    Box(modifier = Modifier.fillMaxSize()) {
        AndroidView(
            modifier =
                contentModifier.onSizeChanged { size ->
                    if (!urlLoaded && size.width > 0 && size.height > 0) {
                        urlLoaded = true
                        webView.loadUrl(HOME_URL)
                    }
                },
            factory = { webView },
            update = { it.requestLayout() },
        )

        if (loading) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        }

        pendingDialog?.let { dialog ->
            JsDialogHost(dialog) { pendingDialog = null }
        }
    }
}

private sealed interface JsDialog {
    val message: String

    data class Alert(
        override val message: String,
        val result: JsResult,
    ) : JsDialog

    data class Confirm(
        override val message: String,
        val result: JsResult,
    ) : JsDialog

    data class Prompt(
        override val message: String,
        val defaultValue: String,
        val result: JsPromptResult,
    ) : JsDialog
}

@Composable
private fun JsDialogHost(
    dialog: JsDialog,
    onDismiss: () -> Unit,
) {
    val confirm = stringResource(android.R.string.ok)
    val cancel = stringResource(android.R.string.cancel)
    val isMd3 = LocalAppTheme.current != AppTheme.Mochi
    when (dialog) {
        is JsDialog.Alert -> {
            if (isMd3) {
                AlertDialog(
                    onDismissRequest = {
                        dialog.result.confirm()
                        onDismiss()
                    },
                    title = { Text(dialog.message) },
                    confirmButton = {
                        TextButton(onClick = {
                            dialog.result.confirm()
                            onDismiss()
                        }) { Text(confirm) }
                    },
                )
            } else {
                MochiDialog(
                    visible = true,
                    onDismissRequest = {
                        dialog.result.confirm()
                        onDismiss()
                    },
                    title = dialog.message,
                    actions =
                        persistentListOf(
                            MochiDialogAction(confirm, MochiDialogActionRole.Primary) {
                                dialog.result.confirm()
                                onDismiss()
                            },
                        ),
                )
            }
        }

        is JsDialog.Confirm -> {
            if (isMd3) {
                AlertDialog(
                    onDismissRequest = {
                        dialog.result.cancel()
                        onDismiss()
                    },
                    title = { Text(dialog.message) },
                    dismissButton = {
                        TextButton(onClick = {
                            dialog.result.cancel()
                            onDismiss()
                        }) { Text(cancel) }
                    },
                    confirmButton = {
                        TextButton(onClick = {
                            dialog.result.confirm()
                            onDismiss()
                        }) { Text(confirm) }
                    },
                )
            } else {
                MochiDialog(
                    visible = true,
                    onDismissRequest = {
                        dialog.result.cancel()
                        onDismiss()
                    },
                    title = dialog.message,
                    actions =
                        persistentListOf(
                            MochiDialogAction(cancel, MochiDialogActionRole.Cancel) {
                                dialog.result.cancel()
                                onDismiss()
                            },
                            MochiDialogAction(confirm, MochiDialogActionRole.Primary) {
                                dialog.result.confirm()
                                onDismiss()
                            },
                        ),
                )
            }
        }

        is JsDialog.Prompt -> {
            var value by remember(dialog) { mutableStateOf(dialog.defaultValue) }
            if (isMd3) {
                AlertDialog(
                    onDismissRequest = {
                        dialog.result.cancel()
                        onDismiss()
                    },
                    title = { Text(dialog.message) },
                    text = {
                        OutlinedTextField(
                            value = value,
                            onValueChange = { value = it },
                            placeholder = { Text(dialog.message) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    },
                    dismissButton = {
                        TextButton(onClick = {
                            dialog.result.cancel()
                            onDismiss()
                        }) { Text(cancel) }
                    },
                    confirmButton = {
                        TextButton(onClick = {
                            dialog.result.confirm(value)
                            onDismiss()
                        }) { Text(confirm) }
                    },
                )
            } else {
                MochiDialog(
                    visible = true,
                    onDismissRequest = {
                        dialog.result.cancel()
                        onDismiss()
                    },
                    title = dialog.message,
                    actions =
                        persistentListOf(
                            MochiDialogAction(cancel, MochiDialogActionRole.Cancel) {
                                dialog.result.cancel()
                                onDismiss()
                            },
                            MochiDialogAction(confirm, MochiDialogActionRole.Primary) {
                                dialog.result.confirm(value)
                                onDismiss()
                            },
                        ),
                ) {
                    MochiTextField(
                        value = value,
                        onValueChange = { value = it },
                        placeholder = dialog.message,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }
}

private fun applyFullScreen(
    activity: Activity?,
    enable: Boolean,
) {
    val window = activity?.window ?: return
    val controller = WindowInsetsControllerCompat(window, window.decorView)
    if (enable) {
        controller.hide(WindowInsetsCompat.Type.systemBars())
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    } else {
        controller.show(WindowInsetsCompat.Type.systemBars())
    }
}

private fun iconResponse(
    context: Context,
    packageName: String,
): WebResourceResponse {
    val headers = mapOf("Access-Control-Allow-Origin" to "*")
    val bytes =
        if (packageName.isBlank()) {
            null
        } else {
            iconPngCache[packageName] ?: runCatching {
                val drawable = context.packageManager.getApplicationIcon(packageName)
                val bitmap: Bitmap = drawable.toBitmap(ICON_PX, ICON_PX)
                ByteArrayOutputStream().use { out ->
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                    out.toByteArray()
                }
            }.getOrNull()?.also { png ->
                if (iconPngCache.size < ICON_CACHE_MAX) iconPngCache[packageName] = png
            }
        }

    return if (bytes != null) {
        WebResourceResponse("image/png", null, 200, "OK", headers, ByteArrayInputStream(bytes))
    } else {
        WebResourceResponse(
            "text/plain",
            "utf-8",
            404,
            "Not Found",
            headers,
            ByteArrayInputStream("No such package".toByteArray()),
        )
    }
}
