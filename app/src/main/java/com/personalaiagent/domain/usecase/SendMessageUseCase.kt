package com.personalaiagent.domain.usecase

import com.personalaiagent.core.AppConstants
import com.personalaiagent.core.AppError
import com.personalaiagent.core.IdGenerator
import com.personalaiagent.core.TimeProvider
import com.personalaiagent.data.remote.ChatChunk
import com.personalaiagent.data.remote.ChatRequest
import com.personalaiagent.data.remote.ProviderClientRouter
import com.personalaiagent.data.remote.StopReason
import com.personalaiagent.data.remote.ProviderException
import com.personalaiagent.data.remote.toAppError
import com.personalaiagent.domain.model.AiModel
import com.personalaiagent.domain.model.Attachment
import com.personalaiagent.domain.model.ChatMessage
import com.personalaiagent.domain.model.ChatTurn
import com.personalaiagent.domain.model.MessageRole
import com.personalaiagent.domain.model.MessageStatus
import com.personalaiagent.domain.model.ProviderKind
import com.personalaiagent.domain.model.TaskStatus
import com.personalaiagent.domain.model.TaskStepName
import com.personalaiagent.domain.model.TaskStepStatus
import com.personalaiagent.domain.usecase.agent.DocumentVault
import com.personalaiagent.domain.usecase.agent.ProjectMemory
import com.personalaiagent.domain.usecase.agent.SkillSource
import com.personalaiagent.domain.model.ToolCall
import com.personalaiagent.domain.repository.ChatRepository
import com.personalaiagent.domain.repository.CredentialStore
import com.personalaiagent.domain.repository.ModelRepository
import com.personalaiagent.domain.repository.ProviderRepository
import com.personalaiagent.domain.repository.SettingsRepository
import com.personalaiagent.domain.repository.TaskRepository
import com.personalaiagent.domain.usecase.agent.AgentToolCatalog
import com.personalaiagent.domain.usecase.agent.AgentToolExecutor
import com.personalaiagent.domain.usecase.agent.ToolContext
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** Everything the chat UI needs to know while a message is being executed. */
sealed interface SendMessageEvent {
    data class Started(
        val conversationId: String,
        val taskId: String,
        val assistantMessageId: String,
    ) : SendMessageEvent

    data class Delta(val text: String) : SendMessageEvent

    /** The model is thinking out loud (providers that expose reasoning). */
    data class Reasoning(val text: String) : SendMessageEvent

    /**
     * A tool ran (or failed) on the phone workspace.
     *
     * @param detail what the step touched (path, query, url, app, prompt)
     * @param output a short preview of what the tool returned, for the activity panel
     */
    data class ToolActivity(
        val toolName: String,
        val detail: String,
        val ok: Boolean,
        val output: String = "",
    ) : SendMessageEvent

    /**
     * The request failed transiently and will be tried again automatically.
     * The UI shows "المزوّد مزدحم — إعادة المحاولة بعد ٧ ثوان (٢/٤)" instead of
     * an error banner that the user cannot act on.
     */
    data class Retrying(
        val attempt: Int,
        val maxAttempts: Int,
        val delayMillis: Long,
        val reason: String,
    ) : SendMessageEvent

    data class Completed(
        val taskId: String,
        val messageId: String,
        val fullText: String,
    ) : SendMessageEvent

    data class Failed(
        val error: AppError,
        val taskId: String?,
        val partialText: String,
    ) : SendMessageEvent
}

/**
 * The core agent task:
 *
 * resolve provider → build prompt → (stream answer → run tools → stream again)* → persist.
 *
 * When a workspace folder is connected, the model receives the file tools and the
 * phone genuinely becomes its workspace: it can list, read, create, edit and delete
 * files, and every tool call is recorded in the execution log.
 */
