package dev.matrixportalx.picast

import okhttp3.OkHttpClient
import okhttp3.RequestBody.Companion.toRequestBody
import org.schabi.newpipe.extractor.Image
import org.schabi.newpipe.extractor.InfoItem
import org.schabi.newpipe.extractor.ListExtractor
import org.schabi.newpipe.extractor.MediaFormat
import org.schabi.newpipe.extractor.Page
import org.schabi.newpipe.extractor.channel.ChannelInfo
import org.schabi.newpipe.extractor.channel.tabs.ChannelTabInfo
import org.schabi.newpipe.extractor.channel.tabs.ChannelTabs
import org.schabi.newpipe.extractor.feed.FeedInfo
import org.schabi.newpipe.extractor.kiosk.KioskInfo
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import org.schabi.newpipe.extractor.localization.ContentCountry
import org.schabi.newpipe.extractor.localization.Localization
import org.schabi.newpipe.extractor.search.SearchInfo
import org.schabi.newpipe.extractor.services.youtube.YoutubeParsingHelper
import org.schabi.newpipe.extractor.services.youtube.linkHandler.YoutubeSearchQueryHandlerFactory
import org.schabi.newpipe.extractor.stream.AudioStream
import org.schabi.newpipe.extractor.stream.AudioTrackType
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import org.schabi.newpipe.extractor.stream.StreamType
import org.schabi.newpipe.extractor.stream.SubtitlesStream
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import org.schabi.newpipe.extractor.downloader.Request as NpRequest
import org.schabi.newpipe.extractor.downloader.Response as NpResponse

/**
 * YouTube'u telefonda NewPipeExtractor ile cozer: arama ve oynatma adresleri.
 *
 * Pi 3'te yt-dlp bir videoyu 40-80 sn'de cozuyor; telefonda birkac saniye suruyor.
 * Pi'ye dogrudan video + ses adresleri gonderilir, Pi yalnizca oynatir.
 * Not: YouTube adresleri isteyen IP'ye bagli; telefon Pi ile ayni ev agindan
 * (ayni dis IP) cikmali. Mobil veride Pi'nin kendi cozumlemesine dusulur.
 */
