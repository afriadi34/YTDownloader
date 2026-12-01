package com.example.ytdownloader

import android.net.Uri
import android.widget.VideoView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.text.font.FontWeight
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
fun AppLogo(sizeDp: Int = 56) {
    Canvas(modifier = Modifier.size(sizeDp.dp)) {
        val s = size.minDimension
        drawRoundRect(
            color = Color(0xFF6750A4),
            size = Size(s, s),
            cornerRadius = CornerRadius(s * 0.24f, s * 0.24f)
        )
        drawRoundRect(
            color = Color.White,
            topLeft = Offset(s * 0.32f, s * 0.16f),
            size = Size(s * 0.36f, s * 0.60f),
            cornerRadius = CornerRadius(s * 0.05f, s * 0.05f)
        )
        val tri = Path()
        tri.moveTo(s * 0.43f, s * 0.31f)
        tri.lineTo(s * 0.43f, s * 0.55f)
        tri.lineTo(s * 0.58f, s * 0.43f)
        tri.close()
        drawPath(tri, Color(0xFF6750A4))
        drawRoundRect(
            color = Color(0xFFFFB74D),
            topLeft = Offset(s * 0.36f, s * 0.82f),
            size = Size(s * 0.28f, s * 0.05f),
            cornerRadius = CornerRadius(s * 0.025f, s * 0.025f)
        )
    }
}

@Composable
fun AppHeader(title: String, subtitle: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        AppLogo(52)
        Column {
            Text(title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = EdMuted)
        }
    }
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
fun GridChips(
    labels: List<String>, selected: Int, enabled: Boolean, perRow: Int, onSelect: (Int) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (a in labels.indices step perRow) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (k in a until minOf(a + perRow, labels.size)) {
                    FilterChip(
                        selected = selected == k,
                        onClick = { if (enabled) onSelect(k) },
                        label = { Text(labels[k]) }
                    )
                }
            }
        }
    }
}

fun durLabel(v: Int): String = if (v >= 120 && v % 60 == 0) "${v / 60} mnt" else "${v}s"

@Composable
fun DurationPicker(value: Int, enabled: Boolean, onChange: (Int) -> Unit) {
    val presets = listOf(10, 15, 20, 30, 45, 60, 90, 120, 180, 300)
    var tmp by remember(value) { mutableStateOf(value.toFloat()) }
    GridChips(presets.map { durLabel(it) }, presets.indexOf(value), enabled, 4) {
        onChange(presets[it])
    }
    Spacer(Modifier.height(6.dp))
    Text(
        "Atur halus: ${tmp.toInt()} detik (${timeText(tmp.toInt())})",
        style = MaterialTheme.typography.bodySmall,
        color = EdMuted
    )
    Slider(
        value = tmp,
        onValueChange = { tmp = it },
        onValueChangeFinished = { onChange(tmp.toInt().coerceIn(5, 300)) },
        valueRange = 5f..300f,
        enabled = enabled
    )
}

@Composable
fun CountPicker(value: Int, enabled: Boolean, onChange: (Int) -> Unit) {
    val presets = listOf(1, 2, 3, 5, 8, 10, 15, 20, 25, 30)
    var tmp by remember(value) { mutableStateOf(value.toFloat()) }
    GridChips(presets.map { "$it" }, presets.indexOf(value), enabled, 5) {
        onChange(presets[it])
    }
    Spacer(Modifier.height(6.dp))
    Text(
        "Jumlah usulan klip: ${tmp.toInt()}",
        style = MaterialTheme.typography.bodySmall,
        color = EdMuted
    )
    Slider(
        value = tmp,
        onValueChange = { tmp = it },
        onValueChangeFinished = { onChange(tmp.toInt().coerceIn(1, 30)) },
        valueRange = 1f..30f,
        steps = 28,
        enabled = enabled
    )
    if (tmp.toInt() >= 10) {
        Text(
            "Banyak klip butuh waktu simpan lebih lama. Biarkan layar menyala.",
            style = MaterialTheme.typography.bodySmall,
            color = EdMuted
        )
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
    var startMs: Int = 0
    var endMs: Int = 0
}

// Pratinjau: pemutar dipertahankan, hanya berpindah posisi saat klip atau potongan berubah.
@Composable
fun PreviewPlayer(uri: Uri, startSec: Int, endSec: Int, modifier: Modifier = Modifier) {
    val holder = remember { VideoHolder() }
    holder.startMs = startSec * 1000
    holder.endMs = endSec * 1000

    LaunchedEffect(uri) {
        while (true) {
            delay(250)
            val vv = holder.view
            if (vv != null && vv.isPlaying && vv.currentPosition >= holder.endMs) {
                vv.seekTo(holder.startMs)
            }
        }
    }
    LaunchedEffect(startSec, endSec) {
        val vv = holder.view
        if (vv != null) {
            vv.seekTo(holder.startMs)
            vv.start()
        }
    }
    DisposableEffect(uri) {
        onDispose { holder.view?.stopPlayback() }
    }

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        key(uri) {
            AndroidView(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(220.dp)
                    .background(Color.Black, RoundedCornerShape(12.dp)),
                factory = { ctx ->
                    VideoView(ctx).also { vv ->
                        vv.setVideoURI(uri)
                        vv.setOnPreparedListener {
                            vv.seekTo(holder.startMs)
                            vv.start()
                        }
                        vv.setOnCompletionListener {
                            vv.seekTo(holder.startMs)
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
