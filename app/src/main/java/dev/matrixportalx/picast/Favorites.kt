package dev.matrixportalx.picast

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URI
import java.security.MessageDigest

/** Web sekmesinde kaydedilen sayfa. Yalnizca adres ve baslik; cerez ya da oturum bilgisi tutulmaz. */
data class Fav(val url: String, val title: String)

/**
 * Favori sayfalar. Telefonun ozel deposunda kalir (allowBackup=false), hicbir yere gonderilmez.
 * Site simgesi disaridan cekilmez: sayfa acikken WebView'in zaten yukledigi simge kucultulup saklanir.
 */
object Favorites {
    private lateinit var prefs: SharedPreferences
    private lateinit var iconDir: File
    private const val MAX = 200
    private const val MAX_URL = 2048
    private const val MAX_TITLE = 120
    private const val ICON_PX = 64

    fun init(ctx: Context) {
        if (::prefs.isInitialized) return
        prefs = ctx.applicationContext.getSharedPreferences("favorites", Context.MODE_PRIVATE)
        iconDir = File(ctx.applicationContext.filesDir, "fav-icons")
    }

    fun all(): List<Fav> = decode(prefs.getString("list", "[]") ?: "[]")

    fun contains(url: String): Boolean = all().any { same(it.url, url) }

    /** Ekler; adres guvenli degilse false doner. Ayni sayfa varsa basligi guncellenip basa alinir. */
    fun add(url: String, title: String): Boolean {
        val safe = safeUrl(url) ?: return false
        val fav = Fav(safe, cleanTitle(title, safe))
        save(listOf(fav) + all().filterNot { same(it.url, safe) })
        return true
    }

    fun remove(url: String) {
        save(all().filterNot { same(it.url, url) })
        val host = hostOf(url) ?: return
        if (all().none { hostOf(it.url) == host }) iconFile(host).delete()
    }

    fun rename(url: String, title: String) {
        save(all().map { if (same(it.url, url)) it.copy(title = cleanTitle(title, it.url)) else it })
    }

    private fun save(list: List<Fav>) {
        prefs.edit().putString("list", encode(list.take(MAX))).apply()
    }

    // ------------------------------------------------------------ site simgesi (yerel)

    /** Sayfanin simgesini, o siteye ait favori varsa saklar. Ana is parcaciginda cagrilabilir (64 px, kucuk). */
    fun saveIcon(pageUrl: String, icon: Bitmap) {
        val host = hostOf(pageUrl) ?: return
        if (all().none { hostOf(it.url) == host }) return
        runCatching {
            iconDir.mkdirs()
            val scaled = Bitmap.createScaledBitmap(icon, ICON_PX, ICON_PX, true)
            iconFile(host).outputStream().use { scaled.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    fun icon(url: String): Bitmap? {
        val host = hostOf(url) ?: return null
        val f = iconFile(host)
        if (!f.exists() || f.length() > 64 * 1024) return null
        return runCatching { BitmapFactory.decodeFile(f.path) }.getOrNull()
    }

    private fun iconFile(host: String): File {
        val h = MessageDigest.getInstance("SHA-256").digest(host.toByteArray())
            .joinToString("") { "%02x".format(it) }.take(32)
        return File(iconDir, "$h.png")
    }

    // ------------------------------------------------------------ saf yardimcilar (test edilebilir)

    /**
     * Favoriye girebilecek adres: yalnizca http/https, makine adi olan, bosluk ve denetim karakteri
     * icermeyen, makul uzunlukta adresler. javascript:, intent:, file:, data:, content: vb. reddedilir;
     * bunlar loadUrl ile acilirsa sayfada kod calistirabilir ya da dosyalara erisebilir.
     */
    fun safeUrl(input: String): String? {
        val t = input.trim()
        if (t.isEmpty() || t.length > MAX_URL) return null
        if (t.any { it.isWhitespace() || it.isISOControl() }) return null
        val uri = runCatching { URI(t) }.getOrNull() ?: return null
        val scheme = uri.scheme?.lowercase() ?: return null
        if (scheme != "http" && scheme != "https") return null
        val host = uri.host ?: return null
        if (host.isBlank()) return null
        if (uri.rawUserInfo != null) return null        // https://banka.com@kotu.site gibi yaniltici adresler
        return t
    }

    fun hostOf(url: String): String? =
        runCatching { URI(url.trim()).host?.lowercase()?.removePrefix("www.") }.getOrNull()?.ifBlank { null }

    /** Ayni sayfa mi? (http/https, www, sondaki / farki onemsiz) */
    fun same(a: String, b: String) = key(a) == key(b)

    private fun key(u: String) = u.trim().lowercase()
        .replace(Regex("^https?://(www\\.)?"), "").trimEnd('/')

    fun cleanTitle(title: String, url: String): String {
        val t = title.filterNot { it.isISOControl() }.trim().take(MAX_TITLE)
        return t.ifBlank { hostOf(url) ?: url.take(MAX_TITLE) }
    }

    /** Listede gosterilecek kisa adres: makine adi + yol. */
    fun shortUrl(url: String): String = url.substringAfter("://").removePrefix("www.").trimEnd('/').take(60)

    fun encode(list: List<Fav>): String = JSONArray().apply {
        list.forEach { put(JSONObject().put("url", it.url).put("title", it.title)) }
    }.toString()

    fun decode(text: String): List<Fav> = runCatching {
        val a = JSONArray(text)
        (0 until a.length()).mapNotNull { i ->
            val o = a.optJSONObject(i) ?: return@mapNotNull null
            val u = safeUrl(o.optString("url")) ?: return@mapNotNull null   // okurken de denetlenir
            Fav(u, cleanTitle(o.optString("title"), u))
        }
    }.getOrDefault(emptyList())
}
