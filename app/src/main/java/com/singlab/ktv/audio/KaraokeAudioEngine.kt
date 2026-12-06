package com.singlab.ktv.audio

import android.content.Context
import android.net.Uri
import com.singlab.ktv.data.KtvSettings
import com.singlab.ktv.data.SongEntity
import com.singlab.ktv.data.SongRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt

data class BackingTrack(
    val file: File,
    val sampleRate: Int,
    val channels: Int,
    val dataOffset: Long
)

class KaraokeAudioEngine(
    private val context: Context,
    private val repository: SongRepository
) {

    /**
     * 流式生成伴奏 WAV：解码一块、抵消一块、写一块，内存中始终只有单个音频块。
     * 输出统一为 44.1kHz 立体声，从根本上避免采样率/声道不一致造成的错乱。
     */
    suspend fun prepareBacking(song: SongEntity, suppression: Float): BackingTrack =
        withContext(Dispatchers.IO) {
            val cacheFile = repository.backingFile(song.id, suppression)
            val targetRate = 44100
            if (!cacheFile.exists() || cacheFile.length() < 128L) {
                val tmpFile = File(cacheFile.parentFile, "${cacheFile.name}.tmp")
                if (tmpFile.exists()) tmpFile.delete()
                var writer: StreamingWavWriter? = null
                var sourceRate = 0
                var processor: VocalProcessor.VocalSuppressionStream? = null
                try {
                    AudioDecoder.decodeStream(
                        context, Uri.parse(song.uri),
                        onFormat = { fmt ->
                            sourceRate = fmt.sampleRate
                            currentChannels = fmt.channels
                            processor = VocalProcessor.VocalSuppressionStream(fmt.channels, suppression)
                            writer = StreamingWavWriter(tmpFile, targetRate, 2)
                        },
                        onChunk = { chunk ->
                            val w = writer ?: return@decodeStream
                            val p = processor ?: return@decodeStream
                            // 先把任意声道归一化成立体声并做中置抵消，再重采样到 44.1k
                            val stereo = p.process(chunk)
                            val resampled = resampleBlock(stereo, sourceRate, targetRate)
                            w.write(resampled, 0, resampled.size)
                        }
                    )
                    writer?.close()
                    if (tmpFile.length() > 128L) {
                        tmpFile.renameTo(cacheFile)
                    } else {
                        tmpFile.delete()
                        error("生成的伴奏为空")
                    }
                    repository.markBackingReady(song.id)
                } finally {
                    runCatching { writer?.close() }
                    if (tmpFile.exists()) tmpFile.delete()
                }
            }
            val info = WavReader.read(cacheFile)
            BackingTrack(cacheFile, info.sampleRate, info.channels, info.dataOffset)
        }

    // decodeStream 的 onFormat 回调里同步写入，供 onChunk 读取源文件声道数
    private var currentChannels: Int = 1

    /** 流式重采样一个立体声块到目标采样率（线性插值）。 */
    private fun resampleBlock(block: ByteArray, sourceRate: Int, targetRate: Int): ByteArray {
        if (sourceRate <= 0 || sourceRate == targetRate || block.size < 4) return block
        val frames = block.size / 4
        val outFrames = (frames.toLong() * targetRate / sourceRate).toInt().coerceAtLeast(1)
        val out = ByteArray(outFrames * 4)
        for (i in 0 until outFrames) {
            val pos = i.toDouble() * sourceRate / targetRate
            val i0 = pos.toInt().coerceIn(0, frames - 1)
            val i1 = (i0 + 1).coerceAtMost(frames - 1)
            val frac = (pos - i0).toFloat()
            for (c in 0..1) {
                val a = VocalProcessor.readShort(block, i0 * 4 + c * 2).toFloat()
                val b = VocalProcessor.readShort(block, i1 * 4 + c * 2).toFloat()
                VocalProcessor.writeShort(out, i * 4 + c * 2, a + (b - a) * frac)
            }
        }
        return out
    }

    suspend fun buildReferenceProfile(song: SongEntity): List<PitchFrame> =
        withContext(Dispatchers.IO) {
            val analyzer = PitchAnalyzer()
            try {
                AudioDecoder.decodeStream(
                    context, Uri.parse(song.uri),
                    onFormat = { fmt ->
                        analyzer.setSampleRate(fmt.sampleRate)
                        fmtChannels = fmt.channels
                    },
                    onChunk = { chunk -> analyzer.feed(chunk, fmtChannels) }
                )
            } catch (_: Exception) {
                // 参考音高失败不影响演唱与录音，评分时会自动降级
            }
            analyzer.finish()
        }

    private var fmtChannels: Int = 1

    fun createMixer(
        track: BackingTrack,
        settings: KtvSettings,
        positionProvider: () -> Long,
        onMicFrame: (elapsedMs: Long, samples: ShortArray) -> Unit
    ): AudioMixer {
        return AudioMixer(
            sampleRate = track.sampleRate,
            backingFile = track.file,
            backingDataOffset = track.dataOffset,
            backingVolume = settings.originalVolume,
            micVolume = settings.micVolume,
            positionProvider = positionProvider,
            onMicFrame = onMicFrame
        )
    }
}

/**
 * 增量音高分析：流式接收 PCM 块，按固定帧长做音高检测，不保留整首歌。
 * 输入统一先转换为单声道 short。
 */
private class PitchAnalyzer(private val frameMs: Long = 60L) {
    private var sampleRate = 44100
    private val pending = mutableListOf<Short>()
    private val result = mutableListOf<PitchFrame>()
    private var frameIndex = 0L

    fun setSampleRate(rate: Int) {
        if (rate > 0) sampleRate = rate
    }

    fun feed(chunk: ByteArray, channels: Int) {
        val safeChannels = channels.coerceAtLeast(1)
        val frames = chunk.size / (safeChannels * 2)
        val frameSize = (sampleRate * frameMs / 1000).toInt().coerceAtLeast(256)
        for (f in 0 until frames) {
            val base = f * safeChannels * 2
            var sum = 0
            for (c in 0 until safeChannels) {
                sum += VocalProcessor.readShort(chunk, base + c * 2).toInt()
            }
            pending.add((sum / safeChannels).toShort())
            if (pending.size >= frameSize) {
                val arr = pending.toShortArray()
                val pitch = PitchDetector.detectPitch(arr, sampleRate)
                if (pitch != null && pitch.confidence >= 0.25f) {
                    result += PitchFrame(frameIndex * frameMs, pitch.hz, pitch.confidence)
                }
                frameIndex++
                pending.clear()
            }
        }
    }

    fun finish(): List<PitchFrame> = result.toList()
}
