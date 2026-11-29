package com.example.ytdownloader

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.VideoEncoderSettings

object QualitySetting {
    var level by mutableStateOf(1)

    fun w(): Int = if (level == 0) 720 else 1080

    fun h(): Int = if (level == 0) 1280 else 1920

    fun bitrate(): Int = when (level) {
        0 -> 6_000_000
        1 -> 10_000_000
        else -> 16_000_000
    }

    @androidx.annotation.OptIn(UnstableApi::class)
    fun encoderFactory(context: Context): DefaultEncoderFactory {
        val settings = VideoEncoderSettings.Builder()
            .setBitrate(bitrate())
            .build()
        return DefaultEncoderFactory.Builder(context)
            .setRequestedVideoEncoderSettings(settings)
            .build()
    }
}
