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
        // 0f = 原声；1f = 完全中置抵消；>1f = 过抵消（人声残留更少）
        private val amount = strength.coerceIn(0f, 1.5f)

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
                if (channels >= 2 && amount > 0.001f) {
                    // 中置抵消：out = 原声道 - amount * 中置。
                    // amount=1 理论完全消中置，>1 做适度过抵消，让残留人声更弱、变化更明显。
                    val center = (l + r) * 0.5f
                    val compL = l - amount * center
                    val compR = r - amount * center
                    // 抵消后整体补偿音量，避免“只是变小声”的错觉
                    val makeup = 1f + 0.35f * amount
                    writeShort(out, o, compL * makeup)
                    writeShort(out, o + 2, compR * makeup)
                } else {
                    val gain = if (amount <= 0.001f) 1f
                    else (1f - 0.55f * amount).coerceIn(0.05f, 1f)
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
