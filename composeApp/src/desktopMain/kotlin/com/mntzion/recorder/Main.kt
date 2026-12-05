package com.mntzion.recorder

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.mntzion.recorder.core.Status
import com.mntzion.recorder.core.formatDuration
import com.mntzion.recorder.ui.App
import com.mntzion.recorder.ui.AppIcon
import com.mntzion.recorder.win.Hotkeys
import java.awt.Dimension
import kotlinx.coroutines.launch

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

        // Get out of the picture while recording, and come back once it is saved or paused.
        var minimizedByUs by remember { mutableStateOf(false) }
        val capturing = status is Status.Starting || status is Status.Recording
        LaunchedEffect(capturing, status is Status.Idle) {
            if (capturing && !minimizedByUs && state.settings.minimizeWhileRecording) {
                minimizedByUs = true
                windowState.isMinimized = true
            } else if (status is Status.Idle && minimizedByUs) {
                minimizedByUs = false
                windowState.isMinimized = false
                window.toFront()
            }
        }

        App(recorder)
    }
}
