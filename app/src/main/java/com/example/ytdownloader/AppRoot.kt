package com.example.ytdownloader

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

@Composable
fun HomeMenu(onAuto: () -> Unit, onEditor: () -> Unit) {
    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                AppLogo(68)
                Column {
                    Text(
                        "Klip Otomatis",
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        "Pilih alat yang ingin dipakai",
                        style = MaterialTheme.typography.bodyMedium,
                        color = EdMuted
                    )
                }
            }
            Spacer(Modifier.height(4.dp))
            SurfaceCard {
                Text("Klip Otomatis", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(4.dp))
                Text(
                    "Cari momen paling ramai dari video panjang, otomatis dipotong dan mengikuti wajah.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = EdMuted
                )
                Spacer(Modifier.height(12.dp))
                PrimaryButton("Buka Klip Otomatis", true) { onAuto() }
            }
            SurfaceCard {
                Text("Editor Video", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(4.dp))
                Text(
                    "Potong dan pisah video secara manual, atur urutan, lalu beri teks, logo, filter, kecepatan, dan musik.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = EdMuted
                )
                Spacer(Modifier.height(12.dp))
                PrimaryButton("Buka Editor Video", true) { onEditor() }
            }
        }
    }
}

@Composable
fun AppRoot() {
    var screen by remember { mutableStateOf(0) }
    var editUri by remember { mutableStateOf<Uri?>(null) }
    val pending = EditorBridge.pending

    LaunchedEffect(pending) {
        if (pending != null) {
            editUri = pending
            EditorBridge.pending = null
            screen = 2
        }
    }
    BackHandler(enabled = screen != 0) { screen = 0 }

    when (screen) {
        0 -> HomeMenu(
            onAuto = { screen = 1 },
            onEditor = {
                editUri = null
                screen = 2
            }
        )
        1 -> EditorScreen(onBack = { screen = 0 })
        else -> VideoEditorScreen(editUri) { screen = 0 }
    }
}
