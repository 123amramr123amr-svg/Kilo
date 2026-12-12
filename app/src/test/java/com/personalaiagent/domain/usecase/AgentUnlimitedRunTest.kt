package com.personalaiagent.domain.usecase

import com.personalaiagent.core.Outcome
import com.personalaiagent.data.remote.ChatChunk
import com.personalaiagent.data.remote.ChatRequest
import com.personalaiagent.data.remote.ProviderClient
import com.personalaiagent.data.remote.ProviderClientRouter
import com.personalaiagent.data.remote.StopReason
import com.personalaiagent.domain.model.AppLanguage
import com.personalaiagent.domain.model.AppSettings
import com.personalaiagent.domain.model.MessageRole
import com.personalaiagent.domain.model.Provider
import com.personalaiagent.domain.model.RemoteModel
import com.personalaiagent.domain.model.ToolCall
import com.personalaiagent.domain.usecase.agent.AgentToolCatalog
import com.personalaiagent.domain.usecase.agent.DocumentVault
import com.personalaiagent.domain.usecase.agent.ProjectMemory
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A model that keeps working: [toolRounds] rounds of *distinct* tool calls, then
 * a normal answer. Distinct arguments matter — the loop is allowed to be as long
 * as it likes, and only repetition is treated as being stuck.
 */
private class WorkingClient(private val toolRounds: Int) : ProviderClient {
    val requests = mutableListOf<ChatRequest>()

    override fun stream(request: ChatRequest): Flow<ChatChunk> {
        requests += request
        val turn = requests.size
        return flow {
            when {
                request.tools.isEmpty() -> emit(ChatChunk.Delta("Report: I got this far."))
                turn > toolRounds -> emit(ChatChunk.Delta("All done."))
                else -> emit(
                    ChatChunk.ToolCallChunk(
                        ToolCall(
                            id = "call-$turn",
                            name = AgentToolCatalog.LIST_FILES,
                            arguments = """{"path":"dir$turn"}""",
                        ),
                    ),
                )
            }
            emit(ChatChunk.Completed)
        }
    }

    override suspend fun fetchModels(
        provider: Provider,
        apiKey: String,
        baseUrlOverride: String?,
    ): Outcome<List<RemoteModel>> = Outcome.Success(emptyList())
}

/** The same call, forever: the shape of a stuck loop. */
private class StuckClient : ProviderClient {
    val requests = mutableListOf<ChatRequest>()

    override fun stream(request: ChatRequest): Flow<ChatChunk> {
        requests += request
        return flow {
            if (request.tools.isEmpty()) {
                emit(ChatChunk.Delta("Report: nothing changed."))
            } else {
                emit(ChatChunk.ToolCallChunk(ToolCall("same", AgentToolCatalog.LIST_FILES, "{}")))
            }
            emit(ChatChunk.Completed)
        }
    }

    override suspend fun fetchModels(
        provider: Provider,
        apiKey: String,
        baseUrlOverride: String?,
    ): Outcome<List<RemoteModel>> = Outcome.Success(emptyList())
}

/** Speaks half a sentence, then the connection dies without a terminator. */
private class CuttingClient(private val partial: String, private val rest: String) : ProviderClient {
    val requests = mutableListOf<ChatRequest>()

    override fun stream(request: ChatRequest): Flow<ChatChunk> {
        requests += request
        val first = requests.size == 1
        return flow {
            if (first) {
                emit(ChatChunk.Delta(partial))
                // No ChatChunk.Completed: the stream was cut.
            } else {
                emit(ChatChunk.Delta(rest))
                emit(ChatChunk.Completed)
            }
        }
    }

    override suspend fun fetchModels(
        provider: Provider,
        apiKey: String,
        baseUrlOverride: String?,
    ): Outcome<List<RemoteModel>> = Outcome.Success(emptyList())
}

/**
 * A provider that stops with `length` — out of output tokens — for the first
 * [cappedRounds] answers, then finishes normally.
 */
private class LengthCappedClient(private val cappedRounds: Int) : ProviderClient {
    val requests = mutableListOf<ChatRequest>()

    override fun stream(request: ChatRequest): Flow<ChatChunk> {
        requests += request
        val index = requests.size
        return flow {
            emit(ChatChunk.Delta("Part $index ends with a full stop."))
            if (index <= cappedRounds) {
                // The sentence reads finished, but the provider says it was cut.
                emit(ChatChunk.Finished(StopReason.LENGTH))
                emit(ChatChunk.Completed)
            } else {
                emit(ChatChunk.Finished(StopReason.STOP))
                emit(ChatChunk.Completed)
            }
        }
    }

    override suspend fun fetchModels(
        provider: Provider,
        apiKey: String,
        baseUrlOverride: String?,
    ): Outcome<List<RemoteModel>> = Outcome.Success(emptyList())
}

class AgentUnlimitedRunTest {

    private val workspace = FakeWorkspaceRepository()
    private val chatRepository = FakeChatRepository()
    private val taskRepository = FakeTaskRepository()
    private val credentials = FakeCredentialStore().apply { keys["p1"] = "sk-test" }
    private val settings = FakeSettingsRepository(
        AppSettings(
            language = AppLanguage.ENGLISH,
            onboardingCompleted = true,
            workspaceUri = "content://workspace",
            workspaceName = "Kilo",
        ),
    )

