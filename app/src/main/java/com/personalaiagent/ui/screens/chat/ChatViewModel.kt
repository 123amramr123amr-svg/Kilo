@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package com.personalaiagent.ui.screens.chat

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.personalaiagent.core.AppError
import com.personalaiagent.domain.model.AiModel
import com.personalaiagent.domain.model.Attachment
import com.personalaiagent.core.Outcome
import com.personalaiagent.domain.model.ChatMessage
import com.personalaiagent.domain.model.DraftReview
import com.personalaiagent.domain.model.MessageRole
import com.personalaiagent.domain.model.TokenUsage
import com.personalaiagent.domain.repository.ChatRepository
import com.personalaiagent.domain.repository.ModelRepository
import com.personalaiagent.domain.repository.ProviderRepository
import com.personalaiagent.domain.repository.SettingsRepository
import com.personalaiagent.domain.repository.TeamRepository
import com.personalaiagent.domain.model.TeamRole
import com.personalaiagent.domain.usecase.ReviewDraftUseCase
import com.personalaiagent.domain.usecase.agent.AgentRunController
import com.personalaiagent.domain.usecase.agent.ChangeBroker
import com.personalaiagent.domain.usecase.agent.Checkpoint
import com.personalaiagent.domain.usecase.agent.CheckpointStore
import com.personalaiagent.domain.usecase.agent.PendingChange
import com.personalaiagent.domain.usecase.agent.PendingQuestion
import com.personalaiagent.domain.usecase.agent.QuestionBroker
import com.personalaiagent.domain.usecase.agent.RetryNotice
import com.personalaiagent.domain.usecase.agent.TeamStageUi
import com.personalaiagent.domain.usecase.agent.ToolActivityUi
import com.personalaiagent.platform.AttachmentLoader
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class ChatUiState(
    val isLoading: Boolean = true,
    val hasProviders: Boolean = false,
    val models: List<AiModel> = emptyList(),
    val activeModel: AiModel? = null,
    val messages: List<ChatMessage> = emptyList(),
    val conversationId: String? = null,
    val input: String = "",
    val isGenerating: Boolean = false,
    /** True in plain chat: the model answers, no tools are offered. */
    val plainChat: Boolean = false,
    val streamingMessageId: String? = null,
    val streamingText: String = "",
    val error: AppError? = null,
    val ttsEnabled: Boolean = false,
    val streamingEnabled: Boolean = true,
    val workspaceName: String? = null,
    val toolsEnabled: Boolean = false,
    val toolActivity: List<ToolActivityUi> = emptyList(),
    /** Visible reasoning stream of "thinking" models. */
    val reasoningText: String = "",
    /** False when the user hides the agent-activity panel. */
    val showActivity: Boolean = true,
    /** Steps the agent committed to for the current request. */
    val plan: List<String> = emptyList(),
    /** Set while an automatic retry is waiting, so the UI can count down. */
    val retry: RetryNotice? = null,
    /** A question the agent is blocked on; answered from the chat. */
    val pendingQuestion: PendingQuestion? = null,
    /** A file change waiting for apply/reject. */
    val pendingChange: PendingChange? = null,
    /** The undo log, shown as a sheet from the top bar. */
    val checkpoints: List<Checkpoint> = emptyList(),
    val checkpointsOpen: Boolean = false,
    val checkpointsLoading: Boolean = false,
    /** Set while one entry is being put back, so its button shows progress. */
    val restoringCheckpoint: String? = null,
    /** Path that was just restored, shown as a confirmation under the list. */
    val restoredPath: String? = null,
    /** Tokens spent in this conversation so far (from the execution log). */
    val tokens: TokenUsage = TokenUsage(),
    val reviewFirst: Boolean = true,
    val isReviewing: Boolean = false,
    val review: DraftReview? = null,
    val reviewAnswers: Map<Int, String> = emptyMap(),
    val attachments: List<Attachment> = emptyList(),
    val isAttaching: Boolean = false,
    /** Model sheet, shown before a new chat starts or when switching models. */
    val showModelPicker: Boolean = false,
    /** true when confirming the sheet must start a fresh conversation. */
    val pickerStartsNewChat: Boolean = false,
    /** Chat → team of roles instead of one model. Off by default. */
    val teamMode: Boolean = false,
    /** The team as configured, for the composer chip and the panel labels. */
    val teamRoles: List<TeamRole> = emptyList(),
    /** How many enabled roles have a key, a URL and a model. */
    val teamReady: Int = 0,
    /** The stages of the current (or last) team run. */
    val team: List<TeamStageUi> = emptyList(),
    /** Whether the stage details are open in the panel. */
    val teamExpanded: Boolean = false,
) {
    val canSend: Boolean get() = (input.isNotBlank() || attachments.isNotEmpty()) &&
        (activeModel != null || teamMode) && !isGenerating && !isReviewing
}

