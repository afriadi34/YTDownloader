package com.example.ytdownloader

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlin.math.abs

@Composable
fun StepButton(label: String, enabled: Boolean, onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        contentPadding = PaddingValues(0.dp),
        modifier = Modifier.width(40.dp).height(36.dp)
    ) {
        Text(label, style = MaterialTheme.typography.labelMedium)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TrimPanel(start: Int, end: Int, total: Int, enabled: Boolean, onChange: (Int, Int) -> Unit) {
    val pad = 30
    val lo = maxOf(0, start - pad)
    val hi = minOf(maxOf(total, end), end + pad)
    val loF = lo.toFloat()
    val hiF = hi.toFloat()
    var range by remember(start, end) { mutableStateOf(start.toFloat()..end.toFloat()) }

    SurfaceCard {
        SectionTitle("Atur potongan klip (geser)")
        Spacer(Modifier.height(8.dp))
        if (hiF - loF >= 4f) {
            RangeSlider(
                value = range,
                onValueChange = { r ->
                    var s = r.start.coerceIn(loF, hiF)
                    var e = r.endInclusive.coerceIn(loF, hiF)
                    if (e - s < 3f) {
                        val movedStart = abs(s - range.start) >= abs(e - range.endInclusive)
                        if (movedStart) s = e - 3f else e = s + 3f
                    }
                    if (s >= loF && e <= hiF && e - s >= 2.9f) range = s..e
                },
                onValueChangeFinished = {
                    onChange(range.start.toInt(), range.endInclusive.toInt())
                },
                valueRange = loF..hiF,
                enabled = enabled
            )
        } else {
            Text("Video terlalu pendek untuk diatur.", style = MaterialTheme.typography.bodySmall)
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("Mulai ${timeText(range.start.toInt())}", style = MaterialTheme.typography.bodyMedium)
            Text("Akhir ${timeText(range.endInclusive.toInt())}", style = MaterialTheme.typography.bodyMedium)
        }
        Spacer(Modifier.height(6.dp))
        Text(
            "Durasi klip: ${(range.endInclusive - range.start).toInt()} detik",
            style = MaterialTheme.typography.bodySmall,
            color = EdMuted
        )
        Text(
            "Jangkauan geser: ${timeText(lo)} sampai ${timeText(hi)}. Setelah dilepas, jangkauan menyesuaikan, jadi bisa digeser lagi untuk lebih jauh.",
            style = MaterialTheme.typography.bodySmall,
            color = EdMuted
        )
    }
}
