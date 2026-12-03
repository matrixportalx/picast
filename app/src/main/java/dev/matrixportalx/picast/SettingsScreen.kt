package dev.matrixportalx.picast

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Alignment
import java.text.DateFormat
import java.util.Date
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(vm: MainViewModel, onDone: () -> Unit) {
    var host by remember { mutableStateOf(Settings.host) }
    var port by remember { mutableStateOf(Settings.port.toString()) }
    var name by remember { mutableStateOf(Settings.name) }
    var code by remember { mutableStateOf("") }
    var msg by remember { mutableStateOf("") }
    var ok by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp)) {
        PreferencesSection(vm)
        Spacer(Modifier.height(24.dp))
        Text("Pi bağlantısı", style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = host, onValueChange = { host = it },
            label = { Text("Pi adresi (IP veya sunucu adı)") },
            placeholder = { Text("192.168.1.10") },
            modifier = Modifier.fillMaxWidth(), singleLine = true,
        )
        Spacer(Modifier.height(6.dp))
        OutlinedTextField(
            value = port, onValueChange = { port = it.filter { c -> c.isDigit() } },
            label = { Text("Port") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.fillMaxWidth(), singleLine = true,
        )
        Spacer(Modifier.height(6.dp))
        OutlinedTextField(
            value = name, onValueChange = { name = it },
            label = { Text("Bu cihazın adı") },
            modifier = Modifier.fillMaxWidth(), singleLine = true,
        )
        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = {
                Settings.host = host.trim()
                Settings.port = port.toIntOrNull() ?: 8080
                Settings.name = name.trim().ifBlank { "Telefon" }
                vm.refreshPaired()
                vm.toast("Kaydedildi")
            }, modifier = Modifier.weight(1f)) { Text("Kaydet") }
            OutlinedButton(
                onClick = {
                    vm.launch {
                        msg = "Pi aranıyor…"
                        val list = PiDiscovery.find(vm.appContext)
                        if (list.isEmpty()) {
                            msg = "✗ Bulunamadı. Aynı Wi-Fi ağında mısın? VPN kapalı mı?"
                        } else {
                            val p = list.first()
                            host = p.host
                            port = p.port.toString()
                            Settings.host = p.host
                            Settings.port = p.port
                            msg = "✓ Bulundu: ${p.host}:${p.port}"
                        }
                    }
                },
                modifier = Modifier.weight(1f),
            ) { Text("Cihazı ara") }
        }

        Spacer(Modifier.height(20.dp))
        AdBlockSettings(vm)

        Spacer(Modifier.height(20.dp))
        Text("Eşleştirme", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(6.dp))
        Text(
            "TV'de 4 haneli kodu göster, sonra buraya yaz.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.outline,
        )
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = {
                Settings.host = host.trim()
                Settings.port = port.toIntOrNull() ?: 8080
                vm.launch {
                    val r = vm.api.pairStart()
                    msg = if (r.ok) "Kodu TV ekranında gör, sonra buraya yaz" else "✗ ${r.error}"
                }
            }, modifier = Modifier.weight(1f)) { Text("Kodu TV'de göster") }
            OutlinedButton(onClick = { onDone() }, modifier = Modifier.weight(1f)) { Text("Geri") }
        }
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = code, onValueChange = { code = it.filter { c -> c.isDigit() }.take(4) },
            label = { Text("4 haneli kod") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
            modifier = Modifier.fillMaxWidth(), singleLine = true,
        )
        Spacer(Modifier.height(8.dp))
        Button(onClick = {
            vm.launch {
                val r = vm.api.pairFinish(code.trim())
                if (r.ok) {
                    Settings.token = r.data.optString("token")
                    vm.refreshPaired()                     // ust cubuk hemen "TV" gostersin
                    msg = "✓ Eşleştirildi"
                    ok = true
                    vm.toast("Eşleştirme tamam")
                } else msg = "✗ ${r.error}"
            }
        }, enabled = code.length == 4, modifier = Modifier.fillMaxWidth()) { Text("Eşleştir") }
        if (msg.isNotBlank()) {
            Spacer(Modifier.height(8.dp))
            Text(msg, color = if (ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
        }
    }
}

