package com.personalaiagent.domain.usecase.schedule

import com.personalaiagent.core.TimeProvider
import com.personalaiagent.domain.model.Schedule
import com.personalaiagent.domain.repository.ScheduleRepository
import com.personalaiagent.platform.RunNotifier
import com.personalaiagent.platform.ScheduleArmer
import javax.inject.Inject

/**
 * One scheduled prompt, end to end: run it as a normal chat (so the answer lands
 * in history like any other), record the outcome, tell the user, and arm tomorrow.
 *
 * The run goes through [ScheduledRun], which is the same chat pipeline as a typed
 * message — same provider, model, memory and error handling. A scheduled task is
 * not a second, weaker path.
 */
class RunScheduledPromptUseCase @Inject constructor(
    private val schedules: ScheduleRepository,
    private val runner: ScheduledRun,
    private val coordinator: ScheduleArmer,
    private val notifier: RunNotifier,
    private val time: TimeProvider,
) {

    suspend fun run(id: String) {
        val schedule = schedules.get(id) ?: return
        if (!schedule.enabled) {
            coordinator.cancel(id)
            return
        }

        val ok = runCatching { runner.run(schedule.prompt) }.getOrDefault(false)
        schedules.markRun(
            id = id,
            at = time.now(),
            status = if (ok) Schedule.STATUS_DONE else Schedule.STATUS_FAILED,
        )
        notifier.scheduledFinished(succeeded = ok, scheduleTitle = schedule.title)
        // Chain to the next occurrence. Re-reading the row is deliberate: the user
        // may have disabled it while this run was going.
        schedules.get(id)?.let { latest -> if (latest.enabled) coordinator.arm(latest) }
    }
}
