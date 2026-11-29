package com.example.ytdownloader

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.Rect
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.MatrixTransformation
import androidx.media3.effect.Presentation
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.sqrt

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContent { MaterialTheme { ClipScreen() } }
    }
}

fun timeText(sec: Int): String = String.format("%d:%02d", sec / 60, sec % 60)

fun videoDurationSec(context: Context, uri: Uri): Int {
    val mmr = MediaMetadataRetriever()
    mmr.setDataSource(context, uri)
    val ms = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
    mmr.release()
    return (ms / 1000L).toInt()
}

// Ukuran video seperti yang terlihat di layar (sudah memperhitungkan rotasi).
fun displaySize(context: Context, uri: Uri): Pair<Int, Int> {
    val mmr = MediaMetadataRetriever()
    mmr.setDataSource(context, uri)
    var w = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 1920
    var h = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 1080
    val rot = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
    mmr.release()
    if (rot == 90 || rot == 270) {
        val t = w
        w = h
        h = t
    }
    return Pair(w, h)
}

fun videoInfo(file: File): String {
    return try {
        val (w, h) = displaySize(Contexts.holder!!, Uri.fromFile(file))
        "${w}x${h}"
    } catch (e: Exception) {
        "?"
    }
}

object Contexts {
    var holder: Context? = null
}

// Mengukur keras-pelannya suara tiap detik. Hasil: satu angka per detik.
fun analyzeLoudness(context: Context, uri: Uri, totalSec: Int, onProgress: (Float) -> Unit): FloatArray {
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
    val mime = fmt.getString(MediaFormat.KEY_MIME)!!
    val codec = MediaCodec.createDecoderByType(mime)
    codec.configure(fmt, null, null, 0)
    codec.start()

    val sumSq = DoubleArray(totalSec + 1)
    val cnt = LongArray(totalSec + 1)
    val info = MediaCodec.BufferInfo()
    var inputDone = false
    var outputDone = false
    val totalUs = totalSec * 1_000_000L

    while (!outputDone) {
        if (!inputDone) {
            val inIdx = codec.dequeueInputBuffer(10_000)
            if (inIdx >= 0) {
                val inBuf = codec.getInputBuffer(inIdx)!!
                val size = extractor.readSampleData(inBuf, 0)
                if (size < 0) {
                    codec.queueInputBuffer(inIdx, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                    inputDone = true
                } else {
                    codec.queueInputBuffer(inIdx, 0, size, extractor.sampleTime, 0)
                    extractor.advance()
                }
            }
        }
        val outIdx = codec.dequeueOutputBuffer(info, 10_000)
        if (outIdx >= 0) {
            if (info.size > 0) {
                val outBuf = codec.getOutputBuffer(outIdx)!!
                outBuf.position(info.offset)
                outBuf.limit(info.offset + info.size)
                val sec = (info.presentationTimeUs / 1_000_000L).toInt().coerceIn(0, totalSec)
                val sb = outBuf.order(ByteOrder.nativeOrder()).asShortBuffer()
                val n = sb.remaining()
                var s = 0.0
                var i = 0
                while (i < n) {
                    val v = sb.get(i).toDouble()
                    s += v * v
                    i++
                }
                sumSq[sec] += s
                cnt[sec] += n.toLong()
                if (totalUs > 0) onProgress((info.presentationTimeUs.toFloat() / totalUs).coerceIn(0f, 1f))
            }
            codec.releaseOutputBuffer(outIdx, false)
            if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) outputDone = true
        }
    }
    codec.stop()
    codec.release()
    extractor.release()

    return FloatArray(totalSec + 1) { i ->
        if (cnt[i] > 0) sqrt(sumSq[i] / cnt[i]).toFloat() else 0f
    }
}

// Memilih detik mulai klip: jendela dengan suara paling ramai, tanpa saling tumpang tindih.
fun pickClips(energy: FloatArray, total: Int, clipLen: Int, count: Int): List<Int> {
    if (total <= clipLen) return listOf(0)
    val maxStart = total - clipLen
    if (energy.none { it > 0f }) {
        val n = maxOf(1, minOf(count, total / clipLen))
        return (0 until n).map { (it * total.toFloat() / n).toInt().coerceAtMost(maxStart) }
    }
    val prefix = DoubleArray(total + 1)
    for (i in 0 until total) {
        prefix[i + 1] = prefix[i] + (if (i < energy.size) energy[i].toDouble() else 0.0)
    }
    val blocked = BooleanArray(maxStart + 1)
    val result = mutableListOf<Int>()
    repeat(count) {
        var best = -1
        var bestScore = -1.0
        for (s in 0..maxStart) {
            if (blocked[s]) continue
            val sc = prefix[s + clipLen] - prefix[s]
            if (sc > bestScore) {
                bestScore = sc
                best = s
            }
        }
        if (best >= 0) {
            result.add(best)
            val from = maxOf(0, best - clipLen + 1)
            val to = minOf(maxStart, best + clipLen - 1)
            for (k in from..to) blocked[k] = true
        }
    }
    return result.sorted()
}

