package com.mntzion.recorder.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mntzion.recorder.core.Recorder
import com.mntzion.recorder.core.Region
import com.mntzion.recorder.core.Status
import com.mntzion.recorder.core.formatDuration
import kotlin.math.abs
import kotlin.math.roundToInt

/** The small bar shown on screen while recording. The platform keeps it out of the video. */
@Composable
fun FloatingControls(recorder: Recorder) = RecorderTheme {
    val state by recorder.state.collectAsState()
    val levels by recorder.levels.collectAsState()
    val status = state.status
    Row(
        Modifier.fillMaxSize().background(Panel).border(1.dp, Outline).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        val text = when (status) {
            is Status.Countdown -> "Starting ${status.secondsLeft}"
            is Status.Recording -> formatDuration(status.elapsedMs)
            is Status.Paused -> formatDuration(status.elapsedMs)
            else -> "Starting"
        }
        val colour = if (status is Status.Recording) RecordRed else Warn
        Canvas(Modifier.size(10.dp)) { drawCircle(colour) }
        // A thin meter per sound source, so silence is noticed at once.
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(text, fontSize = 15.sp, fontFamily = FontFamily.Monospace, color = TextMain, maxLines = 1)
            if (state.settings.systemAudio) LevelMeter(levels.system)
            if (state.settings.microphone) LevelMeter(levels.microphone)
        }
        if (status is Status.Recording || status is Status.Paused) {
            RoundButton("Pause or resume", PanelHigh, recorder::togglePause) {
                if (status is Status.Paused) PlayGlyph() else PauseGlyph()
            }
        }
        RoundButton("Stop", RecordRed, recorder::toggleRecording) {
            Canvas(Modifier.size(12.dp)) { drawRect(Color.White) }
        }
    }
}

@Composable
private fun RoundButton(label: String, colour: Color, onClick: () -> Unit, glyph: @Composable () -> Unit) {
    Box(
        Modifier.size(34.dp).clip(CircleShape).background(colour).clickable(onClickLabel = label, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { glyph() }
}

private const val SMALLEST_SIDE = 96

/**
 * Covers one display and lets the user drag a rectangle over it. One layout pixel must equal one
 * screen pixel, which is the case when this fills a window covering the display.
 */
@Composable
fun RegionSelector(onDone: (Region?) -> Unit) {
    var from by remember { mutableStateOf<Offset?>(null) }
    var to by remember { mutableStateOf(Offset.Zero) }
    val selection = from?.let { Rect(minOf(it.x, to.x), minOf(it.y, to.y), maxOf(it.x, to.x), maxOf(it.y, to.y)) }
    Box(
        Modifier.fillMaxSize().pointerInput(Unit) {
            // Not detectDragGestures, which reports the start only once the pointer has already moved.
            awaitEachGesture {
                val down = awaitFirstDown()
                from = down.position
                to = down.position
                val released = drag(down.id) { change ->
                    to = Offset(
                        change.position.x.coerceIn(0f, size.width.toFloat()),
                        change.position.y.coerceIn(0f, size.height.toFloat()),
                    )
                    change.consume()
                }
                val start = down.position
                val width = abs(to.x - start.x).roundToInt() / 2 * 2
                val height = abs(to.y - start.y).roundToInt() / 2 * 2
                if (released && width >= SMALLEST_SIDE && height >= SMALLEST_SIDE) {
                    onDone(Region(minOf(start.x, to.x).roundToInt(), minOf(start.y, to.y).roundToInt(), width, height))
                } else {
                    from = null
                }
            }
        },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val shade = Color.Black.copy(alpha = 0.45f)
            if (selection == null) {
                drawRect(shade)
            } else {
                drawRect(shade, Offset.Zero, Size(size.width, selection.top))
                drawRect(shade, Offset(0f, selection.bottom), Size(size.width, size.height - selection.bottom))
                drawRect(shade, Offset(0f, selection.top), Size(selection.left, selection.height))
                drawRect(shade, Offset(selection.right, selection.top), Size(size.width - selection.right, selection.height))
                drawRect(Color.White, selection.topLeft, selection.size, style = Stroke(2.dp.toPx()))
            }
        }
        val caption = selection?.let { "${it.width.roundToInt()} x ${it.height.roundToInt()}" }
            ?: "Drag over the part of the screen to record. Press Esc to cancel."
        Text(
            caption,
            Modifier.align(Alignment.TopCenter).padding(top = 48.dp).clip(RoundedCornerShape(10.dp))
                .background(Color.Black.copy(alpha = 0.8f)).padding(horizontal = 18.dp, vertical = 10.dp),
            fontSize = 15.sp, color = Color.White,
        )
    }
}
