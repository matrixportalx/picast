package dev.matrixportalx.picast

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

/** YouTube kanal aboneligi; Google hesabi yok, telefonda saklanir. */
data class Sub(val url: String, val name: String, val avatar: String? = null)

object Subscriptions {
    private lateinit var prefs: SharedPreferences

    fun init(ctx: Context) {
        if (!::prefs.isInitialized) prefs = ctx.applicationContext.getSharedPreferences("subscriptions", Context.MODE_PRIVATE)
    }

    fun all(): List<Sub> = decode(prefs.getString("list", "[]") ?: "[]")

    fun isSubscribed(url: String): Boolean = all().any { same(it.url, url) }

    fun add(s: Sub) {
        val list = all().filterNot { same(it.url, s.url) } + s
        save(list)
    }

    fun remove(url: String) = save(all().filterNot { same(it.url, url) })

    /** Iceri aktarir; eklenen yeni abonelik sayisini dondurur. */
    fun import(list: List<Sub>): Int {
        val cur = all()
        val fresh = list.filter { n -> cur.none { same(it.url, n.url) } }.distinctBy { key(it.url) }
        save(cur + fresh)
        return fresh.size
    }

    private fun save(list: List<Sub>) {
        prefs.edit().putString("list", encode(list.sortedBy { it.name.lowercase() })).apply()
    }

    // ------------------------------------------------------------ saf yardimcilar (test edilebilir)

    /** Ayni kanal mi? (http/https, www/m, sondaki / farki onemsiz) */
    fun same(a: String, b: String) = key(a) == key(b)

    private fun key(u: String) = u.trim().lowercase()
        .replace(Regex("^https?://(www\\.|m\\.)?"), "").trimEnd('/')

    fun encode(list: List<Sub>): String = JSONArray().apply {
        list.forEach { s ->
            put(JSONObject().put("url", s.url).put("name", s.name).apply { s.avatar?.let { put("avatar", it) } })
        }
    }.toString()

    fun decode(text: String): List<Sub> = runCatching {
        val a = JSONArray(text)
        (0 until a.length()).mapNotNull { i ->
            val o = a.optJSONObject(i) ?: return@mapNotNull null
            val u = o.optString("url")
            if (u.isBlank()) null else Sub(u, o.optString("name", u), o.optString("avatar").ifBlank { null })
        }
    }.getOrDefault(emptyList())

    /**
     * Disaridan gelen abonelik dosyasini cozer:
     *  - NewPipe "Abonelikleri disa aktar" JSON'u: {"subscriptions":[{"service_id":0,"url":..,"name":..}]}
     *  - Google Takeout abonelikler.csv: Kanal Kimligi,Kanal URL'si,Kanal Basligi
     * Yalnizca YouTube kanallari alinir.
     */
    fun parseImport(text: String): List<Sub> {
        val t = text.trimStart('﻿', ' ', '\n', '\r', '\t')
        if (t.startsWith("{")) {
            val arr = JSONObject(t).optJSONArray("subscriptions") ?: return emptyList()
            return (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                val u = o.optString("url")
                if (o.optInt("service_id", 0) != 0 || !isChannelUrl(u)) null
                else Sub(u.replace("http://", "https://"), o.optString("name").ifBlank { u })
            }
        }
        // CSV: her satirda bir kanal adresi
        return t.lines().mapNotNull { line ->
            val cols = line.split(',')
            val u = cols.firstOrNull { isChannelUrl(it.trim()) }?.trim() ?: return@mapNotNull null
            val name = cols.drop(cols.indexOfFirst { isChannelUrl(it.trim()) } + 1).joinToString(",").trim()
            Sub(u.replace("http://", "https://"), name.ifBlank { u })
        }
    }

    private fun isChannelUrl(u: String) =
        Regex("^https?://(www\\.|m\\.)?youtube\\.com/(channel/|@|c/|user/)", RegexOption.IGNORE_CASE).containsMatchIn(u)
}
