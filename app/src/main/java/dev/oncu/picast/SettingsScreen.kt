package dev.oncu.picast

import androidx.compose.foundation.layout.*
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

    Column(Modifier.fillMaxSize().padding(12.dp)) {
        Text("Pi bağlantısı", style = MaterialTheme.typography.titleMedium)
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