// Mode asli: memotong tanpa mengubah kualitas (tanpa re-encode).
fun trimClip(context: Context, uri: Uri, startSec: Int, endSec: Int, outFile: File) {
    val extractor = MediaExtractor()
    extractor.setDataSource(context, uri, null)
    val muxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
    val indexMap = HashMap<Int, Int>()
    var maxBuf = 1 shl 20
    for (i in 0 until extractor.trackCount) {
        val f = extractor.getTrackFormat(i)
        val mime = f.getString(MediaFormat.KEY_MIME) ?: continue
        if (mime.startsWith("video/") || mime.startsWith("audio/")) {
            extractor.selectTrack(i)
            indexMap[i] = muxer.addTrack(f)
            if (f.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                maxBuf = maxOf(maxBuf, f.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE))
            }
        }
    }
    val mmr = MediaMetadataRetriever()
    mmr.setDataSource(context, uri)
    val rotation = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
    mmr.release()
    muxer.setOrientationHint(rotation)
    muxer.start()

    val startUs = startSec * 1_000_000L
    val endUs = endSec * 1_000_000L
    extractor.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)

    val buf = ByteBuffer.allocate(maxBuf)
    val info = MediaCodec.BufferInfo()
    var baseUs = -1L
    while (true) {
        val size = extractor.readSampleData(buf, 0)
        if (size < 0) break
        val t = extractor.sampleTime
        if (t > endUs) break
        if (baseUs < 0) baseUs = t
        info.offset = 0
        info.size = size
        info.presentationTimeUs = maxOf(0L, t - baseUs)
        info.flags = if ((extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0)
            MediaCodec.BUFFER_FLAG_KEY_FRAME else 0
        val track = indexMap[extractor.sampleTrackIndex]
        if (track != null) muxer.writeSampleData(track, buf, info)
        extractor.advance()
    }
    muxer.stop()
    muxer.release()
    extractor.release()
}

// Jalur posisi horizontal fokus (-1 = tepi kiri, 0 = tengah, 1 = tepi kanan) sepanjang klip.
class FocusTrack(
    val times: LongArray,
    val xs: FloatArray,
    val found: Int,
    val total: Int
) {
    fun at(us: Long): Float {
        if (xs.isEmpty()) return 0f
        if (us <= times[0]) return xs[0]
        for (i in 1 until times.size) {
            if (us <= times[i]) {
                val span = (times[i] - times[i - 1]).toFloat()
                val f = if (span <= 0f) 1f else (us - times[i - 1]).toFloat() / span
                return xs[i - 1] + (xs[i] - xs[i - 1]) * f
            }
        }
        return xs[xs.size - 1]
    }
}

fun faceCenterNdc(rects: List<Rect>, bw: Int, winFrac: Float): Float? {
    if (rects.isEmpty()) return null
    var l = Int.MAX_VALUE
    var r = Int.MIN_VALUE
    for (b in rects) {
        l = minOf(l, b.left)
        r = maxOf(r, b.right)
    }
    val unionFrac = (r - l).toFloat() / bw
    val cx: Float = if (unionFrac <= winFrac * 0.9f) {
        (l + r) / 2f
    } else {
        val big = rects.maxByOrNull { it.width() * it.height() }!!
        big.exactCenterX()
    }
    return (cx / bw) * 2f - 1f
}

// Mendeteksi wajah pada cuplikan gambar klip, lalu menghaluskan posisinya.
fun detectFocus(
    context: Context, uri: Uri, startSec: Int, endSec: Int,
    dispW: Int, dispH: Int, winFrac: Float
): FocusTrack {
    val mmr = MediaMetadataRetriever()
    mmr.setDataSource(context, uri)
    val options = FaceDetectorOptions.Builder()
        .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
        .setMinFaceSize(0.05f)
        .build()
    val detector = FaceDetection.getClient(options)
    val step = if (endSec - startSec <= 30) 1 else 2
    val sw = 640
    val sh = maxOf(2, sw * dispH / dispW)

    val times = ArrayList<Long>()
    val raw = ArrayList<Float?>()
    var t = startSec
    while (t <= endSec) {
        val us = t * 1_000_000L
        var bmp: Bitmap? = null
        try {
            bmp = if (Build.VERSION.SDK_INT >= 27) {
                mmr.getScaledFrameAtTime(us, MediaMetadataRetriever.OPTION_CLOSEST, sw, sh)
            } else {
                mmr.getFrameAtTime(us, MediaMetadataRetriever.OPTION_CLOSEST)
            }
        } catch (e: Exception) {
        }
        var cx: Float? = null
        if (bmp != null) {
            try {
                val faces = Tasks.await(detector.process(InputImage.fromBitmap(bmp, 0)))
                cx = faceCenterNdc(faces.map { it.boundingBox }, bmp.width, winFrac)
            } catch (e: Exception) {
            }
        }
        times.add((t - startSec) * 1_000_000L)
        raw.add(cx)
        t += step
    }
    mmr.release()
    detector.close()

    val n = raw.size
    val found = raw.count { it != null }
    val first: Float = raw.firstOrNull { it != null } ?: 0f
    val filled = FloatArray(n)
    var cur = first
    for (i in 0 until n) {
        val v = raw[i]
        if (v != null) cur = v
        filled[i] = cur
    }
    val smooth = FloatArray(n) { i ->
        var s = 0f
        var c = 0
        for (k in maxOf(0, i - 2)..minOf(n - 1, i + 2)) {
            s += filled[k]
            c++
        }
        s / c
    }
    return FocusTrack(times.toLongArray(), smooth, found, n)
}

