package com.mntzion.recorder.core

import androidx.compose.ui.graphics.ImageBitmap
import kotlinx.coroutines.flow.StateFlow

enum class CaptureMode(val label: String) {
    Screen("Screen"),
    ScreenWithCamera("Screen + camera"),
    Camera("Camera only"),
    ;

    val usesCamera get() = this != Screen
    val usesScreen get() = this != Camera
}

enum class Quality(val label: String, val fps: Int, val constantQuality: Int) {
    Compact("Small file", 30, 28),
    High("High", 30, 23),
    Smooth("Smooth 60 fps", 60, 23),
}

enum class Corner(val label: String) {
    BottomRight("Bottom right"),
    BottomLeft("Bottom left"),
    TopRight("Top right"),
    TopLeft("Top left"),
}

/** Which part of the screen goes into the video. */
enum class ScreenArea(val label: String) {
    Full("Whole screen"),
    Region("Area"),
    Window("One window"),
}

/** A rectangle in physical pixels, measured from the top left corner of a display. */
data class Region(val x: Int, val y: Int, val width: Int, val height: Int)

/** An open window that can be recorded. [handle] is only meaningful while that window exists. */
data class WindowInfo(val handle: Long, val title: String)

/** How wide the camera picture is, as a share of the video's width. */
enum class CameraSize(val label: String, val fraction: Float) {
    Small("Small", 0.16f),
    Medium("Medium", 0.23f),
    Large("Large", 0.32f),
}

enum class CameraShape(val label: String) {
    Rectangle("Rectangle"),
    Circle("Circle"),
}

data class RecorderSettings(
    val mode: CaptureMode = CaptureMode.Screen,
    val quality: Quality = Quality.High,
    val display: Int = 0,
    val camera: String? = null,
    val cameraCorner: Corner = Corner.BottomRight,
    val systemAudio: Boolean = true,
    val systemVolume: Float = 1f,
    val microphone: Boolean = true,
    val micVolume: Float = 1f,
    val countdownSeconds: Int = 3,
    val minimizeWhileRecording: Boolean = true,
    val outputDir: String = "",
    val area: ScreenArea = ScreenArea.Full,
    val region: Region? = null,
    val window: WindowInfo? = null,
    val cameraSize: CameraSize = CameraSize.Medium,
    val cameraShape: CameraShape = CameraShape.Rectangle,
    val cameraPreview: Boolean = true,
    val noiseRemoval: Boolean = true,
    /** Lowers the computer sound while the microphone hears speech. */
    val duckComputerSound: Boolean = false,
    /** Also keeps the computer sound and the voice as tracks of their own, for editing. */
    val separateTracks: Boolean = false,
    val floatingControls: Boolean = true,
    val highlightClicks: Boolean = false,
)

sealed interface Status {
    data object Preparing : Status
    data object Idle : Status
    data class Countdown(val secondsLeft: Int) : Status
    data object Starting : Status
    data class Recording(val elapsedMs: Long) : Status
    data class Paused(val elapsedMs: Long) : Status
    data object Saving : Status

    /** Nothing can be recorded, for example because ffmpeg is missing. */
    data class Unavailable(val reason: String) : Status
}

data class Recording(val path: String, val name: String, val sizeBytes: Long, val modifiedMs: Long)

data class Notice(val text: String, val isError: Boolean)

data class RecorderState(
    val status: Status = Status.Preparing,
    val settings: RecorderSettings = RecorderSettings(),
    val cameras: List<String> = emptyList(),
    val displays: List<String> = emptyList(),
    val systemDevice: String = "",
    val micDevice: String = "",
    val recordings: List<Recording> = emptyList(),
    val freeBytes: Long = 0,
    val engine: String = "",
    val notice: Notice? = null,
    val hotkeys: Boolean = false,
    val windows: List<WindowInfo> = emptyList(),
    val selectingRegion: Boolean = false,
    /** Why the camera preview is not showing, if it should be. */
    val previewError: String? = null,
)

/** Peak levels from 0 to 1, and the reason a source is not delivering sound, if any. */
data class AudioLevels(
    val system: Float = 0f,
    val microphone: Float = 0f,
    val systemError: String? = null,
    val microphoneError: String? = null,
)

interface Recorder {
    val state: StateFlow<RecorderState>
    val levels: StateFlow<AudioLevels>

    /** The latest camera picture while the preview is running, otherwise null. */
    val preview: StateFlow<ImageBitmap?>
    val editor: Editor

    fun updateSettings(change: (RecorderSettings) -> RecorderSettings)
    fun toggleRecording()
    fun togglePause()
    fun refreshDevices()
    fun chooseOutputFolder()
    fun openOutputFolder()
    fun play(recording: Recording)
    fun reveal(recording: Recording)
    fun rename(recording: Recording, newName: String)

    /** Moves the file to the recycle bin. */
    fun delete(recording: Recording)
    fun dismissNotice()
    fun refreshWindows()
    fun startRegionSelection()

    /** A null [region] keeps whatever was selected before. */
    fun finishRegionSelection(region: Region?)
}