    private fun useCase(client: ProviderClient) = SendMessageUseCase(
        chatRepository = chatRepository,
        providerRepository = FakeProviderRepository(SampleData.provider()),
        modelRepository = FakeModelRepository(SampleData.model()),
        credentialStore = credentials,
        taskRepository = taskRepository,
        settingsRepository = settings,
        clients = ProviderClientRouter(client, client),
        toolExecutor = testExecutor(workspace = workspace, settings = settings),
        json = Json { ignoreUnknownKeys = true },
        time = FakeTime(),
        ids = FakeIds(),
        skillSource = FakeSkillSource(),
        documentVault = DocumentVault(),
        projectMemory = ProjectMemory(workspace),
    )

    @Test
    fun `a long run is not cut at any number of steps`() = runTest {
        val client = WorkingClient(toolRounds = 60)
        val events = useCase(client).invoke(null, "go through the whole project", null).toList()

        assertTrue(
            "a long run must not fail: ${events.filterIsInstance<SendMessageEvent.Failed>()}",
            events.filterIsInstance<SendMessageEvent.Failed>().isEmpty(),
        )
        assertEquals("the model got a step per round, then answered", 61, client.requests.size)
        // No wrap-up: every request carried the tools, so nothing was taken away
        // from the model in the middle of the work.
        assertTrue(client.requests.all { it.tools.size == AgentToolCatalog.tools.size })
        val completed = events.filterIsInstance<SendMessageEvent.Completed>().single()
        assertTrue(completed.fullText.contains("All done"))
    }

    @Test
    fun `a stuck loop ends with a report, never with a step error`() = runTest {
        val client = StuckClient()
        val events = useCase(client).invoke(null, "look around", null).toList()

        val completed = events.filterIsInstance<SendMessageEvent.Completed>().single()
        assertTrue("the run has to end with words, not a banner", completed.fullText.contains("Report"))
        assertFalse(completed.fullText.contains("agent_round_limit"))
        assertTrue(events.filterIsInstance<SendMessageEvent.Failed>().isEmpty())
        assertTrue(
            "the loop guard removes the tools for the closing turn",
            client.requests.last().tools.isEmpty(),
        )
        assertTrue(
            "the model is told why the tools went away",
            client.requests.last().messages.any {
                it.role == MessageRole.USER && it.content.contains("loop")
            },
        )
    }

    @Test
    fun `a stream cut mid-sentence is continued, not left truncated`() = runTest {
        val partial = "The file is open in the editor so you can change "
        // A model asked to continue usually repeats the tail it already wrote.
        val rest = "you can change it now, and the tests pass."
        val client = CuttingClient(partial, rest)
        val events = useCase(client).invoke(null, "explain the file", null).toList()

        val completed = events.filterIsInstance<SendMessageEvent.Completed>().single()
        assertEquals(
            "the answer carries on once, with the repeated tail trimmed",
            "The file is open in the editor so you can change it now, and the tests pass.",
            completed.fullText,
        )
        assertEquals("one reconnect is enough", 2, client.requests.size)
        // The continuation is asked for by name: partial answer + one instruction.
        val messages = client.requests[1].messages
        assertTrue(messages.any { it.role == MessageRole.ASSISTANT && it.content == partial })
        assertTrue(
            messages.last().role == MessageRole.USER &&
                messages.last().content.contains("Continue the exact same"),
        )
    }

    @Test
    fun `a finished answer is not continued even without a terminator`() = runTest {
        // Some providers close the stream without [DONE] on a *complete* answer.
        // Continuing that would make the model talk over itself.
        val client = CuttingClient("This answer is complete and it ends properly.", "and more")
        val events = useCase(client).invoke(null, "say something", null).toList()

        val completed = events.filterIsInstance<SendMessageEvent.Completed>().single()
        assertEquals("This answer is complete and it ends properly.", completed.fullText)
        assertEquals("no reconnect is asked for after a finished sentence", 1, client.requests.size)
    }


    @Test
    fun `a length stop continues the answer even when it reads finished`() = runTest {
        // The old logic only continued when the text *looked* cut; a provider that
        // says "length" ended the turn mid-thought, so the text must carry on.
        val client = LengthCappedClient(cappedRounds = 1)
        val events = useCase(client).invoke(null, "explain everything", null).toList()

        val completed = events.filterIsInstance<SendMessageEvent.Completed>().single()
        assertEquals(2, client.requests.size)
        assertTrue(completed.fullText.contains("Part 1"))
        assertTrue("the second round is appended", completed.fullText.contains("Part 2"))
    }

    @Test
    fun `a clean stop is never continued`() = runTest {
        val client = LengthCappedClient(cappedRounds = 0)
        val events = useCase(client).invoke(null, "a short answer", null).toList()

        val completed = events.filterIsInstance<SendMessageEvent.Completed>().single()
        assertEquals(1, client.requests.size)
        assertEquals("Part 1 ends with a full stop.", completed.fullText)
    }

    @Test
    fun `a provider that always caps out stops at the continuation ceiling`() = runTest {
        // 12 continuations means at most 13 requests, and never an endless loop.
        val client = LengthCappedClient(cappedRounds = 50)
        useCase(client).invoke(null, "write a very long answer", null).toList()

        assertEquals(13, client.requests.size)
    }

    @Test
    fun `plain chat sends no tools at all`() = runTest {
        settings.setPlainChat(true)
        val client = WorkingClient(toolRounds = 0)
        useCase(client).invoke(null, "hello", null).toList()

        assertEquals("plain chat must not advertise a single tool", 0, client.requests.first().tools.size)
        assertFalse(
            "no tool catalog in the system prompt either",
            client.requests.first().messages.first().content.contains("list_files"),
        )
    }

    @Test
    fun `tools are off in plain chat even with a workspace`() {
        val connected = AppSettings(workspaceUri = "content://workspace")
        assertTrue(connected.toolsAllowed)
        assertFalse(connected.copy(plainChat = true).toolsAllowed)
    }
}
