package com.singlab.ktv.lyric

import android.content.Context
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets

/**
 * 从媒体文件的内嵌字幕轨（srt / webvtt / subrip / tx3g 等）提取字幕，
 * 转成 LRC 时间轴。命中率高、速度快，作为系统语音识别之外的可靠来源。
 */
object EmbeddedSubtitleExtractor {

    fun extract(context: Context, uri: Uri): String? {
        val extractor = MediaExtractor()
        return try {
            extractor.setDataSource(context, uri, null)
            val track = findSubtitleTrack(extractor) ?: return null
            extractor.selectTrack(track)
            val lines = mutableListOf<RecognizedLine>()
            val byteBuffer = ByteBuffer.allocateDirect(64 * 1024)
            while (true) {
                byteBuffer.clear()
                val size = extractor.readSampleData(byteBuffer, 0)
                if (size <= 0) break
                val startUs = extractor.sampleTime
                val endUs = startUs + 3_000_000L

                val bytes = ByteArray(size)
                byteBuffer.get(bytes)
                val raw = String(bytes, StandardCharsets.UTF_8)
                val cleaned = clean(raw)
                if (cleaned.isNotBlank()) {
                    lines += RecognizedLine(startUs / 1000L, endUs / 1000L, cleaned)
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

    /** 去掉 WebVTT/SRT 的序号行、时间轴行和 HTML 标签，合并为纯文本。 */
    private fun clean(raw: String): String {
        return raw.lineSequence()
            .map { it.trim() }
            .filter { line ->
                line.isNotEmpty() &&
                    !line.equals("WEBVTT", ignoreCase = true) &&
                    !TIME_AXIS.matches(line) &&
                    !line.all { it.isDigit() }
            }
            .joinToString(" ") { TAG.replace(it, "") }
            .trim()
    }

    private val TIME_AXIS = Regex(""".*-->.*""")
    private val TAG = Regex("""<[^>]+>""")
}
