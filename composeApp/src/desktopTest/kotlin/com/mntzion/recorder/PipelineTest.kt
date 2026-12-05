package com.mntzion.recorder

import com.mntzion.recorder.core.CameraShape
import com.mntzion.recorder.core.CameraSize
import com.mntzion.recorder.core.CaptureMode
import com.mntzion.recorder.core.RecorderSettings
import com.mntzion.recorder.core.Region
import com.mntzion.recorder.core.VerticalFraming
import com.mntzion.recorder.video.AudioInput
import com.mntzion.recorder.video.Commands
import com.mntzion.recorder.video.Encoder
import com.mntzion.recorder.video.Ffmpeg
import com.mntzion.recorder.video.Grabber
import com.mntzion.recorder.video.Mixing
import com.mntzion.recorder.video.ScreenSource
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import kotlin.math.abs
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Runs the sound processing and the exports through the real ffmpeg, on made-up input. */
class PipelineTest {
    private val ffmpeg = File("resources/windows-x64/ffmpeg.exe").takeIf { it.isFile }?.let(::Ffmpeg) ?: Ffmpeg.locate()
    private val dir = Files.createTempDirectory("mntzion-test").toFile()

    @AfterTest
    fun cleanUp() {
        dir.deleteRecursively()
    }

    private fun Ffmpeg.must(vararg args: String) = must(args.toList())

    private fun Ffmpeg.must(args: List<String>): String {
        val result = run(args, 120)
        assertEquals(0, result.exitCode, result.output)
        return result.output
    }

    private fun Ffmpeg.describe(file: File) = run(listOf("-i", file.absolutePath), 30).output

    /** The first channel of one sound track, as samples at 48 kHz. */
    private fun Ffmpeg.samples(file: File, track: Int): ShortArray {
        val raw = File(dir, "samples-$track.raw")
        must("-y", "-loglevel", "error", "-i", file.absolutePath, "-map", "0:a:$track", "-af", "pan=mono|c0=c0", "-ar", "48000", "-f", "s16le", raw.absolutePath)
        val buffer = ByteBuffer.wrap(raw.readBytes()).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        return ShortArray(buffer.remaining()).also { buffer.get(it) }
    }

    private fun ShortArray.loudest(fromSeconds: Double, toSeconds: Double) =
        (((fromSeconds * 48000).toInt()) until ((toSeconds * 48000).toInt())).maxOf { abs(this[it].toInt()) }

    private fun ShortArray.firstAbove(level: Int) = indexOfFirst { abs(it.toInt()) > level } / 48000.0

    /** A steady computer tone, and a voice that speaks from second 2 to second 3 over faint hiss. */
    private fun record(tool: Ffmpeg, mixing: Mixing): File {
        val video = File(dir, "video.mkv")
        val system = File(dir, "system.wav")
        val mic = File(dir, "mic.wav")
        tool.must("-y", "-loglevel", "error", "-f", "lavfi", "-i", "testsrc2=size=1280x720:rate=30:duration=5", "-pix_fmt", "yuv420p", "-c:v", "libx264", "-preset", "ultrafast", video.absolutePath)
        tool.must("-y", "-loglevel", "error", "-f", "lavfi", "-i", "aevalsrc=0.1*sin(2*PI*300*t):s=48000:d=5", "-ac", "2", system.absolutePath)
        tool.must("-y", "-loglevel", "error", "-f", "lavfi", "-i", "aevalsrc='if(between(t,2,3),0.4*sin(2*PI*900*t),0)+0.004*(random(0)-0.5)':s=48000:d=5", "-ac", "2", mic.absolutePath)
        val part = File(dir, "part.mkv")
        tool.must(Commands.mux(video, listOf(AudioInput(system, 0.0, 1f), AudioInput(mic, 0.0, 1f, voice = true)), 5.0, part, mixing))
        val list = File(dir, "parts.txt").apply { writeText("file 'part.mkv'\n") }
        val output = File(dir, "out.mp4")
        output.delete()
        tool.must(Commands.concat(list, Commands.trackCount(2, mixing), output))
        return output
    }

