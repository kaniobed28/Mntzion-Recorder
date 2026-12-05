package com.mntzion.recorder.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mntzion.recorder.core.CaptureMode
import com.mntzion.recorder.core.Corner
import com.mntzion.recorder.core.Quality
import com.mntzion.recorder.core.Recorder
import com.mntzion.recorder.core.RecorderState
import com.mntzion.recorder.core.Status
import com.mntzion.recorder.core.formatDuration
import com.mntzion.recorder.core.formatSize

@Composable
fun App(recorder: Recorder) = RecorderTheme {
    val state by recorder.state.collectAsState()
    Surface(Modifier.fillMaxSize(), color = Background) {
        Row(Modifier.fillMaxSize().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Column(
                Modifier.weight(0.52f).fillMaxHeight().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                PictureCard(recorder, state)
                SoundCard(recorder, state)
                OptionsCard(recorder, state)
            }
            Column(Modifier.weight(0.48f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                ControlPanel(recorder, state)
                Library(recorder, state, Modifier.weight(1f))
            }
        }
    }
}

private val RecorderState.editable get() = status is Status.Idle || status is Status.Preparing

@Composable
private fun PictureCard(recorder: Recorder, state: RecorderState) = Card("PICTURE") {
    val s = state.settings
    val enabled = state.editable
    Segmented(CaptureMode.entries, s.mode, { it.label }, enabled) { mode -> recorder.updateSettings { it.copy(mode = mode) } }
    if (s.mode.usesScreen && state.displays.size > 1) {
        Picker("Display", state.displays.indices.toList(), s.display, { i -> state.displays.getOrElse(i) { "" } }, "", enabled) { d ->
            recorder.updateSettings { it.copy(display = d) }
        }
    }
    if (s.mode.usesCamera) {
        Picker("Camera", state.cameras, s.camera, { it }, "No camera found", enabled) { c -> recorder.updateSettings { it.copy(camera = c) } }
        if (s.mode == CaptureMode.ScreenWithCamera) {
            Picker("Position", Corner.entries, s.cameraCorner, { it.label }, "", enabled) { c ->
                recorder.updateSettings { it.copy(cameraCorner = c) }
            }
        }
        Row { SmallButton("Rescan cameras", enabled, onClick = recorder::refreshDevices) }
    }
    Segmented(Quality.entries, s.quality, { it.label }, enabled) { q -> recorder.updateSettings { it.copy(quality = q) } }
}

@Composable
private fun SoundCard(recorder: Recorder, state: RecorderState) = Card("SOUND") {
    val levels by recorder.levels.collectAsState()
    val s = state.settings
    val enabled = state.editable

    Toggle(
        "Computer sound",
        if (!s.systemAudio) "Off" else levels.systemError ?: "Everything playing on ${state.systemDevice.ifEmpty { "your speakers" }}",
        s.systemAudio, enabled,
    ) { on -> recorder.updateSettings { it.copy(systemAudio = on) } }
    if (s.systemAudio) {
        LevelMeter(levels.system)
        VolumeSlider(s.systemVolume, enabled) { v -> recorder.updateSettings { it.copy(systemVolume = v) } }
    }

    Spacer(Modifier.height(2.dp))
    Toggle(
        "Microphone",
        if (!s.microphone) "Off" else levels.microphoneError ?: state.micDevice.ifEmpty { "Default microphone" },
        s.microphone, enabled,
    ) { on -> recorder.updateSettings { it.copy(microphone = on) } }
    if (s.microphone) {
        LevelMeter(levels.microphone)
        VolumeSlider(s.micVolume, enabled) { v -> recorder.updateSettings { it.copy(micVolume = v) } }
        if (s.systemAudio) {
            Text("Wear headphones so the microphone does not pick up the computer sound a second time.", fontSize = 12.sp, color = TextDim)
        }
    }
}

@Composable
private fun OptionsCard(recorder: Recorder, state: RecorderState) = Card("OPTIONS") {
    val s = state.settings
    val enabled = state.editable
    Picker("Countdown", listOf(0, 3, 5, 10), s.countdownSeconds, { if (it == 0) "None" else "$it seconds" }, "", enabled) { n ->
        recorder.updateSettings { it.copy(countdownSeconds = n) }
    }
    Toggle("Minimise while recording", "Keeps this window out of the video", s.minimizeWhileRecording, enabled) { on ->
        recorder.updateSettings { it.copy(minimizeWhileRecording = on) }
    }
    Column {
        Text("Save to", fontSize = 13.sp, color = TextDim)
        Text(s.outputDir, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        SmallButton("Change", enabled, onClick = recorder::chooseOutputFolder)
        SmallButton("Open folder", onClick = recorder::openOutputFolder)
        Spacer(Modifier.weight(1f))
        if (state.freeBytes > 0) Text("${formatSize(state.freeBytes)} free", fontSize = 12.sp, color = TextDim)
    }
}

@Composable
private fun ControlPanel(recorder: Recorder, state: RecorderState) {
    val status = state.status
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Panel).padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        val headline = when (status) {
            Status.Preparing -> "Getting ready"
            Status.Idle -> "Ready"
            is Status.Countdown -> "Starting in ${status.secondsLeft}"
            Status.Starting -> "Starting"
            is Status.Recording -> "Recording"
            is Status.Paused -> "Paused"
            Status.Saving -> "Saving your video"
            is Status.Unavailable -> "Cannot record"
        }
        val color = when (status) {
            is Status.Recording -> RecordRed
            is Status.Paused, is Status.Countdown -> Warn
            else -> TextDim
        }
        Text(headline, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = color)
        val elapsed = when (status) {
            is Status.Recording -> status.elapsedMs
            is Status.Paused -> status.elapsedMs
            else -> 0L
        }
        Text(formatDuration(elapsed), fontSize = 46.sp, fontFamily = FontFamily.Monospace)

        val active = status is Status.Recording || status is Status.Paused
        val working = status is Status.Preparing || status is Status.Starting || status is Status.Saving
        val canPress = status is Status.Idle || status is Status.Countdown || active
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(18.dp)) {
            Spacer(Modifier.width(48.dp))
            Box(
                Modifier.size(84.dp).alpha(if (canPress || working) 1f else 0.4f).clip(CircleShape).background(RecordRed)
                    .clickable(enabled = canPress, onClickLabel = if (active) "Stop" else "Record", onClick = recorder::toggleRecording),
                contentAlignment = Alignment.Center,
            ) {
                when {
                    working -> CircularProgressIndicator(color = Color.White, modifier = Modifier.size(32.dp))
                    active || status is Status.Countdown -> StopGlyph()
                    else -> RecordGlyph()
                }
            }
            Box(Modifier.size(48.dp)) {
                if (active) {
                    Box(
                        Modifier.size(48.dp).clip(CircleShape).background(PanelHigh).clickable(onClick = recorder::togglePause),
                        contentAlignment = Alignment.Center,
                    ) { if (status is Status.Paused) PlayGlyph() else PauseGlyph() }
                }
            }
        }

        val hint = when {
            status is Status.Unavailable -> status.reason
            state.hotkeys -> "Ctrl+Shift+F9 record or stop    Ctrl+Shift+F10 pause"
            else -> "Keyboard shortcuts are in use by another program"
        }
        Text(hint, fontSize = 12.sp, color = TextDim, textAlign = TextAlign.Center)
        if (state.engine.isNotEmpty()) Text(state.engine, fontSize = 11.sp, color = TextDim)

        state.notice?.let { notice ->
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                    .background((if (notice.isError) RecordRed else Good).copy(alpha = 0.16f))
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(notice.text, Modifier.weight(1f).padding(end = 8.dp), fontSize = 12.sp, maxLines = 6, overflow = TextOverflow.Ellipsis)
                SmallButton("Dismiss", onClick = recorder::dismissNotice)
            }
        }
    }
}

@Composable
private fun Library(recorder: Recorder, state: RecorderState, modifier: Modifier) {
    Column(
        modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Panel).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text("RECORDINGS", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = TextDim)
        if (state.recordings.isEmpty()) {
            Text("Your videos will appear here.", fontSize = 13.sp, color = TextDim)
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(state.recordings, key = { it.path }) { recording ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(PanelHigh)
                        .clickable { recorder.play(recording) }.padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PlayGlyph()
                    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                        Text(recording.name.removeSuffix(".mp4"), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(formatSize(recording.sizeBytes), fontSize = 11.sp, color = TextDim)
                    }
                    SmallButton("Show", color = Panel, onClick = { recorder.reveal(recording) })
                }
            }
        }
    }
}
