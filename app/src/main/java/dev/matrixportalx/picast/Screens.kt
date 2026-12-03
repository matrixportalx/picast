package dev.matrixportalx.picast

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.NorthWest
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Subscriptions
import androidx.compose.material.icons.rounded.ThumbUp
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage

// ================================================================ Akis

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FeedScreen(nav: Nav, onImport: () -> Unit, onSearch: () -> Unit) {
    val vm = nav.vm
    LaunchedEffect(vm.subs.size) { if (vm.feedSource == null) vm.refreshFeed() }
    val items = vm.visible(if (vm.feedSource == null) vm.feedItems else vm.kioskItems)
    val resume = vm.history.filter { it.resumable }.take(10)

    Box(Modifier.fillMaxSize()) {
        Glow()
        PullToRefreshBox(
            isRefreshing = vm.feedLoading,
            onRefresh = { if (vm.feedSource == null) vm.refreshFeed(force = true) else vm.selectFeedSource(vm.feedSource) },
            modifier = Modifier.fillMaxSize(),
        ) {
            VideoGrid(items, nav, loading = vm.feedLoading && items.isEmpty()) {
                fullWidth("devam") { ContinueRow(resume, nav) }
                fullWidth("kaynak") {
                    Row(
                        Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        SourceChip("Abonelikler", vm.feedSource == null) { vm.selectFeedSource(null) }
                        YouTube.KIOSKS.forEach { (id, name) -> SourceChip(name, vm.feedSource == id) { vm.selectFeedSource(id) } }
                    }
                }
                if (vm.feedSource == null && vm.subs.isEmpty()) {
                    fullWidth("bos") {
                        Box(Modifier.height(420.dp)) {
                            EmptyState(
                                Icons.Rounded.Subscriptions, "Akışın burada toplanır",
                                "Bir kanalı arayıp sayfasında \"Abone ol\"a dokun ya da NewPipe'tan dışa aktardığın " +
                                    "abonelik dosyasını içe aktar.",
                                "Dosyadan içe aktar", onImport,
                            )
                        }
                    }
                } else if (items.isEmpty() && !vm.feedLoading) {
                    fullWidth("liste-bos") {
                        Box(Modifier.height(360.dp)) {
                            EmptyState(Icons.Rounded.VideoLibrary, "Liste boş", "Aşağı çekerek yenile ya da arama yap.", "Ara", onSearch)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SourceChip(label: String, selected: Boolean, onClick: () -> Unit) {
    FilterChip(
        selected = selected, onClick = onClick, label = { Text(label, style = MaterialTheme.typography.labelLarge) },
        shape = MaterialTheme.shapes.small,
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = MaterialTheme.colorScheme.onSurface,
            selectedLabelColor = MaterialTheme.colorScheme.surface,
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        ),
        border = null,
    )
}

// ================================================================ Arama

@Composable
fun SearchScreen(nav: Nav) {
    val vm = nav.vm
    val focus = LocalFocusManager.current
    var editing by remember { mutableStateOf(false) }

    fun submit(text: String = vm.query) {
        val q = text.trim()
        if (q.isBlank()) return
        focus.clearFocus()
        editing = false
        when {
            // Baglanti yapistirildiysa: YouTube/dogrudan video TV'ye, diger sayfalar tarayicida
            YouTube.isYouTube(q) || VideoSniffer.kindFromUrl(q) != null -> vm.playUrl(q, null, emptyMap())
            q.startsWith("http://") || q.startsWith("https://") -> nav.openPage(q)
            else -> vm.search(q)
        }
    }

    Column(Modifier.fillMaxSize()) {
        OutlinedTextField(
            value = vm.query,
            onValueChange = { vm.onQueryChange(it); editing = true },
            placeholder = { Text("YouTube'da ara ya da bağlantı yapıştır") },
            leadingIcon = { Icon(Icons.Rounded.Search, null) },
            trailingIcon = {
                if (vm.query.isNotEmpty()) IconButton(onClick = { vm.onQueryChange(""); editing = true }) { Icon(Icons.Rounded.Clear, "Temizle") }
            },
            singleLine = true,
            shape = MaterialTheme.shapes.extraLarge,
            textStyle = MaterialTheme.typography.bodyLarge,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { submit() }),
            colors = OutlinedTextFieldDefaults.colors(
                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                unfocusedBorderColor = Color.Transparent,
                focusedBorderColor = MaterialTheme.colorScheme.outline,
            ),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        )

        // Yazarken: oneriler; bos kutu: son aramalar
        val showSuggest = editing && vm.query.isNotBlank() && vm.suggestions.isNotEmpty()
        val showRecent = (editing || !vm.searched) && vm.query.isBlank() && vm.recentSearches.isNotEmpty()
        if (showSuggest || showRecent) {
            LazyColumn(Modifier.fillMaxSize()) {
                if (showRecent) item { Eyebrow("Son aramalar", Modifier.padding(start = 20.dp, top = 8.dp, bottom = 4.dp)) }
                items(if (showSuggest) vm.suggestions else vm.recentSearches) { s ->
                    Row(
                        Modifier.fillMaxWidth().clickable { vm.query = s; submit(s) }.padding(start = 20.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(if (showSuggest) Icons.Rounded.Search else Icons.Rounded.History, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.width(16.dp))
                        Text(s, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (showSuggest) {
                            IconButton(onClick = { vm.onQueryChange(s) }) { Icon(Icons.Rounded.NorthWest, "Kutuya al", tint = MaterialTheme.colorScheme.onSurfaceVariant) }
                        } else {
                            IconButton(onClick = { vm.forgetSearch(s) }) { Icon(Icons.Rounded.Close, "Unut", tint = MaterialTheme.colorScheme.onSurfaceVariant) }
                        }
                    }
                }
            }
            return@Column
        }

        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            YouTube.SEARCH_FILTERS.forEach { (id, name) -> SourceChip(name, vm.searchFilter == id) { vm.setFilter(id) } }
        }
        Spacer(Modifier.height(4.dp))

        when {
            !vm.searched -> EmptyState(
                Icons.Rounded.Link, "Ne izlemek istersin?",
                "YouTube'da ara ya da bir video bağlantısı yapıştır. Film sitesi bağlantıları \"Web\" sekmesinde açılır.",
            )
            vm.searchLoading && vm.searchItems.isEmpty() && vm.searchChannels.isEmpty() && vm.searchPlaylists.isEmpty() -> LoadingRow()
            vm.searchFilter == "channels" -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
                itemsIndexed(vm.searchChannels, key = { _, c -> c.url }) { i, c ->
                    ChannelRow(c.name, c.avatar, listOfNotNull(
                        c.subscribers.takeIf { it >= 0 }?.let { "${shortCount(it)} abone" },
                        c.videos.takeIf { it >= 0 }?.let { "$it video" },
                    ).joinToString(" · ")) { nav.channel(c.url) }
                    if (i >= vm.searchChannels.size - 4 && vm.searchHasMore) LaunchedEffect(vm.searchChannels.size) { vm.searchMore() }
                }
                if (vm.searchLoading) item { LoadingRow() }
            }
            vm.searchFilter == "playlists" -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
                itemsIndexed(vm.searchPlaylists, key = { _, p -> p.url }) { i, p ->
                    PlaylistRow(p) { nav.playlist(p.url) }
                    if (i >= vm.searchPlaylists.size - 4 && vm.searchHasMore) LaunchedEffect(vm.searchPlaylists.size) { vm.searchMore() }
                }
                if (vm.searchLoading) item { LoadingRow() }
            }
            else -> VideoGrid(vm.visible(vm.searchItems), nav, vm.searchLoading, vm.searchHasMore, { vm.searchMore() })
        }
    }
}

@Composable
fun ChannelRow(name: String, avatar: String?, meta: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Avatar(avatar, name, 52)
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (meta.isNotBlank()) Text(meta, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun PlaylistRow(p: YouTube.PlaylistItem, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(150.dp).aspectRatio(16f / 9f).clip(MaterialTheme.shapes.small).background(MaterialTheme.colorScheme.surfaceContainerHigh)) {
            if (p.thumb != null) AsyncImage(p.thumb, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            Row(
                Modifier.align(Alignment.BottomEnd).padding(6.dp).clip(MaterialTheme.shapes.extraSmall)
                    .background(PiCast.extra.scrim).padding(horizontal = 6.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.AutoMirrored.Rounded.PlaylistPlay, null, Modifier.size(14.dp), tint = Color.White)
                if (p.count >= 0) Text(" ${p.count}", style = MaterialTheme.typography.labelMedium.merge(Tabular), color = Color.White)
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(p.name, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(p.uploader, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        }
    }
}

// ================================================================ Kitaplik

@Composable
fun LibraryScreen(nav: Nav, onImport: () -> Unit) {
    val vm = nav.vm
    LaunchedEffect(Unit) { vm.refreshHistory() }
    val history = vm.history.take(30)
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        item { ContinueRow(vm.history.filter { it.resumable }.take(10), nav) }

        item { SectionHeader("Geçmiş", if (history.isNotEmpty()) "Temizle" else null) { vm.clearHistory() } }
        if (history.isEmpty()) {
            item {
                Text(
                    if (vm.historyEnabled) "İzlediğin videolar burada görünür." else "Geçmiş kapalı (Ayarlar).",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                )
            }
        }
        items(history, key = { "h" + it.video.url }) { e ->
            Row(Modifier.fillMaxWidth().clickable { nav.vm.playVideo(e.video) }.padding(start = 16.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Thumb(e.video, e.progress.takeIf { it > 0.02f }, Modifier.width(132.dp), MaterialTheme.shapes.small)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(e.video.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(
                        listOfNotNull(e.video.channel.ifBlank { null }, YouTube.agoText(e.at)).joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
                    )
                }
                IconButton(onClick = { vm.removeHistory(e.video.url) }) {
                    Icon(Icons.Rounded.Close, "Geçmişten çıkar", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }

        item { SectionHeader("Favori sayfalar · ${vm.favorites.size}", null) {} }
        if (vm.favorites.isEmpty()) {
            item {
                Text(
                    "Web sekmesinde bir sayfayı açıp ☆ ile ekle.",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                )
            }
        }
        items(vm.favorites, key = { "f" + it.url }) { f ->
            FavoriteRow(
                f, onOpen = { nav.openPage(f.url) },
                onRename = { vm.renameFavorite(f.url, it) }, onRemove = { vm.removeFavorite(f.url) },
            )
        }

        item { SectionHeader("Abonelikler · ${vm.subs.size}", "İçe aktar", onImport) }
        if (vm.subs.isEmpty()) {
            item {
                Text(
                    "NewPipe'ta: Ayarlar → İçerik → \"Abonelikleri dışa aktar\". Oluşan dosyayı \"İçe aktar\" ile seç. " +
                        "Google Takeout'tan alınan abonelikler.csv de olur.",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                )
            }
        }
        items(vm.subs, key = { "s" + it.url }) { s -> ChannelRow(s.name, s.avatar, "") { nav.channel(s.url) } }
    }
}

@Composable
private fun SectionHeader(title: String, action: String?, onAction: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 20.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
        if (action != null) TextButton(onClick = onAction) { Text(action) }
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

// ================================================================ ust ekranlar (kanal, liste, ayrinti)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PageScaffold(title: String, nav: Nav, onBack: () -> Unit, bottomBar: @Composable () -> Unit, content: @Composable () -> Unit) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleLarge) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Geri") } },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
        bottomBar = bottomBar,
        snackbarHost = { SnackbarHost(nav.vm.snackbar) },
    ) { pad -> Box(Modifier.padding(pad).fillMaxSize()) { content() } }
}

@Composable
fun ChannelScreen(nav: Nav, url: String, onBack: () -> Unit, bottomBar: @Composable () -> Unit) {
    val page = remember(url) { nav.vm.channelPage(url) }
    val ch = page.header
    PageScaffold(ch?.name ?: "Kanal", nav, onBack, bottomBar) {
        when {
            ch == null && page.loading -> LoadingRow()
            ch == null -> EmptyState(Icons.Rounded.VideoLibrary, "Kanal açılamadı", page.error ?: "")
            else -> VideoGrid(nav.vm.visible(page.items), nav, page.loading, page.hasMore, { page.more() }, showChannel = false) {
                fullWidth("baslik") { ChannelHeader(nav, ch, page.items) }
            }
        }
    }
}

@Composable
private fun ChannelHeader(nav: Nav, ch: YouTube.Channel, items: List<YouTube.Video>) {
    val vm = nav.vm
    Column(Modifier.fillMaxWidth()) {
        Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
            Box(
                Modifier.fillMaxWidth().aspectRatio(3.6f).clip(MaterialTheme.shapes.large)
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh),
            ) {
                if (ch.banner != null) AsyncImage(ch.banner, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            }
        }
        // Avatar kapak resminin ustune tasar (katman, derinlik)
        Row(Modifier.padding(start = 28.dp, end = 16.dp).offset(y = (-26).dp), verticalAlignment = Alignment.Bottom) {
            Box(Modifier.clip(androidx.compose.foundation.shape.CircleShape).background(MaterialTheme.colorScheme.background).padding(4.dp)) {
                Avatar(ch.avatar, ch.name, 76)
            }
        }
        Column(Modifier.padding(horizontal = 20.dp).offset(y = (-14).dp)) {
            Text(ch.name, style = MaterialTheme.typography.headlineMedium, maxLines = 2)
            if (ch.subscribers >= 0) {
                Text("${shortCount(ch.subscribers)} abone", style = MaterialTheme.typography.bodyMedium.merge(Tabular),
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (vm.isSubscribed(ch.url)) {
                    OutlinedButton(onClick = { vm.unsubscribe(ch.url) }) { Text("Abone olundu ✓") }
                } else {
                    Button(
                        onClick = { vm.subscribe(ch) },
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.onSurface, contentColor = MaterialTheme.colorScheme.surface),
                    ) { Text("Abone ol") }
                }
                if (items.isNotEmpty()) {
                    FilledTonalButton(onClick = { vm.playAll(items) }) {
                        Icon(Icons.Rounded.PlayArrow, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Hepsini oynat")
                    }
                }
            }
        }
        Eyebrow("Videolar", Modifier.padding(start = 20.dp, top = 4.dp, bottom = 4.dp))
    }
}

@Composable
fun PlaylistScreen(nav: Nav, url: String, onBack: () -> Unit, bottomBar: @Composable () -> Unit) {
    val page = remember(url) { nav.vm.playlistPage(url) }
    val h = page.header
    PageScaffold(h?.name ?: "Oynatma listesi", nav, onBack, bottomBar) {
        when {
            h == null && page.loading -> LoadingRow()
            h == null -> EmptyState(Icons.AutoMirrored.Rounded.PlaylistPlay, "Liste açılamadı", page.error ?: "")
            else -> VideoGrid(page.items, nav, page.loading, page.hasMore, { page.more() }) {
                fullWidth("baslik") {
                    Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
                        Eyebrow("Oynatma listesi · ${h.count} video")
                        Spacer(Modifier.height(6.dp))
                        Text(h.name, style = MaterialTheme.typography.headlineMedium)
                        if (h.uploader.isNotBlank()) Text(h.uploader, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.height(14.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Button(onClick = { nav.vm.playAll(page.items) }, enabled = page.items.isNotEmpty()) {
                                Icon(Icons.Rounded.PlayArrow, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("TV'de oynat")
                            }
                        }
                        Text(
                            "İlk video hemen başlar, sonraki (en fazla 50) video sıraya eklenir.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 8.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun DetailsScreen(nav: Nav, url: String, onBack: () -> Unit, bottomBar: @Composable () -> Unit) {
    val vm = nav.vm
    val page = remember(url) { vm.detailsPage(url) }
    val d = page.details
    PageScaffold("", nav, onBack, bottomBar) {
        when {
            d == null && page.error == null -> LoadingRow()
            d == null -> EmptyState(Icons.Rounded.VideoLibrary, "Video açılamadı", page.error ?: "")
            else -> {
                val v = d.video
                val entry = vm.history.firstOrNull { Library.sameVideo(it.video.url, v.url) }
                VideoGrid(vm.visible(d.related), nav) {
                    fullWidth("kahraman") {
                        Column(Modifier.fillMaxWidth()) {
                            Box(Modifier.padding(horizontal = 16.dp)) {
                                Thumb(v, entry?.progress?.takeIf { it > 0.02f }, Modifier.fillMaxWidth(), MaterialTheme.shapes.large)
                                Box(
                                    Modifier.matchParentSize().clip(MaterialTheme.shapes.large)
                                        .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0x99000000)))),
                                )
                                FilledIconButton(
                                    onClick = { vm.playVideo(v) },
                                    modifier = Modifier.align(Alignment.Center).size(68.dp),
                                ) { Icon(Icons.Rounded.PlayArrow, "TV'de oynat", Modifier.size(38.dp)) }
                            }
                            Column(Modifier.padding(horizontal = 20.dp, vertical = 14.dp)) {
                                Text(v.title, style = MaterialTheme.typography.headlineSmall)
                                Spacer(Modifier.height(6.dp))
                                Text(videoMeta(v, false), style = MaterialTheme.typography.bodyMedium.merge(Tabular),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Spacer(Modifier.height(14.dp))
                                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Button(onClick = { vm.playVideo(v) }) {
                                        Icon(Icons.Rounded.PlayArrow, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
                                        Text(if (entry?.resumable == true) "Devam et · ${clock(entry.pos)}" else "TV'de oynat")
                                    }
                                    if (entry?.resumable == true) {
                                        FilledTonalButton(onClick = { vm.playVideo(v, resume = false) }) {
                                            Icon(Icons.Rounded.Replay, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Baştan")
                                        }
                                    }
                                    if (!v.live) {
                                        FilledTonalButton(onClick = { vm.playVideo(v, queue = true) }) {
                                            Icon(Icons.AutoMirrored.Rounded.PlaylistAdd, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Sıraya ekle")
                                        }
                                    }
                                    if (d.likes >= 0) {
                                        AssistChip(onClick = {}, label = { Text(shortCount(d.likes)) },
                                            leadingIcon = { Icon(Icons.Rounded.ThumbUp, null, Modifier.size(16.dp)) })
                                    }
                                }
                            }
                            // kanal
                            Row(
                                Modifier.fillMaxWidth().clickable(enabled = v.channelUrl != null) { v.channelUrl?.let(nav.channel) }
                                    .padding(horizontal = 20.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Avatar(d.channelAvatar, v.channel, 44)
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(v.channel, style = MaterialTheme.typography.titleMedium, maxLines = 1)
                                    if (d.subscribers >= 0) Text("${shortCount(d.subscribers)} abone", style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            if (d.description.isNotBlank()) Description(d.description)
                            if (d.related.isNotEmpty()) Eyebrow("Sıradakiler", Modifier.padding(start = 20.dp, top = 16.dp, bottom = 2.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Description(text: String) {
    var open by remember { mutableStateOf(false) }
    Column(
        Modifier.padding(horizontal = 16.dp, vertical = 8.dp).fillMaxWidth().clip(MaterialTheme.shapes.medium)
            .background(MaterialTheme.colorScheme.surfaceContainer).clickable { open = !open }
            .padding(14.dp).animateContentSize(),
    ) {
        Text(text, style = MaterialTheme.typography.bodyMedium, maxLines = if (open) Int.MAX_VALUE else 3, overflow = TextOverflow.Ellipsis)
        Text(if (open) "Daha az" else "Devamı", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 6.dp))
    }
}

