package com.personalaiagent.domain.usecase.team

import com.personalaiagent.core.AppError
import com.personalaiagent.core.IdGenerator
import com.personalaiagent.core.TimeProvider
import com.personalaiagent.data.remote.ChatChunk
import com.personalaiagent.data.remote.ChatRequest
import com.personalaiagent.data.remote.ProviderClientRouter
import com.personalaiagent.data.remote.ProviderException
import com.personalaiagent.domain.model.ChatMessage
import com.personalaiagent.domain.model.ChatTurn
import com.personalaiagent.domain.model.MessageRole
import com.personalaiagent.domain.model.MessageStatus
import com.personalaiagent.domain.model.ModelParams
import com.personalaiagent.domain.model.ProviderKind
import com.personalaiagent.domain.model.TaskStatus
import com.personalaiagent.domain.model.TaskStepName
import com.personalaiagent.domain.model.TaskStepStatus
import com.personalaiagent.domain.model.TeamRole
import com.personalaiagent.domain.model.ToolCall
import com.personalaiagent.domain.repository.ChatRepository
import com.personalaiagent.domain.repository.SettingsRepository
import com.personalaiagent.domain.repository.TaskRepository
import com.personalaiagent.domain.repository.TeamRepository
import com.personalaiagent.domain.usecase.ConversationTitles
import com.personalaiagent.domain.usecase.describe
import com.personalaiagent.domain.usecase.RetryPolicy
import com.personalaiagent.domain.usecase.agent.AgentToolCatalog
import com.personalaiagent.domain.usecase.agent.AgentToolExecutor
import com.personalaiagent.domain.usecase.agent.ProjectMemory
import com.personalaiagent.domain.usecase.agent.SkillSource
import com.personalaiagent.domain.usecase.agent.ToolContext
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** One row of the team panel: who is working, and what came out of it. */
data class TeamStage(
    val index: Int,
    val roleId: String,
    val name: String,
    val emoji: String,
)

/** What the chat screen needs while a team is running. */
sealed interface TeamEvent {

    data class Started(
        val conversationId: String,
        val taskId: String,
        val assistantId: String,
        val stages: List<TeamStage>,
    ) : TeamEvent

    data class RoleStarted(val index: Int, val name: String, val emoji: String) : TeamEvent
    data class RoleDelta(val index: Int, val text: String) : TeamEvent

    data class RoleTool(
        val index: Int,
        val toolName: String,
        val detail: String,
        val ok: Boolean,
        val output: String,
    ) : TeamEvent

    data class RoleDone(
        val index: Int,
        val ok: Boolean,
        val summary: String,
        val error: String?,
        val tokensIn: Int,
        val tokensOut: Int,
    ) : TeamEvent

    data class Completed(val taskId: String, val assistantId: String, val fullText: String) : TeamEvent

    data class Failed(val error: AppError, val taskId: String?, val partialText: String) : TeamEvent
}

/**
 * The team pipeline: research → analysis → build → review, all stages on **one
 * model** — the first role's endpoint and key — with a shared environment brief.
 *
 * Every stage sees the request and everything the earlier stages handed over, and
 * every stage has the same real tools — including the file tools, which keep going
 * through [com.personalaiagent.domain.usecase.agent.ChangeBroker], so a stage can
 * never write to the workspace without the user applying the diff.
 *
 * The last stage's answer is the message that lands in the conversation; the ones
 * before it are handoffs, shown in the team panel and stored in the task log.
 */
