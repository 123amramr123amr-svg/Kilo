package com.personalaiagent.ui.screens.studio

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.personalaiagent.core.AppError
import com.personalaiagent.core.Outcome
import com.personalaiagent.core.DeckProgress
import com.personalaiagent.core.Flashcard
import com.personalaiagent.core.FlashcardDeck
import com.personalaiagent.core.FlashcardDecks
import com.personalaiagent.core.Rating
import com.personalaiagent.core.StudySchedule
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
    /** The schedule read from `<deck>.progress.json`; empty means nothing reviewed. */
    val progress: DeckProgress = DeckProgress(),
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
                .filter {
                    !it.isDirectory &&
                        it.name.endsWith(".json", ignoreCase = true) &&
                        !it.name.endsWith(".progress.json", ignoreCase = true)
                }
                .sortedBy { it.name.lowercase() }
            val decks = entries.mapNotNull { entry ->
                val file = workspaceRepository.read(entry.path, MAX_DECK_BYTES)
                val text = (file as? Outcome.Success)?.value?.content ?: return@mapNotNull null
                val deck = FlashcardDecks.parse(text) ?: return@mapNotNull null
                val saved = workspaceRepository.read(StudySchedule.progressPath(entry.path), MAX_DECK_BYTES)
                val progress = (saved as? Outcome.Success)
                    ?.let { StudySchedule.decode(it.value.content) }
                    ?: DeckProgress()
                DeckEntry(
                    path = entry.path,
                    name = entry.name.substringBeforeLast('.'),
                    deck = deck.copy(title = deck.title.ifBlank { entry.name.substringBeforeLast('.') }),
                    progress = progress,
                )
            }
            _uiState.update { it.copy(isLoading = false, decks = decks) }
        }
    }

    /**
     * Records one answer and writes the deck's schedule next to it.
     *
     * The write happens immediately: a phone is closed mid-session all the time, and
     * losing "I knew this" because the app was backgrounded would make the schedule
     * a lie about what the user actually recalled.
     */
    fun rate(entry: DeckEntry, card: Flashcard, rating: Rating) {
        val now = System.currentTimeMillis()
        val updated = StudySchedule.withReview(entry.progress, card, rating, now)
        _uiState.update { state ->
            state.copy(
                decks = state.decks.map { if (it.path == entry.path) it.copy(progress = updated) else it },
            )
        }
        viewModelScope.launch {
            val path = StudySchedule.progressPath(entry.path)
            val result = workspaceRepository.write(path, StudySchedule.encode(updated))
            if (result is Outcome.Failure) messages.send(FlashcardsMessage.Failed(result.error))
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
