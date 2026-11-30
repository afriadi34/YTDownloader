package com.example.ytdownloader

import android.content.Context
import android.graphics.Matrix
import android.media.MediaMetadataRetriever
import android.net.Uri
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
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.abs

class AspTrack(
    val times: LongArray,
    val xs: FloatArray,
    val ys: FloatArray,
    val zs: FloatArray,
    val cut: BooleanArray,
    val found: Int,
    val total: Int
) {
    fun at(us: Long): FloatArray {
        val n = times.size
        if (n == 0) return floatArrayOf(0f, 0f, 1f)
        if (us <= times[0]) return floatArrayOf(xs[0], ys[0], zs[0])
        for (i in 1 until n) {
            if (us < times[i]) {
                if (cut[i]) return floatArrayOf(xs[i - 1], ys[i - 1], zs[i - 1])
                val span = (times[i] - times[i - 1]).toFloat()
                val f = if (span <= 0f) 1f else (us - times[i - 1]).toFloat() / span
                return floatArrayOf(
                    xs[i - 1] + (xs[i] - xs[i - 1]) * f,
                    ys[i - 1] + (ys[i] - ys[i - 1]) * f,
                    zs[i - 1] + (zs[i] - zs[i - 1]) * f
                )
            }
        }
        return floatArrayOf(xs[n - 1], ys[n - 1], zs[n - 1])
    }
}

// Mencari area gambar sebenarnya (tanpa bar hitam bawaan). Hasil: [kiri, atas, kanan, bawah] skala 0..1.
fun aspComputeRect(mmr: MediaMetadataRetriever, startSec: Int, endSec: Int, dw: Int, dh: Int): FloatArray {
    val full = floatArrayOf(0f, 0f, 1f, 1f)
    val sw = 270
    val sh = maxOf(2, sw * dh / dw)
    var rowDark: BooleanArray? = null
    var colDark: BooleanArray? = null
    val secs = listOf(startSec, (startSec + endSec) / 2, endSec)
    for (sec in secs) {
        val bmp = grabFrameSmart(mmr, sec, sw, sh) ?: continue
        val w = bmp.width
        val h = bmp.height
        val px = IntArray(w * h)
        bmp.getPixels(px, 0, w, 0, 0, w, h)
        val rd = BooleanArray(h)
        val cd = BooleanArray(w)
        val colSum = LongArray(w)
        for (y in 0 until h) {
            var rs = 0L
            for (x in 0 until w) {
                val p = px[y * w + x]
                val l = (((p shr 16) and 255) * 3 + ((p shr 8) and 255) * 6 + (p and 255)) / 10
                rs += l.toLong()
                colSum[x] += l.toLong()
            }
            rd[y] = (rs / w) < 20
        }
        for (x in 0 until w) cd[x] = (colSum[x] / h) < 20
        val prevR = rowDark
        val prevC = colDark
        if (prevR == null || prevC == null || prevR.size != h || prevC.size != w) {
            rowDark = rd
            colDark = cd
        } else {
            for (i in 0 until h) prevR[i] = prevR[i] && rd[i]
            for (i in 0 until w) prevC[i] = prevC[i] && cd[i]
        }
    }
    val rdk = rowDark ?: return full
    val cdk = colDark ?: return full
    val h = rdk.size
    val w = cdk.size
    var top = 0
    while (top < h && rdk[top]) top++
    var bot = h - 1
    while (bot >= 0 && rdk[bot]) bot--
    var left = 0
    while (left < w && cdk[left]) left++
    var right = w - 1
    while (right >= 0 && cdk[right]) right--
    if (top >= bot || left >= right) return full
    if (top > 0) top += 2
    if (bot < h - 1) bot -= 2
    if (left > 0) left += 2
    if (right < w - 1) right -= 2
    if ((bot - top) < h * 0.25f || (right - left) < w * 0.25f) return full
    return floatArrayOf(
        left.toFloat() / w,
        top.toFloat() / h,
        (right + 1).toFloat() / w,
        (bot + 1).toFloat() / h
    )
}

