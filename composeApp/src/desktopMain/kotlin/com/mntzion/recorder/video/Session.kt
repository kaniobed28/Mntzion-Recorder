package com.mntzion.recorder.video

import com.mntzion.recorder.audio.AudioSource
import com.mntzion.recorder.audio.WavTrack
import com.mntzion.recorder.core.CameraShape
import com.mntzion.recorder.core.CaptureMode
import com.mntzion.recorder.core.RecorderSettings
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/**
 * One recording, from start to the finished file. Each stretch between pauses is a separate segment
 * in a working folder; [finish] joins them. The working folder is only deleted once the MP4 exists.
 */
class Session(
    private val ffmpeg: Ffmpeg,
    private val engine: Engine,
    private val settings: RecorderSettings,
    private val systemAudio: AudioSource?,
    private val micAudio: AudioSource?,
    private val source: ScreenSource,
) {
    private val name = "Recording " + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH-mm-ss"))
    private val outputDir = File(settings.outputDir)
    val workDir = File(outputDir, "$name.parts")

    private class Track(val source: AudioSource, val wav: WavTrack, val volume: Float, val voice: Boolean)
    private class Segment(val video: VideoCapture, val videoFile: File, val tracks: List<Track>)

    private var cameraFormat: CameraFormat? =
        settings.camera?.takeIf { settings.mode.usesCamera }?.let { Probe.cameraFormat(ffmpeg, it) }

    private val mixing = Mixing(settings.noiseRemoval, settings.duckComputerSound, settings.separateTracks)

    private var live: Segment? = null
    private val segments = mutableListOf<Segment>()
    private var count = 0

    val elapsedMs: Long
        get() = (segments.sumOf { it.video.durationNanos } + (live?.video?.durationNanos ?: 0)) / 1_000_000

    val bytes: Long get() = workDir.listFiles()?.sumOf { it.length() } ?: 0

    /** Null while healthy, otherwise why the picture capture died. */
    fun failure(): String? = live?.video?.takeIf { !it.isAlive }?.errorSummary()

    fun startSegment() {
        check(live == null)
        if (!workDir.isDirectory && !workDir.mkdirs()) error("Cannot create a folder in $outputDir")
        count++
        // Sound starts first, so there is always audio to cover the first video frame.
        val audioStart = System.nanoTime()
        val tracks = listOfNotNull(
            systemAudio?.let { Track(it, WavTrack(File(workDir, "system-$count.wav"), audioStart), settings.systemVolume, voice = false) },
            micAudio?.let { Track(it, WavTrack(File(workDir, "mic-$count.wav"), audioStart), settings.micVolume, voice = true) },
        )
        tracks.forEach { it.source.attach(it.wav) }
        val videoFile = File(workDir, "video-$count.mkv")
        try {
            val capture = try {
                startCapture(videoFile)
            } catch (e: IllegalStateException) {
                if (cameraFormat == null) throw e
                // Some drivers advertise formats they then refuse: fall back to the camera's default.
                cameraFormat = null
                startCapture(videoFile)
            }
            live = Segment(capture, videoFile, tracks)
        } catch (e: Exception) {
            closeTracks(tracks)
            videoFile.delete()
            tracks.forEach { it.wav.file.delete() }
            throw e
        }
    }

    private val circleMask by lazy {
        val round = settings.mode == CaptureMode.ScreenWithCamera && settings.cameraShape == CameraShape.Circle
        if (round) File(workDir, "mask.png").also { writeCircleMask(it, Commands.cameraWidth(settings, source)) } else null
    }

    private fun startCapture(videoFile: File): VideoCapture {
        val args = Commands.capture(settings, engine.grabber, engine.encoder, videoFile, source, cameraFormat, circleMask)
        val capture = VideoCapture(ffmpeg, args, Commands.leadInput(settings.mode))
        if (!capture.awaitFirstFrame(20)) {
            capture.stop()
            error(capture.errorSummary())
        }
        return capture
    }

    fun endSegment() {
        val current = live ?: return
        current.video.stop()
        live = null
        closeTracks(current.tracks)
        if (current.video.durationNanos > 0 && current.videoFile.length() > 0) segments += current
    }

    private fun closeTracks(tracks: List<Track>) {
        val now = System.nanoTime()
        tracks.forEach {
            it.source.detach()
            it.wav.close(now)
        }
    }

    /** Builds the MP4 and returns it. */
    fun finish(): File {
        endSegment()
        if (segments.isEmpty()) {
            discard()
            error("Nothing was recorded")
        }
        val parts = segments.mapIndexed { i, segment ->
            val audio = segment.tracks.map {
                AudioInput(it.wav.file, (segment.video.startNanos - it.wav.startNanos) / 1e9, it.volume, it.voice)
            }
            val part = File(workDir, "part-${i + 1}.mkv")
            runOrFail(Commands.mux(segment.videoFile, audio, segment.video.durationNanos / 1e9, part, mixing))
            part
        }
        val list = File(workDir, "parts.txt")
        list.writeText(parts.joinToString("") { "file '${it.name.replace("'", "'\\''")}'\n" })
        val output = File(outputDir, "$name.mp4")
        runOrFail(Commands.concat(list, Commands.trackCount(listOfNotNull(systemAudio, micAudio).size, mixing), output))
        discard()
        return output
    }

    fun discard() {
        workDir.deleteRecursively()
    }

    private fun runOrFail(args: List<String>) {
        val result = ffmpeg.run(args)
        if (result.exitCode != 0) {
            error("Could not save the video. The raw files are kept in $workDir\n" + result.output.takeLast(600))
        }
    }
}
