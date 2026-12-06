package com.personalaiagent.ui.screens.chat

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AddComment
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.AttachFile
import androidx.compose.material.icons.rounded.Autorenew
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DataUsage
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Error
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.MenuBook
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.SupportAgent
import androidx.compose.material.icons.rounded.TaskAlt
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Undo
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.Workspaces
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.personalaiagent.R
import com.personalaiagent.domain.model.Attachment
import com.personalaiagent.domain.model.ChatMessage
import com.personalaiagent.domain.model.DraftReview
import com.personalaiagent.domain.model.MessageRole
import com.personalaiagent.domain.model.MessageStatus
import com.personalaiagent.domain.model.TokenUsage
import com.personalaiagent.platform.Speaker
import com.personalaiagent.ui.components.ConfirmDialog
import com.personalaiagent.ui.components.GhostButton
import com.personalaiagent.ui.components.GradientButton
import com.personalaiagent.ui.components.RichText
import com.personalaiagent.ui.components.SectionCard
import com.personalaiagent.ui.components.Tag
import com.personalaiagent.ui.components.AuraMark
import com.personalaiagent.ui.components.BrandTopBar
import com.personalaiagent.ui.components.LoadingState
import com.personalaiagent.ui.components.EmptyState
import com.personalaiagent.ui.components.ErrorBanner
import com.personalaiagent.ui.theme.BrandCyan
import com.personalaiagent.ui.theme.BrandSuccess
import com.personalaiagent.ui.theme.BrandWarning
import com.personalaiagent.ui.theme.LocalBrand
import com.personalaiagent.core.SearchText
import com.personalaiagent.ui.util.TimeText
import com.personalaiagent.ui.util.appErrorText
import com.personalaiagent.domain.usecase.agent.Checkpoint
import com.personalaiagent.domain.usecase.agent.DiffLine
import com.personalaiagent.domain.usecase.agent.PendingChange
import com.personalaiagent.domain.usecase.agent.PendingQuestion
import com.personalaiagent.domain.usecase.isRetryable
import com.personalaiagent.domain.usecase.agent.TeamStageStatus
import com.personalaiagent.domain.usecase.agent.TeamStageUi
import com.personalaiagent.domain.usecase.agent.ToolActivityUi
import com.personalaiagent.domain.model.AiModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun ChatScreen(
    viewModel: ChatViewModel,
    onOpenProviders: () -> Unit,
    onOpenModels: () -> Unit,
    onOpenVoice: () -> Unit,
    onOpenTaskLog: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenWorkspace: () -> Unit,
    onOpenHistory: () -> Unit,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val speaker = remember { Speaker(context) }
    val ttsEnabled by rememberUpdatedState(state.ttsEnabled)

    DisposableEffect(Unit) {
        speaker.initialize()
        onDispose { speaker.release() }
    }

    LaunchedEffect(Unit) {
        viewModel.events.collect { event ->
            when (event) {
                is ChatEvent.SpeakAnswer -> if (ttsEnabled) speaker.speak(event.text)
            }
        }
    }

    var showMenu by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var searchOpen by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var highlightedId by remember { mutableStateOf<String?>(null) }
    var showPromptLibrary by remember { mutableStateOf(false) }
    val promptLibrary by viewModel.promptLibrary.collectAsStateWithLifecycle()
    val listState = rememberLazyListState()
    val clipboard = LocalClipboardManager.current
    val contextForTime = LocalContext.current
    val locale = contextForTime.resources.configuration.locales[0]
    val scope = rememberCoroutineScope()

    // Images and PDFs: both are rasterised on device and sent to vision models.
    val attachLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri -> uri?.let(viewModel::attach) }

    // Follow the conversation without fighting the user: the moment they scroll
    // up to read something, auto-scroll stops and a "back to the newest" arrow
    // appears instead. Scrolling them down mid-read loses their place.
    val nearBottom by remember(listState) {
        derivedStateOf {
            val info = listState.layoutInfo
            val last = info.visibleItemsInfo.lastOrNull() ?: return@derivedStateOf true
            last.index >= info.totalItemsCount - 1 &&
                last.offset + last.size <= info.viewportEndOffset + 24
        }
    }
    val atBottom = rememberUpdatedState(nearBottom)

    LaunchedEffect(state.messages.size) {
        if (state.messages.isNotEmpty() && atBottom.value) {
            listState.animateScrollToItem(state.messages.lastIndex)
        }
    }
    LaunchedEffect(state.streamingText) {
        if (state.streamingText.isEmpty() || state.messages.isEmpty()) return@LaunchedEffect
        // Instant, not animated: an animation restarted on every chunk was the
        // stutter that made streaming feel slow.
        if (atBottom.value) listState.scrollToItem(state.messages.lastIndex)
    }

    Column(modifier = Modifier.fillMaxSize().imePadding()) {
        ChatHeader(
            title = stringResource(R.string.app_name),
            // What will actually answer this message: the team, the model, or
            // nothing yet. "Ready" alone told the user nothing.
            subtitle = when {
                state.teamMode -> stringResource(
                    R.string.chat_subtitle_team,
                    state.teamReady,
                )
                state.activeModel != null -> state.activeModel?.displayName
                    ?: stringResource(R.string.chat_subtitle_ready)
                state.hasProviders -> stringResource(R.string.chat_subtitle_ready)
                else -> stringResource(R.string.chat_subtitle_setup)
            },
            online = state.hasProviders,
            actions = {
                // Find a line inside this conversation.
                IconButton(onClick = { searchOpen = !searchOpen; searchQuery = "" }) {
                    Icon(
                        if (searchOpen) Icons.Rounded.SearchOff else Icons.Rounded.Search,
                        contentDescription = stringResource(R.string.chat_search_in_chat),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                // Every saved conversation, one tap from the chat.
                IconButton(onClick = onOpenHistory) {
                    Icon(
                        Icons.Rounded.History,
                        contentDescription = stringResource(R.string.chat_open_history),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                // Undo history: every write the agent made, restorable in one tap.
                IconButton(onClick = viewModel::openChanges) {
                    Icon(
                        Icons.Rounded.Undo,
                        contentDescription = stringResource(R.string.changes_title),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(onClick = onOpenModels) {
                    Icon(
                        Icons.Rounded.Memory,
                        contentDescription = stringResource(R.string.chat_model_picker),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Box {
                    IconButton(onClick = { showMenu = true }) {
                        Icon(
                            Icons.Rounded.MoreVert,
                            contentDescription = stringResource(R.string.a11y_more),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.chat_new)) },
                            leadingIcon = { Icon(Icons.Rounded.AddComment, contentDescription = null) },
                            onClick = {
                                showMenu = false
                                viewModel.requestNewChat()
                            },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.settings_workspace)) },
                            leadingIcon = { Icon(Icons.Rounded.Workspaces, contentDescription = null) },
                            onClick = {
                                showMenu = false
                                onOpenWorkspace()
                            },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.settings_task_log)) },
                            leadingIcon = { Icon(Icons.Rounded.History, contentDescription = null) },
                            onClick = {
                                showMenu = false
                                onOpenTaskLog()
                            },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.settings_title)) },
                            leadingIcon = { Icon(Icons.Rounded.Settings, contentDescription = null) },
                            onClick = {
                                showMenu = false
                                onOpenSettings()
                            },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.chat_delete_conversation)) },
                            leadingIcon = { Icon(Icons.Rounded.DeleteOutline, contentDescription = null) },
                            enabled = state.conversationId != null,
                            onClick = {
                                showMenu = false
                                confirmDelete = true
                            },
                        )
                    }
                }
            },
        )

        // Always reachable while a run is active — even if the user scrolled away.
        AnimatedVisibility(visible = state.isGenerating) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp)
                    .clip(MaterialTheme.shapes.medium)
                    .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f))
                    .padding(start = 12.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CircularProgressIndicator(
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(16.dp),
                    color = MaterialTheme.colorScheme.primary,
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    text = stringResource(R.string.chat_running_background),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = viewModel::stopGenerating) {
                    Icon(Icons.Rounded.Stop, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.chat_stop_generating))
                }
            }
        }

        // "The provider is busy — retrying in 7 s (2/4)": an automatic retry is
        // progress, not an error, so it gets its own calm line instead of a banner.
        AnimatedVisibility(visible = state.retry != null) {
            state.retry?.let { retry ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                        .clip(MaterialTheme.shapes.medium)
                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.08f))
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircularProgressIndicator(
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(14.dp),
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = if (retry.delayMillis >= 1_000L) {
                            stringResource(
                                R.string.chat_retrying,
                                (retry.delayMillis / 1_000L).toInt(),
                                retry.attempt,
                                retry.maxAttempts,
                            )
                        } else {
                            stringResource(R.string.chat_retrying_now, retry.attempt, retry.maxAttempts)
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = retryReason(retry.reason),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        // The team's map: who is working now, what each role produced, and what
        // it cost. Collapsible, and it stays after the run so the answer can be
        // traced back to the role that wrote it.
        TeamPanel(
            stages = state.team,
            running = state.isGenerating,
            expanded = state.teamExpanded,
            onToggle = viewModel::toggleTeamDetails,
        )

        // Search results sit under the header, not over the messages: the list
        // keeps its real indices so a tap can scroll to the actual message.
        if (searchOpen) {
            val results = if (searchQuery.isBlank()) {
                emptyList()
            } else {
                state.messages.mapIndexedNotNull { index, message ->
                    if (!SearchText.contains(message.content, searchQuery)) {
                        null
                    } else {
                        ChatSearchResult(
                            index = index,
                            id = message.id,
                            snippet = SearchText.snippet(message.content, searchQuery),
                        )
                    }
                }.takeLast(40)
            }
            ChatSearchPanel(
                query = searchQuery,
                results = results,
                onQueryChange = { searchQuery = it },
                onClose = {
                    searchOpen = false
                    searchQuery = ""
                },
                onPick = { result ->
                    scope.launch {
                        listState.animateScrollToItem(result.index.coerceAtLeast(0))
                        highlightedId = result.id
                        delay(2_000)
                        if (highlightedId == result.id) highlightedId = null
                    }
                },
            )
        }

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            when {
                state.isLoading -> LoadingState(
                    text = stringResource(R.string.state_loading),
                    modifier = Modifier.align(Alignment.Center),
                )

                !state.hasProviders && !state.teamMode -> SetupProvidersCard(
                    onOpenProviders = onOpenProviders,
                    modifier = Modifier.align(Alignment.Center),
                )

                state.messages.isEmpty() -> EmptyChatState(
                    modifier = Modifier.align(Alignment.Center),
                    hasModels = state.models.isNotEmpty(),
                    hasWorkspace = state.workspaceName != null,
                    onPickModel = viewModel::openModelPicker,
                    onManageModels = onOpenModels,
                    onSuggestion = viewModel::onInputChange,
                )

                else -> LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                ) {
                    items(state.messages.size, key = { state.messages[it].id }) { index ->
                        val message = state.messages[index]
                        val streaming = message.id == state.streamingMessageId
                        val previous = state.messages.getOrNull(index - 1)
                        // A day divider whenever the calendar day changes, so a
                        // week-old chat does not read as one long sitting.
                        if (previous == null ||
                            TimeText.differentDays(previous.createdAt, message.createdAt)
                        ) {
                            Text(
                                text = TimeText.dayLabel(
                                    contextForTime,
                                    message.createdAt,
                                    locale,
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        val highlighted = message.id == highlightedId
                        Box(
                            modifier = Modifier
                                .animateItem()
                                .then(
                                    if (highlighted) {
                                        Modifier
                                            .border(2.dp, BrandCyan, MaterialTheme.shapes.large)
                                            .padding(4.dp)
                                    } else {
                                        Modifier
                                    },
                                ),
                        ) {
                            MessageBubble(
                                message = message,
                                streaming = streaming,
                                streamingText = state.streamingText,
                                isLast = index == state.messages.lastIndex,
                                canRegenerate = !state.isGenerating && !streaming,
                                onRetry = viewModel::retryLastMessage,
                                onContinue = viewModel::continueAnswer,
                                onCopy = { text ->
                                    clipboard.setText(AnnotatedString(text))
                                },
                                onRegenerate = viewModel::regenerateLastAnswer,
                            )
                        }
                    }
                }
            }

            // Reading further up? The newest text is one tap away, and the arrow
            // says whether something new arrived while you were reading.
            // Qualified on purpose: inside `Box` the enclosing `Column` scope is
            // still an implicit receiver, and that overload wins the resolution.
            androidx.compose.animation.AnimatedVisibility(
                visible = !nearBottom && state.messages.isNotEmpty(),
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.align(Alignment.BottomCenter),
            ) {
                Surface(
                    onClick = {
                        scope.launch {
                            if (state.messages.isNotEmpty()) {
                                listState.animateScrollToItem(state.messages.lastIndex)
                            }
                        }
                    },
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    tonalElevation = 3.dp,
                    shadowElevation = 3.dp,
                    modifier = Modifier.padding(bottom = 10.dp),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            Icons.Rounded.KeyboardArrowDown,
                            contentDescription = stringResource(R.string.chat_jump_to_latest),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(17.dp),
                        )
                        if (state.isGenerating) {
                            Spacer(Modifier.width(5.dp))
                            Text(
                                text = stringResource(R.string.chat_jump_new),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                }
            }
        }

        // The arrow the user asked for: one tap shows what the agent is doing
        // (searching, reading, writing) and where it is doing it.
        AgentActivityPanel(
            activities = state.toolActivity,
            plan = state.plan,
            running = state.isGenerating,
            reasoning = state.reasoningText,
            visible = state.showActivity,
            onHide = { viewModel.setActivityVisible(false) },
        )

        AnimatedVisibility(visible = state.workspaceName == null && state.messages.isEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    Icons.Rounded.Workspaces,
                    contentDescription = null,
                    tint = BrandCyan,
                    modifier = Modifier.size(14.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = stringResource(R.string.chat_workspace_prompt),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onOpenWorkspace) {
                    Text(stringResource(R.string.workspace_choose))
                }
            }
        }

        AnimatedVisibility(visible = state.error != null) {
            state.error?.let { error ->
                // "Retry" on a missing key or an empty model list would fail the
                // same way again; only transient failures get the button.
                ErrorBanner(
                    message = appErrorText(error),
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                    onRetry = if (
                        error.isRetryable() && state.messages.any { it.role == MessageRole.USER }
                    ) {
                        viewModel::retryLastMessage
                    } else {
                        null
                    },
                    retryLabel = stringResource(R.string.action_retry),
                    onDismiss = viewModel::clearError,
                )
            }
        }

        Composer(
            state = state,
            onInputChange = viewModel::onInputChange,
            onSend = viewModel::send,
            onStop = viewModel::stopGenerating,
            onMic = onOpenVoice,
            onSelectModel = viewModel::selectModel,
            onOpenModels = onOpenModels,
            onAttach = {
                // Documents and code files too — they are read as text, not pixels.
                attachLauncher.launch(
                    arrayOf("image/*", "application/pdf", "text/*", "application/json"),
                )
            },
            onRemoveAttachment = viewModel::removeAttachment,
            onToggleReview = viewModel::toggleReviewFirst,
            onToggleChatMode = viewModel::togglePlainChat,
            onToggleTeam = viewModel::toggleTeam,
            onOpenPrompts = { showPromptLibrary = true },
            onSavePrompt = viewModel::saveComposerAsPrompt,
        )

        if (showPromptLibrary) {
            PromptLibraryDialog(
                prompts = promptLibrary,
                onUse = { prompt ->
                    viewModel.usePrompt(prompt)
                    showPromptLibrary = false
                },
                onDelete = viewModel::deletePrompt,
                onDismiss = { showPromptLibrary = false },
            )
        }
    }

    // The `question` tool suspends the run until this is answered — so the dialog
    // is part of the conversation, not a notification.
    state.pendingQuestion?.let { question ->
        AgentQuestionDialog(
            question = question,
            onAnswer = viewModel::answerQuestion,
            onDismiss = viewModel::dismissQuestion,
        )
    }

    // The write gate: the run is suspended until this is answered.
    state.pendingChange?.let { change ->
        ChangeApprovalDialog(
            change = change,
            onApprove = viewModel::approveChange,
            onReject = viewModel::rejectChange,
            onAlways = viewModel::approveAllChanges,
        )
    }

    if (state.checkpointsOpen) {
        CheckpointsDialog(
            checkpoints = state.checkpoints,
            loading = state.checkpointsLoading,
            restoring = state.restoringCheckpoint,
            restoredPath = state.restoredPath,
            onRestore = viewModel::restoreCheckpoint,
            onClear = viewModel::clearCheckpoints,
            onDismiss = viewModel::closeChanges,
        )
    }

    if (state.showModelPicker) {
        ModelPickerDialog(
            models = state.models,
            selectedId = state.activeModel?.id,
            startingNewChat = state.pickerStartsNewChat,
            onPick = viewModel::chooseModel,
            onDismiss = viewModel::dismissModelPicker,
        )
    }

    state.review?.let { review ->
        ReviewDialog(
            review = review,
            input = state.input,
            answers = state.reviewAnswers,
            onAnswer = viewModel::answerQuestion,
            onConfirm = viewModel::confirmReview,
            onSendAsIs = viewModel::sendWithoutReview,
            onDismiss = viewModel::dismissReview,
        )
    }

    if (confirmDelete) {
        ConfirmDialog(
            title = stringResource(R.string.chat_delete_conversation),
            body = stringResource(R.string.privacy_clear_chat_body),
            confirmLabel = stringResource(R.string.action_delete),
            dismissLabel = stringResource(R.string.action_cancel),
            destructive = true,
            onConfirm = {
                confirmDelete = false
                viewModel.deleteCurrentConversation()
            },
            onDismiss = { confirmDelete = false },
        )
    }
}

// --------------------------------------------------------------------- pieces

@Composable
private fun SetupProvidersCard(onOpenProviders: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = stringResource(R.string.chat_setup_title),
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = stringResource(R.string.chat_setup_body),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(20.dp))
        GradientButton(
            text = stringResource(R.string.chat_setup_action),
            onClick = onOpenProviders,
            modifier = Modifier.widthIn(max = 320.dp),
        )
    }
}

