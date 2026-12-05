package com.mntzion.recorder

import com.mntzion.recorder.core.TimelineAligner
import com.mntzion.recorder.core.formatDuration
import com.mntzion.recorder.core.formatSize
import kotlin.test.Test
import kotlin.test.assertEquals

class TimelineAlignerTest {
    private val rate = 48_000
    private fun ms(v: Long) = v * 1_000_000
    private fun aligner() = TimelineAligner(rate, startNanos = 0)

    @Test
    fun steadyPacketsAreWrittenUnchanged() {
        val a = aligner()
        for (i in 1..500L) {
            assertEquals(TimelineAligner.Plan(0, 0, 480), a.onPacket(ms(i * 10), 480))
        }
        assertEquals(5L * rate, a.framesWritten)
    }

    @Test
    fun silenceWhileNothingPlaysKeepsTheTimeline() {
        val a = aligner()
        // Nothing for two seconds, then sound resumes.
        assertEquals(rate * 18L / 10, a.onIdle(ms(2000)))
        val plan = a.onPacket(ms(2010), 480)
        assertEquals(rate / 5L, plan.silence)
        assertEquals(rate * 201L / 100, a.framesWritten)
    }

    @Test
    fun surplusAudioFromAFastClockIsDropped() {
        val a = aligner()
        a.onPacket(ms(1000), rate)
        val plan = a.onPacket(ms(1000), rate / 2)
        assertEquals(rate / 2, plan.skip)
        assertEquals(0, plan.take)
    }

    @Test
    fun audioCapturedBeforeTheStartIsTrimmed() {
        val plan = aligner().onPacket(ms(5), 480)
        assertEquals(240, plan.skip)
        assertEquals(240, plan.take)
    }

    @Test
    fun closingPadsToTheStopTime() {
        val a = aligner()
        a.onClose(ms(3000))
        assertEquals(rate * 3L, a.framesWritten)
    }

    @Test
    fun formatting() {
        assertEquals("00:07", formatDuration(7_400))
        assertEquals("1:02:03", formatDuration(3_723_000))
        assertEquals("1.5 MB", formatSize(1_572_864))
    }
}
