package com.vevolei.app.camera

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaRecorder
import android.os.SystemClock
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Optional microphone capture -> AAC-LC encoder feeding [RollingSegmentMuxer]
 * using the same monotonic clock (elapsedRealtimeNanos) as the video encoder.
 */
class AudioCaptureController(
    private val muxer: RollingSegmentMuxer,
    private val onError: (String) -> Unit,
) {
    private val running = AtomicBoolean(false)
    private var workerThread: Thread? = null

    @SuppressLint("MissingPermission")
    fun start() {
        if (!running.compareAndSet(false, true)) return

        workerThread = Thread({
            var audioRecord: AudioRecord? = null
            var codec: MediaCodec? = null
            try {
                val minBuf = AudioRecord.getMinBufferSize(
                    SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                )
                if (minBuf <= 0) {
                    onError("audio_init_failed")
                    return@Thread
                }
                val readBufferSize = maxOf(minBuf * 2, 4096)

                audioRecord = AudioRecord(
                    MediaRecorder.AudioSource.CAMCORDER,
                    SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    readBufferSize,
                )
                if (audioRecord.state != AudioRecord.STATE_INITIALIZED) {
                    onError("audio_init_failed")
                    return@Thread
                }

                val format = MediaFormat.createAudioFormat(
                    MediaFormat.MIMETYPE_AUDIO_AAC,
                    SAMPLE_RATE,
                    1,
                ).apply {
                    setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                    setInteger(MediaFormat.KEY_BIT_RATE, BIT_RATE)
                    setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, readBufferSize)
                }

                codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
                codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                codec.start()
                audioRecord.startRecording()

                val pcmBuffer = ByteArray(readBufferSize)
                val bufferInfo = MediaCodec.BufferInfo()

                while (running.get()) {
                    val readBytes = audioRecord.read(pcmBuffer, 0, pcmBuffer.size)
                    if (readBytes > 0) {
                        val ptsUs = SystemClock.elapsedRealtimeNanos() / 1000L
                        val inputIndex = codec.dequeueInputBuffer(10_000L)
                        if (inputIndex >= 0) {
                            val inputBuf = codec.getInputBuffer(inputIndex)
                            if (inputBuf != null) {
                                inputBuf.clear()
                                val toCopy = minOf(readBytes, inputBuf.remaining())
                                inputBuf.put(pcmBuffer, 0, toCopy)
                                codec.queueInputBuffer(inputIndex, 0, toCopy, ptsUs, 0)
                            }
                        }
                    }

                    drainEncoder(codec, bufferInfo, endOfStream = false)
                }

                // Signal end of stream and drain briefly
                val eosIndex = codec.dequeueInputBuffer(10_000L)
                if (eosIndex >= 0) {
                    codec.queueInputBuffer(
                        eosIndex,
                        0,
                        0,
                        SystemClock.elapsedRealtimeNanos() / 1000L,
                        MediaCodec.BUFFER_FLAG_END_OF_STREAM,
                    )
                }
                drainEncoder(codec, bufferInfo, endOfStream = true)
            } catch (_: Throwable) {
                if (running.get()) {
                    onError("audio_runtime_failed")
                }
            } finally {
                running.set(false)
                runCatching { audioRecord?.stop() }
                runCatching { audioRecord?.release() }
                runCatching { codec?.stop() }
                runCatching { codec?.release() }
            }
        }, "VeVolei-AudioEncoder").apply { start() }
    }

    fun stop() {
        running.set(false)
        runCatching { workerThread?.join(800L) }
        workerThread = null
    }

    private fun drainEncoder(
        codec: MediaCodec,
        bufferInfo: MediaCodec.BufferInfo,
        endOfStream: Boolean,
    ) {
        var attempts = 0
        while (true) {
            val outIndex = codec.dequeueOutputBuffer(bufferInfo, if (endOfStream) 10_000L else 0L)
            when {
                outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    muxer.setAudioFormat(codec.outputFormat)
                }
                outIndex == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                    if (!endOfStream || ++attempts >= 5) return
                }
                outIndex >= 0 -> {
                    val outBuf = codec.getOutputBuffer(outIndex)
                    if (outBuf != null && bufferInfo.size > 0) {
                        val ptsUs = if (bufferInfo.presentationTimeUs > 0L) {
                            bufferInfo.presentationTimeUs
                        } else {
                            SystemClock.elapsedRealtimeNanos() / 1000L
                        }
                        muxer.writeAudioSample(outBuf, bufferInfo, ptsUs)
                    }
                    codec.releaseOutputBuffer(outIndex, false)
                    if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) return
                }
                else -> return
            }
        }
    }

    companion object {
        private const val SAMPLE_RATE = 44_100
        private const val BIT_RATE = 96_000
    }
}
