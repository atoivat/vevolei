package com.vevolei.app.camera

import android.annotation.SuppressLint
import android.content.Context
import android.hardware.display.DisplayManager
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import android.util.Size
import android.view.Display
import android.view.Surface
import androidx.camera.core.CameraInfo
import androidx.camera.core.CameraSelector
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

class ReplayBufferEngine(
    private val context: Context,
    private val lifecycleOwner: LifecycleOwner,
    private val onBufferSecondsChanged: (Int) -> Unit,
    private val onError: (String) -> Unit,
) {
    private val segmentDir = File(context.cacheDir, "replay_segments")
    private val ringStore = SegmentRingStore()
    private val encoderExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "VeVolei-VideoEncoder")
    }

    private val running = AtomicBoolean(false)
    private val sessionGeneration = AtomicLong(0L)

    @Volatile private var videoCodec: MediaCodec? = null
    @Volatile private var inputSurface: Surface? = null
    @Volatile private var segmentMuxer: RollingSegmentMuxer? = null
    @Volatile private var audioController: AudioCaptureController? = null
    @Volatile private var cameraProvider: ProcessCameraProvider? = null
    @Volatile private var activePreview: Preview? = null
    @Volatile private var drainThread: Thread? = null

    private var activeLensFacing: Int = CameraSelector.LENS_FACING_FRONT
    private var activeAudioEnabled: Boolean = false
    private var ptsOffsetUs: Long? = null

    fun purgeStaleCache() {
        val evicted = ringStore.clearAll()
        evicted.forEach { runCatching { it.delete() } }
        runCatching {
            segmentDir.listFiles()?.forEach { file ->
                if (file.isFile && file.name.endsWith(".mp4")) {
                    file.delete()
                }
            }
        }
        onBufferSecondsChanged(0)
    }

    fun snapshotLast(durationSec: Int): List<VideoSegment> = ringStore.snapshotLast(durationSec)

    /**
     * Flushes the currently open segment on the next keyframe so saved clips end right now,
     * then snapshots the trailing [durationSec] window.
     */
    fun flushAndSnapshotLast(durationSec: Int): List<VideoSegment> {
        val codec = videoCodec
        val muxer = segmentMuxer
        if (codec != null && muxer != null && running.get()) {
            requestSyncFrame(codec)
            muxer.requestFlushAndAwait(timeoutMs = 1_200L)
        }
        return ringStore.snapshotLast(durationSec)
    }

    fun isRunning(): Boolean = running.get()

    @SuppressLint("MissingPermission")
    fun start(
        lensFacing: Int,
        includeAudio: Boolean,
        hasAudioPermission: Boolean,
    ) {
        if (running.get()) {
            stop()
        }
        if (!segmentDir.exists()) segmentDir.mkdirs()

        val gen = sessionGeneration.incrementAndGet()
        activeLensFacing = lensFacing
        activeAudioEnabled = includeAudio && hasAudioPermission
        ptsOffsetUs = null
        running.set(true)

        Log.i(TAG, "Starting replay buffer gen=$gen lens=$lensFacing audio=$activeAudioEnabled")

        val providerFuture = ProcessCameraProvider.getInstance(context)
        providerFuture.addListener(
            {
                if (!running.get() || sessionGeneration.get() != gen) return@addListener
                runCatching {
                    val provider = providerFuture.get()
                    cameraProvider = provider
                    bindCameraAndEncoder(gen, provider, activeLensFacing, activeAudioEnabled)
                }.onFailure { err ->
                    Log.e(TAG, "Failed to start camera buffer: ${err.message}", err)
                    stop()
                    onError("camera_start_failed")
                }
            },
            ContextCompat.getMainExecutor(context),
        )
    }

    fun stop() {
        val gen = sessionGeneration.incrementAndGet()
        if (!running.compareAndSet(true, false)) return
        Log.i(TAG, "Stopping replay buffer (next gen=$gen)")

        val provider = cameraProvider
        val previewToUnbind = activePreview
        cameraProvider = null
        activePreview = null
        if (provider != null && previewToUnbind != null) {
            ContextCompat.getMainExecutor(context).execute {
                runCatching { provider.unbind(previewToUnbind) }
            }
        }

        audioController?.stop()
        audioController = null

        val codec = videoCodec
        runCatching { codec?.signalEndOfInputStream() }
        runCatching { drainThread?.join(1_200L) }
        drainThread = null

        segmentMuxer?.close()
        segmentMuxer = null

        runCatching { codec?.stop() }
        runCatching { codec?.release() }
        videoCodec = null

        runCatching { inputSurface?.release() }
        inputSurface = null
        ptsOffsetUs = null
    }

    fun release() {
        stop()
        encoderExecutor.shutdownNow()
    }

    private fun bindCameraAndEncoder(
        gen: Long,
        provider: ProcessCameraProvider,
        lensFacing: Int,
        useAudio: Boolean,
    ) {
        val selector = selectAvailableCamera(provider, lensFacing)
        val resolutionSelector = ResolutionSelector.Builder()
            .setAspectRatioStrategy(AspectRatioStrategy.RATIO_16_9_FALLBACK_AUTO_STRATEGY)
            .setResolutionStrategy(
                ResolutionStrategy(
                    Size(VIDEO_WIDTH, VIDEO_HEIGHT),
                    ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER,
                )
            )
            .build()

        val preview = Preview.Builder()
            .setResolutionSelector(resolutionSelector)
            .build()

        // Resolve CameraInfo BEFORE binding so orientation reflects the live display rotation
        // (portrait vs landscape) and front/back mirroring before setSurfaceProvider fires.
        val resolvedCameraInfo: CameraInfo? = runCatching {
            selector.filter(provider.availableCameraInfos).firstOrNull()
        }.getOrNull()
        val orientationProvider: () -> Int = {
            val displayRotation = currentDisplayRotation()
            resolvedCameraInfo?.getSensorRotationDegrees(displayRotation) ?: 0
        }
        val sensorRotation = AtomicInteger(orientationProvider())

        // Set SurfaceProvider BEFORE binding so CameraX immediately opens the session with a surface
        // and lets us size MediaCodec to the exact negotiated stream resolution.
        preview.setSurfaceProvider(encoderExecutor) { request ->
            if (!running.get() || sessionGeneration.get() != gen) {
                request.willNotProvideSurface()
                return@setSurfaceProvider
            }

            val width = (request.resolution.width / 2) * 2
            val height = (request.resolution.height / 2) * 2
            val rot = orientationProvider()
            sensorRotation.set(rot)
            Log.i(TAG, "Surface requested: ${width}x${height} (rot=$rot, displayRot=${currentDisplayRotation()}, audio=$useAudio)")

            runCatching {
                // Clean up any previous encoder bound inside the same generation (rare reconfiguration)
                tearDownEncoderOnly()

                val codec = createVideoEncoder(width, height)
                val surface = codec.createInputSurface()
                codec.start()

                val muxer = RollingSegmentMuxer(
                    segmentDir = segmentDir,
                    ringStore = ringStore,
                    expectAudio = useAudio,
                    orientationHintProvider = orientationProvider,
                    onBufferSecondsChanged = onBufferSecondsChanged,
                )

                videoCodec = codec
                inputSurface = surface
                segmentMuxer = muxer
                ptsOffsetUs = null

                startVideoDrainLoop(gen, codec, muxer)

                if (useAudio) {
                    val audio = AudioCaptureController(muxer = muxer) { errCode ->
                        Log.w(TAG, "Audio error ($errCode); disabling audio fallback")
                        muxer.disableAudioFallback(errCode)
                        onError(errCode)
                    }
                    audioController = audio
                    audio.start()
                }

                request.provideSurface(surface, encoderExecutor) { result ->
                    Log.i(TAG, "Surface released by CameraX: code=${result.resultCode}")
                }
            }.onFailure { err ->
                Log.e(TAG, "Failed configuring encoder for ${width}x${height}: ${err.message}", err)
                request.willNotProvideSurface()
                onError("camera_start_failed")
            }
        }

        // Unbind only previous encoder preview if present (avoid stomping FramingScreen)
        activePreview?.let { old -> runCatching { provider.unbind(old) } }
        activePreview = preview

        val camera = provider.bindToLifecycle(lifecycleOwner, selector, preview)
        sensorRotation.set(camera.cameraInfo.getSensorRotationDegrees(currentDisplayRotation()))
        Log.i(TAG, "Camera bound gen=$gen rot=${sensorRotation.get()} displayRot=${currentDisplayRotation()}")
    }

    private fun tearDownEncoderOnly() {
        audioController?.stop()
        audioController = null

        val oldCodec = videoCodec
        runCatching { oldCodec?.signalEndOfInputStream() }
        runCatching { drainThread?.join(500L) }
        drainThread = null

        segmentMuxer?.close()
        segmentMuxer = null

        runCatching { oldCodec?.stop() }
        runCatching { oldCodec?.release() }
        videoCodec = null

        runCatching { inputSurface?.release() }
        inputSurface = null
    }

    private fun currentDisplayRotation(): Int {
        val displayManager = context.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager
        return displayManager?.getDisplay(Display.DEFAULT_DISPLAY)?.rotation ?: Surface.ROTATION_0
    }

    private fun selectAvailableCamera(
        provider: ProcessCameraProvider,
        preferredLens: Int,
    ): CameraSelector {
        val preferred = CameraSelector.Builder().requireLensFacing(preferredLens).build()
        if (runCatching { provider.hasCamera(preferred) }.getOrDefault(false)) {
            return preferred
        }
        val fallbackLens = if (preferredLens == CameraSelector.LENS_FACING_FRONT) {
            CameraSelector.LENS_FACING_BACK
        } else {
            CameraSelector.LENS_FACING_FRONT
        }
        return CameraSelector.Builder().requireLensFacing(fallbackLens).build()
    }

    private fun createVideoEncoder(width: Int, height: Int): MediaCodec {
        val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
            setInteger(
                MediaFormat.KEY_COLOR_FORMAT,
                MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface,
            )
            setInteger(MediaFormat.KEY_BIT_RATE, VIDEO_BITRATE_BPS)
            setInteger(MediaFormat.KEY_FRAME_RATE, VIDEO_FPS)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, KEY_FRAME_INTERVAL_SEC)
        }
        return MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC).apply {
            configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        }
    }

    private fun startVideoDrainLoop(gen: Long, codec: MediaCodec, muxer: RollingSegmentMuxer) {
        drainThread = Thread({
            val info = MediaCodec.BufferInfo()
            var lastSyncRequestMs = SystemClock.elapsedRealtime()
            var totalFrames = 0L
            try {
                while (running.get() && sessionGeneration.get() == gen) {
                    val outIndex = codec.dequeueOutputBuffer(info, 25_000L)
                    when {
                        outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            muxer.setVideoFormat(codec.outputFormat)
                        }
                        outIndex == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                            val nowMs = SystemClock.elapsedRealtime()
                            if (nowMs - lastSyncRequestMs >= 5_500L) {
                                lastSyncRequestMs = nowMs
                                requestSyncFrame(codec)
                            }
                        }
                        outIndex >= 0 -> {
                            val outBuf = codec.getOutputBuffer(outIndex)
                            if (outBuf != null && info.size > 0) {
                                val wallUs = SystemClock.elapsedRealtimeNanos() / 1000L
                                val offset = ptsOffsetUs ?: run {
                                    val computed = wallUs - info.presentationTimeUs
                                    ptsOffsetUs = computed
                                    computed
                                }
                                val alignedPtsUs = info.presentationTimeUs + offset
                                muxer.writeVideoSample(outBuf, info, alignedPtsUs)
                                totalFrames += 1
                            }
                            codec.releaseOutputBuffer(outIndex, false)
                            if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break

                            val nowMs = SystemClock.elapsedRealtime()
                            if (nowMs - lastSyncRequestMs >= 5_500L) {
                                lastSyncRequestMs = nowMs
                                requestSyncFrame(codec)
                            }
                        }
                    }
                }
                Log.i(TAG, "Video drain loop ended gen=$gen totalFrames=$totalFrames")
            } catch (err: Throwable) {
                Log.e(TAG, "Video drain loop error gen=$gen totalFrames=$totalFrames: ${err.message}", err)
                if (running.get() && sessionGeneration.get() == gen) {
                    onError("encoder_runtime_failed")
                }
            }
        }, "VeVolei-VideoDrain-$gen").apply { start() }
    }

    private fun requestSyncFrame(codec: MediaCodec) {
        runCatching {
            val params = Bundle().apply {
                putInt(MediaCodec.PARAMETER_KEY_REQUEST_SYNC_FRAME, 0)
            }
            codec.setParameters(params)
        }
    }

    companion object {
        private const val TAG = "VeVoleiCam"
        const val VIDEO_WIDTH = 1280
        const val VIDEO_HEIGHT = 720
        const val VIDEO_FPS = 30
        const val VIDEO_BITRATE_BPS = 3_500_000
        const val KEY_FRAME_INTERVAL_SEC = 1
    }
}
