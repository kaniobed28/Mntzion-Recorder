package com.mntzion.recorder

import androidx.compose.ui.graphics.ImageBitmap
import com.mntzion.recorder.core.Editor
import com.mntzion.recorder.core.EditorState
import com.mntzion.recorder.core.Notice
import com.mntzion.recorder.core.Recording
import com.mntzion.recorder.core.VerticalFraming
import com.mntzion.recorder.video.Commands
import com.mntzion.recorder.video.Encoder
import com.mntzion.recorder.video.Engine
import com.mntzion.recorder.video.Ffmpeg
import com.mntzion.recorder.video.loadImage
import java.io.File
import java.util.Locale
import kotlin.concurrent.thread
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

private const val SHORTEST_MS = 500L
private const val FILMSTRIP_FRAMES = 10

class DesktopEditor(
    private val scope: CoroutineScope,
    private val ffmpeg: () -> Ffmpeg?,
    private val engine: () -> Engine?,
    private val onSaved: () -> Unit,
) : Editor {
    private val _state = MutableStateFlow<EditorState?>(null)
    override val state: StateFlow<EditorState?> = _state.asStateFlow()

    private var loading: Job? = null
    private var framing: Job? = null
    @Volatile private var export: Process? = null
    @Volatile private var cancelled = false

    @Synchronized
    override fun open(recording: Recording) {
        close()
        _state.value = EditorState(recording)
        loading = scope.launch {
            val tool = ffmpeg() ?: return@launch
            val file = File(recording.path)
            val duration = Commands.parseDuration(tool.run(listOf("-i", file.absolutePath), 30).output)
            if (duration == null || duration < SHORTEST_MS) {
                change(recording) { it.copy(notice = Notice("This file cannot be opened for editing.", isError = true)) }
                return@launch
            }
            change(recording) { it.copy(durationMs = duration, endMs = duration) }
            showEnds(recording, 0, duration, duration)
            val strip = mutableListOf<ImageBitmap>()
            for (i in 0 until FILMSTRIP_FRAMES) {
                ensureActive()
                frameAt(file, duration * (2 * i + 1) / (2 * FILMSTRIP_FRAMES), 160)?.let { strip += it }
                change(recording) { it.copy(filmstrip = strip.toList()) }
            }
        }
    }

    @Synchronized
    override fun close() {
        cancel()
        loading?.cancel()
        framing?.cancel()
        _state.value = null
    }

    @Synchronized
    override fun setRange(startMs: Long, endMs: Long) {
        val current = _state.value ?: return
        val length = current.durationMs
        if (length < SHORTEST_MS || current.progress != null) return
        var start = startMs.coerceIn(0, length - SHORTEST_MS)
        var end = endMs.coerceIn(SHORTEST_MS, length)
        // Whichever end is being moved stops short of the other.
        if (end - start < SHORTEST_MS) {
            if (startMs != current.startMs) start = end - SHORTEST_MS else end = start + SHORTEST_MS
        }
        if (start == current.startMs && end == current.endMs) return
        _state.value = current.copy(startMs = start, endMs = end, notice = null)
        framing?.cancel()
        framing = scope.launch {
            delay(120)
            showEnds(current.recording, start, end, length)
        }
    }

    private fun showEnds(recording: Recording, start: Long, end: Long, length: Long) {
        val file = File(recording.path)
        val first = frameAt(file, start, 640)
        change(recording) { if (it.startMs == start) it.copy(startFrame = first) else it }
        // There is no picture at the very end of a file, so step back a little.
        val last = frameAt(file, minOf(end, length - 150).coerceAtLeast(0), 640)
        change(recording) { if (it.endMs == end) it.copy(endFrame = last) else it }
    }

    private fun frameAt(file: File, ms: Long, width: Int): ImageBitmap? {
        val tool = ffmpeg() ?: return null
        val picture = File.createTempFile("mntzion-frame", ".png")
        return try {
            val at = String.format(Locale.ROOT, "%.3f", ms / 1000.0)
            tool.run(
                listOf("-loglevel", "error", "-y", "-ss", at, "-i", file.absolutePath) +
                    listOf("-frames:v", "1", "-vf", "scale=$width:-2", picture.absolutePath),
                timeoutSeconds = 30,
            )
            if (picture.length() > 0) runCatching { loadImage(picture) }.getOrNull() else null
        } finally {
            picture.delete()
        }
    }

    override fun setFraming(framing: VerticalFraming) {
        _state.update { it?.copy(framing = framing) }
    }

    override fun setCropPosition(position: Float) {
        _state.update { it?.copy(cropPosition = position.coerceIn(0f, 1f)) }
    }

    override fun saveTrimmed() = save("trimmed") { s, input, encoder, output ->
        Commands.trim(input, s.startMs / 1000.0, s.selectedMs / 1000.0, encoder, output)
    }

    override fun saveVertical() = save("vertical") { s, input, encoder, output ->
        Commands.vertical(input, s.startMs / 1000.0, s.selectedMs / 1000.0, s.framing, s.cropPosition, encoder, output)
    }

    @Synchronized
    private fun save(suffix: String, command: (EditorState, File, Encoder, File) -> List<String>) {
        val chosen = _state.value ?: return
        if (chosen.progress != null || chosen.durationMs == 0L) return
        val tool = ffmpeg() ?: return
        val encoder = engine()?.encoder ?: return
        val input = File(chosen.recording.path)
        val output = RecordingFiles.freeName(input.parentFile, "${input.nameWithoutExtension} ($suffix)")
        // Written under another name, so a half finished file never shows up as a recording.
        val partial = File(output.parentFile, output.name + ".partial")
        cancelled = false
        _state.value = chosen.copy(progress = 0f, notice = null)
        scope.launch {
            val result = runCatching {
                run(tool, command(chosen, input, encoder, partial), chosen.selectedMs) { done ->
                    change(chosen.recording) { it.copy(progress = done) }
                }
                check(partial.renameTo(output)) { "The finished file could not be renamed." }
                output
            }
            partial.delete()
            val notice = result.fold(
                onSuccess = { Notice("Saved ${it.name}", isError = false) },
                onFailure = { if (cancelled) null else Notice("Could not save.\n${it.message}", isError = true) },
            )
            change(chosen.recording) { it.copy(progress = null, notice = notice) }
            onSaved()
        }
    }

    private fun run(tool: Ffmpeg, args: List<String>, lengthMs: Long, progress: (Float) -> Unit) {
        val process = synchronized(this) {
            check(!cancelled) { "Cancelled" }
            ProcessBuilder(listOf(tool.executable.absolutePath, "-hide_banner") + args).start().also { export = it }
        }
        val errors = StringBuilder()
        val reader = thread(isDaemon = true) {
            process.errorStream.bufferedReader().forEachLine { synchronized(errors) { errors.appendLine(it) } }
        }
        process.inputStream.bufferedReader().forEachLine { line ->
            if (line.startsWith("out_time_us=")) {
                line.substringAfter('=').toLongOrNull()?.let { progress((it / 1000f / lengthMs).coerceIn(0f, 1f)) }
            }
        }
        val code = process.waitFor()
        reader.join(2000)
        export = null
        check(code == 0) { synchronized(errors) { errors.toString().takeLast(500) } }
    }

    @Synchronized
    override fun cancel() {
        cancelled = true
        export?.let {
            it.destroyForcibly()
            it.waitFor()
        }
    }

    private fun change(recording: Recording, update: (EditorState) -> EditorState) {
        _state.update { if (it?.recording == recording) update(it) else it }
    }
}
