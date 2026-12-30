package com.vevolei.app.camera

import android.content.ContentValues
import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.StatFs
import android.provider.MediaStore
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import java.io.File
import java.nio.ByteBuffer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

sealed interface ClipExportResult {
    data class Success(val uriOrPath: String) : ClipExportResult
    data class Failure(val errorCode: String) : ClipExportResult
}

object MediaStoreExporter {

    private const val TAG = "VeVoleiCam"
    private const val MIN_FREE_SPACE_BYTES = 50L * 1024L * 1024L
    private const val COPY_BUFFER_BYTES = 1024 * 1024
    private const val TRANSFORM_TIMEOUT_SEC = 120L

    fun exportSegments(
        context: Context,
        segments: List<VideoSegment>,
    ): ClipExportResult {
        val validSegments = segments.filter { it.file.exists() && it.file.length() > 0L }
        if (validSegments.isEmpty()) {
            return ClipExportResult.Failure("no_buffer_segments")
        }

        val estimatedBytes = validSegments.sumOf { it.sizeBytes }
        val estimatedMs = validSegments.sumOf { it.durationMs }
        val normalize = SegmentRingStore.needsNormalization(validSegments)
        Log.i(
            TAG,
            "Exporting clip: ${validSegments.size} segment(s), ~${estimatedMs}ms, " +
                "$estimatedBytes bytes, normalize=$normalize",
        )
        if (!hasEnoughStorage(context.cacheDir, estimatedBytes)) {
            return ClipExportResult.Failure("low_storage")
        }

        val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val fileName = "VeVolei_$timestamp.mp4"
        val tempOutput = File(context.cacheDir, "export_$timestamp.mp4")

        return try {
            val exported = if (normalize) {
                normalizeWithMedia3(context, validSegments, tempOutput)
            } else {
                spliceSegmentsFast(validSegments, tempOutput)
            }
            if (!exported || !tempOutput.exists() || tempOutput.length() == 0L) {
                return ClipExportResult.Failure(if (normalize) "normalize_failed" else "splice_failed")
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                publishScopedMediaStore(context, tempOutput, fileName)
            } else {
                publishLegacyMovies(context, tempOutput, fileName)
            }
        } catch (err: Throwable) {
            Log.e(TAG, "Export failed: ${err.message}", err)
            ClipExportResult.Failure("export_failed")
        } finally {
            runCatching { tempOutput.delete() }
        }
    }

    /**
     * Used ONLY when a clip mixes different camera orientations (e.g. front rot=270 + rear rot=90)
     * or mixed audio/video-only segments so every frame ends up upright in a single valid MP4.
     */
    @OptIn(UnstableApi::class)
    private fun normalizeWithMedia3(
        context: Context,
        segments: List<VideoSegment>,
        outputFile: File,
    ): Boolean {
        val latch = CountDownLatch(1)
        val succeeded = AtomicBoolean(false)
        val mainHandler = Handler(Looper.getMainLooper())
        var transformerRef: Transformer? = null

        val editedItems = segments.map { segment ->
            val mediaItem = MediaItem.fromUri(Uri.fromFile(segment.file))
            EditedMediaItem.Builder(mediaItem).build()
        }
        val sequence = EditedMediaItemSequence(editedItems)
        val composition = Composition.Builder(listOf(sequence)).build()

        mainHandler.post {
            runCatching {
                val transformer = Transformer.Builder(context.applicationContext)
                    .setVideoMimeType(MimeTypes.VIDEO_H264)
                    .setAudioMimeType(MimeTypes.AUDIO_AAC)
                    .addListener(
                        object : Transformer.Listener {
                            override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                                Log.i(
                                    TAG,
                                    "Media3 normalization completed: ${exportResult.durationMs}ms, " +
                                        "${exportResult.fileSizeBytes} bytes",
                                )
                                succeeded.set(true)
                                latch.countDown()
                            }

                            override fun onError(
                                composition: Composition,
                                exportResult: ExportResult,
                                exportException: ExportException,
                            ) {
                                Log.e(TAG, "Media3 normalization failed: ${exportException.message}", exportException)
                                succeeded.set(false)
                                latch.countDown()
                            }
                        }
                    )
                    .build()
                transformerRef = transformer
                transformer.start(composition, outputFile.absolutePath)
            }.onFailure { err ->
                Log.e(TAG, "Failed starting Media3 Transformer: ${err.message}", err)
                succeeded.set(false)
                latch.countDown()
            }
        }

