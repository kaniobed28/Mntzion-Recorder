package com.mntzion.recorder.core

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

    fun updateSettings(change: (RecorderSettings) -> RecorderSettings)
    fun toggleRecording()
    fun togglePause()
    fun refreshDevices()
    fun chooseOutputFolder()
    fun openOutputFolder()
    fun play(recording: Recording)
    fun reveal(recording: Recording)
    fun dismissNotice()
}
