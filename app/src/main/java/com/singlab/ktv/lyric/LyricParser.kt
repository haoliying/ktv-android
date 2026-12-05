package com.singlab.ktv.lyric

import java.util.Locale

data class LyricLine(
    val timeMs: Long,
    val text: String
)

data class RecognizedLine(
    val startMs: Long,
    val endMs: Long,
    val text: String
)

object LyricParser {
    private val TIME_TAG = Regex("""\[(\d{2}):(\d{2})(?:[.:](\d{1,3}))?\](.*)""")

    fun parse(lrc: String): List<LyricLine> {
        return lrc.lineSequence()
            .mapNotNull { line ->
                val match = TIME_TAG.find(line) ?: return@mapNotNull null
                val minutes = match.groupValues[1].toLong()
                val seconds = match.groupValues[2].toLong()
                val fractionRaw = match.groupValues[3]
                val fraction = when {
                    fractionRaw.isEmpty() -> 0L
                    fractionRaw.length == 1 -> fractionRaw.toLong() * 100
                    fractionRaw.length == 2 -> fractionRaw.toLong() * 10
                    else -> fractionRaw.take(2).toLong()
                }
                val text = match.groupValues[4].trim()
                if (text.isEmpty()) null else LyricLine(minutes * 60_000 + seconds * 1000 + fraction, text)
            }
            .sortedBy { it.timeMs }
            .toList()
    }

    fun formatTime(timeMs: Long): String {
        val centiseconds = (timeMs.coerceAtLeast(0) / 10)
        val minutes = centiseconds / 6000
        val seconds = (centiseconds / 100) % 60
        val cs = centiseconds % 100
        return String.format(Locale.ROOT, "%02d:%02d.%02d", minutes, seconds, cs)
    }

    fun toLrc(lines: List<RecognizedLine>): String {
        return buildString {
            append("[ar:唱享KTV自动生成]\n")
            append("[tool:系统语音识别]\n")
            lines.filter { it.text.isNotBlank() }.forEach { line ->
                append('[').append(formatTime(line.startMs)).append(']').append(line.text.trim()).append('\n')
            }
        }
    }

    fun activeIndex(lines: List<LyricLine>, positionMs: Long): Int {
        if (lines.isEmpty()) return -1
        for (i in lines.indices) {
            val next = if (i + 1 < lines.size) lines[i + 1].timeMs else Long.MAX_VALUE
            if (positionMs in lines[i].timeMs until next) return i
        }
        return -1
    }
}
