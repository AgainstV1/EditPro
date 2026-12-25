package com.editpro.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.os.Process
import com.editpro.model.AssetKind
import com.editpro.model.MediaAsset
import com.editpro.model.ResolvedClip
import com.editpro.model.TimelineTrack
import com.editpro.model.TrackState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs
import kotlin.math.max

/**
 * Real-time low-latency stereo `AudioTrack` preview engine for EditPro.
 *
 * - Decodes audio tracks (`AUDIO`, `AUDIO2`) and embedded audio inside `VIDEO` clips
 *   asynchronously into a byte-bounded (~64 MB) PCM cache using `MediaExtractor` + `MediaCodec`.
 * - Mixes active clips in `1024`-frame (~23 ms) chunks with linear resampling, volume, fades,
 *   volume automation keyframes, stereo pan, mute/solo, and JKL forward/reverse shuttle.
 * - Publishes real stereo peak dBFS levels via [meterLevels] directly from the mixed PCM output.
 */
class LiveAudioEngine {

    data class Snapshot(
        val isPlaying: Boolean = false,
        val playheadSec: Double = 0.0,
        val playbackRate: Double = 1.0,
        val clips: List<ResolvedClip> = emptyList(),
        val assetsById: Map<String, MediaAsset> = emptyMap(),
        val trackStates: Map<TimelineTrack, TrackState> = emptyMap()
    )

    data class MixSettings(
        val trackGains: Map<TimelineTrack, Float> = emptyMap(),
        val trackPans: Map<TimelineTrack, Float> = emptyMap(),
        val duckingEnabled: Boolean = false,
        val duckAmountDb: Float = DocumentaryAudioTools.DEFAULT_DUCK_AMOUNT_DB,
        val duckFadeMs: Int = (DocumentaryAudioTools.DEFAULT_DUCK_FADE_SEC * 1000f).toInt(),
        val voiceTrack: TimelineTrack = TimelineTrack.AUDIO,
        val equalPowerFades: Boolean = false
    )

    private val _meterLevels = MutableStateFlow(AudioMixMath.AudioMeterLevels.SILENT)
    val meterLevels: StateFlow<AudioMixMath.AudioMeterLevels> = _meterLevels.asStateFlow()

    private val snapshotRef = AtomicReference(Snapshot())
    private val mixSettingsRef = AtomicReference(MixSettings())
    private val voiceWindowsRef = AtomicReference<List<Pair<Double, Double>>>(emptyList())
    private val released = AtomicBoolean(false)
    private val decodeInFlight = HashSet<String>()
    private val noAudioAssets = HashSet<String>()

