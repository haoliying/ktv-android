package com.singlab.ktv.audio

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaCodecList
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import com.arthenica.ffmpegkit.FFmpegKit
import com.arthenica.ffmpegkit.ReturnCode
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.roundToInt

data class PcmAudio(
    val pcm: ByteArray,
    val sampleRate: Int,
    val channels: Int,
    val bitDepth: Int = 16
)

data class DecodedFormat(
    val sampleRate: Int,
    val channels: Int
)

/** 解码器初始化失败（含 NAME_NOT_FOUND），此时尚未产生任何回调，可安全回退 FFmpeg。 */
private class CodecInitException(cause: Throwable) : Exception(cause)

object AudioDecoder {

    /**
     * 流式解码：每解出一块 PCM16 就回调，绝不在内存里保存整首歌。
     * onFormat 在任何 onChunk 之前调用一次，便于调用方按采样率/声道创建 WAV 写入器。
     *
     * 解码策略：
     *  1) 先用 MediaCodecList 探测设备是否支持该 MIME，支持则走原生硬解/软解（快）；
     *  2) 不支持（例如 MP2 的 audio/mpeg-L2、WMA、部分 FLAC）或解码器初始化失败时，
     *     回退 FFmpeg 解码为 16-bit PCM 文件，再流式读回，兼容绝大多数格式且不会 OOM。
     */
    fun decodeStream(
        context: Context,
        uri: Uri,
        onFormat: (DecodedFormat) -> Unit,
        onChunk: (ByteArray) -> Unit
    ): DecodedFormat {
        val extractor = MediaExtractor()
        extractor.setDataSource(context, uri, null)

        val trackIndex = selectAudioTrack(extractor)
        if (trackIndex < 0) {
            extractor.release()
            error("未找到可解码的音轨")
        }

        val format = extractor.getTrackFormat(trackIndex)
        val mime = format.getString(MediaFormat.KEY_MIME) ?: ""
        val decodedFormat = DecodedFormat(
            format.getInteger(MediaFormat.KEY_SAMPLE_RATE),
            format.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
        )

        if (isCodecSupported(mime)) {
            try {
                // 返回解码器实际输出格式（可能与 extractor 声明不同，如 HE-AAC SBR）
                return decodeWithMediaCodec(extractor, trackIndex, format, decodedFormat, onFormat, onChunk)
            } catch (e: CodecInitException) {
                // 解码器初始化失败（含 NAME_NOT_FOUND），尚未回调，安全回退 FFmpeg
            }
            // 解码中途的其他异常直接向上抛，避免回退造成数据重复
        } else {
            extractor.release()
        }

        return decodeFallback(context, uri, onFormat, onChunk)
    }

    /** 探测系统是否存在能解码该 MIME 的组件。 */
    private fun isCodecSupported(mime: String): Boolean {
        if (mime.isEmpty()) return false
        return try {
            val probe = MediaFormat.createAudioFormat(mime, 44100, 2)
            MediaCodecList(MediaCodecList.ALL_CODECS).findDecoderForFormat(probe) != null
        } catch (_: Exception) {
            false
        }
    }

