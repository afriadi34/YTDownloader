package com.example.ytdownloader

import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

fun posName(x: Float): String = if (x < -0.33f) "kiri" else if (x > 0.33f) "kanan" else "tengah"

@Composable
fun JumpPanel(enabled: Boolean) {
    SurfaceCard {
        SectionTitle("Buang jeda otomatis (opsional)")
        Spacer(Modifier.height(8.dp))
        ChipRow(listOf("Mati", "Aktif"), if (JumpConfig.enabled) 1 else 0, enabled) {
            JumpConfig.enabled = it == 1
        }
        if (JumpConfig.enabled) {
            Spacer(Modifier.height(10.dp))
            SectionTitle("Seberapa agresif")
            ChipRow(listOf("Lembut", "Sedang", "Agresif"), JumpConfig.level, enabled) {
                JumpConfig.level = it
            }
        }
        Spacer(Modifier.height(10.dp))
        Text(
            "Membuang bagian hening di dalam klip. Berlaku untuk mode ikuti orang, dan proses simpan jadi lebih lama. Kalau ada musik/bising di belakang suara, jeda mungkin tidak terdeteksi.",
            style = MaterialTheme.typography.bodySmall,
            color = EdMuted
        )
    }
}

@Composable
fun FacePickPanel(uri: Uri, startSec: Int, endSec: Int, enabled: Boolean) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var choice by remember { mutableStateOf<FaceChoice?>(null) }
    var loading by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf("") }

    SurfaceCard {
        SectionTitle("Pilih orang yang diikuti (opsional)")
        Spacer(Modifier.height(6.dp))
        Text("Saat ini: ${FocusConfig.label}", style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                enabled = enabled && !loading,
                onClick = {
                    loading = true
                    note = ""
                    scope.launch {
                        val r = loadFaceChoice(context, uri, (startSec + endSec) / 2)
                        choice = r
                        if (r == null) {
                            note = "Gagal membaca gambar."
                        } else if (r.xs.isEmpty()) {
                            note = "Tidak ada wajah terdeteksi di cuplikan ini."
                        } else if (r.xs.size == 1) {
                            note = "Hanya satu wajah terdeteksi, tidak ada pilihan lain."
                        }
                        loading = false
                    }
                }
            ) { Text(if (loading) "Memuat..." else "Tampilkan wajah") }
            if (FocusConfig.targetX != null) {
                TextButton(
                    onClick = {
                        FocusConfig.targetX = null
                        FocusConfig.label = "Otomatis (wajah terbesar)"
                    },
                    enabled = enabled
                ) { Text("Kembali otomatis") }
            }
        }
        val ch = choice
        if (ch != null) {
            Spacer(Modifier.height(8.dp))
            Image(
                bitmap = ch.image.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxWidth()
            )
            if (ch.xs.size >= 2) {
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ch.xs.take(4).forEachIndexed { i, x ->
                        Button(
                            onClick = {
                                FocusConfig.targetX = x
                                FocusConfig.label = "Wajah ${i + 1} (${posName(x)})"
                            },
                            enabled = enabled
                        ) { Text("Wajah ${i + 1}") }
                    }
                }
            }
        }
        if (note.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            Text(note, style = MaterialTheme.typography.bodySmall, color = EdMuted)
        }
        Spacer(Modifier.height(8.dp))
        Text(
            "Pilihan berlaku untuk semua klip dari video ini, berdasarkan posisi kiri/tengah/kanan. Kalau video aslinya berganti sudut kamera, pakai Kembali otomatis.",
            style = MaterialTheme.typography.bodySmall,
            color = EdMuted
        )
    }
}
