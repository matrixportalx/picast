package dev.matrixportalx.picast

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

/** Izleme gecmisindeki bir video ve kalinan yer. */
data class HistoryEntry(
    val video: YouTube.Video,
    val pos: Double,        // sn
    val dur: Double,        // sn; bilinmiyorsa 0
    val at: Long,           // son izleme zamani (epoch ms)
) {
    /** Yarida kalmis mi? (bastan 30 sn'den ileride, sona 60 sn'den uzak) */
    val resumable: Boolean get() = !video.live && pos > 30 && (dur <= 0 || pos < dur - 60)
    val progress: Float get() = if (dur > 0) (pos / dur).toFloat().coerceIn(0f, 1f) else 0f
}

/**
 * Telefonda tutulan kisisel veriler: izleme gecmisi, son aramalar ve tercihler.
 * Hicbiri disariya gonderilmez.
 */
object Library {
    private lateinit var prefs: SharedPreferences
    private const val MAX_HISTORY = 200
    private const val MAX_SEARCHES = 15

    fun init(ctx: Context) {
        if (!::prefs.isInitialized) prefs = ctx.applicationContext.getSharedPreferences("library", Context.MODE_PRIVATE)
    }

    // ------------------------------------------------------------ tercihler
    var hideShorts: Boolean
        get() = prefs.getBoolean("hideShorts", false)
        set(v) = prefs.edit().putBoolean("hideShorts", v).apply()
    var compactList: Boolean
        get() = prefs.getBoolean("compactList", false)
        set(v) = prefs.edit().putBoolean("compactList", v).apply()
    var checkUpdates: Boolean
        get() = prefs.getBoolean("checkUpdates", true)
        set(v) = prefs.edit().putBoolean("checkUpdates", v).apply()
    var lastUpdateCheck: Long
        get() = prefs.getLong("lastUpdateCheck", 0L)
        set(v) = prefs.edit().putLong("lastUpdateCheck", v).apply()
    var notificationsAsked: Boolean
        get() = prefs.getBoolean("notificationsAsked", false)
        set(v) = prefs.edit().putBoolean("notificationsAsked", v).apply()
    var historyEnabled: Boolean
        get() = prefs.getBoolean("historyEnabled", true)
        set(v) = prefs.edit().putBoolean("historyEnabled", v).apply()

    // ------------------------------------------------------------ gecmis
    fun history(): List<HistoryEntry> = decodeHistory(prefs.getString("history", "[]") ?: "[]")

    fun historyFor(url: String): HistoryEntry? = history().firstOrNull { sameVideo(it.video.url, url) }

    /** Oynatmaya baslarken: listenin basina alir (konum korunur). */
    fun touch(v: YouTube.Video) {
        if (!historyEnabled) return
        val old = historyFor(v.url)
        save(listOf(HistoryEntry(v, old?.pos ?: 0.0, old?.dur ?: 0.0, System.currentTimeMillis())) +
            history().filterNot { sameVideo(it.video.url, v.url) })
    }

    /** TV'den gelen konumla gunceller (oynarken birkac saniyede bir). */
    fun updatePosition(url: String, pos: Double, dur: Double) {
        if (!historyEnabled || pos.isNaN()) return
        val list = history()
        val i = list.indexOfFirst { sameVideo(it.video.url, url) }
        if (i < 0) return
        val e = list[i]
        if (kotlin.math.abs(e.pos - pos) < 4 && e.dur == dur) return      // gereksiz yazma yok
        save(list.toMutableList().also { it[i] = e.copy(pos = pos, dur = if (dur > 0) dur else e.dur) })
    }

    fun removeHistory(url: String) = save(history().filterNot { sameVideo(it.video.url, url) })
    fun clearHistory() = prefs.edit().remove("history").apply()

    private fun save(list: List<HistoryEntry>) {
        prefs.edit().putString("history", encodeHistory(list.take(MAX_HISTORY))).apply()
    }

    // ------------------------------------------------------------ son aramalar
    fun recentSearches(): List<String> = runCatching {
        val a = JSONArray(prefs.getString("searches", "[]"))
        (0 until a.length()).map { a.getString(it) }
    }.getOrDefault(emptyList())

    fun addSearch(q: String) {
        val t = q.trim()
        if (t.isBlank() || !historyEnabled) return
        val list = (listOf(t) + recentSearches().filterNot { it.equals(t, ignoreCase = true) }).take(MAX_SEARCHES)
        prefs.edit().putString("searches", JSONArray(list).toString()).apply()
    }

    fun removeSearch(q: String) {
        prefs.edit().putString("searches", JSONArray(recentSearches().filterNot { it == q }).toString()).apply()
    }

    fun clearSearches() = prefs.edit().remove("searches").apply()

    // ------------------------------------------------------------ saf yardimcilar (test edilebilir)

    /** Ayni YouTube videosu mu? (watch?v=, youtu.be/, shorts/ bicimleri) */
    fun sameVideo(a: String, b: String) = videoKey(a) == videoKey(b)

    fun videoKey(u: String): String =
        Regex("(?:v=|youtu\\.be/|shorts/|live/)([A-Za-z0-9_-]{11})").find(u)?.groupValues?.get(1) ?: u.trim()

    fun videoJson(v: YouTube.Video): JSONObject = JSONObject()
        .put("url", v.url).put("title", v.title).put("channel", v.channel)
        .put("channelUrl", v.channelUrl ?: "").put("thumb", v.thumb ?: "")
        .put("duration", v.durationSec).put("views", v.views).put("live", v.live).put("short", v.short)

    fun videoFrom(o: JSONObject) = YouTube.Video(
        url = o.optString("url"), title = o.optString("title"), channel = o.optString("channel"),
        channelUrl = o.optString("channelUrl").ifBlank { null }, thumb = o.optString("thumb").ifBlank { null },
        durationSec = o.optLong("duration", -1), views = o.optLong("views", -1), ago = null, uploadedAt = null,
        live = o.optBoolean("live"), short = o.optBoolean("short"),
    )

    fun encodeHistory(list: List<HistoryEntry>): String = JSONArray().apply {
        list.forEach { put(JSONObject().put("v", videoJson(it.video)).put("pos", it.pos).put("dur", it.dur).put("at", it.at)) }
    }.toString()

    fun decodeHistory(text: String): List<HistoryEntry> = runCatching {
        val a = JSONArray(text)
        (0 until a.length()).mapNotNull { i ->
            val o = a.optJSONObject(i) ?: return@mapNotNull null
            val v = videoFrom(o.optJSONObject("v") ?: return@mapNotNull null)
            if (v.url.isBlank()) null
            else HistoryEntry(v, o.optDouble("pos", 0.0), o.optDouble("dur", 0.0), o.optLong("at"))
        }
    }.getOrDefault(emptyList())
}
