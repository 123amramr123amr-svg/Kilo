package com.personalaiagent.data.remote

import com.personalaiagent.core.AppConstants
import com.personalaiagent.core.Outcome
import com.personalaiagent.domain.model.AgentTool
import com.personalaiagent.domain.model.ChatTurn
import com.personalaiagent.domain.model.MessageRole
import com.personalaiagent.domain.model.Provider
import com.personalaiagent.domain.model.RemoteModel
import com.personalaiagent.domain.model.ToolCall
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/**
 * Client for the Anthropic Messages API (`/v1/messages`), including tool use
 * (`tool_use` blocks and `tool_result` turns).
 */
class AnthropicClient(
    private val http: HttpEngine,
    private val json: Json,
) : ProviderClient {

    /**
     * Endpoints we already learned do not accept `cache_control`. Kept per app run:
     * a gateway that rejects it is not asked twice in the same session.
     */
    private val cacheRejectedBy: MutableSet<String> =
        java.util.concurrent.ConcurrentHashMap.newKeySet()

    override fun stream(request: ChatRequest): Flow<ChatChunk> {
        val wantsCache = request.params.systemPrompt.isNotBlank() &&
            !cacheRejectedBy.contains(request.baseUrl.trimEnd('/'))
        return flow {
            if (!wantsCache) {
                emitAll(streamBody(request, cache = false))
                return@flow
            }
            try {
                emitAll(streamBody(request, cache = true))
            } catch (rejected: ProviderException) {
                // A 400/422 that names caching or the system field means this
                // endpoint speaks a narrower dialect than Anthropic's: send the
                // same request again without cache_control instead of failing.
                if (!rejected.looksLikeCacheRejection()) throw rejected
                cacheRejectedBy += request.baseUrl.trimEnd('/')
                emitAll(streamBody(request, cache = false))
            }
        }
    }

    private fun streamBody(request: ChatRequest, cache: Boolean): Flow<ChatChunk> = flow {
        try {
            val url = "${request.baseUrl.trimEnd('/')}/messages"
            val headers = mapOf(
                "x-api-key" to request.apiKey,
                "anthropic-version" to AppConstants.ANTHROPIC_VERSION,
                "Accept" to if (request.params.streaming) "text/event-stream" else "application/json",
            )
            val body = buildRequestBody(request, json, cache)

            if (request.params.streaming) {
                val toolCalls = AnthropicToolCallAccumulator()
                http.streamEvents(url, headers, body).collect { event ->
                    val dto = runCatching {
                        json.decodeFromString(AnthropicStreamEventDto.serializer(), event.data.trim())
                    }.getOrNull() ?: return@collect

                    when (dto.type ?: event.event) {
                        "content_block_start" -> {
                            val block = dto.contentBlock
                            if (block?.type == "tool_use") {
                                toolCalls.start(dto.index ?: 0, block.id, block.name)
                            }
                        }

                        "content_block_delta" -> {
                            when (dto.delta?.type) {
                                "text_delta" -> dto.delta?.text?.takeIf { it.isNotEmpty() }
                                    ?.let { emit(ChatChunk.Delta(it)) }

                                "input_json_delta" ->
                                    toolCalls.appendJson(dto.index ?: 0, dto.delta?.partialJson)
                            }
                        }

                        // Cache reads are billed but are *not* part of `input_tokens`,
                        // so they are folded back in: the counter the user sees stays
                        // the real size of the prompt instead of dropping to a handful.
                        "message_start" -> dto.message?.usage?.reportedInputTokens?.let {
                            emit(ChatChunk.Usage(it, null))
                        }

                        "message_delta" -> {
                            dto.usage?.outputTokens?.let { emit(ChatChunk.Usage(null, it)) }
                            dto.delta?.stopReason?.let { reason ->
                                emit(
                                    ChatChunk.Finished(
                                        when (reason.lowercase()) {
                                            "max_tokens" -> StopReason.LENGTH
                                            "tool_use" -> StopReason.TOOL_CALLS
                                            "end_turn", "stop_sequence" -> StopReason.STOP
                                            else -> StopReason.UNKNOWN
                                        },
                                    ),
                                )
                            }
                        }

                        "error" -> throw ProviderException(com.personalaiagent.core.AppError.Server(0))
                    }
                }
                toolCalls.build().forEach { emit(ChatChunk.ToolCallChunk(it)) }
            } else {
                val raw = http.postJson(url, headers, body)
                val parsed = json.decodeFromString(AnthropicMessageResponseDto.serializer(), raw)
                parsed.content.forEach { block ->
                    when (block.type) {
                        "text" -> block.text?.takeIf { it.isNotEmpty() }?.let { emit(ChatChunk.Delta(it)) }
                        "tool_use" -> block.name?.let { name ->
                            emit(
                                ChatChunk.ToolCallChunk(
                                    ToolCall(
                                        id = block.id ?: "tool_0",
                                        name = name,
                                        arguments = block.input?.toString() ?: "{}",
                                    ),
                                ),
                            )
                        }
                    }
                }
                parsed.usage?.let { usage ->
                    emit(ChatChunk.Usage(usage.reportedInputTokens, usage.outputTokens))
                }
            }
            emit(ChatChunk.Completed)
        } catch (e: CancellationException) {
            throw e
        } catch (e: ProviderException) {
            throw e
        } catch (e: Exception) {
            throw ProviderException(e.toAppError(), e)
        }
    }

    /** Visible for tests: exact JSON body sent to the provider. */
    internal fun buildRequestBody(
        request: ChatRequest,
        json: Json,
        cache: Boolean = true,
    ): String {
        val system = request.params.systemPrompt.ifBlank { null }
        val tools = request.tools
        val body = buildJsonObject {
            put("model", request.modelId)
            put("max_tokens", request.params.maxTokens)
            put("temperature", request.params.temperature)
            put("top_p", request.params.topP)
            put("stream", request.params.streaming)
            if (system != null) {
                if (cache) {
                    // Prompt caching: the system prompt and the tool schemas are the
                    // same on every tool round of a run, so they are marked as a
                    // cacheable prefix. Reads cost ~10% of a fresh input token.
                    putJsonArray("system") {
                        addJsonObject {
                            put("type", "text")
                            put("text", system)
                            putJsonObject("cache_control") { put("type", "ephemeral") }
                        }
                    }
                } else {
                    put("system", system)
                }
            }
            put("messages", messagesToJson(request.messages, json))
            if (tools.isNotEmpty()) put("tools", toolsToJson(tools, json, cache))
        }
        return json.encodeToString(JsonObject.serializer(), body)
    }

    /**
     * A rejected `cache_control` is a 4xx whose own sentence names it. Anything
     * else (auth, quota, rate limit) must reach the user untouched.
     */
    private fun ProviderException.looksLikeCacheRejection(): Boolean {
        val server = error as? com.personalaiagent.core.AppError.Server ?: return false
        if (server.code !in 400..422) return false
        val text = (server.detail ?: "").lowercase()
        return text.contains("cache") || text.contains("system")
    }

    /**
     * Anthropic is stricter than OpenAI: no system turns, alternating user/assistant,
     * and tool results are user turns carrying `tool_result` blocks.
     */
    private fun messagesToJson(turns: List<ChatTurn>, json: Json): JsonArray = buildJsonArray {
        turns.filter { it.role != MessageRole.SYSTEM }.forEach { turn ->
            addJsonObject {
                when {
                    turn.role == MessageRole.TOOL -> {
                        put("role", "user")
                        putJsonArray("content") {
                            addJsonObject {
                                put("type", "tool_result")
                                put("tool_use_id", turn.toolCallId ?: "")
                                put("content", turn.content)
                            }
                        }
                    }

                    turn.toolCalls.isNotEmpty() -> {
                        put("role", "assistant")
                        putJsonArray("content") {
                            if (turn.content.isNotBlank()) {
                                addJsonObject {
                                    put("type", "text")
                                    put("text", turn.content)
                                }
                            }
                            turn.toolCalls.forEach { call ->
                                addJsonObject {
                                    put("type", "tool_use")
                                    put("id", call.id)
                                    put("name", call.name)
                                    put("input", parseJsonObject(call.arguments, json))
                                }
                            }
                        }
                    }

                    turn.attachments.isNotEmpty() -> {
                        put("role", "user")
                        putJsonArray("content") {
                            addJsonObject {
                                put("type", "text")
                                put("text", turn.content)
                            }
                            turn.attachments.forEach { attachment ->
                                addJsonObject {
                                    put("type", "image")
                                    putJsonObject("source") {
                                        put("type", "base64")
                                        put("media_type", attachment.mimeType)
                                        put("data", attachment.base64)
                                    }
                                }
                            }
                        }
                    }

                    else -> {
                        put("role", if (turn.role == MessageRole.ASSISTANT) "assistant" else "user")
                        put("content", turn.content)
                    }
                }
            }
        }
    }

    private fun toolsToJson(tools: List<AgentTool>, json: Json, cache: Boolean): JsonArray =
        buildJsonArray {
            tools.forEachIndexed { index, tool ->
                addJsonObject {
                    put("name", tool.name)
                    put("description", tool.description)
                    put("input_schema", parseJsonObject(tool.parametersJson, json))
                    // One breakpoint after the last schema caches the whole tool
                    // list; the system block carries the second breakpoint.
                    if (cache && index == tools.lastIndex) {
                        putJsonObject("cache_control") { put("type", "ephemeral") }
                    }
                }
            }
        }

    private fun parseJsonObject(raw: String, json: Json): JsonObject = runCatching {
        json.parseToJsonElement(raw.ifBlank { "{}" }) as? JsonObject
    }.getOrNull() ?: JsonObject(emptyMap())

    override suspend fun fetchModels(
        provider: Provider,
        apiKey: String,
        baseUrlOverride: String?,
    ): Outcome<List<RemoteModel>> = try {
        val base = (baseUrlOverride ?: provider.baseUrl).trimEnd('/')
        val raw = http.getJson(
            "$base/models?limit=100",
            mapOf(
                "x-api-key" to apiKey,
                "anthropic-version" to AppConstants.ANTHROPIC_VERSION,
                "Accept" to "application/json",
            ),
        )
        val parsed = json.decodeFromString(AnthropicModelListDto.serializer(), raw)
        Outcome.Success(
            parsed.data.map {
                RemoteModel(
                    remoteId = it.id,
                    displayName = it.displayName ?: it.id,
                    contextWindow = ModelCatalog.defaultContextWindow(it.id),
                )
            },
        )
    } catch (e: CancellationException) {
        throw e
    } catch (e: ProviderException) {
        Outcome.Failure(e.error)
    } catch (e: Exception) {
        Outcome.Failure(e.toAppError())
    }
}
