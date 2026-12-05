package com.mntzion.recorder.core

import androidx.compose.ui.graphics.ImageBitmap
import kotlinx.coroutines.flow.StateFlow

/** How a wide recording is fitted into a tall 9:16 video. */
enum class VerticalFraming(val label: String) {
    Fill("Fill the screen"),
    Fit("Show everything"),
}

data class EditorState(
    val recording: Recording,
    val durationMs: Long = 0,
    val startMs: Long = 0,
    val endMs: Long = 0,
    /** Frames spread evenly over the recording. */
    val filmstrip: List<ImageBitmap> = emptyList(),
    val startFrame: ImageBitmap? = null,
    val endFrame: ImageBitmap? = null,
    val framing: VerticalFraming = VerticalFraming.Fill,
    /** For [VerticalFraming.Fill]: which part is kept, from 0 (left) to 1 (right). */
    val cropPosition: Float = 0.5f,
    /** Set while a file is being written, from 0 to 1. */
    val progress: Float? = null,
    val notice: Notice? = null,
) {
    val selectedMs get() = endMs - startMs
    val trimmed get() = startMs > 0 || endMs < durationMs
}

/** Cuts the start and end off a recording and exports it. The original file is never changed. */
interface Editor {
    val state: StateFlow<EditorState?>

    fun open(recording: Recording)
    fun close()
    fun setRange(startMs: Long, endMs: Long)
    fun setFraming(framing: VerticalFraming)
    fun setCropPosition(position: Float)
    fun saveTrimmed()
    fun saveVertical()
    fun cancel()
}
