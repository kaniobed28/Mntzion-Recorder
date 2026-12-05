package com.mntzion.recorder

import androidx.compose.ui.graphics.ImageBitmap
import com.mntzion.recorder.audio.AudioKind
import com.mntzion.recorder.audio.AudioSource
import com.mntzion.recorder.core.AudioLevels
import com.mntzion.recorder.core.Notice
import com.mntzion.recorder.core.Recorder
import com.mntzion.recorder.core.RecorderSettings
import com.mntzion.recorder.core.RecorderState
import com.mntzion.recorder.core.Recording
import com.mntzion.recorder.core.Region
import com.mntzion.recorder.core.ScreenArea
import com.mntzion.recorder.core.Status
import com.mntzion.recorder.core.formatSize
import com.mntzion.recorder.video.Engine
import com.mntzion.recorder.video.Ffmpeg
import com.mntzion.recorder.video.Probe
import com.mntzion.recorder.video.PreviewStream
import com.mntzion.recorder.video.ScreenSource
import com.mntzion.recorder.video.Session
import com.mntzion.recorder.win.ClickHighlighter
import com.mntzion.recorder.win.Desktops
import com.mntzion.recorder.win.SettingsStore
import java.awt.Desktop
import java.awt.GraphicsEnvironment
import java.io.File
import javax.swing.JFileChooser
import javax.swing.SwingUtilities
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Space that must stay free so a recording can still be saved. */
private const val RESERVE_BYTES = 600L * 1024 * 1024

class DesktopRecorder(private val store: SettingsStore = SettingsStore()) : Recorder {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _state = MutableStateFlow(RecorderState(settings = store.load()))
    override val state: StateFlow<RecorderState> = _state.asStateFlow()
    private val _levels = MutableStateFlow(AudioLevels())
    override val levels: StateFlow<AudioLevels> = _levels.asStateFlow()

    private val systemSource = AudioSource(AudioKind.System)
    private val micSource = AudioSource(AudioKind.Microphone)

    @Volatile private var ffmpeg: Ffmpeg? = null
    @Volatile private var engine: Engine? = null

    private val cameraPreview = PreviewStream()
    override val preview: StateFlow<ImageBitmap?> = cameraPreview.frame
    @Volatile private var windowVisible = true
    private val highlighter = ClickHighlighter()
    override val editor = DesktopEditor(scope, { ffmpeg }, { engine }, ::refreshFiles)

    /** Serialises everything that touches the session. */
    private val control = Mutex()
    private var session: Session? = null
    @Volatile private var countdown: Job? = null

    private val status get() = _state.value.status
    private val settings get() = _state.value.settings

    init {
        applyAudioSources(settings)
        scope.launch { prepare() }
        scope.launch { watch() }
    }

    private fun prepare() {
        refreshFiles()
        val found = Ffmpeg.locate()
        if (found == null) {
            setStatus(Status.Unavailable("ffmpeg.exe was not found. See the README for where to put it."))
            return
        }
        ffmpeg = found
        val working = Probe.engine(found)
        if (working == null) {
            setStatus(Status.Unavailable("This computer's screen could not be captured by ffmpeg."))
            return
        }
        engine = working
        _state.update { it.copy(engine = working.label) }
        loadDevices()
        setStatus(Status.Idle)
    }

    override fun refreshDevices() {
        scope.launch { loadDevices() }
    }

    private fun loadDevices() {
        val cameras = ffmpeg?.let(Probe::cameras).orEmpty()
        val displays = GraphicsEnvironment.getLocalGraphicsEnvironment().screenDevices
            .indices.map { "Display ${it + 1}" }
        refreshWindows()
        _state.update { s ->
            val camera = s.settings.camera?.takeIf { it in cameras } ?: cameras.firstOrNull()
            val display = s.settings.display.coerceIn(0, (displays.size - 1).coerceAtLeast(0))
            s.copy(cameras = cameras, displays = displays, settings = s.settings.copy(camera = camera, display = display))
        }
    }

    override fun updateSettings(change: (RecorderSettings) -> RecorderSettings) {
        if (isRecordingInProgress()) return
        _state.update { it.copy(settings = change(it.settings), previewError = null) }
        cameraPreview.retry()
        applyAudioSources(settings)
        scope.launch {
            store.save(settings)
            refreshFiles()
        }
    }

    private fun applyAudioSources(s: RecorderSettings) {
        if (s.systemAudio) systemSource.start() else systemSource.stop()
        if (s.microphone) micSource.start() else micSource.stop()
    }

    @Synchronized
    override fun toggleRecording() {
        when (status) {
            Status.Idle -> if (countdown?.isActive != true && !control.isLocked && !_state.value.selectingRegion) {
                countdown = scope.launch { begin() }
            }
            // A second press during the countdown cancels it.
            is Status.Countdown -> countdown?.cancel()
            is Status.Recording, is Status.Paused -> scope.launch { control.withLock { end() } }
            else -> Unit
        }
    }

