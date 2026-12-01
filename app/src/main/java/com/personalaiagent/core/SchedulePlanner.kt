package com.personalaiagent.core

import java.time.Duration
import java.time.LocalDateTime

/**
 * When a daily schedule should run next.
 *
 * Pure, so the awkward cases are tested instead of guessed: a time that has
 * already passed today, a time one minute from now, and midnight exactly.
 */
object SchedulePlanner {

    /**
     * The next time [hour]:[minute] occurs strictly in the future.
     *
     * "Strictly" matters: a schedule that fires at 08:00 must chain to tomorrow's
     * 08:00, not re-arm for *this* 08:00 and run again a second later.
     */
    fun nextRun(hour: Int, minute: Int, now: LocalDateTime): LocalDateTime {
        val h = hour.coerceIn(0, 23)
        val m = minute.coerceIn(0, 59)
        val today = now.toLocalDate().atTime(h, m)
        return if (today.isAfter(now)) today else today.plusDays(1)
    }

    fun delayMillis(hour: Int, minute: Int, now: LocalDateTime): Long =
        Duration.between(now, nextRun(hour, minute, now)).toMillis().coerceAtLeast(1_000L)

    /** "08:05" — the label the schedule list and the notification use. */
    fun label(hour: Int, minute: Int): String =
        String.format(java.util.Locale.US, "%02d:%02d", hour.coerceIn(0, 23), minute.coerceIn(0, 59))
}
