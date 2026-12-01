package com.personalaiagent.ui.screens.team

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.personalaiagent.core.AppError
import com.personalaiagent.domain.model.TeamRole
import com.personalaiagent.domain.repository.TeamRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class TeamUiState(
    val isLoading: Boolean = true,
    val roles: List<TeamRole> = emptyList(),
    val error: AppError? = null,
    val deleting: String? = null,
) {
    val canAdd: Boolean get() = roles.size < TeamRole.MAX_ROLES
    val readyCount: Int get() = roles.count { it.enabled && it.isReady }
}

@HiltViewModel
class TeamViewModel @Inject constructor(
    private val teamRepository: TeamRepository,
) : ViewModel() {

    private val _uiState = MutableStateFlow(TeamUiState())
    val uiState: StateFlow<TeamUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            runCatching { teamRepository.ensureSeeded() }
            teamRepository.observeRoles().collect { roles ->
                _uiState.update { it.copy(roles = roles, isLoading = false) }
            }
        }
    }

    fun setEnabled(id: String, enabled: Boolean) {
        viewModelScope.launch { teamRepository.setEnabled(id, enabled) }
    }

    fun move(id: String, up: Boolean) {
        viewModelScope.launch { teamRepository.move(id, up) }
    }

    fun confirmDelete(id: String) {
        _uiState.update { it.copy(deleting = id) }
    }

    fun cancelDelete() {
        _uiState.update { it.copy(deleting = null) }
    }

    fun delete(id: String) {
        _uiState.update { it.copy(deleting = null) }
        viewModelScope.launch {
            runCatching { teamRepository.delete(id) }
                .onFailure { throwable ->
                    _uiState.update {
                        it.copy(error = throwable.asAppError())
                    }
                }
        }
    }

    fun clearError() {
        _uiState.update { it.copy(error = null) }
    }
}

/** Kept here so both team screens report the same thing for the same failure. */
internal fun Throwable.asAppError(): AppError =
    (this as? com.personalaiagent.data.remote.ProviderException)?.error
        ?: AppError.Unknown(message ?: this::class.simpleName)

/** `api.openai.com` from `https://api.openai.com/v1` — the list has no room for a URL. */
internal fun hostOf(baseUrl: String): String =
    baseUrl.removePrefix("https://")
        .removePrefix("http://")
        .substringBefore('/')
        .ifBlank { baseUrl }
