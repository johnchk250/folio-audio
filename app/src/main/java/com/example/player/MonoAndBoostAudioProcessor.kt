package com.example.player

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import kotlin.math.pow
import kotlin.math.tanh

/**
 * Real-time PCM 16-bit AudioProcessor in ExoPlayer's audio pipeline providing:
 * 1. Mono Mixdown (sums L+R -> dual-mono for single-earbud audiobook listening)
 * 2. Background Noise Reduction (1st-order high-pass vocal rumble filter + gentle noise gate)
 * 3. Pre-Amp Volume Boost with soft-clipping limiter to prevent digital distortion
 */
@OptIn(UnstableApi::class)
class MonoAndBoostAudioProcessor : BaseAudioProcessor() {

    @Volatile var monoMixdown: Boolean = false
    @Volatile var noiseReduction: Boolean = false
    @Volatile var preAmpBoostDb: Float = 0f

    private var prevInL = 0f
    private var prevOutL = 0f
    private var prevInR = 0f
    private var prevOutR = 0f

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT) {
            return AudioProcessor.AudioFormat.NOT_SET
        }
        return inputAudioFormat
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining == 0) return

        val needsProcessing = monoMixdown || noiseReduction || preAmpBoostDb > 0.1f
        val outBuffer = replaceOutputBuffer(remaining)

        if (!needsProcessing) {
            outBuffer.put(inputBuffer)
            outBuffer.flip()
            return
        }

        val channels = inputAudioFormat.channelCount.coerceAtLeast(1)
        val gainLinear = 10.0.pow(preAmpBoostDb.coerceIn(0f, 15f) / 20.0).toFloat()
        val hpAlpha = 0.96f // High-pass ~100Hz vocal rumble suppression
        val gateThreshold = 0.012f

        val frames = remaining / (2 * channels)
        for (f in 0 until frames) {
            if (channels == 2) {
                var l = inputBuffer.short / 32768f
                var r = inputBuffer.short / 32768f

                if (noiseReduction) {
                    val hpL = hpAlpha * (prevOutL + l - prevInL)
                    prevInL = l; prevOutL = hpL; l = hpL
                    val hpR = hpAlpha * (prevOutR + r - prevInR)
                    prevInR = r; prevOutR = hpR; r = hpR
                    if (kotlin.math.abs(l) < gateThreshold) l *= 0.25f
                    if (kotlin.math.abs(r) < gateThreshold) r *= 0.25f
                }

                if (monoMixdown) {
                    val mono = (l + r) * 0.5f
                    l = mono
                    r = mono
                }

                if (preAmpBoostDb > 0.1f) {
                    l = softLimit(l * gainLinear)
                    r = softLimit(r * gainLinear)
                }

                outBuffer.putShort((l * 32767f).toInt().coerceIn(-32768, 32767).toShort())
                outBuffer.putShort((r * 32767f).toInt().coerceIn(-32768, 32767).toShort())
            } else {
                for (c in 0 until channels) {
                    var s = inputBuffer.short / 32768f
                    if (noiseReduction) {
                        val hp = hpAlpha * (prevOutL + s - prevInL)
                        prevInL = s; prevOutL = hp; s = hp
                        if (kotlin.math.abs(s) < gateThreshold) s *= 0.25f
                    }
                    if (preAmpBoostDb > 0.1f) {
                        s = softLimit(s * gainLinear)
                    }
                    outBuffer.putShort((s * 32767f).toInt().coerceIn(-32768, 32767).toShort())
                }
            }
        }
        outBuffer.flip()
    }

    private fun softLimit(x: Float): Float {
        return if (kotlin.math.abs(x) <= 0.85f) x else tanh(x.toDouble()).toFloat()
    }

    override fun onFlush() {
        prevInL = 0f; prevOutL = 0f
        prevInR = 0f; prevOutR = 0f
    }
}
