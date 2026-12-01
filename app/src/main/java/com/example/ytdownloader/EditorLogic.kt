package com.example.ytdownloader

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

data class ClipItem(val start: Int, val end: Int, val score: Int, val selected: Boolean)

data class SavedClip(val name: String, val uri: Uri?, val detail: String)

// Langkah 1: mencari momen terbaik (belum menyimpan apa pun).
suspend fun analyzeForReview(
    context: Context, uri: Uri, clipLen: Int, count: Int,
    onStatus: (String) -> Unit, onProgress: (Float) -> Unit
): List<ClipItem> = withContext(Dispatchers.IO) {
    val total = videoDurationSec(context, uri)
    if (total <= 0) throw Exception("Durasi video tidak terbaca")
    onStatus("Menganalisis suara... (bisa beberapa menit untuk video panjang)")
    val energy = try {
                var lastP = -1f
        analyzeLoudness(context, uri, total) { p ->
            if (p - lastP >= 0.01f || p >= 0.999f) {
                lastP = p
                onProgress(p)
            }
        }
    } catch (e: Exception) {
        FloatArray(0)
    }
    AudioStats.energy = energy
    val starts = pickSmart(context, uri, energy, total, clipLen, count) { onStatus(it) }
    val items = starts.map { s ->
        val end = SmartEnds.map[s] ?: minOf(s + clipLen, total)
        val raw = SmartEnds.score[s] ?: 0.4f
        ClipItem(s, end, (raw / 0.85f * 100f).toInt().coerceIn(1, 99), true)
    }
    items.sortedByDescending { it.score }
}

// Langkah 2: memotong dan menyimpan klip yang dipilih.
// mode: 1 = ikuti orang (rasio sesuai aspect), 0 = asli. aspect: 0 = 9:16, 1 = 1:1, 2 = 4:5.
suspend fun exportSelected(
    context: Context, uri: Uri, clips: List<ClipItem>, mode: Int, aspect: Int,
    onStatus: (String) -> Unit, onProgress: (Float) -> Unit
): List<SavedClip> = withContext(Dispatchers.IO) {
    val saved = ArrayList<SavedClip>()
    val originalEnergy = AudioStats.energy
    clips.forEachIndexed { i, c ->
        onStatus(
            if (mode == 1) "Mencari orang & memotong klip ${i + 1} dari ${clips.size}... (agak lama)"
            else "Memotong klip ${i + 1} dari ${clips.size}..."
        )
        onProgress(i.toFloat() / clips.size)
        val tmp = File(context.cacheDir, "klip_$i.mp4")
        var extra = ""
        if (mode == 0) {
            trimClip(context, uri, c.start, c.end, tmp)
        } else {
            val jump: JumpResult? = if (JumpConfig.enabled) {
                onStatus("Membuang jeda klip ${i + 1} dari ${clips.size}...")
                try {
                    applyJumpCut(context, uri, c, i)
                } catch (e: Exception) {
                    null
                }
            } else {
                null
            }
            try {
                if (jump != null) {
                    AudioStats.energy = jump.energy
                    extra = exportAspect(
                        context, Uri.fromFile(jump.file), 0, jump.durationSec, tmp, aspect
                    )
                    extra += ", jeda dibuang ${"%.1f".format(jump.removedSec)} dtk"
                } else {
                    extra = exportAspect(context, uri, c.start, c.end, tmp, aspect)
                }
            } finally {
                AudioStats.energy = originalEnergy
                jump?.file?.delete()
            }
        }
        val size = videoInfo(tmp)
        val name = "klip_${System.currentTimeMillis()}_${i + 1}.mp4"
        val outUri = saveToGalleryUri(context, tmp, name)
        val detail = if (extra.isNotEmpty()) "$size, $extra" else size
        saved.add(
            SavedClip("Klip ${i + 1}: ${timeText(c.start)} - ${timeText(c.end)}", outUri, detail)
        )
    }
    saved
}

fun saveToGalleryUri(context: Context, file: File, name: String): Uri? {
    if (Build.VERSION.SDK_INT >= 29) {
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, name)
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/KlipOtomatis")
        }
        val outUri = context.contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
        if (outUri != null) {
            context.contentResolver.openOutputStream(outUri)?.use { out ->
                file.inputStream().use { it.copyTo(out) }
            }
            file.delete()
            return outUri
        }
    }
    val dir = context.getExternalFilesDir(Environment.DIRECTORY_MOVIES)!!
    file.copyTo(File(dir, name), true)
    file.delete()
    return null
}

fun shareClip(context: Context, uri: Uri) {
    try {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "video/mp4"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "Bagikan klip"))
    } catch (e: Exception) {
    }
}
