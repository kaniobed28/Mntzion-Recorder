package com.mntzion.recorder.audio

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.concurrent.thread
import kotlin.math.abs

/**
 * Listens to one audio source on its own thread for as long as it is started, so the level meter is
 * live before recording. While a [WavTrack] is attached, the audio is also written to it.
 *
 * Follows the Windows default device: plugging in headphones mid-recording carries on from them.
 */
class AudioSource(private val kind: AudioKind) {
    @Volatile private var running = false
    @Volatile private var track: WavTrack? = null
    private var worker: Thread? = null

    @Volatile var peak = 0f
        private set
    @Volatile var error: String? = null
        private set
    @Volatile var deviceName = ""
        private set

    @Synchronized
    fun start() {
        if (running) return
        running = true
        worker = thread(name = "audio-$kind", isDaemon = true, priority = Thread.MAX_PRIORITY) { run() }
    }

    @Synchronized
    fun stop() {
        running = false
        worker?.join(2000)
        worker = null
        peak = 0f
        error = null
    }

    fun attach(newTrack: WavTrack) {
        track = newTrack
    }

    fun detach() {
        track = null
    }

    private fun run() = withCom {
        var stream: WasapiStream? = null
        var nextDeviceCheck = 0L
        var nextOpen = System.nanoTime()
        var lastSound = nextOpen
        while (running) {
            val now = System.nanoTime()
            try {
                if (stream == null && now - nextOpen >= 0) {
                    stream = WasapiStream.open(kind)
                    deviceName = stream.deviceName
                    error = null
                    nextDeviceCheck = now + SECOND
                }
                val open = stream
                val packets = open?.drain { pcm, frames ->
                    peak = maxOf(peakOf(pcm), peak * 0.85f)
                    lastSound = System.nanoTime()
                    track?.write(pcm, frames, lastSound)
                } ?: 0
                if (packets == 0) {
                    track?.idle(System.nanoTime())
                    if (now - lastSound > SECOND / 8) peak *= 0.8f
                }
                if (open != null && now - nextDeviceCheck >= 0) {
                    nextDeviceCheck = now + SECOND
                    if (WasapiStream.defaultDeviceId(kind) != open.deviceId) {
                        open.close()
                        stream = null
                    }
                }
            } catch (e: Exception) {
                error = e.message ?: "Audio capture failed"
                peak = 0f
                runCatching { stream?.close() }
                stream = null
                nextOpen = now + SECOND
                track?.idle(System.nanoTime())
            }
            Thread.sleep(8)
        }
        runCatching { stream?.close() }
        Unit
    }

    private fun peakOf(pcm: ByteArray): Float {
        val samples = ByteBuffer.wrap(pcm).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        var max = 0
        while (samples.hasRemaining()) max = maxOf(max, abs(samples.get().toInt()))
        return (max / 32768f).coerceAtMost(1f)
    }

    private companion object {
        const val SECOND = 1_000_000_000L
    }
}
