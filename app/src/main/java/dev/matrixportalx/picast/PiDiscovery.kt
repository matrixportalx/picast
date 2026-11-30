package dev.matrixportalx.picast

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.URI
import java.util.concurrent.Callable
import java.util.concurrent.ExecutorCompletionService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** Agda bulunan Pi (DLNA / MediaRenderer) cihazi. */
data class FoundPi(
    val host: String,
    val port: Int,
    val name: String? = null,
)

/**
 * Agdaki Pi'yi iki yolla bulur:
 *
 * 1. **SSDP (UPnP):** M-SEARCH gonderilir; Pi LOCATION basliginda kendi adresini verir.
 *    En hizli yontem, ancak VPN'ler multicast'i engelleyebilir.
 * 2. **Yerel ag taramasi:** Ayri subnet'teki 254 adrese 8080 portu denenir ve
 *    `/api/pair/status` yaniti aranir. Multicast calismasa bile (unicast her zaman calisir)
 *    Pi bulunur.
 *
 * Ikisi ayni anda calisir; ilk sonucu donen yontem kullanilir.
 */
object PiDiscovery {
    private const val SSDP_ADDR = "239.255.255.250"
    private const val SSDP_PORT = 1900
    private const val ST = "urn:schemas-upnp-org:device:MediaRenderer:1"
    private const val MX = 2   // cihazin yanit suresi (saniye)
    private const val PANEL_PORT = 8080

    private val http = OkHttpClient.Builder()
        .connectTimeout(2, TimeUnit.SECONDS)
        .readTimeout(3, TimeUnit.SECONDS)
        .build()

    /** Iki yontemi ayni anda deneyip ilk bulunan Pi'yi dondurur. */
    suspend fun find(context: Context): List<FoundPi> = coroutineScope {
        val viaSsdp = async { discoverSsdp(context) }
        val viaScan = async { scanSubnet(context) }
        val first = viaSsdp.await()
        if (first.isNotEmpty()) {
            viaScan.cancel()
            first
        } else {
            viaScan.await()
        }
    }

    // ---------- 1) SSDP ----------

    private suspend fun discoverSsdp(context: Context): List<FoundPi> = withContext(Dispatchers.IO) {
        val found = LinkedHashMap<String, FoundPi>()

        // Multicast gelen paketleri almak icin kilit gerekir (Wi-Fi tasarrufu modunu kapatir)
        val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        val lock = wm?.createMulticastLock("picast-ssdp")?.apply {
            setReferenceCounted(false)
            runCatching { acquire() }
        }

        try {
            DatagramSocket().use { sock ->
                sock.reuseAddress = true
                sock.broadcast = true
                sock.soTimeout = 500

                val msg = buildString {
                    append("M-SEARCH * HTTP/1.1\r\n")
                    append("HOST: $SSDP_ADDR:$SSDP_PORT\r\n")
                    append("MAN: \"ssdp:discover\"\r\n")
                    append("MX: $MX\r\n")
                    append("ST: $ST\r\n")
                    append("\r\n")
                }
                val bytes = msg.toByteArray()
                val out = DatagramPacket(bytes, bytes.size, InetAddress.getByName(SSDP_ADDR), SSDP_PORT)
                repeat(2) { runCatching { sock.send(out) } }

                val deadline = System.currentTimeMillis() + 4000
                val buf = ByteArray(4096)
                while (System.currentTimeMillis() < deadline) {
                    try {
                        val pkt = DatagramPacket(buf, buf.size)
                        sock.receive(pkt)
                        val text = String(pkt.data, 0, pkt.length, Charsets.UTF_8)
                        if (!text.startsWith("HTTP/1.1 200")) continue
                        val loc = header(text, "LOCATION") ?: continue
                        val uri = runCatching { URI(loc) }.getOrNull() ?: continue
                        val host = uri.host?.takeIf { it.isNotBlank() } ?: continue
                        val port = if (uri.port > 0) uri.port else PANEL_PORT
                        found["$host:$port"] = FoundPi(host, port)
                    } catch (e: SocketTimeoutException) {
                        // zaman asimi - deadline'a kadar devam
                    } catch (e: Exception) {
                        break
                    }
                }
            }
        } catch (e: Exception) {
            // Ag yok / izin yok - sessizce gec, tarama yontemi devrede
        } finally {
            runCatching { lock?.release() }
        }
        found.values.toList()
    }