class SendMessageUseCase @Inject constructor(
    private val chatRepository: ChatRepository,
    private val providerRepository: ProviderRepository,
    private val modelRepository: ModelRepository,
    private val credentialStore: CredentialStore,
    private val taskRepository: TaskRepository,
    private val settingsRepository: SettingsRepository,
    private val clients: ProviderClientRouter,
    private val toolExecutor: AgentToolExecutor,
    private val json: Json,
    private val time: TimeProvider,
    private val ids: IdGenerator,
    private val skillSource: SkillSource,
    private val documentVault: DocumentVault,
    private val projectMemory: ProjectMemory,
) {

    /** Retries a failed request with backoff, honouring the provider's own hint. */
    private val retryPolicy = RetryPolicy()

    operator fun invoke(
        conversationId: String?,
        text: String,
        preferredModelId: String?,
        attachments: List<com.personalaiagent.domain.model.Attachment> = emptyList(),
    ): Flow<SendMessageEvent> = flow {
        val prompt = text.trim()
        if (prompt.isEmpty() && attachments.isEmpty()) {
            emit(SendMessageEvent.Failed(AppError.InvalidInput("empty"), null, ""))
            return@flow
        }

        val settings = settingsRepository.current()
        val toolsEnabled = settings.toolsAllowed

        // ---- 1. Resolve model + provider -------------------------------------
        val model = resolveModel(preferredModelId)
        if (model == null) {
            emit(SendMessageEvent.Failed(AppError.NoModel, null, ""))
            return@flow
        }
        val provider = providerRepository.getProvider(model.providerId)
        if (provider == null) {
            emit(SendMessageEvent.Failed(AppError.NoProvider, null, ""))
            return@flow
        }
        val apiKey = credentialStore.read(provider.id)
        if (apiKey.isNullOrBlank()) {
            emit(SendMessageEvent.Failed(AppError.MissingKey(provider.name), null, ""))
            return@flow
        }

        // ---- 2. Conversation + task -----------------------------------------
        val convId = conversationId?.also { existing ->
            chatRepository.updateConversationModel(existing, provider.id, model.id)
        } ?: chatRepository.createConversation(
            // The name the history list shows: one clean line from what was asked.
            title = ConversationTitles.from(prompt).ifBlank { prompt.take(ConversationTitles.MAX_LENGTH) },
            providerId = provider.id,
            modelId = model.id,
        )

        val taskId = taskRepository.createTask(prompt, provider.id, model.id, convId)
        val resolveStep = taskRepository.startStep(taskId, TaskStepName.RESOLVE_PROVIDER)
        taskRepository.finishStep(
            resolveStep,
            TaskStepStatus.SUCCEEDED,
            detail = "${provider.name} · ${model.displayName}" + if (toolsEnabled) " · tools" else "",
        )

        val now = time.now()
        chatRepository.appendMessage(
            ChatMessage(
                id = ids.newId(),
                conversationId = convId,
                role = MessageRole.USER,
                content = buildString {
                    append(prompt)
                    if (attachments.isNotEmpty()) {
                        if (isNotEmpty()) append("\n\n")
                        append(attachments.joinToString("\n") { "📎 ${it.sourceLabel ?: it.name}" })
                    }
                },
                createdAt = now,
                status = MessageStatus.COMPLETE,
                providerId = provider.id,
                modelId = model.id,
            ),
        )

        val assistantId = ids.newId()
        chatRepository.appendMessage(
            ChatMessage(
                id = assistantId,
                conversationId = convId,
                role = MessageRole.ASSISTANT,
                content = "",
                createdAt = now + 1,
                status = MessageStatus.STREAMING,
                providerId = provider.id,
                modelId = model.id,
            ),
        )
        emit(SendMessageEvent.Started(convId, taskId, assistantId))

        // ---- 3. Build prompt -------------------------------------------------
        val promptStep = taskRepository.startStep(taskId, TaskStepName.BUILD_PROMPT)
        // The whole conversation (bounded by count *and* size) so the model keeps
        // knowing what was said earlier instead of losing the thread.
        val history = historyFor(convId, assistantId)
        val memory = memoryBlock(convId)

        // Order matters, and it is the same order every request:
        //   1. the user's own prompt → 2. the standing answer rules →
        //   3. AURA.md → 4. the tool catalog → 5. the memory of other chats.
        // Only (5) changes from turn to turn, so everything before it stays a
        // byte-identical prefix — which is what the provider caches. Putting the
        // memory in the middle (where it used to be) invalidated the tool catalog
        // and the whole history behind it on every single message.
        //
        // The memory is also only attached to the first turn of a chat: later on,
        // the conversation itself is the better context, and re-sending a summary
        // of *other* chats on every message costs tokens without adding anything.
        val includeMemory = history.size <= 1
        val systemPrompt = buildString {
            // The user's own prompt comes first and wins: it is their app and their
            // persona. The rules below are defaults that fill in what a prompt
            // usually forgets.
            if (model.params.systemPrompt.isNotBlank()) {
                append(model.params.systemPrompt.trim())
                append("\n\n")
            }
            append(AnswerPolicy.RULES)
            // AURA.md: the rules the user keeps in the workspace, every request.
            val rules = runCatching { projectMemory.promptBlock() }.getOrDefault("")
            if (rules.isNotBlank()) {
                append("\n\n")
                append(rules)
            }
            if (toolsEnabled) {
                append("\n\n")
                append(
                    AgentToolCatalog.systemPrompt(
                        workspaceName = settings.workspaceName ?: "Workspace",
                        skills = runCatching { skillSource.all() }.getOrDefault(emptyList())
                            .map { skill -> skill.name + ": " + skill.description },
                    ),
                )
            }
            if (includeMemory && memory.isNotBlank()) {
                append("\n\n")
                append(memory)
            }
        }.trim()

        val lastUserId = history.lastOrNull { it.role == MessageRole.USER }?.id
        val turns = buildList {
            // OpenAI-compatible endpoints take the system prompt as a message;
            // Anthropic receives it through the `system` field instead.
            if (provider.kind == ProviderKind.OPENAI_COMPATIBLE && systemPrompt.isNotBlank()) {
                add(ChatTurn(MessageRole.SYSTEM, systemPrompt))
            }
            // Documents are sent as *text*, images as pixels: that is what lets a
            // plain (non-vision) model read a PDF, and it costs no image tokens.
            // A document stays available for the follow-up questions in the same
            // conversation (it lives in memory only — see DocumentVault).
            val images = attachments.filter { it.isImage }
            documentVault.remember(convId, attachments)
            val documents = documentBlock(
                attachments.filter { it.isDocument }.ifEmpty { documentVault.recall(convId) },
            )
            history.forEach { message ->
                val isLastUser = message.id == lastUserId
                add(
                    ChatTurn(
                        role = message.role,
                        content = if (isLastUser && documents.isNotBlank()) {
                            message.content + "\n\n" + documents
                        } else {
                            message.content
                        },
                        // Attachments only belong to the message that carried them.
                        attachments = if (isLastUser) images else emptyList(),
                    ),
                )
            }
        }.toMutableList()

        // A 40 KB file the agent read two minutes ago is still in the history and
        // used to be re-sent verbatim on every later round.
        pruneToolOutputs(turns)

        taskRepository.finishStep(
            promptStep,
            TaskStepStatus.SUCCEEDED,
            detail = buildString {
                append("${history.size} turns")
                if (memory.isNotBlank()) append(" · memory ${memory.length} chars")
                if (toolsEnabled) append(" · ${AgentToolCatalog.tools.size} tools")
            },
        )

        // ---- 4. Agent loop ---------------------------------------------------
        val streaming = settings.streamingEnabled && model.params.streaming
        val params = model.params.copy(
            streaming = streaming,
            systemPrompt = if (provider.kind == ProviderKind.ANTHROPIC) systemPrompt else "",
        )
        val tools = if (toolsEnabled) AgentToolCatalog.tools else emptyList()

        val answer = StringBuilder()
        // The text of the round in progress. Kept outside the try so a run stopped
        // mid-answer still stores what the user already read on screen.
        var currentRound = StringBuilder()
        val toolSummaries = mutableListOf<String>()
        var tokensIn: Int? = null
        var tokensOut: Int? = null
        var round = 0
        // Set when the step budget is spent: the last request goes out without
        // tools and asks for a report instead of the run dying with an error.
        var wrappingUp = false
        // The same call with the same arguments, over and over, is the usual way a
        // run burns its budget without learning anything.
        var lastCallSignature = ""
        var repeatedCalls = 0

        try {
            while (true) {
                round++
                // No step ceiling: a long task runs as long as it is making progress.
                // The only stop is a stuck loop — the same call, with the same
                // arguments, over and over — and even that ends with a report
                // instead of "the agent reached the maximum number of steps".
                if (repeatedCalls >= AppConstants.REPEAT_CALL_LIMIT && !wrappingUp) {
                    wrappingUp = true
                    turns += ChatTurn(
                        role = MessageRole.USER,
                        content = "The same tool call has now returned the same result " +
                            "$repeatedCalls times in a row, so it is a loop and not progress. " +
                            "Do not call any more tools. Reply with a short report: what you " +
                            "changed (with paths), what you verified, and the exact next step " +
                            "the user should ask for.",
                    )
                }
                // A run can be as long as it needs to be, so the context is kept
                // inside a working size instead of growing until the provider
                // refuses it. Old tool results are shortened first; only past
                // MAX_RUN_TURNS are whole exchanges dropped, pairs kept intact.
                pruneToolOutputs(turns)
                if (turns.size > AppConstants.MAX_RUN_TURNS) {
                    trimContext(turns)
                }
                val request = ChatRequest(
                    kind = provider.kind,
                    baseUrl = provider.baseUrl,
                    apiKey = apiKey,
                    modelId = model.remoteId,
                    messages = turns.toList(),
                    params = params,
                    tools = if (wrappingUp) emptyList() else tools,
                )

                val sendStep = taskRepository.startStep(taskId, TaskStepName.SEND_REQUEST)
                val receiveStep = taskRepository.startStep(taskId, TaskStepName.RECEIVE_RESPONSE)
                currentRound = StringBuilder()
                val roundText = currentRound
                val roundCalls = mutableListOf<ToolCall>()

                // A transient failure (network blip, 429, 5xx, a stream cut before
                // its terminator) is retried with exponential backoff while nothing
                // of this round was shown yet — so text never appears twice.
                var attempt = 0
                var trimmedContext = false
                var currentRequest = request
                // Speed, measured instead of guessed: how long the provider stayed
                // silent before the first character, and how fast the rest arrived.
                // -1 means "no token yet": 0 is a legitimate measurement (a fast
                // provider really can answer inside the first millisecond).
                var firstTokenAt = -1L
                var deltaCount = 0
                var attemptStartedAt = System.currentTimeMillis()
                // Declared outside the attempt loop: a stream that ends without its
                // terminator is what the continuation below reacts to.
                var terminated = false
                // Why the provider ended the stream: LENGTH means "out of output
                // tokens", which is a cut answer even when it ends on a full stop.
                var stopReason = StopReason.UNKNOWN
                while (true) {
                    attempt++
                    terminated = false
                    stopReason = StopReason.UNKNOWN
                    attemptStartedAt = System.currentTimeMillis()
                    firstTokenAt = -1L
                    deltaCount = 0
                    try {
                        clients.forKind(provider.kind).stream(currentRequest).collect { chunk ->
                            when (chunk) {
                                is ChatChunk.Delta -> if (chunk.text.isNotEmpty()) {
                                    if (firstTokenAt < 0) {
                                        firstTokenAt = System.currentTimeMillis() - attemptStartedAt
                                    }
                                    deltaCount++
                                    roundText.append(chunk.text)
                                    emit(SendMessageEvent.Delta(chunk.text))
                                }

                                is ChatChunk.Reasoning -> if (chunk.text.isNotEmpty()) {
                                    emit(SendMessageEvent.Reasoning(chunk.text))
                                }

                                is ChatChunk.Usage -> {
                                    tokensIn = chunk.tokenIn ?: tokensIn
                                    tokensOut = chunk.tokenOut ?: tokensOut
                                }

                                is ChatChunk.ToolCallChunk -> roundCalls += chunk.call
                                is ChatChunk.Finished -> stopReason = chunk.reason
                                ChatChunk.Completed -> terminated = true
                            }
                        }
                        // A stream that closes without its terminator was cut off
                        // (proxy timeout, dropped connection). Retry it when nothing
                        // was shown yet instead of persisting a truncated answer.
                        if (!terminated && roundText.isEmpty() && roundCalls.isEmpty()) {
                            throw ProviderException(AppError.Network)
                        }
                        break
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (e: Exception) {
                        val providerError = e as? ProviderException
                        val error = providerError?.error ?: e.toAppError()
                        val decision = retryPolicy.decide(
                            error = error,
                            attempt = attempt,
                            retryAfterSeconds = providerError?.retryAfterSeconds,
                            partialAnswerShown = roundText.isNotEmpty() || roundCalls.isNotEmpty(),
                            trimmedContextAlready = trimmedContext,
                        )
                        if (!decision.retry) throw e
                        taskRepository.finishStep(
                            sendStep,
                            TaskStepStatus.FAILED,
                            detail = "retry ${attempt}/${retryPolicy.maxAttempts} after ${error.describe()}",
                        )
                        if (decision.trimContext) {
                            trimmedContext = true
                            trimContext(turns)
                            currentRequest = currentRequest.copy(messages = turns.toList())
                        }
                        emit(
                            SendMessageEvent.Retrying(
                                attempt = attempt,
                                maxAttempts = retryPolicy.maxAttempts,
                                delayMillis = decision.delayMillis,
                                reason = decision.reason,
                            ),
                        )
                        if (decision.delayMillis > 0L) delay(decision.delayMillis)
                    }
                }

                // The connection closed after the model had already spoken: the text
                // on screen stops mid-sentence, which looks like the agent gave up.
                // Ask it to carry on from the last character and append only what is
                // new (a model asked to continue usually repeats the tail first).
                var continuations = 0
                while (
                    // A provider that reports `length` and *then* closes the stream is
                    // still a cut answer, so that reason overrides "terminated".
                    (!terminated || stopReason == StopReason.LENGTH) &&
                    roundCalls.isEmpty() &&
                    streaming &&
                    roundText.isNotEmpty() &&
                    // `length` means the provider stopped the turn, not that the
                    // answer ended: continue it even when it reads finished.
                    (stopReason == StopReason.LENGTH || looksUnfinished(roundText.toString())) &&
                    continuations < AppConstants.MAX_STREAM_CONTINUATIONS
                ) {
                    continuations++
                    // Each continuation has its own ending; the previous round's
                    // reason must not keep this loop alive after a clean finish.
                    stopReason = StopReason.UNKNOWN
                    val before = roundText.length
                    var continued = false
                    try {
                        clients.forKind(provider.kind).stream(
                            currentRequest.copy(
                                messages = turns.toList() + listOf(
                                    ChatTurn(MessageRole.ASSISTANT, roundText.toString()),
                                    ChatTurn(MessageRole.USER, CONTINUE_AFTER_CUT),
                                ),
                            ),
                        ).collect { chunk ->
                            when (chunk) {
                                is ChatChunk.Delta -> if (chunk.text.isNotEmpty()) {
                                    val fresh = freshPart(roundText.toString(), chunk.text)
                                    if (fresh.isNotEmpty()) {
                                        deltaCount++
                                        roundText.append(fresh)
                                        emit(SendMessageEvent.Delta(fresh))
                                    }
                                }

                                is ChatChunk.Usage -> {
                                    tokensIn = chunk.tokenIn ?: tokensIn
                                    tokensOut = chunk.tokenOut ?: tokensOut
                                }

                                is ChatChunk.Finished -> stopReason = chunk.reason
                                ChatChunk.Completed -> continued = true
                                else -> Unit
                            }
                        }
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (e: Exception) {
                        // A reconnect that fails too: keep what the user already read.
                        break
                    }
                    terminated = continued
                    if (roundText.length == before) break
                }

                taskRepository.finishStep(sendStep, TaskStepStatus.SUCCEEDED, detail = "${provider.name} · round $round")
                val roundElapsed = (System.currentTimeMillis() - attemptStartedAt).coerceAtLeast(1L)
                val charsPerSecond = roundText.length * 1_000L / roundElapsed
                taskRepository.finishStep(
                    receiveStep,
                    TaskStepStatus.SUCCEEDED,
                    detail = buildString {
                        append("${roundText.length} chars")
                        if (firstTokenAt >= 0) append(" · first token ${firstTokenAt} ms")
                        append(" · $charsPerSecond ch/s")
                        if (roundCalls.isNotEmpty()) append(" · ${roundCalls.size} tool(s)")
                        // `stream` was requested and the answer still arrived in one
                        // piece: this line is the honest explanation of a reply that
                        // looks like it waited for the end.
                        if (streaming && deltaCount <= 1 && roundText.length > 200) {
                            append(" · sent as one block")
                        }
                        if (continuations > 0) {
                            append(" · continued after $continuations cut(s)")
                        }
                    },
                )

                // A reply with no tool calls is the answer; a closing report has
                // none either. Both end the run.
                if (roundCalls.isEmpty() || wrappingUp) {
                    if (roundText.isNotBlank()) answer.append(roundText)
                    break
                }

                // The assistant turn that requested the tools, then one turn per result.
                turns += ChatTurn(
                    role = MessageRole.ASSISTANT,
                    content = roundText.toString(),
                    toolCalls = roundCalls,
                )
                if (roundText.isNotBlank()) {
                    answer.append(roundText).append("\n\n")
                }

                for (call in roundCalls) {
                    // What the step touched: a file, a query, a link or a prompt.
                    // This is what the chat shows in the agent panel.
                    val path = detailOf(call)
                    val step = taskRepository.startStep(taskId, TaskStepName.EXECUTE_TOOL)
                    val signature = call.name + "|" + call.arguments
                    if (signature == lastCallSignature) {
                        repeatedCalls++
                    } else {
                        lastCallSignature = signature
                        repeatedCalls = 1
                    }
                    val result = toolExecutor.execute(
                        call,
                        ToolContext(providerId = provider.id, modelId = model.remoteId),
                    )
                    // Third identical call: say it out loud in the result, so the
                    // model stops asking the same question instead of looping.
                    val output = if (repeatedCalls >= 3) {
                        "Note: this exact call with these exact arguments has now run $repeatedCalls " +
                            "times and the result will not change. Change the approach or move on.\n\n" +
                            result.output
                    } else {
                        result.output
                    }
                    taskRepository.finishStep(
                        step,
                        if (result.ok) TaskStepStatus.SUCCEEDED else TaskStepStatus.FAILED,
                        detail = if (path.isBlank()) call.name else "$path",
                    )
                    emit(
                        SendMessageEvent.ToolActivity(
                            toolName = call.name,
                            detail = path,
                            ok = result.ok,
                            output = result.output.take(400),
                        ),
                    )
                    toolSummaries += "${call.name} ${path}".trim()
                    turns += ChatTurn(
                        role = MessageRole.TOOL,
                        content = output,
                        toolCallId = call.id,
                    )
                }
            }

            var fullText = answer.toString().trim()
            if (fullText.isBlank()) {
                if (toolSummaries.isEmpty()) throw ProviderException(AppError.Parse)
                fullText = toolSummaries.joinToString("\n") { "✓ $it" }
            }

            val persistStep = taskRepository.startStep(taskId, TaskStepName.PERSIST_MESSAGE)
            chatRepository.updateAssistantMessage(
                id = assistantId,
                content = fullText,
                status = MessageStatus.COMPLETE,
                error = null,
                tokenIn = tokensIn,
                tokenOut = tokensOut,
            )
            taskRepository.finishStep(persistStep, TaskStepStatus.SUCCEEDED)
            taskRepository.finishTask(taskId, TaskStatus.SUCCEEDED, null, tokensIn, tokensOut)

            emit(SendMessageEvent.Completed(taskId, assistantId, fullText))
        } catch (cancelled: CancellationException) {
            withContext(NonCancellable) {
                chatRepository.updateAssistantMessage(
                    id = assistantId,
                    // What was on screen when the user hit stop, not an empty bubble.
                    content = (answer.toString() + currentRound.toString()).trim(),
                    status = MessageStatus.FAILED,
                    error = "cancelled",
                    tokenIn = tokensIn,
                    tokenOut = tokensOut,
                )
                taskRepository.finishTask(taskId, TaskStatus.CANCELLED, "cancelled", tokensIn, tokensOut)
            }
            throw cancelled
        } catch (e: Exception) {
            val error = (e as? ProviderException)?.error ?: e.toAppError()
            val partial = (answer.toString() + currentRound.toString()).trim()
            chatRepository.updateAssistantMessage(
                id = assistantId,
                content = partial,
                status = MessageStatus.FAILED,
                error = error.describe(),
                tokenIn = tokensIn,
                tokenOut = tokensOut,
            )
            taskRepository.finishTask(taskId, TaskStatus.FAILED, error.describe(), tokensIn, tokensOut)
            emit(SendMessageEvent.Failed(error, taskId, partial))
        }
    }

    /**
     * Halves the prompt after the provider said it is too long: the system
     * prompt and the newest turns always survive, because dropping the system
     * prompt would change the agent's behaviour mid-task.
     */
    private fun trimContext(turns: MutableList<ChatTurn>) {
        if (turns.isEmpty()) return
        val system = turns.first().takeIf { it.role == MessageRole.SYSTEM }
        val body = turns.filter { it !== system }
        if (body.size <= 2) {
            // Nothing else to drop: shorten the longest tool result instead.
            turns.replaceAll { turn ->
                if (turn.role == MessageRole.TOOL && turn.content.length > 2_000) {
                    turn.copy(content = turn.content.take(2_000) + "\n…(truncated)")
                } else {
                    turn
                }
            }
            return
        }
        // An assistant turn that asks for tools and the results that answer it are
        // one unit. Cutting between them leaves a tool result with no parent, and
        // the provider answers that with a 400 instead of a reply — so the units
        // are kept whole, from the newest backwards.
        val units = mutableListOf<MutableList<ChatTurn>>()
        var index = 0
        while (index < body.size) {
            val turn = body[index]
            if (turn.role == MessageRole.ASSISTANT && turn.toolCalls.isNotEmpty()) {
                val unit = mutableListOf(turn)
                index++
                while (index < body.size && body[index].role == MessageRole.TOOL) {
                    unit += body[index]
                    index++
                }
                units += unit
            } else {
                units += mutableListOf(turn)
                index++
            }
        }
        val keep = mutableListOf<MutableList<ChatTurn>>()
        var kept = 0
        for (unit in units.asReversed()) {
            keep.add(0, unit)
            kept += unit.size
            if (kept >= maxOf(2, body.size / 2)) break
        }
        turns.clear()
        system?.let { turns += it }
        keep.forEach { turns += it }
    }

    /**
     * Punctuation that means the sentence — and so the answer — actually ended.
     * A set of one-character strings, so the quote characters need no escapes.
     */
    private val SENTENCE_END = setOf(
        ".", "!", "?", "؟", "۔", "…", ":", ";", "،", ")", "\"", "'", "»", "]", "}", "`", "|",
    )

    /**
     * True when a cut answer looks like it stopped in the middle of a sentence.
     *
     * A provider that closes the stream without its terminator is common (a proxy
     * timeout, a dropped mobile connection) and the text is often a complete
     * answer anyway. Continuing *that* would talk over the model, so only an answer
     * that ends mid-word or mid-sentence is continued.
     */
    private fun looksUnfinished(text: String): Boolean {
        val trimmed = text.trimEnd()
        if (trimmed.length < 40) return false
        val last = trimmed.last()
        return last.toString() !in SENTENCE_END
    }

    /**
     * The part of [addition] that is not already at the end of [existing].
     *
     * Asked to "continue exactly where you stopped", models almost always re-send
     * the end of the last sentence. Without this the answer reads
     * "the file is open, so the file is open, so…".
     */
    private fun freshPart(existing: String, addition: String): String {
        val max = minOf(existing.length, addition.length, 2_000)
        for (k in max downTo 1) {
            if (existing.regionMatches(existing.length - k, addition, 0, k)) {
                return addition.substring(k)
            }
        }
        return addition
    }

    /**
     * Shortens *older* tool output before it is sent again.
     *
     * The newest results stay untouched — that is usually what the model is still
     * working on — while anything older is cut to a preview with a note saying it
     * can be read again. This is what keeps a long file-editing session from
     * re-uploading the same big file on every round.
     */
    private fun pruneToolOutputs(turns: MutableList<ChatTurn>) {
        val toolIndexes = turns.indices.filter { turns[it].role == MessageRole.TOOL }
        if (toolIndexes.size <= RECENT_TOOL_RESULTS) return
        val keep = toolIndexes.takeLast(RECENT_TOOL_RESULTS).toSet()
        for (index in toolIndexes) {
            if (index in keep) continue
            val turn = turns[index]
            if (turn.content.length <= OLD_TOOL_OUTPUT_CHARS) continue
            turns[index] = turn.copy(
                content = turn.content.take(OLD_TOOL_OUTPUT_CHARS) +
                    "\n…(older tool output shortened — call the tool again if you need the rest)",
            )
        }
    }

    /** Recent turns of this conversation, capped by message count and by size. */
    private suspend fun historyFor(conversationId: String, assistantId: String): List<ChatMessage> {
        val all = chatRepository.getMessages(conversationId)
            // A stopped or failed *answer* is still what the user is looking at:
            // "continue from where it stopped" needs that partial text. Failed
            // turns of any other kind (an empty placeholder, a rejected request)
            // stay out so they never pollute the context.
            .filter {
                it.id != assistantId &&
                    it.content.isNotBlank() &&
                    (it.status != MessageStatus.FAILED || it.role == MessageRole.ASSISTANT)
            }
            .takeLast(AppConstants.MAX_CONTEXT_MESSAGES)
        var budget = AppConstants.MAX_CONTEXT_CHARS
        val kept = ArrayDeque<ChatMessage>()
        for (message in all.asReversed()) {
            if (kept.isNotEmpty() && message.content.length > budget) break
            budget -= message.content.length
            kept.addFirst(message)
        }
        return kept.toList()
    }

    /**
     * A short, local-only summary of what the user talked about before, so a new
     * chat does not start from zero. Built from stored messages — no extra request,
     * no cost, and nothing leaves the phone except into the user's own provider.
     */
    /**
     * Document text for the model, with the size stated instead of silently cut.
     *
     * A 300-page PDF cannot fit in any context window, so the block says exactly
     * how much was sent and how much was left out — the model can then tell the
     * user what it did not see instead of pretending it read everything.
     */
    private fun documentBlock(attachments: List<Attachment>): String {
        val documents = attachments.mapNotNull { attachment -> attachment.text?.let { attachment to it } }
        if (documents.isEmpty()) return ""
        val budget = MAX_DOCUMENT_CHARS / documents.size
        return documents.joinToString("\n\n") { (attachment, text) ->
            buildString {
                append("### الملف المرفق: ").append(attachment.name).append('\n')
                if (text.length <= budget) {
                    append(text)
                } else {
                    val head = (budget * 3) / 4
                    val tail = budget - head
                    append(text.take(head))
                    append("\n\n[... تم اختصار ")
                    append(text.length - budget)
                    append(" حرف من أصل ")
                    append(text.length)
                    append(" — الملف أطول من المساحة المتاحة في هذه الرسالة ...]\n\n")
                    append(text.takeLast(tail))
                }
            }
        }
    }

    private suspend fun memoryBlock(currentConversationId: String?): String {
        val previous = runCatching {
            chatRepository.recentConversations(currentConversationId, AppConstants.MEMORY_CONVERSATIONS)
        }.getOrDefault(emptyList())
        if (previous.isEmpty()) return ""

        val body = StringBuilder()
        for (conversation in previous) {
            val exchanges = runCatching {
                chatRepository.getMessages(conversation.id)
                    .filter { it.content.isNotBlank() && it.status != MessageStatus.FAILED }
                    .takeLast(2)
            }.getOrDefault(emptyList())
            if (exchanges.isEmpty()) continue
            val entry = StringBuilder()
            entry.append("• ").append(conversation.title.take(60)).append('\n')
            exchanges.forEach { message ->
                val who = if (message.role == MessageRole.USER) "User" else "Assistant"
                entry.append("  ").append(who).append(": ")
                    .append(message.content.replace('\n', ' ').take(AppConstants.MEMORY_MESSAGE_CHARS))
                    .append('\n')
            }
            if (body.length + entry.length > AppConstants.MEMORY_TOTAL_CHARS) break
            body.append(entry)
        }
        if (body.isEmpty()) return ""
        return buildString {
            append("Earlier conversations on this device (background only; do not repeat them verbatim):")
            append('\n')
            append(body.toString().trim())
        }
    }

    private suspend fun resolveModel(preferredModelId: String?): AiModel? {
        preferredModelId?.let { id ->
            modelRepository.getModel(id)?.takeIf { it.enabled }?.let { return it }
        }
        modelRepository.getDefaultModel()?.takeIf { it.enabled }?.let { return it }
        return modelRepository.firstEnabledModel()
    }

    /** The most useful argument of a tool call, for the activity log and the UI. */
    private fun detailOf(call: ToolCall): String = when (call.name) {
        AgentToolCatalog.WEB_SEARCH -> argumentOf(call, "query")
        AgentToolCatalog.OPEN_URL -> argumentOf(call, "url")
        AgentToolCatalog.GENERATE_IMAGE -> argumentOf(call, "prompt")
        AgentToolCatalog.OPEN_APP -> argumentOf(call, "app")
        else -> argumentOf(call, "path")
    }

    /** Reads a string field from the tool-call arguments without failing on bad JSON. */
    private fun argumentOf(call: ToolCall, key: String): String = runCatching {
        (json.parseToJsonElement(call.arguments) as? JsonObject)
            ?.get(key)
            ?.let { (it as? JsonPrimitive)?.contentOrNull }
            .orEmpty()
    }.getOrDefault("")

    private companion object {
        /** How many fresh tool results are always sent in full. */
        const val RECENT_TOOL_RESULTS = 4

        /** Characters kept from an older tool result. */
        const val OLD_TOOL_OUTPUT_CHARS = 1_200

        /**
         * Sent only when a stream was cut with text already on screen. It asks for
         * the rest of the same answer, and for nothing else.
         */
        const val CONTINUE_AFTER_CUT =
            "Your previous message was cut off by the connection. Continue the exact same " +
                "answer from the last character, without repeating what you already wrote, " +
                "without an introduction, and without starting over."
    }
}

/**
 * Errors worth an automatic retry: they are usually momentary.
 * Kept as the single entry point the tests use; the schedule itself lives in
 * [RetryPolicy].
 */
internal fun AppError.isTransient(): Boolean = isRetryable()

/** Stable, non-sensitive identifier for logs and the execution log screen. */
/** Characters of document text per message (~12k tokens), shared by all files. */
private const val MAX_DOCUMENT_CHARS = 48_000

fun AppError.describe(): String = when (this) {
    AppError.NoProvider -> "no_provider"
    AppError.NoModel -> "no_model"
    is AppError.MissingKey -> "missing_key: $providerName"
    is AppError.InvalidInput -> "invalid_input: $reason"
    AppError.Network -> "network"
    AppError.Timeout -> "timeout"
    AppError.Auth -> "auth"
    is AppError.RateLimit -> "rate_limit"
    is AppError.QuotaExceeded -> "quota_exceeded"
    AppError.ContextTooLong -> "context_too_long"
    is AppError.Server -> "server: $code"
    AppError.HttpNotFound -> "http_not_found"
    AppError.NotFound -> "not_found"
    AppError.Parse -> "parse"
    AppError.Cancelled -> "cancelled"
    AppError.NoWorkspace -> "no_workspace"
    AppError.SecureStorage -> "secure_storage"
    is AppError.Unknown -> "unknown: ${message ?: ""}"
}
