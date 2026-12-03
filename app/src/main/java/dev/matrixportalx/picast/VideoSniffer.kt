package dev.matrixportalx.picast

import android.os.Handler
import android.os.Looper
import org.json.JSONObject

/**
 * Sayfada bulunan video. page = videoyu isteyen cercevenin (iframe) adresi;
 * headers = istegin gercekte gonderdigi referer / origin / user-agent / cookie.
 */
data class FoundMedia(
    val url: String,
    val kind: String,      // hls-master, hls, dash, mp4, video
    val page: String?,
    val origin: String?,
    val title: String,
    val headers: Map<String, String> = emptyMap(),
)

/** Sayfada bulunan harici altyazi (.vtt/.srt/.ass). */
data class FoundSub(
    val url: String,
    val lang: String?,     // "tr", "en" ya da bilinmiyor
    val label: String,
)

/**
 * Gomulu Firefox eklentisinin (assets/picast-eklenti) bildirdigi video ve altyazilari toplar.
 * Eklenti iki yol kullanir: adres uzantisi (.m3u8/.mpd/.mp4) ve uzantisiz XHR/fetch yanitlarinin
 * icerigi ("#EXTM3U" ile baslayan liste HLS sayilir). Iletiler sayfadan gelen veridir: her alan
 * burada yeniden denetlenir.
 */
class VideoSniffer(
    private val onFound: (FoundMedia) -> Unit,
    private val onSub: (FoundSub) -> Unit = {},
) {
    private val main = Handler(Looper.getMainLooper())
    private val seen = HashSet<String>()
    private val seenSubs = HashSet<String>()
    @Volatile var pageTitle: String = ""

    fun handle(j: JSONObject) {
        val url = j.optString("url")
        if (!(url.startsWith("http://") || url.startsWith("https://")) || url.length > 8000) return
        if (url.any { it.isISOControl() || it == ' ' }) return
        val page = j.optString("page").takeIf { it.startsWith("http") && it.length < 8000 }
        when (j.optString("type")) {
            "sub" -> reportSub(url, j.optString("label").ifBlank { null }, j.optString("lang").ifBlank { null })
            "media" -> {
                val kind = j.optString("kind").takeIf { it in KINDS } ?: return
                val h = j.optJSONObject("headers")
                val headers = buildMap {
                    cleanHeader(h?.optString("referer"), 2000)?.let { put("referer", it) }
                    cleanHeader(h?.optString("origin"), 300)?.let { put("origin", it) }
                    cleanHeader(h?.optString("user-agent"), 490)?.let { put("user-agent", it) }
                    cleanHeader(h?.optString("cookie"), 7900)?.let { put("cookie", it) }
                }
                val origin = page?.let { runCatching { java.net.URI(it) }.getOrNull() }
                    ?.let { u -> if (u.scheme != null && u.host != null) "${u.scheme}://${u.host}" + (if (u.port > 0) ":${u.port}" else "") else null }
                report(FoundMedia(url, kind, page, origin, pageTitle, headers))
            }
        }
    }

    private fun report(m: FoundMedia) {
        synchronized(seen) { if (!seen.add(m.url)) return }
        main.post { onFound(m) }
    }

    private fun reportSub(url: String, label: String?, lang: String?) {
        if (Settings.adBlock && AdBlocker.isBlocked(url)) return
        synchronized(seenSubs) { if (!seenSubs.add(url)) return }
        val l = normLang(lang) ?: guessLang(label, url.substringBefore('?'))
        val name = label?.take(60) ?: when (l) { "tr" -> "Türkçe"; "en" -> "İngilizce"; else -> "Altyazı" }
        main.post { onSub(FoundSub(url, l, name)) }
    }

    fun reset() {
        synchronized(seen) { seen.clear() }
        synchronized(seenSubs) { seenSubs.clear() }
    }

    companion object {
        private val KINDS = setOf("hls-master", "hls", "dash", "mp4", "video")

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

        fun isSubtitleUrl(url: String): Boolean {
            val path = url.lowercase().substringBefore('#').substringBefore('?')
            return url.startsWith("http") &&
                (path.endsWith(".vtt") || path.endsWith(".srt") || path.endsWith(".ass") || path.endsWith(".ssa"))
        }

        fun normLang(lang: String?): String? {
            val l = lang?.trim()?.lowercase()?.substringBefore('-')?.substringBefore('_') ?: return null
            return when (l) {
                "tr", "tur", "turkish", "türkçe", "turkce" -> "tr"
                "en", "eng", "english", "ingilizce", "i̇ngilizce" -> "en"
                "" -> null
                else -> l.take(3)
            }
        }

        private val TR_HINT = Regex("(^|[^a-z])(tr|tur|turkish|turkce|türkçe|türkce)([^a-z]|$)")
        private val EN_HINT = Regex("(^|[^a-z])(en|eng|english|ingilizce|i̇ngilizce)([^a-z]|$)")

        fun guessLang(vararg texts: String?): String? {
            for (t in texts) {
                val s = t?.lowercase() ?: continue
                if (TR_HINT.containsMatchIn(s)) return "tr"
                if (EN_HINT.containsMatchIn(s)) return "en"
            }
            return null
        }

        /** Pi'ye gonderilecek altyazi listesi: once Turkce, en fazla 10 adet. */
        fun subsJson(subs: List<FoundSub>): org.json.JSONArray {
            val order = listOf("tr", null, "en")
            val arr = org.json.JSONArray()
            subs.sortedBy { order.indexOf(it.lang).let { i -> if (i < 0) 3 else i } }.take(10).forEach { s ->
                val o = JSONObject().put("url", s.url).put("title", s.label)
                s.lang?.let { o.put("lang", it) }
                arr.put(o)
            }
            return arr
        }

        /**
         * Gonderirken Pi'ye iletilecek oturum bilgisi. Basliklar istegin GERCEKTE gonderdigi
         * basliklardir (eklenti okur); gelmeyenler icin cerceve adresi ve motorun User-Agent'i.
         */
        fun headersFor(m: FoundMedia, userAgent: String): Map<String, String> {
            val h = mutableMapOf<String, String>()
            (m.headers["referer"] ?: m.page)?.takeIf { it.startsWith("http") }?.let { h["referer"] = it.take(1900) }
            (m.headers["origin"] ?: m.origin)?.takeIf { it.startsWith("http") }?.let { h["origin"] = it.take(300) }
            (m.headers["user-agent"] ?: userAgent).takeIf { it.isNotBlank() }?.let { h["user_agent"] = it.take(490) }
            m.headers["cookie"]?.takeIf { it.isNotBlank() && it.length < 7900 }?.let { h["cookie"] = it }
            return h
        }

        /** Eklentiden gelen baslik degeri: satir sonu ve denetim karakteri iceren reddedilir. */
        fun cleanHeader(v: String?, max: Int): String? =
            v?.takeIf { it.isNotEmpty() && it.length <= max && it.none { c -> c.isISOControl() } }
    }
}
