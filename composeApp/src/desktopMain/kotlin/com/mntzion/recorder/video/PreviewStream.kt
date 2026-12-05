package com.mntzion.recorder.video

import androidx.compose.ui.graphics.ImageBitmap
import java.io.DataInputStream
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

private const val WIDTH = 480

/** Live pictures from a camera, so it can be framed before recording. */
class PreviewStream {
    private val _frame = MutableStateFlow<ImageBitmap?>(null)
    val frame: StateFlow<ImageBitmap?> = _frame.asStateFlow()

    private class Run(val camera: String) {
        @Volatile var stopped = false
        @Volatile var failure: String? = null
        var process: Process? = null
        lateinit var worker: Thread
    }

    private var current: Run? = null
    private val killOnExit = Thread { current?.process?.destroyForcibly() }

    init {
        Runtime.getRuntime().addShutdownHook(killOnExit)
    }

    val error: String? get() = current?.failure

    /**
     * Shows [camera], or nothing if null. When this returns after a change, the previous camera has
     * been released. A camera that failed is left alone until [retry] or another camera is asked for.
     */
    @Synchronized
    fun show(ffmpeg: Ffmpeg?, camera: String?) {
        if (current?.camera == camera) return
        stop()
        if (ffmpeg != null && camera != null) {
            val run = Run(camera)
            current = run
            run.worker = thread(name = "camera-preview", isDaemon = true) { read(ffmpeg, run) }
        }
    }

    @Synchronized
    fun retry() {
        if (current?.failure != null) stop()
    }

    private fun stop() {
        val run = current ?: return
        current = null
        run.stopped = true
        synchronized(run) { run.process }?.let {
            it.destroyForcibly()
            it.waitFor(5, TimeUnit.SECONDS)
        }
        run.worker.join(5000)
        _frame.value = null
    }

    private fun read(ffmpeg: Ffmpeg, run: Run) {
        val best = runCatching { Probe.cameraFormat(ffmpeg, run.camera) }.getOrNull()
        // Some drivers advertise formats they then refuse: the camera's default is tried as well.
        val shown = listOf(best, null).distinct().any { !run.stopped && stream(ffmpeg, run, it) }
        // Reaching this point without being asked to stop means the camera gave up.
        if (!run.stopped) {
            run.failure = if (shown) "The camera stopped sending a picture." else
                "The camera could not be opened. Another program may be using it."
            _frame.value = null
        }
    }

    /** Publishes frames until the camera stops delivering them. Returns false if none ever arrived. */
    private fun stream(ffmpeg: Ffmpeg, run: Run, format: CameraFormat?): Boolean {
        var shown = false
        runCatching {
            val height = format?.let { WIDTH * it.height / it.width / 2 * 2 } ?: 270
            val args = listOf(ffmpeg.executable.absolutePath, "-hide_banner", "-loglevel", "error") +
                Commands.cameraInput(run.camera, format) +
                listOf("-vf", "fps=15,scale=$WIDTH:$height:force_original_aspect_ratio=increase,crop=$WIDTH:$height") +
                listOf("-f", "rawvideo", "-pix_fmt", "bgra", "pipe:1")
            val process = synchronized(run) {
                if (run.stopped) return false
                ProcessBuilder(args).start().also { run.process = it }
            }
            thread(isDaemon = true) { process.errorStream.bufferedReader().forEachLine { } }
            val pixels = ByteArray(WIDTH * height * 4)
            val input = DataInputStream(process.inputStream.buffered(pixels.size))
            while (!run.stopped) {
                input.readFully(pixels)
                if (!run.stopped) {
                    _frame.value = bgraImage(pixels, WIDTH, height)
                    shown = true
                }
            }
        }
        return shown
    }
}
