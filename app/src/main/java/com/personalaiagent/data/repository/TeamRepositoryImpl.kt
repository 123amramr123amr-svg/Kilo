package com.personalaiagent.data.repository

import com.personalaiagent.core.IdGenerator
import com.personalaiagent.data.local.TeamRoleDao
import com.personalaiagent.data.local.toDomain
import com.personalaiagent.data.local.toEntity
import com.personalaiagent.domain.model.TeamDefaults
import com.personalaiagent.domain.model.TeamRole
import com.personalaiagent.domain.repository.CredentialStore
import com.personalaiagent.domain.repository.TeamRepository
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class TeamRepositoryImpl @Inject constructor(
    private val dao: TeamRoleDao,
    private val credentials: CredentialStore,
    private val ids: IdGenerator,
) : TeamRepository {

    override fun observeRoles(): Flow<List<TeamRole>> =
        dao.observeAll().map { rows -> rows.map { it.toDomain(credentials.exists(key(it.id))) } }

    override suspend fun roles(): List<TeamRole> = withKeys(dao.getAll())

    override suspend fun activeRoles(): List<TeamRole> =
        roles().filter { it.enabled && it.isReady }

    override suspend fun role(id: String): TeamRole? =
        dao.getById(id)?.toDomain(credentials.exists(key(id)))

    override suspend fun save(role: TeamRole, apiKey: String?) {
        dao.upsert(role.toEntity())
        if (!apiKey.isNullOrBlank()) credentials.save(key(role.id), apiKey.trim())
    }

    override suspend fun delete(id: String) {
        dao.delete(id)
        runCatching { credentials.delete(key(id)) }
    }

    override suspend fun setEnabled(id: String, enabled: Boolean) = dao.setEnabled(id, enabled)

    /**
     * Swaps the moved role with its neighbour. Positions are normalised first so a
     * team seeded before this code (or edited by hand) still moves by one place.
     */
    override suspend fun move(id: String, up: Boolean) {
        val all = dao.getAll()
        val index = all.indexOfFirst { it.id == id }
        if (index < 0) return
        val target = if (up) index - 1 else index + 1
        if (target !in all.indices) return
        all.forEachIndexed { position, entity ->
            if (entity.position != position) dao.setPosition(entity.id, position)
        }
        dao.setPosition(all[index].id, target)
        dao.setPosition(all[target].id, index)
    }

    override suspend fun ensureSeeded() {
        if (dao.count() > 0) return
        TeamDefaults.roles().forEachIndexed { index, template ->
            dao.upsert(template.copy(id = ids.newId(), position = index).toEntity())
        }
    }

    override suspend fun readKey(id: String): String? = credentials.read(key(id))

    override suspend fun clearAll() {
        // Read the ids first: after the rows are gone there is nothing left to name
        // the secrets with, and an orphan key would survive "delete everything".
        val ids = dao.getAll().map { it.id }
        ids.forEach { id -> runCatching { credentials.delete(key(id)) } }
        dao.clear()
    }

    private suspend fun withKeys(rows: List<com.personalaiagent.data.local.TeamRoleEntity>): List<TeamRole> =
        rows.map { row -> row.toDomain(credentials.exists(key(row.id))) }

    /** Namespaced so a role id can never collide with a provider id. */
    private fun key(id: String) = "team:$id"
}
