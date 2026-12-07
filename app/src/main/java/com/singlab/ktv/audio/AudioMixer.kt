package com.singlab.ktv.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.util.Log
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
        var record: AudioRecord? = null
        var track: AudioTrack? = null
        var reader: RandomAccessFile? = null
        var wavWriter: StreamingWavWriter? = null
        try {
            val minRecordBuffer = AudioRecord.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            )
            require(minRecordBuffer > 0) { "当前采样率不支持麦克风采集：$sampleRate" }
            val recordBufferSize = max(minRecordBuffer * 2, sampleRate / 5)

            val minTrackBuffer = AudioTrack.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_OUT_STEREO,
                AudioFormat.ENCODING_PCM_16BIT
            )
            require(minTrackBuffer > 0) { "当前采样率不支持耳返播放：$sampleRate" }
            val trackBufferSize = max(minTrackBuffer, sampleRate * 4 / 10)

            record = AudioRecord(
                MediaRecorder.AudioSource.MIC,
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                recordBufferSize
            )
            require(record.state == AudioRecord.STATE_INITIALIZED) { "麦克风初始化失败，可能被其他应用占用" }

            // 用 Builder 构造（废弃构造函数在部分高版本系统上会抛异常导致崩溃）
            track = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(sampleRate)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                        .build()
                )
                .setBufferSizeInBytes(trackBufferSize)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()

            reader = RandomAccessFile(backingFile, "r")
            reader.seek(backingDataOffset)
            wavWriter = StreamingWavWriter(outputFile, sampleRate, 2)

            recorder = record
            player = track
            backingReader = reader
            writer = wavWriter
            running = true

            record.startRecording()
            track.play()
            // 音高检测要求 >=512 样本（见 PitchDetector），用 25ms 块；
            // 仍是一次性整块读取伴奏，避免逐帧 seek 卡顿。
            val blockFrames = max(sampleRate / 40, 512)
            mixerThread = Thread({ mixLoopSafe(blockFrames) }, "ktv-audio-mixer").apply { start() }
        } catch (e: Exception) {
            // 初始化失败时释放已分配的资源，不让异常导致进程崩溃
            runCatching { record?.release() }
            runCatching { track?.release() }
            runCatching { reader?.close() }
            runCatching { wavWriter?.close() }
            recorder = null
            player = null
            backingReader = null
            writer = null
            running = false
            throw e
        }
    }

    /** 后台线程里的任何异常都必须被吞掉，否则会导致整个进程崩溃退出。 */
    private fun mixLoopSafe(framesPerBlock: Int) {
        try {
            mixLoop(framesPerBlock)
        } catch (t: Throwable) {
            Log.e("AudioMixer", "混音线程异常，已安全停止", t)
            running = false
        }
    }

    private fun mixLoop(framesPerBlock: Int) {
        val micBuffer = ShortArray(framesPerBlock)
        // outputBuffer 写入录音文件（伴奏+人声）；monitorBuffer 用于耳返，只含人声。
        // 伴奏由 ExoPlayer 单播放器持续输出（真机上独立 AudioTrack 耳返伴奏不出声），
        // 这里耳返若再放伴奏会造成双重伴奏，故只回送人声。
        val outputBuffer = ByteArray(framesPerBlock * 4)
        val monitorBuffer = ByteArray(framesPerBlock * 4)
        val backingBuffer = ByteArray(framesPerBlock * 4)
        var nextBackingFrame = 0L

        while (running) {
            val read = recorder?.read(micBuffer, 0, framesPerBlock) ?: break
            if (read <= 0) continue

            // 伴奏推进由播放时钟决定，而不是麦克风读取速度，避免节奏错乱。
            val elapsedMs = elapsedMs()
            val targetBackingFrame = (elapsedMs * sampleRate) / 1000L

            val reader = backingReader
            var backingAvailable = 0
            if (reader != null) {
                // 时钟漂移落后较多时直接同步到目标位置，最多丢弃少量帧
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
                // 耳返只写人声（伴奏已由 ExoPlayer 单播放器输出，避免双重伴奏）
                VocalProcessor.writeShort(monitorBuffer, i * 4, mic)
                VocalProcessor.writeShort(monitorBuffer, i * 4 + 2, mic)
            }

            val bytes = read * 4
            // 录音文件：伴奏+人声完整混音
            writer?.write(outputBuffer, 0, bytes)
            // 耳返：仅人声；若独立 AudioTrack 不出声，伴奏仍由播放器提供，用户至少能听到伴奏。
            player?.write(monitorBuffer, 0, bytes)
            // 音高回调里的用户逻辑异常同样不能让混音线程崩溃。
            try {
                onMicFrame?.invoke(elapsedMs, micBuffer.copyOf(read))
            } catch (t: Throwable) {
                Log.e("AudioMixer", "音高回调异常，已忽略", t)
            }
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
