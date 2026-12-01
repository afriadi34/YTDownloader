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

class DragFlag {
    var active = false
    var lastSeek = -1000L
}

@Composable
fun PosRow(posState: State<Long>, totalMs: Long, enabled: Boolean, onNudge: (Long) -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        StepButton("◀", enabled) { onNudge(-100L) }
        Text(
            "Posisi: ${fmtMs(posState.value)} / ${fmtMs(totalMs)}",
            modifier = Modifier.weight(1f),
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.bodyMedium
        )
        StepButton("▶", enabled) { onNudge(100L) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SegRow(
    index: Int, seg: EdSeg, totalMs: Long, selected: Boolean, enabled: Boolean,
    canUp: Boolean, canDown: Boolean,
    onKeep: (Boolean) -> Unit, onSelect: () -> Unit, onPlay: () -> Unit,
    onScrub: (Long) -> Unit, onCommit: (Long, Long) -> Unit,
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
                var range by remember(seg.startMs, seg.endMs) {
                    mutableStateOf(seg.startMs.toFloat()..seg.endMs.toFloat())
                }
                if (hiMs - loMs >= 1000L) {
                    RangeSlider(
                        value = range,
                        onValueChange = { r ->
                            var s = r.start.coerceIn(loF, hiF)
                            var e = r.endInclusive.coerceIn(loF, hiF)
                            val movedStart = abs(s - range.start) >= abs(e - range.endInclusive)
                            if (e - s < 300f) {
                                if (movedStart) s = e - 300f else e = s + 300f
                            }
                            if (s >= loF && e <= hiF && e - s >= 290f) {
                                range = s..e
                                onScrub(if (movedStart) s.toLong() else maxOf(s.toLong(), e.toLong() - 100L))
                            }
                        },
                        onValueChangeFinished = {
                            onCommit(range.start.toLong(), range.endInclusive.toLong())
                        },
                        valueRange = loF..hiF,
                        enabled = enabled
                    )
                }
                Text(
                    "Mulai ${fmtMs(range.start.toLong())} · Akhir ${fmtMs(range.endInclusive.toLong())} · Durasi ${fmtMs((range.endInclusive - range.start).toLong())}",
                    style = MaterialTheme.typography.bodySmall,
                    color = EdMuted,
                    modifier = Modifier.padding(horizontal = 8.dp)
                )
                Text(
                    "Geser ujung kiri/kanan untuk memotong. Garis waktu menyesuaikan setelah dilepas.",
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
    val posState = remember { mutableStateOf(0L) }
    val drag = remember { DragFlag() }

    var uri by remember { mutableStateOf(initialUri) }
    var totalMs by remember { mutableStateOf(0L) }
    var segs by remember { mutableStateOf<List<EdSeg>>(emptyList()) }
    var shape by remember { mutableStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("Pilih video untuk diedit.") }
    var savedUri by remember { mutableStateOf<Uri?>(null) }
    var savedMsg by remember { mutableStateOf("") }
    var zoom by remember { mutableStateOf(0) }
    var winStart by remember { mutableStateOf(0L) }
    var selected by remember { mutableStateOf(-1) }
    var tool by remember { mutableStateOf(EditorTool.NONE) }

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
            posState.value = 0L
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

    LaunchedEffect(zoom, totalMs) {
        snapshotFlow { posState.value }.collect { p ->
            if (zoom == 0 || winMs >= totalMs) {
                if (winStart != 0L) winStart = 0L
            } else if (!drag.active && (p < winStart || p > winStart + winMs)) {
                winStart = (p - winMs / 2L).coerceIn(0L, totalMs - winMs)
            }
        }
    }

    fun seekSoft(ms: Long, final: Boolean) {
        if (final || abs(ms - drag.lastSeek) >= 120L) {
            ref.seekTo(ms, final)
            drag.lastSeek = ms
        }
    }

    fun moveTo(ms: Long, final: Boolean) {
        val np = ms.coerceIn(0L, maxOf(0L, totalMs - 50L))
        drag.active = !final
        posState.value = np
        ref.vv?.pause()
        ref.stopAtMs = -1L
        seekSoft(np, final)
    }

    val u = uri
    val keptCount = segs.count { it.keep && it.endMs - it.startMs >= 300L }
    val keptMs = segs.filter { it.keep && it.endMs - it.startMs >= 300L }.sumOf { it.endMs - it.startMs }

    // ---- Toolbar bawah (gaya CapCut) ----
    val toolTitle = when (tool) {
        EditorTool.AUDIO -> "Audio"
        EditorTool.TEXT -> "Teks & logo"
        EditorTool.EFFECT -> "Efek"
        EditorTool.RESULT -> "Hasil"
        else -> ""
    }
    val toolItems: List<ToolItem> = when (tool) {
        EditorTool.NONE -> listOf(
            ToolItem("✂", "Edit") { tool = EditorTool.EDIT },
            ToolItem("♫", "Audio") { tool = EditorTool.AUDIO },
            ToolItem("T", "Teks & logo") { tool = EditorTool.TEXT },
            ToolItem("✦", "Efek") { tool = EditorTool.EFFECT },
            ToolItem("▣", "Hasil") { tool = EditorTool.RESULT }
        )
        EditorTool.EDIT -> listOf(
            ToolItem("✂", "Bagi", enabled = !busy) {
                val r = segSplit(segs, posState.value)
                if (r != null) {
                    segs = r
                    selected = -1
                    status = "Dipisah di ${fmtMs(posState.value)}."
                } else {
                    status = "Posisi terlalu dekat dengan tepi bagian, geser sedikit."
                }
            },
            ToolItem("⇤", "Buang awal", enabled = !busy) {
                segs = segRemoveBefore(segs, posState.value)
                selected = -1
            },
            ToolItem("⇥", "Buang akhir", enabled = !busy) {
                segs = segRemoveAfter(segs, posState.value)
                selected = -1
            },
            ToolItem("🗑", "Hapus", enabled = !busy) {
                val idx = segs.indexOfFirst { posState.value >= it.startMs && posState.value < it.endMs }
                if (idx >= 0) {
                    segs = segs.mapIndexed { j, x -> if (j == idx) x.copy(keep = false) else x }
                    selected = -1
                    status = "Bagian ${idx + 1} dibuang."
                }
            },
            ToolItem("⧉", "Duplikat", enabled = !busy) {
                val idx = segs.indexOfFirst { posState.value >= it.startMs && posState.value < it.endMs }
                if (idx >= 0) {
                    val l = segs.toMutableList()
                    l.add(idx + 1, segs[idx])
                    segs = l
                    selected = -1
                    status = "Bagian ${idx + 1} diduplikat."
                }
            },
            ToolItem("⏩", "Kecepatan", soon = true),
            ToolItem("🔊", "Volume", soon = true),
            ToolItem("✨", "Animasi", soon = true),
            ToolItem("⇄", "Ganti", soon = true)
        )
        else -> emptyList()
    }

    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Box(modifier = Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .verticalScroll(rememberScrollState())
                    .padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 100.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                TextButton(onClick = onBack, enabled = !busy) { Text("← Menu") }
                AppHeader("Editor Video", "Geser untuk memotong dan memisah, lalu beri teks, logo, filter, dan musik")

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
                    EditPlayer(u, ref, { if (!drag.active) posState.value = it })

                    PosRow(posState, totalMs, !busy) { d -> moveTo(posState.value + d, true) }

                    SegTimeline(
                        totalMs = totalMs,
                        segs = segs,
                        posProvider = { posState.value },
                        winStart = winStart,
                        winMs = winMs,
                        enabled = !busy,
                        uri = u
                    ) { ms, final -> moveTo(ms, final) }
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
                                val r = segSplit(segs, posState.value)
                                if (r != null) {
                                    segs = r
                                    selected = -1
                                    status = "Dipisah di ${fmtMs(posState.value)}."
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
                                segs = segRemoveBefore(segs, posState.value)
                                selected = -1
                            },
                            enabled = !busy,
                            modifier = Modifier.weight(1f)
                        ) { Text("Buang sebelum posisi") }
                        OutlinedButton(
                            onClick = {
                                segs = segRemoveAfter(segs, posState.value)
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
                                    val was = selected == i
                                    selected = if (was) -1 else i
                                    if (!was) {
                                        posState.value = s.startMs
                                        ref.vv?.pause()
                                        ref.stopAtMs = -1L
                                        seekSoft(s.startMs, true)
                                    }
                                },
                                onPlay = { ref.playFrom(s.startMs, s.endMs) },
                                onScrub = { target ->
                                    posState.value = target
                                    ref.vv?.pause()
                                    ref.stopAtMs = -1L
                                    seekSoft(target, false)
                                },
                                onCommit = { st, en ->
                                    segs = segs.mapIndexed { j, x ->
                                        if (j == i) x.copy(startMs = st, endMs = en) else x
                                    }
                                    seekSoft(posState.value, true)
                                },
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

                    // Panel-panel ini tetap "hidup" saat disembunyikan supaya pilihan tidak hilang.
                    Column {
                        KeepAlive(tool == EditorTool.RESULT) {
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
                        }
                        KeepAlive(tool == EditorTool.TEXT) { OverlayPanel(!busy) }
                        KeepAlive(tool == EditorTool.EFFECT) { EffectsPanel(!busy) }
                        KeepAlive(tool == EditorTool.AUDIO) { MusicPanel(!busy) }
                    }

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
    tmp.parentFile?.mkdirs()
    if (tmp.exists()) tmp.delete()

    val src = uri ?: throw Exception("Video sumber tidak ditemukan")

    // Langkah yang hilang: proses video dulu, baru disimpan
    val info = exportEdited(context, src, segs, shape, tmp) { status = it }

    if (!tmp.exists() || tmp.length() == 0L) {
        throw Exception("Export selesai tetapi file kosong")
    }

    status = "Menyimpan ke galeri..."
    val name = "edit_${System.currentTimeMillis()}.mp4"
    val outUri = withContext(Dispatchers.IO) {
        saveToGalleryUri(context, tmp, name)
    }
    savedUri = outUri
    savedMsg = "Tersimpan di Movies/KlipOtomatis ($info)"
    status = "Selesai! Tersimpan di Galeri (folder Movies/KlipOtomatis)."
    runCatching { tmp.delete() }
} catch (e: Exception) {
    android.util.Log.e("EditSave", "Gagal simpan", e)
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

            EditorToolbar(
                items = toolItems,
                showBack = tool != EditorTool.NONE,
                onBack = { tool = EditorTool.NONE },
                title = toolTitle,
                modifier = Modifier.align(Alignment.BottomCenter)
            )
        }
    }
}
