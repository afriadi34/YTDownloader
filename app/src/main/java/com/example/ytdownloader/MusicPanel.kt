package com.example.ytdownloader

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

@Composable
fun MusicPanel(enabled: Boolean) {
    val context = LocalContext.current
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { u ->
        if (u != null) {
            MusicConfig.uri = u
            MusicConfig.name = musicDisplayName(context, u)
            MusicConfig.durationSec = try {
                videoDurationSec(context, u)
            } catch (e: Exception) {
                0
            }
            MusicConfig.offsetSec = 0
        }
    }
    SurfaceCard {
        SectionTitle("Musik latar (opsional)")
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = { if (enabled) picker.launch("audio/*") },
                enabled = enabled
            ) {
                Text(if (MusicConfig.uri == null) "Pilih musik" else "Ganti musik")
            }
            if (MusicConfig.uri != null) {
                TextButton(onClick = { MusicConfig.uri = null }, enabled = enabled) {
                    Text("Hapus musik")
                }
            }
        }
        if (MusicConfig.uri != null) {
            Spacer(Modifier.height(8.dp))
            Text(
                MusicConfig.name + if (MusicConfig.durationSec > 0)
                    "  ·  ${timeText(MusicConfig.durationSec)}"
                else "  ·  durasi tidak terbaca",
                style = MaterialTheme.typography.bodyMedium
            )

            Spacer(Modifier.height(10.dp))
            SectionTitle("Volume musik")
            ChipRow(listOf("20%", "40%", "70%", "100%"), MusicConfig.musicVolIdx, enabled) {
                MusicConfig.musicVolIdx = it
            }

            Spacer(Modifier.height(10.dp))
            SectionTitle("Suara asli video")
            ChipRow(listOf("Mati", "Pelan", "Normal"), MusicConfig.origVolIdx, enabled) {
                MusicConfig.origVolIdx = it
            }

            Spacer(Modifier.height(10.dp))
            SectionTitle("Mulai musik dari")
            val maxOffset = maxOf(0, MusicConfig.durationSec - 3)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                StepButton("-10", enabled) {
                    MusicConfig.offsetSec = (MusicConfig.offsetSec - 10).coerceIn(0, maxOffset)
                }
                StepButton("-1", enabled) {
                    MusicConfig.offsetSec = (MusicConfig.offsetSec - 1).coerceIn(0, maxOffset)
                }
                Text(
                    timeText(MusicConfig.offsetSec),
                    modifier = Modifier.weight(1f),
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.bodyMedium
                )
                StepButton("+1", enabled) {
                    MusicConfig.offsetSec = (MusicConfig.offsetSec + 1).coerceIn(0, maxOffset)
                }
                StepButton("+10", enabled) {
                    MusicConfig.offsetSec = (MusicConfig.offsetSec + 10).coerceIn(0, maxOffset)
                }
            }
        }

        Spacer(Modifier.height(12.dp))
        Text(
            "Berlaku untuk mode ikuti orang. Pratinjau tidak memutar musik, hasil simpanan yang memakainya.",
            style = MaterialTheme.typography.bodySmall,
            color = EdMuted
        )
    }
}
