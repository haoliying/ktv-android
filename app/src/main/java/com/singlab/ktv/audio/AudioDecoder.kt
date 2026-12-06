package com.singlab.ktv.audio

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import java.io.ByteArrayOutputStream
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

object AudioDecoder {

    /**
     * 流式解码：每解出一块 PCM16 就回调，绝不在内存里保存整首歌。
     * onFormat 在任何 onChunk 之前调用一次，便于调用方按采样率/声道创建 WAV 写入器。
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
        val mime = format.getString(MediaFormat.KEY_MIME)
            ?: throw IllegalStateException("音轨缺少 MIME 信息")
        val sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        val channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
        val decodedFormat = DecodedFormat(sampleRate, channels)

        extractor.selectTrack(trackIndex)
        runCatching {
            format.setInteger(MediaFormat.KEY_PCM_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
        }

        val codec = MediaCodec.createDecoderByType(mime)
        codec.configure(format, null, null, 0)
        codec.start()

        val info = MediaCodec.BufferInfo()
        val timeoutUs = 30_000L
        var inputEos = false
        var outputEos = false
        var encoding = AudioFormat.ENCODING_PCM_16BIT
        var formatSent = false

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
                                    onFormat(decodedFormat)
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

        if (!formatSent) onFormat(decodedFormat)
        return decodedFormat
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