        val finished = runCatching { latch.await(TRANSFORM_TIMEOUT_SEC, TimeUnit.SECONDS) }.getOrDefault(false)
        if (!finished) {
            Log.e(TAG, "Media3 normalization timed out after ${TRANSFORM_TIMEOUT_SEC}s")
            mainHandler.post { runCatching { transformerRef?.cancel() } }
            return false
        }
        return succeeded.get()
    }

    private fun hasEnoughStorage(dir: File, estimatedOutputBytes: Long): Boolean {
        return runCatching {
            val stat = StatFs(dir.absolutePath)
            stat.availableBytes >= maxOf(MIN_FREE_SPACE_BYTES, estimatedOutputBytes * 2L)
        }.getOrDefault(true)
    }

    private fun spliceSegmentsFast(segments: List<VideoSegment>, outputFile: File): Boolean {
        var muxer: MediaMuxer? = null
        val buffer = ByteBuffer.allocateDirect(COPY_BUFFER_BYTES)
        val info = MediaCodec.BufferInfo()

        return try {
            val first = segments.first()
            val firstExtractor = MediaExtractor().apply { setDataSource(first.file.absolutePath) }
            val videoMimePrefix = "video/"
            val audioMimePrefix = "audio/"

            val firstVideoTrack = findTrack(firstExtractor, videoMimePrefix)
            if (firstVideoTrack < 0) {
                firstExtractor.release()
                return false
            }
            val firstAudioTrack = findTrack(firstExtractor, audioMimePrefix)
            val expectAudio = firstAudioTrack >= 0

            muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            muxer.setOrientationHint(first.orientationHint)
            val outVideoTrack = muxer.addTrack(firstExtractor.getTrackFormat(firstVideoTrack))
            val outAudioTrack = if (expectAudio) {
                muxer.addTrack(firstExtractor.getTrackFormat(firstAudioTrack))
            } else {
                -1
            }
            muxer.start()
            firstExtractor.release()

            var videoOffsetUs = 0L
            var audioOffsetUs = 0L

            for (segment in segments) {
                val extractor = MediaExtractor()
                try {
                    extractor.setDataSource(segment.file.absolutePath)
                    val vTrack = findTrack(extractor, videoMimePrefix)
                    val aTrack = if (expectAudio) findTrack(extractor, audioMimePrefix) else -1

                    var videoAdvanceUs = 0L
                    var audioAdvanceUs = 0L

                    if (vTrack >= 0) {
                        val maxVideoPts = copyTrack(extractor, vTrack, muxer, outVideoTrack, videoOffsetUs, buffer, info)
                        videoAdvanceUs = maxVideoPts + FRAME_STEP_FALLBACK_US
                    }
                    if (aTrack >= 0 && outAudioTrack >= 0) {
                        val maxAudioPts = copyTrack(extractor, aTrack, muxer, outAudioTrack, audioOffsetUs, buffer, info)
                        audioAdvanceUs = maxAudioPts + AUDIO_STEP_FALLBACK_US
                    }
                    val jointAdvanceUs = maxOf(videoAdvanceUs, audioAdvanceUs)
                    if (jointAdvanceUs > 0L) {
                        videoOffsetUs += jointAdvanceUs
                        audioOffsetUs += jointAdvanceUs
                    }
                } finally {
                    runCatching { extractor.release() }
                }
            }
            true
        } catch (_: Throwable) {
            false
        } finally {
            runCatching { muxer?.stop() }
            runCatching { muxer?.release() }
        }
    }

    private fun findTrack(extractor: MediaExtractor, mimePrefix: String): Int {
        for (i in 0 until extractor.trackCount) {
            val format = extractor.getTrackFormat(i)
            val mime = format.getString(MediaFormat.KEY_MIME).orEmpty()
            if (mime.startsWith(mimePrefix)) return i
        }
        return -1
    }

    private fun copyTrack(
        extractor: MediaExtractor,
        sourceTrack: Int,
        muxer: MediaMuxer,
        destTrack: Int,
        ptsOffsetUs: Long,
        buffer: ByteBuffer,
        info: MediaCodec.BufferInfo,
    ): Long {
        extractor.selectTrack(sourceTrack)
        extractor.seekTo(0L, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
        var maxLocalPtsUs = 0L
        var lastWrittenPtsUs = -1L

        while (true) {
            buffer.clear()
            val sampleSize = extractor.readSampleData(buffer, 0)
            if (sampleSize < 0) break

            val sampleTimeUs = extractor.sampleTime.coerceAtLeast(0L)
            if (sampleTimeUs > maxLocalPtsUs) maxLocalPtsUs = sampleTimeUs

            var targetPtsUs = sampleTimeUs + ptsOffsetUs
            if (lastWrittenPtsUs >= 0L && targetPtsUs <= lastWrittenPtsUs) {
                targetPtsUs = lastWrittenPtsUs + 1L
            }
            lastWrittenPtsUs = targetPtsUs

            val sampleFlags = extractor.sampleFlags
            var codecFlags = 0
            if ((sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) {
                codecFlags = codecFlags or MediaCodec.BUFFER_FLAG_KEY_FRAME
            }
            info.set(0, sampleSize, targetPtsUs, codecFlags)
            muxer.writeSampleData(destTrack, buffer, info)
            extractor.advance()
        }
        extractor.unselectTrack(sourceTrack)
        return maxLocalPtsUs
    }

    private fun publishScopedMediaStore(
        context: Context,
        sourceFile: File,
        fileName: String,
    ): ClipExportResult {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, fileName)
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/VeVolei")
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
            ?: return ClipExportResult.Failure("mediastore_insert_failed")

        return try {
            resolver.openOutputStream(uri)?.use { out ->
                sourceFile.inputStream().use { input -> input.copyTo(out) }
            } ?: return ClipExportResult.Failure("mediastore_open_failed")

            val doneValues = ContentValues().apply {
                put(MediaStore.Video.Media.IS_PENDING, 0)
            }
            resolver.update(uri, doneValues, null, null)
            ClipExportResult.Success(uri.toString())
        } catch (_: Throwable) {
            runCatching { resolver.delete(uri, null, null) }
            ClipExportResult.Failure("mediastore_write_failed")
        }
    }

    @Suppress("DEPRECATION")
    private fun publishLegacyMovies(
        context: Context,
        sourceFile: File,
        fileName: String,
    ): ClipExportResult {
        val moviesDir = File(
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES),
            "VeVolei",
        )
        if (!moviesDir.exists() && !moviesDir.mkdirs()) {
            return ClipExportResult.Failure("legacy_mkdir_failed")
        }
        val destFile = File(moviesDir, fileName)
        return try {
            sourceFile.copyTo(destFile, overwrite = true)
            MediaScannerConnection.scanFile(
                context,
                arrayOf(destFile.absolutePath),
                arrayOf("video/mp4"),
                null,
            )
            ClipExportResult.Success(destFile.absolutePath)
        } catch (_: Throwable) {
            runCatching { destFile.delete() }
            ClipExportResult.Failure("legacy_write_failed")
        }
    }

    private const val FRAME_STEP_FALLBACK_US = 33_333L
    private const val AUDIO_STEP_FALLBACK_US = 23_220L
}
