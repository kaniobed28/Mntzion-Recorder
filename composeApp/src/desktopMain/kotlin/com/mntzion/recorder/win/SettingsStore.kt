package com.mntzion.recorder.win

import com.mntzion.recorder.core.CameraShape
import com.mntzion.recorder.core.CameraSize
import com.mntzion.recorder.core.CaptureMode
import com.mntzion.recorder.core.Corner
import com.mntzion.recorder.core.Quality
import com.mntzion.recorder.core.RecorderSettings
import com.mntzion.recorder.core.Region
import com.mntzion.recorder.core.ScreenArea
import com.mntzion.recorder.core.WindowInfo
import com.sun.jna.platform.win32.KnownFolders
import com.sun.jna.platform.win32.Shell32Util
import java.io.File
import java.util.Properties

class SettingsStore(
    private val file: File = File(System.getenv("APPDATA") ?: System.getProperty("user.home"), "MntzionRecorder/settings.properties"),
) {
    fun load(): RecorderSettings {
        val p = Properties()
        runCatching { if (file.isFile) file.reader().use(p::load) }
        val d = RecorderSettings()
        fun bool(key: String, fallback: Boolean) = p.getProperty(key)?.toBooleanStrictOrNull() ?: fallback
        fun int(key: String, fallback: Int) = p.getProperty(key)?.toIntOrNull() ?: fallback
        fun float(key: String, fallback: Float) = p.getProperty(key)?.toFloatOrNull()?.coerceIn(0f, 2f) ?: fallback
        return RecorderSettings(
            mode = CaptureMode.entries.find { it.name == p.getProperty("mode") } ?: d.mode,
            quality = Quality.entries.find { it.name == p.getProperty("quality") } ?: d.quality,
            display = int("display", d.display),
            camera = p.getProperty("camera"),
            cameraCorner = Corner.entries.find { it.name == p.getProperty("cameraCorner") } ?: d.cameraCorner,
            systemAudio = bool("systemAudio", d.systemAudio),
            systemVolume = float("systemVolume", d.systemVolume),
            microphone = bool("microphone", d.microphone),
            micVolume = float("micVolume", d.micVolume),
            countdownSeconds = int("countdown", d.countdownSeconds).coerceIn(0, 10),
            minimizeWhileRecording = bool("minimize", d.minimizeWhileRecording),
            outputDir = p.getProperty("outputDir")?.takeIf { it.isNotBlank() } ?: defaultOutputDir(),
            area = ScreenArea.entries.find { it.name == p.getProperty("area") } ?: d.area,
            region = p.getProperty("region")?.let(::parseRegion),
            // The handle is found again by title once the window list is read.
            window = p.getProperty("window")?.let { WindowInfo(0, it) },
            cameraSize = CameraSize.entries.find { it.name == p.getProperty("cameraSize") } ?: d.cameraSize,
            cameraShape = CameraShape.entries.find { it.name == p.getProperty("cameraShape") } ?: d.cameraShape,
            cameraPreview = bool("cameraPreview", d.cameraPreview),
            noiseRemoval = bool("noiseRemoval", d.noiseRemoval),
            duckComputerSound = bool("duck", d.duckComputerSound),
            separateTracks = bool("separateTracks", d.separateTracks),
            floatingControls = bool("floatingControls", d.floatingControls),
            highlightClicks = bool("highlightClicks", d.highlightClicks),
        )
    }

    @Synchronized
    fun save(s: RecorderSettings) {
        val p = Properties()
        p["mode"] = s.mode.name
        p["quality"] = s.quality.name
        p["display"] = s.display.toString()
        s.camera?.let { p["camera"] = it }
        p["cameraCorner"] = s.cameraCorner.name
        p["systemAudio"] = s.systemAudio.toString()
        p["systemVolume"] = s.systemVolume.toString()
        p["microphone"] = s.microphone.toString()
        p["micVolume"] = s.micVolume.toString()
        p["countdown"] = s.countdownSeconds.toString()
        p["minimize"] = s.minimizeWhileRecording.toString()
        p["outputDir"] = s.outputDir
        p["area"] = s.area.name
        s.region?.let { p["region"] = "${it.x},${it.y},${it.width},${it.height}" }
        s.window?.let { p["window"] = it.title }
        p["cameraSize"] = s.cameraSize.name
        p["cameraShape"] = s.cameraShape.name
        p["cameraPreview"] = s.cameraPreview.toString()
        p["noiseRemoval"] = s.noiseRemoval.toString()
        p["duck"] = s.duckComputerSound.toString()
        p["separateTracks"] = s.separateTracks.toString()
        p["floatingControls"] = s.floatingControls.toString()
        p["highlightClicks"] = s.highlightClicks.toString()
        runCatching {
            file.parentFile.mkdirs()
            file.writer().use { p.store(it, "Mntzion Recorder") }
        }
    }

    private fun parseRegion(text: String): Region? {
        val n = text.split(',').mapNotNull { it.trim().toIntOrNull() }
        return if (n.size == 4 && n[2] > 0 && n[3] > 0) Region(n[0], n[1], n[2], n[3]) else null
    }

    private fun defaultOutputDir(): String {
        val videos = runCatching { Shell32Util.getKnownFolderPath(KnownFolders.FOLDERID_Videos) }
            .getOrElse { File(System.getProperty("user.home"), "Videos").path }
        return File(videos, "Mntzion Recorder").path
    }
}
