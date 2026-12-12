package com.personalaiagent.domain.usecase.schedule

import com.personalaiagent.core.TimeProvider
import com.personalaiagent.domain.model.Schedule
import com.personalaiagent.domain.repository.ScheduleRepository
import com.personalaiagent.platform.RunNotifier
import com.personalaiagent.platform.ScheduleArmer
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private class FakeScheduleRepository(seed: List<Schedule>) : ScheduleRepository {
    private val rows = MutableStateFlow(seed.associateBy { it.id })
    val runs = mutableListOf<Pair<Long, String>>()

    override fun observeAll(): Flow<List<Schedule>> = rows.map { it.values.toList() }

    override suspend fun get(id: String): Schedule? = rows.value[id]

    override suspend fun enabled(): List<Schedule> = rows.value.values.filter { it.enabled }

    override suspend fun save(schedule: Schedule) {
        rows.value = rows.value + (schedule.id to schedule)
    }

    override suspend fun delete(id: String) {
        rows.value = rows.value - id
    }

    override suspend fun setEnabled(id: String, enabled: Boolean) {
        rows.value[id]?.let { rows.value = rows.value + (id to it.copy(enabled = enabled)) }
    }

    override suspend fun markRun(id: String, at: Long, status: String) {
        runs += at to status
        rows.value[id]?.let {
            rows.value = rows.value + (id to it.copy(lastRunAt = at, lastStatus = status))
        }
    }

    override suspend fun clear() {
        rows.value = emptyMap()
    }
}

private class FakeArmer : ScheduleArmer {
    val armed = mutableListOf<String>()
    val cancelled = mutableListOf<String>()

    override fun arm(schedule: Schedule) {
        armed += schedule.id
    }

    override fun cancel(id: String) {
        cancelled += id
    }

    override suspend fun rearmAll() = Unit
}

private class FakeNotifier : RunNotifier {
    val events = mutableListOf<String>()

    override fun answerReady() {
        events += "answer"
    }

    override fun runFailed() {
        events += "failed"
    }

    override fun scheduledFinished(succeeded: Boolean, scheduleTitle: String) {
        events += "schedule:$succeeded:$scheduleTitle"
    }
}

/**
 * The scheduled run is the one path nobody watches happen, so every branch is
 * pinned: success, failure, disabled, and deleted-while-running.
 */
class RunScheduledPromptUseCaseTest {

    private val schedule = Schedule(
        id = "s1",
        title = "ملخص الصباح",
        prompt = "لخّص أخبار التقنية",
        hour = 8,
        minute = 0,
    )

    private fun useCase(
        repo: FakeScheduleRepository,
        armer: FakeArmer,
        notifier: FakeNotifier,
        ok: Boolean,
    ): RunScheduledPromptUseCase = RunScheduledPromptUseCase(
        schedules = repo,
        runner = object : ScheduledRun {
            override suspend fun run(prompt: String): Boolean = ok
        },
        coordinator = armer,
        notifier = notifier,
        time = TimeProvider { 1_000L },
    )

    @Test
    fun `a successful run is recorded, announced and re-armed for tomorrow`() = runTest {
        val repo = FakeScheduleRepository(listOf(schedule))
        val armer = FakeArmer()
        val notifier = FakeNotifier()

        useCase(repo, armer, notifier, ok = true).run("s1")

        assertEquals(listOf(1_000L to Schedule.STATUS_DONE), repo.runs)
        assertEquals(listOf("schedule:true:ملخص الصباح"), notifier.events)
        assertEquals(listOf("s1"), armer.armed)
    }

    @Test
    fun `a failed run is recorded as failed and still re-armed`() = runTest {
        val repo = FakeScheduleRepository(listOf(schedule))
        val armer = FakeArmer()
        val notifier = FakeNotifier()

        useCase(repo, armer, notifier, ok = false).run("s1")

        assertEquals(listOf(1_000L to Schedule.STATUS_FAILED), repo.runs)
        assertEquals(listOf("schedule:false:ملخص الصباح"), notifier.events)
        assertEquals(listOf("s1"), armer.armed)
    }

    @Test
    fun `a disabled schedule is cancelled instead of run`() = runTest {
        val repo = FakeScheduleRepository(listOf(schedule.copy(enabled = false)))
        val armer = FakeArmer()
        val notifier = FakeNotifier()

        useCase(repo, armer, notifier, ok = true).run("s1")

        assertTrue(repo.runs.isEmpty())
        assertTrue(notifier.events.isEmpty())
        assertEquals(listOf("s1"), armer.cancelled)
    }

    @Test
    fun `a schedule deleted mid-run is not re-armed`() = runTest {
        val repo = FakeScheduleRepository(listOf(schedule))
        val armer = FakeArmer()
        // The runner deletes the row the way the UI would while the job is going.
        val runner = object : ScheduledRun {
            override suspend fun run(prompt: String): Boolean {
                repo.delete("s1")
                return true
            }
        }
        RunScheduledPromptUseCase(
            schedules = repo,
            runner = runner,
            coordinator = armer,
            notifier = FakeNotifier(),
            time = TimeProvider { 5L },
        ).run("s1")

        assertTrue(armer.armed.isEmpty())
        assertNull(repo.get("s1"))
    }
}
