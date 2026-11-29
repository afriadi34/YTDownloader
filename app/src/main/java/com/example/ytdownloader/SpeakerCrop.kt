package com.example.ytdownloader

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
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

class CropTrack(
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

// Mendeteksi wajah terbesar tiap 1 detik: posisi (x,y) dan zoom yang pas.
fun detectCrop(
    context: Context, uri: Uri, startSec: Int, endSec: Int, dispW: Int, dispH: Int
): CropTrack {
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
        z[i] = if (h == null || h <= 0f) 1f else (0.26f / h).coerceIn(1f, 2f)
    }

    // Tandai titik "potong cepat" saat fokus berpindah jauh.
    val cut = BooleanArray(n)
    for (i in 1 until n) {
        if (abs(x[i] - x[i - 1]) > 0.35f || abs(z[i] - z[i - 1]) > 0.5f) cut[i] = true
    }

    // Haluskan gerakan kecil, tapi tidak melewati titik potong.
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
    return CropTrack(times.toLongArray(), sx, sy, sz, cut, found, n)
}

// Vertikal 9:16 (720x1280) penuh layar, tanpa bar hitam, mengikuti wajah.
@androidx.annotation.OptIn(UnstableApi::class)
suspend fun exportSpeakerCrop(
    context: Context, uri: Uri, startSec: Int, endSec: Int, outFile: File, unused: Boolean
): String {
    if (outFile.exists()) outFile.delete()
    val (dw, dh) = displaySize(context, uri)
    val winFrac = (dh * 9f / 16f) / dw
    val videoEffects = ArrayList<Effect>()
    val note: String

    if (winFrac >= 0.99f) {
        videoEffects.add(
            Presentation.createForWidthAndHeight(QualitySetting.w(), QualitySetting.h(), Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP)
        )
        note = "video sudah vertikal"
    } else {
        val track = withContext(Dispatchers.IO) {
            try {
                detectCrop(context, uri, startSec, endSec, dw, dh)
            } catch (e: Exception) {
                CropTrack(
                    longArrayOf(0L), floatArrayOf(0f), floatArrayOf(0f),
                    floatArrayOf(1f), booleanArrayOf(false), 0, 0
                )
            }
        }
        videoEffects.add(object : MatrixTransformation {
            override fun getMatrix(presentationTimeUs: Long): Matrix {
                val v = track.at(presentationTimeUs)
                val zoom = v[2]
                val sx = zoom / winFrac
                val sy = zoom
                val limX = 1f - 1f / sx
                val limY = 1f - 1f / sy
                val fx = v[0].coerceIn(-limX, limX)
                val fy = (v[1] - 0.12f / sy).coerceIn(-limY, limY)
                val m = Matrix()
                m.setScale(sx, sy)
                m.preTranslate(-fx, -fy)
                return m
            }
        })
        videoEffects.add(
            Presentation.createForWidthAndHeight(QualitySetting.w(), QualitySetting.h(), Presentation.LAYOUT_STRETCH_TO_FIT)
        )
        val cuts = track.cut.count { it }
        note = if (track.found > 0)
            "orang terdeteksi ${track.found}/${track.total}, $cuts pindah fokus"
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
            transformer.start(edited, outFile.absolutePath)
        }
    }
    return note
}
