package com.personalaiagent.ui.navigation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.personalaiagent.domain.model.AppSettings
import com.personalaiagent.domain.repository.SettingsRepository
import com.personalaiagent.platform.SharedText
import com.personalaiagent.platform.ShareInbox
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class MainUiState(
    val settings: AppSettings = AppSettings(),
    val isLoading: Boolean = true,
)

@HiltViewModel
class MainViewModel @Inject constructor(
    settingsRepository: SettingsRepository,
    private val shareInbox: ShareInbox,
) : ViewModel() {

    /**
     * Text shared into the app from another app. The chat screen fills the
     * composer from the same inbox; this copy only exists so navigation can bring
     * the chat to the front when the share lands while the user is elsewhere.
     */
    val pendingShare: StateFlow<SharedText?> = shareInbox.pending

    /**
     * Puts a file from the workspace browser in front of the model.
     *
     * The composer is filled, not sent: the user adds what they actually want to
     * know ("summarise this", "cut pages 2-4") and presses send, so an accidental
     * tap never spends a request.
     */
    fun askAbout(path: String) {
        shareInbox.offer(
            subject = "Workspace file",
            text = "In my workspace the file `$path` exists. Look at it with the file tools, " +
                "tell me what it is and what is worth knowing about it. Do not change it unless I ask.",
        )
    }

    private val _uiState = MutableStateFlow(MainUiState())
    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            settingsRepository.settings.collect { settings ->
                _uiState.update { it.copy(settings = settings, isLoading = false) }
            }
        }
    }
}
