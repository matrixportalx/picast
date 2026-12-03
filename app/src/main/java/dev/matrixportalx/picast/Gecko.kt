package dev.matrixportalx.picast

import android.content.Context
import android.util.Log
import org.json.JSONObject
import org.mozilla.geckoview.AllowOrDeny
import org.mozilla.geckoview.ContentBlocking
import org.mozilla.geckoview.ContentBlocking.AntiTracking
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoRuntimeSettings
import org.mozilla.geckoview.WebExtension
import org.mozilla.geckoview.WebExtensionController
import java.io.File

/**
 * Web sekmesinin motoru: Mozilla GeckoView (Firefox). Surec basina tek GeckoRuntime olabilir.
 *
 * Mahremiyet: telemetri kapali (Glean/crash reporter hic kurulmuyor), Safe Browsing kapali
 * (adresler Google'a sorulmaz), DoH otomatik secimi, ceviri teklifi, uzaktan hata ayiklama ve
 * about:config kapali; Firefox'un Standart izleyici korumasi ve siteler arasi cerez yalitimi acik.
 * Google Play Hizmetleri'ne bagli parca (play-services-fido) derlemede disarida birakildi.
 *
 * Eklentiler:
 *  - Gomulu "video bulucu" (assets/picast-eklenti): sayfanin yukledigi video/altyazi adreslerini
 *    istegin basliklariyla birlikte [onMessage] ile bildirir.
 *  - uBlock Origin: reklam engeli acikken ilk acilista Mozilla'nin eklenti deposundan (AMO)
 *    kurulur, gunde bir guncellenir; engel kapatilinca devre disi kalir.
 */
object Gecko {
    private const val TAG = "PiCastGecko"
    private const val BULUCU = "bulucu@picast.matrixportalx.dev"
    private const val BULUCU_YOLU = "resource://android/assets/picast-eklenti/"
    const val UBO = "uBlock0@raymondhill.net"
    private const val UBO_ADRESI = "https://addons.mozilla.org/firefox/downloads/latest/ublock-origin/latest.xpi"
    private const val GUN = 24L * 60 * 60 * 1000

    private var runtime: GeckoRuntime? = null
    private var ubo: WebExtension? = null
    @Volatile private var otomatikKurulum = false

    /** Bulucunun iletileri; acik Web sekmesi baglar (ana is parcaciginda cagrilir). */
    var onMessage: ((JSONObject) -> Unit)? = null

    /** Ana is parcaciginda, ilk kullanimda kurulur. */
    fun runtime(ctx: Context): GeckoRuntime {
        runtime?.let { return it }
        val app = ctx.applicationContext
        val ayar = GeckoRuntimeSettings.Builder()
            .configFilePath(tercihDosyasi(app))
            .contentBlocking(engelleme())
            .aboutConfigEnabled(false)
            .remoteDebuggingEnabled(false)
            .consoleOutput(BuildConfig.DEBUG)
            .translationsOfferPopup(false)
            .extensionsWebAPIEnabled(false)          // sayfalar eklenti kurduramaz
            .globalPrivacyControlEnabled(true)
            .javaScriptEnabled(true)
            .build()
        val r = GeckoRuntime.create(app, ayar)
        r.settings.setDohAutoselectEnabled(false)
        r.notifyTelemetryPrefChanged(false)
        runtime = r
        eklentileriKur(app, r)
        return r
    }

    /**
     * Firefox Standart korumasi (Fenix'in "onerilen" kategorileri birebir): bilinen izleyiciler,
     * sosyal izleyiciler, kripto madenciler, parmak izi; cerezler siteler arasi yalitilir.
     */
    private fun engelleme(): ContentBlocking.Settings = ContentBlocking.Settings.Builder()
        .antiTracking(AntiTracking.DEFAULT or AntiTracking.STP or AntiTracking.CRYPTOMINING or AntiTracking.FINGERPRINTING)
        .enhancedTrackingProtectionLevel(ContentBlocking.EtpLevel.DEFAULT)
        .enhancedTrackingProtectionCategory(ContentBlocking.EtpCategory.STANDARD)
        .cookieBehavior(ContentBlocking.CookieBehavior.ACCEPT_FIRST_PARTY_AND_ISOLATE_OTHERS)
        .cookieBehaviorPrivateMode(ContentBlocking.CookieBehavior.ACCEPT_FIRST_PARTY_AND_ISOLATE_OTHERS)
        .cookiePurging(true)
        .queryParameterStrippingEnabled(true)
        .safeBrowsing(ContentBlocking.SafeBrowsing.NONE)
        .build()

