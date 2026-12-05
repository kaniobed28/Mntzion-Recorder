package com.mntzion.recorder.video

import java.time.Instant
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** A running ffmpeg picture capture. */
class VideoCapture(ffmpeg: Ffmpeg, args: List<String>, leadInput: Int) {
    private val process = ProcessBuilder(listOf(ffmpeg.executable.absolutePath, "-hide_banner") + args).start()
    private val errors = ArrayDeque<String>()
    private val firstFrame = CountDownLatch(1)
    private val killOnExit = Thread { process.destroyForcibly() }

    /** System.nanoTime() at which the first frame of the file was captured; valid after [awaitFirstFrame]. */
    @Volatile var startNanos = 0L
        private set
    @Volatile var durationNanos = 0L
        private set
    @Volatile private var started = false
    @Volatile private var startKnown = false
    private val startReader = Commands.InputStartReader(leadInput)

    private val progressReader: Thread
    private val errorReader: Thread

    init {
        Runtime.getRuntime().addShutdownHook(killOnExit)
        errorReader = thread(isDaemon = true) {
            process.errorStream.bufferedReader().forEachLine { line ->
                if (!startKnown) startReader.read(line)?.let(::onStartTime)
                synchronized(errors) {
                    errors.addLast(line)
                    if (errors.size > 30) errors.removeFirst()
                }
            }
        }
        progressReader = thread(isDaemon = true) { readProgress() }
    }

    private fun onStartTime(epochMicros: Long) {
        val now = Instant.now()
        val ageMicros = now.epochSecond * 1_000_000 + now.nano / 1000 - epochMicros
        startNanos = System.nanoTime() - ageMicros * 1000
        startKnown = true
    }

    private fun readProgress() {
        var frame = 0L
        var timeUs = 0L
        process.inputStream.bufferedReader().forEachLine { line ->
            val value = line.substringAfter('=', "").trim()
            when (line.substringBefore('=')) {
                "frame" -> frame = value.toLongOrNull() ?: frame
                "out_time_us" -> timeUs = value.toLongOrNull() ?: timeUs
                "progress" -> if (frame > 0 && timeUs > 0) {
                    durationNanos = timeUs * 1000
                    started = true
                    firstFrame.countDown()
                }
            }
        }
        firstFrame.countDown()
    }

    val isAlive get() = process.isAlive

    fun awaitFirstFrame(timeoutSeconds: Long): Boolean =
        firstFrame.await(timeoutSeconds, TimeUnit.SECONDS) && started && startKnown

    /** Asks ffmpeg to finish the file properly, forcing it only if it hangs. */
    fun stop() {
        runCatching {
            process.outputStream.write("q\n".toByteArray())
            process.outputStream.flush()
            process.outputStream.close()
        }
        if (!process.waitFor(20, TimeUnit.SECONDS)) {
            process.destroyForcibly()
            process.waitFor(5, TimeUnit.SECONDS)
        }
        progressReader.join(2000)
        errorReader.join(2000)
        runCatching { Runtime.getRuntime().removeShutdownHook(killOnExit) }
    }

    fun errorSummary(): String = synchronized(errors) {
        val serious = errors.filter { "[error]" in it || "[fatal]" in it || "[panic]" in it }
        serious.ifEmpty { errors }.takeLast(4).joinToString("\n").ifBlank { "ffmpeg stopped without an explanation" }
    }
}
