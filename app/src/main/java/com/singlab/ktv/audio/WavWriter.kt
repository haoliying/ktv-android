package com.singlab.ktv.audio

import java.io.Closeable
import java.io.File
import java.io.RandomAccessFile

object WavWriter {
    fun write(file: File, audio: PcmAudio) {
        StreamingWavWriter(file, audio.sampleRate, audio.channels, audio.bitDepth).use { writer ->
            writer.write(audio.pcm, 0, audio.pcm.size)
        }
    }
}

class StreamingWavWriter(
    file: File,
    private val sampleRate: Int,
    private val channels: Int,
    private val bitDepth: Int = 16
) : Closeable {
    private val raf = RandomAccessFile(file, "rw")
    private var dataBytes = 0L
    private var closed = false

    init {
        file.parentFile?.mkdirs()
        repeat(44) { raf.write(0) }
    }

    fun write(pcm: ByteArray, offset: Int, length: Int) {
        if (closed) return
        raf.write(pcm, offset, length)
        dataBytes += length
    }

    override fun close() {
        if (closed) return
        closed = true
        writeHeader()
        raf.close()
    }

    private fun writeHeader() {
        val byteRate = sampleRate * channels * (bitDepth / 8)
        val blockAlign = channels * (bitDepth / 8)
        raf.seek(0)
        raf.writeASCII("RIFF")
        raf.writeLeInt((36 + dataBytes).toInt())
        raf.writeASCII("WAVE")
        raf.writeASCII("fmt ")
        raf.writeLeInt(16)
        raf.writeLeShort(1)
        raf.writeLeShort(channels)
        raf.writeLeInt(sampleRate)
        raf.writeLeInt(byteRate)
        raf.writeLeShort(blockAlign)
        raf.writeLeShort(bitDepth)
        raf.writeASCII("data")
        raf.writeLeInt(dataBytes.toInt())
    }
}

private fun RandomAccessFile.writeASCII(value: String) {
    write(value.toByteArray(Charsets.US_ASCII))
}

private fun RandomAccessFile.writeLeInt(value: Int) {
    write(value and 0xFF)
    write((value shr 8) and 0xFF)
    write((value shr 16) and 0xFF)
    write((value shr 24) and 0xFF)
}

private fun RandomAccessFile.writeLeShort(value: Int) {
    write(value and 0xFF)
    write((value shr 8) and 0xFF)
}
