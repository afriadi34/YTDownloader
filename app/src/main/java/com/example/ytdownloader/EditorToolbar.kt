package com.example.ytdownloader

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// Menu level 1 yang sedang aktif. NONE = menu utama.
enum class EditorTool { NONE, EDIT, AUDIO, TEXT, EFFECT, RESULT }

// Satu tombol di toolbar bawah.
// soon = true -> tombol tampil redup dan hanya memunculkan pesan "belum tersedia".
class ToolItem(
    val icon: String,
    val label: String,
    val enabled: Boolean = true,
    val soon: Boolean = false,
    val onClick: () -> Unit = {}
)

@Composable
fun EditorToolbar(
    items: List<ToolItem>,
    showBack: Boolean,
    onBack: () -> Unit,
    title: String = "",
    modifier: Modifier = Modifier
) {
    val ctx = LocalContext.current
    val normal = Color.White
    val dim = Color(0xFF6B7380)

    Surface(modifier = modifier.fillMaxWidth(), color = Color(0xFF14171C)) {
        Row(
            modifier = Modifier
                .navigationBarsPadding()
                .padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (showBack) {
                Box(
                    modifier = Modifier
                        .padding(start = 8.dp, end = 4.dp)
                        .size(44.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color(0xFF2A2F37))
                        .clickable { onBack() },
                    contentAlignment = Alignment.Center
                ) {
                    Text("‹", color = normal, fontSize = 26.sp)
                }
            }
            Row(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (items.isEmpty() && title.isNotEmpty()) {
                    Text(
                        title,
                        color = normal,
                        fontSize = 15.sp,
                        modifier = Modifier.padding(start = 12.dp)
                    )
                }
                for (item in items) {
                    val c = if (item.soon || !item.enabled) dim else normal
                    Column(
                        modifier = Modifier
                            .width(76.dp)
                            .clickable {
                                if (item.soon) {
                                    Toast.makeText(
                                        ctx,
                                        item.label + ": belum tersedia",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                } else if (item.enabled) {
                                    item.onClick()
                                }
                            }
                            .padding(vertical = 6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(item.icon, color = c, fontSize = 22.sp)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            item.label,
                            color = c,
                            fontSize = 11.sp,
                            maxLines = 1,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        }
    }
}

// Menyembunyikan panel tanpa mengeluarkannya dari komposisi, supaya pilihan
// di dalam panel (musik, efek, overlay) tidak hilang saat pindah menu.
// Saat disembunyikan panel tetap diukur tetapi tidak digambar dan tidak memakan tempat.
@Composable
fun KeepAlive(show: Boolean, content: @Composable () -> Unit) {
    Box(
        modifier = if (show) {
            Modifier
                .fillMaxWidth()
                .padding(bottom = 14.dp)
        } else {
            Modifier.layout { measurable, constraints ->
                measurable.measure(constraints)
                layout(0, 0) {}
            }
        }
    ) {
        content()
    }
}