fun aspContentRect(context: Context, uri: Uri, startSec: Int, endSec: Int, dw: Int, dh: Int): FloatArray {
    val mmr = MediaMetadataRetriever()
    return try {
        mmr.setDataSource(context, uri)
        aspComputeRect(mmr, startSec, endSec, dw, dh)
    } catch (e: Exception) {
        floatArrayOf(0f, 0f, 1f, 1f)
    } finally {
        mmr.release()
    }
}

// Mendeteksi wajah terbesar tiap 1 detik: posisi (x,y) dan zoom yang pas.
fun aspDetect(
    context: Context, uri: Uri, startSec: Int, endSec: Int, dispW: Int, dispH: Int,
    zoomK: Float, maxZoom: Float
): AspTrack {
    val mmr = MediaMetadataRetriever()
    mmr.setDataSource(context, uri)
    val options = FaceDetectorOptions.Builder()
        .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
        .setMinFaceSize(0.05f)
        .build()
    val detector = FaceDetection.getClient(options)
    val sw = 640
    val sh = maxOf(2, sw * dispH / dispW)

    val times = ArrayList<Long>()
    val rx = ArrayList<Float?>()
    val ry = ArrayList<Float?>()
    val rh = ArrayList<Float?>()

    var t = startSec
    while (t <= endSec) {
        val bmp = grabFrameSmart(mmr, t, sw, sh)
        var fx: Float? = null
        var fy: Float? = null
        var fh: Float? = null
        if (bmp != null) {
            try {
                val faces = Tasks.await(detector.process(InputImage.fromBitmap(bmp, 0)))
                val big = faces.maxByOrNull { it.boundingBox.width() * it.boundingBox.height() }
                if (big != null) {
                    val b = big.boundingBox
                    fx = (b.exactCenterX() / bmp.width) * 2f - 1f
                    fy = 1f - (b.exactCenterY() / bmp.height) * 2f
                    fh = b.height().toFloat() / bmp.height
                }
            } catch (e: Exception) {
            }
        }
        times.add((t - startSec) * 1_000_000L)
        rx.add(fx)
        ry.add(fy)
        rh.add(fh)
        t += 1
    }
    mmr.release()
    detector.close()

    val n = rx.size
    val found = rx.count { it != null }
    val x = FloatArray(n)
    val y = FloatArray(n)
    val z = FloatArray(n)
    var lastX = rx.firstOrNull { it != null } ?: 0f
    var lastY = ry.firstOrNull { it != null } ?: 0f
    var lastH: Float? = rh.firstOrNull { it != null }
    for (i in 0 until n) {
        val cx = rx[i]
        val cy = ry[i]
        val ch = rh[i]
        if (cx != null) lastX = cx
        if (cy != null) lastY = cy
        if (ch != null) lastH = ch
        x[i] = lastX
        y[i] = lastY
        val h = lastH
        z[i] = if (h == null || h <= 0f) 1f else (zoomK / h).coerceIn(1f, maxZoom)
    }

    val cut = BooleanArray(n)
    for (i in 1 until n) {
        if (abs(x[i] - x[i - 1]) > 0.35f || abs(z[i] - z[i - 1]) > 0.5f) cut[i] = true
    }

    val sx = FloatArray(n)
    val sy = FloatArray(n)
    val sz = FloatArray(n)
    for (i in 0 until n) {
        var ax = x[i]
        var ay = y[i]
        var az = z[i]
        var c = 1
        if (i > 0 && !cut[i]) {
            ax += x[i - 1]
            ay += y[i - 1]
            az += z[i - 1]
            c++
        }
        if (i < n - 1 && !cut[i + 1]) {
            ax += x[i + 1]
            ay += y[i + 1]
            az += z[i + 1]
            c++
        }
        sx[i] = ax / c
        sy[i] = ay / c
        sz[i] = az / c
    }
    return AspTrack(times.toLongArray(), sx, sy, sz, cut, found, n)
}

