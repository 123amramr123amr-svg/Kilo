package com.personalaiagent.ui.screens.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.personalaiagent.domain.model.AiModel
import com.personalaiagent.domain.model.AppLanguage
import com.personalaiagent.domain.model.AppSettings
import com.personalaiagent.domain.model.ThemeMode
import com.personalaiagent.domain.repository.ModelRepository
import com.personalaiagent.domain.repository.ProviderRepository
import com.personalaiagent.domain.repository.SettingsRepository
import com.personalaiagent.domain.repository.TeamRepository
import com.personalaiagent.core.AppError
import com.personalaiagent.core.Outcome
import com.personalaiagent.domain.usecase.agent.ProjectMemory
import com.personalaiagent.domain.usecase.agent.Skill
import com.personalaiagent.domain.usecase.agent.SkillSource
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class SettingsUiState(
    val isLoading: Boolean = true,
    val settings: AppSettings = AppSettings(),
    val defaultModel: AiModel? = null,
    val modelCount: Int = 0,
    val providerCount: Int = 0,
    /** Roles configured, and how many of them can actually run. */
    val teamCount: Int = 0,
    val teamReady: Int = 0,
    /** Bundled + user skills; the agent loads them on demand. */
    val skills: List<Skill> = emptyList(),
    /** The `AURA.md` editor. */
    val rulesOpen: Boolean = false,
    val rulesText: String = "",
    val rulesSaving: Boolean = false,
    val rulesError: AppError? = null,
)

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val settingsRepository: SettingsRepository,
    private val modelRepository: ModelRepository,
    providerRepository: ProviderRepository,
    private val skills: SkillSource,
    private val projectMemory: ProjectMemory,
    teamRepository: TeamRepository,
) : ViewModel() {

    private fun reloadSkills() {
        viewModelScope.launch {
            val installed = runCatching { withContext(Dispatchers.IO) { skills.all() } }
                .getOrDefault(emptyList())
            _uiState.update { it.copy(skills = installed) }
        }
    }

    fun addSkill(name: String, description: String, body: String) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { skills.add(name, description, body) }
            if (result.isSuccess) reloadSkills()
        }
    }

    fun deleteSkill(name: String) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { skills.delete(name) }
            reloadSkills()
        }
    }

    private val _uiState = MutableStateFlow(SettingsUiState())
    val uiState: StateFlow<SettingsUiState> = _uiState.asStateFlow()

    init {
        reloadSkills()
        viewModelScope.launch {
            runCatching { teamRepository.ensureSeeded() }
            teamRepository.observeRoles().collect { roles ->
                _uiState.update {
                    it.copy(
                        teamCount = roles.size,
                        teamReady = roles.count { role -> role.enabled && role.isReady },
                    )
                }
            }
        }
        viewModelScope.launch {
            combine(
                settingsRepository.settings,
                modelRepository.observeEnabledModels(),
                providerRepository.observeProviders(),
            ) { settings, models, providers ->
                Triple(settings, models, providers)
            }.collect { (settings, models, providers) ->
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        settings = settings,
                        defaultModel = models.firstOrNull { model -> model.isDefault } ?: models.firstOrNull(),
                        modelCount = models.size,
                        providerCount = providers.size,
                    )
                }
            }
        }
    }

    fun setLanguage(language: AppLanguage) {
        viewModelScope.launch { settingsRepository.setLanguage(language) }
    }

    fun setTheme(theme: ThemeMode) {
        viewModelScope.launch { settingsRepository.setTheme(theme) }
    }

    fun setTtsEnabled(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setTtsEnabled(enabled) }
    }

    fun setHapticsEnabled(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setHapticsEnabled(enabled) }
    }

    fun setStreamingEnabled(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setStreamingEnabled(enabled) }
    }

    fun setAgentFileToolsEnabled(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setAgentFileToolsEnabled(enabled) }
    }

    fun setReviewRequests(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setReviewRequests(enabled) }
    }

    fun setAutoApproveEdits(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setAutoApproveEdits(enabled) }
    }

    /** Opens the `AURA.md` editor with the current rules. */
    fun openRules() {
        _uiState.update { it.copy(rulesOpen = true, rulesError = null, rulesText = "") }
        viewModelScope.launch {
            val text = withContext(Dispatchers.IO) { projectMemory.read() }
            _uiState.update { it.copy(rulesText = text) }
        }
    }

    fun updateRules(text: String) {
        _uiState.update { it.copy(rulesText = text) }
    }

    fun closeRules() {
        _uiState.update { it.copy(rulesOpen = false, rulesError = null) }
    }

    fun saveRules() {
        val text = _uiState.value.rulesText
        if (text.length > ProjectMemory.MAX_BYTES) {
            _uiState.update { it.copy(rulesError = AppError.InvalidInput("rules_too_long")) }
            return
        }
        _uiState.update { it.copy(rulesSaving = true, rulesError = null) }
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { projectMemory.write(text) }
            when (result) {
                is Outcome.Success -> _uiState.update { it.copy(rulesSaving = false, rulesOpen = false) }
                is Outcome.Failure -> _uiState.update {
                    it.copy(rulesSaving = false, rulesError = result.error)
                }
            }
        }
    }

    fun setShowAgentActivity(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setShowAgentActivity(enabled) }
    }
}
