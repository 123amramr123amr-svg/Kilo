package com.personalaiagent.platform

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.personalaiagent.domain.usecase.schedule.RunScheduledPromptUseCase
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent

/**
 * Runs one scheduled prompt.
 *
 * WorkManager (not an alarm) because the work must survive a reboot and must not
 * wake the phone just to fail on a dead network — the request carries a
 * "connected" constraint.
 *
 * Dependencies are pulled through an `@EntryPoint` instead of `@HiltWorker`:
 * one less Gradle dependency, one less manifest change, and the worker stays a
 * plain class that can be reasoned about on its own.
 */
class ScheduleWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val id = inputData.getString(KEY_SCHEDULE_ID) ?: return Result.failure()
        val entry = EntryPointAccessors.fromApplication(applicationContext, ScheduleEntryPoint::class.java)
        entry.runScheduledPrompt().run(id)
        return Result.success()
    }

    companion object {
        const val KEY_SCHEDULE_ID = "schedule_id"
        const val TAG = "scheduled-prompt"

        fun data(id: String) = workDataOf(KEY_SCHEDULE_ID to id)

        fun uniqueName(id: String) = "schedule-$id"
    }
}

@EntryPoint
@InstallIn(SingletonComponent::class)
interface ScheduleEntryPoint {
    fun runScheduledPrompt(): RunScheduledPromptUseCase
}