@Composable
private fun EmptyChatState(
    modifier: Modifier = Modifier,
    hasModels: Boolean,
    hasWorkspace: Boolean,
    onPickModel: () -> Unit,
    onManageModels: () -> Unit,
    onSuggestion: (String) -> Unit,
) {
    Column(
        modifier = modifier
            .padding(horizontal = 24.dp)
            .verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        AuraMark(size = 76.dp, animated = true)
        Spacer(Modifier.height(14.dp))
        Text(
            text = stringResource(R.string.chat_empty_title),
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = stringResource(R.string.chat_empty_body),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(18.dp))

        if (hasModels) {
            // Real starters instead of a blank box: each one is a sentence this
            // agent can actually act on with the tools it has, and tapping it
            // fills the composer so it can be edited before sending.
            val starters = buildList {
                if (hasWorkspace) add(R.string.chat_starter_files)
                add(R.string.chat_starter_research)
                add(R.string.chat_starter_plan)
            }
            starters.forEach { starter ->
                val text = stringResource(starter)
                Surface(
                    onClick = { onSuggestion(text) },
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                    modifier = Modifier
                        .widthIn(max = 360.dp)
                        .fillMaxWidth()
                        .padding(vertical = 3.dp),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            Icons.Rounded.Lightbulb,
                            contentDescription = null,
                            tint = BrandCyan,
                            modifier = Modifier.size(15.dp),
                        )
                        Spacer(Modifier.width(9.dp))
                        Text(
                            text = text,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            TextButton(onClick = onPickModel) {
                Text(
                    text = stringResource(R.string.chat_empty_switch_model),
                    style = MaterialTheme.typography.labelMedium,
                )
            }
        } else {
            GradientButton(
                text = stringResource(R.string.chat_empty_choose_model),
                onClick = onPickModel,
                modifier = Modifier.widthIn(max = 320.dp),
            )
            Spacer(Modifier.height(6.dp))
            TextButton(onClick = onManageModels) {
                Text(
                    text = stringResource(R.string.chat_model_picker),
                    style = MaterialTheme.typography.labelMedium,
                )
            }
        }
    }
}

/** One hit inside the open conversation. */
private data class ChatSearchResult(val index: Int, val id: String, val snippet: String)

/**
 * Search inside this conversation. Results are snippets, not whole messages: the
 * point is to recognise the line and jump to it, not to read the chat again in a
 * second list.
 */
@Composable
private fun ChatSearchPanel(
    query: String,
    results: List<ChatSearchResult>,
    onQueryChange: (String) -> Unit,
    onClose: () -> Unit,
    onPick: (ChatSearchResult) -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 6.dp),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 4.dp,
        shadowElevation = 4.dp,
    ) {
        Column(modifier = Modifier.padding(8.dp)) {
            OutlinedTextField(
                value = query,
                onValueChange = onQueryChange,
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                placeholder = {
                    Text(
                        text = stringResource(R.string.chat_search_hint),
                        style = MaterialTheme.typography.bodySmall,
                    )
                },
                leadingIcon = {
                    Icon(
                        Icons.Rounded.Search,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                },
                trailingIcon = {
                    IconButton(onClick = onClose) {
                        Icon(
                            Icons.Rounded.Close,
                            contentDescription = stringResource(R.string.action_close),
                            modifier = Modifier.size(18.dp),
                        )
                    }
                },
                textStyle = MaterialTheme.typography.bodyMedium,
            )
            if (query.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                if (results.isEmpty()) {
                    Text(
                        text = stringResource(R.string.chat_search_empty),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                    )
                } else {
                    Text(
                        text = stringResource(R.string.chat_search_count, results.size),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 8.dp),
                    )
                    Column(
                        modifier = Modifier
                            .heightIn(max = 230.dp)
                            .verticalScroll(rememberScrollState()),
                    ) {
                        results.forEach { result ->
                            Text(
                                text = result.snippet,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(MaterialTheme.shapes.small)
                                    .clickable { onPick(result) }
                                    .padding(horizontal = 8.dp, vertical = 7.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * The team's map for the current request: who is working now, what each role
 * handed over, and what it cost. It stays on screen after the run so an answer
 * can always be traced back to the role that wrote it.
 */
@Composable
private fun TeamPanel(
    stages: List<TeamStageUi>,
    running: Boolean,
    expanded: Boolean,
    onToggle: () -> Unit,
) {
    if (stages.isEmpty()) return
    val done = stages.count { it.status == TeamStageStatus.DONE }
    val tokens = stages.sumOf { it.tokens }
    val delivered = stages.lastOrNull { it.status == TeamStageStatus.DONE }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.28f),
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(CircleShape)
                    .clickable(onClick = onToggle),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    Icons.Rounded.Groups,
                    contentDescription = null,
                    tint = BrandCyan,
                    modifier = Modifier.size(15.dp),
                )
                Spacer(Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.team_panel_title),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = if (running || delivered == null) {
                            stringResource(R.string.chat_running_background)
                        } else {
                            stringResource(
                                R.string.team_last_delivered,
                                "${delivered.emoji} ${delivered.name}",
                            )
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    text = "$done/${stages.size}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (tokens > 0) {
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.team_panel_tokens, tokens.toString()),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.width(4.dp))
                Icon(
                    if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = stringResource(
                        if (expanded) R.string.team_panel_hide else R.string.team_panel_details,
                    ),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(17.dp),
                )
            }

            Spacer(Modifier.height(7.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                stages.forEach { stage -> TeamStageChip(stage) }
            }

            AnimatedVisibility(visible = expanded) {
                Column {
                    stages.forEach { stage -> TeamStageDetail(stage) }
                }
            }
        }
    }
}

@Composable
private fun TeamStageChip(stage: TeamStageUi) {
    val color = when (stage.status) {
        TeamStageStatus.WAITING -> MaterialTheme.colorScheme.onSurfaceVariant
        TeamStageStatus.RUNNING -> BrandWarning
        TeamStageStatus.DONE -> BrandSuccess
        TeamStageStatus.FAILED -> MaterialTheme.colorScheme.error
    }
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(color.copy(alpha = 0.13f))
            .padding(horizontal = 9.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text = stage.emoji, fontSize = 11.sp)
        Spacer(Modifier.width(5.dp))
        Text(
            text = stage.name,
            style = MaterialTheme.typography.labelSmall,
            color = color,
            maxLines = 1,
        )
        if (stage.status == TeamStageStatus.RUNNING) {
            Spacer(Modifier.width(5.dp))
            CircularProgressIndicator(
                strokeWidth = 1.5.dp,
                color = color,
                modifier = Modifier.size(10.dp),
            )
        }
    }
}

@Composable
private fun TeamStageDetail(stage: TeamStageUi) {
    val label = when (stage.status) {
        TeamStageStatus.WAITING -> stringResource(R.string.team_panel_stage_waiting)
        TeamStageStatus.RUNNING -> stringResource(R.string.team_panel_stage_running)
        TeamStageStatus.DONE -> stringResource(R.string.team_panel_stage_done)
        TeamStageStatus.FAILED -> stringResource(R.string.team_panel_stage_failed)
    }
    Column(modifier = Modifier.padding(top = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "${stage.emoji} ${stage.name}",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (stage.tokens > 0) {
                Spacer(Modifier.width(6.dp))
                Text(
                    text = stringResource(R.string.team_panel_tokens, stage.tokens.toString()),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        val body = stage.error ?: stage.summary.ifBlank { stage.text }
        if (body.isNotBlank()) {
            Text(
                text = body.take(300),
                style = MaterialTheme.typography.bodySmall,
                color = if (stage.error != null) MaterialTheme.colorScheme.error
                else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
    }
}

/**
 * "What is the agent doing?" — the row the user asked for.
 *
 * Collapsed it reports the live step ("Reading a file · notes/todo.md"); the arrow
 * opens the model's own reasoning, the plan, and every tool call with what went in
 * and what came back. It can be hidden for good from here or from Settings.
 */
@Composable
private fun AgentActivityPanel(
    activities: List<ToolActivityUi>,
    plan: List<String>,
    running: Boolean,
    reasoning: String,
    visible: Boolean,
    onHide: () -> Unit,
) {
    if (!visible) return
    if (activities.isEmpty() && plan.isEmpty() && reasoning.isBlank() && !running) return

    var expanded by rememberSaveable { mutableStateOf(false) }
    // Open when real work starts so the user sees activity without hunting for it.
    LaunchedEffect(running, activities.size) {
        if (running && activities.isNotEmpty()) expanded = true
    }
    val arrow by animateFloatAsState(if (expanded) 180f else 0f, label = "agent-arrow")
    val latest = activities.lastOrNull()
    val latestLabel = when {
        latest != null -> {
            val label = toolLabel(latest.toolName)
            if (latest.detail.isBlank()) label else "$label · ${latest.detail}"
        }
        reasoning.isNotBlank() -> stringResource(R.string.agent_thinking)
        else -> stringResource(R.string.agent_activity_empty)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 2.dp)
            .animateContentSize(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(MaterialTheme.shapes.medium)
                .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.72f))
                .clickable { expanded = !expanded }
                .padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (running) {
                CircularProgressIndicator(
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(15.dp),
                    color = MaterialTheme.colorScheme.primary,
                )
            } else {
                Icon(
                    Icons.Rounded.TaskAlt,
                    contentDescription = null,
                    tint = BrandSuccess,
                    modifier = Modifier.size(15.dp),
                )
            }
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(
                        if (running) R.string.agent_activity_running else R.string.agent_activity_done,
                    ),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = latestLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (activities.isNotEmpty()) {
                Text(
                    text = stringResource(R.string.agent_activity_steps, activities.size),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Icon(
                imageVector = Icons.Rounded.ExpandMore,
                contentDescription = stringResource(
                    if (expanded) R.string.agent_activity_hide else R.string.agent_activity_show,
                ),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp).rotate(arrow),
            )
            IconButton(onClick = onHide, modifier = Modifier.size(32.dp)) {
                Icon(
                    Icons.Rounded.VisibilityOff,
                    contentDescription = stringResource(R.string.agent_activity_hide_all),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp),
                )
            }
        }

        AnimatedVisibility(
            visible = expanded,
            enter = fadeIn() + expandVertically(),
            exit = fadeOut() + shrinkVertically(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp)
                    .clip(MaterialTheme.shapes.medium)
                    .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.55f))
                    .padding(horizontal = 12.dp, vertical = 10.dp)
                    .heightIn(max = 260.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                if (reasoning.isNotBlank()) {
                    Text(
                        text = stringResource(R.string.agent_thinking),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        text = reasoning.takeLast(1_200),
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Serif),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp, bottom = 10.dp),
                    )
                }

                if (plan.isNotEmpty()) {
                    Text(
                        text = stringResource(R.string.agent_activity_plan),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    plan.forEachIndexed { index, step ->
                        Text(
                            text = "${index + 1}. $step",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(start = 2.dp, top = 2.dp),
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                }

                activities.forEachIndexed { index, activity ->
                    if (index > 0) {
                        Box(
                            modifier = Modifier
                                .padding(start = 6.dp, top = 6.dp, bottom = 6.dp)
                                .width(1.dp)
                                .height(10.dp)
                                .background(MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)),
                        )
                    }
                    Row(verticalAlignment = Alignment.Top) {
                        Icon(
                            imageVector = if (activity.ok) Icons.Rounded.CheckCircle else Icons.Rounded.ErrorOutline,
                            contentDescription = stringResource(
                                if (activity.ok) R.string.chat_tool_done else R.string.chat_tool_failed,
                            ),
                            tint = if (activity.ok) BrandSuccess else MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(13.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = toolLabel(activity.toolName),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            if (activity.detail.isNotBlank()) {
                                Text(
                                    text = "→ ${activity.detail}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            if (activity.output.isNotBlank()) {
                                Text(
                                    text = "← ${activity.output.replace('\n', ' ').take(160)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Wordmark header: pyramid mark, serif AURA, gold hairline and a live status dot. */
@Composable
private fun ChatHeader(
    title: String,
    subtitle: String?,
    online: Boolean,
    actions: @Composable RowScope.() -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 14.dp, end = 4.dp, top = 12.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AuraMark(size = 30.dp, animated = online)
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title.uppercase(),
                style = MaterialTheme.typography.titleLarge.copy(
                    fontFamily = FontFamily.Serif,
                    letterSpacing = 4.sp,
                ),
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Box(
                modifier = Modifier
                    .padding(top = 4.dp)
                    .width(52.dp)
                    .height(1.dp)
                    .background(
                        Brush.horizontalGradient(
                            listOf(Color.Transparent, MaterialTheme.colorScheme.primary, Color.Transparent),
                        ),
                    ),
            )
            if (subtitle != null) {
                Row(
                    modifier = Modifier.padding(top = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(if (online) BrandSuccess else BrandWarning),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        actions()
    }
}

/** Human label for an agent tool: "Reading a file", not "read_file". */
/** One short phrase for why the request is being retried. */
@Composable
private fun retryReason(reason: String): String = when (reason) {
    "rate_limited" -> stringResource(R.string.retry_reason_rate_limited)
    "timeout" -> stringResource(R.string.retry_reason_timeout)
    "network" -> stringResource(R.string.retry_reason_network)
    "context_too_long" -> stringResource(R.string.retry_reason_context_too_long)
    else -> stringResource(R.string.retry_reason_http)
}

@Composable
private fun toolLabel(toolName: String): String = stringResource(
    when (toolName) {
        "list_files" -> R.string.tool_list_files
        "read_file" -> R.string.tool_read_file
        "write_file" -> R.string.tool_write_file
        "append_file" -> R.string.tool_append_file
        "create_folder" -> R.string.tool_create_folder
        "delete_path" -> R.string.tool_delete_path
        "list_apps" -> R.string.tool_list_apps
        "open_app" -> R.string.tool_open_app
        "web_search" -> R.string.tool_web_search
        "open_url" -> R.string.tool_open_url
        "generate_image" -> R.string.tool_generate_image
        "export_pdf" -> R.string.tool_export_pdf
        "read" -> R.string.tool_read
        "edit" -> R.string.tool_edit
        "patch" -> R.string.tool_patch
        "grep" -> R.string.tool_grep
        "glob" -> R.string.tool_glob
        "shell" -> R.string.tool_shell
        "diagnostics" -> R.string.tool_diagnostics
        "question" -> R.string.tool_question
        "skill" -> R.string.tool_skill
        "remember" -> R.string.tool_remember
        else -> R.string.tool_generic
    },
)

/** The "which model?" sheet: shown before a new chat and when switching mid-chat. */
@Composable
private fun ModelPickerDialog(
    models: List<AiModel>,
    selectedId: String?,
    startingNewChat: Boolean,
    onPick: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.chat_model_pick_title)) },
        text = {
            Column {
                Text(
                    text = stringResource(
                        if (startingNewChat) R.string.chat_model_pick_new_body else R.string.chat_model_pick_switch_body,
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(10.dp))
                LazyColumn(modifier = Modifier.heightIn(max = 320.dp)) {
                    items(models, key = { it.id }) { model ->
                        val active = model.id == selectedId
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(MaterialTheme.shapes.medium)
                                .background(
                                    if (active) MaterialTheme.colorScheme.primary.copy(alpha = 0.10f)
                                    else Color.Transparent,
                                )
                                .clickable { onPick(model.id) }
                                .padding(horizontal = 8.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                Icons.Rounded.Memory,
                                contentDescription = null,
                                tint = if (active) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = model.displayName,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = model.providerName,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            if (model.isDefault) {
                                Tag(text = stringResource(R.string.chat_model_default_tag), color = BrandCyan)
                            } else if (active) {
                                Icon(
                                    Icons.Rounded.CheckCircle,
                                    contentDescription = stringResource(R.string.models_active),
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        },
        containerColor = MaterialTheme.colorScheme.surface,
        shape = MaterialTheme.shapes.large,
        tonalElevation = 0.dp,
    )
}

@Composable
private fun MessageBubble(
    message: ChatMessage,
    streaming: Boolean,
    streamingText: String,
    isLast: Boolean,
    canRegenerate: Boolean,
    onRetry: () -> Unit,
    onContinue: () -> Unit,
    onCopy: (String) -> Unit,
    onRegenerate: () -> Unit,
) {
    val isUser = message.role == MessageRole.USER
    val context = LocalContext.current
    // The usual "copied" tick: it disappears on its own, so no dialog is needed.
    var copied by remember(message.id) { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied) {
            kotlinx.coroutines.delay(1_600)
            copied = false
        }
    }
    val palette = LocalBrand.current
    val displayText = when {
        streaming && streamingText.isNotEmpty() -> streamingText
        else -> message.content
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start,
        verticalAlignment = Alignment.Top,
    ) {
        if (!isUser) {
            // Gold-ringed serif "A", the agent's mark in the AURA identity.
            Box(
                modifier = Modifier
                    .padding(end = 10.dp)
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.6f)),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "A",
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontFamily = FontFamily.Serif,
                        fontStyle = androidx.compose.ui.text.font.FontStyle.Italic,
                    ),
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }

        Column(
            // A bubble hugs its text; an answer uses the full width next to the
            // avatar, because a long reply squeezed into a bubble is hard to read.
            modifier = if (isUser) Modifier.widthIn(max = 340.dp) else Modifier.weight(1f),
            horizontalAlignment = if (isUser) Alignment.End else Alignment.Start,
        ) {
            if (isUser) {
                Box(
                    modifier = Modifier
                        .clip(
                            RoundedCornerShape(
                                topStart = 18.dp,
                                topEnd = 4.dp,
                                bottomEnd = 18.dp,
                                bottomStart = 18.dp,
                            ),
                        )
                        .background(palette.bubbleUser),
                ) {
                    SelectionContainer {
                        Text(
                            text = displayText,
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.background,
                            modifier = Modifier.padding(horizontal = 15.dp, vertical = 11.dp),
                        )
                    }
                }
            } else {
                Column {
                    if (displayText.isEmpty() && streaming) {
                        TypingIndicator()
                    } else {
                        SelectionContainer {
                            RichText(
                                text = displayText,
                                color = MaterialTheme.colorScheme.onBackground,
                            )
                        }
                        if (streaming) {
                            Spacer(Modifier.height(4.dp))
                            TypingIndicator(compact = true)
                        }
                    }
                }
            }

            val replyTokens = (message.tokenIn ?: 0) + (message.tokenOut ?: 0)
            if (!streaming) {
                Spacer(Modifier.height(1.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(top = 2.dp),
                ) {
                    // When it was said, and what the provider reported it cost.
                    Text(
                        text = TimeText.time(context, message.createdAt),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                    )
                    if (!isUser && replyTokens > 0) {
                        Text(
                            text = " · " + stringResource(
                                R.string.chat_reply_tokens,
                                TokenUsage(message.tokenIn ?: 0, message.tokenOut ?: 0).short(),
                            ),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                        )
                    }
                    if (!isUser) {
                        MessageAction(
                            icon = if (copied) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                            label = stringResource(
                                if (copied) R.string.chat_copied else R.string.chat_copy,
                            ),
                            tint = if (copied) BrandSuccess
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                            onClick = {
                                onCopy(displayText)
                                copied = true
                            },
                        )
                        // Re-asking the same question is expected whenever the
                        // answer missed; it is the answer that gets replaced.
                        if (isLast && canRegenerate && message.content.isNotBlank()) {
                            MessageAction(
                                icon = Icons.Rounded.Autorenew,
                                label = stringResource(R.string.chat_regenerate),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                onClick = onRegenerate,
                            )
                        }
                    }
                }
            }

            if (message.status == MessageStatus.FAILED) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Rounded.ErrorOutline,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(14.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = stringResource(R.string.chat_message_failed),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                    if (!streaming) {
                        TextButton(onClick = onRetry) {
                            Text(stringResource(R.string.chat_retry_failed), style = MaterialTheme.typography.labelSmall)
                        }
                        // A cut-off answer can be resumed instead of regenerated.
                        if (message.content.isNotBlank()) {
                            TextButton(onClick = onContinue) {
                                Text(
                                    stringResource(R.string.chat_continue_answer),
                                    style = MaterialTheme.typography.labelSmall,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/** One tiny text+icon button under a message: copy, regenerate. */
@Composable
private fun MessageAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    tint: Color,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .padding(start = 6.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 7.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(13.dp))
        Spacer(Modifier.width(4.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = tint,
        )
    }
}

@Composable
private fun TypingIndicator(compact: Boolean = false) {
    val transition = rememberInfiniteTransition(label = "typing")
    val alpha by transition.animateFloat(
        initialValue = 0.35f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(700), RepeatMode.Reverse),
        label = "typing-alpha",
    )
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (!compact) {
            Text(
                text = stringResource(R.string.chat_thinking),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            Box(
                Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(BrandCyan.copy(alpha = alpha)),
            )
        }
    }
}

@Composable
private fun AttachmentChip(attachment: Attachment, onRemove: () -> Unit) {
    Row(
        modifier = Modifier
            .clip(MaterialTheme.shapes.small)
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(start = 10.dp, end = 2.dp, top = 2.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            Icons.Rounded.AttachFile,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(14.dp),
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = attachment.sourceLabel ?: attachment.name,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            modifier = Modifier.widthIn(max = 160.dp),
        )
        IconButton(onClick = onRemove, modifier = Modifier.size(26.dp)) {
            Icon(
                Icons.Rounded.Close,
                contentDescription = stringResource(R.string.action_remove),
                modifier = Modifier.size(14.dp),
            )
        }
    }
}

/**
 * The library itself. Tapping a prompt writes it into the composer and closes —
 * it does not send, because the asking is the user's step, not the list's.
 */
@Composable
private fun PromptLibraryDialog(
    prompts: List<com.personalaiagent.domain.model.Prompt>,
    onUse: (com.personalaiagent.domain.model.Prompt) -> Unit,
    onDelete: (com.personalaiagent.domain.model.Prompt) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.prompts_title)) },
        text = {
            if (prompts.isEmpty()) {
                Text(
                    text = stringResource(R.string.prompts_empty),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Column(
                    modifier = Modifier
                        .heightIn(max = 380.dp)
                        .verticalScroll(rememberScrollState()),
                ) {
                    prompts.forEachIndexed { index, prompt ->
                        if (index > 0) com.personalaiagent.ui.components.Divider()
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onUse(prompt) }
                                .padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = prompt.title,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = prompt.body,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            IconButton(onClick = { onDelete(prompt) }) {
                                Icon(
                                    Icons.Rounded.DeleteOutline,
                                    contentDescription = stringResource(R.string.action_delete),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_close)) }
        },
        containerColor = MaterialTheme.colorScheme.surface,
        shape = MaterialTheme.shapes.large,
    )
}

@Composable
private fun Composer(
    state: ChatUiState,
    onInputChange: (String) -> Unit,
    onSend: () -> Unit,
    onStop: () -> Unit,
    onMic: () -> Unit,
    onSelectModel: (String) -> Unit,
    onOpenModels: () -> Unit,
    onAttach: () -> Unit,
    onRemoveAttachment: (Int) -> Unit,
    onToggleReview: () -> Unit,
    onToggleChatMode: () -> Unit,
    onToggleTeam: () -> Unit,
    onOpenPrompts: () -> Unit,
    onSavePrompt: () -> Unit,
) {
    var modelMenu by remember { mutableStateOf(false) }

    Surface(color = MaterialTheme.colorScheme.surface, tonalElevation = 0.dp) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 6.dp),
        ) {
            // One compact meta row. The old composer stacked a row of model chips,
            // a second row of controls and then the field — three bands tall, each
            // with its own pill sizes. The active model and the review switch live
            // here, and everything else moved into the single rounded field.
            if (state.models.isNotEmpty() || state.reviewFirst || state.teamRoles.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    if (state.models.isNotEmpty()) {
                        Box {
                            Row(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .clickable { modelMenu = true }
                                    .padding(horizontal = 8.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    Icons.Rounded.Memory,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(13.dp),
                                )
                                Spacer(Modifier.width(5.dp))
                                Text(
                                    text = state.activeModel?.displayName
                                        ?: stringResource(R.string.chat_no_models),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    // The team chip shares this row; the model name
                                    // gives up the space, not the controls.
                                    modifier = Modifier.widthIn(
                                        max = if (state.teamRoles.isNotEmpty()) 116.dp else 168.dp,
                                    ),
                                )
                                Icon(
                                    Icons.Rounded.ArrowDropDown,
                                    contentDescription = stringResource(R.string.a11y_current_model),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(15.dp),
                                )
                            }
                            DropdownMenu(expanded = modelMenu, onDismissRequest = { modelMenu = false }) {
                                state.models.forEach { model ->
                                    DropdownMenuItem(
                                        text = {
                                            Column {
                                                Text(model.displayName, style = MaterialTheme.typography.bodyMedium)
                                                Text(
                                                    model.providerName,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                            }
                                        },
                                        trailingIcon = {
                                            if (model.id == state.activeModel?.id) {
                                                Tag(text = stringResource(R.string.models_active))
                                            }
                                        },
                                        onClick = {
                                            modelMenu = false
                                            onSelectModel(model.id)
                                        },
                                    )
                                }
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.models_title)) },
                                    leadingIcon = { Icon(Icons.Rounded.Memory, contentDescription = null) },
                                    onClick = {
                                        modelMenu = false
                                        onOpenModels()
                                    },
                                )
                            }
                        }
                    } else {
                        Spacer(Modifier.width(0.dp))
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (state.tokens.total > 0) {
                            // What this conversation has cost so far, from the log.
                            Row(
                                modifier = Modifier.padding(end = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    Icons.Rounded.DataUsage,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(12.dp),
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    text = stringResource(
                                        R.string.chat_tokens,
                                        state.tokens.short(),
                                    ),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        // The switch the brief asked for: route this message through
                        // the team instead of the single model.
                        if (state.teamRoles.isNotEmpty()) {
                            Row(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .clickable(onClick = onToggleTeam)
                                    .background(
                                        if (state.teamMode) {
                                            MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                                        } else {
                                            Color.Transparent
                                        },
                                    )
                                    .padding(horizontal = 8.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    Icons.Rounded.Groups,
                                    contentDescription = null,
                                    tint = if (state.teamMode) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(14.dp),
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    text = stringResource(R.string.chat_team_toggle),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (state.teamMode) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    text = "${state.teamReady}/${state.teamRoles.size}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Spacer(Modifier.width(4.dp))
                        }
                        // Chat or agent: the same model, with or without tools.
                        Row(
                            modifier = Modifier
                                .clip(CircleShape)
                                .clickable(onClick = onToggleChatMode)
                                .background(
                                    if (state.plainChat) {
                                        MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                                    } else {
                                        Color.Transparent
                                    },
                                )
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = if (state.plainChat) {
                                    Icons.Rounded.ChatBubbleOutline
                                } else {
                                    Icons.Rounded.SupportAgent
                                },
                                contentDescription = stringResource(
                                    if (state.plainChat) {
                                        R.string.chat_mode_plain_hint
                                    } else {
                                        R.string.chat_mode_agent_hint
                                    },
                                ),
                                tint = if (state.plainChat) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(13.dp),
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = stringResource(
                                    if (state.plainChat) R.string.chat_mode_plain
                                    else R.string.chat_mode_agent,
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = if (state.plainChat) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Spacer(Modifier.width(4.dp))
                        Row(
                            modifier = Modifier
                                .clip(CircleShape)
                                .clickable(onClick = onToggleReview)
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                Icons.Rounded.Tune,
                                contentDescription = null,
                                tint = if (state.reviewFirst) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(13.dp),
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = stringResource(R.string.chat_review_toggle),
                                style = MaterialTheme.typography.labelSmall,
                                color = if (state.reviewFirst) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                Spacer(Modifier.height(6.dp))
            }

            if (state.attachments.isNotEmpty()) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(state.attachments.size) { index ->
                        AttachmentChip(
                            attachment = state.attachments[index],
                            onRemove = { onRemoveAttachment(index) },
                        )
                    }
                }
                Spacer(Modifier.height(6.dp))
            }

            // The field itself: one rounded card that grows with the text, with
            // its own toolbar underneath — so the composer never changes shape.
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(22.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                border = androidx.compose.foundation.BorderStroke(
                    1.dp,
                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                ),
            ) {
                Column(modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 2.dp, bottom = 4.dp)) {
                    TextField(
                        value = state.input,
                        onValueChange = onInputChange,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 54.dp, max = 140.dp),
                        placeholder = {
                            Text(
                                text = stringResource(R.string.chat_input_hint),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                            )
                        },
                        textStyle = MaterialTheme.typography.bodyLarge,
                        maxLines = 6,
                        colors = TextFieldDefaults.colors(
                            focusedContainerColor = Color.Transparent,
                            unfocusedContainerColor = Color.Transparent,
                            disabledContainerColor = Color.Transparent,
                            focusedIndicatorColor = Color.Transparent,
                            unfocusedIndicatorColor = Color.Transparent,
                            disabledIndicatorColor = Color.Transparent,
                        ),
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconButton(
                            onClick = onAttach,
                            enabled = !state.isAttaching,
                            modifier = Modifier.size(34.dp),
                        ) {
                            if (state.isAttaching) {
                                CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(15.dp))
                            } else {
                                Icon(
                                    Icons.Rounded.AttachFile,
                                    contentDescription = stringResource(R.string.chat_attach),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(19.dp),
                                )
                            }
                        }
                        IconButton(onClick = onMic, modifier = Modifier.size(34.dp)) {
                            Icon(
                                Icons.Rounded.Mic,
                                contentDescription = stringResource(R.string.a11y_mic),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(19.dp),
                            )
                        }
                        // The prompt library: saved instructions, one tap away.
                        IconButton(onClick = onOpenPrompts, modifier = Modifier.size(34.dp)) {
                            Icon(
                                Icons.Rounded.MenuBook,
                                contentDescription = stringResource(R.string.prompts_open),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(19.dp),
                            )
                        }
                        // And the way in: whatever is typed becomes a saved prompt.
                        IconButton(
                            onClick = onSavePrompt,
                            enabled = state.input.isNotBlank(),
                            modifier = Modifier.size(34.dp),
                        ) {
                            Icon(
                                Icons.Rounded.BookmarkAdd,
                                contentDescription = stringResource(R.string.prompts_save),
                                tint = if (state.input.isNotBlank()) {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
                                },
                                modifier = Modifier.size(19.dp),
                            )
                        }
                        Spacer(Modifier.weight(1f))
                        if (state.isGenerating) {
                            IconButton(
                                onClick = onStop,
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.error.copy(alpha = 0.14f)),
                            ) {
                                Icon(
                                    Icons.Rounded.Stop,
                                    contentDescription = stringResource(R.string.chat_stop_generating),
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        } else if (state.isReviewing) {
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.surfaceVariant),
                                contentAlignment = Alignment.Center,
                            ) {
                                CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                            }
                        } else {
                            IconButton(
                                onClick = onSend,
                                enabled = state.canSend,
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(CircleShape)
                                    .background(
                                        if (state.canSend) MaterialTheme.colorScheme.onBackground
                                        else MaterialTheme.colorScheme.surfaceVariant,
                                    ),
                            ) {
                                Icon(
                                    Icons.AutoMirrored.Rounded.Send,
                                    contentDescription = stringResource(R.string.a11y_send),
                                    tint = if (state.canSend) MaterialTheme.colorScheme.background
                                    else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(17.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * A real question from the agent: the run is waiting on the other side of this
 * dialog, so answering continues the same task instead of starting a new one.
 */
@Composable
private fun AgentQuestionDialog(
    question: PendingQuestion,
    onAnswer: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var text by remember(question.id) { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("A", style = MaterialTheme.typography.titleMedium.copy(fontFamily = FontFamily.Serif))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.agent_question_title))
            }
        },
        text = {
            Column {
                Text(question.question, style = MaterialTheme.typography.bodyMedium)
                if (question.options.isNotEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    question.options.forEach { option ->
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 3.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { onAnswer(option) },
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                        ) {
                            Text(
                                text = option,
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                            )
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text(stringResource(R.string.agent_question_hint)) },
                    maxLines = 3,
                    textStyle = MaterialTheme.typography.bodyMedium,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onAnswer(text) }, enabled = text.isNotBlank()) {
                Text(stringResource(R.string.agent_question_send))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.agent_question_skip)) }
        },
    )
}

/**
 * The "before we start" sheet: how clear the request is, what the agent plans to
 * do, and up to three questions whose answers make the result better.
 */
@Composable
private fun ReviewDialog(
    review: DraftReview,
    input: String,
    answers: Map<Int, String>,
    onAnswer: (Int, String) -> Unit,
    onConfirm: () -> Unit,
    onSendAsIs: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Lightbulb, contentDescription = null, tint = BrandWarning)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.review_title))
            }
        },
        text = {
            Column(modifier = Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState())) {
                Text(
                    text = stringResource(R.string.review_body),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (review.plan.isNotEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = stringResource(R.string.chat_plan_title),
                        style = MaterialTheme.typography.labelLarge,
                    )
                    review.plan.forEachIndexed { index, step ->
                        Row(modifier = Modifier.padding(top = 2.dp)) {
                            Text("${index + 1}.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.width(6.dp))
                            Text(step, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }

                if (review.questions.isNotEmpty()) {
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = stringResource(R.string.review_questions_title),
                        style = MaterialTheme.typography.labelLarge,
                    )
                    review.questions.forEachIndexed { index, question ->
                        Spacer(Modifier.height(8.dp))
                        Text(question.question, style = MaterialTheme.typography.bodyMedium)
                        Spacer(Modifier.height(4.dp))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(question.options) { option ->
                                val selected = answers[index] == option
                                Row(
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .background(
                                            if (selected) MaterialTheme.colorScheme.primary
                                            else MaterialTheme.colorScheme.surfaceVariant,
                                        )
                                        .clickable { onAnswer(index, option) }
                                        .padding(horizontal = 10.dp, vertical = 5.dp),
                                ) {
                                    Text(
                                        text = option,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (selected) MaterialTheme.colorScheme.onPrimary
                                        else MaterialTheme.colorScheme.onSurface,
                                    )
                                }
                            }
                        }
                    }
                }

                if (review.improvedPrompt.isNotBlank()) {
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = stringResource(R.string.review_improved_title),
                        style = MaterialTheme.typography.labelLarge,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = review.improvedPrompt,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                if (review.improvedPrompt.isBlank() && input.isNotBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Text(input, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(stringResource(R.string.review_start))
            }
        },
        dismissButton = {
            Row {
                TextButton(onClick = onSendAsIs) {
                    Text(stringResource(R.string.review_send_as_is))
                }
            }
        },
        containerColor = MaterialTheme.colorScheme.surface,
        shape = MaterialTheme.shapes.large,
    )
}

/**
 * A write the model wants to make, shown as the exact lines that would change.
 * The run is suspended while this is on screen: nothing is written until Apply.
 */
@Composable
private fun ChangeApprovalDialog(
    change: PendingChange,
    onApprove: () -> Unit,
    onReject: () -> Unit,
    onAlways: () -> Unit,
) {
    val diff = change.diff
    AlertDialog(
        onDismissRequest = onReject,
        title = {
            Column {
                Text(stringResource(R.string.change_title), style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(2.dp))
                Text(
                    text = change.path,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        },
        text = {
            Column {
                Text(
                    text = when {
                        diff.deleted -> stringResource(R.string.change_delete, change.path)
                        diff.created -> stringResource(R.string.change_new_file)
                        else -> stringResource(R.string.change_summary, diff.added, diff.removed)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(8.dp))
                if (diff.lines.isEmpty()) {
                    Text(stringResource(R.string.change_no_diff), style = MaterialTheme.typography.bodySmall)
                } else {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        LazyColumn(modifier = Modifier.heightIn(max = 280.dp).padding(8.dp)) {
                            items(diff.lines.size) { index ->
                                val line = diff.lines[index]
                                if (line.kind == DiffLine.Kind.SKIPPED) {
                                    // Unchanged lines are folded away: the diff is
                                    // about the change, not about the whole file.
                                    Text(
                                        text = stringResource(
                                            R.string.change_hidden_lines,
                                            line.hidden,
                                        ),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                            .copy(alpha = 0.7f),
                                        modifier = Modifier.padding(vertical = 3.dp),
                                    )
                                    return@items
                                }
                                val colour = when (line.kind) {
                                    DiffLine.Kind.ADDED -> BrandSuccess
                                    DiffLine.Kind.REMOVED -> MaterialTheme.colorScheme.error
                                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                                }
                                val prefix = when (line.kind) {
                                    DiffLine.Kind.ADDED -> "+ "
                                    DiffLine.Kind.REMOVED -> "- "
                                    else -> "  "
                                }
                                Text(
                                    text = prefix + line.text,
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontFamily = FontFamily.Monospace,
                                    ),
                                    color = colour,
                                    maxLines = 3,
                                )
                            }
                            if (diff.truncated) {
                                item {
                                    Text(
                                        text = stringResource(R.string.change_truncated),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onApprove) { Text(stringResource(R.string.change_approve)) }
        },
        dismissButton = {
            Row {
                TextButton(onClick = onAlways) {
                    Text(
                        stringResource(R.string.change_always),
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
                TextButton(onClick = onReject) { Text(stringResource(R.string.change_reject)) }
            }
        },
    )
}

/** The undo log: what changed, when, and a one-tap restore per entry. */
@Composable
private fun CheckpointsDialog(
    checkpoints: List<Checkpoint>,
    loading: Boolean,
    restoring: String?,
    restoredPath: String?,
    onRestore: (String) -> Unit,
    onClear: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.changes_title)) },
        text = {
            if (loading) {
                Text(stringResource(R.string.changes_loading), style = MaterialTheme.typography.bodyMedium)
            } else if (checkpoints.isEmpty()) {
                Text(stringResource(R.string.changes_empty), style = MaterialTheme.typography.bodyMedium)
            } else {
                LazyColumn(modifier = Modifier.heightIn(max = 340.dp)) {
                    items(checkpoints.size) { index ->
                        val entry = checkpoints[index]
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = entry.path,
                                    style = MaterialTheme.typography.bodyMedium,
                                    maxLines = 1,
                                )
                                Text(
                                    text = when {
                                        !entry.restorable -> stringResource(R.string.change_not_restorable)
                                        !entry.existed -> stringResource(R.string.change_new_file)
                                        entry.added + entry.removed > 0 ->
                                            stringResource(R.string.change_summary, entry.added, entry.removed)
                                        else -> entry.tool
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            TextButton(
                                onClick = { onRestore(entry.id) },
                                enabled = entry.restorable && restoring == null,
                            ) {
                                Text(
                                    if (restoring == entry.id) stringResource(R.string.change_restoring)
                                    else stringResource(R.string.change_restore),
                                )
                            }
                        }
                    }
                }
            }
            // A restore that changes a file and says nothing reads as "broken".
            restoredPath?.let { path ->
                Spacer(Modifier.height(8.dp))
                Text(
                    text = stringResource(R.string.change_restored, path),
                    style = MaterialTheme.typography.labelMedium,
                    color = BrandSuccess,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_close)) }
        },
        dismissButton = {
            if (checkpoints.isNotEmpty() && restoring == null) {
                TextButton(onClick = onClear) { Text(stringResource(R.string.changes_clear)) }
            }
        },
    )
}
