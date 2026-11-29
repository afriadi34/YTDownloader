package com.example.ytdownloader

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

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

@Composable
fun TrimPanel(start: Int, end: Int, total: Int, enabled: Boolean, onChange: (Int, Int) -> Unit) {
    val maxEnd = maxOf(total, end)
    SurfaceCard {
        SectionTitle("Atur potongan klip")
        Spacer(Modifier.height(8.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text("Mulai", modifier = Modifier.width(48.dp), style = MaterialTheme.typography.bodyMedium)
            StepButton("-5", enabled) { onChange((start - 5).coerceIn(0, end - 3), end) }
            StepButton("-1", enabled) { onChange((start - 1).coerceIn(0, end - 3), end) }
            Text(
                timeText(start),
                modifier = Modifier.weight(1f),
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.bodyMedium
            )
            StepButton("+1", enabled) { onChange((start + 1).coerceIn(0, end - 3), end) }
            StepButton("+5", enabled) { onChange((start + 5).coerceIn(0, end - 3), end) }
        }
        Spacer(Modifier.height(8.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text("Akhir", modifier = Modifier.width(48.dp), style = MaterialTheme.typography.bodyMedium)
            StepButton("-5", enabled) { onChange(start, (end - 5).coerceIn(start + 3, maxEnd)) }
            StepButton("-1", enabled) { onChange(start, (end - 1).coerceIn(start + 3, maxEnd)) }
            Text(
                timeText(end),
                modifier = Modifier.weight(1f),
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.bodyMedium
            )
            StepButton("+1", enabled) { onChange(start, (end + 1).coerceIn(start + 3, maxEnd)) }
            StepButton("+5", enabled) { onChange(start, (end + 5).coerceIn(start + 3, maxEnd)) }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            "Durasi klip: ${end - start} detik",
            style = MaterialTheme.typography.bodySmall,
            color = EdMuted
        )
    }
}
