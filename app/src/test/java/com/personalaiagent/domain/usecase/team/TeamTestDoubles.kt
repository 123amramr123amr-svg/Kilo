package com.personalaiagent.domain.usecase.team

import com.personalaiagent.core.Outcome
import com.personalaiagent.data.remote.ChatChunk
import com.personalaiagent.data.remote.ChatRequest
import com.personalaiagent.data.remote.ProviderClient
import com.personalaiagent.data.remote.ProviderException
import com.personalaiagent.core.AppError
import com.personalaiagent.domain.model.Provider
import com.personalaiagent.domain.model.RemoteModel
import com.personalaiagent.domain.model.TeamRole
import com.personalaiagent.domain.repository.TeamRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map

/**
 * The team without Room: same contract, keys held in a map. Existing roles come
 * with their keys so a test can be about the pipeline, not about setup.
 */
class FakeTeamRepository(
    initial: List<TeamRole> = emptyList(),
    private val keys: MutableMap<String, String> = mutableMapOf(),
    private val seeds: List<TeamRole> = com.personalaiagent.domain.model.TeamDefaults.roles(),
) : TeamRepository {

    private val state = MutableStateFlow(initial)
    private var counter = 0

    val saved = mutableListOf<TeamRole>()

    private fun decorate(role: TeamRole) = role.copy(hasKey = keys.containsKey(role.id))

    override fun observeRoles(): Flow<List<TeamRole>> = state.map { roles -> roles.map(::decorate) }

    override suspend fun roles(): List<TeamRole> = state.value.map(::decorate)

    override suspend fun activeRoles(): List<TeamRole> =
        roles().filter { it.enabled && it.isReady }

    override suspend fun role(id: String): TeamRole? =
        state.value.firstOrNull { it.id == id }?.let(::decorate)

    override suspend fun save(role: TeamRole, apiKey: String?) {
        saved += role
        state.value = state.value.filterNot { it.id == role.id } + role.copy(position = state.value.size)
        if (!apiKey.isNullOrBlank()) keys[role.id] = apiKey
    }

    override suspend fun delete(id: String) {
        state.value = state.value.filterNot { it.id == id }
        keys.remove(id)
    }

    override suspend fun setEnabled(id: String, enabled: Boolean) {
        state.value = state.value.map { if (it.id == id) it.copy(enabled = enabled) else it }
    }

    override suspend fun move(id: String, up: Boolean) {
        val list = state.value.toMutableList()
        val index = list.indexOfFirst { it.id == id }
        val target = if (up) index - 1 else index + 1
        if (index < 0 || target !in list.indices) return
        val moved = list.removeAt(index)
        list.add(target, moved)
        state.value = list
    }

    override suspend fun ensureSeeded() {
        if (state.value.isNotEmpty()) return
        state.value = seeds.map { it.copy(id = "seed-${++counter}") }
    }

    override suspend fun readKey(id: String): String? = keys[id]

    override suspend fun clearAll() {
        keys.clear()
        state.value = emptyList()
    }

    fun withKey(roleId: String, key: String) {
        keys[roleId] = key
    }
}

/**
 * Answers per model id, and records every request. That is what makes the order
 * of the pipeline and the handoffs observable in a test.
 */
class RoleAwareClient(
    private val answers: Map<String, List<ChatChunk>>,
    /** Answers handed out in call order, for a team that shares one model. */
    private val answersInOrder: List<List<ChatChunk>> = emptyList(),
    private val failOnModel: String? = null,
    /** Fails the nth call (1-based), which is how a shared-model pipeline stages a failure. */
    private val failOnCall: Int? = null,
    private val failure: AppError = AppError.Auth,
) : ProviderClient {

    val requests = mutableListOf<ChatRequest>()

    override fun stream(request: ChatRequest): Flow<ChatChunk> = flow {
        requests += request
        if (request.modelId == failOnModel) throw ProviderException(failure)
        if (failOnCall == requests.size) throw ProviderException(failure)
        val chunks = answersInOrder.getOrNull(requests.size - 1)
            ?: answers[request.modelId]
            ?: listOf(ChatChunk.Delta("answer from ${request.modelId}"), ChatChunk.Completed)
        chunks.forEach { emit(it) }
    }

    override suspend fun fetchModels(
        provider: Provider,
        apiKey: String,
        baseUrl: String?,
    ): Outcome<List<RemoteModel>> = Outcome.Success(emptyList())
}

/** A role with everything filled in, so only the thing under test varies. */
fun testRole(
    id: String,
    name: String,
    modelId: String,
    instructions: String = "You are $name.",
    enabled: Boolean = true,
    position: Int = 0,
): TeamRole = TeamRole(
    id = id,
    name = name,
    emoji = "🧪",
    instructions = instructions,
    baseUrl = "https://example.test/v1",
    remoteModelId = modelId,
    enabled = enabled,
    position = position,
    hasKey = true,
)
