package com.example.ytdownloader

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BitmapOverlay
import androidx.media3.effect.OverlayEffect
import androidx.media3.effect.OverlaySettings
import androidx.media3.effect.Presentation
import androidx.media3.effect.TextureOverlay
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import com.google.common.collect.ImmutableList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

object EditorBridge {
    var pending by mutableStateOf<Uri?>(null)

    fun open(u: Uri) {
        pending = u
    }
}

data class EdSeg(val startMs: Long, val endMs: Long, val keep: Boolean)

fun durationMs(context: Context, uri: Uri): Long {
    val mmr = MediaMetadataRetriever()
    return try {
        mmr.setDataSource(context, uri)
        mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
    } catch (e: Exception) {
        0L
    } finally {
        mmr.release()
    }
}

// Mengosongkan pengaturan efek supaya tidak terbawa dari proses sebelumnya.
fun resetEditConfigs() {
    OverlayConfig.titleText = ""
    OverlayConfig.logoUri = null
    EffectConfig.speedIdx = 2
    EffectConfig.filter = 0
    EffectConfig.audioMode = 0
    MusicConfig.uri = null
}

// Menambahkan jalur musik untuk gabungan beberapa bagian video.
@androidx.annotation.OptIn(UnstableApi::class)
fun buildMusicCompositionMulti(
    context: Context, videoItems: List<EditedMediaItem>, totalMs: Long
): Composition? {
    val mu = MusicConfig.uri
    var result: Composition? = null
    if (mu != null) {
        try {
            val targetMs = totalMs - 200L
            val musicMs = MusicConfig.durationSec * 1000L
            val items = ArrayList<EditedMediaItem>()
            if (targetMs >= 500L && musicMs >= 1000L) {
                var remaining = targetMs
                var first = true
                var guard = 0
                while (remaining > 0L && guard < 80) {
                    val from = if (first) minOf(MusicConfig.offsetSec * 1000L, musicMs - 1000L) else 0L
                    val avail = musicMs - from
                    val take = minOf(avail, remaining)
                    val clip = MediaItem.ClippingConfiguration.Builder()
                        .setStartPositionMs(from)
                        .setEndPositionMs(from + take)
                        .build()
                    val mi = MediaItem.Builder()
                        .setUri(mu)
                        .setClippingConfiguration(clip)
                        .build()
                    val fx = Effects(
                        listOf<AudioProcessor>(GainProcessor(MusicConfig.musicGain())),
                        listOf<Effect>()
                    )
                    items.add(EditedMediaItem.Builder(mi).setRemoveVideo(true).setEffects(fx).build())
                    remaining -= take
                    first = false
                    guard++
                }
            }
            if (items.isNotEmpty()) {
                val seqVideo = EditedMediaItemSequence(ImmutableList.copyOf(videoItems))
                val seqMusic = EditedMediaItemSequence(ImmutableList.copyOf(items))
                result = Composition.Builder(ImmutableList.of(seqVideo, seqMusic)).build()
            }
        } catch (e: Exception) {
            result = null
        }
    }
    return result
}

// shape: 0 = asli, 1 = 9:16 potong, 2 = 1:1 potong, 3 = 4:5 potong, 4 = 9:16 muat penuh.
@androidx.annotation.OptIn(UnstableApi::class)
suspend fun exportEdited(
    context: Context, uri: Uri, segs: List<EdSeg>, shape: Int, outFile: File,
    onStatus: (String) -> Unit
): String {
    if (outFile.exists()) outFile.delete()
    val kept = segs.filter { it.keep && it.endMs - it.startMs >= 300L }
    if (kept.isEmpty()) throw Exception("Tidak ada bagian yang dipertahankan")
    onStatus("Menyiapkan efek...")
    val (dw, dh) = displaySize(context, uri)

    val aw = if (shape == 2) 1 else if (shape == 3) 4 else 9
    val ah = if (shape == 2) 1 else if (shape == 3) 5 else 16
    val ow = if (shape == 0) dw else if (QualitySetting.level == 0) 720 else 1080
    val oh = if (shape == 0) dh else ow * ah / aw
    val layout = if (shape == 4) Presentation.LAYOUT_SCALE_TO_FIT else Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP

    if (EffectConfig.audioMode == 1) {
        onStatus("Menganalisis volume...")
        val tSec = (durationMs(context, uri) / 1000L).toInt()
        AudioStats.energy = withContext(Dispatchers.IO) {
            try {
                analyzeLoudness(context, uri, maxOf(1, tSec)) { }
            } catch (e: Exception) {
                FloatArray(0)
            }
        }
    }

    val overlayBmp: Bitmap? = if (overlayActive()) {
        withContext(Dispatchers.Default) {
            try {
                renderOverlayBitmap(context, ow, oh)
            } catch (e: Exception) {
                null
            }
        }
    } else {
        null
    }

    onStatus("Menyusun ${kept.size} bagian...")
    val items = ArrayList<EditedMediaItem>()
    var totalKeptMs = 0L
    for (s in kept) {
        val clip = MediaItem.ClippingConfiguration.Builder()
            .setStartPositionMs(s.startMs)
            .setEndPositionMs(s.endMs)
            .build()
        val mi = MediaItem.Builder()
            .setUri(uri)
            .setClippingConfiguration(clip)
            .build()
        val vfx = ArrayList<Effect>()
        if (shape != 0) {
            vfx.add(Presentation.createForWidthAndHeight(ow, oh, layout))
        }
        vfx.addAll(buildFilterEffects())
        val ob = overlayBmp
        if (ob != null) {
            val tex: TextureOverlay = BitmapOverlay.createStaticBitmapOverlay(
                ob, OverlaySettings.Builder().build()
            )
            vfx.add(OverlayEffect(ImmutableList.of(tex)))
        }
        val sp = buildSpeedEffect()
        if (sp != null) vfx.add(sp)
        val afx = buildAudioProcessorsPlus((s.startMs / 1000L).toInt(), (s.endMs / 1000L).toInt())
        items.add(EditedMediaItem.Builder(mi).setEffects(Effects(afx, vfx)).build())
        totalKeptMs += s.endMs - s.startMs
    }

    val seq = EditedMediaItemSequence(ImmutableList.copyOf(items))
    val baseComp = Composition.Builder(ImmutableList.of(seq)).build()
    val outMs = (totalKeptMs / EffectConfig.speed()).toLong()
    val finalComp = buildMusicCompositionMulti(context, items, outMs) ?: baseComp

    onStatus("Memproses video... (bisa beberapa menit)")
    withContext(Dispatchers.Main) {
        suspendCancellableCoroutine<Unit> { cont ->
            val transformer = Transformer.Builder(context)
                .setVideoMimeType(MimeTypes.VIDEO_H264)
                .setEncoderFactory(QualitySetting.encoderFactory(context))
                .addListener(object : Transformer.Listener {
                    override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                        if (cont.isActive) cont.resume(Unit)
                    }

                    override fun onError(
                        composition: Composition,
                        exportResult: ExportResult,
                        exportException: ExportException
                    ) {
                        if (cont.isActive) cont.resumeWithException(exportException)
                    }
                })
                .build()
            cont.invokeOnCancellation { transformer.cancel() }
            transformer.start(finalComp, outFile.absolutePath)
        }
    }
    return "${kept.size} bagian, durasi ${timeText((outMs / 1000L).toInt())}"
}
