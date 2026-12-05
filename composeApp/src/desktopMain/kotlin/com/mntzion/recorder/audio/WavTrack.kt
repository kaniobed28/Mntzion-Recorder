package com.mntzion.recorder.audio

import com.mntzion.recorder.core.TimelineAligner
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** A WAV file whose sample positions correspond to time elapsed since [startNanos]. */
class WavTrack(val file: File, val startNanos: Long) {
    private val aligner = TimelineAligner(SAMPLE_RATE, startNanos)
    private val out = BufferedOutputStream(FileOutputStream(file), 1 shl 16).apply { write(header(0)) }
    private val silence = ByteArray(SAMPLE_RATE / 10 * BYTES_PER_FRAME)
    private var dataBytes = 0L
    private var closed = false

    @Synchronized
    fun write(pcm: ByteArray, frames: Int, endNanos: Long) {
        if (closed) return
        val plan = aligner.onPacket(endNanos, frames)
        writeSilence(plan.silence)
        if (plan.take > 0) append(pcm, plan.skip * BYTES_PER_FRAME, plan.take * BYTES_PER_FRAME)
    }

    @Synchronized
    fun idle(nowNanos: Long) {
        if (!closed) writeSilence(aligner.onIdle(nowNanos))
    }

    @Synchronized
    fun close(nowNanos: Long) {
        if (closed) return
        writeSilence(aligner.onClose(nowNanos))
        closed = true
        out.close()
        RandomAccessFile(file, "rw").use { it.write(header(dataBytes)) }
    }

    private fun writeSilence(frames: Long) {
        var left = frames * BYTES_PER_FRAME
        while (left > 0) {
            val n = minOf(left, silence.size.toLong()).toInt()
            append(silence, 0, n)
            left -= n
        }
    }

    private fun append(bytes: ByteArray, offset: Int, length: Int) {
        out.write(bytes, offset, length)
        dataBytes += length
    }

    private fun header(length: Long): ByteArray {
        val size = length.coerceAtMost(0xFFFF_FFFFL - 36)
        return ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray()).putInt((size + 36).toInt()).put("WAVE".toByteArray())
            put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(CHANNELS.toShort())
            putInt(SAMPLE_RATE).putInt(SAMPLE_RATE * BYTES_PER_FRAME)
            putShort(BYTES_PER_FRAME.toShort()).putShort(16)
            put("data".toByteArray()).putInt(size.toInt())
        }.array()
    }
}
