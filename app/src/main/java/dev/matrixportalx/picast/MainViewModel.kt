package dev.matrixportalx.picast

import android.app.Application
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

class MainViewModel(app: Application) : AndroidViewModel(app) {
    val snackbar = SnackbarHostState()
    val api = PiApi { Settings.config() }
    val appContext = app.applicationContext
    var status: JSONObject? = null
    var searchResults by mutableStateOf<List<JSONObject>>(emptyList())

    init {
        refreshLoop()
        viewModelScope.launch { AdBlocker.load(appContext) }   // indirilmis engelleme listesi
    }

    private fun refreshLoop() {
        viewModelScope.launch {
            while (true) {
                val r = api.status()
                if (r.ok) status = r.data
                delay(2000)
            }
        }
    }

    fun toast(msg: String) {
        viewModelScope.launch { snackbar.showSnackbar(msg) }
    }

    /** Ayar ekranindan suspend islemler cagrabilsin diye. */
    fun launch(block: suspend () -> Unit) {
        viewModelScope.launch { block() }
    }

    fun playUrl(
        url: String,
        title: String?,
        headers: Map<String, String>,
        kind: String = "",
        subs: List<FoundSub> = emptyList(),
    ) {
        if (!Settings.isPaired()) {
            toast("Önce eşleştirme yap (⚙ ayarlar)")
            return
        }
        viewModelScope.launch {
            if (YouTube.isYouTube(url) && subs.isEmpty() && playYouTubeHere(url, title)) return@launch
            val h = headers.filterValues { it.isNotBlank() }
            val r = api.play(url, title, h, VideoSniffer.subsJson(subs))
            val extra = buildList {
                if (kind.isNotBlank()) add(kind)
                if (subs.isNotEmpty()) add("${subs.size} altyazı")
            }.joinToString(", ")
            toast(if (r.ok) "TV'ye gönderildi${if (extra.isNotBlank()) " ($extra)" else ""}" else "✗ ${r.error}")
        }
    }

    /** Telefon ev Wi-Fi'sinde mi? YouTube adresleri isteyen IP'ye bagli; mobil veride Pi acamaz. */
    private fun onWifi(): Boolean {
        val cm = appContext.getSystemService(ConnectivityManager::class.java) ?: return false
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
    }

    /**
     * YouTube videosunu telefonda cozup Pi'ye hazir adreslerle gonderir.
     * false: telefonda cozulemedi (mobil veri, canli yayin, hata) -> cagiran Pi'nin yt-dlp'sine birakir.
     */
    private suspend fun playYouTubeHere(url: String, title: String?): Boolean {
        if (!onWifi()) return false
        toast("Çözülüyor…")
        val p = withContext(Dispatchers.IO) { runCatching { YouTube.resolve(url) }.getOrNull() } ?: return false
        val dubs = JSONArray().apply { p.dubs.forEach { put(YouTube.audioJson(it)) } }
        val r = api.play(
            p.video, title?.ifBlank { null } ?: p.title, mapOf("user_agent" to p.userAgent),
            YouTube.subsJson(p.subs), YouTube.audioJson(p.audio), dubs,
        )
        val extra = buildList {
            if (p.dubs.isNotEmpty()) add("Türkçe dublaj var")
            if (p.subs.isNotEmpty()) add("${p.subs.size} altyazı")
        }.joinToString(", ")
        toast(if (r.ok) "TV'ye gönderildi${if (extra.isNotBlank()) " ($extra)" else ""}" else "✗ ${r.error}")
        return true
    }

    fun action(action: String, extra: JSONObject = JSONObject()) {
        viewModelScope.launch {
            val r = api.action(action, extra)
            if (!r.ok) toast("✗ ${r.error}")
        }
    }

    fun togglePause() {
        val paused = status?.optBoolean("paused") == true
        action("pause", JSONObject().put("value", !paused))
    }

    fun search(q: String) {
        if (q.isBlank()) return
        viewModelScope.launch {
            toast("Aranıyor…")
            // Once telefonda (hizli); olmazsa Pi'deki yt-dlp aramasi
            val here = withContext(Dispatchers.IO) { runCatching { YouTube.search(q) }.getOrNull() }
            if (here != null) {
                searchResults = here.map {
                    JSONObject().put("title", it.title).put("channel", it.channel)
                        .put("duration", it.durationSec).put("url", it.url)
                }
                if (searchResults.isEmpty()) toast("Sonuç yok")
                return@launch
            }
            val r = api.search(q)
            if (r.ok) {
                val arr = r.data.optJSONArray("results") ?: return@launch
                searchResults = (0 until arr.length()).map { arr.getJSONObject(it) }
                if (searchResults.isEmpty()) toast("Sonuç yok")
            } else toast("✗ ${r.error}")
        }
    }
}
