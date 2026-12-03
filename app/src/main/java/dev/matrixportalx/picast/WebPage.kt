package dev.matrixportalx.picast

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.mozilla.geckoview.AllowOrDeny
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSession.ContentDelegate
import org.mozilla.geckoview.GeckoSession.NavigationDelegate
import org.mozilla.geckoview.GeckoSession.PermissionDelegate
import org.mozilla.geckoview.GeckoSession.ProgressDelegate
import org.mozilla.geckoview.GeckoSession.PromptDelegate
import org.mozilla.geckoview.GeckoSession.PromptDelegate.PromptResponse
import org.mozilla.geckoview.GeckoSessionSettings
import org.mozilla.geckoview.MediaSession
import org.mozilla.geckoview.WebResponse

/** Sayfanin acilir listesi (<select>): arayuz bir secim ister. */
class ChoiceRequest(val prompt: PromptDelegate.ChoicePrompt) {
    internal val result = GeckoResult<PromptResponse>()
    private val done = java.util.concurrent.atomic.AtomicBoolean(false)
    val multiple: Boolean get() = prompt.type == PromptDelegate.ChoicePrompt.Type.MULTIPLE

    /** Gruplar (optgroup) duzlestirilir, ayraclar atilir. */
    val choices: List<PromptDelegate.ChoicePrompt.Choice> =
        prompt.choices.flatMap { c -> c.items?.toList() ?: listOf(c) }.filterNot { it.separator }

    private fun answer(r: PromptResponse) { if (done.compareAndSet(false, true)) result.complete(r) }
    fun pick(c: PromptDelegate.ChoicePrompt.Choice) = answer(prompt.confirm(c))
    fun pickMany(c: List<PromptDelegate.ChoicePrompt.Choice>) = answer(prompt.confirm(c.toTypedArray()))
    fun cancel() = answer(prompt.dismiss())
}

/**
 * Web sekmesindeki tek sayfa: GeckoSession ve temsilcileri. Koruma kurallari WebView
 * surumundekiyle ayni: acilir pencere yok, indirme yok, sayfa kullanici dokunmadan baska
 * siteye gecemez, http/https disindaki adresler (intent:, market:) acilmaz.
 */
class WebPage(ctx: Context, private val onDownloadBlocked: () -> Unit) {
    var url by mutableStateOf(""); private set
    var title by mutableStateOf(""); private set
    var canGoBack by mutableStateOf(false); private set
    var blocked by mutableIntStateOf(AdBlocker.blockedCount.get()); private set
    var choice by mutableStateOf<ChoiceRequest?>(null)
    var fullScreen by mutableStateOf(false); private set
    var userAgent: String = ""; private set

    /** Adres degisti (sayfa basladi); bulunan video listesi sifirlanir. */
    var onPageStart: (String) -> Unit = {}

    private var media: MediaSession? = null
    private val runtime = Gecko.runtime(ctx)

    val session: GeckoSession = GeckoSession(
        GeckoSessionSettings.Builder()
            .usePrivateMode(false)
            .userAgentMode(GeckoSessionSettings.USER_AGENT_MODE_MOBILE)
            .build(),
    ).also { s ->
        s.navigationDelegate = Navigation()
        s.progressDelegate = Progress()
        s.contentDelegate = Content()
        s.promptDelegate = Prompts()
        s.permissionDelegate = object : PermissionDelegate {}   // konum/kamera/bildirim: hep hayir
        s.mediaSessionDelegate = object : MediaSession.Delegate {
            override fun onActivated(session: GeckoSession, mediaSession: MediaSession) { media = mediaSession }
            override fun onDeactivated(session: GeckoSession, mediaSession: MediaSession) {
                if (media === mediaSession) media = null
            }
        }
        s.open(runtime)
        s.userAgent.accept({ userAgent = it.orEmpty() }, {})
    }

    fun load(u: String) = session.loadUri(u)
    fun goBack() = session.goBack()
    fun exitFullScreen() = session.exitFullScreen()

    /** TV'ye gonderirken telefondaki oynatmayi durdur. */
    fun pauseMedia() { media?.pause() }

    fun close() {
        choice?.cancel()
        runCatching { session.close() }
    }

    private fun countBlocked() {
        blocked = AdBlocker.blockedCount.incrementAndGet()
    }

