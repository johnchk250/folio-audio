package com.example.data.transcoder

import android.content.Context
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.os.Build
import android.util.Log
import com.example.data.db.BookDao
import com.example.data.db.FolioDatabase
import com.example.data.db.TrackDao
import com.example.data.db.TrackEntity
import com.example.data.model.TranscodeProgress
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import java.io.File
import java.nio.ByteBuffer

/**
 * Real on-device audio transcoder using Android MediaExtractor + MediaCodec + MediaMuxer.
 * Encodes audio chapters to storage-efficient Opus (Ogg/WebM on API 29+) or AAC-HE/LC fallback.
 */
class OpusTranscoder(
    private val context: Context,
    private val bookDao: BookDao,
    private val trackDao: TrackDao
) {
    companion object {
        private const val TAG = "OpusTranscoder"
        private const val TARGET_BITRATE_BPS = 48_000 // Ideal spoken-word Opus bitrate
        private const val TIMEOUT_US = 10_000L
    }

    fun transcodeBook(bookId: String, bookTitle: String): Flow<TranscodeProgress> = flow {
        val tracks = trackDao.getTracksForBookOnce(bookId)
        if (tracks.isEmpty()) {
            emit(
                TranscodeProgress(
                    bookId = bookId,
                    bookTitle = bookTitle,
                    currentTrackIndex = 0,
                    totalTracks = 0,
                    percent = 0,
                    originalBytes = 0L,
                    encodedBytes = 0L,
                    statusMessage = "No audio tracks available to transcode.",
                    isComplete = true,
                    error = "No tracks found."
                )
            )
            return@flow
        }

        val outDir = File(
            File(FolioDatabase.getDecoupledDbFolder(context), "OpusTranscoded"),
            bookId
        ).apply { mkdirs() }
        File(outDir, ".nomedia").createNewFile()

        val totalOriginalBytes = tracks.sumOf { it.fileSizeBytes.coerceAtLeast(1L) }
        var totalEncodedBytes = 0L
        val updatedTracks = mutableListOf<TrackEntity>()

        tracks.forEachIndexed { index, track ->
            emit(
                TranscodeProgress(
                    bookId = bookId,
                    bookTitle = bookTitle,
                    currentTrackIndex = index + 1,
                    totalTracks = tracks.size,
                    percent = ((index.toFloat() / tracks.size) * 100).toInt(),
                    originalBytes = totalOriginalBytes,
                    encodedBytes = totalEncodedBytes,
                    statusMessage = "Transcoding ${track.displayTitle} (${index + 1}/${tracks.size})..."
                )
            )

            val resultFile = transcodeSingleTrack(track, outDir, index)
            if (resultFile != null && resultFile.exists() && resultFile.length() > 0L) {
                totalEncodedBytes += resultFile.length()
                val ext = resultFile.extension.lowercase()
                updatedTracks.add(
                    track.copy(
                        uriString = Uri.fromFile(resultFile).toString(),
                        fileName = resultFile.name,
                        fileSizeBytes = resultFile.length(),
                        mimeType = if (ext == "ogg" || ext == "opus") "audio/ogg" else "audio/mp4"
                    )
                )
            } else {
                totalEncodedBytes += track.fileSizeBytes
                updatedTracks.add(track)
            }
        }

        trackDao.deleteTracksForBook(bookId)
        trackDao.insertTracks(updatedTracks)
        bookDao.updateOpusState(
            bookId = bookId,
            transcoded = true,
            totalSizeBytes = totalEncodedBytes
        )

        val savedPct = if (totalOriginalBytes > 0L) {
            (((totalOriginalBytes - totalEncodedBytes).coerceAtLeast(0L) * 100L) / totalOriginalBytes).toInt()
        } else 0

        emit(
            TranscodeProgress(
                bookId = bookId,
                bookTitle = bookTitle,
                currentTrackIndex = tracks.size,
                totalTracks = tracks.size,
                percent = 100,
                originalBytes = totalOriginalBytes,
                encodedBytes = totalEncodedBytes,
                statusMessage = "Transcode complete • Saved ~$savedPct% storage",
                isComplete = true
            )
        )
    }.flowOn(Dispatchers.IO)

    private fun transcodeSingleTrack(track: TrackEntity, outDir: File, index: Int): File? {
        val baseName = track.fileName.substringBeforeLast('.').ifBlank { "chapter_${index + 1}" }
        // Try Opus in OGG container on API 29+, fallback to AAC-LC in M4A container
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val opusOut = File(outDir, "$baseName.ogg")
            val ok = runCatching {
                runCodecPipeline(
                    sourceUri = Uri.parse(track.uriString),
                    outFile = opusOut,
                    outputMime = MediaFormat.MIMETYPE_AUDIO_OPUS,
                    muxerFormat = MediaMuxer.OutputFormat.MUXER_OUTPUT_OGG,
                    targetSampleRate = 48000,
                    forceMono = true
                )
            }.onFailure { Log.w(TAG, "Opus OGG transcode fallback triggered: ${it.message}") }.getOrDefault(false)
            if (ok && opusOut.length() > 1024L) return opusOut
            opusOut.delete()
        }

        val m4aOut = File(outDir, "$baseName.m4a")
        val aacOk = runCatching {
            runCodecPipeline(
                sourceUri = Uri.parse(track.uriString),
                outFile = m4aOut,
                outputMime = MediaFormat.MIMETYPE_AUDIO_AAC,
                muxerFormat = MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4,
                targetSampleRate = null,
                forceMono = false
            )
        }.onFailure { Log.w(TAG, "AAC fallback transcode failed: ${it.message}") }.getOrDefault(false)

        return if (aacOk && m4aOut.length() > 1024L) m4aOut else {
            m4aOut.delete()
            null
        }
    }

    private fun runCodecPipeline(
        sourceUri: Uri,
        outFile: File,
        outputMime: String,
        muxerFormat: Int,
        targetSampleRate: Int?,
        forceMono: Boolean
    ): Boolean {
        val extractor = MediaExtractor()
        var decoder: MediaCodec? = null
        var encoder: MediaCodec? = null
        var muxer: MediaMuxer? = null
        var muxerStarted = false

        try {
            if (sourceUri.scheme == "file" && sourceUri.path != null) {
                extractor.setDataSource(sourceUri.path!!)
            } else {
                extractor.setDataSource(context, sourceUri, null)
            }

            var audioTrackIdx = -1
            var inputFormat: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("audio/")) {
                    audioTrackIdx = i
                    inputFormat = fmt
                    break
                }
            }
            if (audioTrackIdx < 0 || inputFormat == null) return false
            extractor.selectTrack(audioTrackIdx)

            val inputMime = inputFormat.getString(MediaFormat.KEY_MIME) ?: return false
            val inSampleRate = inputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            val inChannels = inputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            val outSampleRate = targetSampleRate ?: inSampleRate
            val outChannels = if (forceMono) 1 else inChannels

            val isRawPcm = inputMime == MediaFormat.MIMETYPE_AUDIO_RAW
            if (!isRawPcm) {
                decoder = MediaCodec.createDecoderByType(inputMime)
                decoder.configure(inputFormat, null, null, 0)
                decoder.start()
            }

            val encodeFormat = MediaFormat.createAudioFormat(outputMime, outSampleRate, outChannels).apply {
                setInteger(MediaFormat.KEY_BIT_RATE, TARGET_BITRATE_BPS)
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 65536)
                if (outputMime == MediaFormat.MIMETYPE_AUDIO_AAC) {
                    setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                }
            }

            encoder = MediaCodec.createEncoderByType(outputMime)
            encoder.configure(encodeFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            encoder.start()

            muxer = MediaMuxer(outFile.absolutePath, muxerFormat)
            var muxerTrackIdx = -1

            val decInfo = MediaCodec.BufferInfo()
            val encInfo = MediaCodec.BufferInfo()
            var extractorDone = false
            var decoderDone = isRawPcm
            var encoderDone = false
            val rawReadBuf = ByteBuffer.allocate(16384)
            var syntheticPtsUs = 0L

            while (!encoderDone) {
                // 1. Feed source -> decoder (or directly -> encoder if raw PCM WAV)
                if (isRawPcm && !extractorDone) {
                    val encInIdx = encoder.dequeueInputBuffer(TIMEOUT_US)
                    if (encInIdx >= 0) {
                        val encInBuf = encoder.getInputBuffer(encInIdx)!!
                        encInBuf.clear()
                        rawReadBuf.clear()
                        val readBytes = extractor.readSampleData(rawReadBuf, 0)
                        if (readBytes < 0) {
                            encoder.queueInputBuffer(encInIdx, 0, 0, syntheticPtsUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            extractorDone = true
                        } else {
                            val converted = resampleAndMixPcm16(
                                src = rawReadBuf.array(),
                                length = readBytes,
                                inRate = inSampleRate,
                                inChannels = inChannels,
                                outRate = outSampleRate,
                                outChannels = outChannels
                            )
                            val copyLen = minOf(converted.size, encInBuf.remaining())
                            encInBuf.put(converted, 0, copyLen)
                            val frameCount = copyLen / (2 * outChannels)
                            encoder.queueInputBuffer(encInIdx, 0, copyLen, syntheticPtsUs, 0)
                            syntheticPtsUs += (frameCount * 1_000_000L) / outSampleRate
                            extractor.advance()
                        }
                    }
                } else if (decoder != null) {
                    if (!extractorDone) {
                        val decInIdx = decoder.dequeueInputBuffer(TIMEOUT_US)
                        if (decInIdx >= 0) {
                            val decInBuf = decoder.getInputBuffer(decInIdx)!!
                            val sampleSize = extractor.readSampleData(decInBuf, 0)
                            if (sampleSize < 0) {
                                decoder.queueInputBuffer(decInIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                extractorDone = true
                            } else {
                                decoder.queueInputBuffer(decInIdx, 0, sampleSize, extractor.sampleTime, 0)
                                extractor.advance()
                            }
                        }
                    }
                    if (!decoderDone) {
                        val decOutIdx = decoder.dequeueOutputBuffer(decInfo, TIMEOUT_US)
                        if (decOutIdx >= 0) {
                            val decOutBuf = decoder.getOutputBuffer(decOutIdx)
                            val isEos = (decInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                            if (decOutBuf != null && decInfo.size > 0) {
                                val bytes = ByteArray(decInfo.size)
                                decOutBuf.position(decInfo.offset)
                                decOutBuf.get(bytes)
                                val converted = resampleAndMixPcm16(bytes, bytes.size, inSampleRate, inChannels, outSampleRate, outChannels)
                                feedEncoderBytes(encoder, converted, syntheticPtsUs, false)
                                val frames = converted.size / (2 * outChannels)
                                syntheticPtsUs += (frames * 1_000_000L) / outSampleRate
                            }
                            decoder.releaseOutputBuffer(decOutIdx, false)
                            if (isEos) {
                                feedEncoderBytes(encoder, ByteArray(0), syntheticPtsUs, true)
                                decoderDone = true
                            }
                        }
                    }
                }

                // 2. Drain encoder -> muxer
                var drainLoop = true
                while (drainLoop) {
                    val encOutIdx = encoder.dequeueOutputBuffer(encInfo, TIMEOUT_US)
                    when {
                        encOutIdx == MediaCodec.INFO_TRY_AGAIN_LATER -> drainLoop = false
                        encOutIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            if (!muxerStarted) {
                                muxerTrackIdx = muxer.addTrack(encoder.outputFormat)
                                muxer.start()
                                muxerStarted = true
                            }
                        }
                        encOutIdx >= 0 -> {
                            val encodedData = encoder.getOutputBuffer(encOutIdx)
                            if (encodedData != null && encInfo.size > 0 && muxerStarted &&
                                (encInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0
                            ) {
                                encodedData.position(encInfo.offset)
                                encodedData.limit(encInfo.offset + encInfo.size)
                                muxer.writeSampleData(muxerTrackIdx, encodedData, encInfo)
                            }
                            encoder.releaseOutputBuffer(encOutIdx, false)
                            if ((encInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                                encoderDone = true
                                drainLoop = false
                            }
                        }
                        else -> drainLoop = false
                    }
                }
            }
            return muxerStarted
        } finally {
            runCatching { decoder?.stop(); decoder?.release() }
            runCatching { encoder?.stop(); encoder?.release() }
            runCatching { if (muxerStarted) muxer?.stop(); muxer?.release() }
            runCatching { extractor.release() }
        }
    }

    private fun feedEncoderBytes(encoder: MediaCodec, data: ByteArray, ptsUs: Long, eos: Boolean) {
        var offset = 0
        if (eos && data.isEmpty()) {
            val idx = encoder.dequeueInputBuffer(TIMEOUT_US * 4)
            if (idx >= 0) {
                encoder.queueInputBuffer(idx, 0, 0, ptsUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
            }
            return
        }
        while (offset < data.size) {
            val idx = encoder.dequeueInputBuffer(TIMEOUT_US * 4)
            if (idx >= 0) {
                val buf = encoder.getInputBuffer(idx)!!
                buf.clear()
                val chunk = minOf(buf.remaining(), data.size - offset)
                buf.put(data, offset, chunk)
                encoder.queueInputBuffer(idx, 0, chunk, ptsUs, 0)
                offset += chunk
            }
        }
    }

    private fun resampleAndMixPcm16(
        src: ByteArray,
        length: Int,
        inRate: Int,
        inChannels: Int,
        outRate: Int,
        outChannels: Int
    ): ByteArray {
        if (inRate == outRate && inChannels == outChannels) {
            return src.copyOf(length)
        }
        val bytesPerInFrame = 2 * inChannels
        val inFrames = length / bytesPerInFrame
        if (inFrames <= 0) return ByteArray(0)
        val outFrames = ((inFrames.toLong() * outRate) / inRate).toInt().coerceAtLeast(1)
        val out = ByteArray(outFrames * 2 * outChannels)

        for (of in 0 until outFrames) {
            val srcFrame = ((of.toLong() * inRate) / outRate).toInt().coerceIn(0, inFrames - 1)
            val srcOffset = srcFrame * bytesPerInFrame
            val sampleL = ((src[srcOffset + 1].toInt() shl 8) or (src[srcOffset].toInt() and 0xFF)).toShort().toInt()
            val sampleR = if (inChannels >= 2) {
                ((src[srcOffset + 3].toInt() shl 8) or (src[srcOffset + 2].toInt() and 0xFF)).toShort().toInt()
            } else sampleL

            val outOffset = of * 2 * outChannels
            if (outChannels == 1) {
                val mono = ((sampleL + sampleR) / 2).coerceIn(-32768, 32767)
                out[outOffset] = (mono and 0xFF).toByte()
                out[outOffset + 1] = ((mono shr 8) and 0xFF).toByte()
            } else {
                out[outOffset] = (sampleL and 0xFF).toByte()
                out[outOffset + 1] = ((sampleL shr 8) and 0xFF).toByte()
                out[outOffset + 2] = (sampleR and 0xFF).toByte()
                out[outOffset + 3] = ((sampleR shr 8) and 0xFF).toByte()
            }
        }
        return out
    }
}