    /** 原生 MediaCodec 解码路径（流式）。 */
    private fun decodeWithMediaCodec(
        extractor: MediaExtractor,
        trackIndex: Int,
        format: MediaFormat,
        decodedFormat: DecodedFormat,
        onFormat: (DecodedFormat) -> Unit,
        onChunk: (ByteArray) -> Unit
    ): DecodedFormat {
        extractor.selectTrack(trackIndex)
        runCatching {
            format.setInteger(MediaFormat.KEY_PCM_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
        }

        val mime = format.getString(MediaFormat.KEY_MIME) ?: ""
        val codec = try {
            MediaCodec.createDecoderByType(mime).also { c ->
                c.configure(format, null, null, 0)
                c.start()
            }
        } catch (e: Exception) {
            extractor.release()
            throw CodecInitException(e)
        }

        val info = MediaCodec.BufferInfo()
        val timeoutUs = 30_000L
        var inputEos = false
        var outputEos = false
        var encoding = AudioFormat.ENCODING_PCM_16BIT
        var formatSent = false
        // 关键：解码器实际输出格式可能与 extractor 声明不同（HE-AAC SBR 会翻倍采样率），
        // 必须以输出格式为准，否则写出的 WAV 采样率错误 → 声音变调、变速、杂乱。
        var actualFormat = decodedFormat

        try {
            while (!outputEos) {
                if (!inputEos) {
                    val inputIndex = codec.dequeueInputBuffer(timeoutUs)
                    if (inputIndex >= 0) {
                        val inputBuffer = codec.getInputBuffer(inputIndex) ?: continue
                        val size = extractor.readSampleData(inputBuffer, 0)
                        if (size < 0) {
                            codec.queueInputBuffer(
                                inputIndex, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM
                            )
                            inputEos = true
                        } else {
                            codec.queueInputBuffer(inputIndex, 0, size, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }

                when (val outputIndex = codec.dequeueOutputBuffer(info, timeoutUs)) {
                    MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val outFormat = codec.outputFormat
                        encoding = if (outFormat.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                            outFormat.getInteger(MediaFormat.KEY_PCM_ENCODING)
                        } else {
                            AudioFormat.ENCODING_PCM_16BIT
                        }
                        // 用解码器实际输出采样率/声道数覆盖，避免变调
                        val outRate = if (outFormat.containsKey(MediaFormat.KEY_SAMPLE_RATE))
                            outFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE) else actualFormat.sampleRate
                        val outChannels = if (outFormat.containsKey(MediaFormat.KEY_CHANNEL_COUNT))
                            outFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1) else actualFormat.channels
                        if (outRate > 0 && outChannels > 0) {
                            actualFormat = DecodedFormat(outRate, outChannels)
                        }
                    }

                    MediaCodec.INFO_TRY_AGAIN_LATER -> Unit

                    else -> if (outputIndex >= 0) {
                        val buffer = codec.getOutputBuffer(outputIndex)
                        if (buffer != null && info.size > 0) {
                            buffer.position(info.offset)
                            buffer.limit(info.offset + info.size)
                            val chunk = ByteArray(info.size)
                            buffer.get(chunk)
                            val pcm16 = toPcm16(chunk, encoding)
                            if (pcm16.isNotEmpty()) {
                                if (!formatSent) {
                                    onFormat(actualFormat)
                                    formatSent = true
                                }
                                onChunk(pcm16)
                            }
                        }
                        codec.releaseOutputBuffer(outputIndex, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
                            outputEos = true
                        }
                    }
                }
            }
        } finally {
            codec.stop()
            codec.release()
            extractor.release()
        }

        if (!formatSent) onFormat(actualFormat)
        return actualFormat
    }

    /**
     * FFmpeg 兜底：MediaCodec 不支持的音轨（MP2/WMA/部分 FLAC 等）。
     * 先把 content:// 输入复制到缓存文件，用 FFmpeg 解码为 44.1kHz 立体声 s16le，
     * 再分块读回回调，内存中始终只有单个块。
     */
    private fun decodeFallback(
        context: Context,
        uri: Uri,
        onFormat: (DecodedFormat) -> Unit,
        onChunk: (ByteArray) -> Unit
    ): DecodedFormat {
        val outFormat = DecodedFormat(44100, 2)
        val stamp = System.currentTimeMillis()
        val input = File(context.cacheDir, "ktv_ffmpeg_in_$stamp")
        val pcm = File(context.cacheDir, "ktv_ffmpeg_out_$stamp.pcm")
        try {
            val source = context.contentResolver.openInputStream(uri)
                ?: throw IllegalStateException("无法打开音频文件")
            source.use { ins ->
                FileOutputStream(input).use { out ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = ins.read(buf)
                        if (n <= 0) break
                        out.write(buf, 0, n)
                    }
                }
            }
            // 用参数数组传路径，避免手工拼引号导致含空格/特殊字符路径解析失败
            val args = arrayOf(
                "-y", "-nostdin", "-loglevel", "error",
                "-i", input.absolutePath,
                "-vn", "-map", "0:a:0",
                "-ac", "2", "-ar", "44100",
                "-c:a", "pcm_s16le", "-f", "s16le",
                pcm.absolutePath
            )
            val session = FFmpegKit.executeWithArguments(args)
            if (!ReturnCode.isSuccess(session.returnCode)) {
                val detail = session.output?.takeLast(300)
                    ?: session.failStackTrace
                    ?: "返回码 ${session.returnCode}"
                throw IllegalStateException("FFmpeg 解码失败：$detail")
            }

            onFormat(outFormat)
            val buf = ByteArray(64 * 1024)
            pcm.inputStream().use { fis ->
                while (true) {
                    val n = fis.read(buf)
                    if (n <= 0) break
                    onChunk(buf.copyOf(n))
                }
            }
        } finally {
            runCatching { input.delete() }
            runCatching { pcm.delete() }
        }
        return outFormat
    }

