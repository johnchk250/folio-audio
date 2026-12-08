package com.example.data.storage

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.sin

/**
 * Generates a genuine nested directory hierarchy of real playable multi-chapter WAV audio files
 * on-device so users can immediately test playback, silence trimming, speed/pitch, EQ, Opus
 * transcoding, folder tree view, and bookmarks without sideloading files first.
 */
class SampleBookGenerator(private val context: Context) {

    data class SampleSpec(
        val author: String,
        val series: String,
        val title: String,
        val chapters: List<Pair<String, Double>> // chapter filename -> base harmonic Hz
    )

    suspend fun createSampleRootFolder(): String = withContext(Dispatchers.IO) {
        val baseDir = context.getExternalFilesDir(null) ?: context.filesDir
        val rootDir = File(baseDir, "FolioSampleLibrary").apply { mkdirs() }
        File(rootDir, ".nomedia").createNewFile()

        val specs = listOf(
            SampleSpec(
                author = "Herman Melville",
                series = "Maritime Classics",
                title = "Moby-Dick",
                chapters = listOf(
                    "01_Loomings.wav" to 220.0,
                    "02_The_Carpet_Bag.wav" to 246.94,
                    "03_The_Spouter_Inn.wav" to 261.63,
                    "04_The_Counterpane.wav" to 293.66
                )
            ),
            SampleSpec(
                author = "Arthur Conan Doyle",
                series = "Sherlock Holmes",
                title = "A Study in Scarlet",
                chapters = listOf(
                    "01_Mr_Sherlock_Holmes.wav" to 196.0,
                    "02_The_Science_of_Deduction.wav" to 220.0,
                    "03_The_Lauriston_Garden_Mystery.wav" to 246.94
                )
            ),
            SampleSpec(
                author = "Mary Shelley",
                series = "Gothic Editions",
                title = "Frankenstein",
                chapters = listOf(
                    "01_Letter_I_St_Petersburgh.wav" to 174.61,
                    "02_Letter_II_Archangel.wav" to 196.0,
                    "03_Chapter_1_Geneva.wav" to 233.08
                )
            )
        )

        for (spec in specs) {
            val bookDir = File(File(File(rootDir, spec.author), spec.series), spec.title).apply { mkdirs() }
            for ((fileName, baseHz) in spec.chapters) {
                val chapterFile = File(bookDir, fileName)
                if (!chapterFile.exists() || chapterFile.length() == 0L) {
                    writeCadencedChapterWav(
                        target = chapterFile,
                        durationSeconds = 24,
                        baseFreqHz = baseHz
                    )
                }
            }
        }

        Uri.fromFile(rootDir).toString()
    }

    /**
     * Synthesizes a 24-second stereo 16-bit 22050Hz WAV chapter with warm acoustic chord pulses
     * separated by genuine silence windows so both stereo->mono mixdown, EQ bands, volume boost,
     * and silence-skipping are directly audible and measurable.
     */
    private fun writeCadencedChapterWav(target: File, durationSeconds: Int, baseFreqHz: Double) {
        val sampleRate = 22050
        val channels = 2
        val bitsPerSample = 16
        val totalSamples = sampleRate * durationSeconds
        val dataByteCount = totalSamples * channels * (bitsPerSample / 8)
        val byteRate = sampleRate * channels * (bitsPerSample / 8)

        FileOutputStream(target).use { fos ->
            val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
                put("RIFF".toByteArray())
                putInt(36 + dataByteCount)
                put("WAVE".toByteArray())
                put("fmt ".toByteArray())
                putInt(16) // PCM chunk size
                putShort(1) // PCM format
                putShort(channels.toShort())
                putInt(sampleRate)
                putInt(byteRate)
                putShort((channels * bitsPerSample / 8).toShort())
                putShort(bitsPerSample.toShort())
                put("data".toByteArray())
                putInt(dataByteCount)
            }
            fos.write(header.array())

            val chunkFrames = 4096
            val pcmBuf = ByteBuffer.allocate(chunkFrames * channels * 2).order(ByteOrder.LITTLE_ENDIAN)
            var frame = 0
            while (frame < totalSamples) {
                pcmBuf.clear()
                val batch = minOf(chunkFrames, totalSamples - frame)
                for (i in 0 until batch) {
                    val t = (frame + i).toDouble() / sampleRate
                    val cyclePos = t % 4.0
                    // 2.6s warm spoken-cadence tone + 1.4s clean pause for silence-skip testing
                    val envelope = if (cyclePos < 2.6) {
                        val attack = (cyclePos / 0.08).coerceAtMost(1.0)
                        val release = ((2.6 - cyclePos) / 0.15).coerceIn(0.0, 1.0)
                        val syllablePulse = 0.65 + 0.35 * sin(2.0 * PI * 3.5 * cyclePos)
                        attack * release * syllablePulse
                    } else {
                        0.0
                    }

                    val f1 = baseFreqHz
                    val f2 = baseFreqHz * 1.5
                    val f3 = baseFreqHz * 2.0
                    val leftSample = (0.55 * sin(2.0 * PI * f1 * t) + 0.28 * sin(2.0 * PI * f2 * t)) * envelope
                    val rightSample = (0.48 * sin(2.0 * PI * f1 * t + 0.25) + 0.25 * sin(2.0 * PI * f3 * t)) * envelope

                    val leftInt = (leftSample * 11000.0).toInt().coerceIn(-32768, 32767).toShort()
                    val rightInt = (rightSample * 11000.0).toInt().coerceIn(-32768, 32767).toShort()
                    pcmBuf.putShort(leftInt)
                    pcmBuf.putShort(rightInt)
                }
                fos.write(pcmBuf.array(), 0, batch * channels * 2)
                frame += batch
            }
        }
    }
}