    private suspend fun begin() {
        val chosen = settings
        val problem = problemWith(chosen)
        if (problem != null) {
            notify(problem, isError = true)
            return
        }
        _state.update { it.copy(notice = null) }
        try {
            for (left in chosen.countdownSeconds downTo 1) {
                setStatus(Status.Countdown(left))
                delay(1000)
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            setStatus(Status.Idle)
            throw e
        }
        control.withLock {
            setStatus(Status.Starting)
            // Only one program can have the camera, so the preview has to let go of it first.
            syncPreview()
            runCatching {
                val new = Session(
                    ffmpeg!!, engine!!, chosen,
                    systemSource.takeIf { chosen.systemAudio },
                    micSource.takeIf { chosen.microphone },
                    screenSource(chosen),
                )
                try {
                    new.startSegment()
                } catch (e: Exception) {
                    new.discard()
                    throw e
                }
                new
            }
                .onSuccess {
                    session = it
                    setStatus(Status.Recording(0))
                }
                .onFailure {
                    notify("Recording could not start.\n${it.message}", isError = true)
                    setStatus(Status.Idle)
                }
        }
    }

    /** Where the picture comes from. A chosen window is brought up, since a minimised one has no picture. */
    private fun screenSource(s: RecorderSettings): ScreenSource {
        val (width, height) = Desktops.displaySize(s.display)
        if (!s.mode.usesScreen) return ScreenSource.Display(s.display, width, height)
        return when (s.area) {
            ScreenArea.Full -> ScreenSource.Display(s.display, width, height)
            ScreenArea.Region -> {
                val r = Desktops.fit(requireNotNull(s.region), width, height)
                ScreenSource.Display(s.display, r.width, r.height, r)
            }
            ScreenArea.Window -> {
                val handle = requireNotNull(s.window).handle
                Desktops.bringUp(handle)
                val size = Desktops.windowSize(handle) ?: error("That window is no longer open.")
                ScreenSource.Window(handle, size.first, size.second)
            }
        }
    }

    private fun problemWith(s: RecorderSettings): String? {
        if (s.mode.usesCamera && s.camera == null) return "No camera was found. Connect one, then press Rescan cameras."
        if (s.mode.usesScreen && s.area == ScreenArea.Region && s.region == null) return "Select the area to record first."
        if (s.mode.usesScreen && s.area == ScreenArea.Window && s.window?.let { Desktops.isOpen(it.handle) } != true) {
            return "Choose a window to record. If it was closed and opened again, press Refresh list."
        }
        val dir = File(s.outputDir)
        if (!dir.isDirectory && !dir.mkdirs()) return "The save folder cannot be created: ${s.outputDir}"
        if (dir.usableSpace < RESERVE_BYTES * 2) {
            return "Only ${formatSize(dir.usableSpace)} free on that drive. Free some space or choose another folder."
        }
        return null
    }

    override fun togglePause() {
        scope.launch {
            if (control.isLocked && status !is Status.Recording && status !is Status.Paused) return@launch
            control.withLock {
                val current = session ?: return@withLock
                when (status) {
                    is Status.Recording -> {
                        current.endSegment()
                        setStatus(Status.Paused(current.elapsedMs))
                    }
                    is Status.Paused -> {
                        setStatus(Status.Starting)
                        syncPreview()
                        runCatching { current.startSegment() }
                            .onSuccess { setStatus(Status.Recording(current.elapsedMs)) }
                            .onFailure {
                                notify("Could not resume.\n${it.message}", isError = true)
                                setStatus(Status.Paused(current.elapsedMs))
                            }
                    }
                    else -> Unit
                }
            }
        }
    }

    /** Must be called while holding [control]. */
    private fun end(reason: String? = null) {
        val current = session ?: return
        setStatus(Status.Saving)
        runCatching { current.finish() }
            .onSuccess { file ->
                val saved = "Saved ${file.name}"
                notify(if (reason == null) saved else "$reason\n$saved", isError = reason != null)
            }
            .onFailure { notify(listOfNotNull(reason, it.message).joinToString("\n"), isError = true) }
        session = null
        refreshFiles()
        setStatus(Status.Idle)
    }

    private suspend fun watch() {
        var tick = 0
        while (scope.isActive) {
            _levels.value = AudioLevels(
                system = systemSource.peak,
                microphone = micSource.peak,
                systemError = systemSource.error,
                microphoneError = micSource.error,
            )
            _state.update { it.copy(systemDevice = systemSource.deviceName, micDevice = micSource.deviceName) }
            highlighter.setActive(shouldHighlight())
            if (tick % 4 == 0) syncPreview()
            if (tick % 4 == 0 && control.tryLock()) {
                try {
                    superviseRecording()
                } finally {
                    control.unlock()
                }
            }
            tick++
            delay(60)
        }
    }

    private fun superviseRecording() {
        val current = session ?: return
        if (status !is Status.Recording) return
        val failure = current.failure()
        val free = File(settings.outputDir).usableSpace
        when {
            failure != null -> end("The capture stopped unexpectedly.\n$failure")
            // Saving needs room for a second copy of what has been recorded.
            free < RESERVE_BYTES + current.bytes * 3 / 2 -> end("Stopped because the drive is almost full.")
            else -> setStatus(Status.Recording(current.elapsedMs))
        }
    }

    private fun shouldHighlight(): Boolean {
        val s = settings
        return status is Status.Recording && s.highlightClicks && s.mode.usesScreen && s.area != ScreenArea.Window
    }

    /** Runs the camera preview exactly while it can be seen and nothing else needs the camera. */
    @Synchronized
    private fun syncPreview() {
        val s = settings
        val wanted = (status is Status.Idle || status is Status.Countdown) &&
            s.mode.usesCamera && s.cameraPreview && windowVisible && editor.state.value == null
        cameraPreview.show(ffmpeg, s.camera.takeIf { wanted })
        val error = cameraPreview.error
        if (error != _state.value.previewError) _state.update { it.copy(previewError = error) }
    }

    fun setWindowVisible(visible: Boolean) {
        windowVisible = visible
    }

    /** Saves any recording in progress and releases the audio devices. */
    suspend fun shutdown() = withContext(Dispatchers.IO) {
        countdown?.cancelAndJoin()
        control.withLock { if (session != null) end() }
        editor.close()
        windowVisible = false
        syncPreview()
        highlighter.setActive(false)
        store.save(settings)
        systemSource.stop()
        micSource.stop()
    }

    fun setHotkeysAvailable(available: Boolean) = _state.update { it.copy(hotkeys = available) }

    override fun chooseOutputFolder() {
        SwingUtilities.invokeLater {
            val chooser = JFileChooser(settings.outputDir).apply {
                dialogTitle = "Save recordings in"
                fileSelectionMode = JFileChooser.DIRECTORIES_ONLY
            }
            if (chooser.showOpenDialog(null) == JFileChooser.APPROVE_OPTION) {
                updateSettings { it.copy(outputDir = chooser.selectedFile.absolutePath) }
            }
        }
    }

    override fun openOutputFolder() {
        scope.launch {
            val dir = File(settings.outputDir).apply { mkdirs() }
            runCatching { Desktop.getDesktop().open(dir) }
        }
    }

    override fun play(recording: Recording) {
        scope.launch {
            runCatching { Desktop.getDesktop().open(File(recording.path)) }
                .onFailure { notify("Could not open ${recording.name}", isError = true) }
        }
    }

    override fun reveal(recording: Recording) {
        scope.launch { runCatching { ProcessBuilder("explorer.exe", "/select,", recording.path).start() } }
    }

    override fun rename(recording: Recording, newName: String) {
        scope.launch {
            RecordingFiles.rename(File(recording.path), newName).onFailure { notify(it.message.orEmpty(), isError = true) }
            refreshFiles()
        }
    }

    override fun delete(recording: Recording) {
        scope.launch {
            RecordingFiles.recycle(File(recording.path)).onFailure { notify(it.message.orEmpty(), isError = true) }
            refreshFiles()
        }
    }

    override fun refreshWindows() {
        val windows = runCatching { Desktops.windows() }.getOrDefault(emptyList())
        _state.update { s ->
            val chosen = s.settings.window?.let { old ->
                windows.find { it.handle == old.handle } ?: windows.find { it.title == old.title }
            }
            s.copy(windows = windows, settings = s.settings.copy(window = chosen ?: s.settings.window?.copy(handle = 0)))
        }
    }

    override fun startRegionSelection() {
        if (!isRecordingInProgress()) _state.update { it.copy(selectingRegion = true) }
    }

    override fun finishRegionSelection(region: Region?) {
        _state.update { it.copy(selectingRegion = false) }
        if (region != null) updateSettings { it.copy(area = ScreenArea.Region, region = region) }
    }

    override fun dismissNotice() = _state.update { it.copy(notice = null) }

    private fun refreshFiles() {
        val dir = File(settings.outputDir)
        val files = dir.listFiles { f -> f.isFile && f.extension.equals("mp4", ignoreCase = true) }
            .orEmpty()
            .sortedByDescending { it.lastModified() }
            .take(30)
            .map { Recording(it.absolutePath, it.name, it.length(), it.lastModified()) }
        val existing = generateSequence(dir.absoluteFile) { it.parentFile }.firstOrNull { it.exists() }
        _state.update { it.copy(recordings = files, freeBytes = existing?.usableSpace ?: 0) }
    }

    private fun setStatus(new: Status) = _state.update { it.copy(status = new) }

    private fun notify(text: String, isError: Boolean) = _state.update { it.copy(notice = Notice(text, isError)) }

    private fun isRecordingInProgress() = when (status) {
        is Status.Countdown, Status.Starting, is Status.Recording, is Status.Paused, Status.Saving -> true
        else -> false
    }
}
