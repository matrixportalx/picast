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
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** Uygulama on planda mi? (Android arka plandan on plan servisi baslatmaya izin vermez.) */
object AppState {
    @Volatile var foreground = false
}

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
    /** Bildirim izni istenmeli mi (Android 13+, ilk oynatmada bir kez). */
    var askNotifications by mutableStateOf(false)

    // ------------------------------------------------------------ tercihler (Ayarlar'dan degisir)
    var hideShorts by mutableStateOf(false); private set
    var compactList by mutableStateOf(false); private set
    var historyEnabled by mutableStateOf(true); private set
    var update by mutableStateOf<Updates.Release?>(null)

    val appVersion: String = runCatching {
        app.packageManager.getPackageInfo(app.packageName, 0).versionName
    }.getOrNull() ?: "?"


    fun updateHideShorts(v: Boolean) { Library.hideShorts = v; hideShorts = v }
    fun updateCompactList(v: Boolean) { Library.compactList = v; compactList = v }
    fun updateHistoryEnabled(v: Boolean) { Library.historyEnabled = v; historyEnabled = v }

    /** Shorts gizleme tercihi uygulanmis liste. */
    fun visible(list: List<YouTube.Video>) = if (hideShorts) list.filterNot { it.short } else list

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
                    if (r.ok) {
                        status = r.data
                        if (isPlaying && AppState.foreground) TvService.start(appContext)
                    }
                } else piOnline = false
                delay(if (!AppState.foreground) 10_000 else if (pending != null) 1000 else 2000)
            }
        }
    }

    val isPlaying: Boolean
        get() = status?.let { it.optBoolean("running") && !it.optBoolean("idle") } == true

    val queueTitles: List<String>
        get() {
            val a = status?.optJSONArray("queue") ?: return emptyList()
            return (0 until a.length()).map { a.optJSONObject(it)?.optString("title").orEmpty() }
        }

    fun toast(msg: String) {
        viewModelScope.launch { snackbar.showSnackbar(msg) }
    }

    /** Ayar ekranindan suspend islemler cagrabilsin diye. */
    fun launch(block: suspend () -> Unit) {
        viewModelScope.launch { block() }
    }

    // ------------------------------------------------------------ oynatma
    /**
     * YouTube videosunu TV'de oynatir ya da siraya ekler. Yarida kalmissa kaldigi yerden baslar
     * (resume=false: bastan).
     */
    fun playVideo(v: YouTube.Video, queue: Boolean = false, resume: Boolean = true) {
        if (!checkPaired()) return
        val start = if (!queue && resume) Library.historyFor(v.url)?.takeIf { it.resumable }?.let { it.pos - 3 } else null
        viewModelScope.launch {
            if (!queue) pending = v.title
            try {
                val ok = sendYouTube(v.url, v.title, start, queue)
                if (ok) {
                    NowPlaying.byTitle[v.title] = v
                    if (!queue) {
                        NowPlaying.video = v
                        Library.touch(v)
                        history = Library.history()
                        afterPlay()
                    }
                    if (queue) toast("Sıraya eklendi: ${v.title.take(40)}")
                    else if (start != null) toast("Kaldığın yerden: ${clock(start)}")
                }
            } finally {
                if (!queue) pending = null
            }
        }
    }

    /** Listenin ilkini oynatir, kalanini (en fazla 50) arka planda cozup siraya ekler. */
    fun playAll(list: List<YouTube.Video>) {
        val items = visible(list).filterNot { it.live }.take(50)
        if (items.isEmpty() || !checkPaired()) return
        playVideo(items.first(), resume = false)
        if (items.size == 1) return
        viewModelScope.launch {
            delay(1500)
            var n = 0
            for (v in items.drop(1)) {
                if (sendYouTube(v.url, v.title, null, queue = true)) {
                    NowPlaying.byTitle[v.title] = v
                    n++
                }
            }
            toast("$n video sıraya eklendi")
        }
    }

    fun playUrl(
        url: String,
        title: String?,
        headers: Map<String, String>,
        kind: String = "",
        subs: List<FoundSub> = emptyList(),
    ) {
        if (!checkPaired()) return
        viewModelScope.launch {
            pending = title?.ifBlank { null } ?: "Video"
            try {
                if (YouTube.isYouTube(url) && subs.isEmpty()) {
                    if (sendYouTube(url, title, null, false)) afterPlay()
                    return@launch
                }
                val h = headers.filterValues { it.isNotBlank() }
                val r = api.play(url, title, h, VideoSniffer.subsJson(subs))
                val extra = buildList {
                    if (kind.isNotBlank()) add(kind)
                    if (subs.isNotEmpty()) add("${subs.size} altyazı")
                }.joinToString(", ")
                if (r.ok) afterPlay()
                toast(if (r.ok) "TV'ye gönderildi${if (extra.isNotBlank()) " ($extra)" else ""}" else "✗ ${r.error}")
            } finally {
                pending = null
            }
        }
    }

    private fun checkPaired(): Boolean {
        if (Settings.isPaired()) return true
        toast("Önce TV ile eşleştir (⚙ Ayarlar)")
        return false
    }

    private fun afterPlay() {
        if (AppState.foreground) TvService.start(appContext)
        if (android.os.Build.VERSION.SDK_INT >= 33 && !Library.notificationsAsked) askNotifications = true
    }

    /** Telefon ev Wi-Fi'sinde mi? YouTube adresleri isteyen IP'ye bagli; mobil veride Pi acamaz. */
    private fun onWifi(): Boolean {
        val cm = appContext.getSystemService(ConnectivityManager::class.java) ?: return false
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
    }

    /**
     * YouTube videosunu telefonda cozup Pi'ye hazir adreslerle gonderir; olmazsa (mobil veri,
     * hata) sayfa adresini gonderir, Pi kendi yt-dlp'siyle cozer (yavas).
     */
    private suspend fun sendYouTube(url: String, title: String?, start: Double?, queue: Boolean): Boolean {
        val p = if (onWifi()) withContext(Dispatchers.IO) { runCatching { YouTube.resolve(url) }.getOrNull() } else null
        val name = title?.ifBlank { null } ?: p?.title
        val r = when {
            p == null -> api.play(url, name, emptyMap(), start = start, queue = queue)
            p.audio == null -> api.play(p.video, name, emptyMap(), start = start, queue = queue)   // canli (HLS)
            else -> api.play(
                p.video, name, mapOf("user_agent" to p.userAgent), YouTube.subsJson(p.subs),
                YouTube.audioJson(p.audio), JSONArray().apply { p.dubs.forEach { put(YouTube.audioJson(it)) } },
                start, queue,
            )
        }
        if (!r.ok) {
            toast("✗ ${r.error}")
            return false
        }
        if (!queue && p != null && p.dubs.isNotEmpty()) toast("Türkçe dublaj var: Kumanda → Ses")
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
    fun next() = action("next")
    fun selectTrack(type: String, id: Any) = action("track", JSONObject().put("type", type).put("id", id))
    fun removeFromQueue(i: Int) = action("queue_remove", JSONObject().put("index", i))
    fun clearQueue() = action("queue_clear")

    // ------------------------------------------------------------ arama
    var query by mutableStateOf("")
    var searchFilter by mutableStateOf(YouTube.SEARCH_FILTERS.first().first); private set
    var searchItems by mutableStateOf<List<YouTube.Video>>(emptyList()); private set
    var searchChannels by mutableStateOf<List<YouTube.ChannelItem>>(emptyList()); private set
    var searchPlaylists by mutableStateOf<List<YouTube.PlaylistItem>>(emptyList()); private set
    var searchLoading by mutableStateOf(false); private set
    var searchHasMore by mutableStateOf(false); private set
    var searched by mutableStateOf(false); private set
    var suggestions by mutableStateOf<List<String>>(emptyList()); private set
    var recentSearches by mutableStateOf<List<String>>(emptyList()); private set
    private var searchPager: YouTube.Pager? = null
    private var suggestJob: Job? = null

    /** Yazarken oneriler (250 ms bekleyerek; her harfte istek atmaz). */
    fun onQueryChange(q: String) {
        query = q
        suggestJob?.cancel()
        if (q.isBlank() || q.startsWith("http")) {
            suggestions = emptyList()
            return
        }
        suggestJob = viewModelScope.launch {
            delay(250)
            suggestions = withContext(Dispatchers.IO) { runCatching { YouTube.suggestions(q) }.getOrDefault(emptyList()) }
        }
    }

    fun setFilter(f: String) {
        searchFilter = f
        if (searched) search()
    }

    fun search(q: String = query) {
        val text = q.trim()
        if (text.isBlank()) return
        query = text
        suggestJob?.cancel()
        suggestions = emptyList()
        Library.addSearch(text)
        recentSearches = Library.recentSearches()
        viewModelScope.launch {
            searchLoading = true
            searched = true
            val f = searchFilter
            withContext(Dispatchers.IO) { runCatching { YouTube.search(text, f) } }
                .onSuccess {
                    searchItems = it.items
                    searchChannels = it.channels
                    searchPlaylists = it.playlists
                    searchPager = it.pager
                    searchHasMore = it.pager?.hasMore == true
                }.onFailure { toast("✗ Arama yapılamadı: ${it.message}") }
            searchLoading = false
        }
    }

    fun searchMore() {
        val p = searchPager ?: return
        if (searchLoading || !p.hasMore) return
        viewModelScope.launch {
            searchLoading = true
            withContext(Dispatchers.IO) { runCatching { p.loadMorePage() } }.onSuccess { m ->
                searchItems = (searchItems + m.items).distinctBy { it.url }
                searchChannels = (searchChannels + m.channels).distinctBy { it.url }
                searchPlaylists = (searchPlaylists + m.playlists).distinctBy { it.url }
            }
            searchHasMore = p.hasMore
            searchLoading = false
        }
    }

    fun forgetSearch(q: String) {
        Library.removeSearch(q)
        recentSearches = Library.recentSearches()
    }

    // ------------------------------------------------------------ gecmis
    var history by mutableStateOf<List<HistoryEntry>>(emptyList()); private set

    fun refreshHistory() {
        history = Library.history()
    }

    fun removeHistory(url: String) {
        Library.removeHistory(url)
        refreshHistory()
    }

    fun clearHistory() {
        Library.clearHistory()
        Library.clearSearches()
        refreshHistory()
        recentSearches = emptyList()
        toast("Geçmiş temizlendi")
    }

    // ------------------------------------------------------------ favori sayfalar
    var favorites by mutableStateOf<List<Fav>>(emptyList()); private set

    fun isFavorite(url: String) = favorites.any { Favorites.same(it.url, url) }

    fun addFavorite(url: String, title: String) {
        if (Favorites.add(url, title)) {
            favorites = Favorites.all()
            toast("Favorilere eklendi")
        } else toast("✗ Bu adres favoriye eklenemez (yalnızca http/https)")
    }

    fun removeFavorite(url: String) {
        Favorites.remove(url)
        favorites = Favorites.all()
    }

    fun renameFavorite(url: String, title: String) {
        Favorites.rename(url, title)
        favorites = Favorites.all()
    }

    // ------------------------------------------------------------ abonelikler ve akis
    var subs by mutableStateOf<List<Sub>>(emptyList()); private set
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
        viewModelScope.launch { fillAvatars() }
    }

    /** Ice aktarilan aboneliklerde kanal resmi yok; arka planda yavasca tamamlar. */
    private suspend fun fillAvatars() {
        val missing = Subscriptions.all().filter { it.avatar == null }.take(40)
        for (s in missing) {
            val ch = withContext(Dispatchers.IO) { runCatching { YouTube.channelHeader(s.url) }.getOrNull() } ?: continue
            if (ch.avatar != null) Subscriptions.add(s.copy(avatar = ch.avatar, name = s.name.ifBlank { ch.name }))
            delay(300)
        }
        if (missing.isNotEmpty()) subs = Subscriptions.all()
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
            feedItems = all.distinctBy { it.url }.sortedByDescending { it.uploadedAt ?: 0L }.take(300)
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

    // ------------------------------------------------------------ guncelleme
    fun checkUpdates(force: Boolean) {
        if (!force && (!Library.checkUpdates || System.currentTimeMillis() - Library.lastUpdateCheck < 12 * 3600_000L)) return
        viewModelScope.launch {
            val r = withContext(Dispatchers.IO) { runCatching { Updates.check(appVersion) } }
            Library.lastUpdateCheck = System.currentTimeMillis()
            r.onSuccess {
                update = it
                if (it == null && force) toast("PiCast güncel ($appVersion)")
            }.onFailure { if (force) toast("✗ Denetlenemedi: ${it.message}") }
        }
    }

    // ------------------------------------------------------------ sayfalar (kanal, liste, ayrinti)
    /** Sayfali liste: ilk yukleme + "daha fazla". */
    abstract inner class PagedPage<H>(private val load: () -> Pair<H, YouTube.Listing>) {
        var header by mutableStateOf<H?>(null); private set
        var items by mutableStateOf<List<YouTube.Video>>(emptyList()); private set
        var loading by mutableStateOf(true); private set
        var hasMore by mutableStateOf(false); private set
        var error by mutableStateOf<String?>(null); private set
        private var pager: YouTube.Pager? = null

        init {
            viewModelScope.launch {
                withContext(Dispatchers.IO) { runCatching { load() } }
                    .onSuccess { (h, list) ->
                        header = h
                        items = list.items
                        pager = list.pager
                        hasMore = list.pager?.hasMore == true
                    }
                    .onFailure { error = it.message ?: "Açılamadı" }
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

    inner class ChannelPage(url: String) : PagedPage<YouTube.Channel>({ YouTube.channel(url) })
    inner class PlaylistPage(url: String) : PagedPage<YouTube.PlaylistHeader>({ YouTube.playlist(url) })

    inner class DetailsPage(val url: String) {
        var details by mutableStateOf<YouTube.Details?>(null); private set
        var error by mutableStateOf<String?>(null); private set

        init {
            viewModelScope.launch {
                withContext(Dispatchers.IO) { runCatching { YouTube.details(url) } }
                    .onSuccess { details = it }
                    .onFailure { error = it.message ?: "Video açılamadı" }
            }
        }
    }

    private val pages = mutableMapOf<String, Any>()
    fun channelPage(url: String) = pages.getOrPut("c:$url") { ChannelPage(url) } as ChannelPage
    fun playlistPage(url: String) = pages.getOrPut("p:$url") { PlaylistPage(url) } as PlaylistPage
    fun detailsPage(url: String) = pages.getOrPut("d:$url") { DetailsPage(url) } as DetailsPage

    // Tum durumlar tanimlandiktan SONRA (Kotlin ozellikleri sirayla kurar)
    init {
        Subscriptions.init(app)
        Library.init(app)
        Favorites.init(app)
        favorites = Favorites.all()
        hideShorts = Library.hideShorts
        compactList = Library.compactList
        historyEnabled = Library.historyEnabled
        subs = Subscriptions.all()
        history = Library.history()
        recentSearches = Library.recentSearches()
        refreshLoop()
        viewModelScope.launch { AdBlocker.load(appContext) }   // indirilmis engelleme listesi
        viewModelScope.launch { delay(3000); checkUpdates(force = false) }
        viewModelScope.launch { delay(5000); fillAvatars() }
    }
}
