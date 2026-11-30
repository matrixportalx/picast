package dev.matrixportalx.picast

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit

class PiApi(private val cfg: () -> PiConfig) {
    private val client = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    /** yt-dlp cozumlemesi uzun surer; ayri bir istemci kullanilir. */
    private val slowClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(130, TimeUnit.SECONDS)
        .build()

    private val JSON = "application/json; charset=utf-8".toMediaType()

    data class Result(val ok: Boolean, val error: String = "", val data: JSONObject = JSONObject())

    private suspend fun request(
        path: String,
        body: JSONObject? = null,
        method: String = "GET",
        slow: Boolean = false,
    ): Result =
        withContext(Dispatchers.IO) {
            try {
                val c = cfg()
                val rb = Request.Builder().url(c.baseUrl + path)
                if (c.token.isNotBlank()) rb.header("Authorization", "Bearer ${c.token}")
                if (body != null) rb.post(body.toString().toRequestBody(JSON))
                else if (method == "POST") rb.post("{}".toRequestBody(JSON))
                val http = if (slow) slowClient else client
                http.newCall(rb.build()).execute().use { resp ->
                    val txt = resp.body?.string() ?: "{}"
                    val json = try { JSONObject(txt) } catch (e: Exception) { JSONObject() }
                    if (!resp.isSuccessful) {
                        Result(false, json.optString("error", "HTTP ${resp.code}"), json)
                    } else {
                        Result(true, "", json)
                    }
                }
            } catch (e: Exception) {
                Result(false, e.message ?: "Bağlantı hatası")
            }
        }

    suspend fun status(): Result = request("/api/media")
    suspend fun pairStart(): Result = request("/api/pair/start", JSONObject(), "POST")
    suspend fun pairFinish(code: String): Result =
        request("/api/pair/finish", JSONObject().put("code", code).put("name", Settings.name), "POST")

    /**
     * TV'de oynat (queue=false) ya da siraya ekle (queue=true; oynatici bossa hemen baslar).
     * audio: url yalnizca goruntu, ses ayri (YouTube); audios: ek ses parcalari (dublaj);
     * start: saniye, kaldigi yerden devam.
     */
    suspend fun play(
        url: String,
        title: String?,
        headers: Map<String, String>?,
        subs: org.json.JSONArray? = null,
        audio: JSONObject? = null,
        audios: org.json.JSONArray? = null,
        start: Double? = null,
        queue: Boolean = false,
    ): Result {
        val b = JSONObject().put("action", if (queue) "queue_add" else "play").put("url", url)
        if (subs != null && subs.length() > 0) b.put("subs", subs)
        if (audio != null) b.put("audio", audio)
        if (audios != null && audios.length() > 0) b.put("audios", audios)
        if (start != null && start > 0) b.put("start", start)
        if (!title.isNullOrBlank()) b.put("title", title)
        if (!headers.isNullOrEmpty()) {
            val h = JSONObject()
            headers.forEach { (k, v) -> h.put(k, v) }
            b.put("headers", h)
        }
        return request("/api/media", b, "POST")
    }

    suspend fun action(action: String, extra: JSONObject = JSONObject()): Result {
        val b = JSONObject().put("action", action)
        extra.keys().forEach { k -> b.put(k, extra.get(k)) }
        return request("/api/media", b, "POST")
    }

    suspend fun search(q: String): Result = request("/api/yt/search?q=" + java.net.URLEncoder.encode(q, "UTF-8"))

    /** Sayfa adresini Pi'deki yt-dlp ile cozdurur. */
    suspend fun extract(url: String): Result =
        request("/api/yt/extract?url=" + java.net.URLEncoder.encode(url, "UTF-8"), slow = true)
}
