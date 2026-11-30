package com.example.ytdownloader

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
fun ChipGrid2(labels: List<String>, selected: Int, enabled: Boolean, onSelect: (Int) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (a in labels.indices step 2) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (k in a until minOf(a + 2, labels.size)) {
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

@Composable
fun OverlayPanel(enabled: Boolean) {
    val logoPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { u ->
        if (u != null) OverlayConfig.logoUri = u
    }
    SurfaceCard {
        SectionTitle("Teks / judul di video (opsional)")
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = OverlayConfig.titleText,
            onValueChange = { if (enabled && it.length <= 80) OverlayConfig.titleText = it },
            enabled = enabled,
            maxLines = 3,
            label = { Text("Judul, mis. Momen paling kocak!") },
            modifier = Modifier.fillMaxWidth()
        )
        if (OverlayConfig.titleText.isNotBlank()) {
            Spacer(Modifier.height(10.dp))
            SectionTitle("Warna teks")
            ChipRow(listOf("Kuning", "Putih", "Tosca"), OverlayConfig.titleColor, enabled) {
                OverlayConfig.titleColor = it
            }
            Spacer(Modifier.height(10.dp))
            SectionTitle("Gaya teks")
            ChipRow(listOf("Huruf berlapis hitam", "Kotak hitam"), OverlayConfig.titleStyle, enabled) {
                OverlayConfig.titleStyle = it
            }
            Spacer(Modifier.height(10.dp))
            SectionTitle("Posisi teks")
            ChipRow(listOf("Atas", "Tengah", "Bawah"), OverlayConfig.titlePos, enabled) {
                OverlayConfig.titlePos = it
            }
            Spacer(Modifier.height(10.dp))
            SectionTitle("Ukuran teks")
            ChipRow(listOf("Kecil", "Sedang", "Besar"), OverlayConfig.titleSize, enabled) {
                OverlayConfig.titleSize = it
            }
        }

        Spacer(Modifier.height(18.dp))
        SectionTitle("Watermark / logo (opsional)")
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = { if (enabled) logoPicker.launch("image/*") },
                enabled = enabled
            ) {
                Text(if (OverlayConfig.logoUri == null) "Pilih logo" else "Ganti logo")
            }
            if (OverlayConfig.logoUri != null) {
                TextButton(onClick = { OverlayConfig.logoUri = null }, enabled = enabled) {
                    Text("Hapus logo")
                }
            }
        }
        if (OverlayConfig.logoUri != null) {
            Spacer(Modifier.height(10.dp))
            SectionTitle("Posisi logo")
            ChipGrid2(
                listOf("Kiri atas", "Kanan atas", "Kiri bawah", "Kanan bawah"),
                OverlayConfig.logoPos, enabled
            ) { OverlayConfig.logoPos = it }
            Spacer(Modifier.height(10.dp))
            SectionTitle("Ukuran logo")
            ChipRow(listOf("Kecil", "Sedang", "Besar"), OverlayConfig.logoSize, enabled) {
                OverlayConfig.logoSize = it
            }
            Spacer(Modifier.height(10.dp))
            SectionTitle("Kejelasan logo")
            ChipRow(listOf("Pudar", "Sedang", "Penuh"), OverlayConfig.logoOpacity, enabled) {
                OverlayConfig.logoOpacity = it
            }
        }

        Spacer(Modifier.height(12.dp))
        Text(
            "Berlaku untuk mode ikuti orang. Pratinjau tidak menampilkan teks/logo, hasil simpanan yang menampilkannya.",
            style = MaterialTheme.typography.bodySmall,
            color = EdMuted
        )
    }
}
