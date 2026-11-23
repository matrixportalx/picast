package dev.oncu.picast

import android.annotation.SuppressLint
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView

private fun kindLabel(k: String) = when (k) {
    "hls-master" -> "HLS (tüm kaliteler)"
    "hls" -> "HLS"
    "dash" -> "DASH"
    "mp4", "video" -> "MP4/video"
    else -> k
}

/** Ana liste en uste: Pi onu alinca H.264 kaliteyi ve Turkce sesi kendisi secer. */
private fun rank(k: String) = when (k) {
    "hls-master" -> 0
    "dash" -> 1
    "hls" -> 2
    else -> 3
}

private fun normalizeAddress(input: String): String {
    val t = input.trim()
    if (t.startsWith("http://") || t.startsWith("https://")) return t
    if (t.contains('.') && !t.contains(' ')) return "https://$t"
    return "https://duckduckgo.com/?q=" + java.net.URLEncoder.encode(t, "UTF-8")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WebScreen(
    initialUrl: String?,
    onSend: (url: String, title: String, headers: Map<String, String>, kind: String) -> Unit,
    onBack: () -> Unit,
) {
    val ctx = LocalContext.current
    val found = remember { mutableStateListOf<FoundMedia>() }
    var address by remember { mutableStateOf(initialUrl ?: Settings.lastPage) }
    var showAll by remember { mutableStateOf(false) }

    @SuppressLint("SetJavaScriptEnabled")
    val web = remember {
        WebView(ctx).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.mediaPlaybackRequiresUserGesture = false
            settings.loadsImagesAutomatically = true
            settings.cacheMode = WebSettings.LOAD_DEFAULT
            settings.javaScriptCanOpenWindowsAutomatically = false   // reklam acilir pencereleri
            webChromeClient = WebChromeClient()
        }
    }
    val sniffer = remember {
        VideoSniffer { m ->
            if (found.none { it.url == m.url }) {
                found.add(m)
                found.sortBy { rank(it.kind) }
            }
        }.also { s ->
            s.attach(web) { page ->
                address = page
                Settings.lastPage = page
            }
        }
    }
    val ua = remember { runCatching { WebSettings.getDefaultUserAgent(ctx) }.getOrDefault("") }

    LaunchedEffect(Unit) {
        if (web.url == null && address.isNotBlank()) web.loadUrl(normalizeAddress(address))
    }
    DisposableEffect(Unit) {
        onDispose { web.stopLoading(); web.destroy() }
    }
    BackHandler { if (web.canGoBack()) web.goBack() else onBack() }

    fun go() {
        found.clear(); sniffer.reset()
        web.loadUrl(normalizeAddress(address))
    }

    Column(Modifier.fillMaxSize()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) { Text("←") }
            OutlinedTextField(
                value = address, onValueChange = { address = it },
                modifier = Modifier.weight(1f), singleLine = true,
                placeholder = { Text("Film sayfasının adresi ya da arama") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { go() }),
            )
            TextButton(onClick = { go() }) { Text("Git") }
        }

        if (found.isEmpty()) {
            Text(
                "Sayfada oynatıcıdaki ▶ düğmesine bas; video adresi otomatik yakalanır.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.outline,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            )
        } else {
            Card(Modifier.fillMaxWidth().padding(6.dp)) {
                Column(Modifier.padding(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Bulunan video (${found.size})", fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                        if (found.size > 1) TextButton(onClick = { showAll = !showAll }) {
                            Text(if (showAll) "Daralt" else "Tümü")
                        }
                    }
                    (if (showAll) found.take(10) else found.take(1)).forEach { m ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(m.title.ifBlank { m.url.take(60) }, maxLines = 1, style = MaterialTheme.typography.bodySmall)
                                Text(
                                    kindLabel(m.kind) + " · " + m.url.substringAfter("://").take(40),
                                    maxLines = 1,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.outline,
                                )
                            }
                            Spacer(Modifier.width(6.dp))
                            Button(onClick = {
                                web.evaluateJavascript(
                                    "document.querySelectorAll('video').forEach(function(v){v.pause()})", null,
                                )
                                onSend(m.url, m.title, VideoSniffer.headersFor(m, ua), m.kind)
                            }) { Text("TV'ye") }
                        }
                    }
                }
            }
        }
        AndroidView(factory = { web }, modifier = Modifier.fillMaxSize())
    }
}
