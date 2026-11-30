package dev.matrixportalx.picast

import android.content.Context
import android.content.SharedPreferences

data class PiConfig(
    val host: String,
    val port: Int,
    val token: String,
    val name: String,
) {
    val baseUrl: String get() = "http://$host:$port"
}

object Settings {
    private const val FILE = "picast"
    private lateinit var prefs: SharedPreferences

    fun init(ctx: Context) {
        if (!::prefs.isInitialized) prefs = ctx.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)
    }

    var host: String
        get() = prefs.getString("host", "") ?: ""
        set(v) = prefs.edit().putString("host", v).apply()
    var port: Int
        get() = prefs.getInt("port", 8080)
        set(v) = prefs.edit().putInt("port", v).apply()
    var token: String
        get() = prefs.getString("token", "") ?: ""
        set(v) = prefs.edit().putString("token", v).apply()
    var name: String
        get() = prefs.getString("name", "Telefon") ?: "Telefon"
        set(v) = prefs.edit().putString("name", v).apply()
    var lastUrl: String
        get() = prefs.getString("lastUrl", "") ?: ""
        set(v) = prefs.edit().putString("lastUrl", v).apply()

    var lastPage: String
        get() = prefs.getString("lastPage", "") ?: ""
        set(v) = prefs.edit().putString("lastPage", v).apply()

    /** Reklam / zararli yazilim engelleyici (varsayilan acik). */
    var adBlock: Boolean
        get() = prefs.getBoolean("adBlock", true)
        set(v) = prefs.edit().putBoolean("adBlock", v).apply()

    /** Sayfanin kendi kendine baska siteye gecmesini engelle (reklam yonlendirmeleri). */
    var blockRedirects: Boolean
        get() = prefs.getBoolean("blockRedirects", true)
        set(v) = prefs.edit().putBoolean("blockRedirects", v).apply()

    var adListUpdated: Long
        get() = prefs.getLong("adListUpdated", 0L)
        set(v) = prefs.edit().putLong("adListUpdated", v).apply()

    fun config() = PiConfig(host, port, token, name)
    fun isPaired() = host.isNotBlank() && token.isNotBlank()
}
