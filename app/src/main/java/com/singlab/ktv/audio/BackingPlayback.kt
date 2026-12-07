package com.singlab.ktv.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.util.Log
import java.io.File
import java.io.RandomAccessFile
import kotlin.math.max

/**
 * 独立播放伴奏 WAV 到 AudioTrack，播放位置由外部时钟（ExoPlayer）驱动。
 *
 * 用途：ExoPlayer 播放包含视频的原始媒体（画面正常、音轨静音）作为统一时钟，
 * 伴奏声音由本类输出，从而在压制原唱的同时保留 MKV/MP4 的视频画面。
 */
class BackingPlayback(
    private val backingFile: File,
    private val backingDataOffset: Long,
    private val sampleRate: Int,
    private val positionProvider: () -> Long
) {
    @Volatile
    private var running = false
    @Volatile
    var volume: Float = 1f
    private var audioTrack: AudioTrack? = null
    private var reader: RandomAccessFile? = null
    private var thread: Thread? = null

    val isRunning: Boolean get() = running

    fun start() {
        if (running) return
        var track: AudioTrack? = null
        var raf: RandomAccessFile? = null
        try {
            val min = AudioTrack.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_OUT_STEREO,
                AudioFormat.ENCODING_PCM_16BIT
            )
            require(min > 0) { "伴奏播放采样率不支持：$sampleRate" }
            val bufSize = max(min, sampleRate / 2)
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
                .setBufferSizeInBytes(bufSize)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
            raf = RandomAccessFile(backingFile, "r")
            audioTrack = track
            reader = raf
            running = true
            track.play()
            thread = Thread({ loopSafe() }, "ktv-backing-playback").apply { start() }
        } catch (e: Exception) {
            runCatching { track?.release() }
            runCatching { raf?.close() }
            audioTrack = null
            reader = null
            running = false
            throw e
        }
    }

    private fun loopSafe() {
        try {
            loop()
        } catch (t: Throwable) {
            Log.e("BackingPlayback", "伴奏播放线程异常，已安全停止", t)
            running = false
        }
    }

    private fun loop() {
        val frames = max(sampleRate / 50, 256)
        val buf = ByteArray(frames * 4)
        var nextFrame = 0L
        var lastPos = -1L
        var stalled = 0
        while (running) {
            val pos = positionProvider().coerceAtLeast(0L)
            if (pos == lastPos) {
                stalled++
                // 播放暂停或尚未开始时不要继续往 AudioTrack 写数据
                if (stalled > 2) {
                    Thread.sleep(20)
                    continue
                }
            } else {
                stalled = 0
                lastPos = pos
            }
            val target = pos * sampleRate / 1000L
            // seek 或漂移过大时重新定位
            if (nextFrame < target - sampleRate / 10 || nextFrame > target + sampleRate) {
                nextFrame = target
            }
            val raf = reader ?: break
            raf.seek(backingDataOffset + nextFrame * 4)
            var total = 0
            while (total < buf.size) {
                val n = raf.read(buf, total, buf.size - total)
                if (n <= 0) break
                total += n
            }
            if (total <= 0) {
                Thread.sleep(20)
                continue
            }
            if (volume != 1f) {
                var i = 0
                while (i + 1 < total) {
                    VocalProcessor.writeShort(buf, i, VocalProcessor.readShort(buf, i).toFloat() * volume)
                    i += 2
                }
            }
            val written = audioTrack?.write(buf, 0, total) ?: break
            nextFrame += written / 4
        }
    }

    fun stop() {
        if (!running) return
        running = false
        try {
            thread?.join(1000)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        }
        runCatching { audioTrack?.stop() }
        audioTrack?.release()
        runCatching { reader?.close() }
        audioTrack = null
        reader = null
        thread = null
    }
}
