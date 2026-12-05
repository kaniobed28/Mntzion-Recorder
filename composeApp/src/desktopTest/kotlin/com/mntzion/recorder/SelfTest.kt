package com.mntzion.recorder

import com.mntzion.recorder.audio.AudioKind
import com.mntzion.recorder.audio.AudioSource
import com.mntzion.recorder.core.CaptureMode
import com.mntzion.recorder.core.RecorderSettings
import com.mntzion.recorder.video.Ffmpeg
import com.mntzion.recorder.video.Probe
import com.mntzion.recorder.video.Session
import java.awt.Color
import java.io.File
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioSystem
import javax.swing.JFrame
import javax.swing.SwingUtilities
import kotlin.math.PI
import kotlin.math.sin
import kotlin.system.exitProcess

/**
 * End-to-end check on real hardware: records the screen while a window flashes white and a quiet
 * tone plays at the same moment, twice, with a pause in between. Arguments: output folder, then
 * optionally a capture mode name, the start of a camera name, and "mic" to mix in the microphone.
 */
fun main(args: Array<String>) {
    val outputDir = File(args.getOrElse(0) { "build/selftest" }).absoluteFile.apply { mkdirs() }
    val mode = CaptureMode.valueOf(args.getOrElse(1) { "Screen" })
    val ffmpeg = Ffmpeg.locate() ?: error("ffmpeg not found")
    val engine = Probe.engine(ffmpeg) ?: error("no working capture engine")
    val cameras = Probe.cameras(ffmpeg)
    println("Engine: ${engine.label}")
    println("Cameras: $cameras")

    val system = AudioSource(AudioKind.System).apply { start() }
    val mic = AudioSource(AudioKind.Microphone).apply { start() }
    Thread.sleep(1500)
    println("Output device: ${system.deviceName}  error=${system.error}")
    println("Microphone: ${mic.deviceName}  error=${mic.error}  peak=${mic.peak}")

    // The microphone is left out of the file so the check measures computer sound alone.
    val settings = RecorderSettings(mode = mode, camera = args.getOrNull(2)?.let { want -> cameras.first { it.startsWith(want) } } ?: cameras.firstOrNull(), microphone = args.getOrNull(3) == "mic", outputDir = outputDir.path)
    val session = Session(ffmpeg, engine, settings, system, mic.takeIf { settings.microphone })

    fun flashAndBeep() {
        lateinit var frame: JFrame
        SwingUtilities.invokeAndWait {
            frame = JFrame().apply {
                isUndecorated = true
                isAlwaysOnTop = true
                contentPane.background = Color.BLACK
                setSize(900, 600)
                setLocationRelativeTo(null)
                isVisible = true
            }
        }
        val format = AudioFormat(48000f, 16, 1, true, false)
        val line = AudioSystem.getSourceDataLine(format).apply { open(format, 9600); start() }
        val tone = ByteArray(24000 * 2)
        for (i in 0 until tone.size / 2) {
            val v = (sin(2 * PI * 880 * i / 48000) * 3000).toInt()
            tone[i * 2] = v.toByte()
            tone[i * 2 + 1] = (v shr 8).toByte()
        }
        Thread.sleep(1000)
        SwingUtilities.invokeLater { frame.contentPane.background = Color.WHITE }
        line.write(tone, 0, tone.size)
        line.drain()
        SwingUtilities.invokeLater { frame.contentPane.background = Color.BLACK }
        Thread.sleep(800)
        line.close()
        SwingUtilities.invokeAndWait { frame.dispose() }
    }

    session.startSegment()
    flashAndBeep()
    Thread.sleep(1500)
    session.endSegment()
    println("Paused at ${session.elapsedMs} ms")
    Thread.sleep(1500)
    session.startSegment()
    Thread.sleep(2000)
    flashAndBeep()
    Thread.sleep(1000)
    session.endSegment()
    val expected = session.elapsedMs
    val output = session.finish()
    system.stop()
    mic.stop()
    println("Saved: ${output.absolutePath}")
    println("Expected length: $expected ms, size ${output.length()} bytes, parts folder left: ${session.workDir.exists()}")
    exitProcess(0)
}