    @Test
    fun separateTracksHoldTheMixTheComputerAndTheVoiceInSync() {
        val tool = ffmpeg ?: return
        val file = record(tool, Mixing(noiseRemoval = true, duckComputerSound = true, separateTracks = true))
        assertEquals(3, Regex("Audio: aac").findAll(tool.describe(file)).count())

        val computer = tool.samples(file, 1)
        val voice = tool.samples(file, 2)
        // The computer track on its own is not lowered while the voice speaks.
        assertTrue(abs(computer.loudest(2.2, 2.8) - computer.loudest(0.5, 1.5)) < 300)
        // Noise removal must not move the voice in time.
        assertTrue(abs(voice.firstAbove(4000) - 2.0) < 0.012, "voice starts at ${voice.firstAbove(4000)}")
        assertTrue(voice.loudest(0.5, 1.5) < 120, "hiss left: ${voice.loudest(0.5, 1.5)}")
    }

    @Test
    fun computerSoundIsLoweredOnlyWhileTheVoiceSpeaks() {
        val tool = ffmpeg ?: return
        // The voice is turned off in the mix, which leaves the lowered computer sound alone to measure.
        val ducked = record(tool, Mixing(duckComputerSound = true)).let { tool.samples(it, 0) }
        val plain = record(tool, Mixing()).let { tool.samples(it, 0) }
        val quietPart = ducked.loudest(0.5, 1.5)
        assertTrue(abs(quietPart - plain.loudest(0.5, 1.5)) < 300)
        // During speech the mix is voice plus a much quieter tone, so it peaks well below the plain mix.
        assertTrue(ducked.loudest(2.5, 2.9) < plain.loudest(2.5, 2.9) - 700)
        assertTrue(abs(ducked.loudest(4.5, 4.9) - quietPart) < 500, "computer sound did not come back")
    }

    @Test
    fun aRecordingCanBeTrimmedAndTurnedUpright() {
        val tool = ffmpeg ?: return
        val file = record(tool, Mixing(separateTracks = true))

        val trimmed = File(dir, "trimmed.mp4")
        tool.must(Commands.trim(file, 1.0, 2.5, Encoder.Software, trimmed))
        val length = Commands.parseDuration(tool.describe(trimmed))!!
        assertTrue(abs(length - 2500) < 80, "trimmed length $length")
        assertEquals(3, Regex("Audio: aac").findAll(tool.describe(trimmed)).count())

        for (framing in VerticalFraming.entries) {
            val tall = File(dir, "${framing.name}.mp4")
            tool.must(Commands.vertical(file, 0.0, 1.0, framing, 1f, Encoder.Software, tall))
            assertTrue("1080x1920" in tool.describe(tall), tool.describe(tall))
        }
    }

    @Test
    fun areasAndCameraShapesReachTheCaptureCommand() {
        val source = ScreenSource.Display(0, 800, 600, Region(10, 20, 800, 600))
        val settings = RecorderSettings(mode = CaptureMode.ScreenWithCamera, camera = "Cam", cameraShape = CameraShape.Circle, cameraSize = CameraSize.Large)
        val args = Commands.capture(settings, Grabber.DesktopDuplication, Encoder.Software, File("o.mkv"), source, circleMask = File("m.png"))
        assertTrue(args.any { "offset_x=10:offset_y=20:video_size=800x600" in it })
        assertTrue("alphamerge" in args[args.indexOf("-filter_complex") + 1])
        val window = Commands.screenInput(Grabber.DesktopDuplication, ScreenSource.Window(1234, 800, 600), 30)
        assertTrue(window.last().startsWith("gfxcapture=hwnd=1234:"))
        // A camera picture never grows wider than what it sits on.
        assertTrue(Commands.cameraWidth(settings, ScreenSource.Display(0, 200, 1000)) <= 200)
    }

    @Test
    fun renamingKeepsFilesSafe() {
        val first = File(dir, "a.mp4").apply { writeText("a") }
        File(dir, "taken.mp4").writeText("b")
        assertTrue(RecordingFiles.rename(first, "taken").isFailure)
        assertTrue(RecordingFiles.rename(first, "  ??? ").isFailure)
        assertEquals("my talk 1 2.mp4", RecordingFiles.rename(first, "my talk 1/2.mp4").getOrThrow().name)
        assertNull(RecordingFiles.cleanName("..."))
        assertEquals("taken 2.mp4", RecordingFiles.freeName(dir, "taken").name)
    }
}
