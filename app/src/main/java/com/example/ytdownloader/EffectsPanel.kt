package com.example.ytdownloader

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
fun EffectsPanel(enabled: Boolean) {
    SurfaceCard {
        SectionTitle("Efek video & suara (opsional)")
        Spacer(Modifier.height(10.dp))

        SectionTitle("Kecepatan")
        ChipGrid2(
            listOf("0,5x (lambat)", "0,75x", "1x (normal)", "1,25x", "1,5x", "2x (cepat)"),
            EffectConfig.speedIdx,
            enabled
        ) { EffectConfig.speedIdx = it }

        Spacer(Modifier.height(10.dp))
        SectionTitle("Filter warna")
        ChipGrid2(
            listOf("Normal", "Cerah", "Hangat", "Dingin", "Sinematik", "Hitam-putih"),
            EffectConfig.filter,
            enabled
        ) { EffectConfig.filter = it }

        Spacer(Modifier.height(10.dp))
        SectionTitle("Suara")
        ChipRow(listOf("Asli", "Ratakan volume"), EffectConfig.audioMode, enabled) {
            EffectConfig.audioMode = it
        }

        Spacer(Modifier.height(10.dp))
        Text(
            "Berlaku untuk mode ikuti orang. Pratinjau tidak menampilkan efek, hasil simpanan yang menampilkannya.",
            style = MaterialTheme.typography.bodySmall,
            color = EdMuted
        )
    }
}