    // ---------- 2) Yerel ag taramasi ----------

    private suspend fun scanSubnet(context: Context): List<FoundPi> = withContext(Dispatchers.IO) {
        val subnets = localSubnets(context)
        if (subnets.isEmpty()) return@withContext emptyList()

        val pool = Executors.newFixedThreadPool(64)
        val done = ExecutorCompletionService<FoundPi?>(pool)
        var submitted = 0
        for (sub in subnets) {
            for (i in 1 until sub.count) {
                done.submit(Callable { probe(sub.base, i) })
                submitted++
            }
        }

        val out = mutableListOf<FoundPi>()
        val deadline = System.currentTimeMillis() + 12000
        while (out.isEmpty() && submitted > 0 && System.currentTimeMillis() < deadline) {
            try {
                val f = done.poll(250, TimeUnit.MILLISECONDS) ?: continue
                submitted--
                f.get()?.let { out.add(it) }
            } catch (e: Exception) {
                // tek tek hatalar onemsiz
            }
        }
        pool.shutdownNow()
        out
    }

    /** Bir adres panel mi? (8080 acik ve /api/pair/status yanit veriyor) */
    private fun probe(base: String, offset: Int): FoundPi? {
        val host = "$base.$offset"
        try {
            Socket().use { s ->
                s.connect(InetSocketAddress(host, PANEL_PORT), 350)
            }
        } catch (e: Exception) {
            return null
        }
        return try {
            val req = Request.Builder().url("http://$host:$PANEL_PORT/api/pair/status").build()
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val body = resp.body?.string() ?: return null
                if (body.contains("\"paired\"")) FoundPi(host, PANEL_PORT) else null
            }
        } catch (e: Exception) {
            null
        }
    }

    /** Taranacak alt aglar. VPN agi atlanir (VPN aciksa yerel Wi-Fi adresi kullanilir). */
    private data class Subnet(val base: String, val count: Int)

    private fun localSubnets(context: Context): List<Subnet> {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return emptyList()
        val out = mutableListOf<Subnet>()
        for (network in cm.allNetworks) {
            val caps = cm.getNetworkCapabilities(network) ?: continue
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) continue
            val props = cm.getLinkProperties(network) ?: continue
            for (la in props.linkAddresses) {
                val ip = la.address
                if (ip !is Inet4Address) continue
                val addr = ip.hostAddress ?: continue
                val prefixLen = la.prefixLength.coerceIn(8, 32)
                val total = 1L shl (32 - prefixLen)
                // Cok genis aglarda (/16 gibi) tum adresleri taramak cok yavas olur:
                // sadece kendi /24'umuzu tara.
                val count = if (total > 512) 256 else total.toInt()
                val base = if (count == 256) {
                    val o = addr.split(".")
                    "${o[0]}.${o[1]}.${o[2]}"
                } else {
                    networkBase(addr, prefixLen)
                }
                out.add(Subnet(base, count))
            }
        }
        return out.distinctBy { it.base }
    }

    private fun networkBase(ip: String, prefixLen: Int): String {
        val n = ipToLong(ip)
        val mask = (0xFFFFFFFFL shl (32 - prefixLen)) and 0xFFFFFFFFL
        return longToIp(n and mask)
    }

    private fun ipToLong(ip: String): Long =
        ip.split(".").fold(0L) { acc, p -> (acc shl 8) or (p.toLongOrNull() ?: 0L) }

    private fun longToIp(v: Long): String =
        listOf(
            (v shr 24) and 0xFF, (v shr 16) and 0xFF,
            (v shr 8) and 0xFF, v and 0xFF,
        ).joinToString(".")

    private fun header(text: String, name: String): String? =
        text.lineSequence()
            .firstOrNull { it.startsWith(name, ignoreCase = true) && it.contains(':') }
            ?.substringAfter(':')
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
}
