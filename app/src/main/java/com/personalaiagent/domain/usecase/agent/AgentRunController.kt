package com.personalaiagent.domain.usecase.agent

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import com.personalaiagent.core.AppError
import com.personalaiagent.di.ApplicationScope
import com.personalaiagent.domain.usecase.SendMessageEvent
import com.personalaiagent.domain.usecase.SendMessageUseCase
import com.personalaiagent.domain.usecase.team.RunTeamUseCase
import com.personalaiagent.domain.usecase.team.TeamEvent
import com.personalaiagent.platform.AgentRunService
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch

data class ToolActivityUi(
    val toolName: String,
    val detail: String,
    val ok: Boolean,
    val done: Boolean = true,
    /** Short preview of what the tool answered, shown in the activity panel. */
    val output: String = "",
)

/** One stage of a team run, as the chat shows it. */
data class TeamStageUi(
    val index: Int,
    val roleId: String,
    val name: String,
    val emoji: String,
    val status: TeamStageStatus = TeamStageStatus.WAITING,
    /** What this role produced; the last role's text is the delivered answer. */
    val text: String = "",
    val summary: String = "",
    val error: String? = null,
    val tokensIn: Int = 0,
    val tokensOut: Int = 0,
) {
    val tokens: Int get() = tokensIn + tokensOut
}

enum class TeamStageStatus { WAITING, RUNNING, DONE, FAILED }

/** A live "trying again" hint, so the composer never reads as frozen or broken. */
data class RetryNotice(
    val attempt: Int,
    val maxAttempts: Int,
    val delayMillis: Long,
    val reason: String,
)

/** Everything the UI needs to render a run, including one that survives the screen. */
data class AgentRunState(
    val isRunning: Boolean = false,
    val conversationId: String? = null,
    val assistantMessageId: String? = null,
    val streamingText: String = "",
    /** Visible reasoning of "thinking" models, cleared when the run ends. */
    val reasoningText: String = "",
    val toolActivity: List<ToolActivityUi> = emptyList(),
    val plan: List<String> = emptyList(),
    /** Non-null while the request is being retried automatically. */
    val retry: RetryNotice? = null,
    val error: AppError? = null,
    val finishedText: String? = null,
    /** Increments on every completed run so the UI can react once. */
    val completedRuns: Int = 0,
    /** Non-null while (and after) a team run — null for a normal single-agent run. */
    val team: List<TeamStageUi>? = null,
)

/**
 * Owns the running agent job in an application-scoped coroutine, so leaving the
 * chat screen, locking the phone or switching apps does not cancel the work.
 * A foreground service keeps the process alive while a run is active.
 */
