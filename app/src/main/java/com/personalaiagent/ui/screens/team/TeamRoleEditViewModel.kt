package com.personalaiagent.ui.screens.team

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.personalaiagent.core.AppError
import com.personalaiagent.core.IdGenerator
import com.personalaiagent.core.Outcome
import com.personalaiagent.domain.model.ProviderKind
import com.personalaiagent.domain.model.TeamRole
import com.personalaiagent.domain.repository.TeamRepository
import com.personalaiagent.domain.usecase.team.RoleTestResult
import com.personalaiagent.domain.usecase.team.TestRoleUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class RoleEditUiState(
    val isLoading: Boolean = true,
    val roleId: String? = null,
    val name: String = "",
    val emoji: String = "🤖",
    val instructions: String = "",
    val kind: ProviderKind = ProviderKind.OPENAI_COMPATIBLE,
    val baseUrl: String = "",
    val modelId: String = "",
    val apiKey: String = "",
    val hasKey: Boolean = false,
    val enabled: Boolean = true,
    val position: Int = 0,
    val canMoveUp: Boolean = false,
    val canMoveDown: Boolean = false,
    val isSaving: Boolean = false,
    val isTesting: Boolean = false,
    val test: RoleTestResult? = null,
    val testError: AppError? = null,
    val formError: AppError? = null,
    val saved: Boolean = false,
    val deleted: Boolean = false,
) {
    val isNew: Boolean get() = roleId == null
    /** True when there is something the model needs but has not been given. */
    val keyProblem: Boolean get() = apiKey.isBlank() && !hasKey
}

/**
 * Edits one role: its brief, and the endpoint it runs on. The key is written to
 * the encrypted store; it is never read back into the form, only "there is one"
 * is shown, so a screenshot or a shoulder-surf can not leak it.
 */
