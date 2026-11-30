package dev.matrixportalx.picast

import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * GitHub'daki son surumu denetler. YouTube bir sey degistirip videolar acilmaz hale
 * gelince yeni surume hizli gecmek icin. Istekte kisisel bilgi yok (herkese acik API).
 */
object Updates {
    const val RELEASES_URL = "https://github.com/matrixportalx/picast/releases/latest"
    private const val API = "https://api.github.com/repos/matrixportalx/picast/releases/latest"

    data class Release(val version: String, val url: String, val notes: String)

    private val http = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    /** Ag islemi yapar: IO thread'inde cagir. Yeni surum yoksa null. */
    fun check(current: String): Release? {
        val req = Request.Builder().url(API)
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "PiCast")
            .build()
        http.newCall(req).execute().use { r ->
            if (!r.isSuccessful) return null
            val o = JSONObject(r.body?.string() ?: return null)
            val tag = o.optString("tag_name").removePrefix("v")
            if (tag.isBlank() || !isNewer(tag, current)) return null
            return Release(tag, o.optString("html_url", RELEASES_URL), o.optString("body").take(600))
        }
    }

    /** "1.10.0" > "1.9.2"; sayisal olmayan ekler yok sayilir. */
    fun isNewer(candidate: String, current: String): Boolean {
        fun parts(v: String) = v.trim().removePrefix("v").split('.', '-').map { p -> p.takeWhile { it.isDigit() }.toIntOrNull() ?: 0 }
        val a = parts(candidate)
        val b = parts(current)
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }
            val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }
}
