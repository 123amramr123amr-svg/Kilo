package com.personalaiagent.platform

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import com.personalaiagent.core.SchedulePlanner
import com.personalaiagent.domain.model.Schedule
import com.personalaiagent.domain.repository.ScheduleRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.LocalDateTime
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Keeps WorkManager in step with the saved schedules.
 *
 * One-time work that re-arms itself after each run, rather than a periodic
 * request: `PeriodicWorkRequest` drifts and its minimum interval is 15 minutes,
 * so "every day at 08:00" could quietly become 08:20 tomorrow.
 */
@Singleton
class ScheduleCoordinator @Inject constructor(
    @ApplicationContext private val context: Context,
    private val repository: ScheduleRepository,
) : ScheduleArmer {

    override fun arm(schedule: Schedule) {
        if (!schedule.enabled) {
            cancel(schedule.id)
            return
        }
        val delay = SchedulePlanner.delayMillis(schedule.hour, schedule.minute, LocalDateTime.now())
        val request = OneTimeWorkRequestBuilder<ScheduleWorker>()
            .setInitialDelay(delay, TimeUnit.MILLISECONDS)
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build(),
            )
            .setInputData(ScheduleWorker.data(schedule.id))
            .addTag(ScheduleWorker.TAG)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(
            ScheduleWorker.uniqueName(schedule.id),
            ExistingWorkPolicy.REPLACE,
            request,
        )
    }

    override fun cancel(id: String) {
        WorkManager.getInstance(context).cancelUniqueWork(ScheduleWorker.uniqueName(id))
    }

    /** After a restore, or when the app starts: every enabled row gets its next run. */
    override suspend fun rearmAll() {
        repository.enabled().forEach { arm(it) }
    }
}
