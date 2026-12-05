package com.mntzion.recorder

import java.awt.Desktop
import java.io.File
import java.nio.file.Files

/** Renaming and removing finished videos. */
object RecordingFiles {
    /** Turns what was typed into a usable Windows file name, or null if nothing is left of it. */
    fun cleanName(typed: String): String? = typed
        .replace(Regex("""[\\/:*?"<>|\u0000-\u001F]"""), " ")
        .trim()
        .removeSuffix(".mp4")
        .trim()
        .trimEnd('.', ' ')
        .take(150)
        .ifEmpty { null }

    fun rename(file: File, typed: String): Result<File> = runCatching {
        val name = cleanName(typed) ?: error("That name cannot be used.")
        val target = File(file.parentFile, "$name.mp4")
        if (target.name == file.name) return@runCatching file
        val onlyCaseChanged = target.name.equals(file.name, ignoreCase = true)
        check(onlyCaseChanged || !target.exists()) { "There is already a recording called $name." }
        runCatching { Files.move(file.toPath(), target.toPath()) }
            .onFailure { error("Could not rename it. Close any program that is playing the video.") }
        target
    }

    fun recycle(file: File): Result<Unit> = runCatching {
        check(Desktop.getDesktop().moveToTrash(file)) {
            "Could not delete it. Close any program that is playing the video."
        }
    }

    /** "name.mp4", or "name 2.mp4" and so on if that is taken. */
    fun freeName(dir: File, name: String): File =
        generateSequence(1) { it + 1 }
            .map { File(dir, if (it == 1) "$name.mp4" else "$name $it.mp4") }
            .first { !it.exists() }
}
