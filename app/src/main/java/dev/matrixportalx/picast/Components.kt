package dev.matrixportalx.picast

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage

// ---------------------------------------------------------------- bicimler

/** 1234 -> "1,2 B"; 6140000 -> "6,1 Mn" (YouTube'un Turkce kisaltmalari). */
fun shortCount(n: Long): String = when {
    n < 0 -> ""
    n < 1_000 -> n.toString()
    n < 1_000_000 -> one(n / 1_000.0) + " B"
    n < 1_000_000_000 -> one(n / 1_000_000.0) + " Mn"
    else -> one(n / 1_000_000_000.0) + " Mr"
}

private fun one(x: Double): String =
    if (x >= 100 || x == Math.floor(x)) x.toLong().toString() else String.format("%.1f", x).replace('.', ',')

/** 2075 -> "34:35"; 3725 -> "1:02:05" */
fun clock(sec: Double): String {
    if (sec.isNaN() || sec < 0) return "--:--"
    val t = sec.toLong()
    val h = t / 3600
    val m = (t % 3600) / 60
    val s = t % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

fun videoMeta(v: YouTube.Video, withChannel: Boolean = true): String = listOfNotNull(
    v.channel.takeIf { withChannel && it.isNotBlank() },
    shortCount(v.views).takeIf { it.isNotBlank() }?.let { if (v.live) "$it izleyici" else "$it görüntüleme" },
    v.ago,
).joinToString(" · ")

// ---------------------------------------------------------------- gezinme

/** Ekranlar arasi gecis ve video islemleri; her listeye ayni sekilde verilir. */
class Nav(
    val vm: MainViewModel,
    val channel: (String) -> Unit,
    val playlist: (String) -> Unit,
    val details: (String) -> Unit,
    val openPage: (String) -> Unit,
)

// ---------------------------------------------------------------- video

/** Kucuk resim: sinema oranli, kenarda keskin sure/CANLI etiketi, izlenmisse mercan cizgi. */
@Composable
fun Thumb(v: YouTube.Video, progress: Float?, modifier: Modifier = Modifier, corner: androidx.compose.ui.graphics.Shape = MaterialTheme.shapes.medium) {
    val extra = PiCast.extra
    Box(
        modifier
            .aspectRatio(16f / 9f)
            .clip(corner)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh),
    ) {
        if (v.thumb != null) {
            AsyncImage(v.thumb, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
        val badge = when {
            v.live -> "CANLI"
            v.short -> "SHORTS"
            v.durationSec > 0 -> clock(v.durationSec.toDouble())
            else -> null
        }
        if (badge != null) {
            Text(
                badge,
                style = MaterialTheme.typography.labelMedium.merge(Tabular),
                color = if (v.live) MaterialTheme.colorScheme.onTertiary else Color.White,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(8.dp)
                    .clip(MaterialTheme.shapes.extraSmall)
                    .background(if (v.live) extra.live else extra.scrim)
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            )
        }
        if (progress != null && progress > 0f) {
            Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(3.dp).background(Color(0x66000000))) {
                Box(Modifier.fillMaxWidth(progress).fillMaxHeight().background(MaterialTheme.colorScheme.primary))
            }
        }
    }
}

/** ⋮ menusu: oynat, bastan oynat, siraya ekle, ayrintilar, kanal. */
@Composable
private fun VideoMenu(v: YouTube.Video, nav: Nav, resumable: Boolean, onChannel: (() -> Unit)?) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }, modifier = Modifier.size(40.dp)) {
            Icon(Icons.Rounded.MoreVert, "Seçenekler", tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(text = { Text("TV'de oynat") }, leadingIcon = { Icon(Icons.Rounded.Tv, null) },
                onClick = { open = false; nav.vm.playVideo(v) })
            if (resumable) {
                DropdownMenuItem(text = { Text("Baştan oynat") }, leadingIcon = { Icon(Icons.Rounded.Replay, null) },
                    onClick = { open = false; nav.vm.playVideo(v, resume = false) })
            }
            if (!v.live) {
                DropdownMenuItem(text = { Text("Sıraya ekle") }, leadingIcon = { Icon(Icons.AutoMirrored.Rounded.PlaylistAdd, null) },
                    onClick = { open = false; nav.vm.playVideo(v, queue = true) })
            }
            DropdownMenuItem(text = { Text("Ayrıntılar") }, leadingIcon = { Icon(Icons.Rounded.Info, null) },
                onClick = { open = false; nav.details(v.url) })
            if (onChannel != null) {
                DropdownMenuItem(text = { Text("Kanala git") }, leadingIcon = { Icon(Icons.Rounded.Person, null) },
                    onClick = { open = false; onChannel() })
            }
        }
    }
}

