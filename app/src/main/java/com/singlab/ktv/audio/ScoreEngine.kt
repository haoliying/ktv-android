package com.singlab.ktv.audio

import kotlin.math.abs
import kotlin.math.log2
import kotlin.math.roundToInt

data class PitchFrame(
    val timeMs: Long,
    val hz: Float,
    val confidence: Float
)

data class ScoreResult(
    val score: Int,
    val averageCents: Float,
    val coverage: Float,
    val comment: String
) {
    fun toJson(): String {
        val safeComment = comment.replace("\"", "\\\"")
        return "{\"score\":$score,\"averageCents\":${averageCents.roundToInt()}," +
                "\"coverage\":${(coverage * 100).roundToInt()},\"comment\":\"$safeComment\"}"
    }
}

object ScoreEngine {
    private const val FRAME_MS = 60L

    fun buildReferenceProfile(audio: PcmAudio): List<PitchFrame> {
        val vocalReference = VocalProcessor.extractVocalReference(audio)
        val mono = VocalProcessor.toMonoShorts(vocalReference)
        return analyzeMono(mono, audio.sampleRate)
    }

    fun analyzeMono(samples: ShortArray, sampleRate: Int): List<PitchFrame> {
        val frameSize = (sampleRate * FRAME_MS / 1000).toInt().coerceAtLeast(256)
        val result = mutableListOf<PitchFrame>()
        var offset = 0
        var frameIndex = 0

        while (offset + frameSize <= samples.size) {
            val slice = samples.copyOfRange(offset, offset + frameSize)
            val pitch = PitchDetector.detectPitch(slice, sampleRate)
            if (pitch != null && pitch.confidence >= 0.25f) {
                result += PitchFrame(frameIndex * FRAME_MS, pitch.hz, pitch.confidence)
            }
            offset += frameSize
            frameIndex++
        }
        return result
    }

    fun score(
        singerFrames: List<PitchFrame>,
        referenceFrames: List<PitchFrame>
    ): ScoreResult {
        if (referenceFrames.isEmpty() || singerFrames.isEmpty()) {
            return ScoreResult(0, 0f, 0f, "没有足够的音高数据，请确认原唱和麦克风输入正常")
        }

        var totalPenalty = 0f
        var totalCents = 0f
        var matched = 0

        for (singer in singerFrames) {
            if (singer.confidence < 0.28f || singer.hz <= 0f) continue
            val nearest = referenceFrames.minByOrNull { abs(it.timeMs - singer.timeMs) }
                ?: continue
            if (abs(nearest.timeMs - singer.timeMs) > 600L) continue
            if (nearest.hz <= 0f) continue

            val cents = 1200f * log2(singer.hz / nearest.hz)
            totalCents += abs(cents)
            totalPenalty += penaltyFor(cents)
            matched++
        }

        if (matched == 0) {
            return ScoreResult(0, 0f, 0f, "未检测到与原唱匹配的演唱音高")
        }

        val coverage = (matched.toFloat() / referenceFrames.size).coerceIn(0f, 1f)
        val averagePenalty = totalPenalty / matched
        val averageCents = totalCents / matched
        val raw = (100f - averagePenalty).coerceIn(0f, 100f)
        val finalScore = (raw * (0.5f + 0.5f * coverage)).roundToInt().coerceIn(0, 100)

        val comment = when {
            finalScore >= 90 -> "音准很稳，节奏贴合原唱，表现优秀"
            finalScore >= 75 -> "整体不错，注意个别音的偏差"
            finalScore >= 60 -> "基本跟上了旋律，可以继续练气息和音准"
            else -> "音准或节奏偏差较大，建议放慢速度分段练习"
        }

        return ScoreResult(finalScore, averageCents, coverage, comment)
    }

    private fun penaltyFor(cents: Float): Float {
        return when (abs(cents)) {
            in 0f..25f -> 0f
            in 25f..50f -> 6f
            in 50f..100f -> 16f
            in 100f..200f -> 38f
            else -> 65f
        }
    }
}
