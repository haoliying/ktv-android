package com.singlab.ktv.audio

import java.io.File
import java.io.RandomAccessFile

/** 只读取 WAV 头里的采样率/声道/位深，不加载音频数据。 */
object WavReader {
    data class Info(val sampleRate: Int, val channels: Int, val bitDepth: Int, val dataOffset: Long)

    fun read(file: File): Info {
        RandomAccessFile(file, "r").use { raf ->
            val header = ByteArray(64)
            val read = raf.read(header)
            require(read >= 44 && ascii(header, 0, 4) == "RIFF" && ascii(header, 8, 4) == "WAVE") {
                "不是有效的 WAV 文件"
            }
            val channels = le16(header, 22)
            val sampleRate = le32(header, 24)
            val bits = le16(header, 34)
            var offset = 44L
            // 扫描 chunk，定位 data 块（兼容 fmt 后跟 LIST 等额外块）
            var pos = 12L
            while (pos + 8 <= raf.length()) {
                raf.seek(pos)
                val id = ByteArray(4)
                raf.readFully(id)
                val size = readLe32(raf)
                if (ascii(id, 0, 4) == "data") {
                    offset = pos + 8
                    break
                }
                pos += 8 + size + (size and 1L)
            }
            return Info(sampleRate, channels.coerceAtLeast(1), bits, offset)
        }
    }

    private fun ascii(b: ByteArray, off: Int, len: Int): String =
        String(b, off, len, Charsets.US_ASCII)

    private fun le16(b: ByteArray, off: Int): Int =
        (b[off].toInt() and 0xFF) or ((b[off + 1].toInt() and 0xFF) shl 8)

    private fun le32(b: ByteArray, off: Int): Int =
        (b[off].toInt() and 0xFF) or ((b[off + 1].toInt() and 0xFF) shl 8) or
                ((b[off + 2].toInt() and 0xFF) shl 16) or ((b[off + 3].toInt() and 0xFF) shl 24)

    private fun readLe32(raf: RandomAccessFile): Long {
        val a = raf.read() and 0xFF
        val b = raf.read() and 0xFF
        val c = raf.read() and 0xFF
        val d = raf.read() and 0xFF
        return (a or (b shl 8) or (c shl 16) or (d shl 24)).toLong()
    }
}
