package com.personalaiagent.domain.usecase.team

import com.personalaiagent.core.AppError
import com.personalaiagent.core.Outcome
import com.personalaiagent.data.remote.ChatChunk
import com.personalaiagent.data.remote.ChatRequest
import com.personalaiagent.data.remote.ProviderClientRouter
import com.personalaiagent.data.remote.ProviderException
import com.personalaiagent.domain.model.ChatTurn
import com.personalaiagent.domain.model.MessageRole
import com.personalaiagent.domain.model.ModelParams
import com.personalaiagent.domain.model.ProviderKind
import javax.inject.Inject
import kotlinx.coroutines.CancellationException

data class RoleTestResult(val reply: String, val millis: Long)

/**
 * Proves a role actually works: a real, tiny call to **that role's** endpoint,
 * model and key. Listing models would not tell the user whether this triple
 * answers, and a wrong model id on a right endpoint is the most common mistake.
 */
class TestRoleUseCase @Inject constructor(
    private val clients: ProviderClientRouter,
) {

    suspend operator fun invoke(
        kind: ProviderKind,
        baseUrl: String,
        modelId: String,
        apiKey: String,
        roleName: String,
    ): Outcome<RoleTestResult> {
        if (baseUrl.isBlank()) return Outcome.Failure(AppError.InvalidInput("url"))
        if (modelId.isBlank()) return Outcome.Failure(AppError.InvalidInput("role_model"))
        if (apiKey.isBlank()) return Outcome.Failure(AppError.MissingKey(roleName))

        val request = ChatRequest(
            kind = kind,
            baseUrl = baseUrl.trim(),
            apiKey = apiKey.trim(),
            modelId = modelId.trim(),
            messages = listOf(
                ChatTurn(
                    role = MessageRole.USER,
                    content = "Reply with the single word: OK",
                ),
            ),
            params = ModelParams(temperature = 0f, maxTokens = 24),
            tools = emptyList(),
        )

        val started = System.currentTimeMillis()
        val reply = StringBuilder()
        return try {
            clients.forKind(kind).stream(request).collect { chunk ->
                when (chunk) {
                    is ChatChunk.Delta -> reply.append(chunk.text)
                    is ChatChunk.Usage, is ChatChunk.Reasoning,
                    is ChatChunk.ToolCallChunk, ChatChunk.Completed, is ChatChunk.Finished -> Unit
                }
            }
            Outcome.Success(
                RoleTestResult(
                    reply = reply.toString().trim().take(60).ifBlank { "OK" },
                    millis = System.currentTimeMillis() - started,
                ),
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Outcome.Failure((error as? ProviderException)?.error ?: AppError.Network)
        }
    }
}