// Mode vertikal 9:16 (720x1280). fitMode=true -> muat penuh dengan bar hitam.
// fitMode=false -> bingkai 9:16 mengikuti wajah/orang.
@androidx.annotation.OptIn(UnstableApi::class)
suspend fun exportVertical(
    context: Context, uri: Uri, startSec: Int, endSec: Int, outFile: File, fitMode: Boolean
): String {
    if (outFile.exists()) outFile.delete()
    val (dw, dh) = displaySize(context, uri)
    val winFrac = (dh * 9f / 16f) / dw
    val videoEffects = ArrayList<Effect>()
    var note: String

    if (fitMode) {
        videoEffects.add(
            Presentation.createForWidthAndHeight(720, 1280, Presentation.LAYOUT_SCALE_TO_FIT)
        )
        note = "muat penuh"
    } else if (winFrac >= 0.99f) {
        videoEffects.add(
            Presentation.createForWidthAndHeight(720, 1280, Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP)
        )
        note = "video sudah vertikal"
    } else {
        val track = try {
            detectFocus(context, uri, startSec, endSec, dw, dh, winFrac)
        } catch (e: Exception) {
            FocusTrack(longArrayOf(0L), floatArrayOf(0f), 0, 0)
        }
        val sx = 1f / winFrac
        val limit = 1f - 1f / sx
        videoEffects.add(object : MatrixTransformation {
            override fun getMatrix(presentationTimeUs: Long): Matrix {
                val fx = track.at(presentationTimeUs).coerceIn(-limit, limit)
                val m = Matrix()
                m.setScale(sx, 1f)
                m.preTranslate(-fx, 0f)
                return m
            }
        })
        videoEffects.add(
            Presentation.createForWidthAndHeight(720, 1280, Presentation.LAYOUT_STRETCH_TO_FIT)
        )
        note = if (track.found > 0) "orang terdeteksi ${track.found}/${track.total}"
        else "orang tidak terdeteksi, fokus di tengah"
    }

    withContext(Dispatchers.Main) {
        suspendCancellableCoroutine<Unit> { cont ->
            val clip = MediaItem.ClippingConfiguration.Builder()
                .setStartPositionMs(startSec * 1000L)
                .setEndPositionMs(endSec * 1000L)
                .build()
            val mediaItem = MediaItem.Builder()
                .setUri(uri)
                .setClippingConfiguration(clip)
                .build()
            val effects = Effects(listOf(), videoEffects)
            val edited = EditedMediaItem.Builder(mediaItem).setEffects(effects).build()
            val transformer = Transformer.Builder(context)
                .setVideoMimeType(MimeTypes.VIDEO_H264)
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
            transformer.start(edited, outFile.absolutePath)
        }
    }
    return note
}

fun saveToGallery(context: Context, file: File, name: String): String {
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
            return "Galeri (folder Movies/KlipOtomatis)"
        }
    }
    val dir = context.getExternalFilesDir(Environment.DIRECTORY_MOVIES)!!
    val dest = File(dir, name)
    file.copyTo(dest, true)
    file.delete()
    return dir.absolutePath
}

