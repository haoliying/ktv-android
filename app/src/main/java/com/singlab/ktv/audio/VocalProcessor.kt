package com.singlab.ktv.audio

import kotlin.math.floor
import kotlin.math.roundToInt

object VocalProcessor {

    private val SUPPORTED_RATES = setOf(8000, 11025, 16000, 22050, 44100, 48000)

    fun ensureSupportedSampleRate(audio: PcmAudio, fallbackRate: Int = 44100): PcmAudio {
        if (audio.sampleRate in SUPPORTED_RATES) return audio
        return resample(audio, fallbackRate)
    }

    fun resample(audio: PcmAudio, targetRate: Int): PcmAudio {
        if (audio.sampleRate == targetRate) return audio
        val sourceFrames = audio.pcm.size / (audio.channels * 2)
        if (sourceFrames == 0) return audio.copy(sampleRate = targetRate)

        val targetFrames = (sourceFrames.toDouble() * targetRate / audio.sampleRate).roundToInt()
        val output = ByteArray(targetFrames * audio.channels * 2)

        for (frame in 0 until targetFrames) {
            val sourcePosition = frame.toDouble() * audio.sampleRate / targetRate
            val leftFrame = floor(sourcePosition).toInt().coerceIn(0, sourceFrames - 1)
            val rightFrame = (leftFrame + 1).coerceAtMost(sourceFrames - 1)
            val fraction = (sourcePosition - leftFrame).toFloat()

            for (channel in 0 until audio.channels) {
                val leftIndex = (leftFrame * audio.channels + channel) * 2
                val rightIndex = (rightFrame * audio.channels + channel) * 2
                val left = readShort(audio.pcm, leftIndex).toFloat()
                val right = readShort(audio.pcm, rightIndex).toFloat()
                val mixed = left + (right - left) * fraction
                writeShort(output, (frame * audio.channels + channel) * 2, mixed)
            }
        }
        return audio.copy(pcm = output, sampleRate = targetRate)
    }

    /**
     * 立体声中置人声抑制：把左右声道共有的中置成分减弱。
     * 对单声道只能整体降低音量，无法真正分离人声。
     */
    fun suppressCenterVocal(audio: PcmAudio, strength: Float): PcmAudio {
        val amount = strength.coerceIn(0f, 1.5f)
        if (amount <= 0.001f) return audio
        val output = audio.pcm.copyOf()

        if (audio.channels >= 2) {
            var offset = 0
            while (offset + 3 < output.size) {
                val left = readShort(output, offset).toFloat()
                val right = readShort(output, offset + 2).toFloat()
                val center = (left + right) / 2f
                writeShort(output, offset, left - amount * center)
                writeShort(output, offset + 2, right - amount * center)
                offset += 4
            }
        } else {
            val gain = (1f - 0.65f * amount).coerceIn(0.05f, 1f)
            var offset = 0
            while (offset + 1 < output.size) {
                writeShort(output, offset, readShort(output, offset).toFloat() * gain)
                offset += 2
            }
        }
        return audio.copy(pcm = output)
    }

    /** 取立体声的中置成分，作为原唱音高参考；单声道则直接使用原音频。 */
    fun extractVocalReference(audio: PcmAudio): PcmAudio {
        if (audio.channels < 2) return audio.copy(channels = 1)
        val sourceFrames = audio.pcm.size / 4
        val output = ByteArray(sourceFrames * 2)
        var frame = 0
        while (frame < sourceFrames) {
            val offset = frame * 4
            val center = (readShort(audio.pcm, offset).toInt() +
                    readShort(audio.pcm, offset + 2).toInt()) / 2f
            writeShort(output, frame * 2, center)
            frame++
        }
        return PcmAudio(output, audio.sampleRate, 1, 16)
    }

    fun toMonoShorts(audio: PcmAudio): ShortArray {
        if (audio.channels == 1) {
            val result = ShortArray(audio.pcm.size / 2)
            var i = 0
            while (i < result.size) {
                result[i] = readShort(audio.pcm, i * 2)
                i++
            }
            return result
        }
        val frames = audio.pcm.size / (audio.channels * 2)
        val result = ShortArray(frames)
        var frame = 0
        while (frame < frames) {
            var sum = 0
            for (channel in 0 until audio.channels) {
                sum += readShort(audio.pcm, (frame * audio.channels + channel) * 2).toInt()
            }
            result[frame] = (sum / audio.channels).toShort()
            frame++
        }
        return result
    }

    /**
     * 流式声道归一化 + 中置人声抵消。
     * 输入任意声道数的 PCM16 数据块，恒输出立体声 PCM16，彻底消除
     * “伴奏是单声道却按立体声步进”导致的播放错乱。
     * 逐帧独立处理，无跨块状态，内存恒定。
     */
    class VocalSuppressionStream(
        private val channels: Int,
        strength: Float
    ) {
        // 滑块 0~1.5 映射为“实际抵消系数”k（0~1）。
        // 关键：不做 100% 完全中置抵消——鼓、贝斯、主旋律等大量乐器也在中置，
        // 完全抵消会把音乐主体一起抽空，听感就是“乱、不像原音乐”。
        // 默认 0.6 → k≈0.42，明显削弱人声但保留音乐主体；拉满 1.5 → k=1 强抵消。
        private val k = (strength.coerceIn(0f, 1.5f) * 0.7f).coerceIn(0f, 1f)
        // 仅极轻微的响度补偿，避免旧版 1.35 倍放大导致的削波失真
        private val makeup = 1f + 0.05f * k

        fun process(chunk: ByteArray): ByteArray {
            if (chunk.isEmpty()) return ByteArray(0)
            val frames = chunk.size / (channels * 2)
            if (frames <= 0) return ByteArray(0)
            val out = ByteArray(frames * 4)
            for (f in 0 until frames) {
                val base = f * channels * 2
                val l = readShort(chunk, base).toFloat()
                val r = if (channels >= 2) readShort(chunk, base + 2).toFloat() else l
                val o = f * 4
                if (channels >= 2 && k > 0.001f) {
                    // 中置抵消：out = 声道 - k * 中置。
                    // k<1 时保留 (1-k) 的中置成分，人声变弱而音乐主体仍在。
                    val center = (l + r) * 0.5f
                    val compL = l - k * center
                    val compR = r - k * center
                    writeShort(out, o, compL * makeup)
                    writeShort(out, o + 2, compR * makeup)
                } else {
                    val gain = if (k <= 0.001f) 1f
                    else (1f - 0.5f * k).coerceIn(0.05f, 1f)
                    writeShort(out, o, l * gain)
                    writeShort(out, o + 2, r * gain)
                }
            }
            return out
        }
    }

    fun readShort(bytes: ByteArray, offset: Int): Short {
        if (offset + 1 >= bytes.size) return 0
        return ((bytes[offset].toInt() and 0xFF) or
                ((bytes[offset + 1].toInt() and 0xFF) shl 8)).toShort()
    }

    fun writeShort(bytes: ByteArray, offset: Int, value: Float) {
        if (offset + 1 >= bytes.size) return
        val clamped = value.coerceIn(-32768f, 32767f).toInt().toShort()
        bytes[offset] = clamped.toByte()
        bytes[offset + 1] = (clamped.toInt() shr 8).toByte()
    }
}
