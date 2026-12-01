package com.example.ytdownloader

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.LruCache
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

fun xOfMs(ms: Long, winStart: Long, win: Long, w: Float): Float {
    return ((ms - winStart).toFloat() / win.toFloat()) * w
}

fun msOfX(x: Float, winStart: Long, win: Long, w: Float): Long {
    val cx = x.coerceIn(0f, w)
    return winStart + (cx / w * win.toFloat()).toLong()
}

// ---------------------------------------------------------------------------
// Thumbnail: satu retriever per video, dikunci agar aman antar-coroutine,
// hasil di-cache (LruCache ~48 MB) supaya tidak diambil ulang saat digeser.
// ---------------------------------------------------------------------------

private object ThumbCache {
    private val cache = object : LruCache<String, Bitmap>(48 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }

    fun get(key: String): Bitmap? = cache.get(key)
    fun put(key: String, bmp: Bitmap) {
        cache.put(key, bmp)
    }
}

class ThumbSource(context: Context, private val uri: Uri) {
    private val mmr = MediaMetadataRetriever().apply {
        try {
            setDataSource(context, uri)
        } catch (_: Exception) {
        }
    }
    private val lock = Mutex()

    suspend fun frame(ms: Long, wPx: Int, hPx: Int): Bitmap? {
        val key = "$uri#$ms#$hPx"
        ThumbCache.get(key)?.let { return it }
        return withContext(Dispatchers.IO) {
            lock.withLock {
                ThumbCache.get(key) ?: try {
                    val raw = mmr.getFrameAtTime(
                        ms * 1000L,
                        MediaMetadataRetriever.OPTION_CLOSEST_SYNC
                    )
                    if (raw == null) {
                        null
                    } else {
                        val sc = max(wPx.toFloat() / raw.width, hPx.toFloat() / raw.height)
                        val sw = max(wPx, (raw.width * sc).toInt())
                        val sh = max(hPx, (raw.height * sc).toInt())
                        val scaled = Bitmap.createScaledBitmap(raw, sw, sh, true)
                        if (scaled !== raw) raw.recycle()
                        val out = Bitmap.createBitmap(
                            scaled, (sw - wPx) / 2, (sh - hPx) / 2, wPx, hPx
                        )
                        ThumbCache.put(key, out)
                        out
                    }
                } catch (_: Exception) {
                    null
                }
            }
        }
    }

    fun release() {
        try {
            mmr.release()
        } catch (_: Exception) {
        }
    }
}

// Garis waktu: thumbnail video di belakang, bagian dibuang digelapkan,
// bagian dipertahankan diberi bingkai tosca, titik pisah putih, posisi kuning.
// Posisi dibaca lewat posProvider di dalam gambar, jadi hanya menggambar ulang.
//
// Parameter baru `uri` (opsional). Kalau null, tampil tanpa thumbnail.
@Composable
fun SegTimeline(
    totalMs: Long,
    segs: List<EdSeg>,
    posProvider: () -> Long,
    winStart: Long,
    winMs: Long,
    enabled: Boolean,
    uri: Uri? = null,
    onScrub: (Long, Boolean) -> Unit
) {
    val keepC = Color(0xFF25D9C8)
    val trackC = Color(0xFF232A33)
    val headC = Color(0xFFFFC857)

    val ctx = LocalContext.current
    val density = LocalDensity.current
    val src = remember(uri) { uri?.let { ThumbSource(ctx.applicationContext, it) } }
    DisposableEffect(src) { onDispose { src?.release() } }

    val barH = 56.dp
    val tileW = 64.dp
    val tilePx = with(density) { tileW.roundToPx() }
    val barPx = with(density) { barH.roundToPx() }
    var wPx by remember { mutableStateOf(0) }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(76.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(trackC)
            .onSizeChanged { wPx = it.width }
    ) {
        // Lapisan 1: thumbnail
        if (src != null && wPx > 0 && winMs > 0) {
            val tiles = ceil(wPx / tilePx.toFloat()).toInt()
            val perTile = max(500L, winMs * tilePx / wPx)
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .fillMaxWidth()
                    .height(barH)
            ) {
                for (i in 0 until tiles) {
                    key(i) {
                        val centerMs = winStart + ((i + 0.5f) * tilePx / wPx * winMs).toLong()
                        val q = ((centerMs / perTile) * perTile)
                            .coerceIn(0L, max(0L, totalMs - 1L))
                        val bmp by produceState<Bitmap?>(null, src, q) {
                            value = src.frame(q, tilePx, barPx)
                        }
                        val b = bmp
                        if (b != null) {
                            Image(
                                bitmap = b.asImageBitmap(),
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .offset { IntOffset(i * tilePx, 0) }
                                    .size(tileW, barH)
                            )
                        }
                    }
                }
            }
        }

        // Lapisan 2: overlay segmen, garis pisah, playhead, dan gesture
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(totalMs, winStart, winMs, enabled) {
                    detectTapGestures { off ->
                        if (enabled) {
                            onScrub(
                                msOfX(off.x, winStart, winMs, size.width.toFloat()),
                                true
                            )
                        }
                    }
                }
                .pointerInput(totalMs, winStart, winMs, enabled) {
                    var last = 0L
                    detectHorizontalDragGestures(
                        onDragStart = { off ->
                            if (enabled) {
                                last = msOfX(off.x, winStart, winMs, size.width.toFloat())
                                onScrub(last, false)
                            }
                        },
                        onHorizontalDrag = { change, _ ->
                            if (enabled) {
                                last = msOfX(
                                    change.position.x, winStart, winMs, size.width.toFloat()
                                )
                                onScrub(last, false)
                            }
                        },
                        onDragEnd = { if (enabled) onScrub(last, true) },
                        onDragCancel = { if (enabled) onScrub(last, true) }
                    )
                }
        ) {
            val posMs = posProvider()
            val w = size.width
            val h = size.height
            val bar = barH.toPx()
            val top = (h - bar) / 2f
            val winEnd = winStart + winMs

            for (s in segs) {
                val a = max(s.startMs, winStart)
                val b = min(s.endMs, winEnd)
                if (b > a) {
                    val x1 = xOfMs(a, winStart, winMs, w)
                    val x2 = xOfMs(b, winStart, winMs, w)
                    val rw = max(2f, x2 - x1)
                    if (s.keep) {
                        drawRect(
                            color = keepC,
                            topLeft = Offset(x1, top),
                            size = Size(rw, bar),
                            style = Stroke(width = 4f)
                        )
                    } else {
                        drawRect(
                            color = Color.Black.copy(alpha = 0.7f),
                            topLeft = Offset(x1, top),
                            size = Size(rw, bar)
                        )
                    }
                }
            }
            for (s in segs) {
                val edges = listOf(s.startMs, s.endMs)
                for (t in edges) {
                    if (t > winStart && t < winEnd) {
                        val x = xOfMs(t, winStart, winMs, w)
                        drawLine(
                            color = Color.White.copy(alpha = 0.9f),
                            start = Offset(x, top - 4f),
                            end = Offset(x, top + bar + 4f),
                            strokeWidth = 3f
                        )
                    }
                }
            }
            if (posMs >= winStart && posMs <= winEnd) {
                val px = xOfMs(posMs, winStart, winMs, w)
                drawLine(
                    color = headC,
                    start = Offset(px, 0f),
                    end = Offset(px, h),
                    strokeWidth = 5f
                )
                drawCircle(color = headC, radius = 11f, center = Offset(px, 8f))
            }
        }
    }
}
