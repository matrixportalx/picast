package dev.oncu.picast

import android.content.Context
import android.net.Uri
import android.webkit.WebResourceResponse
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayInputStream
import java.io.File
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * Alan adi tabanli reklam / zararli yazilim engelleyici.
 *
 * - Gomulu liste: film sitelerinde sik gorulen reklam, pop-under ve izleme aglari.
 * - Indirilebilir liste: StevenBlack "unified hosts" (reklam + zararli yazilim).
 *   Uygulamanin ozel klasorune kaydedilir, istege bagli guncellenir.
 *
 * Bir alan adi engelliyse alt alan adlari da engellenir (ads.ornek.com -> ornek.com).
 */
object AdBlocker {
    const val HOSTS_URL = "https://raw.githubusercontent.com/StevenBlack/hosts/master/hosts"
    private const val HOSTS_FILE = "adblock-hosts.txt"

    @Volatile private var hosts: Set<String> = BUILTIN
    @Volatile var listSize: Int = BUILTIN.size
        private set
    val blockedCount = AtomicInteger(0)

    /** Uygulama acilisinda arka planda cagrilir: indirilmis liste varsa yukler. */
    suspend fun load(ctx: Context) = withContext(Dispatchers.IO) {
        val f = File(ctx.filesDir, HOSTS_FILE)
        if (f.exists()) runCatching { apply(parse(f.readText())) }
    }

    /** StevenBlack listesini indirir. Doner: listedeki alan adi sayisi. */
    suspend fun update(ctx: Context): Int = withContext(Dispatchers.IO) {
        val client = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .build()
        val text = client.newCall(Request.Builder().url(HOSTS_URL).build()).execute().use { r ->
            if (!r.isSuccessful) error("HTTP ${r.code}")
            r.body?.string() ?: error("Boş yanıt")
        }
        val parsed = parse(text)
        if (parsed.size < 1000) error("Liste geçersiz görünüyor")
        val f = File(ctx.filesDir, HOSTS_FILE)
        val tmp = File(ctx.filesDir, "$HOSTS_FILE.tmp")
        tmp.writeText(parsed.joinToString("\n"))
        tmp.renameTo(f)
        apply(parsed)
        listSize
    }

    private fun apply(downloaded: Set<String>) {
        hosts = HashSet<String>(downloaded.size + BUILTIN.size).apply { addAll(downloaded); addAll(BUILTIN) }
        listSize = hosts.size
    }

    /** "0.0.0.0 alan.com" satirlarini ya da duz alan adi satirlarini okur. */
    private fun parse(text: String): Set<String> {
        val out = HashSet<String>(120_000)
        text.lineSequence().forEach { raw ->
            val line = raw.substringBefore('#').trim()
            if (line.isEmpty()) return@forEach
            val parts = line.split(Regex("\\s+"))
            val host = (if (parts.size >= 2) parts[1] else parts[0]).lowercase()
            if (host.contains('.') && host != "localhost" && host != "0.0.0.0" &&
                !host.endsWith(".localdomain")) out.add(host)
        }
        return out
    }

    fun isBlocked(url: String): Boolean {
        val host = runCatching { Uri.parse(url).host }.getOrNull()?.lowercase() ?: return false
        return isBlockedHost(host)
    }

    fun isBlockedHost(host: String): Boolean {
        val set = hosts
        var h = host.trimEnd('.')
        while (true) {
            if (h in set) return true
            val dot = h.indexOf('.')
            if (dot < 0 || h.indexOf('.', dot + 1) < 0) return false   // "com" gibi tek parcaya inme
            h = h.substring(dot + 1)
        }
    }

    /** Engellenen istege bos yanit (sayfa hata vermeden devam eder). */
    fun emptyResponse(): WebResourceResponse {
        blockedCount.incrementAndGet()
        return WebResourceResponse("text/plain", "utf-8", 204, "Blocked", emptyMap(),
            ByteArrayInputStream(ByteArray(0)))
    }

    /** ornek.co.uk / www.ornek.com -> karsilastirma icin kaba "site" anahtari. */
    fun siteOf(host: String?): String {
        val parts = (host ?: "").lowercase().trimEnd('.').split('.').filter { it.isNotEmpty() }
        if (parts.size <= 2) return parts.joinToString(".")
        val sld = parts[parts.size - 2]
        val twoLevel = sld.length <= 3 && parts.last().length == 2   // com.tr, co.uk, gov.tr ...
        return parts.takeLast(if (twoLevel) 3 else 2).joinToString(".")
    }

    /**
     * Film sitelerinde sik gorulen reklam / pop-under / izleme aglari.
     * Video CDN'lerine dokunmamak icin yalnizca reklam amacli alan adlari.
     */
    private val BUILTIN: Set<String> by lazy { builtin() }   // lazy: ustteki alanlar bunu erken kullaniyor

    private fun builtin(): Set<String> = setOf(
        // Google reklam / izleme
        "doubleclick.net", "googlesyndication.com", "googleadservices.com", "adservice.google.com",
        "googletagservices.com", "pagead2.googlesyndication.com", "google-analytics.com",
        "googletagmanager.com", "imasdk.googleapis.com",
        // Pop-under / push / yonlendirme aglari
        "popads.net", "popcash.net", "propellerads.com", "propellerclick.com", "onclickads.net",
        "onclkds.com", "onclickalgo.com", "onclickperformance.com", "adsterra.com", "adsterratech.com",
        "highperformanceformat.com", "profitabledisplaynetwork.com", "effectiveratecpm.com",
        "effectivegatecpm.com", "highcpmgate.com", "highcpmrevenuegate.com", "toprevenuegate.com",
        "hilltopads.net", "hilltopads.com", "exoclick.com", "exosrv.com", "exdynsrv.com",
        "juicyads.com", "trafficjunky.net", "trafficstars.com", "tsyndicate.com", "clickadu.com",
        "clickaine.com", "adcash.com", "admaven.com", "ad-maven.com", "realsrv.com", "a-ads.com",
        "pushame.com", "pushnest.com", "richpush.co", "evadav.com", "monetag.com", "galaksion.com",
        "zeropark.com", "mgid.com", "revcontent.com", "taboola.com", "outbrain.com",
        "adskeeper.com", "adskeeper.co.uk", "bidvertiser.com", "yllix.com", "ylx-1.com",
        "ad.plus", "adnxs.com", "rubiconproject.com", "pubmatic.com", "openx.net", "criteo.com",
        "criteo.net", "amazon-adsystem.com", "smartadserver.com", "adform.net", "yieldmo.com",
        "popmyads.com", "popunder.net", "pemsrv.com",
        "acint.net", "adspyglass.com", "go.oclasrv.com", "oclasrv.com", "dolohen.com",
        "jads.co", "clickadilla.com", "adxadserv.com", "kadam.net", "wpadmngr.com",
        "displayvertising.com", "dtscout.com", "dtscdn.com", "betteradsystem.com",
        "aclickads.com", "admanmedia.com", "sexad.net", "plugrush.com", "twinrdsrv.com",
        "dsnextgen.com", "whos.amung.us", "histats.com", "statcounter.com", "mc.yandex.ru", "an.yandex.ru", "adfox.ru", "adriver.ru", "pushprofit.net",
        // Sahte "indir / guncelle" ve kripto madenci aglari
        "coinhive.com", "coin-hive.com", "authedmine.com", "crypto-loot.com", "cryptoloot.pro",
        "webminepool.com", "minero.cc", "jsecoin.com",
    )
}
