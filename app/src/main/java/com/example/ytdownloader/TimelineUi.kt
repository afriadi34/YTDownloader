package com.example.ytdownloader

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import kotlin.math.max
import kotlin.math.min

fun xOfMs(ms: Long, winStart: Long, win: Long, w: Float): Float {
    return ((ms - winStart).toFloat() / win.toFloat()) * w
}

fun msOfX(x: Float, winStart: Long, win: Long, w: Float): Long {
    val cx = x.coerceIn(0f, w)
    return winStart + (cx / w * win.toFloat()).toLong()
}

// Garis waktu: bagian dipertahankan (tosca), dibuang (gelap), titik pisah (putih), posisi (kuning).
// Posisi dibaca lewat posProvider di dalam gambar, jadi hanya menggambar ulang, tidak menyusun ulang layar.
@Composable
fun SegTimeline(
    totalMs: Long,
    segs: List<EdSeg>,
    posProvider: () -> Long,
    winStart: Long,
    winMs: Long,
    enabled: Boolean,
    onScrub: (Long, Boolean) -> Unit
) {
    val keepC = Color(0xFF25D9C8)
    val dropC = Color(0xFF4A3036)
    val trackC = Color(0xFF232A33)
    val headC = Color(0xFFFFC857)
    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(76.dp)
            .background(trackC, RoundedCornerShape(10.dp))
            .pointerInput(totalMs, winStart, winMs, enabled) {
                detectTapGestures { off ->
                    if (enabled) {
                        onScrub(msOfX(off.x, winStart, winMs, size.width.toFloat()), true)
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
                            last = msOfX(change.position.x, winStart, winMs, size.width.toFloat())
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
        val top = h * 0.22f
        val bar = h * 0.56f
        val winEnd = winStart + winMs
        for (s in segs) {
            val a = max(s.startMs, winStart)
            val b = min(s.endMs, winEnd)
            if (b > a) {
                val x1 = xOfMs(a, winStart, winMs, w)
                val x2 = xOfMs(b, winStart, winMs, w)
                drawRect(
                    color = if (s.keep) keepC.copy(alpha = 0.85f) else dropC,
                    topLeft = Offset(x1, top),
                    size = Size(max(2f, x2 - x1), bar)
                )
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