    /** 仅供短音频/参考分析使用；长音频请走 decodeStream。 */
    fun decode(context: Context, uri: Uri): PcmAudio {
        val output = ByteArrayOutputStream()
        var rate = 44100
        var ch = 1
        decodeStream(
            context, uri,
            onFormat = { rate = it.sampleRate; ch = it.channels },
            onChunk = { output.write(it, 0, it.size) }
        )
        return PcmAudio(output.toByteArray(), rate, ch, 16)
    }

    private fun selectAudioTrack(extractor: MediaExtractor): Int {
        for (i in 0 until extractor.trackCount) {
            val mime = extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME) ?: continue
            if (mime.startsWith("audio/")) return i
        }
        return -1
    }

    private fun toPcm16(raw: ByteArray, encoding: Int): ByteArray {
        return when (encoding) {
            AudioFormat.ENCODING_PCM_16BIT -> raw
            AudioFormat.ENCODING_PCM_8BIT -> {
                val out = ByteArray(raw.size * 2)
                var i = 0
                while (i < raw.size) {
                    val signed = (raw[i].toInt() and 0xFF) - 128
                    val value = (signed shl 8).toShort()
                    out[i * 2] = value.toByte()
                    out[i * 2 + 1] = (value.toInt() shr 8).toByte()
                    i++
                }
                out
            }

            AudioFormat.ENCODING_PCM_24BIT_PACKED -> {
                val frames = raw.size / 3
                val out = ByteArray(frames * 2)
                var frame = 0
                while (frame < frames) {
                    val base = frame * 3
                    var value = (raw[base].toInt() and 0xFF) or
                            ((raw[base + 1].toInt() and 0xFF) shl 8) or
                            ((raw[base + 2].toInt() and 0xFF) shl 16)
                    if (value and 0x800000 != 0) value = value or 0xFF000000.toInt()
                    val shortValue = (value shr 8).toShort()
                    out[frame * 2] = shortValue.toByte()
                    out[frame * 2 + 1] = (shortValue.toInt() shr 8).toByte()
                    frame++
                }
                out
            }

            AudioFormat.ENCODING_PCM_FLOAT -> {
                val floats = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer()
                val out = ByteArray(floats.remaining() * 2)
                var i = 0
                while (floats.hasRemaining()) {
                    val value = (floats.get().coerceIn(-1f, 1f) * 32767f).roundToInt().toShort()
                    out[i * 2] = value.toByte()
                    out[i * 2 + 1] = (value.toInt() shr 8).toByte()
                    i++
                }
                out
            }

            else -> raw
        }
    }
}
