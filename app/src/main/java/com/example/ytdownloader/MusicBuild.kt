package com.example.ytdownloader

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import com.google.common.collect.ImmutableList

object MusicConfig {
    var uri by mutableStateOf<Uri?>(null)
    var name by mutableStateOf("")
    var durationSec by mutableStateOf(0)
    var offsetSec by mutableStateOf(0)
    var musicVolIdx by mutableStateOf(1)
    var origVolIdx by mutableStateOf(2)
    val musicVols = listOf(0.2f, 0.4f, 0.7f, 1f)
    val origVols = listOf(0f, 0.4f, 1f)

    fun musicGain(): Float = musicVols[musicVolIdx.coerceIn(0, musicVols.size - 1)]

    fun origGain(): Float = origVols[origVolIdx.coerceIn(0, origVols.size - 1)]
}

fun musicDisplayName(context: Context, uri: Uri): String {
    return try {
        context.contentResolver.query(uri, null, null, null, null)?.use { c ->
            val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (c.moveToFirst() && idx >= 0) c.getString(idx) else "musik"
        } ?: "musik"
    } catch (e: Exception) {
        "musik"
    }
}

// Suara asli video + pengaturan volume asli saat ada musik.
@androidx.annotation.OptIn(UnstableApi::class)
fun buildAudioProcessorsPlus(startSec: Int, endSec: Int): List<AudioProcessor> {
    val list = ArrayList<AudioProcessor>(buildAudioProcessors(startSec, endSec))
    if (MusicConfig.uri != null) {
        val g = MusicConfig.origGain()
        if (g != 1f) list.add(GainProcessor(g))
    }
    return list
}

// Menggabungkan video dengan jalur musik. Mengembalikan null kalau musik tidak dipakai.
@androidx.annotation.OptIn(UnstableApi::class)
fun buildMusicComposition(
    context: Context, videoItem: EditedMediaItem, startSec: Int, endSec: Int
): Composition? {
    val mu = MusicConfig.uri
    var result: Composition? = null
    if (mu != null) {
        try {
            val speed = EffectConfig.speed()
            val targetMs = ((endSec - startSec) * 1000L / speed).toLong() - 200L
            val musicMs = MusicConfig.durationSec * 1000L
            val items = ArrayList<EditedMediaItem>()
            if (targetMs >= 500L && musicMs >= 1000L) {
                var remaining = targetMs
                var first = true
                var guard = 0
                while (remaining > 0L && guard < 60) {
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
                val seqVideo = EditedMediaItemSequence(ImmutableList.of(videoItem))
                val seqMusic = EditedMediaItemSequence(ImmutableList.copyOf(items))
                result = Composition.Builder(ImmutableList.of(seqVideo, seqMusic)).build()
            }
        } catch (e: Exception) {
            result = null
        }
    }
    return result
}
