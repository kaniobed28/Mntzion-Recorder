package com.mntzion.recorder.video

import com.mntzion.recorder.core.CameraShape
import com.mntzion.recorder.core.CaptureMode
import com.mntzion.recorder.core.Corner
import com.mntzion.recorder.core.Quality
import com.mntzion.recorder.core.RecorderSettings
import com.mntzion.recorder.core.Region
import com.mntzion.recorder.core.VerticalFraming
import java.io.File
import java.util.Locale
import kotlin.math.roundToInt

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

/** What on the screen is being captured, with its size in pixels. */
sealed interface ScreenSource {
    val width: Int
    val height: Int

    /** A whole display, or the [region] of it. */
    data class Display(val index: Int, override val width: Int, override val height: Int, val region: Region? = null) : ScreenSource

    /** One window, followed wherever it moves and even when others cover it. */
    data class Window(val handle: Long, override val width: Int, override val height: Int) : ScreenSource
}

/** One sound file to go into the video. [voice] marks the microphone. */
data class AudioInput(val file: File, val offsetSeconds: Double, val volume: Float, val voice: Boolean = false)

data class Mixing(
    val noiseRemoval: Boolean = false,
    val duckComputerSound: Boolean = false,
    val separateTracks: Boolean = false,
)

object Commands {
    private fun seconds(value: Double) = String.format(Locale.ROOT, "%.3f", value)

    private fun even(value: Int) = value / 2 * 2

    fun screenInput(grabber: Grabber, source: ScreenSource, fps: Int): List<String> {
        val queue = listOf("-thread_queue_size", "64")
        return queue + when (source) {
            is ScreenSource.Window -> listOf(
                "-f", "lavfi", "-i", "gfxcapture=hwnd=${source.handle}:max_framerate=$fps:capture_cursor=1,hwdownload,format=bgra",
            )
            is ScreenSource.Display -> {
                val r = source.region
                when (grabber) {
                    Grabber.DesktopDuplication -> {
                        val area = r?.let { ":offset_x=${it.x}:offset_y=${it.y}:video_size=${it.width}x${it.height}" }.orEmpty()
                        listOf(
                            "-f", "lavfi",
                            "-i", "ddagrab=output_idx=${source.index}:framerate=$fps:draw_mouse=1$area,hwdownload,format=bgra",
                        )
                    }
                    Grabber.Gdi -> {
                        val area = r?.let {
                            listOf("-offset_x", "${it.x}", "-offset_y", "${it.y}", "-video_size", "${it.width}x${it.height}")
                        }.orEmpty()
                        listOf("-f", "gdigrab", "-framerate", "$fps", "-draw_mouse", "1") + area + listOf("-i", "desktop")
                    }
                }
            }
        }
    }

    fun cameraInput(camera: String, format: CameraFormat?): List<String> {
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
        val line = Regex("""(vcodec=mjpeg|pixel_format=\S+)\s+min s=\S+ fps=([\d.]+) max s=(\d+)x(\d+) fps=([\d.]+)""")
        return line.findAll(options)
            .mapNotNull { m ->
                val (kind, slowest, width, height, fastest) = m.destructured
                // A format that cannot go as slow as 30 would be refused; the camera's default serves better.
                if (slowest.toDouble() > 30.5) return@mapNotNull null
                CameraFormat(width.toInt(), height.toInt(), minOf(fastest.toDouble().toInt(), 30), "mjpeg" in kind)
            }
            .filter { it.fps >= 24 && it.width <= 1920 }
            .maxWithOrNull(compareBy<CameraFormat> { it.width * it.height }.thenBy { it.fps }.thenBy { it.compressed })
    }

    /** How many pixels wide the camera picture is on top of the screen; for a circle, its diameter. */
    fun cameraWidth(settings: RecorderSettings, source: ScreenSource): Int {
        val wanted = source.width * settings.cameraSize.fraction
        val width = if (settings.cameraShape == CameraShape.Circle) {
            minOf(wanted * 0.8f, source.height * 0.6f)
        } else {
            minOf(wanted, source.height * 0.8f)
        }
        return even(width.roundToInt().coerceAtLeast(64))
    }

    private fun overlayPosition(corner: Corner, bottom: Int) = when (corner) {
        Corner.BottomRight -> "main_w-overlay_w-24:main_h-overlay_h-$bottom"
        Corner.BottomLeft -> "24:main_h-overlay_h-$bottom"
        Corner.TopRight -> "main_w-overlay_w-24:24"
        Corner.TopLeft -> "24:24"
    }

    /** Stamps every frame of an input with the system clock, so inputs and sound share one timeline. */
    private val onSystemClock = listOf("-use_wallclock_as_timestamps", "1")

