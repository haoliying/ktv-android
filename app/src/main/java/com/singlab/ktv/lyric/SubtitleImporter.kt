package com.singlab.ktv.lyric

import android.content.Context
import android.net.Uri
import java.io.BufferedReader
import java.io.InputStreamReader
import java.nio.charset.StandardCharsets

/**
 * 从用户选择的字幕文件（LRC / SRT / WebVTT）读取并转换为 LRC。
 * 不依赖系统语音识别服务，作为“无识别服务”时的可靠字幕来源。
 */
object SubtitleImporter {

    /** 读取 Uri 文本，支持 SAF content:// 与 file:// */
    fun readText(context: Context, uri: Uri): String? = try {
        context.contentResolver.openInputStream(uri)?.use { input ->
            BufferedReader(InputStreamReader(input, StandardCharsets.UTF_8)).use { reader ->
                reader.readText()
            }
        }
    } catch (_: Exception) {
        null
    }

    /**
     * 把任意支持的字幕文本转换成可直接解析的 LRC。
     * - LRC：原样返回（LyricParser 已支持 [mm:ss.xx] 标签）
     * - SRT / WebVTT：解析时间轴后转换为 LRC 标签
     */
    fun toLrc(raw: String): String {
        if (raw.isBlank()) return ""
        // 已经是 LRC
        if (LRC_TAG.containsMatchIn(raw)) return raw.trim()

        val lines = mutableListOf<RecognizedLine>()
        val timeLine = SRT_TIME
        val iterator = raw.lineSequence().iterator()
        while (iterator.hasNext()) {
            val line = iterator.next().trim()
            val match = timeLine.find(line) ?: continue
            val startMs = toMillis(
                match.groupValues[1], match.groupValues[2], match.groupValues[3], match.groupValues[4]
            )
            // 收集时间轴之后直到空行/下一时间轴之间的文本
            val texts = mutableListOf<String>()
            while (iterator.hasNext()) {
                val textLine = iterator.next().trim()
                if (textLine.isEmpty()) break
                if (timeLine.find(textLine) != null) {
                    // 当前时间轴后紧跟下一个时间轴，没有文本，回退不了迭代器，跳过
                    break
                }
                if (textLine.all { it.isDigit() }) continue // SRT 序号行
                texts += stripTags(textLine)
            }
            val text = texts.joinToString(" ").trim()
            if (text.isNotBlank()) {
                val endMs = toMillis(
                    match.groupValues[5], match.groupValues[6], match.groupValues[7], match.groupValues[8]
                )
                lines += RecognizedLine(startMs, endMs.coerceAtLeast(startMs), text)
            }
        }
        return if (lines.isEmpty()) "" else LyricParser.toLrc(lines)
    }

    private fun toMillis(h: String, m: String, s: String, ms: String): Long {
        val milliPart = when {
            ms.length >= 3 -> ms.take(3).toLong()
            ms.length == 2 -> ms.toLong() * 10
            ms.length == 1 -> ms.toLong() * 100
            else -> 0L
        }
        return h.toLong() * 3_600_000 + m.toLong() * 60_000 + s.toLong() * 1000 + milliPart
    }

    private fun stripTags(line: String): String = TAG.replace(line, "").trim()

    private val LRC_TAG = Regex("""\[\d{2}:\d{2}[.:]\d{1,3}\]""")
    private val SRT_TIME = Regex(
        """(\d{2}):(\d{2}):(\d{2})[,.](\d{1,3})\s*-->\s*(\d{2}):(\d{2}):(\d{2})[,.](\d{1,3})"""
    )
    private val TAG = Regex("""<[^>]+>""")
}
