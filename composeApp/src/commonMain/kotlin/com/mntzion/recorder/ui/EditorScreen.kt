package com.mntzion.recorder.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mntzion.recorder.core.EditorState
import com.mntzion.recorder.core.Recorder
import com.mntzion.recorder.core.VerticalFraming
import com.mntzion.recorder.core.formatPosition
import kotlin.math.roundToLong

@Composable
internal fun EditorScreen(recorder: Recorder, state: EditorState) {
    val editor = recorder.editor
    val idle = state.progress == null
    val ready = idle && state.durationMs > 0
    // The name, progress and result stay put, so they are seen however far down the page is scrolled.
    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SmallButton("Back", onClick = editor::close)
            Text(
                state.recording.name.removeSuffix(".mp4"),
                Modifier.weight(1f), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            SmallButton("Play original") { recorder.play(state.recording) }
        }

        state.progress?.let { done ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                LinearProgressIndicator(progress = { done }, modifier = Modifier.weight(1f))
                SmallButton("Cancel", onClick = editor::cancel)
            }
        }
        state.notice?.let { notice ->
            Text(
                notice.text,
                Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                    .background((if (notice.isError) RecordRed else Good).copy(alpha = 0.16f)).padding(12.dp),
                fontSize = 12.sp,
            )
        }

        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Card("TRIM") {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Frame("Starts at ${formatPosition(state.startMs)}", state.startFrame, Modifier.weight(1f))
                    Frame("Ends at ${formatPosition(state.endMs)}", state.endFrame, Modifier.weight(1f))
                }
                Row(Modifier.fillMaxWidth().height(46.dp).clip(RoundedCornerShape(8.dp)).background(Background)) {
                    for (picture in state.filmstrip) {
                        Image(picture, null, Modifier.weight(1f).fillMaxHeight(), contentScale = ContentScale.Crop)
                    }
                }
                val length = state.durationMs.coerceAtLeast(1).toFloat()
                RangeSlider(
                    value = state.startMs.toFloat()..state.endMs.toFloat(),
                    onValueChange = { editor.setRange(it.start.roundToLong(), it.endInclusive.roundToLong()) },
                    valueRange = 0f..length,
                    enabled = ready,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Nudge("Start", ready) { editor.setRange(state.startMs + it, state.endMs) }
                    Spacer(Modifier.weight(1f))
                    Nudge("End", ready) { editor.setRange(state.startMs, state.endMs + it) }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "Keeping ${formatPosition(state.selectedMs)} of ${formatPosition(state.durationMs)}. The original is not changed.",
                        Modifier.weight(1f).padding(end = 10.dp), fontSize = 12.sp, color = TextDim,
                    )
                    SmallButton("Save trimmed copy", ready && state.trimmed, color = Accent, onClick = editor::saveTrimmed)
                }
            }

            Card("VERTICAL VIDEO (9:16)") {
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    VerticalPreview(state)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("For TikTok, Reels and Shorts. Uses the part selected above.", fontSize = 12.sp, color = TextDim)
                        Segmented(VerticalFraming.entries, state.framing, { it.label }, idle, editor::setFraming)
                        if (state.framing == VerticalFraming.Fill) {
                            Text("Which part to keep, from left to right", fontSize = 12.sp, color = TextDim)
                            Slider(state.cropPosition, editor::setCropPosition, enabled = idle)
                        }
                        SmallButton("Export vertical video", ready, color = Accent, onClick = editor::saveVertical)
                    }
                }
            }
        }
    }
}

@Composable
private fun Frame(caption: String, picture: ImageBitmap?, modifier: Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(caption, fontSize = 12.sp, color = TextDim)
        Box(
            Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(8.dp)).background(Color.Black),
            contentAlignment = Alignment.Center,
        ) {
            if (picture != null) Image(picture, caption, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
        }
    }
}

/** Fine adjustment, since a slider cannot hit a tenth of a second on a long recording. */
@Composable
private fun Nudge(name: String, enabled: Boolean, move: (Long) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(name, fontSize = 12.sp, color = TextDim)
        SmallButton("-1s", enabled) { move(-1000) }
        SmallButton("-0.1s", enabled) { move(-100) }
        SmallButton("+0.1s", enabled) { move(100) }
        SmallButton("+1s", enabled) { move(1000) }
    }
}

@Composable
private fun VerticalPreview(state: EditorState) {
    Box(
        Modifier.width(150.dp).aspectRatio(9f / 16f).clip(RoundedCornerShape(8.dp)).background(Color.Black),
        contentAlignment = Alignment.Center,
    ) {
        val picture = state.startFrame ?: return@Box
        when (state.framing) {
            VerticalFraming.Fill -> Image(
                picture, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop,
                alignment = BiasAlignment(state.cropPosition * 2 - 1, 0f),
            )
            VerticalFraming.Fit -> {
                Image(picture, null, Modifier.fillMaxSize().blur(10.dp), contentScale = ContentScale.Crop)
                Image(picture, null, Modifier.fillMaxWidth(), contentScale = ContentScale.FillWidth)
            }
        }
    }
}
