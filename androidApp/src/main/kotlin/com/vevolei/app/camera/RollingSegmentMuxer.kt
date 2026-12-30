package com.vevolei.app.camera

import android.media.MediaCodec
import android.media.MediaFormat
import android.media.MediaMuxer
import android.os.SystemClock
import android.util.Log
import java.io.File
import java.nio.ByteBuffer
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Writes keyframe-aligned rolling MP4 segments (H.264 video + optional AAC audio).
 * Caller passes normalized monotonic timestamps in microseconds (e.g. from elapsedRealtimeNanos).
 */
class RollingSegmentMuxer(
    private val segmentDir: File,
    private val ringStore: SegmentRingStore,
    expectAudio: Boolean,
    private val orientationHintProvider: () -> Int,
    private val onBufferSecondsChanged: (Int) -> Unit,
    private val targetSegmentDurationUs: Long = DEFAULT_SEGMENT_DURATION_US,
) {
    private val lock = Any()
    private val createdAtMs = SystemClock.elapsedRealtime()

    private var expectAudioTrack: Boolean = expectAudio
    private var videoFormat: MediaFormat? = null
    private var audioFormat: MediaFormat? = null

    private var muxer: MediaMuxer? = null
    private var currentFile: File? = null
    private var videoTrackIndex = -1
    private var audioTrackIndex = -1
    private var muxerStarted = false

    private var segmentBasePtsUs = -1L
    private var lastVideoPtsUs = -1L
    private var lastAudioPtsUs = -1L
    private var lastRawVideoPtsUs = -1L
    private var lastReportedSec = -1
    private var videoSampleCount = 0
    private var audioSampleCount = 0
    private var activeOrientationHint = 0
    private var forceRotatePending = false
    private var rotateLatch: CountDownLatch? = null
    private var closed = false

    fun setVideoFormat(format: MediaFormat) {
        synchronized(lock) {
            if (closed) return
            videoFormat = format
            Log.i(TAG, "Video format ready: $format")
        }
    }

    fun setAudioFormat(format: MediaFormat) {
        synchronized(lock) {
            if (closed || !expectAudioTrack) return
            audioFormat = format
            Log.i(TAG, "Audio format ready: $format")
        }
    }

    fun disableAudioFallback(reason: String) {
        synchronized(lock) {
            if (!expectAudioTrack || muxerStarted) return
            expectAudioTrack = false
            audioFormat = null
            Log.w(TAG, "Falling back to video-only buffer ($reason)")
        }
    }

    /**
     * Signals the muxer to close the active segment at the next keyframe so a clip export
     * includes video right up to the moment Save was triggered. If no keyframe arrives
     * before [timeoutMs], forcibly finalizes the active segment so short buffers are never lost.
     */
    fun requestFlushAndAwait(timeoutMs: Long = 2_000L) {
        val latch = synchronized(lock) {
            if (closed || !muxerStarted || videoSampleCount == 0) return
            forceRotatePending = true
            CountDownLatch(1).also { rotateLatch = it }
        }
        val flushedOnKeyframe = runCatching { latch.await(timeoutMs, TimeUnit.MILLISECONDS) }.getOrDefault(false)
        if (!flushedOnKeyframe) {
            val (evicted, newSeconds) = synchronized(lock) {
                if (closed || !muxerStarted || videoSampleCount == 0 || !forceRotatePending) {
                    emptyList<File>() to null
                } else {
                    Log.w(TAG, "Flush keyframe timed out after ${timeoutMs}ms; finalizing active segment directly")
                    forceRotatePending = false
                    rotateLatch = null
                    val endPts = if (lastRawVideoPtsUs >= 0L) lastRawVideoPtsUs else segmentBasePtsUs
                    finalizeCurrentLocked(endPts)
                }
            }
            evicted.forEach { runCatching { it.delete() } }
            newSeconds?.let(onBufferSecondsChanged)
        }
    }

    fun writeVideoSample(
        encodedData: ByteBuffer,
        bufferInfo: MediaCodec.BufferInfo,
        monotonicPtsUs: Long,
    ) {
        val isConfig = (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0
        if (isConfig || bufferInfo.size <= 0) return

        val isKeyFrame = (bufferInfo.flags and MediaCodec.BUFFER_FLAG_KEY_FRAME) != 0
        var evictedFiles: List<File> = emptyList()
        var newSeconds: Int? = null
        var latchToRelease: CountDownLatch? = null

        synchronized(lock) {
            if (closed) return

            // Prevent indefinite deadlock if optional audio encoder never emits output format.
            if (expectAudioTrack && audioFormat == null && videoFormat != null) {
                if (SystemClock.elapsedRealtime() - createdAtMs >= AUDIO_FORMAT_WAIT_TIMEOUT_MS) {
                    expectAudioTrack = false
                    Log.w(TAG, "Audio format timed out after ${AUDIO_FORMAT_WAIT_TIMEOUT_MS}ms; falling back to video-only")
                }
            }

            if (!formatsReady()) return

            // Rotate on keyframe when segment hits target length or flush is requested.
            if (muxerStarted && isKeyFrame && videoSampleCount > 0 && segmentBasePtsUs >= 0L) {
                val elapsedUs = monotonicPtsUs - segmentBasePtsUs
                if (forceRotatePending || elapsedUs >= targetSegmentDurationUs) {
                    val result = finalizeCurrentLocked(monotonicPtsUs)
                    evictedFiles = result.first
                    newSeconds = result.second
                    forceRotatePending = false
                    latchToRelease = rotateLatch
                    rotateLatch = null
                }
            }

            if (!muxerStarted) {
                // Only start a new segment on an IDR keyframe so splices are clean.
                if (!isKeyFrame) return
                if (!openSegmentLocked(monotonicPtsUs)) return
            }

            val m = muxer ?: return
            val relativePts = nextMonotonicPts(monotonicPtsUs, segmentBasePtsUs, lastVideoPtsUs)
            lastVideoPtsUs = relativePts
            lastRawVideoPtsUs = monotonicPtsUs

            val outInfo = MediaCodec.BufferInfo().apply {
                set(
                    bufferInfo.offset,
                    bufferInfo.size,
                    relativePts,
                    bufferInfo.flags,
                )
            }

            val written = runCatching {
                encodedData.position(bufferInfo.offset)
                encodedData.limit(bufferInfo.offset + bufferInfo.size)
                m.writeSampleData(videoTrackIndex, encodedData, outInfo)
            }.onFailure { err ->
                Log.w(TAG, "Failed writing video sample: ${err.message}")
            }.isSuccess

            if (written) {
                videoSampleCount += 1
                val liveSec = (ringStore.availableSeconds() + (relativePts / 1_000_000L).toInt()).coerceIn(0, 60)
                if (liveSec != lastReportedSec) {
                    lastReportedSec = liveSec
                    newSeconds = liveSec
                }
            }
        }

        latchToRelease?.countDown()
        evictedFiles.forEach { runCatching { it.delete() } }
        newSeconds?.let(onBufferSecondsChanged)
    }

    fun writeAudioSample(
        encodedData: ByteBuffer,
        bufferInfo: MediaCodec.BufferInfo,
        monotonicPtsUs: Long,
    ) {
        val isConfig = (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0
        if (isConfig || bufferInfo.size <= 0) return

        synchronized(lock) {
            if (closed || !expectAudioTrack || !muxerStarted || audioTrackIndex < 0) return
            val m = muxer ?: return
            val relativePts = nextMonotonicPts(monotonicPtsUs, segmentBasePtsUs, lastAudioPtsUs)
            lastAudioPtsUs = relativePts

            val outInfo = MediaCodec.BufferInfo().apply {
                set(
                    bufferInfo.offset,
                    bufferInfo.size,
                    relativePts,
                    bufferInfo.flags,
                )
            }

            runCatching {
                encodedData.position(bufferInfo.offset)
                encodedData.limit(bufferInfo.offset + bufferInfo.size)
                m.writeSampleData(audioTrackIndex, encodedData, outInfo)
                audioSampleCount += 1
            }.onFailure { err ->
                Log.w(TAG, "Failed writing audio sample: ${err.message}")
            }
        }
    }

    fun close() {
        val (evicted, newSeconds, latch) = synchronized(lock) {
            closed = true
            val res = finalizeCurrentLocked(if (lastRawVideoPtsUs >= 0L) lastRawVideoPtsUs else segmentBasePtsUs)
            val l = rotateLatch
            rotateLatch = null
            forceRotatePending = false
            Triple(res.first, res.second, l)
        }
        latch?.countDown()
        evicted.forEach { runCatching { it.delete() } }
        newSeconds?.let(onBufferSecondsChanged)
    }

    private fun formatsReady(): Boolean =
        videoFormat != null && (!expectAudioTrack || audioFormat != null)

    private fun openSegmentLocked(startPtsUs: Long): Boolean {
        val vFormat = videoFormat ?: return false
        val aFormat = audioFormat
        val includeAudio = expectAudioTrack && aFormat != null

        if (!segmentDir.exists()) {
            segmentDir.mkdirs()
        }
        val file = File(segmentDir, "seg_${System.currentTimeMillis()}.mp4")
        val segmentOrientation = orientationHintProvider()
        return runCatching {
            val m = MediaMuxer(file.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            m.setOrientationHint(segmentOrientation)
            val vTrack = m.addTrack(vFormat)
            val aTrack = if (aFormat != null && includeAudio) m.addTrack(aFormat) else -1
            m.start()

            muxer = m
            currentFile = file
            videoTrackIndex = vTrack
            audioTrackIndex = aTrack
            muxerStarted = true
            activeOrientationHint = segmentOrientation
            segmentBasePtsUs = startPtsUs
            lastVideoPtsUs = -1L
            lastAudioPtsUs = -1L
            lastRawVideoPtsUs = startPtsUs
            videoSampleCount = 0
            audioSampleCount = 0
            Log.i(TAG, "Opened segment ${file.name} (audio=$includeAudio, rot=$segmentOrientation)")
            true
        }.getOrElse { err ->
            Log.w(TAG, "Failed to open segment: ${err.message}")
            runCatching { file.delete() }
            muxer = null
            currentFile = null
            muxerStarted = false
            false
        }
    }

    private fun finalizeCurrentLocked(endPtsUs: Long): Pair<List<File>, Int?> {
        val m = muxer
        val file = currentFile
        val hadSamples = videoSampleCount > 0
        val vSamples = videoSampleCount
        val aSamples = audioSampleCount
        val hasAudio = audioTrackIndex >= 0
        val durationMs = if (segmentBasePtsUs >= 0L && endPtsUs > segmentBasePtsUs) {
            ((endPtsUs - segmentBasePtsUs) / 1000L).coerceAtLeast(1L)
        } else {
            0L
        }

        muxer = null
        currentFile = null
        videoTrackIndex = -1
        audioTrackIndex = -1
        muxerStarted = false
        segmentBasePtsUs = -1L
        lastVideoPtsUs = -1L
        lastAudioPtsUs = -1L
        lastRawVideoPtsUs = -1L
        videoSampleCount = 0
        audioSampleCount = 0

        if (m != null) {
            runCatching { m.stop() }
            runCatching { m.release() }
        }

        if (file == null) return emptyList<File>() to null

        return if (hadSamples && file.exists() && file.length() > 0L && durationMs > 0L) {
            val evicted = ringStore.add(
                VideoSegment(
                    file = file,
                    durationMs = durationMs,
                    sizeBytes = file.length(),
                    hasAudio = hasAudio,
                    orientationHint = activeOrientationHint,
                    endedAtMs = System.currentTimeMillis(),
                )
            )
            val availSec = ringStore.availableSeconds()
            lastReportedSec = availSec
            Log.i(TAG, "Closed segment ${file.name}: ${durationMs}ms, v=$vSamples, a=$aSamples, bytes=${file.length()}, ring=${availSec}s, evicted=${evicted.size}")
            evicted to availSec
        } else {
            Log.w(TAG, "Discarded empty segment ${file.name} (v=$vSamples, d=${durationMs}ms)")
            runCatching { file.delete() }
            emptyList<File>() to null
        }
    }

    private fun nextMonotonicPts(rawPtsUs: Long, basePtsUs: Long, lastPtsUs: Long): Long {
        val relative = (rawPtsUs - basePtsUs).coerceAtLeast(0L)
        return if (lastPtsUs >= 0L && relative <= lastPtsUs) {
            lastPtsUs + 1L
        } else {
            relative
        }
    }

    companion object {
        private const val TAG = "VeVoleiCam"
        const val DEFAULT_SEGMENT_DURATION_US = 6_000_000L
        private const val AUDIO_FORMAT_WAIT_TIMEOUT_MS = 1_500L
    }
}
