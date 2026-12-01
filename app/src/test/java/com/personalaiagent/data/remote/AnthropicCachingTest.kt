package com.personalaiagent.data.remote

import com.personalaiagent.domain.model.AgentTool
import com.personalaiagent.domain.model.ChatTurn
import com.personalaiagent.domain.model.MessageRole
import com.personalaiagent.domain.model.ModelParams
import com.personalaiagent.domain.model.ProviderKind
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Prompt caching is a cost feature, so it has to be proven on the exact bytes
 * that leave the app — and the fallback has to be proven against a server that
 * refuses them.
 */
class AnthropicCachingTest {

    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false }
    private val client = AnthropicClient(HttpEngine(OkHttpClient()), json)

    private fun request(
        streaming: Boolean = false,
        baseUrl: String = "https://api.anthropic.com/v1",
    ) = ChatRequest(
        kind = ProviderKind.ANTHROPIC,
        baseUrl = baseUrl,
        apiKey = "sk-ant-test",
        modelId = "claude-sonnet-test",
        messages = listOf(
            ChatTurn(MessageRole.USER, "hello"),
            ChatTurn(MessageRole.TOOL, "result", toolCallId = "t1"),
        ),
        params = ModelParams(systemPrompt = "You are a careful agent.", streaming = streaming),
        tools = listOf(
            AgentTool("read", "Read a file", """{"type":"object"}"""),
            AgentTool("edit", "Edit a file", """{"type":"object"}"""),
        ),
    )

    @Test
    fun `the system prompt and the tool list are marked cacheable`() {
        val body = client.buildRequestBody(request(), json, cache = true)
        val root = json.parseToJsonElement(body) as JsonObject

        // `system` becomes an array of blocks so it can carry a breakpoint.
        val system = root.getValue("system").jsonArray.single().jsonObject
        assertEquals("You are a careful agent.", system.getValue("text").jsonPrimitive.content)
        assertEquals(
            "ephemeral",
            system.getValue("cache_control").jsonObject.getValue("type").jsonPrimitive.content,
        )

        // One breakpoint at the end of the tool list, and only there.
        val tools = root.getValue("tools").jsonArray.map { it.jsonObject }
        assertEquals(2, tools.size)
        assertFalse(tools.first().containsKey("cache_control"))
        assertEquals(
            "ephemeral",
            tools.last().getValue("cache_control").jsonObject.getValue("type").jsonPrimitive.content,
        )
    }

    @Test
    fun `without caching the body is the plain shape`() {
        val body = client.buildRequestBody(request(), json, cache = false)

        assertTrue(body.contains("\"system\":\"You are a careful agent.\""))
        assertFalse(body.contains("cache_control"))
    }

    @Test
    fun `cached tokens are folded back into the reported prompt size`() {
        val usage = AnthropicUsageDto(
            inputTokens = 12,
            outputTokens = 40,
            cacheCreationInputTokens = 800,
            cacheReadInputTokens = 4_000,
        )
        assertEquals(4_812, usage.reportedInputTokens)
        // A plain response still reports what it always did.
        assertEquals(12, AnthropicUsageDto(inputTokens = 12).reportedInputTokens)
        org.junit.Assert.assertNull(AnthropicUsageDto().reportedInputTokens)
    }

    @Test
    fun `a gateway that rejects cache_control gets the same request without it`() = runBlocking {
        val server = MockWebServer()
        server.enqueue(
            MockResponse()
                .setResponseCode(400)
                .setBody(
                    """{"type":"error","error":{"message":"cache_control: Extra inputs are not permitted"}}""",
                ),
        )
        server.enqueue(
            MockResponse().setBody(
                """{"content":[{"type":"text","text":"hi there"}],"usage":{"input_tokens":5,"output_tokens":3}}""",
            ),
        )
        server.start()

        try {
            val baseUrl = server.url("/v1").toString().trimEnd('/')
            val chunks = client.stream(request(streaming = false, baseUrl = baseUrl)).toList()

            val text = chunks.filterIsInstance<ChatChunk.Delta>().joinToString("") { it.text }
            assertEquals("hi there", text)

            val first = server.takeRequest().body.readUtf8()
            val second = server.takeRequest().body.readUtf8()
            assertTrue(first.contains("cache_control"))
            // The retry is the same request, just without the rejected field.
            assertFalse(second.contains("cache_control"))
            assertTrue(second.contains("You are a careful agent."))
            assertTrue(second.contains("hello"))
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun `an auth failure is not retried`() = runBlocking {
        val server = MockWebServer()
        server.enqueue(
            MockResponse().setResponseCode(401).setBody("""{"error":{"message":"invalid key"}}"""),
        )
        server.start()

        try {
            val baseUrl = server.url("/v1").toString().trimEnd('/')
            val failure = runCatching {
                client.stream(request(streaming = false, baseUrl = baseUrl)).toList()
            }.exceptionOrNull()

            assertTrue(failure is ProviderException)
            assertEquals(1, server.requestCount)
        } finally {
            server.shutdown()
        }
    }
}
