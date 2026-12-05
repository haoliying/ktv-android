package com.singlab.ktv.audio

import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import java.io.File

class AudioMixer(
    private val sampleRate: Int,
    private val backingPcm: ByteArray,
    private val backingVolume: Float,
    private val micVolume: Float,
    private val onMicFrame: ((elapsedMs: Long, samples: ShortArray) -> Unit)? = null
) {
    @Volatile
    private var running = false
    private var mixerThread: Thread? = null
    private var recorder: AudioRecord? = null
    private var player: AudioTrack? = null
    private var writer: StreamingWavWriter? = null
    private var startedAtNs = 0L

    val isRunning: Boolean get() = running

    fun start(outputFile: File) {
        if (running) return

        val minRecordBuffer = AudioRecord.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        require(minRecordBuffer > 0) { "当前采样率不支持麦克风采集：$sampleRate" }
        val recordBufferSize = maxOf(minRecordBuffer * 2, sampleRate / 5)

        val minTrackBuffer = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_STEREO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        val trackBufferSize = maxOf(minTrackBuffer, sampleRate * 4 / 5)

        val audioRecord = AudioRecord(
            MediaRecorder.AudioSource.MIC,
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            recordBufferSize
        )
        val audioTrack = AudioTrack(
            AudioManager.STREAM_MUSIC,
            sampleRate,
            AudioFormat.CHANNEL_OUT_STEREO,
            AudioFormat.ENCODING_PCM_16BIT,
            trackBufferSize,
            AudioTrack.MODE_STREAM
        )

        recorder = audioRecord
        player = audioTrack
        writer = StreamingWavWriter(outputFile, sampleRate, 2)
        startedAtNs = System.nanoTime()
        running = true

        audioRecord.startRecording()
        audioTrack.play()
        mixerThread = Thread({ mixLoop(recordBufferSize / 2) }, "ktv-audio-mixer").apply { start() }
    }

    private fun mixLoop(framesPerBlock: Int) {
        val micBuffer = ShortArray(framesPerBlock)
        val outputBuffer = ByteArray(framesPerBlock * 4)
        var backingOffset = 0

        while (running) {
            val read = recorder?.read(micBuffer, 0, framesPerBlock) ?: break
            if (read <= 0) continue

            for (i in 0 until read) {
                val mic = micBuffer[i].toFloat() * micVolume

                var left = 0f
                var right = 0f
                if (backingOffset + 3 < backingPcm.size) {
                    left = VocalProcessor.readShort(backingPcm, backingOffset).toFloat() * backingVolume
                    right = VocalProcessor.readShort(backingPcm, backingOffset + 2).toFloat() * backingVolume
                    backingOffset += 4
                }

                VocalProcessor.writeShort(outputBuffer, i * 4, left + mic)
                VocalProcessor.writeShort(outputBuffer, i * 4 + 2, right + mic)
            }

            val bytes = read * 4
            writer?.write(outputBuffer, 0, bytes)
            player?.write(outputBuffer, 0, bytes)
            onMicFrame?.invoke(elapsedMs(), micBuffer.copyOf(read))
        }
    }

    fun elapsedMs(): Long {
        if (startedAtNs == 0L) return 0L
        return (System.nanoTime() - startedAtNs) / 1_000_000L
    }

    fun stop(): Long {
        if (!running) return elapsedMs()
        running = false
        try {
            mixerThread?.join(1500)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        }
        val elapsed = elapsedMs()

        runCatching { recorder?.stop() }
        runCatching { player?.stop() }
        recorder?.release()
        player?.release()
        writer?.close()

        recorder = null
        player = null
        writer = null
        mixerThread = null
        return elapsed
    }
}
