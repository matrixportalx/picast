package dev.matrixportalx.picast

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.launch
import org.json.JSONObject

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Settings.init(this)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                App()
            }
        }
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        if (intent?.action == Intent.ACTION_SEND) {
            val url = intent.getStringExtra(Intent.EXTRA_TEXT)
            if (!url.isNullOrBlank()) {
                Shared.pendingUrl = url
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }
}

object Shared {
    var pendingUrl: String? = null
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun App() {
    val vm: MainViewModel = viewModel()
    var screen by remember { mutableStateOf("home") }
    var webStart by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Shared.pendingUrl) {
        Shared.pendingUrl?.let { shared ->
            // Paylasilan metnin icindeki ilk adres
            val url = Regex("https?://\\S+").find(shared)?.value ?: shared.trim()
            if (VideoSniffer.kindFromUrl(url) != null || YouTube.isYouTube(url)) {
                vm.playUrl(url, null, emptyMap())          // dogrudan video ya da YouTube adresi
            } else {
                webStart = url                             // film sayfasi: tarayicida ac
                screen = "web"
            }
            Shared.pendingUrl = null
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("PiCast", fontWeight = FontWeight.Bold)
                        Text(
                            if (Settings.isPaired()) "${Settings.host}:${Settings.port}" else "Eşleştirilmemiş",
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }
                },
                actions = {
                    IconButton(onClick = { screen = "web" }) { Text("🌐") }
                    IconButton(onClick = { screen = "settings" }) { Text("⚙") }
                },
            )
        },
        snackbarHost = { SnackbarHost(vm.snackbar) },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize().padding(12.dp)) {
            when (screen) {
                "web" -> WebScreen(
                    initialUrl = webStart,
                    onSend = { url, title, headers, kind, subs ->
                        vm.playUrl(url, title, headers, kind, subs)
                        webStart = null
                        screen = "home"
                    },
                    onBack = { webStart = null; screen = "home" },
                )

                "settings" -> SettingsScreen(vm, onDone = { screen = "home" })

                else -> {
                    NowPlaying(vm)
                    Spacer(Modifier.height(12.dp))
                    UrlBox(vm) { page -> webStart = page; screen = "web" }
                    Spacer(Modifier.height(12.dp))
                    SearchBox(vm)
                    Spacer(Modifier.height(12.dp))
                    Remote(vm)
                }
            }
        }
    }
}

@Composable
private fun NowPlaying(vm: MainViewModel) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.PlayArrow, contentDescription = null)
                Text(
                    vm.status?.optString("title").orEmpty().ifBlank { "Şu an bir şey oynatılmıyor" },
                    Modifier.padding(start = 8.dp).weight(1f),
                    fontWeight = FontWeight.Bold, maxLines = 2,
                )
            }
            val pos = vm.status?.optDouble("pos", -1.0) ?: -1.0
            val dur = vm.status?.optDouble("duration", -1.0) ?: -1.0
            if (dur > 0) {
                Spacer(Modifier.height(6.dp))
                LinearProgressIndicator(
                    progress = { (pos / dur).toFloat().coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth(),
                )
                Text("${fmt(pos)} / ${fmt(dur)}  ·  ${vm.status?.optString("codec") ?: ""}", style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

private fun fmt(s: Double): String {
    if (s < 0) return "--:--"
    val t = s.toLong()
    return "%d:%02d".format(t / 60, t % 60)
}

@Composable
private fun UrlBox(vm: MainViewModel, onOpenPage: (String) -> Unit) {
    var url by remember { mutableStateOf(Settings.lastUrl) }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
            Text("Bağlantı gönder", fontWeight = FontWeight.Bold)
            OutlinedTextField(
                value = url,
                onValueChange = { url = it },
                label = { Text("Film sayfası, YouTube ya da video bağlantısı") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
            )
            Row(Modifier.padding(top = 8.dp)) {
                Button(onClick = { vm.playUrl(url.trim(), null, emptyMap()) }, enabled = url.isNotBlank()) {
                    Icon(Icons.Default.PlayArrow, null); Text("  Oynat")
                }
                Spacer(Modifier.width(8.dp))
                OutlinedButton(onClick = { Settings.lastUrl = url.trim(); onOpenPage(url.trim()) }, enabled = url.isNotBlank()) {
                    Text("Sayfada aç")
                }
            }
            Text(
                "Film siteleri için \"Sayfada aç\": oynatıcıda ▶'ya bas, video otomatik yakalanır.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.outline,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
    }
}

@Composable
private fun SearchBox(vm: MainViewModel) {
    var q by remember { mutableStateOf("") }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
            Text("YouTube araması", fontWeight = FontWeight.Bold)
            Row(Modifier.padding(top = 8.dp)) {
                OutlinedTextField(
                    value = q, onValueChange = { q = it }, label = { Text("Ne izlemek istersin?") },
                    modifier = Modifier.weight(1f), singleLine = true,
                )
                Spacer(Modifier.width(8.dp))
                IconButton(onClick = { vm.search(q) }, enabled = q.isNotBlank()) { Icon(Icons.Default.Refresh, null) }
            }
            if (vm.searchResults.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                LazyColumn(Modifier.heightIn(max = 260.dp)) {
                    items(vm.searchResults) { r ->
                        val title = r.optString("title")
                        val id = r.optString("id")
                        val dur = r.optInt("duration")
                        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                            Column(Modifier.weight(1f)) {
                                Text(title, maxLines = 2, style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    r.optString("channel") + if (dur > 0) " · ${fmt(dur.toDouble())}" else "",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.outline,
                                )
                            }
                            val url = r.optString("url").ifBlank { "https://www.youtube.com/watch?v=$id" }
                            IconButton(onClick = { vm.playUrl(url, title, emptyMap()) }) {
                                Icon(Icons.Default.PlayArrow, null)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Remote(vm: MainViewModel) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
            Text("Uzaktan kumanda", fontWeight = FontWeight.Bold)
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                OutlinedButton(onClick = { vm.action("seek", JSONObject().put("sec", -30)) }) { Text("⏪ 30") }
                OutlinedButton(onClick = { vm.action("seek", JSONObject().put("sec", -10)) }) { Text("↺ 10") }
                FilledTonalButton(onClick = { vm.togglePause() }) {
                    Text(if (vm.status?.optBoolean("paused") == true) "▶" else "⏸")
                }
                OutlinedButton(onClick = { vm.action("seek", JSONObject().put("sec", 10)) }) { Text("10 ↻") }
                OutlinedButton(onClick = { vm.action("seek", JSONObject().put("sec", 30)) }) { Text("30 ⏩") }
            }
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                OutlinedButton(onClick = { vm.action("volume", JSONObject().put("delta", -10)) }) { Text("🔉 −") }
                OutlinedButton(onClick = { vm.action("volume", JSONObject().put("delta", 10)) }) { Text("🔊 +") }
                OutlinedButton(onClick = { vm.action("stop") }) { Text("⏹") }
            }
        }
    }
}