/**
 * Video: dokununca TV'de oynar, uzun basinca ayrintilar. Kompakt ayarinda yan yana satir.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun VideoItem(v: YouTube.Video, nav: Nav, showChannel: Boolean = true, modifier: Modifier = Modifier) {
    val entry = remember(v.url, nav.vm.history) { nav.vm.history.firstOrNull { Library.sameVideo(it.video.url, v.url) } }
    val progress = entry?.progress?.takeIf { it > 0.02f }
    val onChannel = if (showChannel) v.channelUrl?.let { u -> { nav.channel(u) } } else null
    val click = Modifier.combinedClickable(onClick = { nav.vm.playVideo(v) }, onLongClick = { nav.details(v.url) })

    if (nav.vm.compactList) {
        Row(modifier.fillMaxWidth().then(click).padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Thumb(v, progress, Modifier.width(150.dp), MaterialTheme.shapes.small)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(v.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(videoMeta(v, showChannel), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            VideoMenu(v, nav, entry?.resumable == true, onChannel)
        }
        return
    }
    Column(modifier.fillMaxWidth().then(click).padding(horizontal = 16.dp, vertical = 10.dp)) {
        Thumb(v, progress, Modifier.fillMaxWidth())
        Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f).padding(top = 2.dp)) {
                Text(v.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                val meta = videoMeta(v, showChannel)
                if (meta.isNotBlank()) {
                    Text(meta, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 3.dp))
                }
            }
            VideoMenu(v, nav, entry?.resumable == true, onChannel)
        }
    }
}

/**
 * Uyarlanir video izgarasi: telefonda tek sutun, yatayda / tablette birden cok.
 * header: listenin ustunde tum genisligi kaplayan icerik.
 */
@Composable
fun VideoGrid(
    items: List<YouTube.Video>,
    nav: Nav,
    loading: Boolean = false,
    hasMore: Boolean = false,
    onMore: () -> Unit = {},
    showChannel: Boolean = true,
    header: LazyGridScope.() -> Unit = {},
) {
    val min = if (nav.vm.compactList) 420.dp else 340.dp
    LazyVerticalGrid(
        columns = GridCells.Adaptive(min),
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 24.dp),
    ) {
        header()
        itemsIndexed(items, key = { _, v -> v.url }) { i, v ->
            VideoItem(v, nav, showChannel, Modifier.animateItem())
            if (i >= items.size - 4 && hasMore) LaunchedEffect(items.size) { onMore() }
        }
        if (loading) item(span = { GridItemSpan(maxLineSpan) }) { LoadingRow() }
    }
}

fun LazyGridScope.fullWidth(key: Any? = null, content: @Composable () -> Unit) {
    item(key = key, span = { GridItemSpan(maxLineSpan) }) { content() }
}

// ---------------------------------------------------------------- devam et

/** Yarida kalan videolar seridi: Akis'in odak noktasi. */
@Composable
fun ContinueRow(entries: List<HistoryEntry>, nav: Nav) {
    if (entries.isEmpty()) return
    Column(Modifier.padding(top = 4.dp, bottom = 12.dp)) {
        Eyebrow("Kaldığın yerden", Modifier.padding(horizontal = 20.dp))
        Spacer(Modifier.height(10.dp))
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(entries, key = { it.video.url }) { e ->
                Column(
                    Modifier
                        .width(248.dp)
                        .clip(MaterialTheme.shapes.large)
                        .background(MaterialTheme.colorScheme.surfaceContainer)
                        .clickable { nav.vm.playVideo(e.video) }
                        .padding(bottom = 12.dp),
                ) {
                    Thumb(e.video, e.progress, Modifier.fillMaxWidth(), MaterialTheme.shapes.large)
                    Text(e.video.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 10.dp))
                    Text(
                        "${clock(e.pos)} / ${clock(e.dur)}", style = MaterialTheme.typography.labelMedium.merge(Tabular),
                        color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(start = 12.dp, top = 4.dp),
                    )
                }
            }
        }
    }
}

