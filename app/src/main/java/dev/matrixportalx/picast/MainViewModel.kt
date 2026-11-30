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
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

class MainViewModel(app: Application) : AndroidViewModel(app) {
    val snackbar = SnackbarHostState()
    val api = PiApi { Settings.config() }
    val appContext = app.applicationContext!!

    // ------------------------------------------------------------ Pi durumu (ekrana anlik yansir)
    var paired by mutableStateOf(Settings.isPaired()); private set
    var piOnline by mutableStateOf(false); private set
    var status by mutableStateOf<JSONObject?>(null); private set
    /** TV'ye gonderilen ama henuz baslamayan videonun basligi (mini oynaticida "hazirlaniyor"). */
    var pending by mutableStateOf<String?>(null); private set

    init {
        Subscriptions.init(app)
        refreshLoop()
        viewModelScope.launch { AdBlocker.load(appContext) }   // indirilmis engelleme listesi
    }

    /** Ayarlar ekrani eslestirme/kaydetme sonrasi cagirir. */
    fun refreshPaired() {
        paired = Settings.isPaired()
    }

    private fun refreshLoop() {
        viewModelScope.launch {
            while (true) {
                if (paired) {
                    val r = api.status()
                    piOnline = r.ok
                    if (r.ok) status = r.data
                } else piOnline = false
                delay(if (pending != null) 1000 else 2000)
            }
        }
    }

    val isPlaying: Boolean
        get() = status?.let { it.optBoolean("running") && !it.optBoolean("idle") } == true

    fun toast(msg: String) {
        viewModelScope.launch { snackbar.showSnackbar(msg) }
    }

    /** Ayar ekranindan suspend islemler cagrabilsin diye. */
    fun launch(block: suspend () -> Unit) {
        viewModelScope.launch { block() }
    }

    // ------------------------------------------------------------ oynatma
    fun playVideo(v: YouTube.Video) = playUrl(v.url, v.title, emptyMap())

