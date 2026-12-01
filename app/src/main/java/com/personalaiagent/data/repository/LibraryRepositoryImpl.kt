package com.personalaiagent.data.repository

import com.personalaiagent.data.local.PromptDao
import com.personalaiagent.data.local.PromptEntity
import com.personalaiagent.data.local.ScheduleDao
import com.personalaiagent.data.local.ScheduleEntity
import com.personalaiagent.domain.model.Prompt
import com.personalaiagent.domain.model.Schedule
import com.personalaiagent.domain.repository.PromptRepository
import com.personalaiagent.domain.repository.ScheduleRepository
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

@Singleton
class PromptRepositoryImpl @Inject constructor(
    private val dao: PromptDao,
) : PromptRepository {

    override fun observeAll(): Flow<List<Prompt>> = dao.observeAll().map { rows -> rows.map { it.toModel() } }

    override suspend fun all(): List<Prompt> = dao.getAll().map { it.toModel() }

    override suspend fun save(prompt: Prompt) = dao.upsert(prompt.toEntity())

    override suspend fun delete(id: String) = dao.delete(id)

    override suspend fun clear() = dao.clear()

    private fun PromptEntity.toModel() = Prompt(id = id, title = title, body = body, createdAt = createdAt)

    private fun Prompt.toEntity() = PromptEntity(id = id, title = title, body = body, createdAt = createdAt)
}

@Singleton
class ScheduleRepositoryImpl @Inject constructor(
    private val dao: ScheduleDao,
) : ScheduleRepository {

    override fun observeAll(): Flow<List<Schedule>> = dao.observeAll().map { rows -> rows.map { it.toModel() } }

    override suspend fun get(id: String): Schedule? = dao.get(id)?.toModel()

    override suspend fun enabled(): List<Schedule> = dao.getAllEnabled().map { it.toModel() }

    override suspend fun save(schedule: Schedule) = dao.upsert(schedule.toEntity())

    override suspend fun delete(id: String) = dao.delete(id)

    override suspend fun setEnabled(id: String, enabled: Boolean) = dao.setEnabled(id, enabled)

    override suspend fun markRun(id: String, at: Long, status: String) = dao.markRun(id, at, status)

    override suspend fun clear() = dao.clear()

    private fun ScheduleEntity.toModel() = Schedule(
        id = id,
        title = title,
        prompt = prompt,
        hour = hour,
        minute = minute,
        enabled = enabled,
        lastRunAt = lastRunAt,
        lastStatus = lastStatus,
    )

    private fun Schedule.toEntity() = ScheduleEntity(
        id = id,
        title = title,
        prompt = prompt,
        hour = hour,
        minute = minute,
        enabled = enabled,
        lastRunAt = lastRunAt,
        lastStatus = lastStatus,
    )
}
