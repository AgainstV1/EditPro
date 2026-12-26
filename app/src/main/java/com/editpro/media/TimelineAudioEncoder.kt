package com.editpro.media

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import com.editpro.model.AssetKind
import com.editpro.model.MediaAsset
import com.editpro.model.ResolvedClip
import com.editpro.model.TimelineEngine
import com.editpro.model.TimelineTrack
import com.editpro.model.TrackState
import java.io.File

/**
 * Mixes the timeline's audio clips and encodes them to AAC for the exported MP4.
 *
 * The video renderer previously wrote a video-only file, so exports were silent. This produces a
 * single stereo AAC track at 44.1 kHz: every audible audio clip is decoded, linearly resampled
 * onto the 44.1 kHz grid, positioned by its timeline start, and summed with its volume,
 * equal-power pan, fades and volume automation applied.
 *
 * Deliberate limits (kept simple and predictable):
 *  - PCM is decoded, mixed and encoded in small blocks, so there is no length cap;
 *  - mute, hide, and audio-track solo are honoured;
 *  - clip `speed` shifts the source read position (pitch follows, as there is no time-stretch).
 *
 * Everything is wrapped by the caller: a failure here must never fail the video export.
 */
object TimelineAudioEncoder {

    const val SAMPLE_RATE = 44100
    const val CHANNELS = 2
    private const val BIT_RATE = 128_000

    data class Sample(val data: ByteArray, val ptsUs: Long, val flags: Int)
    data class EncodedAudio(val format: MediaFormat, val samples: List<Sample>)

    /** Returns null when the timeline has no audible audio, or when anything goes wrong. */
    fun encode(
        clips: List<ResolvedClip>,
        assets: Map<String, MediaAsset>,
        trackStates: Map<TimelineTrack, TrackState>,
        fromSec: Double,
        toSec: Double,
        onProgress: (Float) -> Unit = {}
    ): EncodedAudio? {
        val anySolo = listOf(TimelineTrack.AUDIO, TimelineTrack.AUDIO2).any { trackStates[it]?.solo == true }
        val audible = clips.filter { rc ->
            val ts = trackStates[rc.clip.track]
            val soloAllowed = !anySolo || ts?.solo == true
            val asset = rc.clip.assetId?.let { assets[it] }
            // Audio tracks, and video clips on a visual track: the sound recorded in the footage.
            // The same rule as AudioMixMath.hasPreviewAudio, so preview and export match.
            val carriesAudio = rc.clip.track.isAudio ||
                (rc.clip.track.isVisual && asset?.kind == AssetKind.VIDEO)
            carriesAudio &&
                asset != null &&
                ts?.muted != true &&
                ts?.hidden != true &&
                soloAllowed &&
                rc.end > fromSec &&
                rc.start < toSec
        }
        if (audible.isEmpty()) return null

        return mixAndEncode(audible, assets, fromSec, toSec, onProgress)
    }

    // ---------------------------------------------------------------- streaming source

    /** Forward-only PCM reader that holds only the last few decoded chunks of one file. */
    private class PcmStream(path: String, startSec: Double) {
        private val extractor = MediaExtractor()
        private var codec: MediaCodec? = null
        private val info = MediaCodec.BufferInfo()
        private val chunks = ArrayDeque<Pair<Long, ShortArray>>()
        private var nextFrame = -1L
        private var inputDone = false
        private var ended = false
        private var idle = 0
        var sampleRate = SAMPLE_RATE
            private set
        var channels = CHANNELS
            private set

        init {
            try {
                extractor.setDataSource(path)
                val track = (0 until extractor.trackCount).first {
                    extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
                }
                val format = extractor.getTrackFormat(track)
                extractor.selectTrack(track)
                sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                if (startSec > 1.0) {
                    extractor.seekTo(((startSec - 0.5) * 1_000_000).toLong(), MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
                } else {
                    nextFrame = 0L
                }
                codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!).apply {
                    configure(format, null, null, 0)
                    start()
                }
            } catch (e: Exception) {
                release()
                throw e
            }
        }

