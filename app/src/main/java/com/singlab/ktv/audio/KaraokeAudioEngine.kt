package com.singlab.ktv.audio

import android.content.Context
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import com.arthenica.ffmpegkit.FFmpegKit
import com.arthenica.ffmpegkit.ReturnCode
import com.singlab.ktv.data.KtvSettings
import com.singlab.ktv.data.SongEntity
import com.singlab.ktv.data.SongRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import kotlin.math.roundToInt

data class BackingTrack(
    val file: File,
    val sampleRate: Int,
    val channels: Int,
    val dataOffset: Long
)

/** 最终交给 ExoPlayer 播放的媒体：有视频轨时为合成文件，否则为纯伴奏 WAV。 */
data class PlaybackMedia(val file: File, val hasVideo: Boolean)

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

    /**
     * 生成最终播放媒体：若源文件含视频轨，用 FFmpeg 把压制后伴奏 mux 回视频，
     * 让 ExoPlayer 单播放器同时输出画面与伴奏（双 AudioTrack 方案在部分机型无声）。
     * 纯音频文件直接播放伴奏 WAV。
     */
    suspend fun preparePlayback(song: SongEntity, backing: BackingTrack): PlaybackMedia =
        withContext(Dispatchers.IO) {
            val hasVideo = hasVideoTrack(Uri.parse(song.uri))
            if (!hasVideo) return@withContext PlaybackMedia(backing.file, false)

            val out = repository.muxedVideoFile(song.id)
            // 缓存命中：伴奏或源文件更新后通过 mtime 判断失效
            val needRebuild = !out.exists() || out.length() < 1024L ||
                out.lastModified() < backing.file.lastModified()
            if (needRebuild) {
                val tmp = File(out.parentFile, "${out.name}.tmp")
                if (tmp.exists()) tmp.delete()
                // content:// 需先复制到缓存，FFmpeg 无法直接打开 SAF Uri
                val src = File(context.cacheDir, "ktv_mux_src_${song.id.hashCode()}")
                try {
                    context.contentResolver.openInputStream(Uri.parse(song.uri))?.use { ins ->
                        FileOutputStream(src).use { fos -> ins.copyTo(fos, 256 * 1024) }
                    } ?: error("无法读取原始视频")
                    // 视频流直接拷贝（不重编码，速度快、无画质损失）；音频用压制后的伴奏。
                    // -shortest 保证输出时长与视频一致；音频转 AAC 以兼容 MP4/MKV 容器。
                    val cmd = listOf(
                        "-y", "-nostdin", "-loglevel", "error",
                        "-i", "\"${src.absolutePath}\"",
                        "-i", "\"${backing.file.absolutePath}\"",
                        "-map", "0:v:0", "-map", "1:a:0",
                        "-c:v", "copy", "-c:a", "aac", "-b:a", "192k",
                        "-shortest",
                        "\"${tmp.absolutePath}\""
                    ).joinToString(" ")
                    val session = FFmpegKit.execute(cmd)
                    if (!ReturnCode.isSuccess(session.returnCode)) {
                        val detail = session.failStackTrace ?: session.output?.takeLast(200) ?: "未知错误"
                        throw IllegalStateException("视频合成失败：$detail")
                    }
                    if (tmp.length() < 1024L) error("视频合成结果为空")
                    tmp.renameTo(out)
                } finally {
                    runCatching { src.delete() }
                    if (tmp.exists()) tmp.delete()
                }
            }
            PlaybackMedia(out, true)
        }

    /** 检测媒体是否含视频轨（srt/tx3g 字幕轨不算）。 */
    private fun hasVideoTrack(uri: Uri): Boolean {
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(context, uri, null)
            for (i in 0 until extractor.trackCount) {
                val mime = extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("video/")) return true
            }
        } catch (_: Exception) {
        } finally {
            runCatching { extractor.release() }
        }
        return false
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
