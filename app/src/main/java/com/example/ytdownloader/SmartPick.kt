package com.example.ytdownloader

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import kotlin.math.sqrt

object SmartEnds {
    val map = HashMap<Int, Int>()
    val score = HashMap<Int, Float>()
}

class Cand(val start: Int, val score: Float)

fun percentileOf(values: FloatArray, p: Float): Float {
    if (values.isEmpty()) return 0f
    val sorted = values.sortedArray()
    val idx = ((sorted.size - 1) * p).toInt().coerceIn(0, sorted.size - 1)
    return sorted[idx]
}

// Memilih momen yang berpotensi ramai: lonjakan suara, banyak bicara, dinamis, ada orang.
fun pickSmart(
    context: Context, uri: Uri, energy: FloatArray, total: Int, clipLen: Int, count: Int,
    onStatus: (String) -> Unit
): List<Int> {
    SmartEnds.map.clear()
    SmartEnds.score.clear()
    if (total <= clipLen) {
        SmartEnds.map[0] = total
        return listOf(0)
    }
    val maxStart = total - clipLen
    if (energy.none { it > 0f }) {
        val m = maxOf(1, minOf(count, total / clipLen))
        return (0 until m).map { (it * total.toFloat() / m).toInt().coerceAtMost(maxStart) }
    }

    val n = total
    val e = FloatArray(n) { i -> if (i < energy.size) energy[i] else 0f }
    val es = FloatArray(n) { i ->
        var s = 0f
        var c = 0
        for (k in maxOf(0, i - 1)..minOf(n - 1, i + 1)) {
            s += e[k]
            c++
        }
        s / c
    }
    val med = percentileOf(es, 0.5f)
    val p90 = percentileOf(es, 0.9f)

    val pre = DoubleArray(n + 1)
    for (i in 0 until n) pre[i + 1] = pre[i] + es[i]
    val peak = FloatArray(n)
    val active = FloatArray(n)
    for (i in 0 until n) {
        val a = maxOf(0, i - 20)
        val b = minOf(n, i + 21)
        val base = ((pre[b] - pre[a]) / (b - a)).toFloat()
        val excite = (es[i] / maxOf(base, 0.001f)).coerceIn(0f, 3f) / 3f
        val loud = (es[i] / maxOf(p90, 0.001f)).coerceIn(0f, 1.5f) / 1.5f
        peak[i] = 0.6f * excite + 0.4f * loud
        active[i] = if (es[i] > 0.45f * med) 1f else 0f
    }

    val topK = maxOf(3, clipLen / 5)
    val scores = FloatArray(maxStart + 1)
    val buf = FloatArray(clipLen)
    for (s in 0..maxStart) {
        var act = 0f
        var sum = 0f
        var sumSq = 0f
        for (j in 0 until clipLen) {
            val idx = minOf(n - 1, s + j)
            buf[j] = peak[idx]
            act += active[idx]
            sum += es[idx]
            sumSq += es[idx] * es[idx]
        }
        buf.sort()
        var top = 0f
        for (j in 0 until topK) top += buf[clipLen - 1 - j]
        top /= topK
        val actFrac = act / clipLen
        val mean = sum / clipLen
        val variance = maxOf(0f, sumSq / clipLen - mean * mean)
        val dyn = if (mean > 0.0001f) (sqrt(variance) / mean).coerceIn(0f, 1.5f) / 1.5f else 0f
        var hook = 0f
        val hn = minOf(3, clipLen)
        for (j in 0 until hn) hook += active[minOf(n - 1, s + j)]
        hook /= hn
        var sc = 0.40f * top + 0.20f * actFrac + 0.15f * dyn + 0.10f * hook
        if (actFrac < 0.5f) sc *= 0.5f
        scores[s] = sc
    }

    // Kumpulkan kandidat terbaik yang tidak saling tumpang tindih.
        val wanted = minOf(count + maxOf(4, count / 2), 50)
    val blocked = BooleanArray(maxStart + 1)
    val cands = ArrayList<Cand>()
    for (round in 0 until wanted) {
        var best = -1
        var bestScore = -1f
        for (s in 0..maxStart) {
            if (blocked[s]) continue
            if (scores[s] > bestScore) {
                bestScore = scores[s]
                best = s
            }
        }
        if (best >= 0) {
            cands.add(Cand(best, bestScore))
            val from = maxOf(0, best - clipLen + 1)
            val to = minOf(maxStart, best + clipLen - 1)
            for (q in from..to) blocked[q] = true
        }
    }

    // Bonus untuk kandidat yang ada orangnya di layar.
    onStatus("Memilih momen terbaik... (memeriksa ${cands.size} kandidat)")
    val faceScore = FloatArray(cands.size)
    try {
        val (dw, dh) = displaySize(context, uri)
        val sw = 320
        val sh = maxOf(2, sw * dh / dw)
        val mmr = MediaMetadataRetriever()
        mmr.setDataSource(context, uri)
        val det = FaceDetection.getClient(
            FaceDetectorOptions.Builder()
                .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
                .setMinFaceSize(0.08f)
                .build()
        )
                val samples = if (cands.size > 20) 2 else 4
        for (ci in 0 until cands.size) {
            var hit = 0
            for (q in 0 until samples) {
                val sec = cands[ci].start + (clipLen * (q + 0.5f) / samples).toInt()
                val bmp = grabFrameSmart(mmr, minOf(sec, total), sw, sh) ?: continue
                try {
                    val faces = Tasks.await(det.process(InputImage.fromBitmap(bmp, 0)))
                    if (faces.isNotEmpty()) hit++
                } catch (ex: Exception) {
                }
            }
            faceScore[ci] = hit.toFloat() / samples
        }
        det.close()
        mmr.release()
    } catch (ex: Exception) {
    }

    val order = cands.indices
        .sortedByDescending { cands[it].score + 0.15f * faceScore[it] }
        .take(count)
    val chosen = order.map { cands[it].start }.sorted()
    val rawScore = HashMap<Int, Float>()
    for (ci in order) rawScore[cands[ci].start] = cands[ci].score + 0.15f * faceScore[ci]

    // Geser awal/akhir ke jeda bicara supaya tidak terpotong di tengah kalimat.
    val radius = if (clipLen <= 20) 2 else 3
    val lowCut = 0.6f * med
    val result = ArrayList<Int>()
    var lastEnd = 0
    for (s0 in chosen) {
        var st = s0
        var bestV = Float.MAX_VALUE
        for (j in maxOf(0, s0 - radius)..minOf(n - 1, s0 + radius)) {
            if (es[j] < bestV) {
                bestV = es[j]
                st = j + 1
            }
        }
        if (bestV > lowCut) st = s0
        if (st < lastEnd) st = lastEnd
        st = st.coerceIn(0, maxStart)

        val e0 = minOf(total, st + clipLen)
        var en = e0
        var bestE = Float.MAX_VALUE
        for (j in maxOf(st + clipLen / 2, e0 - radius)..minOf(n - 1, e0 + radius)) {
            if (es[j] < bestE) {
                bestE = es[j]
                en = j + 1
            }
        }
        if (bestE > lowCut) en = e0
        en = en.coerceIn(st + clipLen / 2, total)

        SmartEnds.map[st] = en
        SmartEnds.score[st] = rawScore[s0] ?: 0f
        result.add(st)
        lastEnd = en
    }
    return if (result.isEmpty()) chosen else result
}

fun grabFrameSmart(mmr: MediaMetadataRetriever, sec: Int, sw: Int, sh: Int): android.graphics.Bitmap? {
    return try {
        if (android.os.Build.VERSION.SDK_INT >= 27) {
            mmr.getScaledFrameAtTime(sec * 1_000_000L, MediaMetadataRetriever.OPTION_CLOSEST, sw, sh)
        } else {
            mmr.getFrameAtTime(sec * 1_000_000L, MediaMetadataRetriever.OPTION_CLOSEST)
        }
    } catch (e: Exception) {
        null
    }
}
