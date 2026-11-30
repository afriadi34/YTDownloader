package com.example.ytdownloader

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.Face
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs

object FocusConfig {
    var targetX by mutableStateOf<Float?>(null)
    var label by mutableStateOf("Otomatis (wajah terbesar)")
}

fun faceNdcX(f: Face, bw: Int): Float = (f.boundingBox.exactCenterX() / bw) * 2f - 1f

// Memilih wajah yang diikuti: terbesar (otomatis) atau yang paling dekat dengan posisi pilihan.
fun pickFace(faces: List<Face>, bw: Int): Face? {
    if (faces.isEmpty()) return null
    val t = FocusConfig.targetX
    if (t == null) {
        return faces.maxByOrNull { it.boundingBox.width() * it.boundingBox.height() }
    }
    val best = faces.minByOrNull { abs(faceNdcX(it, bw) - t) } ?: return null
    return if (abs(faceNdcX(best, bw) - t) <= 0.5f) best else null
}

class FaceChoice(val image: Bitmap, val xs: List<Float>)

suspend fun loadFaceChoice(context: Context, uri: Uri, sec: Int): FaceChoice? =
    withContext(Dispatchers.IO) {
        val mmr = MediaMetadataRetriever()
        try {
            mmr.setDataSource(context, uri)
            val (dw, dh) = displaySize(context, uri)
            val sw = 720
            val sh = maxOf(2, sw * dh / dw)
            val bmp = grabFrameSmart(mmr, sec, sw, sh) ?: return@withContext null
            val options = FaceDetectorOptions.Builder()
                .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
                .setMinFaceSize(0.05f)
                .build()
            val det = FaceDetection.getClient(options)
            val faces: List<Face> = try {
                Tasks.await(det.process(InputImage.fromBitmap(bmp, 0)))
            } catch (e: Exception) {
                emptyList()
            }
            det.close()
            val sorted = faces.sortedBy { it.boundingBox.exactCenterX() }
            val copy = bmp.copy(Bitmap.Config.ARGB_8888, true) ?: return@withContext null
            val canvas = Canvas(copy)
            val box = Paint(Paint.ANTI_ALIAS_FLAG)
            box.style = Paint.Style.STROKE
            box.strokeWidth = copy.width * 0.006f
            box.color = 0xFF25D9C8.toInt()
            val dot = Paint(Paint.ANTI_ALIAS_FLAG)
            dot.color = 0xFF25D9C8.toInt()
            val txt = Paint(Paint.ANTI_ALIAS_FLAG)
            txt.color = Color.BLACK
            txt.textSize = copy.width * 0.055f
            txt.isFakeBoldText = true
            txt.textAlign = Paint.Align.CENTER
            val xs = ArrayList<Float>()
            sorted.forEachIndexed { i, f ->
                val b = f.boundingBox
                canvas.drawRect(
                    b.left.toFloat(), b.top.toFloat(), b.right.toFloat(), b.bottom.toFloat(), box
                )
                val r = copy.width * 0.04f
                val cx = b.left + r
                val cy = b.top + r
                canvas.drawCircle(cx, cy, r, dot)
                canvas.drawText("${i + 1}", cx, cy + txt.textSize * 0.35f, txt)
                xs.add(faceNdcX(f, copy.width))
            }
            FaceChoice(copy, xs)
        } catch (e: Exception) {
            null
        } finally {
            mmr.release()
        }
    }
