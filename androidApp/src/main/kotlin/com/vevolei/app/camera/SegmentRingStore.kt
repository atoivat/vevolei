package com.vevolei.app.camera

import java.io.File

data class VideoSegment(
    val file: File,
    val durationMs: Long,
    val sizeBytes: Long,
    val hasAudio: Boolean,
    val orientationHint: Int,
    val endedAtMs: Long,
)

/**
 * Thread-safe ring store of finalized MP4 segments.
 * Keeps trailing segments across camera lens switches (up to 60s+ window) while bounding disk usage.
 */
class SegmentRingStore(
    private val maxWindowMs: Long = DEFAULT_MAX_WINDOW_MS,
    private val maxBytes: Long = DEFAULT_MAX_BYTES,
) {
    private val lock = Any()
    private val segments = ArrayDeque<VideoSegment>()

    fun add(segment: VideoSegment): List<File> {
        val evicted = mutableListOf<File>()
        synchronized(lock) {
            segments.addLast(segment)
            var totalDuration = segments.sumOf { it.durationMs }
            var totalBytes = segments.sumOf { it.sizeBytes }

            while (segments.size > 1 && (totalDuration > maxWindowMs || totalBytes > maxBytes)) {
                val oldest = segments.removeFirst()
                totalDuration -= oldest.durationMs
                totalBytes -= oldest.sizeBytes
                evicted.add(oldest.file)
            }
        }
        return evicted
    }

    /**
     * Returns oldest-to-newest segments covering at least [requestedDurationSec] from the end
     * of the ring buffer (including segments recorded across front/rear camera switches).
     */
    fun snapshotLast(requestedDurationSec: Int): List<VideoSegment> {
        val targetMs = requestedDurationSec.coerceAtLeast(1) * 1000L
        synchronized(lock) {
            if (segments.isEmpty()) return emptyList()
            val selected = mutableListOf<VideoSegment>()
            var accumulatedMs = 0L
            for (index in segments.lastIndex downTo 0) {
                val seg = segments[index]
                if (!seg.file.exists()) continue
                selected.add(seg)
                accumulatedMs += seg.durationMs
                if (accumulatedMs >= targetMs) break
            }
            return selected.asReversed()
        }
    }

    fun availableSeconds(): Int = synchronized(lock) {
        (segments.filter { it.file.exists() }.sumOf { it.durationMs } / 1000L).toInt().coerceIn(0, 60)
    }

    fun clearAll(): List<File> {
        val removed = mutableListOf<File>()
        synchronized(lock) {
            while (segments.isNotEmpty()) {
                removed.add(segments.removeFirst().file)
            }
        }
        return removed
    }

    companion object {
        const val DEFAULT_MAX_WINDOW_MS = 75_000L
        const val DEFAULT_MAX_BYTES = 150L * 1024L * 1024L

        fun needsNormalization(segments: List<VideoSegment>): Boolean {
            if (segments.size <= 1) return false
            val orientations = segments.map { it.orientationHint }.toSet()
            val audioFlags = segments.map { it.hasAudio }.toSet()
            return orientations.size > 1 || audioFlags.size > 1
        }
    }
}
