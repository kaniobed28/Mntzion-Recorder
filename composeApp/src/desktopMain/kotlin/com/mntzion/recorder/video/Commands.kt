package com.mntzion.recorder.video

import com.mntzion.recorder.core.CaptureMode
import com.mntzion.recorder.core.Corner
import com.mntzion.recorder.core.Quality
import com.mntzion.recorder.core.RecorderSettings
import java.io.File
import java.util.Locale

enum class Grabber(val label: String) {
    DesktopDuplication("Desktop Duplication"),
    Gdi("GDI"),
}

/** In order of preference. Hardware encoders leave the processor free for whatever is being recorded. */
enum class Encoder(val codec: String, val label: String) {
    Nvenc("h264_nvenc", "NVIDIA NVENC"),
    QuickSync("h264_qsv", "Intel Quick Sync"),
    Amf("h264_amf", "AMD AMF"),
    Software("libx264", "software x264"),
    ;

    fun args(quality: Quality): List<String> {
        val q = quality.constantQuality.toString()
        val specific = when (this) {
            Nvenc -> listOf("-preset", "p4", "-rc", "vbr", "-cq", q, "-b:v", "0", "-bf", "0", "-delay", "0")
            QuickSync -> listOf("-preset", "faster", "-global_quality", q, "-bf", "0", "-async_depth", "1")
            Amf -> listOf("-quality", "balanced", "-rc", "cqp", "-qp_i", q, "-qp_p", q, "-bf", "0")
            Software -> listOf("-preset", "veryfast", "-tune", "zerolatency", "-crf", q)
        }
        return listOf("-c:v", codec) + specific + listOf("-g", (quality.fps * 2).toString())
    }
}

/** A picture size and rate a camera offers. [compressed] means it sends MJPEG. */
data class CameraFormat(val width: Int, val height: Int, val fps: Int, val compressed: Boolean)

data class AudioInput(val file: File, val offsetSeconds: Double, val volume: Float)

object Commands {
    private fun seconds(value: Double) = String.format(Locale.ROOT, "%.3f", value)

    fun screenInput(grabber: Grabber, display: Int, fps: Int): List<String> = when (grabber) {
        Grabber.DesktopDuplication -> listOf(
            "-thread_queue_size", "64", "-f", "lavfi",
            "-i", "ddagrab=output_idx=$display:framerate=$fps:draw_mouse=1,hwdownload,format=bgra",
        )
        Grabber.Gdi -> listOf(
            "-thread_queue_size", "64", "-f", "gdigrab", "-framerate", "$fps", "-draw_mouse", "1", "-i", "desktop",
        )
    }

    private fun cameraInput(camera: String, format: CameraFormat?): List<String> {
        val chosen = format?.let {
            listOf("-video_size", "${it.width}x${it.height}", "-framerate", "${it.fps}") +
                (if (it.compressed) listOf("-vcodec", "mjpeg") else emptyList())
        }.orEmpty()
        return listOf("-thread_queue_size", "512", "-f", "dshow", "-rtbufsize", "256M") + chosen + listOf("-i", "video=$camera")
    }

    /**
     * Picks the sharpest format that still moves smoothly. Left alone, ffmpeg takes the camera's first
     * format, which on many webcams is 640x480.
     */
    fun bestCameraFormat(options: String): CameraFormat? {
        val line = Regex("""(vcodec=mjpeg|pixel_format=\S+)\s+min s=\S+ fps=\S+ max s=(\d+)x(\d+) fps=([\d.]+)""")
        return line.findAll(options)
            .map { m ->
                val (kind, width, height, fps) = m.destructured
                CameraFormat(width.toInt(), height.toInt(), minOf(fps.toDouble().toInt(), 30), "mjpeg" in kind)
            }
            .filter { it.fps >= 24 && it.width <= 1920 }
            .maxWithOrNull(compareBy<CameraFormat> { it.width * it.height }.thenBy { it.fps }.thenBy { it.compressed })
    }

    private fun overlayPosition(corner: Corner) = when (corner) {
        Corner.BottomRight -> "main_w-overlay_w-24:main_h-overlay_h-64"
        Corner.BottomLeft -> "24:main_h-overlay_h-64"
        Corner.TopRight -> "main_w-overlay_w-24:24"
        Corner.TopLeft -> "24:24"
    }

    /** Stamps every frame of an input with the system clock, so inputs and sound share one timeline. */
    private val onSystemClock = listOf("-use_wallclock_as_timestamps", "1")

    /** Which input of [capture] decides when the video starts: the screen whenever it is being recorded. */
    fun leadInput(mode: CaptureMode) = if (mode == CaptureMode.ScreenWithCamera) 1 else 0