    private inner class Navigation : NavigationDelegate {
        override fun onLocationChange(
            session: GeckoSession,
            url: String?,
            perms: MutableList<PermissionDelegate.ContentPermission>,
            hasUserGesture: Boolean,
        ) {
            if (url == null || url == "about:blank") return
            this@WebPage.url = url
            if (url.startsWith("http")) Settings.lastPage = url
        }

        override fun onCanGoBack(session: GeckoSession, canGoBack: Boolean) {
            this@WebPage.canGoBack = canGoBack
        }

        override fun onLoadRequest(session: GeckoSession, request: NavigationDelegate.LoadRequest): GeckoResult<AllowOrDeny> =
            GeckoResult.fromValue(if (allow(request, top = true)) AllowOrDeny.ALLOW else AllowOrDeny.DENY)

        override fun onSubframeLoadRequest(session: GeckoSession, request: NavigationDelegate.LoadRequest): GeckoResult<AllowOrDeny> =
            GeckoResult.fromValue(if (allow(request, top = false)) AllowOrDeny.ALLOW else AllowOrDeny.DENY)

        /** target=_blank / window.open: reklam acilir penceresi; hic acilmaz. */
        override fun onNewSession(session: GeckoSession, uri: String): GeckoResult<GeckoSession>? {
            countBlocked()
            return null
        }

        private fun allow(r: NavigationDelegate.LoadRequest, top: Boolean): Boolean {
            val uri = Uri.parse(r.uri)
            val scheme = uri.scheme?.lowercase()
            if (scheme == "about" || (!top && (scheme == "data" || scheme == "blob"))) return true
            // Reklamlarin intent:// / market:// yonlendirmeleri ve yerel dosyalar
            if (scheme != "http" && scheme != "https") { countBlocked(); return false }
            if (Settings.adBlock && AdBlocker.isBlockedHost(uri.host.orEmpty())) { countBlocked(); return false }
            // Sayfanin kullanici dokunmadan baska siteye gecmesi = reklam yonlendirmesi
            if (top && Settings.blockRedirects && !r.isDirectNavigation && !r.isRedirect && !r.hasUserGesture &&
                url.startsWith("http")
            ) {
                val from = AdBlocker.siteOf(Uri.parse(url).host)
                val to = AdBlocker.siteOf(uri.host)
                if (from.isNotEmpty() && to != from) { countBlocked(); return false }
            }
            return true
        }
    }

    private inner class Progress : ProgressDelegate {
        override fun onPageStart(session: GeckoSession, url: String) {
            if (url.startsWith("http")) onPageStart(url)
        }
    }

    private inner class Content : ContentDelegate {
        override fun onTitleChange(session: GeckoSession, title: String?) {
            this@WebPage.title = title.orEmpty()
        }

        /** Sahte "indir" dugmeleri: hicbir dosya indirilmez. */
        override fun onExternalResponse(session: GeckoSession, response: WebResponse) {
            runCatching { response.body?.close() }
            onDownloadBlocked()
        }

        override fun onFullScreen(session: GeckoSession, fullScreen: Boolean) {
            this@WebPage.fullScreen = fullScreen
        }

        /** Icerik sureci coktu ya da arka planda olduruldu: son adres yeniden acilir. */
        override fun onCrash(session: GeckoSession) = recover()
        override fun onKill(session: GeckoSession) = recover()

        private fun recover() {
            val last = url
            runCatching {
                if (!session.isOpen) session.open(runtime)
                if (last.startsWith("http")) session.loadUri(last)
            }
        }
    }

    private inner class Prompts : PromptDelegate {
        override fun onChoicePrompt(session: GeckoSession, prompt: PromptDelegate.ChoicePrompt): GeckoResult<PromptResponse> {
            choice?.cancel()
            val c = ChoiceRequest(prompt)
            choice = c
            return c.result
        }

        // Uyari / onay / metin kutulari (film sitelerinde cogunlukla reklam) gosterilmez.
        override fun onAlertPrompt(session: GeckoSession, prompt: PromptDelegate.AlertPrompt): GeckoResult<PromptResponse> =
            GeckoResult.fromValue(prompt.dismiss())

        override fun onBeforeUnloadPrompt(session: GeckoSession, prompt: PromptDelegate.BeforeUnloadPrompt): GeckoResult<PromptResponse> =
            GeckoResult.fromValue(prompt.confirm(AllowOrDeny.ALLOW))

        override fun onRepostConfirmPrompt(session: GeckoSession, prompt: PromptDelegate.RepostConfirmPrompt): GeckoResult<PromptResponse> =
            GeckoResult.fromValue(prompt.confirm(AllowOrDeny.ALLOW))

        override fun onPopupPrompt(session: GeckoSession, prompt: PromptDelegate.PopupPrompt): GeckoResult<PromptResponse> {
            countBlocked()
            return GeckoResult.fromValue(prompt.confirm(AllowOrDeny.DENY))
        }
    }
}
