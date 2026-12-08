package com.example.player

import android.media.audiofx.Equalizer
import android.media.audiofx.LoudnessEnhancer
import android.util.Log
import com.example.data.model.DspSettings

/**
 * Manages native Android hardware AudioEffect DSP (5-band Equalizer and LoudnessEnhancer)
 * bound to ExoPlayer's active audio session ID, safely guarding against emulator/hardware quirks.
 */
class AudioDspController {
    companion object {
        private const val TAG = "AudioDspController"
        val EQ_PRESETS: Map<String, List<Float>> = linkedMapOf(
            "Flat" to listOf(0f, 0f, 0f, 0f, 0f),
            "Spoken Voice" to listOf(-2.0f, 1.0f, 3.5f, 3.0f, 0.5f),
            "Warm Radio" to listOf(2.5f, 2.0f, 1.0f, -0.5f, -1.5f),
            "Crisp Clarity" to listOf(-2.5f, 0.0f, 2.0f, 4.5f, 3.5f),
            "Night Whisper" to listOf(-4.0f, -1.0f, 2.5f, 2.0f, -1.5f)
        )
        val BAND_LABELS = listOf("60Hz", "230Hz", "910Hz", "3.6kHz", "14kHz")
    }

    private var equalizer: Equalizer? = null
    private var loudnessEnhancer: LoudnessEnhancer? = null
    private var attachedSessionId: Int = 0

    fun attachToSession(audioSessionId: Int, settings: DspSettings) {
        if (audioSessionId == 0) return
        if (attachedSessionId != audioSessionId) {
            release()
            attachedSessionId = audioSessionId
            runCatching {
                equalizer = Equalizer(0, audioSessionId)
            }.onFailure { Log.w(TAG, "Hardware Equalizer unavailable: ${it.message}") }
            runCatching {
                loudnessEnhancer = LoudnessEnhancer(audioSessionId)
            }.onFailure { Log.w(TAG, "Hardware LoudnessEnhancer unavailable: ${it.message}") }
        }
        applySettings(settings)
    }

    fun applySettings(settings: DspSettings) {
        val activeEq = settings.eqEnabled
        val activeBoostDb = settings.volumeBoostDb

        runCatching {
            equalizer?.let { eq ->
                eq.enabled = activeEq
                if (activeEq) {
                    val bands = eq.numberOfBands.toInt().coerceAtLeast(1)
                    val range = eq.bandLevelRange
                    val minMb = range[0].toInt()
                    val maxMb = range[1].toInt()
                    for (i in 0 until bands) {
                        val targetDb = settings.eqBandsDb.getOrElse(i) { 0f }
                        val millibels = (targetDb * 100f).toInt().coerceIn(minMb, maxMb).toShort()
                        eq.setBandLevel(i.toShort(), millibels)
                    }
                }
            }
        }.onFailure { Log.w(TAG, "Failed updating equalizer bands: ${it.message}") }

        runCatching {
            loudnessEnhancer?.let { le ->
                val enabled = activeBoostDb > 0.2f
                le.enabled = enabled
                if (enabled) {
                    // Split gain gracefully between hardware LoudnessEnhancer and PCM soft-limiter
                    le.setTargetGain((activeBoostDb * 60f).toInt().coerceIn(0, 900))
                }
            }
        }.onFailure { Log.w(TAG, "Failed updating loudness enhancer: ${it.message}") }
    }

    fun release() {
        runCatching { equalizer?.release() }
        runCatching { loudnessEnhancer?.release() }
        equalizer = null
        loudnessEnhancer = null
        attachedSessionId = 0
    }
}
