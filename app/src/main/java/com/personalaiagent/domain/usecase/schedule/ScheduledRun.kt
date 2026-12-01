package com.personalaiagent.domain.usecase.schedule

import com.personalaiagent.domain.usecase.SendMessageEvent
import com.personalaiagent.domain.usecase.SendMessageUseCase
import javax.inject.Inject

/**
 * Runs one prompt through the chat pipeline and reports whether it landed.
 *
 * A one-method interface rather than the use case's constructor graph: the
 * scheduling logic is what needs testing, and it should not need a provider,
 * a key store or a database connection to be tested.
 */
fun interface ScheduledRun {
    suspend fun run(prompt: String): Boolean
}

class ChatScheduledRun @Inject constructor(
    private val sendMessage: SendMessageUseCase,
) : ScheduledRun {

    override suspend fun run(prompt: String): Boolean {
        var completed = false
        var failed = false
        // The flow ends on its own: Completed when the answer landed, Failed when
        // the provider refused. Anything else (deltas, tool activity) is history.
        runCatching {
            sendMessage(
                conversationId = null,
                text = prompt,
                preferredModelId = null,
            ).collect { event ->
                when (event) {
                    is SendMessageEvent.Completed -> completed = true
                    is SendMessageEvent.Failed -> failed = true
                    else -> Unit
                }
            }
        }.onFailure { failed = true }
        return completed && !failed
    }
}
