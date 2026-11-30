package com.example.ytdownloader

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
import com.google.common.collect.ImmutableList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteOrder
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.sqrt

object JumpConfig {
    var enabled by mutableStateOf(false)
    var level by mutableStateOf(1)

    fun minPause(): Float = when (level) {
        0 -> 0.8f
        2 -> 0.3f
        else -> 0.5f
    }
}

class Seg(val a: Double, val b: Double)

class JumpResult(
    val file: File,
    val durationSec: Int,
    val removedSec: Double,
    val energy: FloatArray
)

// Energi suara per 0,1 detik untuk rentang klip.
fun fineEnergy(context: Context, uri: Uri, startSec: Int, endSec: Int): FloatArray {
    val n = maxOf(1, (endSec - startSec) * 10)
    val sumSq = DoubleArray(n)
    val cnt = LongArray(n)
    val extractor = MediaExtractor()
    extractor.setDataSource(context, uri, null)
    var audioIndex = -1
    var format: MediaFormat? = null
    for (i in 0 until extractor.trackCount) {
        val f = extractor.getTrackFormat(i)
        val mime = f.getString(MediaFormat.KEY_MIME) ?: continue
        if (mime.startsWith("audio/")) {
            audioIndex = i
            format = f
            break
        }
    }
    if (audioIndex < 0 || format == null) {
        extractor.release()
        return FloatArray(0)
    }
    val fmt: MediaFormat = format
    extractor.selectTrack(audioIndex)
    val startUs = startSec * 1_000_000L
    val endUs = endSec * 1_000_000L
    extractor.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
    val mime = fmt.getString(MediaFormat.KEY_MIME)!!
    val codec = MediaCodec.createDecoderByType(mime)
    codec.configure(fmt, null, null, 0)
    codec.start()
    val info = MediaCodec.BufferInfo()
    var inputDone = false
    var outputDone = false

    while (!outputDone) {
        if (!inputDone) {
            val inIdx = codec.dequeueInputBuffer(10_000)
            if (inIdx >= 0) {
                val inBuf = codec.getInputBuffer(inIdx)!!
                val size = extractor.readSampleData(inBuf, 0)
                val t = extractor.sampleTime
                if (size < 0 || t > endUs) {
                    codec.queueInputBuffer(inIdx, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                    inputDone = true
                } else {
                    codec.queueInputBuffer(inIdx, 0, size, t, 0)
                    extractor.advance()
                }
            }
        }
        val outIdx = codec.dequeueOutputBuffer(info, 10_000)
        if (outIdx >= 0) {
            if (info.size > 0) {
                val rel = info.presentationTimeUs - startUs
                if (rel >= 0) {
                    val b = (rel / 100_000L).toInt()
                    if (b in 0 until n) {
                        val outBuf = codec.getOutputBuffer(outIdx)!!
                        outBuf.position(info.offset)
                        outBuf.limit(info.offset + info.size)
                        val sb = outBuf.order(ByteOrder.nativeOrder()).asShortBuffer()
                        val m = sb.remaining()
                        var s = 0.0
                        var i = 0
                        while (i < m) {
                            val v = sb.get(i).toDouble()
                            s += v * v
                            i++
                        }
                        sumSq[b] += s
                        cnt[b] += m.toLong()
                    }
                }
            }
            codec.releaseOutputBuffer(outIdx, false)
            if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) outputDone = true
        }
    }
    codec.stop()
    codec.release()
    extractor.release()
    return FloatArray(n) { i ->
        if (cnt[i] > 0) sqrt(sumSq[i] / cnt[i]).toFloat() else 0f
    }
}

