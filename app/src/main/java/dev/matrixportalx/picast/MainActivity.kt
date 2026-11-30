package dev.matrixportalx.picast

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Subscriptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        Settings.init(this)
        Subscriptions.init(this)
        setContent { PiCastTheme { App() } }
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        if (intent?.action == Intent.ACTION_SEND) {
            val text = intent.getStringExtra(Intent.EXTRA_TEXT)
            if (!text.isNullOrBlank()) Shared.pendingUrl = text
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }
}

/** Paylasilan baglanti; uygulama acikken gelirse de islenir (Compose durumu). */
object Shared {
    var pendingUrl by mutableStateOf<String?>(null)
}

private enum class Tab(val label: String, val icon: ImageVector) {
    Feed("Akış", Icons.Rounded.Home),
    Search("Ara", Icons.Rounded.Search),
    Subs("Abonelikler", Icons.Rounded.Subscriptions),
    Web("Web", Icons.Rounded.Public),
}

/** Sekmelerin ustune acilan ekranlar; geri tusu once bunlari kapatir. */
private sealed interface Overlay {
    data class Channel(val url: String) : Overlay
    data object Remote : Overlay
    data object Settings : Overlay
}

@Composable
fun App() {
    val vm: MainViewModel = viewModel()
    var tab by rememberSaveable { mutableStateOf(Tab.Feed) }
    val stack = remember { mutableStateListOf<Overlay>() }
    var webStart by remember { mutableStateOf<String?>(null) }
    val import = rememberImportLauncher(vm)

    fun openPage(url: String) {
        webStart = url
        stack.clear()
        tab = Tab.Web
    }

    // Paylasilan baglanti: YouTube / dogrudan video TV'ye, diger sayfalar tarayicida
    LaunchedEffect(Shared.pendingUrl) {
        val shared = Shared.pendingUrl ?: return@LaunchedEffect
        Shared.pendingUrl = null
        val url = Regex("https?://\\S+").find(shared)?.value ?: shared.trim()
        if (VideoSniffer.kindFromUrl(url) != null || YouTube.isYouTube(url)) vm.playUrl(url, null, emptyMap())
        else openPage(url)
    }

    // Geri tusu: once ust ekran, sonra Akis sekmesi, en son uygulamadan cikis
    BackHandler(enabled = stack.isNotEmpty()) { stack.removeAt(stack.lastIndex) }
    BackHandler(enabled = stack.isEmpty() && tab != Tab.Feed && tab != Tab.Web) { tab = Tab.Feed }

    val miniPlayer: @Composable () -> Unit = { MiniPlayer(vm) { stack.add(Overlay.Remote) } }

    when (val top = stack.lastOrNull()) {
        is Overlay.Channel -> ChannelScreen(vm, top.url, onBack = { stack.removeAt(stack.lastIndex) }, bottomBar = miniPlayer)
        Overlay.Remote -> RemoteScreen(vm, onBack = { stack.removeAt(stack.lastIndex) })
        Overlay.Settings -> SettingsPage(vm, onBack = { stack.removeAt(stack.lastIndex) })
        null -> Scaffold(
            topBar = { TopBar(vm, tab.label, onSettings = { stack.add(Overlay.Settings) }) },
            bottomBar = {
                Column {
                    miniPlayer()
                    NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
                        Tab.entries.forEach { t ->
                            NavigationBarItem(
                                selected = tab == t,
                                onClick = { tab = t },
                                icon = { Icon(t.icon, null) },
                                label = { Text(t.label) },
                            )
                        }
                    }
                }
            },
            snackbarHost = { SnackbarHost(vm.snackbar) },
        ) { pad ->
            Box(Modifier.padding(pad).fillMaxSize()) {
                val channel: (String) -> Unit = { stack.add(Overlay.Channel(it)) }
                when (tab) {
                    Tab.Feed -> FeedScreen(vm, channel, onImport = import, onSearch = { tab = Tab.Search })
                    Tab.Search -> SearchScreen(vm, channel, onOpenPage = ::openPage)
                    Tab.Subs -> SubscriptionsScreen(vm, channel, onImport = import)
                    Tab.Web -> Box(Modifier.padding(horizontal = 8.dp)) {
                        WebScreen(
                            initialUrl = webStart,
                            onSend = { url, title, headers, kind, subs ->
                                vm.playUrl(url, title, headers, kind, subs)
                                webStart = null
                            },
                            onBack = { webStart = null; tab = Tab.Feed },
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TopBar(vm: MainViewModel, title: String, onSettings: () -> Unit) {
    TopAppBar(
        title = { Text(title, fontWeight = FontWeight.Bold) },
        actions = {
            // TV baglanti durumu: dokununca ayarlar
            val (color, text) = when {
                !vm.paired -> MaterialTheme.colorScheme.error to "Eşleştir"
                vm.piOnline -> Color(0xFF4CD08A) to "TV"
                else -> Color(0xFFFFB74D) to "TV yok"
            }
            Row(
                Modifier
                    .clip(CircleShape)
                    .clickable(onClick = onSettings)
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(8.dp).clip(CircleShape).background(color))
                Spacer(Modifier.width(6.dp))
                Text(text, style = MaterialTheme.typography.labelLarge)
            }
            IconButton(onClick = onSettings) { Icon(Icons.Rounded.Settings, "Ayarlar") }
        },
        colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SettingsPage(vm: MainViewModel, onBack: () -> Unit) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Ayarlar") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Geri") } },
            )
        },
        snackbarHost = { SnackbarHost(vm.snackbar) },
    ) { pad ->
        Box(Modifier.padding(pad)) { SettingsScreen(vm, onDone = onBack) }
    }
}
