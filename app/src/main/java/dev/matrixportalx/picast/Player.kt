package dev.matrixportalx.picast

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.VolumeDown
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.Forward30
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.Replay30
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.json.JSONObject

/** Alt cubuk: TV'de oynayan (ya da hazirlanan) video. Dokununca kumanda acilir. */
@Composable
fun MiniPlayer(vm: MainViewModel, onOpen: () -> Unit) {
    val st = vm.status
    val pending = vm.pending
    if (pending == null && !vm.isPlaying) return
    val loading = pending != null || st?.optBoolean("loading") == true
    val title = pending ?: st?.optString("title").orEmpty().ifBlank { "Oynatılıyor" }
    val pos = st?.optDouble("pos", 0.0)?.takeIf { !it.isNaN() } ?: 0.0
    val dur = st?.optDouble("duration", 0.0)?.takeIf { !it.isNaN() } ?: 0.0
    val thumb = NowPlaying.video?.takeIf { it.title == title }

    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = MaterialTheme.shapes.large,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
    ) {
        Column {
            Row(
                Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(start = 10.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (thumb != null) {
                    Thumb(thumb, null, Modifier.width(72.dp), MaterialTheme.shapes.small)
                } else {
                    Box(Modifier.size(width = 72.dp, height = 40.dp).clip(MaterialTheme.shapes.small).background(MaterialTheme.colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center) { Icon(Icons.Rounded.Tv, null, tint = MaterialTheme.colorScheme.onPrimaryContainer) }
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                    Text(
                        if (pending != null) "TV'de hazırlanıyor…" else if (loading) "Yükleniyor…" else "${clock(pos)} / ${clock(dur)}",
                        style = MaterialTheme.typography.labelMedium.merge(Tabular), color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (pending == null) {
                    IconButton(onClick = { vm.togglePause() }) {
                        Icon(if (st?.optBoolean("paused") == true) Icons.Rounded.PlayArrow else Icons.Rounded.Pause, "Oynat/Duraklat")
                    }
                    if (vm.queueTitles.isNotEmpty()) IconButton(onClick = { vm.next() }) { Icon(Icons.Rounded.SkipNext, "Sonraki") }
                }
            }
            if (loading) LinearProgressIndicator(Modifier.fillMaxWidth().height(2.dp), color = MaterialTheme.colorScheme.primary)
            else LinearProgressIndicator(
                progress = { if (dur > 0) (pos / dur).toFloat().coerceIn(0f, 1f) else 0f },
                modifier = Modifier.fillMaxWidth().height(2.dp),
                color = MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
            )
        }
    }
}

/** Tam ekran kumanda: ilerleme, ileri/geri, ses duzeyi, ses ve altyazi parcalari, sira. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RemoteScreen(vm: MainViewModel, onBack: () -> Unit) {
    val st = vm.status
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Kumanda", style = MaterialTheme.typography.titleLarge) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Geri") } },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
        snackbarHost = { SnackbarHost(vm.snackbar) },
    ) { pad ->
        if (!vm.isPlaying || st == null) {
            Box(Modifier.padding(pad)) {
                EmptyState(Icons.Rounded.Tv, "TV'de bir şey oynamıyor", "Bir videoya dokununca burada kumanda açılır.")
            }
            return@Scaffold
        }
        val dur = st.optDouble("duration", 0.0).takeIf { !it.isNaN() } ?: 0.0
        val pos = st.optDouble("pos", 0.0).takeIf { !it.isNaN() } ?: 0.0
        val paused = st.optBoolean("paused")
        val title = st.optString("title").ifBlank { "Oynatılıyor" }
        val now = NowPlaying.video?.takeIf { it.title == title }

        Box(Modifier.padding(pad).fillMaxSize()) {
            Glow()
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
                if (now != null) {
                    Thumb(now, null, Modifier.fillMaxWidth(), MaterialTheme.shapes.large)
                    Spacer(Modifier.height(18.dp))
                }
                Eyebrow("TV'de oynuyor", color = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.height(6.dp))
                Text(title, style = MaterialTheme.typography.headlineSmall, maxLines = 3, overflow = TextOverflow.Ellipsis)
                val info = listOfNotNull(
                    now?.channel?.ifBlank { null },
                    st.optInt("height").takeIf { it > 0 }?.let { "${it}p" },
                    if (st.optString("hwdec").let { it.isNotBlank() && it != "no" && it != "null" }) "donanım" else null,
                ).joinToString(" · ")
                if (info.isNotBlank()) Text(info, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

                // ilerleme: surukleme bitince TV'de o noktaya gidilir
                Spacer(Modifier.height(20.dp))
                var dragging by remember { mutableStateOf<Float?>(null) }
                val shown = dragging?.toDouble() ?: pos
                Slider(
                    value = if (dur > 0) shown.toFloat().coerceIn(0f, dur.toFloat()) else 0f,
                    onValueChange = { dragging = it },
                    onValueChangeFinished = { dragging?.let { vm.seekTo(it.toDouble()) }; dragging = null },
                    valueRange = 0f..(if (dur > 0) dur.toFloat() else 1f),
                    enabled = dur > 0,
                )
                Row(Modifier.fillMaxWidth()) {
                    Text(clock(shown), style = MaterialTheme.typography.labelMedium.merge(Tabular), modifier = Modifier.weight(1f))
                    Text(if (dur > 0) "-" + clock(dur - shown) else "CANLI", style = MaterialTheme.typography.labelMedium.merge(Tabular),
                        color = if (dur > 0) MaterialTheme.colorScheme.onSurfaceVariant else PiCast.extra.live)
                }

                Spacer(Modifier.height(12.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { vm.seekBy(-30) }) { Icon(Icons.Rounded.Replay30, "30 sn geri", Modifier.size(30.dp)) }
                    IconButton(onClick = { vm.seekBy(-10) }) { Icon(Icons.Rounded.Replay10, "10 sn geri", Modifier.size(34.dp)) }
                    FilledIconButton(onClick = { vm.togglePause() }, modifier = Modifier.size(80.dp)) {
                        Icon(if (paused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause, "Oynat/Duraklat", Modifier.size(44.dp))
                    }
                    IconButton(onClick = { vm.seekBy(10) }) { Icon(Icons.Rounded.Forward10, "10 sn ileri", Modifier.size(34.dp)) }
                    IconButton(onClick = { vm.seekBy(30) }) { Icon(Icons.Rounded.Forward30, "30 sn ileri", Modifier.size(30.dp)) }
                }

                // ses duzeyi (telefonun ses tuslari da calisir)
                Spacer(Modifier.height(16.dp))
                val volume = st.optDouble("volume", 100.0).takeIf { !it.isNaN() } ?: 100.0
                var vDrag by remember { mutableStateOf<Float?>(null) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.AutoMirrored.Rounded.VolumeDown, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Slider(
                        value = vDrag ?: volume.toFloat().coerceIn(0f, 130f),
                        onValueChange = { vDrag = it },
                        onValueChangeFinished = { vDrag?.let { vm.setVolume(it.toDouble()) }; vDrag = null },
                        valueRange = 0f..130f,
                        colors = SliderDefaults.colors(thumbColor = MaterialTheme.colorScheme.secondary, activeTrackColor = MaterialTheme.colorScheme.secondary),
                        modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                    )
                    Icon(Icons.AutoMirrored.Rounded.VolumeUp, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("%${(vDrag ?: volume.toFloat()).toInt()}", style = MaterialTheme.typography.labelMedium.merge(Tabular),
                        modifier = Modifier.width(48.dp), textAlign = TextAlign.End)
                }

                val tracks = st.optJSONObject("tracks")
                TrackRow(vm, "Ses", "audio", tracks?.optJSONArray("audio"), allowOff = false)
                TrackRow(vm, "Altyazı", "sub", tracks?.optJSONArray("sub"), allowOff = true)

                // sira
                val queue = vm.queueTitles
                if (queue.isNotEmpty()) {
                    Spacer(Modifier.height(24.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Sırada · ${queue.size}", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                        TextButton(onClick = { vm.next() }) { Icon(Icons.Rounded.SkipNext, null); Text("Sonraki") }
                        TextButton(onClick = { vm.clearQueue() }) { Text("Temizle") }
                    }
                    queue.forEachIndexed { i, t ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("${i + 1}", style = MaterialTheme.typography.titleMedium.merge(Tabular),
                                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(28.dp))
                            Text(t, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            IconButton(onClick = { vm.removeFromQueue(i) }) { Icon(Icons.Rounded.Close, "Sıradan çıkar", tint = MaterialTheme.colorScheme.onSurfaceVariant) }
                        }
                    }
                }

                Spacer(Modifier.height(24.dp))
                OutlinedButton(
                    onClick = { vm.stop(); onBack() },
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier.align(Alignment.CenterHorizontally),
                ) {
                    Icon(Icons.Rounded.Stop, null)
                    Spacer(Modifier.width(6.dp))
                    Text("Oynatmayı durdur")
                }
                Spacer(Modifier.height(28.dp))
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TrackRow(vm: MainViewModel, label: String, type: String, arr: org.json.JSONArray?, allowOff: Boolean) {
    val list = (0 until (arr?.length() ?: 0)).mapNotNull { arr?.optJSONObject(it) }
    if (list.isEmpty() || (!allowOff && list.size < 2)) return   // tek ses parcasi: secim yok
    Spacer(Modifier.height(20.dp))
    Eyebrow(label)
    Spacer(Modifier.height(8.dp))
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        list.forEach { t: JSONObject ->
            val name = t.optString("title").takeIf { it.isNotBlank() && it != "null" }
                ?: t.optString("lang").takeIf { it.isNotBlank() && it != "null" }?.uppercase()
                ?: "#${t.optInt("id")}"
            FilterChip(
                selected = t.optBoolean("selected"),
                onClick = { vm.selectTrack(type, t.optInt("id")) },
                label = { Text(name) },
                shape = MaterialTheme.shapes.small,
            )
        }
        if (allowOff) {
            FilterChip(
                selected = list.none { it.optBoolean("selected") },
                onClick = { vm.selectTrack(type, "no") },
                label = { Text("Kapalı") },
                shape = MaterialTheme.shapes.small,
            )
        }
    }
}
