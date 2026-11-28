package com.example.ytdownloader

import android.os.Bundle
import android.os.Environment
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import com.yausername.ffmpeg.FFmpeg
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { MaterialTheme { DownloaderScreen() } }
    }

    @Composable
    fun DownloaderScreen() {
        val scope = rememberCoroutineScope()
        var url by remember { mutableStateOf("") }
        var audioOnly by remember { mutableStateOf(false) }
        var progress by remember { mutableStateOf(0f) }
        var status by remember { mutableStateOf("Menyiapkan mesin unduh...") }
        var ready by remember { mutableStateOf(false) }
        var busy by remember { mutableStateOf(false) }

        LaunchedEffect(Unit) {
            withContext(Dispatchers.IO) {
                try {
                    YoutubeDL.getInstance().init(application)
FFmpeg.getInstance().init(application)
status = "Memperbarui mesin unduh..."
try {
    YoutubeDL.getInstance().updateYoutubeDL(application)
} catch (e: Exception) { }
ready = true
                    status = "Siap. Tempel link video."
                } catch (e: Exception) {
                    status = "Gagal inisialisasi: ${e.message}"
                }
            }
        }

        Column(
            modifier = Modifier.fillMaxSize().padding(24.dp).statusBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text("YT Downloader", style = MaterialTheme.typography.headlineMedium)

            OutlinedTextField(
                value = url,
                onValueChange = { url = it },
                label = { Text("Link video") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            Row(verticalAlignment = Alignment.CenterVertically) {
                Switch(checked = audioOnly, onCheckedChange = { audioOnly = it })
                Spacer(Modifier.width(12.dp))
                Text(if (audioOnly) "Audio saja (MP3)" else "Video (MP4)")
            }

            Button(
                enabled = ready && !busy && url.isNotBlank(),
                modifier = Modifier.fillMaxWidth(),
                onClick = {
                    busy = true
                    progress = 0f
                    status = "Mengunduh..."
                    scope.launch(Dispatchers.IO) {
                        try {
                            val dir = getExternalFilesDir(Environment.DIRECTORY_MOVIES)!!
                            val request = YoutubeDLRequest(url.trim()).apply {
                                addOption("-o", "${dir.absolutePath}/%(title)s.%(ext)s")
                                addOption("--no-playlist")
                                addOption("--extractor-args", "youtube:player_client=android_vr")
                                if (audioOnly) {
                                    addOption("-x")
                                    addOption("--audio-format", "mp3")
                                } else {
                                    addOption("-f", "b/best")
                                }
                            }
                            YoutubeDL.getInstance().execute(request) { p, _, _ ->
                                progress = p / 100f
                            }
                            status = "Selesai! Tersimpan di:\n${dir.absolutePath}"
                        } catch (e: Exception) {
                            status = "Gagal: ${e.message}"
                        } finally {
                            busy = false
                        }
                    }
                }
            ) { Text(if (busy) "Mengunduh..." else "Unduh") }

            if (busy) LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())

            Text(status, style = MaterialTheme.typography.bodyMedium)
        }
    }
}
