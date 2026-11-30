package com.example.ytdownloader

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.abs

fun segSplit(segs: List<EdSeg>, pos: Long): List<EdSeg>? {
    val i = segs.indexOfFirst { pos > it.startMs + 300L && pos < it.endMs - 300L }
    if (i < 0) return null
    val s = segs[i]
    val out = ArrayList<EdSeg>(segs)
    out[i] = EdSeg(s.startMs, pos, s.keep)
    out.add(i + 1, EdSeg(pos, s.endMs, s.keep))
    return out
}

fun segRemoveBefore(segs: List<EdSeg>, pos: Long): List<EdSeg> {
    return segs.map { s ->
        if (s.endMs <= pos) s.copy(keep = false)
        else if (s.startMs < pos) s.copy(startMs = pos)
        else s
    }
}

fun segRemoveAfter(segs: List<EdSeg>, pos: Long): List<EdSeg> {
    return segs.map { s ->
        if (s.startMs >= pos) s.copy(keep = false)
        else if (s.endMs > pos) s.copy(endMs = pos)
        else s
    }
}

fun swapSegs(segs: List<EdSeg>, a: Int, b: Int): List<EdSeg> {
    if (a !in segs.indices || b !in segs.indices) return segs
    val out = ArrayList<EdSeg>(segs)
    val t = out[a]
    out[a] = out[b]
    out[b] = t
    return out
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SegRow(
    index: Int, seg: EdSeg, totalMs: Long, selected: Boolean, enabled: Boolean,
    canUp: Boolean, canDown: Boolean,
    onKeep: (Boolean) -> Unit, onSelect: () -> Unit, onPlay: () -> Unit,
    onRange: (Long, Long, Boolean) -> Unit, onRangeDone: () -> Unit,
    onUp: () -> Unit, onDown: () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = if (seg.keep) Color(0xFF1F2C33) else Color(0xFF14171C)
        ),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = seg.keep, onCheckedChange = { if (enabled) onKeep(it) })
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clickable { onSelect() }
                        .padding(horizontal = 4.dp)
                ) {
                    Text(
                        "Bagian ${index + 1}" + if (selected) "  (diatur)" else "",
                        style = MaterialTheme.typography.bodyLarge
                    )
                    Text(
                        "${fmtMs(seg.startMs)} – ${fmtMs(seg.endMs)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = EdMuted
                    )
                }
                TextButton(
                    onClick = onPlay,
                    contentPadding = PaddingValues(horizontal = 4.dp),
                    modifier = Modifier.width(52.dp)
                ) { Text("Lihat") }
                TextButton(
                    onClick = onUp,
                    enabled = enabled && canUp,
                    contentPadding = PaddingValues(0.dp),
                    modifier = Modifier.width(36.dp)
                ) { Text("▲") }
                TextButton(
                    onClick = onDown,
                    enabled = enabled && canDown,
                    contentPadding = PaddingValues(0.dp),
                    modifier = Modifier.width(36.dp)
                ) { Text("▼") }
            }
            if (selected) {
                val loMs = remember(index) { maxOf(0L, seg.startMs - 20000L) }
                val hiMs = remember(index) { minOf(totalMs, seg.endMs + 20000L) }
                val loF = loMs.toFloat()
                val hiF = hiMs.toFloat()
                if (hiMs - loMs >= 1000L) {
                    RangeSlider(
                        value = seg.startMs.toFloat()..seg.endMs.toFloat(),
                        onValueChange = { r ->
                            var s = r.start.coerceIn(loF, hiF)
                            var e = r.endInclusive.coerceIn(loF, hiF)
                            val movedStart = abs(s - seg.startMs) >= abs(e - seg.endMs)
                            if (e - s < 300f) {
                                if (movedStart) s = e - 300f else e = s + 300f
                            }
                            if (s >= loF && e <= hiF && e - s >= 290f) {
                                onRange(s.toLong(), e.toLong(), movedStart)
                            }
                        },
                        onValueChangeFinished = onRangeDone,
                        valueRange = loF..hiF,
                        enabled = enabled
                    )
                }
                Text(
                    "Mulai ${fmtMs(seg.startMs)} · Akhir ${fmtMs(seg.endMs)} · Durasi ${fmtMs(seg.endMs - seg.startMs)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = EdMuted,
                    modifier = Modifier.padding(horizontal = 8.dp)
                )
                Text(
                    "Geser ujung kiri/kanan untuk memotong. Untuk video panjang, pisahkan dulu bagian besarnya supaya geseran lebih halus.",
                    style = MaterialTheme.typography.bodySmall,
                    color = EdMuted,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }
        }
    }
}

