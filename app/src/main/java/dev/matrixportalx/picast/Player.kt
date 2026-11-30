package dev.matrixportalx.picast

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.VolumeDown
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.Forward30
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.Replay30
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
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
    val pos = st?.optDouble("pos", 0.0) ?: 0.0
    val dur = st?.optDouble("duration", 0.0) ?: 0.0

    Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = Modifier.fillMaxWidth()) {
        Column {
            if (loading) LinearProgressIndicator(Modifier.fillMaxWidth().height(2.dp))
            else LinearProgressIndicator(
                progress = { if (dur > 0 && !pos.isNaN()) (pos / dur).toFloat().coerceIn(0f, 1f) else 0f },
                modifier = Modifier.fillMaxWidth().height(2.dp),
            )
            Row(
                Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.Tv, null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                    Text(
                        if (pending != null) "TV'de hazırlanıyor…" else if (loading) "Yükleniyor…" else "${clock(pos)} / ${clock(dur)}",
                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (pending == null) {
                    IconButton(onClick = { vm.togglePause() }) {
                        Icon(if (st?.optBoolean("paused") == true) Icons.Rounded.PlayArrow else Icons.Rounded.Pause, "Oynat/Duraklat")
                    }
                    IconButton(onClick = { vm.stop() }) { Icon(Icons.Rounded.Stop, "Durdur") }
                }
            }
        }
    }
}

/** Tam ekran kumanda: ilerleme, ileri/geri, ses duzeyi, ses ve altyazi parcalari. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RemoteScreen(vm: MainViewModel, onBack: () -> Unit) {
    val st = vm.status
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Kumanda") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Geri") } },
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

        Column(
            Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.height(12.dp))
            Text(
                st.optString("title").ifBlank { "Oynatılıyor" }, style = MaterialTheme.typography.titleLarge,
                textAlign = TextAlign.Center, maxLines = 3, overflow = TextOverflow.Ellipsis,
            )
            val info = listOfNotNull(
                st.optInt("height").takeIf { it > 0 }?.let { "${it}p" },
                st.optString("codec").substringBefore(' ').ifBlank { null },
                if (st.optString("hwdec").let { it.isNotBlank() && it != "no" && it != "null" }) "donanım" else null,
            ).joinToString(" · ")
            if (info.isNotBlank()) {
                Text(info, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            // ilerleme: surukleme bitince TV'de o noktaya gidilir
            Spacer(Modifier.height(24.dp))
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
                Text(clock(shown), style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(1f))
                Text(clock(dur), style = MaterialTheme.typography.labelMedium)
            }

            // oynatma dugmeleri
            Spacer(Modifier.height(16.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                IconButton(onClick = { vm.seekBy(-30) }) { Icon(Icons.Rounded.Replay30, "30 sn geri", Modifier.size(30.dp)) }
                IconButton(onClick = { vm.seekBy(-10) }) { Icon(Icons.Rounded.Replay10, "10 sn geri", Modifier.size(34.dp)) }
                FilledIconButton(onClick = { vm.togglePause() }, modifier = Modifier.size(76.dp)) {
                    Icon(if (paused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause, "Oynat/Duraklat", Modifier.size(42.dp))
                }
                IconButton(onClick = { vm.seekBy(10) }) { Icon(Icons.Rounded.Forward10, "10 sn ileri", Modifier.size(34.dp)) }
                IconButton(onClick = { vm.seekBy(30) }) { Icon(Icons.Rounded.Forward30, "30 sn ileri", Modifier.size(30.dp)) }
            }

            // ses duzeyi
            Spacer(Modifier.height(20.dp))
            val volume = st.optDouble("volume", 100.0).takeIf { !it.isNaN() } ?: 100.0
            var vDrag by remember { mutableStateOf<Float?>(null) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.AutoMirrored.Rounded.VolumeDown, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Slider(
                    value = vDrag ?: volume.toFloat().coerceIn(0f, 130f),
                    onValueChange = { vDrag = it },
                    onValueChangeFinished = { vDrag?.let { vm.setVolume(it.toDouble()) }; vDrag = null },
                    valueRange = 0f..130f,
                    modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                )
                Icon(Icons.AutoMirrored.Rounded.VolumeUp, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("%${((vDrag ?: volume.toFloat())).toInt()}", style = MaterialTheme.typography.labelMedium, modifier = Modifier.width(48.dp), textAlign = TextAlign.End)
            }

            // ses ve altyazi parcalari
            val tracks = st.optJSONObject("tracks")
            TrackRow(vm, "Ses", "audio", tracks?.optJSONArray("audio"), allowOff = false)
            TrackRow(vm, "Altyazı", "sub", tracks?.optJSONArray("sub"), allowOff = true)

            Spacer(Modifier.height(24.dp))
            OutlinedButton(
                onClick = { vm.stop(); onBack() },
                colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
            ) {
                Icon(Icons.Rounded.Stop, null)
                Spacer(Modifier.width(6.dp))
                Text("Oynatmayı durdur")
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TrackRow(vm: MainViewModel, label: String, type: String, arr: org.json.JSONArray?, allowOff: Boolean) {
    val list = (0 until (arr?.length() ?: 0)).mapNotNull { arr?.optJSONObject(it) }
    if (list.isEmpty() || (!allowOff && list.size < 2)) return   // tek ses parcasi: secim yok
    Spacer(Modifier.height(20.dp))
    Text(
        label, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.fillMaxWidth(),
    )
    Spacer(Modifier.height(6.dp))
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        list.forEach { t: JSONObject ->
            val name = t.optString("title").takeIf { it.isNotBlank() && it != "null" }
                ?: t.optString("lang").takeIf { it.isNotBlank() && it != "null" }?.uppercase()
                ?: "#${t.optInt("id")}"
            FilterChip(
                selected = t.optBoolean("selected"),
                onClick = { vm.selectTrack(type, t.optInt("id")) },
                label = { Text(name) },
            )
        }
        if (allowOff) {
            FilterChip(
                selected = list.none { it.optBoolean("selected") },
                onClick = { vm.selectTrack(type, "no") },
                label = { Text("Kapalı") },
            )
        }
    }
}
