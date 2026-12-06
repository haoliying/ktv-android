package com.singlab.ktv.audio

import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import java.io.File
import java.io.RandomAccessFile
import kotlin.math.max

class AudioMixer(
    private val sampleRate: Int,
    private val backingFile: File,
    private val backingDataOffset: Long,
    backingVolume: Float,
    micVolume: Float,
    private val positionProvider: () -> Long,
    private val onMicFrame: ((elapsedMs: Long, samples: ShortArray) -> Unit)? = null
) {
    @Volatile
    private var running = false
    private var mixerThread: Thread? = null
    private var recorder: AudioRecord? = null
    private var player: AudioTrack? = null
    private var writer: StreamingWavWriter? = null
    private var backingReader: RandomAccessFile? = null

    // 音量可在演唱过程中实时调节
    @Volatile
    var backingVolume: Float = backingVolume.coerceIn(0f, 2f)

    @Volatile
    var micVolume: Float = micVolume.coerceIn(0f, 3f)

    val isRunning: Boolean get() = running

    fun start(outputFile: File) {
        if (running) return

        val minRecordBuffer = AudioRecord.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        require(minRecordBuffer > 0) { "当前采样率不支持麦克风采集：$sampleRate" }
        val recordBufferSize = max(minRecordBuffer * 2, sampleRate / 5)

        // 耳返/监听用：立体声。buffer 取 0.2 秒，足够稳。
        val minTrackBuffer = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_STEREO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        val trackBufferSize = max(minTrackBuffer, sampleRate * 4 / 10)

        val audioRecord = AudioRecord(
            MediaRecorder.AudioSource.MIC,
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            recordBufferSize
        )
        require(audioRecord.state == AudioRecord.STATE_INITIALIZED) { "麦克风初始化失败，可能被其他应用占用" }

        val audioTrack = AudioTrack(
            AudioManager.STREAM_MUSIC,
            sampleRate,
            AudioFormat.CHANNEL_OUT_STEREO,
            AudioFormat.ENCODING_PCM_16BIT,
            trackBufferSize,
            AudioTrack.MODE_STREAM
        )

        val reader = RandomAccessFile(backingFile, "r")
        reader.seek(backingDataOffset)

        recorder = audioRecord
        player = audioTrack
        backingReader = reader
        writer = StreamingWavWriter(outputFile, sampleRate, 2)
        running = true

        audioRecord.startRecording()
        audioTrack.play()
        // 固定帧块（10ms）：伴奏推进与麦克风读取解耦，按独立音频时钟对齐。
        val blockFrames = sampleRate / 100
        mixerThread = Thread({ mixLoop(blockFrames) }, "ktv-audio-mixer").apply { start() }
    }

    private fun mixLoop(framesPerBlock: Int) {
        val micBuffer = ShortArray(framesPerBlock)
        val outputBuffer = ByteArray(framesPerBlock * 4)
        val backingBuffer = ByteArray(framesPerBlock * 4)
        var nextBackingFrame = 0L

        while (running) {
            val read = recorder?.read(micBuffer, 0, framesPerBlock) ?: break
            if (read <= 0) continue

            // 伴奏推进由 nanoTime 时钟决定，而不是麦克风读取速度。
            // 这样即使麦克风 read 变慢/抖动，伴奏也不会跟着乱。
            val elapsedMs = elapsedMs()
            val targetBackingFrame = (elapsedMs * sampleRate) / 1000L

            // 一次读取整块伴奏（顺序读取，避免逐帧 seek 造成的卡顿）
            val reader = backingReader
            var backingAvailable = 0
            if (reader != null) {
                // 若因时钟漂移落后较多，直接同步到目标位置，最多丢弃少量帧
                if (nextBackingFrame < targetBackingFrame - sampleRate / 10) {
                    nextBackingFrame = targetBackingFrame
                }
                val byteOffset = backingDataOffset + nextBackingFrame * 4
                runCatching {
                    reader.seek(byteOffset)
                    var total = 0
                    while (total < read * 4) {
                        val n = reader.read(backingBuffer, total, read * 4 - total)
                        if (n <= 0) break
                        total += n
                    }
                    backingAvailable = total / 4
                }
                nextBackingFrame += backingAvailable
            }

            for (i in 0 until read) {
                val mic = micBuffer[i].toFloat() * micVolume
                var left = 0f
                var right = 0f
                if (i < backingAvailable) {
                    left = VocalProcessor.readShort(backingBuffer, i * 4).toFloat() * backingVolume
                    right = VocalProcessor.readShort(backingBuffer, i * 4 + 2).toFloat() * backingVolume
                }
                VocalProcessor.writeShort(outputBuffer, i * 4, left + mic)
                VocalProcessor.writeShort(outputBuffer, i * 4 + 2, right + mic)
            }

            val bytes = read * 4
            writer?.write(outputBuffer, 0, bytes)
            // 耳返：把混合后的伴奏+人声写入 AudioTrack。MIC 与扬声器同时开可能有啸叫风险，
            // 建议戴耳机演唱。
            player?.write(outputBuffer, 0, bytes)
            onMicFrame?.invoke(elapsedMs, micBuffer.copyOf(read))
        }
    }

    fun elapsedMs(): Long = positionProvider().coerceAtLeast(0L)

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
        runCatching { backingReader?.close() }
        writer?.close()

        recorder = null
        player = null
        backingReader = null
        writer = null
        mixerThread = null
        return elapsed
    }
}
