package com.mntzion.recorder.video

import java.io.File
import java.util.concurrent.TimeUnit

class Ffmpeg(val executable: File) {
    data class Result(val exitCode: Int, val output: String)

    fun run(args: List<String>, timeoutSeconds: Long = 3600): Result {
        val process = ProcessBuilder(listOf(executable.absolutePath, "-hide_banner") + args)
            .redirectErrorStream(true)
            .start()
        process.outputStream.close()
        val output = StringBuilder()
        val reader = Thread {
            process.inputStream.bufferedReader().forEachLine { synchronized(output) { output.appendLine(it) } }
        }.apply { isDaemon = true; start() }
        if (!process.waitFor(timeoutSeconds, TimeUnit.SECONDS)) {
            process.destroyForcibly()
            return Result(-1, "ffmpeg timed out")
        }
        reader.join(2000)
        return Result(process.exitValue(), synchronized(output) { output.toString() })
    }

    companion object {
        /** Looks beside the app first, then FFMPEG_PATH, then the PATH. */
        fun locate(): Ffmpeg? {
            val resources = System.getProperty("compose.application.resources.dir")
            val candidates = buildList {
                if (resources != null) add(File(resources, "ffmpeg.exe"))
                System.getenv("FFMPEG_PATH")?.let { add(File(it)) }
                System.getenv("PATH").orEmpty().split(File.pathSeparator)
                    .filter { it.isNotBlank() }
                    .forEach { add(File(it, "ffmpeg.exe")) }
            }
            return candidates.firstOrNull { it.isFile }?.let(::Ffmpeg)
        }
    }
}
