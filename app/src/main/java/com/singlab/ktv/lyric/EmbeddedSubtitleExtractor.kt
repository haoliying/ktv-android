package com.singlab.ktv.lyric

import android.content.Context
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets

/**
 * 从媒体文件的内嵌字幕轨（srt / webvtt / subrip / tx3g / ass / ssa 等）提取字幕，
 * 转成 LRC 时间轴。命中率高、速度快，作为系统语音识别之外的可靠来源。
 *
 * 重点兼容 MKV 常见的 ASS/SSA 字幕：其样本是带样式标签的文本行，需要专门解析
 * Dialogue 行的时间戳与正文，否则会被当成噪声丢弃（这正是此前"字幕出不来"的主因）。
 */
object EmbeddedSubtitleExtractor {

    fun extract(context: Context, uri: Uri): String? {
        val extractor = MediaExtractor()
        return try {
            extractor.setDataSource(context, uri, null)
            val track = findSubtitleTrack(extractor) ?: return null
            val mime = (extractor.getTrackFormat(track).getString(MediaFormat.KEY_MIME) ?: "").lowercase()
            extractor.selectTrack(track)
            val lines = mutableListOf<RecognizedLine>()
            val byteBuffer = ByteBuffer.allocateDirect(256 * 1024)
            while (true) {
                byteBuffer.clear()
                val size = extractor.readSampleData(byteBuffer, 0)
                if (size <= 0) break
                val startUs = extractor.sampleTime
                val bytes = ByteArray(size)
                byteBuffer.get(bytes)

                val text = when {
                    mime.contains("tx3g") -> parseTx3g(bytes)
                    mime.contains("ass") || mime.contains("ssa") -> parseAss(bytes)
                    else -> String(bytes, StandardCharsets.UTF_8)
                }
                val cleaned = clean(text)
                if (cleaned.isNotBlank()) {
                    lines += RecognizedLine(startUs / 1000L, startUs / 1000L + 3_000L, cleaned)
                }
                if (!extractor.advance()) break
            }
            if (lines.isEmpty()) null else LyricParser.toLrc(lines)
        } catch (_: Exception) {
            null
        } finally {
            extractor.release()
        }
    }

    private fun findSubtitleTrack(extractor: MediaExtractor): Int? {
        for (i in 0 until extractor.trackCount) {
            val mime = extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME) ?: continue
            val m = mime.lowercase()
            if (m.startsWith("text/") || m.contains("subrip") || m.contains("srt") ||
                m.contains("vtt") || m.contains("tx3g") || m.contains("ssa") || m.contains("ass")
            ) {
                return i
            }
        }
        return null
    }

    /** tx3g 每个样本前有 2 字节大端长度，且可能带风格盒；简单取可读 ASCII/UTF-8 文本。 */
    private fun parseTx3g(bytes: ByteArray): String {
        if (bytes.size < 2) return ""
        val textLen = ((bytes[0].toInt() and 0xFF) shl 8) or (bytes[1].toInt() and 0xFF)
        val end = (2 + textLen).coerceAtMost(bytes.size)
        return String(bytes, 2, end - 2, StandardCharsets.UTF_8)
    }

    /**
     * ASS/SSA：一个样本可能含多行，取 Dialogue: 行的第 10 个字段（正文）。
     * 也兼容样本本身只有正文的情况。
     */
    private fun parseAss(bytes: ByteArray): String {
        val raw = String(bytes, StandardCharsets.UTF_8)
        val texts = mutableListOf<String>()
        raw.lineSequence().forEach { line ->
            val trimmed = line.trim()
            if (trimmed.startsWith("Dialogue:", ignoreCase = true)) {
                // 格式：Dialogue: Marked,Start,End,Style,Name,MarginL,...,Text
                val comma = trimmed.indexOf(',', startIndex = "Dialogue:".length)
                if (comma >= 0) {
                    val fields = trimmed.substring(comma + 1).split(',', limit = 10)
                    if (fields.size >= 10) texts += fields[9]
                }
            } else if (trimmed.isNotBlank() &&
                !trimmed.startsWith("[", ignoreCase = false) &&
                !trimmed.contains(":") // 跳过 Section/Format 头
            ) {
                texts += trimmed
            }
        }
        return texts.joinToString(" ")
    }

    /** 去掉序号行、时间轴行、HTML 标签与 ASS 样式覆盖标签 {\\...}，合并为纯文本。 */
    private fun clean(raw: String): String {
        return raw.lineSequence()
            .map { it.trim() }
            .filter { line ->
                line.isNotEmpty() &&
                    !line.equals("WEBVTT", ignoreCase = true) &&
                    !TIME_AXIS.matches(line) &&
                    !line.all { it.isDigit() }
            }
            .joinToString(" ") { line ->
                ASS_OVERRIDE.replace(TAG.replace(line, ""), "")
            }
            .trim()
    }

    private val TIME_AXIS = Regex(""".*-->.*""")
    private val TAG = Regex("""<[^>]+>""")
    private val ASS_OVERRIDE = Regex("""\{[^}]*\}""")
}