@Composable
private fun PrefSwitch(title: String, text: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

/** Gorunum, gizlilik ve guncelleme tercihleri. */
@Composable
private fun PreferencesSection(vm: MainViewModel) {
    var updates by remember { mutableStateOf(Library.checkUpdates) }
    Eyebrow("Görünüm")
    PrefSwitch("Shorts'ları gizle", "Akış, arama ve kanal listelerinde kısa videoları gösterme.", vm.hideShorts) { vm.updateHideShorts(it) }
    PrefSwitch("Kompakt liste", "Büyük kartlar yerine küçük resimli satırlar; ekrana daha çok video sığar.", vm.compactList) { vm.updateCompactList(it) }

    Spacer(Modifier.height(16.dp))
    Eyebrow("Gizlilik")
    PrefSwitch(
        "İzleme geçmişi", "Kaldığın yerden devam ve son aramalar için. Yalnızca bu telefonda tutulur.",
        vm.historyEnabled,
    ) { vm.updateHistoryEnabled(it) }
    TextButton(onClick = { vm.clearHistory() }) { Text("Geçmişi ve son aramaları temizle") }

    Spacer(Modifier.height(16.dp))
    Eyebrow("Güncellemeler")
    PrefSwitch(
        "Yeni sürümü denetle", "Günde en fazla iki kez GitHub'a sorar; kişisel bilgi gönderilmez.", updates,
    ) { updates = it; Library.checkUpdates = it }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Sürüm ${vm.appVersion}", style = MaterialTheme.typography.bodyMedium.merge(Tabular),
            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
        OutlinedButton(onClick = { vm.checkUpdates(force = true) }) { Text("Şimdi denetle") }
    }
    Text(
        "Yazı tipleri: Bricolage Grotesque ve Manrope (SIL Open Font License). PiCast GPLv3; YouTube desteği NewPipeExtractor ile.",
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.outline,
        modifier = Modifier.padding(top = 8.dp),
    )
}

@Composable
private fun AdBlockSettings(vm: MainViewModel) {
    var adBlock by remember { mutableStateOf(Settings.adBlock) }
    var redirects by remember { mutableStateOf(Settings.blockRedirects) }
    var info by remember { mutableStateOf(listInfo()) }
    var busy by remember { mutableStateOf(false) }

    Text("Reklam ve zararlı site koruması", style = MaterialTheme.typography.titleMedium)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Reklamları engelle (uBlock Origin + alan adı listesi)", Modifier.weight(1f))
        Switch(checked = adBlock, onCheckedChange = {
            adBlock = it
            Settings.adBlock = it
            Gecko.reklamEngeli(vm.appContext, it)
        })
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Başka siteye kendiliğinden yönlendirmeyi engelle", Modifier.weight(1f))
        Switch(checked = redirects, onCheckedChange = { redirects = it; Settings.blockRedirects = it })
    }
    Text(
        info + "\n" + uboInfo() + "\nAçılır pencereler ve dosya indirmeleri her zaman engellenir. " +
            "Web sekmesi Firefox motoru (GeckoView) kullanır; Google Safe Browsing ve telemetri kapalıdır.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.outline,
    )
    Spacer(Modifier.height(6.dp))
    OutlinedButton(
        enabled = !busy,
        onClick = {
            busy = true
            vm.launch {
                try {
                    val n = AdBlocker.update(vm.appContext)
                    Settings.adListUpdated = System.currentTimeMillis()
                    vm.toast("Liste güncellendi: $n alan adı")
                } catch (e: Exception) {
                    vm.toast("✗ Liste indirilemedi: ${e.message}")
                }
                info = listInfo()
                busy = false
            }
        },
        modifier = Modifier.fillMaxWidth(),
    ) { Text(if (busy) "İndiriliyor…" else "Engelleme listesini güncelle (StevenBlack)") }
}

private fun uboInfo(): String = when {
    !Settings.adBlock -> "uBlock Origin: kapalı"
    Gecko.uboKurulu() -> "uBlock Origin ${Gecko.uboSurumu().orEmpty()} (Mozilla eklenti deposundan, günde bir güncellenir)"
    else -> "uBlock Origin: ilk açılışta Mozilla eklenti deposundan kurulur"
}

private fun listInfo(): String {
    val t = Settings.adListUpdated
    val date = if (t > 0) DateFormat.getDateInstance(DateFormat.SHORT).format(Date(t)) else "hiç (yalnızca gömülü liste)"
    return "Liste: ${AdBlocker.listSize} alan adı · son güncelleme: $date"
}
