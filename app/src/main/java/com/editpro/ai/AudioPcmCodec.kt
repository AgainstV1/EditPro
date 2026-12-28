package com.editpro.ai

import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.max
import kotlin.math.min

/**
 * Decodes any Android-supported audio or video file (MP4, M4A, AAC, MP3, WAV, FLAC, OGG)
 * into mono 16-bit PCM and writes standard RIFF WAV files for on-device Whisper & denoising.
 */
object AudioPcmCodec {

    const val TARGET_SAMPLE_RATE = 16_000

    fun decodeToMono16k(file: File, targetRate: Int = TARGET_SAMPLE_RATE, maxDurationSec: Double = 600.0): ShortArray? {
        if (!file.isFile || file.length() == 0L) return null
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        return try {
            extractor.setDataSource(file.absolutePath)
            var audioTrack = -1
            var format: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val f = extractor.getTrackFormat(i)
                val mime = f.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("audio/")) {
                    audioTrack = i
                    format = f
                    break
                }
            }
            if (audioTrack < 0 || format == null) return null
            val mime = format.getString(MediaFormat.KEY_MIME) ?: return null
            extractor.selectTrack(audioTrack)

            var srcRate = if (format.containsKey(MediaFormat.KEY_SAMPLE_RATE)) format.getInteger(MediaFormat.KEY_SAMPLE_RATE) else targetRate
            var channels = if (format.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) max(1, format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)) else 1
            var isFloatPcm = format.containsKey(MediaFormat.KEY_PCM_ENCODING) &&
                format.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT

            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(format, null, null, 0)
            codec.start()

            val maxSrcSamples = (maxDurationSec * max(8_000, srcRate)).toLong()
            val monoSamples = ArrayList<Short>(min(maxSrcSamples.toInt(), srcRate * 30))
            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false

            while (!outputDone && monoSamples.size < maxSrcSamples) {
                if (!inputDone) {
                    val inIdx = codec.dequeueInputBuffer(10_000L)
                    if (inIdx >= 0) {
                        val inBuf = codec.getInputBuffer(inIdx)
                        val size = if (inBuf != null) extractor.readSampleData(inBuf, 0) else -1
                        if (size < 0) {
                            codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            codec.queueInputBuffer(inIdx, 0, size, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }
                val outIdx = codec.dequeueOutputBuffer(info, 10_000L)
                when {
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val outFmt = codec.outputFormat
                        if (outFmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                            srcRate = max(8_000, outFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE))
                        }
                        if (outFmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                            channels = max(1, outFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT))
                        }
                        if (outFmt.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                            isFloatPcm = outFmt.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
                        }
                    }
                    outIdx >= 0 -> {
                        val outBuf = codec.getOutputBuffer(outIdx)
                        if (outBuf != null && info.size > 0) {
                            outBuf.position(info.offset)
                            outBuf.limit(info.offset + info.size)
                            outBuf.order(ByteOrder.LITTLE_ENDIAN)
                            if (isFloatPcm) {
                                val fb = outBuf.asFloatBuffer()
                                val frameCount = fb.remaining() / channels
                                for (f in 0 until frameCount) {
                                    var sum = 0f
                                    for (c in 0 until channels) sum += fb.get()
                                    val v = (sum / channels).coerceIn(-1f, 1f)
                                    monoSamples.add((v * 32767f).toInt().toShort())
                                }
                            } else {
                                val sb = outBuf.asShortBuffer()
                                val frameCount = sb.remaining() / channels
                                for (f in 0 until frameCount) {
                                    var sum = 0
                                    for (c in 0 until channels) sum += sb.get().toInt()
                                    monoSamples.add((sum / channels).coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort())
                                }
                            }
                        }
                        codec.releaseOutputBuffer(outIdx, false)
                        if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) outputDone = true
                    }
                }
            }
            if (monoSamples.isEmpty()) return null
            val raw = ShortArray(monoSamples.size) { monoSamples[it] }
            if (srcRate == targetRate) raw else resampleLinear(raw, srcRate, targetRate)
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { extractor.release() }
        }
    }

    fun resampleLinear(src: ShortArray, srcRate: Int, dstRate: Int): ShortArray {
        if (src.isEmpty() || srcRate <= 0 || dstRate <= 0 || srcRate == dstRate) return src
        val ratio = srcRate.toDouble() / dstRate.toDouble()
        val dstLen = max(1, (src.size / ratio).toInt())
        val dst = ShortArray(dstLen)
        val last = src.size - 1
        for (i in 0 until dstLen) {
            val pos = i * ratio
            val i0 = pos.toInt().coerceIn(0, last)
            val i1 = min(last, i0 + 1)
            val frac = pos - i0
            val v = src[i0] + (src[i1] - src[i0]) * frac
            dst[i] = v.toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }
        return dst
    }

    fun encodeWav16Mono(pcm: ShortArray, sampleRate: Int = TARGET_SAMPLE_RATE): ByteArray {
        val dataSize = pcm.size * 2
        val byteRate = sampleRate * 2
        val out = ByteArrayOutputStream(44 + dataSize)
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray(Charsets.US_ASCII))
            putInt(36 + dataSize)
            put("WAVE".toByteArray(Charsets.US_ASCII))
            put("fmt ".toByteArray(Charsets.US_ASCII))
            putInt(16) // PCM chunk size
            putShort(1) // PCM format
            putShort(1) // mono
            putInt(sampleRate)
            putInt(byteRate)
            putShort(2) // block align
            putShort(16) // bits per sample
            put("data".toByteArray(Charsets.US_ASCII))
            putInt(dataSize)
        }
        out.write(header.array())
        val pcmBuf = ByteBuffer.allocate(dataSize).order(ByteOrder.LITTLE_ENDIAN)
        for (s in pcm) pcmBuf.putShort(s)
        out.write(pcmBuf.array())
        return out.toByteArray()
    }

    fun writeWav16Mono(file: File, pcm: ShortArray, sampleRate: Int = TARGET_SAMPLE_RATE) {
        file.writeBytes(encodeWav16Mono(pcm, sampleRate))
    }
}
