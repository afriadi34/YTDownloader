package com.example.ytdownloader

import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.widget.VideoView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.delay

class PlayerRef {
    var vv: VideoView? = null
    var mp: MediaPlayer? = null
    var stopAtMs: Long = -1L

    fun position(): Long {
        return try {
            (vv?.currentPosition ?: 0).toLong()
        } catch (e: Exception) {
            0L
        }
    }

    // precise = false: lompat ke keyframe terdekat (cepat, untuk saat menggeser).
    fun seekTo(ms: Long, precise: Boolean = true) {
        val v = vv ?: return
        val t = ms.coerceAtLeast(0L)
        val m = mp
        if (m != null && Build.VERSION.SDK_INT >= 26) {
            try {
                m.seekTo(
                    t,
                    if (precise) MediaPlayer.SEEK_CLOSEST else MediaPlayer.SEEK_CLOSEST_SYNC
                )
                return
            } catch (e: Exception) {
            }
        }
        v.seekTo(t.toInt())
    }

    fun toggle() {
        val v = vv ?: return
        if (v.isPlaying) v.pause() else v.start()
    }

    fun playFrom(startMs: Long, stopMs: Long) {
        seekTo(startMs)
        stopAtMs = stopMs
        vv?.start()
    }
}

fun fmtMs(ms: Long): String {
    val t = ms.coerceAtLeast(0L)
    val m = t / 60000L
    val s = (t / 1000L) % 60L
    val d = (t % 1000L) / 100L
    return "%d:%02d.%d".format(m, s, d)
}

@Composable
fun EditPlayer(uri: Uri, ref: PlayerRef, onPosition: (Long) -> Unit, modifier: Modifier = Modifier) {
    val cb by rememberUpdatedState(onPosition)
    LaunchedEffect(uri) {
        while (true) {
            delay(150)
            val v = ref.vv
            if (v != null) {
                val p = ref.position()
                cb(p)
                if (ref.stopAtMs >= 0L && v.isPlaying && p >= ref.stopAtMs) {
                    v.pause()
                    ref.stopAtMs = -1L
                }
            }
        }
    }
    DisposableEffect(uri) {
        onDispose { ref.vv?.stopPlayback() }
    }
    key(uri) {
        AndroidView(
            modifier = modifier
                .fillMaxWidth()
                .height(240.dp)
                .background(Color.Black, RoundedCornerShape(12.dp)),
            factory = { ctx ->
                VideoView(ctx).also { vv ->
                    vv.setVideoURI(uri)
                    vv.setOnPreparedListener { mp ->
                        ref.mp = mp
                        vv.seekTo(1)
                    }
                    ref.vv = vv
                }
            }
        )
    }
}
