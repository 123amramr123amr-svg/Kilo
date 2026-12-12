package com.personalaiagent.core

import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * "Every morning at eight" has three ways to go wrong: running twice, running a
 * day late, and drifting. These pin all three down.
 */
class SchedulePlannerTest {

    private val now = LocalDateTime.of(2026, 3, 14, 7, 30)

    @Test
    fun `a time later today stays today`() {
        assertEquals(
            LocalDateTime.of(2026, 3, 14, 8, 0),
            SchedulePlanner.nextRun(hour = 8, minute = 0, now = now),
        )
    }

    @Test
    fun `a time already gone today becomes tomorrow`() {
        assertEquals(
            LocalDateTime.of(2026, 3, 15, 6, 0),
            SchedulePlanner.nextRun(hour = 6, minute = 0, now = now),
        )
    }

    @Test
    fun `the exact current minute is tomorrow, never today`() {
        // Otherwise a run finishing at 08:00 would re-arm for 08:00 and fire again.
        assertEquals(
            LocalDateTime.of(2026, 3, 15, 7, 30),
            SchedulePlanner.nextRun(hour = 7, minute = 30, now = now),
        )
    }

    @Test
    fun `midnight rolls to the next day`() {
        assertEquals(
            LocalDateTime.of(2026, 3, 15, 0, 0),
            SchedulePlanner.nextRun(hour = 0, minute = 0, now = now),
        )
    }

    @Test
    fun `the delay is positive and lands on the target minute`() {
        val delay = SchedulePlanner.delayMillis(hour = 8, minute = 0, now = now)
        assertEquals(30 * 60 * 1000L, delay)
        assertTrue(SchedulePlanner.delayMillis(hour = 7, minute = 30, now = now) > 0)
    }

    @Test
    fun `out-of-range times are clamped, not crashed on`() {
        assertEquals("23:59", SchedulePlanner.label(hour = 99, minute = 99))
        assertEquals("00:00", SchedulePlanner.label(hour = -1, minute = -1))
    }
}
