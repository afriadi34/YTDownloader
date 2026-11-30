package com.example.ytdownloader

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun EditorScreen() {
    val context = LocalContext.current
    Contexts.holder = context.applicationContext
    val scope = rememberCoroutineScope()
    val lens = listOf(15, 30, 60, 90)
    val counts = listOf(3, 5, 8, 10)

    var videoUri by remember { mutableStateOf<Uri?>(null) }
    var durationSec by remember { mutableStateOf(0) }
    var clipLen by remember { mutableStateOf(30) }
    var clipCount by remember { mutableStateOf(5) }
    var mode by remember { mutableStateOf(1) }
    var aspect by remember { mutableStateOf(0) }
    var stage by remember { mutableStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf(0f) }
    var status by remember { mutableStateOf("Pilih video panjang untuk dicarikan momen terbaiknya.") }
    var clips by remember { mutableStateOf<List<ClipItem>>(emptyList()) }
    var previewIndex by remember { mutableStateOf(0) }
    var saved by remember { mutableStateOf<List<SavedClip>>(emptyList()) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { picked ->
        if (picked != null) {
            videoUri = picked
            clips = emptyList()
            saved = emptyList()
            stage = 0
            status = "Video dipilih. Atur pilihan, lalu tekan Analisis."
        }
    }

    LaunchedEffect(videoUri) {
        val u = videoUri
        durationSec = if (u == null) 0 else withContext(Dispatchers.IO) {
            try {
                videoDurationSec(context, u)
            } catch (e: Exception) {
                0
            }
        }
    }

    fun startAnalysis(u: Uri) {
        busy = true
        progress = 0f
        status = "Menyiapkan..."
        scope.launch {
            try {
                val result = analyzeForReview(
                    context, u, clipLen, clipCount,
                    { status = it }, { progress = it }
                )
                clips = result
                previewIndex = 0
                stage = 1
                status = "Ditemukan ${result.size} momen. Lihat, atur, pilih, lalu simpan."
            } catch (e: Exception) {
                status = "Gagal: ${e.message}"
            } finally {
                busy = false
            }
        }
    }

    fun startExport(u: Uri) {
        val chosen = clips.filter { it.selected }
        if (chosen.isEmpty()) return
        busy = true
        progress = 0f
        scope.launch {
            try {
                val res = exportSelected(
                    context, u, chosen, mode, aspect,
                    { status = it }, { progress = it }
                )
                saved = res
                stage = 2
                progress = 1f
                status = "Selesai! ${res.size} klip tersimpan di Galeri (folder Movies/KlipOtomatis)."
            } catch (e: Exception) {
                status = "Gagal: ${e.message}"
            } finally {
                busy = false
            }
        }
    }

    val uri = videoUri

    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(
                "Klip Otomatis",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold
            )
            Text(
                "Cari momen ramai dari video panjang",
                style = MaterialTheme.typography.bodyMedium,
                color = EdMuted
            )

            if (stage == 0) {
                SurfaceCard {
                    Text(
                        if (uri == null) "Belum ada video"
                        else "Video siap · durasi ${timeText(durationSec)}",
                        style = MaterialTheme.typography.bodyLarge
                    )
                    Spacer(Modifier.height(10.dp))
                    PrimaryButton(if (uri == null) "Pilih Video" else "Ganti Video", !busy) {
                        picker.launch("video/*")
                    }
                }
                if (uri != null) {
                    SurfaceCard {
                        SectionTitle("Durasi tiap klip")
                        ChipRow(listOf("15s", "30s", "60s", "90s"), lens.indexOf(clipLen), !busy) {
                            clipLen = lens[it]
                        }
                        Spacer(Modifier.height(12.dp))
                        SectionTitle("Jumlah usulan klip")
                        ChipRow(listOf("3", "5", "8", "10"), counts.indexOf(clipCount), !busy) {
                            clipCount = counts[it]
                        }
                        Spacer(Modifier.height(12.dp))
                        SectionTitle("Format hasil")
                        ChipColumn(
                            listOf("Ikuti orang (potong sesuai rasio)", "Asli 16:9 (cepat, kualitas tetap)"),
                            if (mode == 1) 0 else 1,
                            !busy
                        ) { mode = if (it == 0) 1 else 0 }
                        if (mode == 1) {
                            Spacer(Modifier.height(12.dp))
                            SectionTitle("Rasio video")
                            ChipRow(listOf("9:16", "1:1", "4:5"), aspect, !busy) { aspect = it }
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
                                        if (mode == 1) {
                        OverlayPanel(!busy)
                                                EffectsPanel(!busy)
                                                                        MusicPanel(!busy)
                                                                                                JumpPanel(!busy)
                                        }
                    PrimaryButton(if (busy) "Menganalisis..." else "Analisis & Cari Momen", !busy) {
                        startAnalysis(uri)
                    }
                }
            }

            if (stage == 1 && clips.isNotEmpty()) {
                val pi = previewIndex.coerceIn(0, clips.size - 1)
                if (uri != null && !busy) {
                    PreviewPlayer(uri, clips[pi].start, clips[pi].end)
                    Text(
                        "Pratinjau memakai video asli. Rasio pilihan Anda diterapkan saat klip disimpan.",
                        style = MaterialTheme.typography.bodySmall,
                        color = EdMuted
                    )
                    TrimPanel(clips[pi].start, clips[pi].end, durationSec, !busy) { s, e ->
                        clips = clips.mapIndexed { j, x ->
                            if (j == pi) x.copy(start = s, end = e) else x
                        }
                    }
                                        if (mode == 1) {
                        FacePickPanel(uri, clips[pi].start, clips[pi].end, !busy)
                                        }
                    
                }
                
                val selectedCount = clips.count { it.selected }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = { clips = clips.map { it.copy(selected = true) } }) {
                        Text("Pilih semua")
                    }
                    TextButton(onClick = { clips = clips.map { it.copy(selected = false) } }) {
                        Text("Kosongkan")
                    }
                }
                clips.forEachIndexed { i, c ->
                    ClipRow(
                        index = i,
                        item = c,
                        active = i == pi,
                        busy = busy,
                        onToggle = { checked ->
                            clips = clips.mapIndexed { j, x ->
                                if (j == i) x.copy(selected = checked) else x
                            }
                        },
                        onPlay = { previewIndex = i }
                    )
                }
                PrimaryButton(
                    if (busy) "Menyimpan..." else "Simpan $selectedCount klip terpilih",
                    selectedCount > 0 && !busy
                ) {
                    if (uri != null) startExport(uri)
                }
                OutlinedButton(
                    onClick = { stage = 0 },
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Kembali ke pengaturan") }
            }

            if (stage == 2) {
                saved.forEach { s ->
                    SurfaceCard {
                        Text(s.name, fontWeight = FontWeight.SemiBold)
                        Text(s.detail, style = MaterialTheme.typography.bodySmall, color = EdMuted)
                        val su = s.uri
                        if (su != null) {
                            Spacer(Modifier.height(8.dp))
                            OutlinedButton(onClick = { shareClip(context, su) }) {
                                Text("↗ Bagikan")
                            }
                                                        Spacer(Modifier.height(6.dp))
                            OutlinedButton(onClick = { EditorBridge.open(su) }) {
                                Text("✎ Edit")
                            }
                        }
                    }
                }
                PrimaryButton("Kembali ke daftar momen", true) { stage = 1 }
                OutlinedButton(
                    onClick = { stage = 0 },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Mulai dari awal") }
            }

            if (busy) {
                LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
            }
            Text(status, style = MaterialTheme.typography.bodyMedium, color = EdMuted)
        }
    }
}
