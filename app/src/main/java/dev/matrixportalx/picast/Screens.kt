package dev.matrixportalx.picast

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Subscriptions
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage

// ================================================================ Akis

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FeedScreen(vm: MainViewModel, onChannel: (String) -> Unit, onImport: () -> Unit, onSearch: () -> Unit) {
    LaunchedEffect(vm.subs.size) { if (vm.feedSource == null) vm.refreshFeed() }
    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilterChip(
                selected = vm.feedSource == null, onClick = { vm.selectFeedSource(null) },
                label = { Text("Abonelikler") },
            )
            YouTube.KIOSKS.forEach { (id, name) ->
                FilterChip(selected = vm.feedSource == id, onClick = { vm.selectFeedSource(id) }, label = { Text(name) })
            }
        }
        val items = if (vm.feedSource == null) vm.feedItems else vm.kioskItems
        PullToRefreshBox(
            isRefreshing = vm.feedLoading,
            onRefresh = { if (vm.feedSource == null) vm.refreshFeed(force = true) else vm.selectFeedSource(vm.feedSource) },
            modifier = Modifier.fillMaxSize(),
        ) {
            when {
                vm.feedSource == null && vm.subs.isEmpty() -> EmptyState(
                    Icons.Rounded.Subscriptions,
                    "Henüz aboneliğin yok",
                    "Bir kanalı arayıp sayfasında \"Abone ol\"a dokun ya da NewPipe'tan dışa aktardığın " +
                        "abonelik dosyasını içe aktar. Yeni videolar burada listelenir.",
                    "Dosyadan içe aktar", onImport,
                )
                items.isEmpty() && !vm.feedLoading -> EmptyState(
                    Icons.Rounded.VideoLibrary, "Liste boş", "Aşağı çekerek yenile.", "Ara", onSearch,
                )
                else -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
                    items(items, key = { it.url }) { v ->
                        VideoCard(v, onPlay = { vm.playVideo(v) }, onChannel = v.channelUrl?.let { u -> { onChannel(u) } })
                    }
                }
            }
        }
    }
}

// ================================================================ Arama

@Composable
fun SearchScreen(vm: MainViewModel, onChannel: (String) -> Unit, onOpenPage: (String) -> Unit) {
    val focus = LocalFocusManager.current
    fun submit() {
        val q = vm.query.trim()
        if (q.isBlank()) return
        focus.clearFocus()
        when {
            // Baglanti yapistirildiysa: YouTube/dogrudan video TV'ye, diger sayfalar tarayicida
            YouTube.isYouTube(q) || VideoSniffer.kindFromUrl(q) != null -> vm.playUrl(q, null, emptyMap())
            q.startsWith("http://") || q.startsWith("https://") -> onOpenPage(q)
            else -> vm.search(q)
        }
    }
    Column(Modifier.fillMaxSize()) {
        OutlinedTextField(
            value = vm.query,
            onValueChange = { vm.query = it },
            placeholder = { Text("YouTube'da ara ya da bağlantı yapıştır") },
            leadingIcon = { Icon(Icons.Rounded.Search, null) },
            trailingIcon = {
                if (vm.query.isNotEmpty()) IconButton(onClick = { vm.query = "" }) { Icon(Icons.Rounded.Clear, "Temizle") }
            },
            singleLine = true,
            shape = MaterialTheme.shapes.extraLarge,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { submit() }),
            colors = OutlinedTextFieldDefaults.colors(
                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                unfocusedBorderColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            ),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        )
        val items = vm.searchItems
        when {
            items.isEmpty() && vm.searchLoading -> LoadingRow()
            items.isEmpty() -> EmptyState(
                Icons.Rounded.Link,
                "Ne izlemek istersin?",
                "YouTube'da arama yap ya da bir video bağlantısı yapıştır. Film sitesi bağlantıları " +
                    "\"Web\" sekmesinde açılır.",
            )
            else -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
                itemsIndexed(items, key = { _, v -> v.url }) { i, v ->
                    VideoCard(v, onPlay = { vm.playVideo(v) }, onChannel = v.channelUrl?.let { u -> { onChannel(u) } })
                    if (i >= items.size - 3 && vm.searchHasMore) LaunchedEffect(items.size) { vm.searchMore() }
                }
                if (vm.searchLoading) item { LoadingRow() }
            }
        }
    }
}