object YouTube {
    private const val UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:140.0) Gecko/20100101 Firefox/140.0"
    private val YT_RE = Regex("""^https?://(?:(?:www|m|music)\.)?(?:youtube\.com/(?:watch|shorts/|live/)|youtu\.be/)""")

    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    private object Dl : Downloader() {
        override fun execute(request: NpRequest): NpResponse {
            val body = request.dataToSend()?.toRequestBody()
            val b = okhttp3.Request.Builder()
                .url(request.url())
                .method(request.httpMethod(), body)
                .header("User-Agent", UA)
            request.headers().forEach { (k, values) ->
                b.removeHeader(k)
                values.forEach { b.addHeader(k, it) }
            }
            http.newCall(b.build()).execute().use { r ->
                if (r.code == 429) throw ReCaptchaException("reCaptcha istendi", request.url())
                return NpResponse(r.code, r.message, r.headers.toMultimap(), r.body?.string(), r.request.url.toString())
            }
        }
    }

    @Volatile private var ready = false

    private fun init() {
        if (ready) return
        synchronized(this) {
            if (!ready) {
                NewPipe.init(Dl, Localization("tr", "TR"), ContentCountry("TR"))
                ready = true
            }
        }
    }

    fun isYouTube(url: String): Boolean = YT_RE.containsMatchIn(url.trim())

    // ---------------------------------------------------------------- listeler
    // Asagidaki fonksiyonlarin hepsi ag islemi yapar: IO thread'inde cagir.

    /** Listelerde gosterilen video. */
    data class Video(
        val url: String,
        val title: String,
        val channel: String,
        val channelUrl: String?,
        val thumb: String?,
        val durationSec: Long,
        val views: Long,
        val ago: String?,
        val uploadedAt: Long?,      // epoch ms; akis siralamasi icin
        val live: Boolean,
    )

    data class Channel(
        val url: String,
        val name: String,
        val avatar: String?,
        val banner: String?,
        val subscribers: Long,
    )

    /** Devami olan liste ("daha fazla yukle"). */
    class Pager internal constructor(
        private var next: Page?,
        private val more: (Page) -> ListExtractor.InfoItemsPage<InfoItem>,
    ) {
        val hasMore: Boolean get() = next != null
        fun loadMore(): List<Video> {
            val p = next ?: return emptyList()
            val page = more(p)
            next = page.nextPage?.takeIf { page.hasNextPage() }
            return toVideos(page.items)
        }
    }

    data class Listing(val items: List<Video>, val pager: Pager?)

    /** Kucuk resimlerden listeye uygun boyuttakini secer (cok buyuk olani indirme). */
    private fun pickImage(images: List<Image>?, want: Int = 360): String? {
        if (images.isNullOrEmpty()) return null
        val known = images.filter { it.height > 0 }
        if (known.isEmpty()) return images.first().url
        return (known.filter { it.height >= want }.minByOrNull { it.height } ?: known.maxByOrNull { it.height })?.url
    }

    private fun toVideos(items: List<InfoItem>): List<Video> = items.filterIsInstance<StreamInfoItem>().map { s ->
        val at = runCatching { s.uploadDate?.instant?.toEpochMilli() }.getOrNull()
        Video(
            url = s.url,
            title = s.name.orEmpty(),
            channel = s.uploaderName.orEmpty(),
            channelUrl = s.uploaderUrl,
            thumb = pickImage(s.thumbnails),
            durationSec = s.duration,
            views = s.viewCount,
            ago = s.textualUploadDate?.takeIf { it.isNotBlank() && !it.first().isDigit() } ?: at?.let { agoText(it) },
            uploadedAt = at,
            live = s.streamType == StreamType.LIVE_STREAM || s.streamType == StreamType.AUDIO_LIVE_STREAM,
        )
    }

    /** "3 saat önce" gibi; RSS akisi tarih metni vermiyor. */
    fun agoText(epochMs: Long): String {
        val s = (System.currentTimeMillis() - epochMs) / 1000
        return when {
            s < 60 -> "az önce"
            s < 3600 -> "${s / 60} dakika önce"
            s < 86400 -> "${s / 3600} saat önce"
            s < 7 * 86400 -> "${s / 86400} gün önce"
            s < 30 * 86400 -> "${s / (7 * 86400)} hafta önce"
            s < 365 * 86400 -> "${s / (30 * 86400)} ay önce"
            else -> "${s / (365 * 86400)} yıl önce"
        }
    }

    fun search(q: String): Listing {
        init()
        val yt = ServiceList.YouTube
        val handler = yt.searchQHFactory.fromQuery(q, listOf(YoutubeSearchQueryHandlerFactory.VIDEOS), "")
        val info = SearchInfo.getInfo(yt, handler)
        return Listing(toVideos(info.relatedItems), Pager(info.nextPage) { SearchInfo.getMoreItems(yt, handler, it) })
    }

    /** Kanal bilgisi ve "Videolar" sekmesi. */
    fun channel(url: String): Pair<Channel, Listing> {
        init()
        val yt = ServiceList.YouTube
        val info = ChannelInfo.getInfo(yt, url)
        val ch = Channel(
            url = info.url, name = info.name.orEmpty(), avatar = pickImage(info.avatars, 176),
            banner = pickImage(info.banners, 300), subscribers = info.subscriberCount,
        )
        val tab = info.tabs.firstOrNull { ChannelTabs.VIDEOS in it.contentFilters } ?: return ch to Listing(emptyList(), null)
        val t = ChannelTabInfo.getInfo(yt, tab)
        return ch to Listing(toVideos(t.relatedItems), Pager(t.nextPage) { ChannelTabInfo.getMoreItems(yt, tab, it) })
    }

    /** Kanalin son videolari (YouTube RSS; hizli ve hafif, abonelik akisi icin). */
    fun feed(channelUrl: String): List<Video> {
        init()
        return toVideos(FeedInfo.getInfo(ServiceList.YouTube, channelUrl).relatedItems)
    }

    /**
     * YouTube'un kesfet listeleri. 2026-11'de (v0.27.1) yalnizca bu ikisi icerik donduruyor;
     * trending_music / trending_movies_and_shows bos, trending_podcasts_episodes hata veriyor.
     */
    val KIOSKS = listOf(
        "trending_gaming" to "Oyun",
        "live" to "Canlı",
    )

    fun kiosk(id: String): Listing {
        init()
        val ex = ServiceList.YouTube.kioskList.getExtractorById(id, null)
        ex.fetchPage()
        val info = KioskInfo.getInfo(ex)
        return Listing(toVideos(info.relatedItems), null)
    }

    data class Track(val url: String, val lang: String?, val title: String)
    data class Sub(val url: String, val lang: String, val title: String)
    data class Play(
        val title: String,
        val video: String,
        val audio: Track?,          // null: video adresi sesi de iceriyor (canli yayin HLS)
        val dubs: List<Track>,
        val subs: List<Sub>,
        val userAgent: String,
    )

    private val LANG_NAMES = mapOf("tr" to "Türkçe", "en" to "İngilizce")
    private fun langName(l: String?) = LANG_NAMES[l] ?: l?.uppercase().orEmpty()

    /**
     * Videoyu cozer; Pi 3'un oynatabilecegi bir secim yoksa (canli yayin, H.264 yok) null.
     * Ag islemi yapar: IO thread'inde cagir.
     */
    fun resolve(url: String): Play? {
        init()
        val info = StreamInfo.getInfo(ServiceList.YouTube, url)
        if (info.streamType == StreamType.LIVE_STREAM || info.streamType == StreamType.AUDIO_LIVE_STREAM) {
            // Canli yayin: HLS ana listesi olduğu gibi gonderilir; mpv H.264 kalitelerden
            // 720p'yi secer (prefer-h264.lua), ses/goruntu uyumunu kendisi saglar (~10 sn).
            // Video ve ses listelerini ayri ayri EDL ile birlestirmek 4 sn'de aciliyor ama
            // ~1.5 sn dudak kaymasi yapiyor (2026-11-30 Pi testi).
            val hls = info.hlsUrl?.takeIf { it.isNotBlank() } ?: return null
            return Play(info.name.orEmpty(), hls, null, emptyList(), emptyList(), UA)
        }
        if (info.streamType != StreamType.VIDEO_STREAM && info.streamType != StreamType.POST_LIVE_STREAM) return null

        // Pi 3 donanimi yalnizca H.264 cozer: avc1, en fazla 720p/30fps
        val video = info.videoOnlyStreams
            .filter {
                it.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP && it.isUrl &&
                    (it.codec ?: "").startsWith("avc1") && it.height in 1..720 && it.fps <= 30
            }
            .maxWithOrNull(compareBy<org.schabi.newpipe.extractor.stream.VideoStream>({ it.height }, { it.bitrate }))
            ?: return null

        val audios = info.audioStreams.filter {
            it.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP && it.isUrl && it.format == MediaFormat.M4A
        }
        fun best(list: List<AudioStream>) = list.maxByOrNull { it.averageBitrate }
        val audio = best(audios.filter { it.audioTrackType == AudioTrackType.ORIGINAL })
            ?: best(audios.filter { it.audioTrackType == null })
            ?: best(audios)
            ?: return null
        // Tek ses parcali videolarda YouTube dili bildirmiyor. Otomatik (konusma tanima)
        // altyazisi tek dildeyse konusulan dil odur; cok dilliyse (dublajli videolar) belirsiz.
        val asrLangs = info.subtitles.filter { it.isAutoGenerated }
            .map { it.languageTag.substringBefore('-').lowercase() }.distinct()
        val lang = (audio.audioLocale ?: info.languageInfo)?.language?.takeIf { it.isNotBlank() }
            ?: asrLangs.singleOrNull()

        val dubs = if (lang == "tr") emptyList() else listOfNotNull(
            best(audios.filter { it.audioTrackType == AudioTrackType.DUBBED && it.audioLocale?.language == "tr" })
        ).map { Track(it.content, "tr", "Türkçe (dublaj)") }

        return Play(
            title = info.name.orEmpty(),
            video = video.content,
            audio = Track(audio.content, lang, if (lang != null) "${langName(lang)} (asıl)" else "Asıl ses"),
            dubs = dubs,
            subs = pickSubs(info.subtitles, lang),
            userAgent = if (YoutubeParsingHelper.isVisionOsStreamingUrl(video.content))
                YoutubeParsingHelper.getVisionOsUserAgent(null) else UA,
        )
    }

    /**
     * Turkce, Ingilizce ve videonun asil dilindeki altyazilar (her dilde elle yazilmis olan
     * tercih edilir). Hangisinin acilacagina Pi karar verir: sesle ayni dildeki ya da ses
     * Turkceyse hicbiri acilmaz. NewPipe TTML verir; mpv okuyabilsin diye VTT istenir.
     */
    private fun pickSubs(all: List<SubtitlesStream>, audioLang: String?): List<Sub> {
        val wanted = listOfNotNull("tr", "en", audioLang).distinct()
        return wanted.mapNotNull { l ->
            all.filter { it.isUrl && it.languageTag.substringBefore('-').lowercase() == l }
                .minByOrNull { if (it.isAutoGenerated) 1 else 0 }
                ?.let { s ->
                    val u = if (s.content.contains("fmt=")) s.content.replace(Regex("fmt=[a-z0-9]+"), "fmt=vtt")
                    else s.content + "&fmt=vtt"
                    Sub(u, l, langName(l) + if (s.isAutoGenerated) " (otomatik)" else "")
                }
        }
    }

    fun audioJson(t: Track): JSONObject =
        JSONObject().put("url", t.url).put("title", t.title).apply { t.lang?.let { put("lang", it) } }

    fun subsJson(subs: List<Sub>): JSONArray = JSONArray().apply {
        subs.forEach { put(JSONObject().put("url", it.url).put("lang", it.lang).put("title", it.title)) }
    }
}
