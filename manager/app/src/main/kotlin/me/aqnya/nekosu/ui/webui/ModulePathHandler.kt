package me.aqnya.nekosu.ui.webui

import android.util.Log
import android.webkit.WebResourceResponse
import androidx.webkit.WebViewAssetLoader
import java.io.ByteArrayInputStream
import java.io.File
import java.util.concurrent.ConcurrentHashMap

private const val TAG = "NekoSU/WebUI"

class ModulePathHandler(
    private val webRoot: File,
    private val insetsProvider: () -> Insets,
    private val onInsetsRequested: () -> Unit,
    private val colorsProvider: () -> String,
) : WebViewAssetLoader.PathHandler {
    private class Cached(
        val mime: String,
        val bytes: ByteArray?,
    )

    private val cache = ConcurrentHashMap<String, Cached>()

    override fun handle(path: String): WebResourceResponse {
        when (path) {
            "internal/insets.css" -> {
                onInsetsRequested()
                return css(insetsProvider().css)
            }

            "internal/colors.css" -> {
                return css(colorsProvider())
            }
        }

        val root = webRoot.toPath().normalize()
        var target = File(webRoot, path).toPath().normalize()
        if (path.isBlank() || path.endsWith('/')) {
            target = target.resolve("index.html")
        }
        if (!target.startsWith(root)) return notFound(path)

        val file = target.toFile()
        val key = file.absolutePath
        val cached =
            cache.getOrPut(key) {
                val bytes = WebShell.readFileBytes(key)
                if (bytes == null) {
                    Log.w(TAG, "WebUI 404 path=$path root=$webRoot")
                }
                Cached(MimeUtil.guess(file.name.orEmpty()), bytes)
            }

        val bytes = cached.bytes ?: return notFound(path)
        return WebResourceResponse(cached.mime, null, ByteArrayInputStream(bytes))
    }

    private fun css(text: String): WebResourceResponse =
        WebResourceResponse("text/css", "utf-8", ByteArrayInputStream(text.toByteArray(Charsets.UTF_8)))

    private fun notFound(path: String): WebResourceResponse {
        val html =
            "<!doctype html><meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">" +
                "<body style=\"font-family:monospace;padding:16px;line-height:1.6\">" +
                "<h3>NekoSU WebUI</h3><p>404: ${escapeHtml(path.ifBlank { "index.html" })}</p>" +
                "<p>webroot: ${escapeHtml(webRoot.absolutePath)}</p>" +
                "<p>Make sure the module has webroot/index.html and that the manager has root access.</p></body>"
        return WebResourceResponse(
            "text/html",
            "utf-8",
            404,
            "Not Found",
            emptyMap(),
            ByteArrayInputStream(html.toByteArray(Charsets.UTF_8)),
        )
    }

    private fun escapeHtml(s: String): String = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
}
