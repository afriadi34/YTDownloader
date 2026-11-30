package com.example.ytdownloader

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.C
import androidx.media3.common.Effect
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.audio.SonicAudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Brightness
import androidx.media3.effect.Contrast
import androidx.media3.effect.HslAdjustment
import androidx.media3.effect.RgbAdjustment
import androidx.media3.effect.SpeedChangeEffect
import java.nio.ByteBuffer
import kotlin.math.abs
import kotlin.math.sqrt
import kotlin.math.tanh

object AudioStats {
    var energy: FloatArray = FloatArray(0)
}

object EffectConfig {
    val speeds = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f)
    var speedIdx by mutableStateOf(2)
    var filter by mutableStateOf(0)
    var audioMode by mutableStateOf(0)

    fun speed(): Float = speeds[speedIdx.coerceIn(0, speeds.size - 1)]
}

// Penguat suara dengan pembatas halus agar tidak pecah.
@androidx.annotation.OptIn(UnstableApi::class)
class GainProcessor(private val gain: Float) : BaseAudioProcessor() {
    private var supported = false

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        supported = inputAudioFormat.encoding == C.ENCODING_PCM_16BIT
        return inputAudioFormat
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val size = inputBuffer.remaining()
        if (size == 0) return
        val out = replaceOutputBuffer(size)
        if (supported) {
            while (inputBuffer.remaining() >= 2) {
                val s = inputBuffer.getShort().toFloat()
                out.putShort(soft(s * gain).toInt().toShort())
            }
        } else {
            out.put(inputBuffer)
        }
        out.flip()
    }

    private fun soft(v: Float): Float {
        val knee = 26000f
        val a = abs(v)
        val r = if (a <= knee) a else knee + (32767f - knee) * tanh((a - knee) / (32767f - knee))
        return if (v < 0f) -r else r
    }
}

@androidx.annotation.OptIn(UnstableApi::class)
fun buildFilterEffects(): List<Effect> {
    val list = ArrayList<Effect>()
    when (EffectConfig.filter) {
        1 -> {
            list.add(Brightness(0.06f))
            list.add(Contrast(0.12f))
            list.add(HslAdjustment.Builder().adjustSaturation(18f).build())
        }
        2 -> list.add(RgbAdjustment.Builder().setRedScale(1.10f).setBlueScale(0.90f).build())
        3 -> list.add(RgbAdjustment.Builder().setRedScale(0.92f).setBlueScale(1.10f).build())
        4 -> {
            list.add(Contrast(0.22f))
            list.add(HslAdjustment.Builder().adjustSaturation(-12f).build())
            list.add(Brightness(-0.03f))
        }
        5 -> list.add(HslAdjustment.Builder().adjustSaturation(-100f).build())
    }
    return list
}

@androidx.annotation.OptIn(UnstableApi::class)
fun buildSpeedEffect(): Effect? {
    val sp = EffectConfig.speed()
    return if (sp == 1f) null else SpeedChangeEffect(sp)
}

@androidx.annotation.OptIn(UnstableApi::class)
fun buildAudioProcessors(startSec: Int, endSec: Int): List<AudioProcessor> {
    val list = ArrayList<AudioProcessor>()
    val sp = EffectConfig.speed()
    if (sp != 1f) {
        val sonic = SonicAudioProcessor()
        sonic.setSpeed(sp)
        list.add(sonic)
    }
    if (EffectConfig.audioMode == 1) {
        val e = AudioStats.energy
        if (e.isNotEmpty()) {
            var sum = 0.0
            var c = 0
            for (i in startSec..minOf(endSec, e.size - 1)) {
                sum += e[i].toDouble() * e[i].toDouble()
                c++
            }
            if (c > 0) {
                val rms = sqrt(sum / c).toFloat()
                if (rms > 50f) {
                    val g = (3300f / rms).coerceIn(0.7f, 3.0f)
                    list.add(GainProcessor(g))
                }
            }
        }
    }
    return list
}