// ================================================================ Abonelikler

@Composable
fun SubscriptionsScreen(vm: MainViewModel, onChannel: (String) -> Unit, onImport: () -> Unit) {
    if (vm.subs.isEmpty()) {
        EmptyState(
            Icons.Rounded.Subscriptions,
            "Abonelik yok",
            "NewPipe'ta: Ayarlar → İçerik → \"Abonelikleri dışa aktar\". Oluşan dosyayı buradan seç. " +
                "Google Takeout'tan alınan abonelikler.csv de olur.",
            "Dosyadan içe aktar", onImport,
        )
        return
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
        item {
            Row(Modifier.fillMaxWidth().padding(16.dp, 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "${vm.subs.size} kanal", style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onImport) {
                    Icon(Icons.Rounded.UploadFile, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("İçe aktar")
                }
            }
        }
        items(vm.subs, key = { it.url }) { s ->
            Row(
                Modifier.fillMaxWidth().clickable { onChannel(s.url) }.padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Avatar(s.avatar, s.name)
                Spacer(Modifier.width(14.dp))
                Text(s.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** Abonelik dosyasini secip ViewModel'e verir. */
@Composable
fun rememberImportLauncher(vm: MainViewModel): () -> Unit {
    val ctx = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val text = runCatching {
                ctx.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) }
            }.getOrNull()
            if (text == null) vm.toast("✗ Dosya okunamadı") else vm.importSubscriptions(text)
        }
    }
    return { launcher.launch(arrayOf("application/json", "text/*", "application/octet-stream")) }
}

// ================================================================ Kanal

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChannelScreen(vm: MainViewModel, url: String, onBack: () -> Unit, bottomBar: @Composable () -> Unit) {
    val page = remember(url) { vm.channelPage(url) }
    val ch = page.channel
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(ch?.name ?: "Kanal", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Geri") } },
            )
        },
        bottomBar = bottomBar,
        snackbarHost = { SnackbarHost(vm.snackbar) },
    ) { pad ->
        when {
            ch == null && page.loading -> Box(Modifier.padding(pad)) { LoadingRow() }
            ch == null -> Box(Modifier.padding(pad)) {
                EmptyState(Icons.Rounded.VideoLibrary, "Kanal açılamadı", page.error ?: "")
            }
            else -> LazyColumn(Modifier.padding(pad).fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
                item { ChannelHeader(vm, ch) }
                itemsIndexed(page.items, key = { _, v -> v.url }) { i, v ->
                    VideoCard(v, onPlay = { vm.playVideo(v) }, onChannel = null, showChannel = false)
                    if (i >= page.items.size - 3 && page.hasMore) LaunchedEffect(page.items.size) { page.more() }
                }
                if (page.loading) item { LoadingRow() }
            }
        }
    }
}

@Composable
private fun ChannelHeader(vm: MainViewModel, ch: YouTube.Channel) {
    Column(Modifier.fillMaxWidth()) {
        if (ch.banner != null) {
            AsyncImage(
                ch.banner, contentDescription = null, contentScale = ContentScale.Crop,
                modifier = Modifier
                    .padding(horizontal = 16.dp)
                    .fillMaxWidth()
                    .aspectRatio(4.5f)
                    .clip(MaterialTheme.shapes.medium)
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh),
            )
        }
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Avatar(ch.avatar, ch.name, size = 64)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(ch.name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, maxLines = 2)
                if (ch.subscribers >= 0) {
                    Text(
                        "${shortCount(ch.subscribers)} abone", style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        val subscribed = vm.isSubscribed(ch.url)
        if (subscribed) {
            FilledTonalButton(onClick = { vm.unsubscribe(ch.url) }, modifier = Modifier.padding(horizontal = 16.dp).fillMaxWidth()) {
                Text("Abone olundu ✓")
            }
        } else {
            Button(onClick = { vm.subscribe(ch) }, modifier = Modifier.padding(horizontal = 16.dp).fillMaxWidth()) {
                Text("Abone ol")
            }
        }
        Text(
            "Videolar", style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(start = 16.dp, top = 20.dp, bottom = 4.dp),
        )
    }
}