class RunTeamUseCase @Inject constructor(
    private val teamRepository: TeamRepository,
    private val chatRepository: ChatRepository,
    private val taskRepository: TaskRepository,
    private val settingsRepository: SettingsRepository,
    private val clients: ProviderClientRouter,
    private val toolExecutor: AgentToolExecutor,
    private val projectMemory: ProjectMemory,
    private val skillSource: SkillSource,
    private val time: TimeProvider,
    private val ids: IdGenerator,
) {

    private val retryPolicy = RetryPolicy()

    operator fun invoke(
        conversationId: String?,
        text: String,
    ): Flow<TeamEvent> = flow {
        val prompt = text.trim()
        if (prompt.isEmpty()) {
            emit(TeamEvent.Failed(AppError.InvalidInput("empty"), null, ""))
            return@flow
        }

        val settings = settingsRepository.current()
        val allRoles = teamRepository.roles()
        if (allRoles.isEmpty()) {
            emit(TeamEvent.Failed(AppError.Unknown("no_team_roles"), null, ""))
            return@flow
        }
        val roles = allRoles.filter { it.enabled && it.isReady }
        if (roles.isEmpty()) {
            emit(TeamEvent.Failed(AppError.Unknown("team_not_configured"), null, ""))
            return@flow
        }

        val toolsEnabled = settings.toolsAllowed
        val tools = if (toolsEnabled) AgentToolCatalog.tools else emptyList()
        val workspaceName = settings.workspaceName ?: "Workspace"
        val skills = runCatching { skillSource.all() }.getOrDefault(emptyList())
            .map { "${it.name}: ${it.description}" }
        val rules = runCatching { projectMemory.promptBlock() }.getOrDefault("")
        val toolPrompt = if (toolsEnabled) {
            AgentToolCatalog.systemPrompt(workspaceName = workspaceName, skills = skills)
        } else {
            ""
        }

        val conversation = conversationId ?: chatRepository.createConversation(
            title = ConversationTitles.from(prompt).ifBlank { prompt.take(ConversationTitles.MAX_LENGTH) },
            providerId = null,
            modelId = null,
        )
        val taskId = taskRepository.createTask(prompt, null, null, conversation)
        val now = time.now()
        chatRepository.appendMessage(
            ChatMessage(
                id = ids.newId(),
                conversationId = conversation,
                role = MessageRole.USER,
                content = prompt,
                createdAt = now,
                status = MessageStatus.COMPLETE,
            ),
        )
        val assistantId = ids.newId()
        chatRepository.appendMessage(
            ChatMessage(
                id = assistantId,
                conversationId = conversation,
                role = MessageRole.ASSISTANT,
                content = "",
                createdAt = now + 1,
                status = MessageStatus.STREAMING,
            ),
        )

        emit(
            TeamEvent.Started(
                conversationId = conversation,
                taskId = taskId,
                assistantId = assistantId,
                stages = roles.mapIndexed { index, role ->
                    TeamStage(index, role.id, role.name, role.emoji)
                },
            ),
        )

        // What each stage hands to the next, capped so the prompt cannot explode.
        val brief = StringBuilder()
        var tokenIn = 0
        var tokenOut = 0
        val delivered = StringBuilder()
        var currentRole: TeamRole? = null
        var currentStep: String? = null
        var currentText = ""

        try {
            // One team, one model: the first enabled role defines the provider,
            // endpoint and key for everyone. Roles differ by their instructions,
            // not by their model — a team that mixes four models cannot share one
            // understanding of the workspace, and the person configuring it has to
            // paste four keys to get an answer.
            val modelRole = roles.first()
            roles.forEachIndexed { index, role ->
                currentRole = role
                currentText = ""
                emit(TeamEvent.RoleStarted(index, role.name, role.emoji))
                val step = taskRepository.startStep(taskId, TaskStepName.TEAM_ROLE)
                currentStep = step

                val roleIn = IntArray(1)
                val roleOut = IntArray(1)
                val output = runRole(
                    role = role,
                    modelRole = modelRole,
                    index = index,
                    prompt = prompt,
                    brief = brief.toString(),
                    rules = rules,
                    toolPrompt = toolPrompt,
                    tools = tools,
                    onDelta = { delta ->
                        currentText += delta
                        emit(TeamEvent.RoleDelta(index, delta))
                    },
                ) { inTokens, outTokens ->
                    roleIn[0] += inTokens
                    roleOut[0] += outTokens
                }
                tokenIn += roleIn[0]
                tokenOut += roleOut[0]
                currentText = output

                val summary = output.lineSequence().firstOrNull { it.isNotBlank() }.orEmpty().take(160)
                taskRepository.finishStep(
                    step,
                    TaskStepStatus.SUCCEEDED,
                    detail = "${role.name} · ${role.remoteModelId} · ${roleIn[0] + roleOut[0]} tokens",
                )
                currentStep = null
                emit(
                    TeamEvent.RoleDone(
                        index = index,
                        ok = true,
                        summary = summary,
                        error = null,
                        tokensIn = roleIn[0],
                        tokensOut = roleOut[0],
                    ),
                )

                brief.append("\n\n## ").append(role.name).append('\n')
                brief.append(
                    if (output.length <= MAX_HANDOFF_CHARS) {
                        output
                    } else {
                        output.take(MAX_HANDOFF_CHARS) + "\n… (الباقي مقصوص)"
                    },
                )
                if (brief.length > MAX_BRIEF_CHARS) {
                    brief.delete(0, brief.length - MAX_BRIEF_CHARS)
                }
                delivered.clear()
                delivered.append(output)
            }

            val finalText = delivered.toString().trim().ifBlank {
                "الفريق خلّص من غير نص للتسليم. افتح لوحة الأدوار في الشات لتفاصيل كل دور."
            }
            val persistStep = taskRepository.startStep(taskId, TaskStepName.PERSIST_MESSAGE)
            chatRepository.updateAssistantMessage(
                id = assistantId,
                content = finalText,
                status = MessageStatus.COMPLETE,
                error = null,
                tokenIn = tokenIn,
                tokenOut = tokenOut,
            )
            taskRepository.finishStep(persistStep, TaskStepStatus.SUCCEEDED)
            taskRepository.finishTask(taskId, TaskStatus.SUCCEEDED, null, tokenIn, tokenOut)
            emit(TeamEvent.Completed(taskId, assistantId, finalText))
        } catch (cancelled: CancellationException) {
            withContext(NonCancellable) {
                chatRepository.updateAssistantMessage(
                    id = assistantId,
                    content = currentText.trim(),
                    status = MessageStatus.FAILED,
                    error = "cancelled",
                    tokenIn = tokenIn,
                    tokenOut = tokenOut,
                )
                // A step left RUNNING would make the task log lie about what happened.
                currentStep?.let { step ->
                    taskRepository.finishStep(step, TaskStepStatus.SKIPPED, "cancelled")
                }
                taskRepository.finishTask(taskId, TaskStatus.CANCELLED, "cancelled", tokenIn, tokenOut)
            }
            throw cancelled
        } catch (error: Exception) {
            val appError = (error as? ProviderException)?.error ?: error.toAppError()
            currentRole?.let { role ->
                emit(
                    TeamEvent.RoleDone(
                        index = roles.indexOf(role),
                        ok = false,
                        summary = "",
                        error = appError.describe(),
                        tokensIn = 0,
                        tokensOut = 0,
                    ),
                )
            }
            currentStep?.let { step ->
                taskRepository.finishStep(
                    step,
                    TaskStepStatus.FAILED,
                    detail = "${currentRole?.name.orEmpty()}: ${appError.describe()}",
                )
            }
            val partial = delivered.toString().trim()
            chatRepository.updateAssistantMessage(
                id = assistantId,
                content = partial,
                status = MessageStatus.FAILED,
                error = appError.describe(),
                tokenIn = tokenIn,
                tokenOut = tokenOut,
            )
            taskRepository.finishTask(taskId, TaskStatus.FAILED, appError.describe(), tokenIn, tokenOut)
            emit(TeamEvent.Failed(appError, taskId, partial))
        }
    }

    /**
     * Runs one role to completion: a small tool loop on that role's own endpoint.
     * Returns the text it produced (or a summary of what its tools did).
     */
    private suspend fun FlowCollector<TeamEvent>.runRole(
        role: TeamRole,
        modelRole: TeamRole,
        index: Int,
        prompt: String,
        brief: String,
        rules: String,
        toolPrompt: String,
        tools: List<com.personalaiagent.domain.model.AgentTool>,
        onDelta: suspend (String) -> Unit,
        onUsage: (Int, Int) -> Unit,
    ): String = run {
        // The key scheme lives in the repository, so the pipeline never has to
        // know how a role's secret is named or stored.
        val apiKey = teamRepository.readKey(modelRole.id)
            ?: throw ProviderException(AppError.MissingKey(modelRole.name))
        val systemPrompt = rolePrompt(role, prompt, brief, rules, toolPrompt)
        val params = ModelParams(
            temperature = ROLE_TEMPERATURE,
            maxTokens = ROLE_MAX_TOKENS,
            // Anthropic takes the system prompt as a field, OpenAI as a turn.
            systemPrompt = if (modelRole.kind == ProviderKind.ANTHROPIC) systemPrompt else "",
        )
        val turns = mutableListOf<ChatTurn>()
        if (modelRole.kind == ProviderKind.OPENAI_COMPATIBLE) {
            turns += ChatTurn(MessageRole.SYSTEM, systemPrompt)
        }
        turns += ChatTurn(MessageRole.USER, prompt)

        val text = StringBuilder()
        val toolNotes = mutableListOf<String>()
        var round = 0

        while (true) {
            round++
            val request = ChatRequest(
                kind = modelRole.kind,
                baseUrl = modelRole.baseUrl,
                apiKey = apiKey,
                modelId = modelRole.remoteModelId,
                messages = turns.toList(),
                params = params,
                tools = tools,
            )
            val calls = mutableListOf<ToolCall>()
            val roundText = StringBuilder()

            // Same retry discipline as the single agent: retry only while nothing of
            // this round has been shown, so text never appears twice.
            var attempt = 0
            while (true) {
                attempt++
                try {
                    streamOnce(request) { chunk ->
                        when (chunk) {
                            is ChatChunk.Delta -> if (chunk.text.isNotEmpty()) {
                                roundText.append(chunk.text)
                                onDelta(chunk.text)
                            }
                            is ChatChunk.Usage -> onUsage(
                                chunk.tokenIn ?: 0,
                                chunk.tokenOut ?: 0,
                            )
                            is ChatChunk.ToolCallChunk -> calls += chunk.call
                            is ChatChunk.Reasoning, ChatChunk.Completed, is ChatChunk.Finished -> Unit
                        }
                    }
                    if (roundText.isEmpty() && calls.isEmpty()) {
                        throw ProviderException(AppError.Network)
                    }
                    break
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    val providerError = failure as? ProviderException
                    val error = providerError?.error ?: failure.toAppError()
                    val decision = retryPolicy.decide(
                        error = error,
                        attempt = attempt,
                        retryAfterSeconds = providerError?.retryAfterSeconds,
                        partialAnswerShown = roundText.isNotEmpty() || calls.isNotEmpty(),
                    )
                    if (!decision.retry) throw failure
                    if (decision.delayMillis > 0L) delay(decision.delayMillis)
                }
            }

            text.append(roundText)
            if (calls.isEmpty()) break
            if (round >= MAX_ROLE_ROUNDS) break

            turns += ChatTurn(
                role = MessageRole.ASSISTANT,
                content = roundText.toString(),
                toolCalls = calls,
            )
            for (call in calls) {
                val detail = detailOf(call)
                val result = toolExecutor.execute(call, ToolContext())
                emit(
                    TeamEvent.RoleTool(
                        index = index,
                        toolName = call.name,
                        detail = detail,
                        ok = result.ok,
                        output = result.output.take(400),
                    ),
                )
                toolNotes += "${call.name} ${detail}".trim()
                turns += ChatTurn(
                    role = MessageRole.TOOL,
                    content = result.output,
                    toolCallId = call.id,
                )
            }
        }

        val answer = text.toString().trim()
        if (answer.isNotEmpty()) return@run answer
        // A stage that only used tools still has to hand something over.
        if (toolNotes.isEmpty()) {
            throw ProviderException(AppError.Parse)
        }
        return@run "تم تنفيذ: " + toolNotes.joinToString("، ")
    }

    private suspend fun streamOnce(
        request: ChatRequest,
        onChunk: suspend (ChatChunk) -> Unit,
    ) {
        var terminated = false
        clients.forKind(request.kind).stream(request).collect { chunk ->
            onChunk(chunk)
            if (chunk == ChatChunk.Completed) terminated = true
        }
        if (!terminated) throw ProviderException(AppError.Network)
    }

    private fun rolePrompt(
        role: TeamRole,
        prompt: String,
        brief: String,
        rules: String,
        toolPrompt: String,
    ): String = buildString {
        append("You are \"").append(role.name).append("\" — one member of a team of AI agents ")
        append("working on a single request from the user. Each role does its share and hands ")
        append("its work to the next one.\n\n")
        append("## Your role\n")
        append(role.instructions.trim())
        append("\n\n## The user's request\n")
        append(prompt)
        if (brief.isNotBlank()) {
            append("\n\n## What the earlier roles produced\n")
            append(brief)
            append("\n\nBuild on it. Do not repeat what they already did; do your part only.")
        }
        if (rules.isNotBlank()) {
            append("\n\n").append(rules)
        }
        if (toolPrompt.isNotBlank()) {
            append("\n\n").append(toolPrompt)
        }
        append("\n\nAnswer in the language the request was written in.")
        if (toolPrompt.isNotBlank()) {
            append(" Never claim a file was written unless the tool result confirms it.")
        }
    }

    /** Short "what did this tool touch" label, for the team panel. */
    private fun detailOf(call: ToolCall): String = runCatching {
        val args = Json.parseToJsonElement(call.arguments.ifBlank { "{}" }) as? JsonObject
            ?: return@runCatching ""
        listOf("path", "query", "url", "app", "name", "command")
            .firstNotNullOfOrNull { key -> (args[key] as? JsonPrimitive)?.content?.takeIf { it.isNotBlank() } }
            .orEmpty()
    }.getOrDefault("")

    private fun Throwable.toAppError(): AppError = when (this) {
        is ProviderException -> error
        else -> AppError.Unknown(message ?: this::class.simpleName)
    }

    private companion object {
        const val MAX_ROLE_ROUNDS = 4
        const val MAX_HANDOFF_CHARS = 6_000
        const val MAX_BRIEF_CHARS = 12_000
        const val ROLE_TEMPERATURE = 0.4f
        const val ROLE_MAX_TOKENS = 2_048
    }
}