@Composable
fun ClipScreen() {
    val context = LocalContext.current
    Contexts.holder = context.applicationContext
    val scope = rememberCoroutineScope()
    var videoUri by remember { mutableStateOf<Uri?>(null) }
    var clipLen by remember { mutableStateOf(30) }
    var clipCount by remember { mutableStateOf(5) }
    var mode by remember { mutableStateOf(1) }
    var busy by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf(0f) }
    var status by remember { mutableStateOf("Pilih video panjang untuk dipotong jadi klip.") }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            videoUri = uri
            status = "Video dipilih. Atur pilihan, lalu tekan Buat Klip."
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text("Klip Otomatis", style = MaterialTheme.typography.headlineMedium)

        Button(
            enabled = !busy,
            modifier = Modifier.fillMaxWidth(),
            onClick = { picker.launch("video/*") }
        ) { Text(if (videoUri == null) "Pilih Video" else "Ganti Video") }

        Text("Durasi tiap klip (detik)", style = MaterialTheme.typography.titleSmall)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(15, 30, 60, 90).forEach { v ->
                FilterChip(
                    selected = clipLen == v,
                    onClick = { if (!busy) clipLen = v },
                    label = { Text("${v}s") }
                )
            }
        }

        Text("Jumlah klip", style = MaterialTheme.typography.titleSmall)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(3, 5, 8, 10).forEach { v ->
                FilterChip(
                    selected = clipCount == v,
                    onClick = { if (!busy) clipCount = v },
                    label = { Text("$v") }
                )
            }
        }

        Text("Format hasil", style = MaterialTheme.typography.titleSmall)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = mode == 1,
                                onClick = { if (!busy) mode = 1 },
                label = { Text("Vertikal 9:16 - ikuti orang") }
            )
            FilterChip(
                selected = mode == 2,
                onClick = { if (!busy) mode = 2 },
                label = { Text("Vertikal 9:16 - muat penuh (bar hitam)") }
            )
            FilterChip(
                selected = mode == 0,
                onClick = { if (!busy) mode = 0 },
                label = { Text("Asli 16:9 (cepat, kualitas tetap)") }
            )
        }
        
        Text("Kualitas hasil (mode vertikal)", style = MaterialTheme.typography.titleSmall)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = QualitySetting.level == 0,
                onClick = { if (!busy) QualitySetting.level = 0 },
                label = { Text("Standar 720p (cepat, file kecil)") }
            )
            FilterChip(
                selected = QualitySetting.level == 1,
                onClick = { if (!busy) QualitySetting.level = 1 },
                label = { Text("Tinggi 1080p (disarankan)") }
            )
            FilterChip(
                selected = QualitySetting.level == 2,
                onClick = { if (!busy) QualitySetting.level = 2 },
                label = { Text("Maksimal 1080p (bitrate tinggi, file besar)") }
            )
        }

        Button(
            enabled = videoUri != null && !busy,
            modifier = Modifier.fillMaxWidth(),
            onClick = {
                busy = true
                progress = 0f
                scope.launch {
                    try {
                        val uri = videoUri!!
                        val message = withContext(Dispatchers.IO) {
                            val total = videoDurationSec(context, uri)
                            if (total <= 0) throw Exception("Durasi video tidak terbaca")
                            status = "Menganalisis suara... (bisa beberapa menit untuk video panjang)"
                            val energy = try {
                                analyzeLoudness(context, uri, total) { progress = it }
                            } catch (e: Exception) {
                                FloatArray(0)
                            }
                            val starts = pickSmart(context, uri, energy, total, clipLen, clipCount) { status = it }
                            var where = ""
                            val lines = StringBuilder()
                            starts.forEachIndexed { i, s ->
                                status = if (mode == 1)
                                    "Mencari orang & memotong klip ${i + 1} dari ${starts.size}... (agak lama)"
                                else "Memotong klip ${i + 1} dari ${starts.size}..."
                                progress = i.toFloat() / starts.size
                                val end = SmartEnds.map[s] ?: minOf(s + clipLen, total)
                                val tmp = File(context.cacheDir, "klip_$i.mp4")
                                var extra = ""
                                if (mode == 0) {
                                    trimClip(context, uri, s, end, tmp)
                                } else {
                                    extra = exportSpeakerCrop(context, uri, s, end, tmp, mode == 2)
                                }
                                val size = videoInfo(tmp)
                                where = saveToGallery(
                                    context, tmp,
                                    "klip_${System.currentTimeMillis()}_${i + 1}.mp4"
                                )
                                val detail = if (extra.isNotEmpty()) "$size, $extra" else size
                                lines.append("Klip ${i + 1}: ${timeText(s)} - ${timeText(end)} [$detail]\n")
                            }
                            val note = if (energy.none { it > 0f })
                                "\n(Suara tidak terbaca, klip dibagi rata.)" else ""
                            "Selesai! ${starts.size} klip tersimpan di:\n$where\n\n$lines$note"
                        }
                        status = message
                        progress = 1f
                    } catch (e: Exception) {
                        status = "Gagal: ${e.message}"
                    } finally {
                        busy = false
                    }
                }
            }
        ) { Text(if (busy) "Memproses..." else "Buat Klip") }

        if (busy) LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())

        Text(status, style = MaterialTheme.typography.bodyMedium)
    }
}