@HiltViewModel
class TeamRoleEditViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val teamRepository: TeamRepository,
    private val testRole: TestRoleUseCase,
    private val ids: IdGenerator,
) : ViewModel() {

    private val requestedId: String? =
        savedStateHandle.get<String>("roleId")?.takeIf { it.isNotBlank() }

    private val _uiState = MutableStateFlow(RoleEditUiState(roleId = requestedId))
    val uiState: StateFlow<RoleEditUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            val role = requestedId?.let { runCatching { teamRepository.role(it) }.getOrNull() }
            val all = runCatching { teamRepository.roles() }.getOrDefault(emptyList())
            val index = all.indexOfFirst { it.id == requestedId }
            _uiState.update { state ->
                state.copy(
                    isLoading = false,
                    hasKey = role?.hasKey == true,
                    name = role?.name ?: state.name,
                    emoji = role?.emoji ?: state.emoji,
                    instructions = role?.instructions ?: state.instructions,
                    kind = role?.kind ?: state.kind,
                    baseUrl = role?.baseUrl ?: state.baseUrl,
                    modelId = role?.remoteModelId ?: state.modelId,
                    enabled = role?.enabled ?: true,
                    position = index.coerceAtLeast(0),
                    canMoveUp = index > 0,
                    canMoveDown = index >= 0 && index < all.lastIndex,
                )
            }
        }
    }

    fun onName(value: String) = _uiState.update {
        it.copy(name = value.take(TeamRole.MAX_NAME), formError = null)
    }

    fun onEmoji(value: String) = _uiState.update {
        it.copy(emoji = value.take(TeamRole.MAX_EMOJI), formError = null)
    }

    fun onInstructions(value: String) = _uiState.update {
        it.copy(instructions = value.take(TeamRole.MAX_INSTRUCTIONS), formError = null)
    }

    fun onKind(value: ProviderKind) = _uiState.update {
        // Switching the type fills the canonical URL only when the field is empty,
        // so a custom proxy URL is never silently overwritten.
        it.copy(
            kind = value,
            baseUrl = if (it.baseUrl.isBlank()) value.defaultBaseUrl else it.baseUrl,
            formError = null,
        )
    }

    fun onBaseUrl(value: String) = _uiState.update {
        it.copy(baseUrl = value.take(TeamRole.MAX_BASE_URL), formError = null)
    }

    fun onModelId(value: String) = _uiState.update {
        it.copy(modelId = value.take(TeamRole.MAX_MODEL_ID), formError = null)
    }

    fun onApiKey(value: String) = _uiState.update { it.copy(apiKey = value, formError = null) }

    fun onEnabled(value: Boolean) = _uiState.update { it.copy(enabled = value) }

    private fun validate(): AppError? {
        val state = _uiState.value
        if (state.name.isBlank()) return AppError.InvalidInput("name")
        val url = state.baseUrl.trim()
        if (url.isBlank()) return AppError.InvalidInput("url")
        if (!url.startsWith("https://") && !url.startsWith("http://")) {
            return AppError.InvalidInput("url")
        }
        // A key over plain http travels in the clear on the way to the model.
        if (!url.startsWith("https://") && !url.contains("localhost") && !url.contains("10.0.2.2")) {
            return AppError.InvalidInput("insecure_url")
        }
        if (state.modelId.isBlank()) return AppError.InvalidInput("role_model")
        if (state.keyProblem) return AppError.InvalidInput("key")
        return null
    }

    fun testConnection() {
        val state = _uiState.value
        if (state.isTesting) return
        val error = validate()
        if (error != null) {
            _uiState.update { it.copy(formError = error) }
            return
        }
        _uiState.update { it.copy(isTesting = true, testError = null, test = null, formError = null) }
        viewModelScope.launch {
            val key = state.apiKey.takeIf { it.isNotBlank() }
                ?: requestedId?.let { runCatching { teamRepository.readKey(it) }.getOrNull() }
                .orEmpty()
            val result = testRole(
                kind = state.kind,
                baseUrl = state.baseUrl,
                modelId = state.modelId,
                apiKey = key,
                roleName = state.name,
            )
            _uiState.update { current ->
                when (result) {
                    is Outcome.Success -> current.copy(isTesting = false, test = result.value)
                    is Outcome.Failure -> current.copy(isTesting = false, testError = result.error)
                }
            }
        }
    }

    fun save() {
        val state = _uiState.value
        if (state.isSaving) return
        validate()?.let { error ->
            _uiState.update { it.copy(formError = error) }
            return
        }
        _uiState.update { it.copy(isSaving = true, formError = null) }
        viewModelScope.launch {
            val id = requestedId ?: ids.newId()
            val role = TeamRole(
                id = id,
                name = state.name.trim(),
                emoji = state.emoji.ifBlank { "🤖" },
                instructions = state.instructions.trim(),
                kind = state.kind,
                baseUrl = state.baseUrl.trim(),
                remoteModelId = state.modelId.trim(),
                enabled = state.enabled,
                position = state.position,
            )
            runCatching { teamRepository.save(role, state.apiKey.takeIf { it.isNotBlank() }) }
                .onSuccess { _uiState.update { it.copy(isSaving = false, saved = true) } }
                .onFailure { throwable ->
                    _uiState.update { it.copy(isSaving = false, formError = throwable.asAppError()) }
                }
        }
    }

    fun move(up: Boolean) {
        val id = requestedId ?: return
        viewModelScope.launch {
            runCatching { teamRepository.move(id, up) }
            val all = runCatching { teamRepository.roles() }.getOrDefault(emptyList())
            val index = all.indexOfFirst { it.id == id }
            _uiState.update {
                it.copy(
                    position = index.coerceAtLeast(0),
                    canMoveUp = index > 0,
                    canMoveDown = index >= 0 && index < all.lastIndex,
                )
            }
        }
    }

    fun delete() {
        val id = requestedId ?: return
        viewModelScope.launch {
            runCatching { teamRepository.delete(id) }
                .onSuccess { _uiState.update { it.copy(deleted = true) } }
                .onFailure { throwable ->
                    _uiState.update { it.copy(formError = throwable.asAppError()) }
                }
        }
    }
}