    fun playUrl(
        url: String,
        title: String?,
        headers: Map<String, String>,
        kind: String = "",
        subs: List<FoundSub> = emptyList(),
    ) {
        if (!Settings.isPaired()) {
            toast("Önce TV ile eşleştir (⚙ Ayarlar)")
            return
        }
        viewModelScope.launch {
            pending = title?.ifBlank { null } ?: "Video"
            try {
                if (YouTube.isYouTube(url) && subs.isEmpty() && playYouTubeHere(url, title)) return@launch
                val h = headers.filterValues { it.isNotBlank() }
                val r = api.play(url, title, h, VideoSniffer.subsJson(subs))
                val extra = buildList {
                    if (kind.isNotBlank()) add(kind)
                    if (subs.isNotEmpty()) add("${subs.size} altyazı")
                }.joinToString(", ")
                toast(if (r.ok) "TV'ye gönderildi${if (extra.isNotBlank()) " ($extra)" else ""}" else "✗ ${r.error}")
            } finally {
                pending = null
            }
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
        val p = withContext(Dispatchers.IO) { runCatching { YouTube.resolve(url) }.getOrNull() } ?: return false
        val dubs = JSONArray().apply { p.dubs.forEach { put(YouTube.audioJson(it)) } }
        val name = title?.ifBlank { null } ?: p.title
        val r = if (p.audio == null) api.play(p.video, name, emptyMap())       // canli yayin (HLS)
        else api.play(
            p.video, name, mapOf("user_agent" to p.userAgent),
            YouTube.subsJson(p.subs), YouTube.audioJson(p.audio), dubs,
        )
        if (!r.ok) toast("✗ ${r.error}")
        else if (p.dubs.isNotEmpty()) toast("Türkçe dublaj var: Kumanda → Ses")
        return true
    }

    // ------------------------------------------------------------ kumanda
    fun action(action: String, extra: JSONObject = JSONObject()) {
        viewModelScope.launch {
            val r = api.action(action, extra)
            if (!r.ok) toast("✗ ${r.error}")
            else status = api.status().takeIf { it.ok }?.data ?: status   // dugmeye basinca hemen yansisin
        }
    }

    fun togglePause() = action("pause", JSONObject().put("value", status?.optBoolean("paused") != true))
    fun seekBy(sec: Int) = action("seek", JSONObject().put("sec", sec))
    fun seekTo(pos: Double) = action("seek_to", JSONObject().put("pos", pos))
    fun setVolume(v: Double) = action("volume_set", JSONObject().put("value", v))
    fun stop() = action("stop")
    fun selectTrack(type: String, id: Any) = action("track", JSONObject().put("type", type).put("id", id))

    // ------------------------------------------------------------ arama
    var query by mutableStateOf("")
    var searchItems by mutableStateOf<List<YouTube.Video>>(emptyList()); private set
    var searchLoading by mutableStateOf(false); private set
    var searchHasMore by mutableStateOf(false); private set
    private var searchPager: YouTube.Pager? = null

    fun search(q: String = query) {
        val text = q.trim()
        if (text.isBlank()) return
        viewModelScope.launch {
            searchLoading = true
            val r = withContext(Dispatchers.IO) { runCatching { YouTube.search(text) } }
            r.onSuccess {
                searchItems = it.items
                searchPager = it.pager
                searchHasMore = it.pager?.hasMore == true
                if (it.items.isEmpty()) toast("Sonuç yok")
            }.onFailure { toast("✗ Arama yapılamadı: ${it.message}") }
            searchLoading = false
        }
    }

    fun searchMore() {
        val p = searchPager ?: return
        if (searchLoading || !p.hasMore) return
        viewModelScope.launch {
            searchLoading = true
            withContext(Dispatchers.IO) { runCatching { p.loadMore() } }.onSuccess { more ->
                searchItems = (searchItems + more).distinctBy { it.url }
            }
            searchHasMore = p.hasMore
            searchLoading = false
        }
    }

    // ------------------------------------------------------------ abonelikler ve akis
    var subs by mutableStateOf(Subscriptions.all()); private set
    var feedItems by mutableStateOf<List<YouTube.Video>>(emptyList()); private set
    var feedLoading by mutableStateOf(false); private set
    private var feedLoadedAt = 0L

    /** null: abonelik akisi; aksi halde YouTube.KIOSKS kimligi. */
    var feedSource by mutableStateOf<String?>(null); private set
    var kioskItems by mutableStateOf<List<YouTube.Video>>(emptyList()); private set

    fun isSubscribed(url: String) = subs.any { Subscriptions.same(it.url, url) }

    fun subscribe(ch: YouTube.Channel) {
        Subscriptions.add(Sub(ch.url, ch.name, ch.avatar))
        subs = Subscriptions.all()
        feedLoadedAt = 0
        toast("${ch.name} kanalına abone olundu")
    }

    fun unsubscribe(url: String) {
        Subscriptions.remove(url)
        subs = Subscriptions.all()
        feedItems = feedItems.filterNot { it.channelUrl != null && Subscriptions.same(it.channelUrl, url) }
    }

    fun importSubscriptions(text: String) {
        val list = runCatching { Subscriptions.parseImport(text) }.getOrDefault(emptyList())
        if (list.isEmpty()) {
            toast("✗ Dosyada YouTube aboneliği bulunamadı")
            return
        }
        val n = Subscriptions.import(list)
        subs = Subscriptions.all()
        toast("$n yeni abonelik eklendi (toplam ${subs.size})")
        refreshFeed(force = true)
    }

    fun selectFeedSource(id: String?) {
        feedSource = id
        if (id == null) refreshFeed() else loadKiosk(id)
    }

    /** Abone olunan kanallarin son videolari (en yeni once). 10 dk'dan eskiyse ya da istenirse yenilenir. */
    fun refreshFeed(force: Boolean = false) {
        if (feedLoading) return
        if (!force && feedItems.isNotEmpty() && System.currentTimeMillis() - feedLoadedAt < 10 * 60_000) return
        val list = subs
        if (list.isEmpty()) {
            feedItems = emptyList()
            return
        }
        viewModelScope.launch {
            feedLoading = true
            val gate = Semaphore(6)
            val all = withContext(Dispatchers.IO) {
                list.map { s ->
                    async { gate.withPermit { runCatching { YouTube.feed(s.url) }.getOrDefault(emptyList()) } }
                }.awaitAll().flatten()
            }
            feedItems = all.distinctBy { it.url }.sortedByDescending { it.uploadedAt ?: 0L }.take(200)
            feedLoadedAt = System.currentTimeMillis()
            if (all.isEmpty()) toast("✗ Akış alınamadı (internet bağlantısı?)")
            feedLoading = false
        }
    }

    private fun loadKiosk(id: String) {
        viewModelScope.launch {
            feedLoading = true
            kioskItems = emptyList()
            withContext(Dispatchers.IO) { runCatching { YouTube.kiosk(id) } }
                .onSuccess { if (feedSource == id) kioskItems = it.items }
                .onFailure { toast("✗ Liste alınamadı: ${it.message}") }
            feedLoading = false
        }
    }

    // ------------------------------------------------------------ kanal sayfasi
    inner class ChannelPage(val url: String) {
        var channel by mutableStateOf<YouTube.Channel?>(null); private set
        var items by mutableStateOf<List<YouTube.Video>>(emptyList()); private set
        var loading by mutableStateOf(true); private set
        var hasMore by mutableStateOf(false); private set
        var error by mutableStateOf<String?>(null); private set
        private var pager: YouTube.Pager? = null

        init {
            viewModelScope.launch {
                withContext(Dispatchers.IO) { runCatching { YouTube.channel(url) } }
                    .onSuccess { (ch, list) ->
                        channel = ch
                        items = list.items
                        pager = list.pager
                        hasMore = list.pager?.hasMore == true
                    }
                    .onFailure { error = it.message ?: "Kanal açılamadı" }
                loading = false
            }
        }

        fun more() {
            val p = pager ?: return
            if (loading || !p.hasMore) return
            viewModelScope.launch {
                loading = true
                withContext(Dispatchers.IO) { runCatching { p.loadMore() } }
                    .onSuccess { m -> items = (items + m).distinctBy { it.url } }
                hasMore = p.hasMore
                loading = false
            }
        }
    }

    private val channelCache = mutableMapOf<String, ChannelPage>()
    fun channelPage(url: String): ChannelPage = channelCache.getOrPut(url) { ChannelPage(url) }
}