    /** Captures picture only into [output]; sound is recorded separately and joined afterwards. */
    fun capture(
        settings: RecorderSettings,
        grabber: Grabber,
        encoder: Encoder,
        output: File,
        cameraFormat: CameraFormat? = null,
    ): List<String> {
        val fps = settings.quality.fps
        val finish = "setpts=PTS-STARTPTS,scale=trunc(iw/2)*2:trunc(ih/2)*2,format=nv12[v]"
        fun screen() = onSystemClock + screenInput(grabber, settings.display, fps)
        fun camera() = onSystemClock + cameraInput(requireNotNull(settings.camera), cameraFormat)
        val inputs: List<String>
        val filter: String
        when (settings.mode) {
            CaptureMode.Screen -> {
                inputs = screen()
                filter = "[0:v]$finish"
            }
            CaptureMode.Camera -> {
                inputs = camera()
                filter = "[0:v]fps=$fps,$finish"
            }
            CaptureMode.ScreenWithCamera -> {
                // The camera is slow to open, so it goes first and the screen starts once it is ready.
                inputs = camera() + screen()
                filter = "[0:v]scale=420:-2[cam];" +
                    "[1:v][cam]overlay=${overlayPosition(settings.cameraCorner)}:eof_action=repeat,$finish"
            }
        }
        // -copyts keeps the clock times, so the overlay lines the camera up with the screen.
        // The info log level is needed for the input start time that [VideoCapture] reads.
        return listOf("-y", "-loglevel", "level+info", "-nostats", "-progress", "pipe:1", "-stats_period", "0.1", "-copyts") +
            inputs +
            listOf("-filter_complex", filter, "-map", "[v]", "-fps_mode", "cfr", "-r", "$fps") +
            encoder.args(settings.quality) +
            listOf("-an", "-f", "matroska", output.absolutePath)
    }

    /** Reads the "Input #0 ... start: 1700000000.123456" line ffmpeg prints, in microseconds since 1970. */
    class InputStartReader(private val input: Int) {
        private var current = -1
        private val header = Regex("""Input #(\d+),""")
        private val start = Regex("""Duration: .*?start: (\d+)\.(\d{6})""")

        fun read(line: String): Long? {
            header.find(line)?.let { current = it.groupValues[1].toInt() }
            if (current != input) return null
            val match = start.find(line) ?: return null
            return match.groupValues[1].toLong() * 1_000_000 + match.groupValues[2].toLong()
        }
    }

    /** Joins one stretch of video with the sound captured alongside it, keeping audio uncompressed. */
    fun mux(video: File, audio: List<AudioInput>, durationSeconds: Double, output: File): List<String> {
        val args = mutableListOf("-y", "-loglevel", "warning", "-i", video.absolutePath)
        for (input in audio) {
            if (input.offsetSeconds > 0) args += listOf("-ss", seconds(input.offsetSeconds))
            args += listOf("-i", input.file.absolutePath)
        }
        if (audio.isNotEmpty()) {
            val chains = audio.mapIndexed { i, input -> "[${i + 1}:a]volume=${seconds(input.volume.toDouble())}[a$i]" }
            val labels = audio.indices.joinToString("") { "[a$it]" }
            val mix = if (audio.size > 1) "amix=inputs=${audio.size}:normalize=0:duration=longest," else ""
            val graph = chains.joinToString(";") + ";" + labels + mix + "alimiter=limit=0.97:level=false,apad[a]"
            args += listOf("-filter_complex", graph, "-map", "0:v", "-map", "[a]", "-c:a", "pcm_s16le")
        } else {
            args += listOf("-map", "0:v")
        }
        args += listOf("-c:v", "copy", "-t", seconds(durationSeconds), output.absolutePath)
        return args
    }

    /** Joins the stretches between pauses into the finished MP4. */
    fun concat(listFile: File, hasAudio: Boolean, output: File): List<String> =
        listOf("-y", "-loglevel", "warning", "-f", "concat", "-safe", "0", "-i", listFile.absolutePath, "-c:v", "copy") +
            (if (hasAudio) listOf("-c:a", "aac", "-b:a", "192k") else listOf("-an")) +
            listOf("-movflags", "+faststart", output.absolutePath)

    fun parseCameras(listing: String): List<String> {
        val line = Regex("""\[[^\]]*]\s+"(.+)"\s+\(video\)""")
        return listing.lineSequence().mapNotNull { line.find(it)?.groupValues?.get(1) }.distinct().toList()
    }
}