sealed interface ChatEvent {
    data class SpeakAnswer(val text: String) : ChatEvent
}

/** Bilingual so the reply follows the language of the conversation. */
private const val CONTINUE_INSTRUCTION =
    "Continue the previous answer from exactly where it stopped — do not repeat what is already written. / أكمل الإجابة السابقة من حيث توقفت بالضبط دون إعادة ما كُتب."

/** Below this length the review step is skipped: there is nothing to clarify. */
private const val MIN_REVIEW_LENGTH = 12

@HiltViewModel
class ChatViewModel @Inject constructor(
    private val chatRepository: ChatRepository,
    private val providerRepository: ProviderRepository,
    private val modelRepository: ModelRepository,
    private val settingsRepository: SettingsRepository,
    private val reviewDraft: ReviewDraftUseCase,
    private val runController: AgentRunController,
    private val attachmentLoader: AttachmentLoader,
    private val questions: QuestionBroker,
    private val changes: ChangeBroker,
    private val checkpoints: CheckpointStore,
    private val teamRepository: TeamRepository,
    private val shareInbox: com.personalaiagent.platform.ShareInbox,
    private val prompts: com.personalaiagent.domain.repository.PromptRepository,
    private val ids: com.personalaiagent.core.IdGenerator,
    private val time: com.personalaiagent.core.TimeProvider,
) : ViewModel() {

    private val _uiState = MutableStateFlow(ChatUiState())
    val uiState: StateFlow<ChatUiState> = _uiState.asStateFlow()

    private val eventChannel = Channel<ChatEvent>(Channel.BUFFERED)
    val events: Flow<ChatEvent> = eventChannel.receiveAsFlow()

    /**
     * The saved prompts, straight from Room. Collected only while the library
     * sheet is open by the UI, but the flow itself is cheap.
     */
    val promptLibrary: StateFlow<List<com.personalaiagent.domain.model.Prompt>> =
        prompts.observeAll().stateIn(
            viewModelScope,
            kotlinx.coroutines.flow.SharingStarted.WhileSubscribed(5_000),
            emptyList(),
        )

    private val conversationId = MutableStateFlow<String?>(null)
    private val selectedModelId = MutableStateFlow<String?>(null)
    private var followLatestConversation = true
    private var lastCompletedRuns = 0

    init {
        observeQuestion()
        observeChanges()
        observeConversation()
        observeMessages()
        observeModels(settingsRepository)
        observeProviders()
        observeRun()
        observeTeam()
        observeShares()
    }

    /**
     * "Share → Kilo": the text lands in the composer, never sent by itself. The
     * user adds an instruction (or not) and decides when to spend a request.
     */
    private fun observeShares() {
        viewModelScope.launch {
            shareInbox.pending.collect { shared ->
                if (shared == null) return@collect
                val consumed = shareInbox.consume() ?: return@collect
                _uiState.update { it.copy(input = consumed.composerText) }
            }
        }
    }

    /**
     * Insert a saved prompt. It appends to whatever is already typed instead of
     * replacing it — the user may be composing "about this file:" + a saved
     * instruction, and silently losing half of it would be the worse outcome.
     */
    fun usePrompt(prompt: com.personalaiagent.domain.model.Prompt) {
        _uiState.update { state ->
            val typed = state.input.trimEnd()
            state.copy(
                input = if (typed.isBlank()) prompt.body else "$typed\n\n${prompt.body}",
            )
        }
    }

    /**
     * Save what is in the composer as a reusable prompt. The first line becomes
     * the title because that is how people name things they reuse.
     */
    fun saveComposerAsPrompt() {
        val text = _uiState.value.input.trim()
        if (text.isBlank()) return
        val title = text.lineSequence().first().trim().take(40).ifBlank { text.take(40) }
        viewModelScope.launch {
            prompts.save(
                com.personalaiagent.domain.model.Prompt(
                    id = ids.newId(),
                    title = title,
                    body = text,
                    createdAt = time.now(),
                ),
            )
        }
    }

    fun deletePrompt(prompt: com.personalaiagent.domain.model.Prompt) {
        viewModelScope.launch { prompts.delete(prompt.id) }
    }

    /** The team list, and whether the chat is routed through it. */
    private fun observeTeam() {
        viewModelScope.launch {
            teamRepository.ensureSeeded()
            combine(
                teamRepository.observeRoles(),
                settingsRepository.settings,
            ) { roles, settings -> roles to settings.teamMode }
                .collect { (roles, teamMode) ->
                    _uiState.update {
                        it.copy(
                            teamRoles = roles,
                            teamReady = roles.count { role -> role.enabled && role.isReady },
                            teamMode = teamMode,
                        )
                    }
                }
        }
    }

    /** The `question` tool really waits, so the dialog has to follow the broker. */
    private fun observeQuestion() {
        viewModelScope.launch {
            questions.pending.collect { pending ->
                _uiState.update { it.copy(pendingQuestion = pending) }
            }
        }
    }

    /** The agent's writes wait here until the user decides. */
    private fun observeChanges() {
        viewModelScope.launch {
            changes.pending.collect { pending ->
                _uiState.update { it.copy(pendingChange = pending) }
            }
        }
    }

    /**
     * Chat or agent, for the next message.
     *
     * Plain chat sends no tools at all, so the model answers from what it knows and
     * from this conversation — the shape of a normal chat app. Agent mode is the
     * default and comes straight back with one tap.
     */
    fun togglePlainChat() {
        val next = !_uiState.value.plainChat
        // `toolsEnabled` follows from the settings flow a moment later; the chip
        // itself switches immediately.
        _uiState.update { it.copy(plainChat = next) }
        viewModelScope.launch { settingsRepository.setPlainChat(next) }
    }

    fun approveChange() = changes.approve()

    fun rejectChange() = changes.reject()

    /** "Always allow": applies this change and stops asking from now on. */
    fun approveAllChanges() {
        viewModelScope.launch { changes.approveAll() }
    }

    fun openChanges() {
        _uiState.update {
            it.copy(checkpointsOpen = true, restoredPath = null, checkpointsLoading = true)
        }
        refreshCheckpoints()
    }

    fun closeChanges() {
        _uiState.update { it.copy(checkpointsOpen = false, restoredPath = null) }
    }

    /** Puts one file back. The sheet says what happened instead of closing silently. */
    fun restoreCheckpoint(id: String) {
        if (_uiState.value.restoringCheckpoint != null) return
        val entry = _uiState.value.checkpoints.firstOrNull { it.id == id }
        _uiState.update { it.copy(restoringCheckpoint = id, restoredPath = null) }
        viewModelScope.launch {
            val result = checkpoints.restore(id)
            when (result) {
                is Outcome.Success -> {
                    _uiState.update {
                        it.copy(restoringCheckpoint = null, restoredPath = entry?.path ?: result.value)
                    }
                    refreshCheckpoints()
                }
                is Outcome.Failure -> _uiState.update {
                    it.copy(restoringCheckpoint = null, error = result.error)
                }
            }
        }
    }

    fun clearCheckpoints() {
        viewModelScope.launch {
            checkpoints.clear()
            _uiState.update { it.copy(restoredPath = null) }
            refreshCheckpoints()
        }
    }

    private fun refreshCheckpoints() {
        viewModelScope.launch {
            val list = runCatching { checkpoints.recent(20) }.getOrElse { emptyList() }
            _uiState.update { it.copy(checkpoints = list, checkpointsLoading = false) }
        }
    }

    fun answerQuestion(text: String) {
        questions.answer(text)
        _uiState.update { it.copy(pendingQuestion = null) }
    }

    fun dismissQuestion() {
        questions.cancelQuestion()
        _uiState.update { it.copy(pendingQuestion = null) }
    }

    private fun observeConversation() {
        viewModelScope.launch {
            chatRepository.observeLatestConversation().collect { conversation ->
                if (followLatestConversation) {
                    conversationId.value = conversation?.id
                    _uiState.update { it.copy(conversationId = conversation?.id) }
                }
            }
        }
    }

    private fun observeMessages() {
        viewModelScope.launch {
            conversationId
                .flatMapLatest { id ->
                    if (id == null) flowOf(emptyList()) else chatRepository.observeMessages(id)
                }
                .collect { messages ->
                    _uiState.update { it.copy(messages = messages, isLoading = false) }
                }
        }
        viewModelScope.launch {
            conversationId
                .flatMapLatest { id ->
                    if (id == null) flowOf(TokenUsage()) else chatRepository.observeConversationTokens(id)
                }
                .collect { usage -> _uiState.update { it.copy(tokens = usage) } }
        }
    }

    private fun observeModels(settingsRepository: SettingsRepository) {
        viewModelScope.launch {
            combine(
                modelRepository.observeEnabledModels(),
                selectedModelId,
                settingsRepository.settings,
            ) { models, selected, settings ->
                Triple(models, selected, settings)
            }.collect { (models, selected, settings) ->
                val active = models.firstOrNull { it.id == selected }
                    ?: models.firstOrNull { it.isDefault }
                    ?: models.firstOrNull()
                _uiState.update {
                    it.copy(
                        models = models,
                        activeModel = active,
                        ttsEnabled = settings.ttsEnabled,
                        streamingEnabled = settings.streamingEnabled,
                        workspaceName = settings.workspaceName,
                        toolsEnabled = settings.toolsAllowed,
                        plainChat = settings.plainChat,
                        reviewFirst = settings.reviewRequests,
                        showActivity = settings.showAgentActivity,
                    )
                }
            }
        }
    }

    private fun observeProviders() {
        viewModelScope.launch {
            providerRepository.observeProviders().collect { providers ->
                _uiState.update { it.copy(hasProviders = providers.isNotEmpty()) }
            }
        }
    }

    /**
     * Mirrors the application-scoped run into the screen, so a run started from
     * here (or still going after the screen was recreated) renders correctly.
     */
    private fun observeRun() {
        viewModelScope.launch {
            runController.state.collect { run ->
                if (run.conversationId != null && followLatestConversation) {
                    conversationId.value = run.conversationId
                }
                _uiState.update {
                    it.copy(
                        isGenerating = run.isRunning,
                        streamingText = run.streamingText,
                        streamingMessageId = run.assistantMessageId,
                        toolActivity = run.toolActivity,
                        reasoningText = run.reasoningText,
                        plan = run.plan.ifEmpty { it.plan },
                        retry = run.retry,
                        team = run.team ?: it.team,
                        error = run.error ?: it.error,
                    )
                }
                if (run.completedRuns > lastCompletedRuns) {
                    lastCompletedRuns = run.completedRuns
                    run.finishedText?.let { text -> eventChannel.trySend(ChatEvent.SpeakAnswer(text)) }
                }
            }
        }
    }

    fun onInputChange(value: String) {
        _uiState.update { it.copy(input = value) }
    }

    fun onVoiceInput(value: String) {
        val text = value.trim()
        if (text.isEmpty()) return
        _uiState.update {
            val existing = it.input.trimEnd()
            it.copy(input = if (existing.isEmpty()) text else "$existing $text")
        }
    }

    fun selectModel(modelId: String) {
        selectedModelId.value = modelId
    }

    /** Hides or shows the agent-activity panel for good (Settings switch mirrors it). */
    fun setActivityVisible(visible: Boolean) {
        _uiState.update { it.copy(showActivity = visible) }
        viewModelScope.launch { settingsRepository.setShowAgentActivity(visible) }
    }

    /**
     * The team toggle lives in the composer and is remembered. Turning it on with
     * no usable role would only fail one send later, so it refuses with the real
     * reason instead — a dead toggle is worse than an honest one.
     */
    fun toggleTeam() {
        val next = !_uiState.value.teamMode
        if (next && _uiState.value.teamReady == 0) {
            _uiState.update { it.copy(error = AppError.Unknown("team_not_configured")) }
            return
        }
        _uiState.update { it.copy(teamMode = next, error = null) }
        viewModelScope.launch { settingsRepository.setTeamMode(next) }
    }

    fun toggleTeamDetails() {
        _uiState.update { it.copy(teamExpanded = !it.teamExpanded) }
    }

    fun toggleReviewFirst() {
        val next = !_uiState.value.reviewFirst
        _uiState.update { it.copy(reviewFirst = next) }
        viewModelScope.launch { settingsRepository.setReviewRequests(next) }
    }

    fun clearError() {
        _uiState.update { it.copy(error = null) }
        runController.clearError()
    }

    // ------------------------------------------------------------- attachments

    fun attach(uri: Uri) {
        viewModelScope.launch {
            _uiState.update { it.copy(isAttaching = true, error = null) }
            // A 300-page scan takes seconds to rasterise: never on the main thread.
            val result = withContext(Dispatchers.IO) {
                runCatching { attachmentLoader.load(uri) }.getOrNull()
            }
            val attachments = result?.getOrNull()
            when {
                attachments == null -> _uiState.update {
                    it.copy(isAttaching = false, error = AppError.Unknown("attachment_failed"))
                }

                attachments.isEmpty() -> _uiState.update {
                    it.copy(isAttaching = false, error = AppError.Unknown("attachment_empty"))
                }

                else -> _uiState.update {
                    it.copy(isAttaching = false, attachments = it.attachments + attachments)
                }
            }
        }
    }

    fun removeAttachment(index: Int) {
        _uiState.update { current ->
            current.copy(attachments = current.attachments.filterIndexed { i, _ -> i != index })
        }
    }

    fun clearAttachments() {
        _uiState.update { it.copy(attachments = emptyList()) }
    }

    // ------------------------------------------------------------ review flow

    /** Called by the send button: reviews the request first, then runs it. */
    fun send() {
        val state = _uiState.value
        if (state.isGenerating || state.isReviewing) return
        val text = state.input.trim()
        if (text.isEmpty() && state.attachments.isEmpty()) return
        if (!state.teamMode && state.activeModel == null) {
            _uiState.update { it.copy(error = AppError.NoModel) }
            return
        }
        if (state.teamMode) {
            // Roles have their own prompt and their own tools; the draft-review
            // round trip belongs to the single model, not to the pipeline.
            if (state.attachments.isNotEmpty()) {
                _uiState.update { it.copy(error = AppError.InvalidInput("team_no_attachments")) }
                return
            }
            executeTeam(text)
            return
        }
        if (text.isEmpty()) {
            // Attachments without text: nothing to clarify.
            execute(text = "", plan = emptyList())
            return
        }
        // A one-line request has nothing to clarify; skipping the review here saves
        // a whole round trip and makes short questions feel instant.
        if (!state.reviewFirst || text.length < MIN_REVIEW_LENGTH) {
            execute(text = text, plan = emptyList())
            return
        }
        _uiState.update { it.copy(isReviewing = true, error = null) }
        viewModelScope.launch {
            val review = runCatching {
                reviewDraft(text, _uiState.value.activeModel?.id)
            }.getOrNull()
            _uiState.update {
                it.copy(
                    isReviewing = false,
                    review = review,
                    reviewAnswers = emptyMap(),
                )
            }
        }
    }

    fun answerQuestion(index: Int, answer: String) {
        _uiState.update { current ->
            current.copy(reviewAnswers = current.reviewAnswers + (index to answer))
        }
    }

    fun dismissReview() {
        _uiState.update { it.copy(review = null, reviewAnswers = emptyMap()) }
    }

    /** Runs the improved prompt plus the answers the user picked. */
    fun confirmReview() {
        val state = _uiState.value
        val review = state.review ?: return
        val answers = review.questions.mapIndexedNotNull { index, question ->
            state.reviewAnswers[index]?.let { answer -> "${question.question} → $answer" }
        }
        val text = buildString {
            append(review.improvedPrompt.ifBlank { state.input.trim() })
            if (answers.isNotEmpty()) {
                append("\n\n")
                append(answers.joinToString("\n"))
            }
        }.trim()
        val plan = review.plan
        _uiState.update { it.copy(review = null, reviewAnswers = emptyMap()) }
        execute(text = text, plan = plan)
    }

    /** Skips the suggestions and sends exactly what the user typed. */
    fun sendWithoutReview() {
        val text = _uiState.value.input.trim()
        _uiState.update { it.copy(review = null, reviewAnswers = emptyMap()) }
        execute(text = text, plan = emptyList())
    }

    fun stopGenerating() {
        runController.stop()
        _uiState.update { it.copy(isGenerating = false) }
    }

    /** Toolbar action: ask which model to use, then start the conversation with it. */
    fun requestNewChat() {
        if (_uiState.value.models.isEmpty()) {
            newChat()
            return
        }
        _uiState.update { it.copy(showModelPicker = true, pickerStartsNewChat = true) }
    }

    /** Opens the same sheet without starting a new conversation. */
    fun openModelPicker() {
        _uiState.update { it.copy(showModelPicker = true, pickerStartsNewChat = false) }
    }

    fun dismissModelPicker() {
        _uiState.update { it.copy(showModelPicker = false, pickerStartsNewChat = false) }
    }

    /**
     * Confirms the model for the conversation. The choice becomes the default for
     * later launches, so the agent keeps working with the model you picked.
     */
    fun chooseModel(modelId: String) {
        val startNew = _uiState.value.pickerStartsNewChat
        selectedModelId.value = modelId
        _uiState.update { it.copy(showModelPicker = false, pickerStartsNewChat = false) }
        viewModelScope.launch { runCatching { modelRepository.setDefault(modelId) } }
        if (startNew) newChat()
    }

    fun newChat() {
        runController.stop()
        followLatestConversation = false
        conversationId.value = null
        _uiState.update {
            it.copy(
                conversationId = null,
                messages = emptyList(),
                input = "",
                error = null,
                streamingText = "",
                streamingMessageId = null,
                isGenerating = false,
                toolActivity = emptyList(),
                plan = emptyList(),
                attachments = emptyList(),
                team = emptyList(),
                teamExpanded = false,
            )
        }
    }

    /**
     * Opens an earlier conversation from the history screen. The run controller is
     * stopped first so a half-written answer never lands in the wrong chat.
     */
    fun openConversation(id: String) {
        if (id == _uiState.value.conversationId) return
        runController.stop()
        followLatestConversation = false
        conversationId.value = id
        runController.attachConversation(id)
        _uiState.update {
            it.copy(
                conversationId = id,
                messages = emptyList(),
                input = "",
                error = null,
                streamingText = "",
                streamingMessageId = null,
                isGenerating = false,
                toolActivity = emptyList(),
                plan = emptyList(),
                retry = null,
                reasoningText = "",
                attachments = emptyList(),
                team = emptyList(),
                teamExpanded = false,
            )
        }
    }

    fun deleteCurrentConversation() {
        val id = _uiState.value.conversationId ?: return
        runController.stop()
        viewModelScope.launch {
            chatRepository.deleteConversation(id)
            followLatestConversation = false
            conversationId.value = null
            _uiState.update { it.copy(messages = emptyList(), conversationId = null, error = null) }
        }
    }

    /**
     * Picks up where a cut-off answer stopped. The partial text is already stored,
     * so it is part of the history the model receives.
     */
    fun continueAnswer() {
        if (_uiState.value.isGenerating) return
        execute(text = CONTINUE_INSTRUCTION, plan = emptyList())
    }

    /**
     * "Say that again": removes the last answer *and* the question that produced
     * it, then runs the question fresh. Re-sending without removing would leave
     * the same question twice in the transcript and in the model's context.
     */
    fun regenerateLastAnswer() {
        val state = _uiState.value
        if (state.isGenerating) return
        val messages = state.messages
        val lastAssistantIndex = messages.indexOfLast { it.role == MessageRole.ASSISTANT }
        if (lastAssistantIndex < 0) return
        val questionIndex = (lastAssistantIndex - 1 downTo 0)
            .firstOrNull { messages[it].role == MessageRole.USER } ?: return
        val question = messages[questionIndex]
        if (question.content.isBlank()) {
            // An attachment-only message cannot be rebuilt from the transcript
            // (the file is not stored), so say so instead of doing nothing.
            _uiState.update { it.copy(error = AppError.InvalidInput("regenerate_unavailable")) }
            return
        }
        viewModelScope.launch {
            runCatching {
                chatRepository.deleteMessages(
                    listOf(messages[lastAssistantIndex].id, question.id),
                )
            }
            if (state.teamMode) executeTeam(question.content) else execute(question.content, plan = emptyList())
        }
    }

    fun retryLastMessage() {
        val state = _uiState.value
        val lastUser = state.messages.lastOrNull { it.role == MessageRole.USER } ?: return
        if (state.isGenerating) return
        // Retrying a team answer must go back through the team, not one model.
        if (state.teamMode) {
            executeTeam(lastUser.content)
        } else {
            execute(lastUser.content, plan = emptyList())
        }
    }

    /** Starts the pipeline. The controller owns the run, exactly as for one model. */
    private fun executeTeam(text: String) {
        followLatestConversation = true
        _uiState.update {
            it.copy(
                input = "",
                isGenerating = true,
                error = null,
                streamingText = "",
                streamingMessageId = null,
                toolActivity = emptyList(),
                team = emptyList(),
                teamExpanded = true,
                retry = null,
                attachments = emptyList(),
            )
        }
        val started = runController.start(
            conversationId = conversationId.value,
            text = text,
            modelId = null,
            plan = emptyList(),
            attachments = emptyList(),
            team = true,
        )
        if (!started) {
            _uiState.update { it.copy(isGenerating = false, streamingText = "") }
        }
    }

    private fun execute(text: String, plan: List<String>) {
        val state = _uiState.value
        val attachments = state.attachments
        followLatestConversation = true
        _uiState.update {
            it.copy(
                input = "",
                isGenerating = true,
                error = null,
                streamingText = "",
                streamingMessageId = null,
                toolActivity = emptyList(),
                plan = plan,
                retry = null,
                attachments = emptyList(),
            )
        }
        val started = runController.start(
            conversationId = if (followLatestConversation) conversationId.value else null,
            text = text.ifBlank { attachments.firstOrNull()?.sourceLabel ?: "الملف المرفق" },
            modelId = selectedModelId.value ?: state.activeModel?.id,
            plan = plan,
            attachments = attachments,
        )
        if (!started) {
            // A run is already active. Never leave the composer spinning for a
            // message that was never sent.
            _uiState.update { it.copy(isGenerating = false, streamingText = "") }
        }
    }
}
