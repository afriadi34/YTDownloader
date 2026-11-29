package com.example.ytdownloader

import android.net.Uri
import android.widget.VideoView
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.delay

val EdBg = Color(0xFF0E1116)
val EdCard = Color(0xFF181C23)
val EdAccent = Color(0xFF25D9C8)
val EdText = Color(0xFFEAF0F6)
val EdMuted = Color(0xFF8A94A3)

@Composable
fun EditorTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = EdAccent,
            onPrimary = Color(0xFF00201D),
            secondaryContainer = Color(0xFF1F3A38),
            onSecondaryContainer = EdText,
            background = EdBg,
            onBackground = EdText,
            surface = EdCard,
            onSurface = EdText,
            surfaceVariant = EdCard,
            onSurfaceVariant = EdMuted,
            outline = Color(0xFF3A4350)
        ),
        content = content
    )
}

@Composable
fun SectionTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleSmall, color = EdMuted)
}

@Composable
fun SurfaceCard(content: @Composable ColumnScope.() -> Unit) {
    Card(
        colors = CardDefaults.cardColors(containerColor = EdCard),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp), content = content)
    }
}

@Composable
fun PrimaryButton(text: String, enabled: Boolean, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth().height(52.dp)
    ) {
        Text(text, style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
fun ChipRow(labels: List<String>, selected: Int, enabled: Boolean, onSelect: (Int) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        labels.forEachIndexed { i, label ->
            FilterChip(
                selected = selected == i,
                onClick = { if (enabled) onSelect(i) },
                label = { Text(label) }
            )
        }
    }
}

@Composable
fun ChipColumn(labels: List<String>, selected: Int, enabled: Boolean, onSelect: (Int) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        labels.forEachIndexed { i, label ->
            FilterChip(
                selected = selected == i,
                onClick = { if (enabled) onSelect(i) },
                label = { Text(label) }
            )
        }
    }
}

@Composable
fun ScoreBadge(score: Int) {
    val color = when {
        score >= 75 -> Color(0xFF25D9C8)
        score >= 50 -> Color(0xFFFFC857)
        else -> Color(0xFFB0B8C4)
    }
    Box(
        modifier = Modifier
            .background(color.copy(alpha = 0.18f), RoundedCornerShape(10.dp))
            .padding(horizontal = 10.dp, vertical = 4.dp)
    ) {
        Text("Skor $score", color = color, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
fun ClipRow(
    index: Int,
    item: ClipItem,
    active: Boolean,
    busy: Boolean,
    onToggle: (Boolean) -> Unit,
    onPlay: () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = if (active) Color(0xFF1F2C33) else EdCard
        ),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
        ) {
            Checkbox(checked = item.selected, onCheckedChange = { if (!busy) onToggle(it) })
            Column(
                modifier = Modifier
                    .weight(1f)
                    .clickable { onPlay() }
                    .padding(horizontal = 4.dp)
            ) {
                Text(
                    "Klip ${index + 1}  ·  ${timeText(item.start)} - ${timeText(item.end)}",
                    style = MaterialTheme.typography.bodyLarge
                )
                Text(
                    "Durasi ${item.end - item.start} detik",
                    style = MaterialTheme.typography.bodySmall,
                    color = EdMuted
                )
            }
            ScoreBadge(item.score)
            TextButton(onClick = onPlay) { Text("Lihat") }
        }
    }
}

class VideoHolder {
    var view: VideoView? = null
}

// Pemutar pratinjau: memutar hanya rentang klip, lalu mengulang.
@Composable
fun PreviewPlayer(uri: Uri, startSec: Int, endSec: Int, modifier: Modifier = Modifier) {
    val holder = remember { VideoHolder() }

    LaunchedEffect(startSec, endSec) {
        while (true) {
            delay(250)
            val vv = holder.view
            if (vv != null && vv.isPlaying && vv.currentPosition >= endSec * 1000) {
                vv.seekTo(startSec * 1000)
            }
        }
    }
    DisposableEffect(Unit) {
        onDispose { holder.view?.stopPlayback() }
    }

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        key(uri, startSec, endSec) {
            AndroidView(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(220.dp)
                    .background(Color.Black, RoundedCornerShape(12.dp)),
                factory = { ctx ->
                    VideoView(ctx).also { vv ->
                        vv.setVideoURI(uri)
                        vv.setOnPreparedListener {
                            vv.seekTo(startSec * 1000)
                            vv.start()
                        }
                        vv.setOnCompletionListener {
                            vv.seekTo(startSec * 1000)
                            vv.start()
                        }
                        holder.view = vv
                    }
                }
            )
        }
        TextButton(onClick = {
            val vv = holder.view
            if (vv != null) {
                if (vv.isPlaying) vv.pause() else vv.start()
            }
        }) { Text("⏯ Putar / Jeda") }
    }
}