@Composable
fun VideoEditorScreen(initialUri: Uri?, onBack: () -> Unit) {
    val context = LocalContext.current
    Contexts.holder = context.applicationContext
    val scope = rememberCoroutineScope()
    val ref = remember { PlayerRef() }

    var uri by remember { mutableStateOf(initialUri) }
    var totalMs by remember { mutableStateOf(0L) }
    var segs by remember { mutableStateOf<List<EdSeg>>(emptyList()) }
    var posMs by remember { mutableStateOf(0L) }
    var shape by remember { mutableStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("Pilih video untuk diedit.") }
    var savedUri by remember { mutableStateOf<Uri?>(null) }
    var savedMsg by remember { mutableStateOf("") }
    var zoom by remember { mutableStateOf(0) }
    var winStart by remember { mutableStateOf(0L) }
    var dragging by remember { mutableStateOf(false) }
    var lastSeek by remember { mutableStateOf(-1000L) }
    var selected by remember { mutableStateOf(-1) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { picked ->
        if (picked != null) {
            resetEditConfigs()
            uri = picked
        }
    }

    LaunchedEffect(Unit) { resetEditConfigs() }

    LaunchedEffect(uri) {
        val u0 = uri
        if (u0 != null) {
            val d = withContext(Dispatchers.IO) { durationMs(context, u0) }
            totalMs = d
            segs = if (d > 0L) listOf(EdSeg(0L, d, true)) else emptyList()
            posMs = 0L
            zoom = 0
            winStart = 0L
            selected = -1
            savedUri = null
            savedMsg = ""
            status = if (d > 0L) "Geser garis kuning ke posisi yang diinginkan, lalu tekan Pisah di sini."
            else "Durasi video tidak terbaca."
        }
    }

    val winMs = (when (zoom) {
        1 -> minOf(totalMs, 120_000L)
        2 -> minOf(totalMs, 30_000L)
        else -> totalMs
    }).coerceAtLeast(1000L)

    LaunchedEffect(posMs, zoom, totalMs, dragging) {
        if (zoom == 0 || winMs >= totalMs) {
            if (winStart != 0L) winStart = 0L
        } else if (!dragging && (posMs < winStart || posMs > winStart + winMs)) {
            winStart = (posMs - winMs / 2L).coerceIn(0L, totalMs - winMs)
        }
    }

    fun seekThrottled(ms: Long, final: Boolean) {
        if (final || abs(ms - lastSeek) >= 100L) {
            ref.seekTo(ms)
            lastSeek = ms
        }
    }

    fun scrub(ms: Long, final: Boolean) {
        val np = ms.coerceIn(0L, maxOf(0L, totalMs - 50L))
        dragging = !final
        posMs = np
        ref.vv?.pause()
        ref.stopAtMs = -1L
        seekThrottled(np, final)
    }

    val u = uri
    val keptCount = segs.count { it.keep && it.endMs - it.startMs >= 300L }
    val keptMs = segs.filter { it.keep && it.endMs - it.startMs >= 300L }.sumOf { it.endMs - it.startMs }

    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            TextButton(onClick = onBack, enabled = !busy) { Text("← Menu") }
            Text(
                "Editor Video",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold
            )
            Text(
                "Geser untuk memotong dan memisah, lalu beri teks, logo, filter, kecepatan, dan musik",
                style = MaterialTheme.typography.bodyMedium,
                color = EdMuted
            )

            SurfaceCard {
                Text(
                    if (u == null) "Belum ada video" else "Video siap · durasi ${fmtMs(totalMs)}",
                    style = MaterialTheme.typography.bodyLarge
                )
                Spacer(Modifier.height(10.dp))
                PrimaryButton(if (u == null) "Pilih Video" else "Ganti Video", !busy) {
                    picker.launch("video/*")
                }
            }

            if (u != null && totalMs > 0L) {
                EditPlayer(u, ref, { if (!dragging) posMs = it })

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    StepButton("◀", !busy) { scrub(posMs - 100L, true) }
                    Text(
                        "Posisi: ${fmtMs(posMs)} / ${fmtMs(totalMs)}",
                        modifier = Modifier.weight(1f),
                        textAlign = TextAlign.Center,
                        style = MaterialTheme.typography.bodyMedium
                    )
                    StepButton("▶", !busy) { scrub(posMs + 100L, true) }
                }

                SegTimeline(
                    totalMs = totalMs,
                    segs = segs,
                    posMs = posMs,
                    winStart = winStart,
                    winMs = winMs,
                    enabled = !busy
                ) { ms, final -> scrub(ms, final) }
                Text(
                    "Geser atau ketuk garis waktu. Tosca = dipertahankan, gelap = dibuang, garis putih = titik pisah.",
                    style = MaterialTheme.typography.bodySmall,
                    color = EdMuted
                )

                SectionTitle("Zoom garis waktu")
                ChipRow(listOf("Semua", "2 menit", "30 detik"), zoom, !busy) { zoom = it }
                if (zoom > 0 && winMs < totalMs) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        TextButton(
                            onClick = {
                                winStart = (winStart - winMs * 8L / 10L).coerceIn(0L, totalMs - winMs)
                            },
                            enabled = !busy
                        ) { Text("« Geser jendela") }
                        Text(
                            "${fmtMs(winStart)} – ${fmtMs(winStart + winMs)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = EdMuted
                        )
                        TextButton(
                            onClick = {
                                winStart = (winStart + winMs * 8L / 10L).coerceIn(0L, totalMs - winMs)
                            },
                            enabled = !busy
                        ) { Text("Geser jendela »") }
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            ref.stopAtMs = -1L
                            ref.toggle()
                        },
                        enabled = !busy,
                        modifier = Modifier.weight(1f)
                    ) { Text("⏯ Putar/Jeda") }
                    Button(
                        onClick = {
                            val r = segSplit(segs, posMs)
                            if (r != null) {
                                segs = r
                                selected = -1
                                status = "Dipisah di ${fmtMs(posMs)}."
                            } else {
                                status = "Posisi terlalu dekat dengan tepi bagian, geser sedikit."
                            }
                        },
                        enabled = !busy,
                        modifier = Modifier.weight(1f)
                    ) { Text("✂ Pisah di sini") }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            segs = segRemoveBefore(segs, posMs)
                            selected = -1
                        },
                        enabled = !busy,
                        modifier = Modifier.weight(1f)
                    ) { Text("Buang sebelum posisi") }
                    OutlinedButton(
                        onClick = {
                            segs = segRemoveAfter(segs, posMs)
                            selected = -1
                        },
                        enabled = !busy,
                        modifier = Modifier.weight(1f)
                    ) { Text("Buang sesudah posisi") }
                }

                SurfaceCard {
                    SectionTitle("Bagian video (urutan di sini = urutan hasil)")
                    Spacer(Modifier.height(8.dp))
                    segs.forEachIndexed { i, s ->
                        SegRow(
                            index = i,
                            seg = s,
                            totalMs = totalMs,
                            selected = selected == i,
                            enabled = !busy,
                            canUp = i > 0,
                            canDown = i < segs.size - 1,
                            onKeep = { c ->
                                segs = segs.mapIndexed { j, x ->
                                    if (j == i) x.copy(keep = c) else x
                                }
                            },
                            onSelect = {
                                selected = if (selected == i) -1 else i
                                if (selected == i) {
                                    posMs = s.startMs
                                    ref.vv?.pause()
                                    ref.stopAtMs = -1L
                                    seekThrottled(s.startMs, true)
                                }
                            },
                            onPlay = { ref.playFrom(s.startMs, s.endMs) },
                            onRange = { st, en, movedStart ->
                                segs = segs.mapIndexed { j, x ->
                                    if (j == i) x.copy(startMs = st, endMs = en) else x
                                }
                                val target = if (movedStart) st else maxOf(st, en - 100L)
                                posMs = target
                                ref.vv?.pause()
                                ref.stopAtMs = -1L
                                seekThrottled(target, false)
                            },
                            onRangeDone = { seekThrottled(posMs, true) },
                            onUp = {
                                segs = swapSegs(segs, i, i - 1)
                                selected = -1
                            },
                            onDown = {
                                segs = swapSegs(segs, i, i + 1)
                                selected = -1
                            }
                        )
                        Spacer(Modifier.height(6.dp))
                    }
                    Text(
                        "Dipertahankan: $keptCount bagian · ${fmtMs(keptMs)}",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    TextButton(
                        onClick = {
                            segs = listOf(EdSeg(0L, totalMs, true))
                            selected = -1
                        },
                        enabled = !busy
                    ) { Text("Reset (satu bagian utuh)") }
                }

                SurfaceCard {
                    SectionTitle("Bentuk hasil")
                    ChipColumn(
                        listOf(
                            "Asli (ukuran sama dengan sumber)",
                            "9:16 potong tengah",
                            "1:1 potong tengah",
                            "4:5 potong tengah",
                            "9:16 muat penuh (bar hitam)"
                        ),
                        shape,
                        !busy
                    ) { shape = it }
                    Spacer(Modifier.height(12.dp))
                    SectionTitle("Kualitas hasil")
                    ChipColumn(
                        listOf(
                            "Standar 720p (cepat, file kecil)",
                            "Tinggi 1080p (disarankan)",
                            "Maksimal 1080p (bitrate tinggi, file besar)"
                        ),
                        QualitySetting.level,
                        !busy
                    ) { QualitySetting.level = it }
                }

                OverlayPanel(!busy)
                EffectsPanel(!busy)
                MusicPanel(!busy)

                PrimaryButton(
                    if (busy) "Menyimpan..." else "Simpan hasil edit",
                    keptCount > 0 && !busy
                ) {
                    busy = true
                    savedUri = null
                    savedMsg = ""
                    ref.vv?.pause()
                    scope.launch {
                        try {
                            val tmp = File(context.cacheDir, "edit_tmp.mp4")
                            val note = exportEdited(context, u, segs, shape, tmp) { status = it }
                            val name = "edit_${System.currentTimeMillis()}.mp4"
                            val outUri = withContext(Dispatchers.IO) {
                                saveToGalleryUri(context, tmp, name)
                            }
                            savedUri = outUri
                            savedMsg = note
                            status = "Selesai! Tersimpan di Galeri (folder Movies/KlipOtomatis). $note"
                        } catch (e: Exception) {
                            status = "Gagal: ${e.message}"
                        } finally {
                            busy = false
                        }
                    }
                }

                if (savedMsg.isNotEmpty()) {
                    SurfaceCard {
                        Text("Hasil edit tersimpan", fontWeight = FontWeight.SemiBold)
                        Text(savedMsg, style = MaterialTheme.typography.bodySmall, color = EdMuted)
                        val su = savedUri
                        if (su != null) {
                            Spacer(Modifier.height(8.dp))
                            OutlinedButton(onClick = { shareClip(context, su) }) { Text("↗ Bagikan") }
                            Spacer(Modifier.height(6.dp))
                            OutlinedButton(onClick = {
                                resetEditConfigs()
                                uri = su
                            }) { Text("✎ Edit hasil ini lagi") }
                        }
                    }
                }
            }

            if (busy) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
            Text(status, style = MaterialTheme.typography.bodyMedium, color = EdMuted)
        }
    }
}
