package dev.oncu.picast

import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import org.json.JSONObject

/** WebView'da bulunan video. page = videoyu isteyen cercevenin (iframe) adresi. */
data class FoundMedia(
    val url: String,
    val kind: String,      // hls-master, hls, dash, mp4, video
    val page: String?,
    val origin: String?,
    val title: String,
)

/**
 * WebView'dan video adreslerini yakalar. Iki yol:
 *
 * 1. Adres uzantisi (.m3u8/.mpd/.mp4) - shouldInterceptRequest, tum cerceveler.
 * 2. Icerik: her cerceveye (iframe dahil) sayfa baslamadan bir betik eklenir.
 *    fetch/XHR yaniti "#EXTM3U" ile basliyorsa adres ne olursa olsun HLS sayilir.
 *    Bazi siteler listeyi uzantisiz adreslerden sunar (or. .../mj/H3Oc...).
 */
class VideoSniffer(private val onFound: (FoundMedia) -> Unit) {
    private val main = Handler(Looper.getMainLooper())
    private val seen = HashSet<String>()
    @Volatile private var pageUrl: String = ""
    @Volatile private var pageTitle: String = ""

    fun attach(web: WebView, onPage: (String) -> Unit) {
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, true)

        val scriptInAllFrames = WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)
        if (WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) {
            WebViewCompat.addWebMessageListener(web, "PiCastBridge", setOf("*")) { _, message, _, _, _ ->
                handleMessage(message.data)
            }
            if (scriptInAllFrames) WebViewCompat.addDocumentStartJavaScript(web, HOOK_JS, setOf("*"))
        }

        web.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                val url = request.url.toString()
                val kind = kindFromUrl(url)
                if (kind != null) {
                    val ref = request.requestHeaders.entries
                        .firstOrNull { it.key.equals("Referer", true) }?.value
                    report(url, kind, ref ?: pageUrl.ifBlank { null }, null, pageTitle)
                }
                return null
            }

            override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
                pageUrl = url
                main.post { onPage(url) }
                // Eski WebView: betik yalnizca ana cerceveye eklenebilir
                if (!scriptInAllFrames) view.evaluateJavascript(HOOK_JS, null)
            }

            override fun onPageFinished(view: WebView, url: String) {
                pageTitle = view.title.orEmpty()
            }

            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val scheme = request.url.scheme?.lowercase()
                // Reklamlarin intent:// / market:// yonlendirmelerini engelle
                return scheme != "http" && scheme != "https"
            }
        }
    }

    private fun handleMessage(data: String?) {
        val j = runCatching { JSONObject(data ?: return) }.getOrNull() ?: return
        val url = j.optString("url")
        if (!url.startsWith("http")) return
        val origin = j.optString("origin").takeIf { it.startsWith("http") }
        val title = j.optString("title").ifBlank { pageTitle }
        report(url, j.optString("kind", "hls"), j.optString("page").ifBlank { null }, origin, title)
    }

    private fun report(url: String, kind: String, page: String?, origin: String?, title: String) {
        synchronized(seen) { if (!seen.add(url)) return }
        main.post { onFound(FoundMedia(url, kind, page, origin, title)) }
    }

    fun reset() = synchronized(seen) { seen.clear() }

    companion object {
        fun kindFromUrl(url: String): String? {
            val u = url.lowercase().substringBefore('#')
            if (!u.startsWith("http")) return null
            val path = u.substringBefore('?')
            return when {
                path.endsWith(".m3u8") || path.contains(".m3u8/") -> "hls"
                path.endsWith(".mpd") -> "dash"
                path.endsWith(".mp4") || path.endsWith(".webm") || path.endsWith(".mkv") -> "mp4"
                else -> null
            }
        }

        /** Gonderirken Pi'ye iletilecek oturum bilgisi. */
        fun headersFor(m: FoundMedia, userAgent: String): Map<String, String> {
            val h = mutableMapOf<String, String>()
            m.page?.takeIf { it.startsWith("http") }?.let { h["referer"] = it.take(1900) }
            m.origin?.let { h["origin"] = it }
            if (userAgent.isNotBlank()) h["user_agent"] = userAgent.take(490)
            val cookie = runCatching { CookieManager.getInstance().getCookie(m.url) }.getOrNull().orEmpty()
            if (cookie.isNotBlank() && cookie.length < 7900) h["cookie"] = cookie
            return h
        }

        // Not: Kotlin ham metninde dolar isareti kullanilmadi.
        private val HOOK_JS = """
(function(){
  if (window.__picast) return; window.__picast = 1;
  var B = window.PiCastBridge; if (!B) return;
  var seen = {};
  function abs(u){ try { return new URL(u, location.href).href; } catch(e){ return null; } }
  function send(u, kind){
    u = abs(u); if (!u || u.indexOf('http') !== 0) return;
    var k = kind + '|' + u; if (seen[k]) return; seen[k] = 1;
    try { B.postMessage(JSON.stringify({url:u, kind:kind, page:location.href,
      origin:location.origin, title:(document.title||'')})); } catch(e){}
  }
  function classify(t){
    if (!t || t.slice(0,7) !== '#EXTM3U') return null;
    return t.indexOf('#EXT-X-STREAM-INF') >= 0 ? 'hls-master' : 'hls';
  }
  var of = window.fetch;
  if (of) window.fetch = function(input, init){
    var p = of.apply(this, arguments);
    p.then(function(r){ try {
      var u = r.url || (typeof input === 'string' ? input : (input && input.url));
      var ct = (r.headers.get('content-type') || '').toLowerCase();
      if (ct.indexOf('dash+xml') >= 0) { send(u, 'dash'); return; }
      if (ct.indexOf('image/')===0 || ct.indexOf('video/')===0 || ct.indexOf('audio/')===0 ||
          ct.indexOf('javascript')>=0 || ct.indexOf('css')>=0 || ct.indexOf('html')>=0) return;
      var len = +(r.headers.get('content-length') || 0); if (len > 2000000) return;
      r.clone().text().then(function(t){ var k = classify(t); if (k) send(u, k); }, function(){});
    } catch(e){} }, function(){});
    return p;
  };
  var XO = XMLHttpRequest.prototype.open, XS = XMLHttpRequest.prototype.send;
  XMLHttpRequest.prototype.open = function(m, u){ this.__pcu = u; return XO.apply(this, arguments); };
  XMLHttpRequest.prototype.send = function(){
    var x = this;
    x.addEventListener('load', function(){ try {
      var u = x.responseURL || x.__pcu;
      var ct = (x.getResponseHeader('content-type') || '').toLowerCase();
      if (ct.indexOf('dash+xml') >= 0) { send(u, 'dash'); return; }
      var t = null;
      if (x.responseType === '' || x.responseType === 'text') t = x.responseText;
      else if (x.responseType === 'arraybuffer' && x.response && x.response.byteLength < 2000000) {
        var head = String.fromCharCode.apply(null, new Uint8Array(x.response.slice(0, 7)));
        if (head === '#EXTM3U') { try { t = new TextDecoder().decode(x.response); } catch(e){ t = head; } }
      }
      var k = classify(t);
      if (k) send(u, k); else if (ct.indexOf('mpegurl') >= 0) send(u, 'hls');
    } catch(e){} });
    return XS.apply(this, arguments);
  };
  document.addEventListener('loadedmetadata', function(e){
    var v = e.target;
    if (v && v.currentSrc && v.currentSrc.indexOf('blob:') !== 0) send(v.currentSrc, 'video');
  }, true);
})();
"""
    }
}
