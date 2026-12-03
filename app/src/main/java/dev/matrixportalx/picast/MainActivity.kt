package dev.matrixportalx.picast

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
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
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        Settings.init(this)
        Subscriptions.init(this)
        Library.init(this)
        Favorites.init(this)
        setContent { PiCastTheme { App() } }
        handleIntent(intent)
    }

    override fun onStart() {
        super.onStart()
        AppState.foreground = true
    }

    override fun onStop() {
        AppState.foreground = false
        super.onStop()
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
    Library("Kitaplık", Icons.Rounded.VideoLibrary),
    Web("Web", Icons.Rounded.Public),
}

/** Sekmelerin ustune acilan ekranlar; geri tusu once bunlari kapatir. */
private sealed interface Overlay {
    data class Channel(val url: String) : Overlay
    data class Playlist(val url: String) : Overlay
    data class Details(val url: String) : Overlay
    data object Remote : Overlay
    data object Settings : Overlay
}

@Composable
fun App() {
    val vm: MainViewModel = viewModel()
    val ctx = LocalContext.current
    var tab by rememberSaveable { mutableStateOf(Tab.Feed) }
    val stack = remember { mutableStateListOf<Overlay>() }
    var webStart by remember { mutableStateOf<String?>(null) }
    val import = rememberImportLauncher(vm)

    fun openPage(url: String) {
        webStart = url
        stack.clear()
        tab = Tab.Web
    }

    val nav = remember(vm) {
        Nav(
            vm,
            channel = { stack.add(Overlay.Channel(it)) },
            playlist = { stack.add(Overlay.Playlist(it)) },
            details = { stack.add(Overlay.Details(it)) },
            openPage = { openPage(it) },
        )
    }

    // Paylasilan baglanti: YouTube / dogrudan video TV'ye, diger sayfalar tarayicida
    LaunchedEffect(Shared.pendingUrl) {
        val shared = Shared.pendingUrl ?: return@LaunchedEffect
        Shared.pendingUrl = null
        val url = Regex("https?://\\S+").find(shared)?.value ?: shared.trim()
        if (VideoSniffer.kindFromUrl(url) != null || YouTube.isYouTube(url)) vm.playUrl(url, null, emptyMap())
        else openPage(url)
    }

    // Android 13+: TV kumandasi bildirimi icin izin (ilk oynatmada bir kez sorulur)
    val notifPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    LaunchedEffect(vm.askNotifications) {
        if (!vm.askNotifications) return@LaunchedEffect
        vm.askNotifications = false
        Library.notificationsAsked = true
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    // Yeni surum
    vm.update?.let { r ->
        AlertDialog(
            onDismissRequest = { vm.update = null },
            title = { Text("PiCast ${r.version} çıktı") },
            text = {
                Text(
                    "Şu an ${vm.appVersion} kullanıyorsun. YouTube bir şeyi değiştirdiğinde videolar açılmaz hale " +
                        "gelebilir; yeni sürümler bunu düzeltir.\n\n" + r.notes.take(300),
                    style = MaterialTheme.typography.bodyMedium,
                )
            },
            confirmButton = {
                Button(onClick = {
                    vm.update = null
                    runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(r.url))) }
                }) { Text("İndir") }
            },
            dismissButton = { TextButton(onClick = { vm.update = null }) { Text("Sonra") } },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        )
    }

    // Geri tusu: once ust ekran, sonra Akis sekmesi, en son uygulamadan cikis
    BackHandler(enabled = stack.isNotEmpty()) { stack.removeAt(stack.lastIndex) }
    BackHandler(enabled = stack.isEmpty() && tab != Tab.Feed && tab != Tab.Web) { tab = Tab.Feed }

    val pop: () -> Unit = { if (stack.isNotEmpty()) stack.removeAt(stack.lastIndex) }
    val miniPlayer: @Composable () -> Unit = {
        Box(Modifier.navigationBarsPadding()) { MiniPlayer(vm) { stack.add(Overlay.Remote) } }
    }

    when (val top = stack.lastOrNull()) {
        is Overlay.Channel -> ChannelScreen(nav, top.url, pop, miniPlayer)
        is Overlay.Playlist -> PlaylistScreen(nav, top.url, pop, miniPlayer)
        is Overlay.Details -> DetailsScreen(nav, top.url, pop, miniPlayer)
        Overlay.Remote -> RemoteScreen(vm, pop)
        Overlay.Settings -> SettingsPage(vm, pop)
        null -> Scaffold(
            topBar = { TopBar(vm, tab, onSettings = { stack.add(Overlay.Settings) }) },
            bottomBar = {
                Column {
                    MiniPlayer(vm) { stack.add(Overlay.Remote) }
                    BottomBar(Tab.entries.map { it.label to it.icon }, tab.ordinal) { tab = Tab.entries[it] }
                }
            },
            snackbarHost = { SnackbarHost(vm.snackbar) },
            containerColor = MaterialTheme.colorScheme.background,
        ) { pad ->
            AnimatedContent(
                targetState = tab,
                transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(120)) },
                modifier = Modifier.padding(pad).fillMaxSize(),
                label = "sekme",
            ) { t ->
                when (t) {
                    Tab.Feed -> FeedScreen(nav, onImport = import, onSearch = { tab = Tab.Search })
                    Tab.Search -> SearchScreen(nav)
                    Tab.Library -> LibraryScreen(nav, onImport = import)
                    Tab.Web -> Box(Modifier.padding(horizontal = 8.dp)) {
                        WebScreen(
                            vm = vm,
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
private fun TopBar(vm: MainViewModel, tab: Tab, onSettings: () -> Unit) {
    TopAppBar(
        title = {
            if (tab == Tab.Feed) {
                // Marka: "Pi" notr, "Cast" mercan
                Text(
                    buildAnnotatedString {
                        append("Pi")
                        withStyle(SpanStyle(color = MaterialTheme.colorScheme.primary)) { append("Cast") }
                    },
                    style = MaterialTheme.typography.headlineMedium,
                )
            } else {
                Text(tab.label, style = MaterialTheme.typography.headlineMedium)
            }
        },
        actions = {
            // TV baglanti durumu: dokununca ayarlar
            val extra = PiCast.extra
            val (color, text) = when {
                !vm.paired -> MaterialTheme.colorScheme.error to "Eşleştir"
                vm.piOnline -> extra.online to "TV"
                else -> extra.warning to "TV yok"
            }
            Row(
                Modifier
                    .clip(CircleShape)
                    .clickable(onClick = onSettings)
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    .padding(horizontal = 12.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(8.dp).clip(CircleShape).background(color))
                Spacer(Modifier.width(7.dp))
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
                title = { Text("Ayarlar", style = MaterialTheme.typography.headlineMedium) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Geri") } },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
        snackbarHost = { SnackbarHost(vm.snackbar) },
    ) { pad ->
        Box(Modifier.padding(pad)) { SettingsScreen(vm, onDone = onBack) }
    }
}
