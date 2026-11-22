package dev.oncu.picast

import android.annotation.SuppressLint
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView

data class FoundMedia(
    val url: String,
    val kind: String,
    val mime: String,
    val referer: String?,
    val title: String,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WebScreen(
    onSend: (FoundMedia) -> Unit,
    onBack: () -> Unit,
) {
    val ctx = LocalContext.current
    val found = remember { mutableStateListOf<FoundMedia>() }
    val currentPage = remember { mutableStateOf("") }
    var webRef by remember { mutableStateOf<WebView?>(null) }

    @SuppressLint("SetJavaScriptEnabled")
    val web = remember {
        WebView(ctx).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.mediaPlaybackRequiresUserGesture = false
            settings.loadsImagesAutomatically = true
            settings.userAgentString = settings.userAgentString + " PiCast/1.0"
            settings.cacheMode = WebSettings.LOAD_DEFAULT
            webChromeClient = WebChromeClient()
        }
    }

    VideoSniffer { url, kind, mime, referer ->
        if (found.none { it.url == url }) {
            found.add(0, FoundMedia(url, kind, mime, referer, currentPage.value))
        }
    }.attach(web)
    webRef = web

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Web'de ara", maxLines = 1) },
                navigationIcon = { TextButton(onClick = onBack) { Text("← Geri") } },
                actions = {
                    IconButton(onClick = { web.goBack() }) { Text("◀") }
                    IconButton(onClick = { web.goForward() }) { Text("▶") }
                    IconButton(onClick = { web.loadUrl("https://duckduckgo.com/?q=" + "film izle") }) { Text("⌕") }
                },
            )
        },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            if (found.isNotEmpty()) {
                Card(Modifier.fillMaxWidth().padding(8.dp)) {
                    Column(Modifier.padding(8.dp)) {
                        Text("Bulunan video (${found.size})", fontWeight = FontWeight.Bold)
                        found.take(12).forEach { m ->
                            Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                                Column(Modifier.weight(1f)) {
                                    Text(m.title.ifBlank { m.url.take(60) }, maxLines = 1, style = MaterialTheme.typography.bodySmall)
                                    Text(m.kind + " · " + m.url.take(48), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.outline)
                                }
                                Button(onClick = { onSend(m) }) { Text("Gönder") }
                            }
                        }
                    }
                }
            }
            AndroidView(factory = { web }, modifier = Modifier.fillMaxSize())
        }
    }
}