        private fun decodeMore() {
            val c = codec ?: return
            if (!inputDone) {
                val i = c.dequeueInputBuffer(0L)
                if (i >= 0) {
                    val size = c.getInputBuffer(i)?.let { extractor.readSampleData(it, 0) } ?: -1
                    if (size < 0) {
                        c.queueInputBuffer(i, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        inputDone = true
                    } else {
                        c.queueInputBuffer(i, 0, size, extractor.sampleTime, 0)
                        extractor.advance()
                    }
                }
            }
            val o = c.dequeueOutputBuffer(info, 5_000L)
            if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                sampleRate = c.outputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                channels = c.outputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            } else if (o >= 0) {
                idle = 0
                val buf = c.getOutputBuffer(o)
                if (info.size > 0 && buf != null) {
                    buf.position(info.offset)
                    buf.limit(info.offset + info.size)
                    val pcm = ShortArray(info.size / 2)
                    buf.asShortBuffer().get(pcm)
                    if (nextFrame < 0) nextFrame = info.presentationTimeUs * sampleRate / 1_000_000
                    chunks.addLast(nextFrame to pcm)
                    nextFrame += pcm.size / channels
                    if (chunks.size > 8) chunks.removeFirst()
                }
                c.releaseOutputBuffer(o, false)
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) ended = true
            } else if (++idle > 400) {
                ended = true // stalled decoder: give up on this clip rather than hang
            }
        }

        /** Sample in -1..1, or null past the end of the file. */
        fun sample(frame: Long, ch: Int): Float? {
            while (!ended && (nextFrame < 0 || frame >= nextFrame)) decodeMore()
            if (frame >= nextFrame) return null
            for (i in chunks.indices.reversed()) {
                val (start, pcm) = chunks[i]
                if (frame >= start) {
                    val c = if (ch < channels) ch else 0
                    return pcm[(frame - start).toInt() * channels + c] / 32768f
                }
            }
            return 0f
        }

