package com.personalaiagent.domain.usecase

import com.personalaiagent.core.AppConstants
import com.personalaiagent.core.Outcome
import com.personalaiagent.data.remote.ChatChunk
import com.personalaiagent.data.remote.ChatRequest
import com.personalaiagent.data.remote.ProviderClient
import com.personalaiagent.data.remote.ProviderClientRouter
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

/** Always asks for the same tool call, until tools are taken away. */
private class EndlessToolClient : ProviderClient {
    val requests = mutableListOf<ChatRequest>()

    override fun stream(request: ChatRequest): Flow<ChatChunk> {
        requests += request
        return flow {
            if (request.tools.isEmpty()) {
                emit(ChatChunk.Delta("Report: 3 files changed, tests not run"))
            } else {
                emit(
                    ChatChunk.ToolCallChunk(
                        ToolCall("call-${requests.size}", AgentToolCatalog.LIST_FILES, "{}"),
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

/**
 * The run that ended with "the agent reached the maximum number of steps" in the
 * middle of real work: the budget, and what happens when it is spent.
 */
class AgentBudgetTest {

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
    fun `the budget is a working number, not six rounds`() {
        assertTrue("a real task needs more than six steps", AppConstants.MAX_AGENT_ROUNDS >= 30)
    }

    @Test
    fun `spending the whole budget ends with a report, never with an error`() = runTest {
        val client = EndlessToolClient()
        val events = useCase(client).invoke(null, "refactor the project", null).toList()

        // The run completes: the closing request is the model's report.
        assertTrue(
            "the run should not fail: ${events.filterIsInstance<SendMessageEvent.Failed>()}",
            events.filterIsInstance<SendMessageEvent.Failed>().isEmpty(),
        )
        val completed = events.filterIsInstance<SendMessageEvent.Completed>().single()
        assertTrue(completed.fullText.contains("Report"))
        assertFalse(completed.fullText.contains("agent_round_limit"))

        // One more request than the budget: the tool-free closing round.
        assertEquals(AppConstants.MAX_AGENT_ROUNDS + 1, client.requests.size)
        assertTrue("the closing round must carry no tools", client.requests.last().tools.isEmpty())
    }

    @Test
    fun `the third identical call is told to stop repeating itself`() = runTest {
        val client = EndlessToolClient()
        useCase(client).invoke(null, "look around", null).toList()

        val toolTurns = client.requests.last().messages.filter { it.role == MessageRole.TOOL }
        assertTrue("the run should have produced tool results", toolTurns.isNotEmpty())
        val noted = toolTurns.count { it.content.startsWith("Note: this exact call") }
        assertTrue("a repeated call must be called out", noted >= 1)
    }
}