    /** Which input of [capture] decides when the video starts: the screen whenever it is being recorded. */
    fun leadInput(mode: CaptureMode) = if (mode == CaptureMode.ScreenWithCamera) 1 else 0

    /**
     * Captures picture only into [output]; sound is recorded separately and joined afterwards.
     * [circleMask] is needed for a round camera picture, and is a grey image of [cameraWidth] square.
     */
    fun capture(
        settings: RecorderSettings,
        grabber: Grabber,
        encoder: Encoder,
        output: File,
        source: ScreenSource,
        cameraFormat: CameraFormat? = null,
        circleMask: File? = null,
    ): List<String> {
        val fps = settings.quality.fps
        val finish = "setpts=PTS-STARTPTS,scale=trunc(iw/2)*2:trunc(ih/2)*2,format=nv12[v]"
        fun screen() = onSystemClock + screenInput(grabber, source, fps)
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
                val width = cameraWidth(settings, source)
                val shaped = if (circleMask == null) {
                    "[0:v]scale=$width:-2[cam];"
                } else {
                    "[0:v]crop='min(iw,ih)':'min(iw,ih)',scale=$width:$width,format=yuva420p[square];" +
                        "[2:v]format=gray[mask];[square][mask]alphamerge[cam];"
                }
                // A whole display has the taskbar along the bottom, which the camera should clear.
                val bottom = if (source is ScreenSource.Display && source.region == null) 64 else 24
                // The camera is slow to open, so it goes first and the screen starts once it is ready.
                inputs = camera() + screen() + circleMask?.let { listOf("-i", it.absolutePath) }.orEmpty()
                filter = shaped + "[1:v][cam]overlay=${overlayPosition(settings.cameraCorner, bottom)}:eof_action=repeat,$finish"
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

    /** The noise filter holds sound back by this many samples, which are cut off again to stay in sync. */
    private const val DENOISE_DELAY_SAMPLES = 1200

    private const val DENOISE = "highpass=f=80,afftdn=nr=12:nf=-40:tn=1," +
        "atrim=start_sample=$DENOISE_DELAY_SAMPLES,asetpts=PTS-STARTPTS"

    private const val DUCK = "sidechaincompress=threshold=0.02:ratio=4:attack=30:release=600"

    private const val LIMIT = "alimiter=limit=0.97:level=false,apad"

    /** How many sound tracks the finished video gets: the mix, plus each source alone if asked for. */
    fun trackCount(sources: Int, mixing: Mixing) = when {
        sources == 0 -> 0
        sources > 1 && mixing.separateTracks -> 3
        else -> 1
    }

    /** Joins one stretch of video with the sound captured alongside it, keeping audio uncompressed. */
    fun mux(video: File, audio: List<AudioInput>, durationSeconds: Double, output: File, mixing: Mixing = Mixing()): List<String> {
        val args = mutableListOf("-y", "-loglevel", "warning", "-i", video.absolutePath)
        for (input in audio) {
            if (input.offsetSeconds > 0) args += listOf("-ss", seconds(input.offsetSeconds))
            args += listOf("-i", input.file.absolutePath)
        }
        if (audio.isEmpty()) {
            args += listOf("-map", "0:v")
        } else {
            val graph = mutableListOf<String>()
            val ready = audio.mapIndexed { i, input ->
                val clean = if (input.voice && mixing.noiseRemoval) "$DENOISE," else ""
                graph += "[${i + 1}:a]${clean}volume=${seconds(input.volume.toDouble())}[in$i]"
                "[in$i]"
            }.toMutableList()
            val outputs = mutableListOf("[a]")
            if (trackCount(audio.size, mixing) > 1) {
                // Computer sound first, then voice, so the tracks are always in the same order.
                for (i in audio.indices.sortedBy { audio[it].voice }) {
                    graph += "${ready[i]}asplit[mix$i][own$i]"
                    graph += "[own$i]$LIMIT[solo$i]"
                    ready[i] = "[mix$i]"
                    outputs += "[solo$i]"
                }
            }
            val voice = audio.indexOfFirst { it.voice }
            val computer = audio.indexOfFirst { !it.voice }
            if (mixing.duckComputerSound && voice >= 0 && computer >= 0) {
                graph += "${ready[voice]}asplit[said][key]"
                // Padded, because the compressor stops as soon as either side runs out.
                graph += "${ready[computer]}apad[long]"
                graph += "[key]apad[longkey]"
                graph += "[long][longkey]$DUCK[ducked]"
                ready[voice] = "[said]"
                ready[computer] = "[ducked]"
            }
            val mix = if (audio.size > 1) "amix=inputs=${audio.size}:normalize=0:duration=longest," else ""
            graph += ready.joinToString("") + mix + "$LIMIT[a]"
            args += listOf("-filter_complex", graph.joinToString(";"), "-map", "0:v")
            outputs.forEach { args += listOf("-map", it) }
            args += listOf("-c:a", "pcm_s16le")
        }
        args += listOf("-c:v", "copy", "-t", seconds(durationSeconds), output.absolutePath)
        return args
    }

    private val trackNames = listOf("Mix", "Computer sound", "Voice")

    /** Joins the stretches between pauses into the finished MP4. */
    fun concat(listFile: File, audioTracks: Int, output: File): List<String> {
        val sound = if (audioTracks == 0) {
            listOf("-an")
        } else {
            listOf("-map", "0:a", "-c:a", "aac", "-b:a", "192k") + if (audioTracks == 1) {
                emptyList()
            } else {
                // Only the mix plays on its own; the others are there for editing.
                (0 until audioTracks).flatMap { i ->
                    listOf("-metadata:s:a:$i", "handler_name=${trackNames[i]}", "-disposition:a:$i", if (i == 0) "default" else "0")
                }
            }
        }
        return listOf("-y", "-loglevel", "warning", "-f", "concat", "-safe", "0", "-i", listFile.absolutePath) +
            listOf("-map", "0:v", "-c:v", "copy") + sound +
            listOf("-movflags", "+faststart", output.absolutePath)
    }

    private fun exportStart(input: File, startSeconds: Double, durationSeconds: Double) = listOf(
        "-y", "-loglevel", "error", "-nostats", "-progress", "pipe:1",
        "-ss", seconds(startSeconds), "-i", input.absolutePath, "-t", seconds(durationSeconds),
    )

    private fun exportEnd(encoder: Encoder, output: File) =
        encoder.args(Quality.High) + listOf("-c:a", "aac", "-b:a", "192k", "-movflags", "+faststart", "-f", "mp4", output.absolutePath)

    /** Cuts out a stretch of a recording. It is encoded again, so the cut lands exactly where asked. */
    fun trim(input: File, startSeconds: Double, durationSeconds: Double, encoder: Encoder, output: File): List<String> =
        exportStart(input, startSeconds, durationSeconds) +
            listOf("-map", "0:v:0", "-map", "0:a?", "-vf", "format=nv12") +
            exportEnd(encoder, output)

    /** Makes a 1080x1920 video. [cropPosition] runs from 0, the left edge, to 1, the right edge. */
    fun vertical(
        input: File,
        startSeconds: Double,
        durationSeconds: Double,
        framing: VerticalFraming,
        cropPosition: Float,
        encoder: Encoder,
        output: File,
    ): List<String> {
        val filter = when (framing) {
            VerticalFraming.Fill ->
                "[0:v]crop='min(iw,ih*9/16)':'min(ih,iw*16/9)':'(iw-ow)*${seconds(cropPosition.toDouble())}':'(ih-oh)/2'," +
                    "scale=1080:1920,setsar=1,format=nv12[v]"
            // The background is blurred small and enlarged, which is far cheaper than blurring it full size.
            VerticalFraming.Fit ->
                "[0:v]split[back][front];" +
                    "[back]scale=270:480:force_original_aspect_ratio=increase,crop=270:480,boxblur=8:2,scale=1080:1920[bg];" +
                    "[front]scale=1080:1920:force_original_aspect_ratio=decrease:force_divisible_by=2[fg];" +
                    "[bg][fg]overlay=(W-w)/2:(H-h)/2,setsar=1,format=nv12[v]"
        }
        return exportStart(input, startSeconds, durationSeconds) +
            listOf("-filter_complex", filter, "-map", "[v]", "-map", "0:a:0?") +
            exportEnd(encoder, output)
    }

    /** Reads the length of a file from what ffmpeg prints about it, in milliseconds. */
    fun parseDuration(description: String): Long? {
        val match = Regex("""Duration: (\d+):(\d\d):(\d\d)\.(\d\d)""").find(description) ?: return null
        val (h, m, s, hundredths) = match.destructured
        return ((h.toLong() * 60 + m.toLong()) * 60 + s.toLong()) * 1000 + hundredths.toLong() * 10
    }

    fun parseCameras(listing: String): List<String> {
        val line = Regex("""\[[^\]]*]\s+"(.+)"\s+\(video\)""")
        return listing.lineSequence().mapNotNull { line.find(it)?.groupValues?.get(1) }.distinct().toList()
    }
}