    // Adaptive heap-based LRU cache for decoded PCM windows (24 MB–64 MB total, ~16 MB per window)
    private val heapBytes = Runtime.getRuntime().maxMemory().coerceAtLeast(64L * 1024L * 1024L)
    private val maxCacheBytes = (heapBytes / 8L).coerceIn(24L * 1024L * 1024L, 64L * 1024L * 1024L)
    private val maxSingleAssetBytes = 16L * 1024L * 1024L // ~45s of 44.1kHz stereo 16-bit PCM per window
    private val eofWindowAssets = HashSet<String>()
    private var cachedBytes = 0L
    private val pcmCache = object : LinkedHashMap<String, AudioMixMath.DecodedPcm>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, AudioMixMath.DecodedPcm>?): Boolean {
            if (eldest != null && cachedBytes > maxCacheBytes && size > 1) {
                cachedBytes -= eldest.value.byteSize
                return true
            }
            return false
        }
    }

    private val decodeExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "EditPro-Audio-Decode").apply { isDaemon = true; priority = Thread.NORM_PRIORITY - 1 }
    }

    private var audioThread: Thread? = null

    @Volatile
    private var audioCursorSec = 0.0

    @Volatile
    private var pendingSeekFlush = false

    @Volatile
    private var lastObservedPlayhead = 0.0

    init {
        startAudioThread()
    }

    /**
     * Updates live preview track gain/pan, auto-ducking, and fade-curve settings independently
     * of [updateState], so playhead/snapshot pushes never overwrite mixer parameters.
     */
    fun updateMixSettings(
        trackGains: Map<TimelineTrack, Float> = emptyMap(),
        trackPans: Map<TimelineTrack, Float> = emptyMap(),
        duckingEnabled: Boolean = false,
        duckAmountDb: Float = DocumentaryAudioTools.DEFAULT_DUCK_AMOUNT_DB,
        duckFadeMs: Int = (DocumentaryAudioTools.DEFAULT_DUCK_FADE_SEC * 1000f).toInt(),
        voiceTrack: TimelineTrack = TimelineTrack.AUDIO,
        equalPowerFades: Boolean = false
    ) {
        val next = MixSettings(
            trackGains = HashMap(trackGains),
            trackPans = HashMap(trackPans),
            duckingEnabled = duckingEnabled,
            duckAmountDb = duckAmountDb,
            duckFadeMs = duckFadeMs.coerceAtLeast(0),
            voiceTrack = voiceTrack,
            equalPowerFades = equalPowerFades
        )
        val prev = mixSettingsRef.getAndSet(next)
        if (prev.voiceTrack != next.voiceTrack || (!prev.duckingEnabled && next.duckingEnabled)) {
            refreshVoiceWindows(snapshotRef.get(), next)
        }
    }

    private fun refreshVoiceWindows(snap: Snapshot, mix: MixSettings) {
        voiceWindowsRef.set(
            if (mix.duckingEnabled) {
                DocumentaryAudioTools.computeVoiceWindows(
                    clips = snap.clips.map { it.clip },
                    assetsById = snap.assetsById,
                    voiceTrack = mix.voiceTrack
                )
            } else {
                emptyList()
            }
        )
    }

    fun updatePlayhead(playheadSec: Double, isPlaying: Boolean) {
        val prev = snapshotRef.get()
        if (prev.playheadSec == playheadSec && prev.isPlaying == isPlaying) return
        val next = prev.copy(playheadSec = playheadSec, isPlaying = isPlaying)
        snapshotRef.set(next)
        if (!prev.isPlaying && isPlaying) {
            audioCursorSec = playheadSec
            lastObservedPlayhead = playheadSec
            pendingSeekFlush = true
        } else if (isPlaying && abs(playheadSec - lastObservedPlayhead) > 0.18) {
            audioCursorSec = playheadSec
            pendingSeekFlush = true
        }
        lastObservedPlayhead = playheadSec
    }

    fun updateState(snapshot: Snapshot) {
        val prev = snapshotRef.getAndSet(snapshot)
        if (!prev.isPlaying && snapshot.isPlaying) {
            audioCursorSec = snapshot.playheadSec
            lastObservedPlayhead = snapshot.playheadSec
            pendingSeekFlush = true
        } else if (snapshot.isPlaying && abs(snapshot.playheadSec - lastObservedPlayhead) > 0.18) {
            audioCursorSec = snapshot.playheadSec
            pendingSeekFlush = true
        }
        lastObservedPlayhead = snapshot.playheadSec

        // Only scan/prefetch PCM cache and recompute voice windows when clip list or assets change
        if (prev.clips !== snapshot.clips || prev.assetsById !== snapshot.assetsById) {
            refreshVoiceWindows(snapshot, mixSettingsRef.get())
            for (rc in snapshot.clips) {
                val asset = rc.clip.assetId?.let { snapshot.assetsById[it] } ?: continue
                if (AudioMixMath.hasPreviewAudio(rc.clip.track, asset)) {
                    prefetchAsset(asset)
                }
            }
        }
    }

    fun notifySeek(seconds: Double) {
        audioCursorSec = max(0.0, seconds)
        lastObservedPlayhead = audioCursorSec
        pendingSeekFlush = true
    }

    fun prefetchAsset(asset: MediaAsset, startSec: Double = 0.0, forceRefresh: Boolean = false) {
        if (released.get()) return
        if (asset.kind != AssetKind.AUDIO && asset.kind != AssetKind.VIDEO) return
        val path = asset.localPath ?: return
        if (path.isBlank()) return
        val clampedStart = max(0.0, startSec)

        synchronized(pcmCache) {
            if (asset.id in noAudioAssets || asset.id in decodeInFlight) return
            if (!forceRefresh && pcmCache.containsKey(asset.id)) return
            decodeInFlight.add(asset.id)
        }

        runCatching {
            decodeExecutor.execute {
                val (decoded, reachedEof) = try {
                    decodeAudioWindowToPcm(path, maxSingleAssetBytes, clampedStart)
                } catch (_: OutOfMemoryError) {
                    synchronized(pcmCache) {
                        pcmCache.clear()
                        cachedBytes = 0L
                    }
                    null to false
                } catch (_: Throwable) {
                    null to false
                }
                synchronized(pcmCache) {
                    decodeInFlight.remove(asset.id)
                    if (decoded == null || decoded.frameCount == 0) {
                        if (clampedStart <= 0.01) {
                            noAudioAssets.add(asset.id)
                        }
                    } else {
                        val prev = pcmCache.put(asset.id, decoded)
                        if (prev != null) cachedBytes -= prev.byteSize
                        cachedBytes += decoded.byteSize
                        if (reachedEof) eofWindowAssets.add(asset.id) else eofWindowAssets.remove(asset.id)
                    }
                }
            }
        }.onFailure {
            synchronized(pcmCache) { decodeInFlight.remove(asset.id) }
        }
    }

    private fun startAudioThread() {
        val thread = Thread({
            runCatching { Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO) }
            val blockFrames = 1024
            val pcmBlock = ShortArray(blockFrames * AudioMixMath.CHANNELS)
            val scratchL = FloatArray(blockFrames)
            val scratchR = FloatArray(blockFrames)
            var track: AudioTrack? = null
            var wasPlaying = false

            try {
                track = createAudioTrack(blockFrames)
                track?.play()

                while (!released.get()) {
                    val snap = snapshotRef.get()
                    if (!snap.isPlaying || snap.playbackRate == 0.0) {
                        if (wasPlaying) {
                            runCatching {
                                track?.pause()
                                track?.flush()
                            }
                            wasPlaying = false
                        }
                        val curMeters = _meterLevels.value
                        if (curMeters.leftDb > AudioMixMath.MIN_DB || curMeters.rightDb > AudioMixMath.MIN_DB) {
                            _meterLevels.value = AudioMixMath.decayMeters(curMeters)
                        }
                        Thread.sleep(24)
                        continue
                    }

                    if (!wasPlaying) {
                        runCatching { track?.play() }
                        wasPlaying = true
                    }

                    if (pendingSeekFlush) {
                        pendingSeekFlush = false
                        runCatching {
                            track?.pause()
                            track?.flush()
                            track?.play()
                        }
                    }

                    // Keep audio cursor gently locked to monotonic playhead clock (within ~80ms)
                    val drift = snap.playheadSec - audioCursorSec
                    if (abs(drift) > 0.14) {
                        audioCursorSec = snap.playheadSec
                    }

                    val cacheSnapshot: Map<String, AudioMixMath.DecodedPcm> = synchronized(pcmCache) {
                        HashMap(pcmCache)
                    }

                    val mix = mixSettingsRef.get()
                    val startSec = audioCursorSec

                    // Sliding-window prefetch: ensure active long clips stay decoded past the 45s mark.
                    for (rc in snap.clips) {
                        if (startSec < rc.start - 1.0 || startSec > rc.end + 1.0) continue
                        val asset = rc.clip.assetId?.let { snap.assetsById[it] } ?: continue
                        if (!AudioMixMath.hasPreviewAudio(rc.clip.track, asset)) continue
                        val localT = (startSec - rc.start).coerceAtLeast(0.0)
                        val srcSec = rc.clip.trimIn + localT * rc.clip.speed
                        val existing = cacheSnapshot[asset.id]
                        val needsRefresh = if (existing == null) {
                            true
                        } else if (srcSec < existing.startSec) {
                            true
                        } else {
                            val nearEnd = srcSec > existing.endSec - 8.0
                            val pastEnd = srcSec >= existing.endSec
                            val atEof = synchronized(pcmCache) { asset.id in eofWindowAssets }
                            (nearEnd || pastEnd) && !atEof
                        }
                        if (needsRefresh) {
                            val windowStart = (srcSec - 4.0).coerceAtLeast(0.0)
                            prefetchAsset(asset, startSec = windowStart, forceRefresh = existing != null)
                        }
                    }

                    val mixed = AudioMixMath.mixBlock(
                        clips = snap.clips,
                        assetsById = snap.assetsById,
                        decodedByAssetId = cacheSnapshot,
                        trackStates = snap.trackStates,
                        startTimelineSec = startSec,
                        frameCount = blockFrames,
                        outPcm = pcmBlock,
                        sampleRate = AudioMixMath.SAMPLE_RATE,
                        playbackRate = snap.playbackRate,
                        trackGains = mix.trackGains,
                        trackPans = mix.trackPans,
                        duckingEnabled = mix.duckingEnabled,
                        duckAmountDb = mix.duckAmountDb,
                        duckFadeSec = mix.duckFadeMs / 1000f,
                        voiceWindows = voiceWindowsRef.get(),
                        voiceTrack = mix.voiceTrack,
                        equalPowerFades = mix.equalPowerFades,
                        scratchL = scratchL,
                        scratchR = scratchR
                    )

                    if (mixed) {
                        _meterLevels.value = AudioMixMath.computeMeterLevels(
                            pcm = pcmBlock,
                            frameCount = blockFrames,
                            previous = _meterLevels.value
                        )
                    } else {
                        pcmBlock.fill(0)
                        val curMeters = _meterLevels.value
                        if (curMeters.leftDb > AudioMixMath.MIN_DB || curMeters.rightDb > AudioMixMath.MIN_DB) {
                            _meterLevels.value = AudioMixMath.decayMeters(curMeters, decayDb = 3.2f)
                        }
                    }

                    val at = track
                    if (at != null && at.state == AudioTrack.STATE_INITIALIZED) {
                        at.write(pcmBlock, 0, pcmBlock.size, AudioTrack.WRITE_BLOCKING)
                    } else {
                        Thread.sleep(22)
                    }

                    audioCursorSec = max(0.0, startSec + (blockFrames.toDouble() / AudioMixMath.SAMPLE_RATE) * snap.playbackRate)
                }
            } catch (_: InterruptedException) {
                // Clean exit
            } finally {
                runCatching { track?.stop() }
                runCatching { track?.release() }
                _meterLevels.value = AudioMixMath.AudioMeterLevels.SILENT
            }
        }, "EditPro-Live-Audio").apply {
            isDaemon = true
        }
        audioThread = thread
        thread.start()
    }

    private fun createAudioTrack(blockFrames: Int): AudioTrack? = runCatching {
        val minBuf = AudioTrack.getMinBufferSize(
            AudioMixMath.SAMPLE_RATE,
            AudioFormat.CHANNEL_OUT_STEREO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(blockFrames * AudioMixMath.CHANNELS * 2)
        val bufferSize = max(minBuf, blockFrames * AudioMixMath.CHANNELS * 2 * 3)
        AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(AudioMixMath.SAMPLE_RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                    .build()
            )
            .setBufferSizeInBytes(bufferSize)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
    }.getOrNull()

    /**
     * Returns normalized (`0f..1f`) waveform peaks for [uri], reusing the decoded PCM cache
     * when available. Call from a background thread (e.g. `Dispatchers.IO`).
     */
    fun extractPeaksForUri(
        context: Context,
        uri: Uri,
        buckets: Int = 128
    ): List<Float> {
        if (released.get() || buckets <= 0) return emptyList()
        val decoded = getOrDecodePcmForUri(context, uri) ?: return emptyList()
        return DocumentaryAudioTools.extractWaveformPeaksFromPcm(
            pcm = decoded.pcm,
            channels = decoded.channels,
            buckets = buckets
        )
    }

    /**
     * Measures simplified gated RMS -> LUFS loudness and peak-ceiling-safe normalization gain
     * for [uri], reusing the decoded PCM cache when available. Call from a background thread.
     */
    fun measureClipLoudness(
        context: Context,
        uri: Uri,
        targetLufs: Float = DocumentaryAudioTools.YOUTUBE_LUFS,
        peakCeilingDb: Float = DocumentaryAudioTools.YOUTUBE_CEILING_DB
    ): DocumentaryAudioTools.LoudnessStats? {
        if (released.get()) return null
        val decoded = getOrDecodePcmForUri(context, uri) ?: return null
        return DocumentaryAudioTools.computeLoudnessStatsFromPcm(
            pcm = decoded.pcm,
            targetLufs = targetLufs,
            peakCeilingDb = peakCeilingDb
        )
    }

    private fun getOrDecodePcmForUri(context: Context, uri: Uri): AudioMixMath.DecodedPcm? {
        val uriStr = uri.toString()
        if (uriStr.isBlank()) return null
        val uriKey = "uri:$uriStr"
        val matchedAssetId = snapshotRef.get().assetsById.values.firstOrNull { asset ->
            asset.uriString == uriStr || (uri.path != null && asset.localPath == uri.path)
        }?.id

        synchronized(pcmCache) {
            if (matchedAssetId != null) {
                pcmCache[matchedAssetId]?.let { return it }
            }
            pcmCache[uriKey]?.let { return it }
            if (uriKey in noAudioAssets || (matchedAssetId != null && matchedAssetId in noAudioAssets)) {
                return null
            }
        }

        val decoded = runCatching { decodeAudioToPcm(context, uri, maxSingleAssetBytes) }.getOrNull()
        synchronized(pcmCache) {
            if (decoded == null || decoded.frameCount == 0) {
                noAudioAssets.add(uriKey)
                return null
            }
            val cacheKey = matchedAssetId ?: uriKey
            val prev = pcmCache.put(cacheKey, decoded)
            if (prev != null) cachedBytes -= prev.byteSize
            cachedBytes += decoded.byteSize
        }
        return decoded
    }

    private fun decodeAudioToPcm(context: Context, uri: Uri, maxBytes: Long): AudioMixMath.DecodedPcm? {
        val extractor = MediaExtractor()
        return try {
            val scheme = uri.scheme
            if (scheme == null || scheme == "file") {
                val path = uri.path ?: return null
                if (!File(path).exists()) return null
                extractor.setDataSource(path)
            } else {
                extractor.setDataSource(context.applicationContext, uri, null)
            }
            decodeExtractor(extractor, maxBytes)
        } catch (_: Exception) {
            runCatching { extractor.release() }
            null
        }
    }

    private fun decodeAudioWindowToPcm(
        path: String,
        maxBytes: Long,
        startSec: Double
    ): Pair<AudioMixMath.DecodedPcm?, Boolean> {
        if (!File(path).exists()) return null to true
        val extractor = MediaExtractor()
        return try {
            extractor.setDataSource(path)
            decodeExtractorWindow(extractor, maxBytes, startSec)
        } catch (_: Exception) {
            runCatching { extractor.release() }
            null to false
        }
    }

    private fun decodeExtractor(extractor: MediaExtractor, maxBytes: Long): AudioMixMath.DecodedPcm? =
        decodeExtractorWindow(extractor, maxBytes, 0.0).first

    private fun decodeExtractorWindow(
        extractor: MediaExtractor,
        maxBytes: Long,
        requestedStartSec: Double
    ): Pair<AudioMixMath.DecodedPcm?, Boolean> {
        var codec: MediaCodec? = null
        try {
            var trackIndex = -1
            var format: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val f = extractor.getTrackFormat(i)
                val mime = f.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("audio/")) {
                    trackIndex = i
                    format = f
                    break
                }
            }
            if (trackIndex < 0 || format == null) return null to true
            val mime = format.getString(MediaFormat.KEY_MIME) ?: return null to true

            extractor.selectTrack(trackIndex)
            if (requestedStartSec > 0.01) {
                extractor.seekTo((requestedStartSec * 1_000_000.0).toLong(), MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            }
            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(format, null, null, 0)
            codec.start()

            var sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            val chunks = ArrayList<ShortArray>()
            var totalShorts = 0L
            val maxShorts = maxBytes / 2L
            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            var firstPtsUs = Long.MIN_VALUE

            while (!outputDone && !released.get() && totalShorts < maxShorts) {
                if (!inputDone) {
                    val inIdx = codec.dequeueInputBuffer(5_000L)
                    if (inIdx >= 0) {
                        val buffer = codec.getInputBuffer(inIdx)
                        val size = if (buffer != null) extractor.readSampleData(buffer, 0) else -1
                        if (size < 0) {
                            codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            codec.queueInputBuffer(inIdx, 0, size, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }

                val outIdx = codec.dequeueOutputBuffer(info, 5_000L)
                when {
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val of = codec.outputFormat
                        sampleRate = of.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        channels = of.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    }
                    outIdx >= 0 -> {
                        if (info.size > 0) {
                            if (firstPtsUs == Long.MIN_VALUE && info.presentationTimeUs >= 0L) {
                                firstPtsUs = info.presentationTimeUs
                            }
                            val outBuf = codec.getOutputBuffer(outIdx)
                            if (outBuf != null) {
                                outBuf.position(info.offset)
                                outBuf.limit(info.offset + info.size)
                                val count = info.size / 2
                                val remaining = (maxShorts - totalShorts).toInt().coerceAtLeast(0)
                                val copyCount = count.coerceAtMost(remaining)
                                if (copyCount > 0) {
                                    val shorts = ShortArray(copyCount)
                                    outBuf.asShortBuffer().get(shorts, 0, copyCount)
                                    chunks.add(shorts)
                                    totalShorts += copyCount
                                }
                            }
                        }
                        codec.releaseOutputBuffer(outIdx, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
                    }
                }
            }

            if (chunks.isEmpty()) return null to outputDone
            val pcm = ShortArray(totalShorts.toInt())
            var offset = 0
            for (chunk in chunks) {
                chunk.copyInto(pcm, offset)
                offset += chunk.size
            }
            val actualStartSec = if (firstPtsUs != Long.MIN_VALUE) firstPtsUs / 1_000_000.0 else requestedStartSec
            return AudioMixMath.DecodedPcm(
                pcm = pcm,
                sampleRate = sampleRate.coerceAtLeast(8000),
                channels = channels.coerceIn(1, 2),
                startSec = max(0.0, actualStartSec)
            ) to outputDone
        } catch (_: Exception) {
            return null to false
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { extractor.release() }
        }
    }

    fun release() {
        if (!released.compareAndSet(false, true)) return
        audioThread?.interrupt()
        decodeExecutor.shutdownNow()
        synchronized(pcmCache) {
            pcmCache.clear()
            eofWindowAssets.clear()
            cachedBytes = 0L
        }
    }
}
