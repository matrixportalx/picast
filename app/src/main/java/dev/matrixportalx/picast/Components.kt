package dev.matrixportalx.picast

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Person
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
import androidx.compose.ui.unit.sp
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

// ---------------------------------------------------------------- bilesenler

/** Buyuk kucuk resimli video karti. Dokununca TV'de oynatir. */
@Composable
fun VideoCard(
    v: YouTube.Video,
    onPlay: () -> Unit,
    onChannel: (() -> Unit)?,
    showChannel: Boolean = true,
) {
    var menu by remember { mutableStateOf(false) }
    Column(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onPlay)
            .padding(horizontal = 16.dp, vertical = 10.dp),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(MaterialTheme.shapes.medium)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
        ) {
            if (v.thumb != null) {
                AsyncImage(
                    model = v.thumb, contentDescription = null,
                    contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize(),
                )
            }
            val badge = when {
                v.live -> "CANLI"
                v.durationSec > 0 -> clock(v.durationSec.toDouble())
                else -> null
            }
            if (badge != null) {
                Text(
                    badge,
                    color = Color.White,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(8.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(if (v.live) Color(0xFFE53935) else Color(0xCC000000))
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
        }
        Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f)) {
                Text(
                    v.title, style = MaterialTheme.typography.titleSmall.copy(fontSize = 15.sp, lineHeight = 20.sp),
                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
                val meta = videoMeta(v, showChannel)
                if (meta.isNotBlank()) {
                    Text(
                        meta, style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
            }
            Box {
                IconButton(onClick = { menu = true }, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Rounded.MoreVert, contentDescription = "Seçenekler", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(
                        text = { Text("TV'de oynat") },
                        leadingIcon = { Icon(Icons.Rounded.Tv, null) },
                        onClick = { menu = false; onPlay() },
                    )
                    if (onChannel != null) {
                        DropdownMenuItem(
                            text = { Text("Kanala git") },
                            leadingIcon = { Icon(Icons.Rounded.Person, null) },
                            onClick = { menu = false; onChannel() },
                        )
                    }
                }
            }
        }
    }
}

/** Yuvarlak kanal resmi; resim yoksa adin ilk harfi. */
@Composable
fun Avatar(url: String?, name: String, size: Int = 44) {
    Box(
        Modifier
            .size(size.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.secondaryContainer),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            name.trim().firstOrNull()?.uppercase() ?: "?",
            color = MaterialTheme.colorScheme.onSecondaryContainer,
            fontWeight = FontWeight.Bold,
            fontSize = (size / 2.4).sp,
        )
        if (url != null) {
            AsyncImage(url, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
    }
}

/** Bos liste / ilk kullanim icin ortada simge + aciklama + istege bagli dugme. */
@Composable
fun EmptyState(
    icon: ImageVector,
    title: String,
    text: String,
    action: String? = null,
    onAction: (() -> Unit)? = null,
) {
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(
            Modifier
                .size(72.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, null, Modifier.size(34.dp), tint = MaterialTheme.colorScheme.primary)
        }
        Spacer(Modifier.height(16.dp))
        Text(title, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        Spacer(Modifier.height(6.dp))
        Text(
            text, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (action != null && onAction != null) {
            Spacer(Modifier.height(20.dp))
            Button(onClick = onAction) { Text(action) }
        }
    }
}

/** Liste sonunda "yukleniyor" gostergesi. */
@Composable
fun LoadingRow() {
    Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
        CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 3.dp)
    }
}