// aspectIndex: 0 = 9:16, 1 = 1:1, 2 = 4:5. Penuh layar, tanpa bar hitam, mengikuti wajah.
@androidx.annotation.OptIn(UnstableApi::class)
suspend fun exportAspect(
    context: Context, uri: Uri, startSec: Int, endSec: Int, outFile: File, aspectIndex: Int
): String {
    if (outFile.exists()) outFile.delete()
    val (dw, dh) = displaySize(context, uri)
    val dwf = dw.toFloat()
    val dhf = dh.toFloat()

    val aw = if (aspectIndex == 1) 1 else if (aspectIndex == 2) 4 else 9
    val ah = if (aspectIndex == 1) 1 else if (aspectIndex == 2) 5 else 16
    val ow = if (QualitySetting.level == 0) 720 else 1080
    val oh = ow * ah / aw
    val target = if (aspectIndex == 1) 0.36f else if (aspectIndex == 2) 0.30f else 0.26f
    val ratio = aw.toFloat() / ah.toFloat()

    val rect = withContext(Dispatchers.IO) {
        aspContentRect(context, uri, startSec, endSec, dw, dh)
    }
    val cl = rect[0] * 2f - 1f
    val cr = rect[2] * 2f - 1f
    val ct = 1f - rect[1] * 2f
    val cb = 1f - rect[3] * 2f
    val cw = (rect[2] - rect[0]) * dwf
    val ch = (rect[3] - rect[1]) * dhf

    val baseW: Float
    val baseH: Float
    if (cw / ch >= ratio) {
        baseH = ch
        baseW = ch * ratio
    } else {
        baseW = cw
        baseH = cw / ratio
    }
    val zoomK = target * baseH / dhf
    val maxZoom = (baseH / (0.5f * oh)).coerceIn(1f, 2f)
    val hasBars = rect[0] > 0.005f || rect[1] > 0.005f || rect[2] < 0.995f || rect[3] < 0.995f

    val track = withContext(Dispatchers.IO) {
        try {
            aspDetect(context, uri, startSec, endSec, dw, dh, zoomK, maxZoom)
        } catch (e: Exception) {
            AspTrack(
                longArrayOf(0L), floatArrayOf((cl + cr) / 2f), floatArrayOf(0f),
                floatArrayOf(1f), booleanArrayOf(false), 0, 0
            )
        }
    }

    val videoEffects = ArrayList<Effect>()
    videoEffects.add(object : MatrixTransformation {
        override fun getMatrix(presentationTimeUs: Long): Matrix {
            val v = track.at(presentationTimeUs)
            val zoom = v[2]
            val hx = (baseW / zoom) / dwf
            val hy = (baseH / zoom) / dhf
            val minX = cl + hx
            val maxX = cr - hx
            val fx = if (minX >= maxX) (cl + cr) / 2f else v[0].coerceIn(minX, maxX)
            val minY = cb + hy
            val maxY = ct - hy
            val wantY = v[1] - 0.12f * hy
            val fy = if (minY >= maxY) (cb + ct) / 2f else wantY.coerceIn(minY, maxY)
            val m = Matrix()
            m.setScale(1f / hx, 1f / hy)
            m.preTranslate(-fx, -fy)
            return m
        }
    })
        videoEffects.add(
        Presentation.createForWidthAndHeight(ow, oh, Presentation.LAYOUT_STRETCH_TO_FIT)
    )
    videoEffects.addAll(buildFilterEffects())
    val overlayFx = buildOverlayEffect(context, ow, oh)
    if (overlayFx != null) videoEffects.add(overlayFx)
    val speedFx = buildSpeedEffect()
    if (speedFx != null) videoEffects.add(speedFx)

    val faceNote = if (track.found > 0)
        "orang terdeteksi ${track.found}/${track.total}, ${track.cut.count { it }} pindah fokus"
    else "orang tidak terdeteksi, fokus di tengah"
    var note = "rasio $aw:$ah, $faceNote"
    if (hasBars) note += ", bar hitam sumber dibuang"
    if (baseH < 700f) note += ", resolusi sumber rendah (${baseH.toInt()}p)"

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
            val effects = Effects(buildAudioProcessorsPlus(startSec, endSec), videoEffects)
            val edited = EditedMediaItem.Builder(mediaItem).setEffects(effects).build()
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
            val musicComp = buildMusicComposition(context, edited, startSec, endSec)
if (musicComp != null) {
    transformer.start(musicComp, outFile.absolutePath)
} else {
    transformer.start(edited, outFile.absolutePath)
}
        }
    }
    return note
}
