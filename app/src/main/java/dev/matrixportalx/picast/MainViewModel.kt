package dev.matrixportalx.picast

import android.app.Application
import androidx.compose.material3.SnackbarHostState
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject

class MainViewModel(app: Application) : AndroidViewModel(app) {
    val snackbar = SnackbarHostState()
    val api = PiApi { Settings.config() }
    val appContext = app.applicationContext
    var status: JSONObject? = null
    var searchResults: List<JSONObject> = emptyList()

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
            val h = headers.filterValues { it.isNotBlank() }
            val r = api.play(url, title, h, VideoSniffer.subsJson(subs))
            val extra = buildList {
                if (kind.isNotBlank()) add(kind)
                if (subs.isNotEmpty()) add("${subs.size} altyazı")
            }.joinToString(", ")
            toast(if (r.ok) "TV'ye gönderildi${if (extra.isNotBlank()) " ($extra)" else ""}" else "✗ ${r.error}")
        }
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
            val r = api.search(q)
            if (r.ok) {
                val arr = r.data.optJSONArray("results") ?: return@launch
                searchResults = (0 until arr.length()).map { arr.getJSONObject(it) }
                if (searchResults.isEmpty()) toast("Sonuç yok")
            } else toast("✗ ${r.error}")
        }
    }
}
