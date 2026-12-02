package com.personalaiagent.platform

import com.personalaiagent.domain.model.Schedule

/**
 * The seam between "a schedule exists" and "WorkManager will actually wake up".
 *
 * An interface so the run pipeline can be tested on the JVM without a Context,
 * and so there is exactly one place that touches WorkManager.
 */
interface ScheduleArmer {
    fun arm(schedule: Schedule)
    fun cancel(id: String)
    suspend fun rearmAll()
}
