package dev.oncu.picast

import android.graphics.Bitmap
import android.net.Uri
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import java.io.ByteArrayInputStream

/**
 * WebView'dan video adreslerini yakalar.
 *
 * Onemli: Modern oynaticilar (MSE) videoyu "blob:" adresiyle gosterir; gercek
 * adres (m3u8/mp4) yine agdan gecer ve burada yakalanir.
 */
class VideoSniffer(
    private val onFound: (url: String, kind: String, mime: String, referer: String?) -> Unit,
) {
    val found = LinkedHashMap<String, String>()   // url -> tur
    private var pageUrl: String = ""

    fun attach(web: WebView) {
        web.webViewClient = object : android.webkit.WebViewClient() {
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                inspect(request.url, request.requestHeaders)
                return null
            }

            override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
                pageUrl = url
            }

            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val url = request.url.toString()
                if (isVideo(url)) {
                    inspect(Uri.parse(url), request.requestHeaders)
                    return true
                }
                return false
            }
        }
    }

    private fun inspect(uri: Uri, headers: Map<String, String>?) {
        val url = uri.toString()
        if (!isVideo(url)) return
        val mime = headers?.entries?.firstOrNull { it.key.equals("Accept", true) }?.value ?: ""
        val lower = url.lowercase()
        val kind = when {
            lower.contains(".m3u8") || mime.contains("mpegurl") -> "hls"
            lower.contains(".mpd") -> "dash"
            lower.contains(".mp4") || mime.contains("video/mp4") -> "mp4"
            lower.contains(".webm") -> "webm"
            else -> "media"
        }
        if (found.put(url, kind) == null) {
            val ref = headers?.entries?.firstOrNull { it.key.equals("Referer", true) }?.value ?: pageUrl.ifBlank { null }
            onFound(url, kind, mime, ref)
        }
    }

    private fun isVideo(url: String): Boolean {
        val u = url.lowercase()
        if (u.startsWith("blob:") || u.startsWith("data:")) return false
        return u.contains(".m3u8") || u.contains(".mpd") || u.contains(".mp4") ||
            u.contains(".webm") || u.contains(".mkv") || u.contains(".ts?") ||
            u.contains("manifest") || u.contains("/master") || u.contains("/playlist")
    }

    /** WebView'in cookie deposundan verilen adresin cookie'lerini alir. */
    fun cookiesFor(url: String): String = try {
        CookieManager.getInstance().getCookie(url).orEmpty()
    } catch (e: Exception) {
        ""
    }
}