    /**
     * GeckoRuntimeSettings'te karsiligi olmayan Gecko tercihleri (acilista okunan YAML).
     * gpu-process=false + use-surfacecontrol=true: Atmaca'da OxygenOS'ta baska uygulamadan hizli
     * donuste cizici kilitlenip ANR veriyordu; dogrulanan birlesim budur.
     * media.autoplay.default=0: oynatici kendiliginden baslayabilsin (WebView'deki
     * mediaPlaybackRequiresUserGesture=false karsiligi); akis adresi boylece daha erken yakalanir.
     */
    private fun tercihDosyasi(app: Context): String {
        val f = File(app.filesDir, "gecko-tercihleri.yaml")
        val metin = """
            prefs:
              layers.gpu-process.enabled: false
              widget.android.use-surfacecontrol: true
              media.autoplay.default: 0
              browser.safebrowsing.malware.enabled: false
              browser.safebrowsing.phishing.enabled: false
              browser.safebrowsing.downloads.enabled: false
              datareporting.healthreport.uploadEnabled: false
              toolkit.telemetry.enabled: false
            """.trimIndent() + "\n"
        runCatching { if (!f.exists() || f.readText() != metin) f.writeText(metin) }
        return f.path
    }

    private fun eklentileriKur(app: Context, r: GeckoRuntime) {
        val c = r.webExtensionController
        c.promptDelegate = object : WebExtensionController.PromptDelegate {
            // Yalnizca uygulamanin kendi baslattigi uBlock Origin kurulumu onaylanir
            override fun onInstallPromptRequest(
                extension: WebExtension,
                permissions: Array<String>,
                origins: Array<String>,
                dataCollectionPermissions: Array<String>,
            ): GeckoResult<WebExtension.PermissionPromptResponse> = GeckoResult.fromValue(
                WebExtension.PermissionPromptResponse(otomatikKurulum && extension.id == UBO, false, false),
            )

            override fun onUpdatePrompt(
                extension: WebExtension,
                newPermissions: Array<String>,
                newOrigins: Array<String>,
                newDataCollectionPermissions: Array<String>,
            ): GeckoResult<AllowOrDeny> =
                GeckoResult.fromValue(if (extension.id == UBO) AllowOrDeny.ALLOW else AllowOrDeny.DENY)
        }

        c.ensureBuiltIn(BULUCU_YOLU, BULUCU).accept({ e ->
            e?.setMessageDelegate(object : WebExtension.MessageDelegate {
                override fun onMessage(nativeApp: String, message: Any, sender: WebExtension.MessageSender): GeckoResult<Any>? {
                    (message as? JSONObject)?.let { m -> onMessage?.invoke(m) }
                    return null
                }
            }, "picast")
        }, { Log.w(TAG, "Video bulucu eklentisi kurulamadi", it) })

        c.list().accept({ l ->
            ubo = l.orEmpty().firstOrNull { it.id == UBO }
            reklamEngeli(app, Settings.adBlock)
            gunluk(app, c)
        }, { Log.w(TAG, "Eklenti listesi alinamadi", it) })
    }

    /** Reklam engeli ayari: uBlock Origin'i kurar / acar / kapatir. */
    fun reklamEngeli(ctx: Context, acik: Boolean) {
        val r = runtime ?: return
        val c = r.webExtensionController
        val e = ubo
        if (e == null) {
            if (!acik) return
            otomatikKurulum = true
            c.install(UBO_ADRESI).accept({ yeni ->
                otomatikKurulum = false
                ubo = yeni
            }, { hata ->
                otomatikKurulum = false
                Log.w(TAG, "uBlock Origin kurulamadi, sonraki acilista denenecek", hata)
            })
            return
        }
        if (e.metaData.enabled == acik) return
        val sonuc = if (acik) c.enable(e, WebExtensionController.EnableSource.APP)
        else c.disable(e, WebExtensionController.EnableSource.APP)
        sonuc.accept({ ubo = it ?: e }, { Log.w(TAG, "uBlock Origin degistirilemedi", it) })
    }

    /** GeckoView eklentileri kendisi guncellemiyor; gunde bir kez denetlenir. */
    private fun gunluk(ctx: Context, c: WebExtensionController) {
        val prefs = ctx.getSharedPreferences("gecko", Context.MODE_PRIVATE)
        val simdi = System.currentTimeMillis()
        if (simdi - prefs.getLong("eklentiGuncelleme", 0L) < GUN) return
        prefs.edit().putLong("eklentiGuncelleme", simdi).apply()
        ubo?.let { e -> c.update(e).accept({ if (it != null) ubo = it }, { Log.i(TAG, "uBO guncellenemedi: ${it?.message}") }) }
    }

    fun uboKurulu(): Boolean = ubo != null
    fun uboSurumu(): String? = ubo?.metaData?.version
}
