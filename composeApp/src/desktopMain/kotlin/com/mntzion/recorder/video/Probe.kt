package com.mntzion.recorder.video

import com.mntzion.recorder.core.Quality

data class Engine(val grabber: Grabber, val encoder: Encoder) {
    val label get() = "${grabber.label}, ${encoder.label}"
}

/** Finds what actually works on this machine; being listed by ffmpeg does not mean a driver supports it. */
object Probe {
    fun engine(ffmpeg: Ffmpeg): Engine? {
        val encoder = Encoder.entries.firstOrNull { works(ffmpeg, it) } ?: return null
        val grabber = Grabber.entries.firstOrNull { grabs(ffmpeg, it, encoder) } ?: return null
        return Engine(grabber, encoder)
    }

    private fun works(ffmpeg: Ffmpeg, encoder: Encoder) = ffmpeg.run(
        listOf("-loglevel", "error", "-f", "lavfi", "-i", "color=size=1280x720:rate=30", "-frames:v", "10") +
            listOf("-pix_fmt", "nv12") + encoder.args(Quality.High) + listOf("-f", "null", "-"),
        timeoutSeconds = 20,
    ).exitCode == 0

    private fun grabs(ffmpeg: Ffmpeg, grabber: Grabber, encoder: Encoder) = ffmpeg.run(
        listOf("-loglevel", "error") + Commands.screenInput(grabber, ScreenSource.Display(0, 0, 0), 30) +
            listOf("-frames:v", "5", "-vf", "scale=trunc(iw/2)*2:trunc(ih/2)*2,format=nv12") +
            encoder.args(Quality.High) + listOf("-f", "null", "-"),
        timeoutSeconds = 20,
    ).exitCode == 0

    fun cameraFormat(ffmpeg: Ffmpeg, camera: String): CameraFormat? = Commands.bestCameraFormat(
        ffmpeg.run(listOf("-list_options", "true", "-f", "dshow", "-i", "video=$camera"), timeoutSeconds = 20).output,
    )

    fun cameras(ffmpeg: Ffmpeg): List<String> = Commands.parseCameras(
        ffmpeg.run(listOf("-list_devices", "true", "-f", "dshow", "-i", "dummy"), timeoutSeconds = 20).output,
    )
}
