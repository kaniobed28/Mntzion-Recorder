package com.mntzion.recorder

import androidx.compose.foundation.window.WindowDraggableArea
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.key
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.mntzion.recorder.core.RecorderState
import com.mntzion.recorder.core.Status
import com.mntzion.recorder.core.formatDuration
import com.mntzion.recorder.ui.App
import com.mntzion.recorder.ui.AppIcon
import com.mntzion.recorder.ui.FloatingControls
import com.mntzion.recorder.ui.RegionSelector
import com.mntzion.recorder.win.Desktops
import com.mntzion.recorder.win.Hotkeys
import java.awt.Dimension
import kotlinx.coroutines.launch

private const val CONTROLS_WIDTH = 270
private const val CONTROLS_HEIGHT = 62

fun main() = application {
    val recorder = remember { DesktopRecorder() }
    val hotkeys = remember {
        Hotkeys(onRecord = recorder::toggleRecording, onPause = recorder::togglePause)
            .also { recorder.setHotkeysAvailable(it.start()) }
    }
    val state by recorder.state.collectAsState()
    val windowState = rememberWindowState(size = DpSize(980.dp, 740.dp), position = WindowPosition(Alignment.Center))
    val scope = rememberCoroutineScope()
    var closing by remember { mutableStateOf(false) }

    val status = state.status
    val title = when (status) {
        is Status.Recording -> "REC ${formatDuration(status.elapsedMs)} - Mntzion Recorder"
        is Status.Paused -> "Paused - Mntzion Recorder"
        else -> "Mntzion Recorder"
    }

    Window(
        onCloseRequest = {
            if (!closing) {
                closing = true
                scope.launch {
                    recorder.shutdown()
                    hotkeys.stop()
                    exitApplication()
                }
            }
        },
        state = windowState,
        title = title,
        icon = AppIcon,
    ) {
        LaunchedEffect(Unit) { window.minimumSize = Dimension(820, 600) }
        LaunchedEffect(windowState.isMinimized) { recorder.setWindowVisible(!windowState.isMinimized) }

        // Get out of the way while recording or choosing an area, and come back afterwards.
        var minimizedByUs by remember { mutableStateOf(false) }
        val capturing = status is Status.Starting || status is Status.Recording
        val hide = state.selectingRegion || (capturing && state.settings.minimizeWhileRecording)
        val comeBack = status is Status.Idle && !state.selectingRegion
        LaunchedEffect(hide, comeBack) {
            if (hide && !minimizedByUs) {
                minimizedByUs = true
                windowState.isMinimized = true
            } else if (comeBack && minimizedByUs) {
                minimizedByUs = false
                windowState.isMinimized = false
                window.toFront()
            }
        }

        App(recorder)
    }

    val onScreen = status is Status.Countdown || status is Status.Starting ||
        status is Status.Recording || status is Status.Paused
    if (state.settings.floatingControls && onScreen) ControlsWindow(recorder, state)
    if (state.selectingRegion) RegionWindow(recorder, state.settings.display)
}

@Composable
private fun ControlsWindow(recorder: DesktopRecorder, state: RecorderState) {
    val place = remember {
        val screen = Desktops.displayBounds(state.settings.display)
        WindowPosition((screen.x + (screen.width - CONTROLS_WIDTH) / 2).dp, (screen.y + 8).dp)
    }
    // Stays hidden for good if Windows refuses to leave it out of the capture.
    var hidden by remember { mutableStateOf(false) }
    Window(
        onCloseRequest = recorder::toggleRecording,
        state = rememberWindowState(position = place, size = DpSize(CONTROLS_WIDTH.dp, CONTROLS_HEIGHT.dp)),
        visible = !hidden,
        title = "Recording controls",
        icon = AppIcon,
        undecorated = true,
        resizable = false,
        alwaysOnTop = true,
        focusable = false,
    ) {
        LaunchedEffect(Unit) { hidden = !Desktops.excludeFromCapture(window.windowHandle) }
        WindowDraggableArea { FloatingControls(recorder) }
    }
}

@Composable
private fun RegionWindow(recorder: DesktopRecorder, display: Int) {
    val screen = remember { Desktops.displayBounds(display) }
    Window(
        onCloseRequest = { recorder.finishRegionSelection(null) },
        state = rememberWindowState(
            position = WindowPosition(screen.x.dp, screen.y.dp),
            size = DpSize(screen.width.dp, screen.height.dp),
        ),
        title = "Select an area",
        undecorated = true,
        transparent = true,
        resizable = false,
        alwaysOnTop = true,
        onKeyEvent = { event ->
            if (event.key == Key.Escape) {
                recorder.finishRegionSelection(null)
                true
            } else {
                false
            }
        },
    ) {
        LaunchedEffect(Unit) {
            window.toFront()
            window.requestFocus()
        }
        RegionSelector(recorder::finishRegionSelection)
    }
}
