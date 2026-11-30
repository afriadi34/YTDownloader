package com.example.ytdownloader

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.net.Uri
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.Effect
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BitmapOverlay
import androidx.media3.effect.OverlayEffect
import androidx.media3.effect.OverlaySettings
import androidx.media3.effect.TextureOverlay
import com.google.common.collect.ImmutableList

object OverlayConfig {
    var titleText by mutableStateOf("")
    var titleColor by mutableStateOf(0)
    var titleStyle by mutableStateOf(0)
    var titlePos by mutableStateOf(2)
    var titleSize by mutableStateOf(1)
    var logoUri by mutableStateOf<Uri?>(null)
    var logoPos by mutableStateOf(1)
    var logoSize by mutableStateOf(1)
    var logoOpacity by mutableStateOf(2)
}

fun overlayActive(): Boolean {
    return OverlayConfig.titleText.isNotBlank() || OverlayConfig.logoUri != null
}

fun loadLogo(context: Context, uri: Uri, maxSide: Int): Bitmap? {
    return try {
        val opts = BitmapFactory.Options()
        opts.inJustDecodeBounds = true
        context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, opts)
        }
        var sample = 1
        while (opts.outWidth / (sample * 2) >= maxSide && opts.outHeight / (sample * 2) >= maxSide) {
            sample *= 2
        }
        val o2 = BitmapFactory.Options()
        o2.inSampleSize = sample
        context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, o2)
        }
    } catch (e: Exception) {
        null
    }
}

// Menggambar judul dan logo pada satu lapisan transparan seukuran bingkai video.
fun renderOverlayBitmap(context: Context, w: Int, h: Int): Bitmap {
    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bmp)
    val margin = w * 0.05f

    val title = OverlayConfig.titleText.trim()
    if (title.isNotEmpty()) {
        val textPx = w * (when (OverlayConfig.titleSize) {
            0 -> 0.055f
            2 -> 0.095f
            else -> 0.075f
        })
        val color = when (OverlayConfig.titleColor) {
            1 -> 0xFFFFFFFF.toInt()
            2 -> 0xFF25D9C8.toInt()
            else -> 0xFFFFD60A.toInt()
        }
        val fill = TextPaint(Paint.ANTI_ALIAS_FLAG)
        fill.color = color
        fill.textSize = textPx
        fill.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)

        val boxStyle = OverlayConfig.titleStyle == 1
        val pad = if (boxStyle) textPx * 0.35f else 0f
        val layoutW = (w - 2f * margin - 2f * pad).toInt()
        val fillLayout = StaticLayout.Builder.obtain(title, 0, title.length, fill, layoutW)
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            .build()
        val lh = fillLayout.height.toFloat()
        val boxH = lh + 2f * pad
        val top = when (OverlayConfig.titlePos) {
            0 -> h * 0.08f
            1 -> (h - boxH) / 2f
            else -> h * 0.80f - boxH
        }

        if (boxStyle) {
            var maxLine = 0f
            for (i in 0 until fillLayout.lineCount) {
                maxLine = maxOf(maxLine, fillLayout.getLineWidth(i))
            }
            val boxW = maxLine + 2f * pad
            val left = (w - boxW) / 2f
            val bg = Paint(Paint.ANTI_ALIAS_FLAG)
            bg.color = 0xB0000000.toInt()
            canvas.drawRoundRect(
                RectF(left, top, left + boxW, top + boxH),
                textPx * 0.4f, textPx * 0.4f, bg
            )
        } else {
            val stroke = TextPaint(fill)
            stroke.style = Paint.Style.STROKE
            stroke.strokeWidth = textPx * 0.16f
            stroke.strokeJoin = Paint.Join.ROUND
            stroke.color = Color.BLACK
            val strokeLayout = StaticLayout.Builder.obtain(title, 0, title.length, stroke, layoutW)
                .setAlignment(Layout.Alignment.ALIGN_CENTER)
                .build()
            canvas.save()
            canvas.translate(margin, top + pad)
            strokeLayout.draw(canvas)
            canvas.restore()
        }
        canvas.save()
        canvas.translate(margin + pad, top + pad)
        fillLayout.draw(canvas)
        canvas.restore()
    }

    val lu = OverlayConfig.logoUri
    if (lu != null) {
        val logo = loadLogo(context, lu, w / 2)
        if (logo != null) {
            val lw = w * (when (OverlayConfig.logoSize) {
                0 -> 0.14f
                2 -> 0.28f
                else -> 0.20f
            })
            val lhh = logo.height * (lw / logo.width)
            val right = OverlayConfig.logoPos % 2 == 1
            val bottom = OverlayConfig.logoPos >= 2
            val x = if (right) w - margin - lw else margin
            val y = if (bottom) h * 0.88f - lhh else h * 0.06f
            val p = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
            p.alpha = when (OverlayConfig.logoOpacity) {
                0 -> 90
                1 -> 170
                else -> 255
            }
            canvas.drawBitmap(logo, null, RectF(x, y, x + lw, y + lhh), p)
        }
    }
    return bmp
}

@androidx.annotation.OptIn(UnstableApi::class)
fun buildOverlayEffect(context: Context, w: Int, h: Int): Effect? {
    if (!overlayActive()) return null
    return try {
        val bmp = renderOverlayBitmap(context, w, h)
        val overlay: TextureOverlay = BitmapOverlay.createStaticBitmapOverlay(
            bmp, OverlaySettings.Builder().build()
        )
        OverlayEffect(ImmutableList.of(overlay))
    } catch (e: Exception) {
        null
    }
}
