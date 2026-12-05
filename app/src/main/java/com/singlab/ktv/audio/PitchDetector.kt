package com.singlab.ktv.audio

import kotlin.math.abs
import kotlin.math.sqrt

data class PitchResult(
    val hz: Float,
    val confidence: Float,
    val rms: Float
)

object PitchDetector {

    fun detectPitch(samples: ShortArray, sampleRate: Int): PitchResult? {
        if (samples.size < 512) return null

        var sumSquares = 0.0
        for (sample in samples) sumSquares += sample.toDouble() * sample
        val rms = sqrt(sumSquares / samples.size).toFloat()
        if (rms < 60f) return null

        val minLag = (sampleRate / 1100f).toInt().coerceAtLeast(2)
        val maxLag = (sampleRate / 70f).toInt().coerceAtMost(samples.size / 2)
        if (maxLag <= minLag) return null

        val difference = FloatArray(maxLag + 1)
        for (lag in minLag..maxLag) {
            var diff = 0.0
            var i = 0
            while (i + lag < samples.size) {
                val delta = samples[i].toFloat() - samples[i + lag].toFloat()
                diff += delta * delta
                i++
            }
            difference[lag] = if (diff == 0.0) 0f else (diff / (samples.size - lag)).toFloat()
        }

        var cumulative = 0f
        var bestLag = -1
        var bestValue = Float.MAX_VALUE
        for (lag in minLag..maxLag) {
            cumulative += difference[lag]
            val normalized = difference[lag] * lag / cumulative.coerceAtLeast(1e-6f)
            if (normalized < bestValue) {
                bestValue = normalized
                bestLag = lag
            }
        }
        if (bestLag <= 0 || bestValue > 0.22f) return null

        val left = difference.getOrElse(bestLag - 1) { difference[bestLag] }
        val right = difference.getOrElse(bestLag + 1) { difference[bestLag] }
        val denominator = 2f * difference[bestLag] - left - right
        val shift = if (abs(denominator) > 1e-6f) {
            ((right - left) / (2f * denominator)).coerceIn(-1f, 1f)
        } else {
            0f
        }
        val refinedLag = bestLag + shift
        val hz = sampleRate / refinedLag
        if (hz < 70f || hz > 1200f) return null

        return PitchResult(hz, (1f - bestValue).coerceIn(0f, 1f), rms)
    }
}
