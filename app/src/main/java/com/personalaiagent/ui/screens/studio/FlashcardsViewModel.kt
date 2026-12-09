package com.personalaiagent.ui.screens.studio

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.personalaiagent.core.AppError
import com.personalaiagent.core.Outcome
import com.personalaiagent.core.FlashcardDeck
import com.personalaiagent.core.FlashcardDecks
import com.personalaiagent.domain.repository.WorkspaceRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class DeckEntry(
    val path: String,
    val name: String,
    val deck: FlashcardDeck,
)

data class FlashcardsUiState(
    val isLoading: Boolean = true,
    val decks: List<DeckEntry> = emptyList(),
    val error: AppError? = null,
    val busy: Boolean = false,
)

sealed interface FlashcardsMessage {
    data class Exported(val path: String) : FlashcardsMessage
    data class Saved(val path: String) : FlashcardsMessage
    data class Failed(val error: AppError) : FlashcardsMessage
}

/**
 * Reads decks from the workspace and writes exports back to it.
 *
 * Nothing is cached in a database: the deck files are the truth, so a change the
 * agent makes to `flashcards/NAME.json` shows up on the next open or refresh.
 */
@HiltViewModel
class FlashcardsViewModel @Inject constructor(
    private val workspaceRepository: WorkspaceRepository,
) : ViewModel() {

    private val _uiState = MutableStateFlow(FlashcardsUiState())
    val uiState: StateFlow<FlashcardsUiState> = _uiState.asStateFlow()

    private val messages = Channel<FlashcardsMessage>(Channel.BUFFERED)
    val events: Flow<FlashcardsMessage> = messages.receiveAsFlow()

    init {
        refresh()
    }

    fun refresh() {
        _uiState.update { it.copy(isLoading = true, error = null) }
        viewModelScope.launch {
            val list = workspaceRepository.list(FlashcardDecks.FOLDER)
            if (list is Outcome.Failure) {
                // No folder yet is the normal first-run state, not a failure.
                _uiState.update { it.copy(isLoading = false, decks = emptyList()) }
                return@launch
            }
            val entries = (list as Outcome.Success).value
                .filter { !it.isDirectory && it.name.endsWith(".json", ignoreCase = true) }
                .sortedBy { it.name.lowercase() }
            val decks = entries.mapNotNull { entry ->
                val file = workspaceRepository.read(entry.path, MAX_DECK_BYTES)
                val text = (file as? Outcome.Success)?.value?.content ?: return@mapNotNull null
                val deck = FlashcardDecks.parse(text) ?: return@mapNotNull null
                DeckEntry(
                    path = entry.path,
                    name = entry.name.substringBeforeLast('.'),
                    deck = deck.copy(title = deck.title.ifBlank { entry.name.substringBeforeLast('.') }),
                )
            }
            _uiState.update { it.copy(isLoading = false, decks = decks) }
        }
    }

    fun exportCsv(entry: DeckEntry) {
        if (_uiState.value.busy) return
        _uiState.update { it.copy(busy = true) }
        viewModelScope.launch {
            val target = FlashcardDecks.FOLDER + "/" + FlashcardDecks.csvFileName(entry.name)
            val result = workspaceRepository.write(target, FlashcardDecks.toCsv(entry.deck))
            _uiState.update { it.copy(busy = false) }
            when (result) {
                is Outcome.Success -> messages.send(FlashcardsMessage.Exported(target))
                is Outcome.Failure -> messages.send(FlashcardsMessage.Failed(result.error))
            }
        }
    }

    /**
     * Saves the sandbox page so it survives leaving the screen.
     *
     * It is written as plain HTML under `sandbox/`; the web view that runs it has
     * network access switched off, so a saved page can never phone home.
     */
    fun saveSandbox(html: String, name: String) {
        if (_uiState.value.busy) return
        _uiState.update { it.copy(busy = true) }
        viewModelScope.launch {
            val file = name.trim().ifBlank { "index" }.replace(Regex("[^\\p{L}\\p{N} _-]"), "").ifBlank { "index" }
            val target = "sandbox/$file.html"
            val result = workspaceRepository.write(target, html)
            _uiState.update { it.copy(busy = false) }
            when (result) {
                is Outcome.Success -> messages.send(FlashcardsMessage.Saved(target))
                is Outcome.Failure -> messages.send(FlashcardsMessage.Failed(result.error))
            }
        }
    }

    companion object {
        /** A deck is read whole; this is generous for cards and still bounded. */
        const val MAX_DECK_BYTES = 512 * 1024
    }
}