        fun release() {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { extractor.release() }
            codec = null
        }
    }

    // ---------------------------------------------------------------- mix + encode

    /** Mixes one small block at a time straight into the AAC encoder, so length does not cost RAM. */
    private fun mixAndEncode(
        clips: List<ResolvedClip>,
        assets: Map<String, MediaAsset>,
        fromSec: Double,
        toSec: Double,
        onProgress: (Float) -> Unit
    ): EncodedAudio? {
        val totalFrames = ((toSec - fromSec) * SAMPLE_RATE).toLong()
        if (totalFrames <= 0) return null

        val streams = HashMap<String, PcmStream>()
        val failed = HashSet<String>()
        var encoder: MediaCodec? = null
        var mixedAnything = false

        fun mixBlock(first: Long, out: FloatArray, frames: Int) {
            for (rc in clips) {
                val clip = rc.clip
                val startFrame = ((rc.start - fromSec) * SAMPLE_RATE).toLong().coerceAtLeast(0)
                val endFrame = ((rc.end - fromSec) * SAMPLE_RATE).toLong().coerceAtMost(totalFrames)
                if (endFrame <= first) {
                    streams.remove(clip.id)?.release()
                    continue
                }
                if (startFrame >= first + frames || clip.id in failed) continue
                val path = assets[clip.assetId]?.localPath ?: continue
                if (!File(path).exists()) continue

            val baseGain = (clip.volume / 100.0).coerceIn(0.0, 2.0)
            val safeSpeed = if (clip.speed.isFinite()) clip.speed.coerceIn(0.25, 4.0) else 1.0
            val safeTrimIn = if (clip.trimIn.isFinite()) clip.trimIn.coerceAtLeast(0.0) else 0.0
            val pan = if (clip.audioPan.isFinite()) (clip.audioPan / 100.0).coerceIn(-1.0, 1.0) else 0.0
            val leftPan = kotlin.math.cos((pan + 1.0) * Math.PI * 0.25).toFloat() * 1.4142135f
            val rightPan = kotlin.math.sin((pan + 1.0) * Math.PI * 0.25).toFloat() * 1.4142135f

                val stream = streams[clip.id] ?: try {
                    val localStart = (fromSec + first.toDouble() / SAMPLE_RATE - rc.start).coerceAtLeast(0.0)
                    PcmStream(path, safeTrimIn + localStart * safeSpeed).also { streams[clip.id] = it }
                } catch (_: Exception) {
                    failed.add(clip.id)
                    continue
                }

                try {
                    for (n in maxOf(startFrame, first) until minOf(endFrame, first + frames)) {
                        val localT = fromSec + n.toDouble() / SAMPLE_RATE - rc.start
                        if (localT < 0.0) continue
                        val srcPos = (safeTrimIn + localT * safeSpeed) * stream.sampleRate
                        val srcFrame = srcPos.toLong()
                        val frac = (srcPos - srcFrame).toFloat().coerceIn(0f, 1f)
                        val gain = (baseGain * TimelineEngine.audioEnvelope(clip, localT, rc.duration)).toFloat()
                        if (gain == 0f) continue
                        val outBase = (n - first).toInt() * CHANNELS
                        for (ch in 0 until CHANNELS) {
                            val s0 = stream.sample(srcFrame, ch) ?: break
                            val s1 = stream.sample(srcFrame + 1, ch) ?: s0
                            out[outBase + ch] += (s0 + (s1 - s0) * frac) * gain * if (ch == 0) leftPan else rightPan
                            mixedAnything = true
                        }
                    }
                } catch (_: IllegalStateException) {
                    failed.add(clip.id)
                    streams.remove(clip.id)?.release()
                }
            }
        }

        try {
            val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, SAMPLE_RATE, CHANNELS).apply {
                setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                setInteger(MediaFormat.KEY_BIT_RATE, BIT_RATE)
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16384)
            }
            encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
            encoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            encoder.start()

            var outputFormat: MediaFormat? = null
            val samples = ArrayList<Sample>()
            val info = MediaCodec.BufferInfo()
            val block = FloatArray(1024 * CHANNELS)
            var framePos = 0L
            var blocks = 0
            var inputDone = false
            var outputDone = false

            while (!outputDone) {
                if (!inputDone) {
                    val inIdx = encoder.dequeueInputBuffer(10_000L)
                    if (inIdx >= 0) {
                        val buffer = encoder.getInputBuffer(inIdx) ?: return null
                        buffer.clear()
                        val ptsUs = framePos * 1_000_000L / SAMPLE_RATE
                        val frames = minOf(1024L, totalFrames - framePos, buffer.capacity() / (2L * CHANNELS)).toInt()
                        if (frames <= 0) {
                            encoder.queueInputBuffer(inIdx, 0, 0, ptsUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            block.fill(0f)
                            mixBlock(framePos, block, frames)
                            val shorts = ShortArray(frames * CHANNELS) {
                                (block[it].coerceIn(-1f, 1f) * 32767f).toInt().toShort()
                            }
                            buffer.asShortBuffer().put(shorts)
                            encoder.queueInputBuffer(inIdx, 0, shorts.size * 2, ptsUs, 0)
                            framePos += frames
                            if (blocks++ % 200 == 0) onProgress(framePos.toFloat() / totalFrames)
                        }
                    }
                }

                val outIdx = encoder.dequeueOutputBuffer(info, if (inputDone) 10_000L else 0L)
                when {
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        outputFormat = encoder.outputFormat
                    }
                    outIdx >= 0 -> {
                        if (info.size > 0 && (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                            val outBuf = encoder.getOutputBuffer(outIdx)
                            if (outBuf != null) {
                                outBuf.position(info.offset)
                                outBuf.limit(info.offset + info.size)
                                val bytes = ByteArray(info.size)
                                outBuf.get(bytes)
                                samples.add(Sample(bytes, info.presentationTimeUs, info.flags))
                            }
                        }
                        encoder.releaseOutputBuffer(outIdx, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
                    }
                }
            }

            val fmt = outputFormat ?: return null
            if (samples.isEmpty() || !mixedAnything) return null
            return EncodedAudio(fmt, samples)
        } catch (e: java.util.concurrent.CancellationException) {
            throw e
        } catch (e: Exception) {
            return null
        } finally {
            runCatching { encoder?.stop() }
            streams.values.forEach { it.release() }
            runCatching { encoder?.release() }
        }
    }
}
