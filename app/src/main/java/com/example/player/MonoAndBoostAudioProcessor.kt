package com.example.player

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import kotlin.math.abs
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

    private var prevIn = FloatArray(8)
    private var prevOut = FloatArray(8)

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT) {
            return AudioProcessor.AudioFormat.NOT_SET
        }
        val ch = inputAudioFormat.channelCount.coerceAtLeast(1)
        if (prevIn.size < ch) {
            prevIn = FloatArray(ch)
            prevOut = FloatArray(ch)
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
        val frameSize = 2 * channels
        val gainLinear = 10.0.pow(preAmpBoostDb.coerceIn(0f, 15f) / 20.0).toFloat()
        val hpAlpha = 0.96f // High-pass ~100Hz vocal rumble suppression
        val gateThreshold = 0.012f

        val frames = remaining / frameSize
        for (f in 0 until frames) {
            if (channels == 2) {
                var l = inputBuffer.short / 32768f
                var r = inputBuffer.short / 32768f

                if (noiseReduction) {
                    val hpL = hpAlpha * (prevOut[0] + l - prevIn[0])
                    prevIn[0] = l; prevOut[0] = hpL; l = hpL
                    val hpR = hpAlpha * (prevOut[1] + r - prevIn[1])
                    prevIn[1] = r; prevOut[1] = hpR; r = hpR
                    if (abs(l) < gateThreshold) l *= 0.25f
                    if (abs(r) < gateThreshold) r *= 0.25f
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
                    if (noiseReduction && c < prevIn.size) {
                        val hp = hpAlpha * (prevOut[c] + s - prevIn[c])
                        prevIn[c] = s; prevOut[c] = hp; s = hp
                        if (abs(s) < gateThreshold) s *= 0.25f
                    }
                    if (preAmpBoostDb > 0.1f) {
                        s = softLimit(s * gainLinear)
                    }
                    outBuffer.putShort((s * 32767f).toInt().coerceIn(-32768, 32767).toShort())
                }
            }
        }

        // Always consume any trailing unaligned bytes so ExoPlayer never stalls
        if (inputBuffer.hasRemaining()) {
            outBuffer.put(inputBuffer)
        }
        outBuffer.flip()
    }

    private fun softLimit(x: Float): Float {
        return if (abs(x) <= 0.85f) x else tanh(x.toDouble()).toFloat()
    }

    override fun onFlush() {
        prevIn.fill(0f)
        prevOut.fill(0f)
    }

    override fun onReset() {
        prevIn.fill(0f)
        prevOut.fill(0f)
    }
}
