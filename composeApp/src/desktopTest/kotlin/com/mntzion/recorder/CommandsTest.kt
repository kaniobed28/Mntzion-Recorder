package com.mntzion.recorder

import com.mntzion.recorder.audio.SAMPLE_RATE
import com.mntzion.recorder.audio.WavTrack
import com.mntzion.recorder.core.CaptureMode
import com.mntzion.recorder.video.AudioInput
import com.mntzion.recorder.video.CameraFormat
import com.mntzion.recorder.video.Commands
import com.mntzion.recorder.win.SettingsStore
import java.io.File
import javax.sound.sampled.AudioSystem
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CommandsTest {
    @Test
    fun camerasAreReadFromTheDeviceListing() {
        val listing = """
            [in#0 @ 000] "Integrated Camera" (video)
            [in#0 @ 000]   Alternative name "@device_pnp_x"
            [in#0 @ 000] "Réseau de microphones (Realtek)" (audio)
            [dshow @ 000] "OBS Virtual Camera" (video)
        """.trimIndent()
        assertEquals(listOf("Integrated Camera", "OBS Virtual Camera"), Commands.parseCameras(listing))
    }

    @Test
    fun startTimeIsReadFromTheRequestedInput() {
        val reader = Commands.InputStartReader(1)
        val lines = listOf(
            "[info] Input #0, dshow, from 'video=Cam':",
            "[info]   Duration: N/A, start: 1700000000.000001, bitrate: N/A",
            "[info] Input #1, lavfi, from 'ddagrab':",
            "[info]   Duration: N/A, start: 1700000001.250000, bitrate: N/A",
        )
        assertEquals(listOf(1_700_000_001_250_000L), lines.mapNotNull(reader::read))
    }

    @Test
    fun theSharpestSmoothCameraFormatIsChosen() {
        val options = """
            pixel_format=yuyv422  min s=640x480 fps=15 max s=640x480 fps=30
            pixel_format=yuyv422  min s=1280x720 fps=10 max s=1280x720 fps=10
            vcodec=mjpeg  min s=640x480 fps=15 max s=640x480 fps=30
            vcodec=mjpeg  min s=1280x720 fps=15 max s=1280x720 fps=30
        """.trimIndent()
        assertEquals(CameraFormat(1280, 720, 30, true), Commands.bestCameraFormat(options))
        assertEquals(null, Commands.bestCameraFormat("nothing useful"))
        assertEquals(null, Commands.bestCameraFormat("pixel_format=nv12  min s=1920x1080 fps=60.0002 max s=1920x1080 fps=60.0002"))
    }

    @Test
    fun bothSoundSourcesAreMixed() {
        val args = Commands.mux(
            File("v.mkv"),
            listOf(AudioInput(File("s.wav"), 0.5, 1f), AudioInput(File("m.wav"), 0.5, 1.5f, voice = true)),
            10.0,
            File("o.mkv"),
        )
        val graph = args[args.indexOf("-filter_complex") + 1]
        assertTrue("amix=inputs=2:normalize=0" in graph)
        assertTrue("volume=1.500" in graph)
        assertEquals(2, args.count { it == "-ss" })
    }

    @Test
    fun wavTrackIsAsLongAsTheTimeItCovered() {
        val file = File.createTempFile("track", ".wav").apply { deleteOnExit() }
        val track = WavTrack(file, startNanos = 0)
        track.write(ByteArray(480 * 4), 480, 10_000_000)
        track.close(2_000_000_000)
        AudioSystem.getAudioInputStream(file).use { assertEquals(2L * SAMPLE_RATE, it.frameLength) }
    }

    @Test
    fun settingsSurviveARestart() {
        val file = File.createTempFile("settings", ".properties").apply { deleteOnExit() }
        val store = SettingsStore(file)
        val changed = store.load().copy(mode = CaptureMode.ScreenWithCamera, microphone = false, systemVolume = 1.5f, outputDir = "D:\\Vidéos")
        store.save(changed)
        assertEquals(changed, store.load())
    }
}
