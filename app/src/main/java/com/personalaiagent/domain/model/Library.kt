package com.personalaiagent.domain.model

import java.util.Locale

/** A saved instruction the user reuses instead of retyping it. */
data class Prompt(
    val id: String,
    val title: String,
    val body: String,
    val createdAt: Long,
)

/**
 * A prompt that runs by itself once a day.
 *
 * [hour]/[minute] are wall-clock values on purpose: "8 in the morning" stays 8
 * across time zones and daylight saving, which is what a person means.
 */
data class Schedule(
    val id: String,
    val title: String,
    val prompt: String,
    val hour: Int,
    val minute: Int,
    val enabled: Boolean = true,
    val lastRunAt: Long? = null,
    val lastStatus: String? = null,
) {
    /** Latin digits on purpose: the rest of the app prints numbers the same way. */
    val timeLabel: String
        get() = String.format(Locale.US, "%02d:%02d", hour.coerceIn(0, 23), minute.coerceIn(0, 59))

    companion object {
        const val MAX_TITLE = 60
        const val MAX_PROMPT = 4_000
        const val STATUS_DONE = "done"
        const val STATUS_FAILED = "failed"
    }
}