@Singleton
class AgentRunController @Inject constructor(
    @ApplicationContext private val context: Context,
    @ApplicationScope private val scope: CoroutineScope,
    private val sendMessage: SendMessageUseCase,
    private val runTeam: RunTeamUseCase,
    private val waits: UserWaits,
    private val runNotifier: com.personalaiagent.platform.RunNotifier,
) {

    private val _state = MutableStateFlow(AgentRunState())
    val state: StateFlow<AgentRunState> = _state.asStateFlow()

    private val failures = Channel<AppError>(Channel.CONFLATED)
    val errors = failures.receiveAsFlow()

    private var job: Job? = null
    private var watchdog: Job? = null

    /** Last time any event arrived; the watchdog aborts a silent run. */
    @Volatile private var lastEventAt: Long = 0L

    /** Set by the watchdog so cancellation is reported as a timeout, not a stop. */
    @Volatile private var stalled = false

    /**
     * Starts a run. Returns false when one is already in progress, so the caller
     * never leaves the UI in a "generating" state that nothing will ever finish.
     */
    fun start(
        conversationId: String?,
        text: String,
        modelId: String?,
        plan: List<String> = emptyList(),
        attachments: List<com.personalaiagent.domain.model.Attachment> = emptyList(),
        team: Boolean = false,
    ): Boolean {
        if (_state.value.isRunning) return false
        _state.value = AgentRunState(isRunning = true, plan = plan, conversationId = conversationId)
        if (team) return startTeamRun(conversationId, text)
        stalled = false
        lastEventAt = System.currentTimeMillis()
        startService(plan.firstOrNull())

        job = scope.launch {
            // Text is appended locally and pushed to the UI at most ~16x/second:
            // one state change per token re-composed the whole list and made the
            // screen feel stuck on slow phones.
            val streamed = StringBuilder()
            val reasoning = StringBuilder()
            var lastFlush = 0L

            fun flush(force: Boolean = false) {
                val now = System.currentTimeMillis()
                if (!force && now - lastFlush < STREAM_FLUSH_MS) return
                lastFlush = now
                _state.value = _state.value.copy(
                    streamingText = streamed.toString(),
                    reasoningText = reasoning.toString(),
                )
            }

            try {
                sendMessage(conversationId, text, modelId, attachments).collect { event ->
                    lastEventAt = System.currentTimeMillis()
                    when (event) {
                        is SendMessageEvent.Started -> {
                            flush(force = true)
                            _state.value = _state.value.copy(
                                conversationId = event.conversationId,
                                assistantMessageId = event.assistantMessageId,
                            )
                        }

                        is SendMessageEvent.Delta -> {
                            streamed.append(event.text)
                            flush()
                        }

                        is SendMessageEvent.Retrying -> {
                            flush(force = true)
                            _state.value = _state.value.copy(
                                retry = RetryNotice(
                                    attempt = event.attempt,
                                    maxAttempts = event.maxAttempts,
                                    delayMillis = event.delayMillis,
                                    reason = event.reason,
                                ),
                            )
                        }

                        is SendMessageEvent.Reasoning -> {
                            reasoning.append(event.text)
                            if (reasoning.length > MAX_REASONING_CHARS) {
                                reasoning.delete(0, reasoning.length - MAX_REASONING_CHARS)
                            }
                            flush()
                        }

                        is SendMessageEvent.ToolActivity -> {
                            flush(force = true)
                            _state.value = _state.value.copy(
                                toolActivity = _state.value.toolActivity + ToolActivityUi(
                                    toolName = event.toolName,
                                    detail = event.detail,
                                    ok = event.ok,
                                    output = event.output,
                                ),
                            )
                        }

                        is SendMessageEvent.Completed -> {
                            _state.value = _state.value.copy(
                                retry = null,
                                isRunning = false,
                                streamingText = "",
                                assistantMessageId = null,
                                finishedText = event.fullText,
                                completedRuns = _state.value.completedRuns + 1,
                            )
                            runNotifier.answerReady()
                        }

                        is SendMessageEvent.Failed -> {
                            _state.value = _state.value.copy(
                                retry = null,
                                isRunning = false,
                                streamingText = "",
                                assistantMessageId = null,
                                error = event.error,
                            )
                            failures.trySend(event.error)
                            runNotifier.runFailed()
                        }
                    }
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                _state.value = _state.value.copy(
                    isRunning = false,
                    streamingText = "",
                    assistantMessageId = null,
                    error = if (stalled) com.personalaiagent.core.AppError.Timeout else _state.value.error,
                )
                if (stalled) failures.trySend(com.personalaiagent.core.AppError.Timeout)
                throw cancelled
            } catch (unexpected: Exception) {
                // A crash inside the pipeline must never freeze the composer.
                val error = (unexpected as? com.personalaiagent.data.remote.ProviderException)?.error
                    ?: com.personalaiagent.core.AppError.Network
                _state.value = _state.value.copy(
                    isRunning = false,
                    streamingText = "",
                    assistantMessageId = null,
                    error = error,
                )
                failures.trySend(error)
            } finally {
                watchdog?.cancel()
                stopService()
            }
        }

        val started = job
        if (started != null) {
            watchdog = scope.launch {
                while (started.isActive) {
                    kotlinx.coroutines.delay(5_000)
                    // A diff or a question on screen is silent by design. The user
                    // may read it for minutes; killing the run then would throw
                    // away the change they were about to approve, so the idle
                    // clock is restarted while a human is deciding.
                    if (waits.waiting) {
                        lastEventAt = System.currentTimeMillis()
                        continue
                    }
                    val idle = System.currentTimeMillis() - lastEventAt
                    if (idle > com.personalaiagent.core.AppConstants.RUN_STALL_TIMEOUT_MS) {
                        stalled = true
                        started.cancel()
                        break
                    }
                }
            }
        }
        return true
    }

    /**
     * The team pipeline runs in the same application scope as a normal run: same
     * watchdog, same foreground service, same "keeps going when you leave the
     * screen" behaviour. Its events are folded into the same [AgentRunState], so
     * the chat renders a team run with the pieces it already has plus [team].
     */
    private fun startTeamRun(conversationId: String?, text: String): Boolean {
        stalled = false
        lastEventAt = System.currentTimeMillis()
        startService(null)

        job = scope.launch {
            val streamed = StringBuilder()
            val stageText = mutableListOf<StringBuilder>()
            var lastFlush = 0L

            fun flush(force: Boolean = false) {
                val now = System.currentTimeMillis()
                if (!force && now - lastFlush < STREAM_FLUSH_MS) return
                lastFlush = now
                val stages = _state.value.team
                _state.value = _state.value.copy(
                    streamingText = streamed.toString(),
                    team = stages?.mapIndexed { index, stage ->
                        val live = stageText.getOrNull(index)?.toString()
                        if (live.isNullOrEmpty()) stage else stage.copy(text = live)
                    },
                )
            }

            try {
                runTeam(conversationId, text).collect { event ->
                    lastEventAt = System.currentTimeMillis()
                    when (event) {
                        is TeamEvent.Started -> {
                            stageText.clear()
                            repeat(event.stages.size) { stageText += StringBuilder() }
                            _state.value = _state.value.copy(
                                conversationId = event.conversationId,
                                assistantMessageId = event.assistantId,
                                team = event.stages.map { stage ->
                                    TeamStageUi(
                                        index = stage.index,
                                        roleId = stage.roleId,
                                        name = stage.name,
                                        emoji = stage.emoji,
                                    )
                                },
                            )
                        }

                        is TeamEvent.RoleStarted -> {
                            streamed.clear()
                            stageText.getOrNull(event.index)?.clear()
                            flush(force = true)
                            _state.value = _state.value.copy(
                                team = _state.value.team?.map { stage ->
                                    when {
                                        stage.index == event.index ->
                                            stage.copy(status = TeamStageStatus.RUNNING, text = "", summary = "")
                                        stage.status == TeamStageStatus.RUNNING ->
                                            stage.copy(status = TeamStageStatus.WAITING)
                                        else -> stage
                                    }
                                },
                            )
                        }

                        is TeamEvent.RoleDelta -> {
                            streamed.append(event.text)
                            stageText.getOrNull(event.index)?.append(event.text)
                            flush()
                        }

                        is TeamEvent.RoleTool -> {
                            flush(force = true)
                            _state.value = _state.value.copy(
                                toolActivity = _state.value.toolActivity + ToolActivityUi(
                                    toolName = event.toolName,
                                    detail = event.detail,
                                    ok = event.ok,
                                    output = event.output,
                                ),
                            )
                        }

                        is TeamEvent.RoleDone -> {
                            flush(force = true)
                            _state.value = _state.value.copy(
                                team = _state.value.team?.map { stage ->
                                    if (stage.index != event.index) {
                                        stage
                                    } else {
                                        stage.copy(
                                            status = if (event.ok) TeamStageStatus.DONE
                                            else TeamStageStatus.FAILED,
                                            summary = event.summary.ifBlank { stage.summary },
                                            error = event.error,
                                            tokensIn = event.tokensIn,
                                            tokensOut = event.tokensOut,
                                        )
                                    }
                                },
                            )
                        }

                        is TeamEvent.Completed -> {
                            _state.value = _state.value.copy(
                                isRunning = false,
                                streamingText = "",
                                assistantMessageId = null,
                                finishedText = event.fullText,
                                completedRuns = _state.value.completedRuns + 1,
                            )
                            runNotifier.answerReady()
                        }

                        is TeamEvent.Failed -> {
                            _state.value = _state.value.copy(
                                retry = null,
                                isRunning = false,
                                streamingText = "",
                                assistantMessageId = null,
                                error = event.error,
                            )
                            failures.trySend(event.error)
                            runNotifier.runFailed()
                        }
                    }
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                _state.value = _state.value.copy(
                    isRunning = false,
                    streamingText = "",
                    assistantMessageId = null,
                    error = if (stalled) com.personalaiagent.core.AppError.Timeout else _state.value.error,
                )
                if (stalled) failures.trySend(com.personalaiagent.core.AppError.Timeout)
                throw cancelled
            } catch (unexpected: Exception) {
                val error = (unexpected as? com.personalaiagent.data.remote.ProviderException)?.error
                    ?: com.personalaiagent.core.AppError.Network
                _state.value = _state.value.copy(
                    isRunning = false,
                    streamingText = "",
                    assistantMessageId = null,
                    error = error,
                )
                failures.trySend(error)
            } finally {
                watchdog?.cancel()
                stopService()
            }
        }

        val started = job
        if (started != null) {
            watchdog = scope.launch {
                while (started.isActive) {
                    kotlinx.coroutines.delay(5_000)
                    if (waits.waiting) {
                        lastEventAt = System.currentTimeMillis()
                        continue
                    }
                    val idle = System.currentTimeMillis() - lastEventAt
                    if (idle > com.personalaiagent.core.AppConstants.RUN_STALL_TIMEOUT_MS) {
                        stalled = true
                        started.cancel()
                        break
                    }
                }
            }
        }
        return true
    }

    fun stop() {
        stalled = false
        job?.cancel()
        watchdog?.cancel()
        job = null
        _state.value = _state.value.copy(
            isRunning = false,
            streamingText = "",
            assistantMessageId = null,
            retry = null,
        )
    }

    fun clearError() {
        _state.value = _state.value.copy(error = null)
    }

    fun attachConversation(conversationId: String?) {
        _state.value = _state.value.copy(conversationId = conversationId)
    }

    /** True when a run is active; the chat screen uses it to re-attach on open. */
    val isRunning: Boolean get() = _state.value.isRunning

    private fun startService(title: String?) {
        val intent = Intent(context, AgentRunService::class.java).apply {
            putExtra(AgentRunService.EXTRA_TITLE, title)
        }
        runCatching { ContextCompat.startForegroundService(context, intent) }
    }

    private fun stopService() {
        runCatching { context.stopService(Intent(context, AgentRunService::class.java)) }
    }

    private companion object {
        /** How often streamed text is pushed to the UI while a run is active. */
        const val STREAM_FLUSH_MS = 60L

        /** Keep the tail of a long reasoning stream; it is a preview, not a log. */
        const val MAX_REASONING_CHARS = 8_000
    }
}