// ---------------------------------------------------------------- kucuk parcalar

/** Kucuk, aralikli, buyuk harfli bolum basligi. */
@Composable
fun Eyebrow(text: String, modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.onSurfaceVariant) {
    Text(text.uppercase(java.util.Locale("tr")), style = MaterialTheme.typography.labelSmall, color = color, modifier = modifier)
}

/** Yuvarlak kanal resmi; resim yoksa adin ilk harfi. */
@Composable
fun Avatar(url: String?, name: String, size: Int = 44) {
    Box(
        Modifier.size(size.dp).clip(CircleShape).background(MaterialTheme.colorScheme.secondaryContainer),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            name.trim().firstOrNull()?.uppercase() ?: "?",
            color = MaterialTheme.colorScheme.onSecondaryContainer,
            style = MaterialTheme.typography.titleMedium,
        )
        if (url != null) {
            AsyncImage(url, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
    }
}

/** Bos liste / ilk kullanim: buyuk baslik, aciklama, istege bagli dugme. */
@Composable
fun EmptyState(
    icon: ImageVector,
    title: String,
    text: String,
    action: String? = null,
    onAction: (() -> Unit)? = null,
) {
    Column(
        Modifier.fillMaxSize().padding(horizontal = 36.dp, vertical = 24.dp),
        horizontalAlignment = Alignment.Start,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(icon, null, Modifier.size(40.dp), tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.height(18.dp))
        Text(title, style = MaterialTheme.typography.headlineMedium)
        Spacer(Modifier.height(10.dp))
        Text(text, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (action != null && onAction != null) {
            Spacer(Modifier.height(24.dp))
            Button(onClick = onAction, contentPadding = PaddingValues(horizontal = 22.dp, vertical = 14.dp)) {
                Text(action, style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

/** Liste sonunda "yukleniyor" gostergesi. */
@Composable
fun LoadingRow() {
    Box(Modifier.fillMaxWidth().padding(28.dp), contentAlignment = Alignment.Center) {
        CircularProgressIndicator(Modifier.size(26.dp), strokeWidth = 3.dp, color = MaterialTheme.colorScheme.secondary)
    }
}

// ---------------------------------------------------------------- alt cubuk

/**
 * Ozel alt gezinme cubugu: standart "hap" gostergesi yerine secili sekmede mercan nokta,
 * renk ve agirlik gecisi (yayli). Sistem cubugunun altina tasar, icerik ona gore bosluk birakir.
 */
@Composable
fun BottomBar(items: List<Pair<String, ImageVector>>, selected: Int, onSelect: (Int) -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant, thickness = 0.5.dp)
            Row(Modifier.fillMaxWidth().navigationBarsPadding().height(64.dp)) {
                items.forEachIndexed { i, (label, icon) ->
                    val on = i == selected
                    val color by animateColorAsState(
                        if (on) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f),
                        label = "renk",
                    )
                    val dot by animateDpAsState(if (on) 5.dp else 0.dp, spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessMedium), label = "nokta")
                    Column(
                        Modifier.weight(1f).fillMaxHeight().clickable { onSelect(i) },
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Icon(icon, label, tint = color, modifier = Modifier.size(24.dp))
                        Text(
                            label, color = color, textAlign = TextAlign.Center,
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = if (on) FontWeight.Bold else FontWeight.Medium),
                            modifier = Modifier.padding(top = 2.dp),
                        )
                        Spacer(Modifier.height(3.dp))
                        Box(Modifier.size(dot).clip(CircleShape).background(MaterialTheme.colorScheme.primary))
                    }
                }
            }
        }
    }
}

/** Ekranin ustune sicak bir isik: duz siyah zemin yerine "aydinlatilmis" his. */
@Composable
fun Glow(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(220.dp).background(PiCast.extra.glow))
}