// Bagian yang dipertahankan (detik, relatif terhadap awal klip).
fun keptSegments(e: FloatArray): List<Seg> {
    val n = e.size
    if (n < 30 || e.none { it > 0f }) return emptyList()
    val p90 = percentileOf(e, 0.9f)
    val thr = (0.14f * p90).coerceIn(80f, 900f)
    val minRun = maxOf(2, (JumpConfig.minPause() * 10f).toInt())
    val pad = 0.12
    val segs = ArrayList<Seg>()
    var cursor = 0.0
    var i = 0
    while (i < n) {
        if (e[i] < thr) {
            var j = i
            while (j < n && e[j] < thr) j++
            if (j - i >= minRun) {
                val a = i / 10.0
                val b = j / 10.0
                if (i == 0) {
                    cursor = maxOf(0.0, b - pad)
                } else if (j == n) {
                    if (a + pad > cursor) segs.add(Seg(cursor, a + pad))
                    cursor = n / 10.0
                } else {
                    val keepEnd = a + pad
                    if (keepEnd > cursor) segs.add(Seg(cursor, keepEnd))
                    cursor = b - pad
                }
            }
            i = j
        } else {
            i++
        }
    }
    val total = n / 10.0
    if (cursor < total - 0.05) segs.add(Seg(cursor, total))
    return segs.filter { it.b - it.a >= 0.25 }
}

fun energyForSegments(src: FloatArray, startSec: Int, segs: List<Seg>): FloatArray {
    val out = ArrayList<Float>()
    for (s in segs) {
        val from = (startSec + s.a).toInt()
        val to = (startSec + s.b).toInt()
        for (k in from..to) {
            if (k >= 0 && k < src.size) out.add(src[k])
        }
    }
    return out.toFloatArray()
}

// Menyambung bagian-bagian terpilih menjadi satu video sementara.
@androidx.annotation.OptIn(UnstableApi::class)
suspend fun concatSegments(
    context: Context, uri: Uri, segs: List<Seg>, startSec: Int, outFile: File
) {
    if (outFile.exists()) outFile.delete()
    withContext(Dispatchers.Main) {
        suspendCancellableCoroutine<Unit> { cont ->
            val items = ArrayList<EditedMediaItem>()
            for (s in segs) {
                val clip = MediaItem.ClippingConfiguration.Builder()
                    .setStartPositionMs(((startSec + s.a) * 1000.0).toLong())
                    .setEndPositionMs(((startSec + s.b) * 1000.0).toLong())
                    .build()
                val mi = MediaItem.Builder()
                    .setUri(uri)
                    .setClippingConfiguration(clip)
                    .build()
                items.add(EditedMediaItem.Builder(mi).build())
            }
            val seq = EditedMediaItemSequence(ImmutableList.copyOf(items))
            val comp = Composition.Builder(ImmutableList.of(seq)).build()
            val enc = DefaultEncoderFactory.Builder(context)
                .setRequestedVideoEncoderSettings(
                    VideoEncoderSettings.Builder().setBitrate(16_000_000).build()
                )
                .build()
            val transformer = Transformer.Builder(context)
                .setVideoMimeType(MimeTypes.VIDEO_H264)
                .setEncoderFactory(enc)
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
            transformer.start(comp, outFile.absolutePath)
        }
    }
}

// Mengembalikan null kalau tidak ada jeda yang layak dibuang.
suspend fun applyJumpCut(context: Context, uri: Uri, c: ClipItem, idx: Int): JumpResult? {
    val fine = withContext(Dispatchers.IO) {
        try {
            fineEnergy(context, uri, c.start, c.end)
        } catch (e: Exception) {
            FloatArray(0)
        }
    }
    val segs = keptSegments(fine)
    if (segs.isEmpty()) return null
    val kept = segs.sumOf { it.b - it.a }
    val total = (c.end - c.start).toDouble()
    if (total - kept < 1.0 || kept < 3.0) return null
    val tmp1 = File(context.cacheDir, "jump_$idx.mp4")
    concatSegments(context, uri, segs, c.start, tmp1)
    val dur = videoDurationSec(context, Uri.fromFile(tmp1))
    if (dur < 3) {
        tmp1.delete()
        return null
    }
    return JumpResult(tmp1, dur, total - kept, energyForSegments(AudioStats.energy, c.start, segs))
}
