package com.mntzion.recorder.core

/**
 * Keeps an audio track in step with the wall clock.
 *
 * Windows delivers no system-sound packets at all while nothing is playing, and sound card clocks
 * drift against the system clock. Without correction either one would slide the audio out of sync
 * with the video, so gaps are filled with silence and surplus audio is dropped.
 */
class TimelineAligner(
    private val sampleRate: Int,
    private val startNanos: Long,
    gapToleranceMs: Int = 60,
    surplusToleranceMs: Int = 300,
    idleSlackMs: Int = 200,
) {
    private val gapTolerance = framesFor(gapToleranceMs)
    private val surplusTolerance = framesFor(surplusToleranceMs)
    private val idleSlack = framesFor(idleSlackMs)

    var framesWritten = 0L
        private set

    data class Plan(val silence: Long, val skip: Int, val take: Int)

    /** Decides what to write for a packet of [frames] whose last frame was captured at [endNanos]. */
    fun onPacket(endNanos: Long, frames: Int): Plan {
        val packetStart = positionAt(endNanos) - frames
        val drift = packetStart - framesWritten
        val silence = if (drift > gapTolerance) drift else 0L
        val skip = when {
            // Audio from before the track began.
            packetStart < 0 && framesWritten == 0L -> minOf(-packetStart, frames.toLong()).toInt()
            -drift > surplusTolerance -> minOf(-drift, frames.toLong()).toInt()
            else -> 0
        }
        val take = frames - skip
        framesWritten += silence + take
        return Plan(silence, skip, take)
    }

    /** Silence to write when no packet is waiting. */
    fun onIdle(nowNanos: Long): Long {
        val silence = (positionAt(nowNanos) - idleSlack - framesWritten).coerceAtLeast(0)
        framesWritten += silence
        return silence
    }

    /** Silence needed to bring the track right up to [nowNanos] when it is closed. */
    fun onClose(nowNanos: Long): Long {
        val silence = (positionAt(nowNanos) - framesWritten).coerceAtLeast(0)
        framesWritten += silence
        return silence
    }

    private fun positionAt(nanos: Long) = (nanos - startNanos) / 1_000 * sampleRate / 1_000_000

    private fun framesFor(ms: Int) = sampleRate.toLong() * ms / 1000
}
