package dev.oncu.picast

import android.content.Context
import android.net.wifi.WifiManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.net.URI

/** Agda bulunan Pi (DLNA / MediaRenderer) cihazi. */
data class FoundPi(
    val host: String,
    val port: Int,
    val name: String? = null,
)

/**
 * SSDP (UPnP) ile agdaki Pi'yi bulur.
 *
 * Pi, M-SEARCH isteginin LOCATION basliginda kendi adresini verir:
 *   http://10.36.232.241:8080/dlna/description.xml
 * Bu adresten IP ve port dogrudan alinir.
 */
object PiDiscovery {
    private const val SSDP_ADDR = "239.255.255.250"
    private const val SSDP_PORT = 1900
    private const val ST = "urn:schemas-upnp-org:device:MediaRenderer:1"
    private const val MX = 2   // cihazin yanit suresi (saniye)

    suspend fun find(context: Context, timeoutMs: Int = 5000): List<FoundPi> =
        withContext(Dispatchers.IO) {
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

                    val deadline = System.currentTimeMillis() + timeoutMs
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
                            val port = if (uri.port > 0) uri.port else 8080
                            found["$host:$port"] = FoundPi(host, port)
                        } catch (e: SocketTimeoutException) {
                            // zaman asimi - deadline'a kadar devam
                        } catch (e: Exception) {
                            break
                        }
                    }
                }
            } finally {
                runCatching { lock?.release() }
            }
            found.values.toList()
        }

    private fun header(text: String, name: String): String? =
        text.lineSequence()
            .firstOrNull { it.startsWith(name, ignoreCase = true) && it.contains(':') }
            ?.substringAfter(':')
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
}
