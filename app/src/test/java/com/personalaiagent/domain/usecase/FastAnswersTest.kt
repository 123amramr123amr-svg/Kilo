package com.personalaiagent.domain.usecase

import com.personalaiagent.data.remote.ChatChunk
import com.personalaiagent.data.remote.ProviderClient
import com.personalaiagent.data.remote.ProviderClientRouter
import com.personalaiagent.domain.model.AppLanguage
import com.personalaiagent.domain.model.AppSettings
import com.personalaiagent.domain.model.ChatMessage
import com.personalaiagent.domain.model.Conversation
import com.personalaiagent.domain.model.MessageRole
import com.personalaiagent.domain.model.MessageStatus
import com.personalaiagent.domain.model.TaskStepName
import com.personalaiagent.domain.usecase.agent.DocumentVault
import com.personalaiagent.domain.usecase.agent.ProjectMemory
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What makes a reply *feel* fast: a request the provider can cache, a context that
 * does not carry the same big file forever, and numbers that say what happened.
 */
class FastAnswersTest {

    private val chat = FakeChatRepository()
    private val tasks = FakeTaskRepository()
    // The run refuses to start without a key; the existing tests seed "p1" the same way.
    private val credentials = FakeCredentialStore().apply { keys["p1"] = "sk-test" }
    private val settings = FakeSettingsRepository(
        AppSettings(
            language = AppLanguage.ENGLISH,
            onboardingCompleted = true,
            workspaceUri = "content://workspace",
            workspaceName = "Kilo",
        ),
    )

    private fun useCase(client: ProviderClient): SendMessageUseCase {
        val workspace = FakeWorkspaceRepository()
        return SendMessageUseCase(
            chatRepository = chat,
            providerRepository = FakeProviderRepository(SampleData.provider()),
            modelRepository = FakeModelRepository(SampleData.model()),
            credentialStore = credentials,
            taskRepository = tasks,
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
    }

    private fun seedEarlierConversation() {
        chat.conversations += Conversation(
            id = "c-old",
            title = "Cairo trip",
            createdAt = 500,
            updatedAt = 900,
            providerId = "p1",
            modelId = "p1::gpt-4o",
        )
        chat.messages += ChatMessage(
            id = "m-old",
            conversationId = "c-old",
            role = MessageRole.USER,
            content = "I am planning a trip to Cairo in May",
            createdAt = 501,
            status = MessageStatus.COMPLETE,
        )
    }

    @Test
    fun `the stable part comes first and the changing memory comes last`() = runTest {
        seedEarlierConversation()
        val client = FakeProviderClient()
        useCase(client).invoke(null, "and the weather?", null).toList()

        val system = client.requests.single().messages.first { it.role == MessageRole.SYSTEM }.content
        val userPrompt = system.indexOf("Be brief")
        val rules = system.indexOf("Answer rules")
        val tools = system.indexOf("on-device agent")
        val memory = system.indexOf("Earlier conversations")

        assertTrue("the user's own prompt stays first", userPrompt == 0)
        assertTrue("the rules follow it", rules > userPrompt)
        assertTrue("the tool catalog follows the rules", tools > rules)
        // Only the memory changes from turn to turn, so it must be the tail — that is
        // the part the provider can cache.
        assertTrue(memory > tools)
    }

    @Test
    fun `memory of other chats is sent on the first turn and not on later ones`() = runTest {
        seedEarlierConversation()
        val client = FakeProviderClient()
        val first = useCase(client).invoke(null, "hello", null).toList()
            .filterIsInstance<SendMessageEvent.Started>().single()

        useCase(client).invoke(first.conversationId, "second question", null).toList()

        val firstSystem = client.requests[0].messages.first { it.role == MessageRole.SYSTEM }.content
        val secondSystem = client.requests[1].messages.first { it.role == MessageRole.SYSTEM }.content
        assertTrue(firstSystem.contains("Earlier conversations"))
        assertFalse(secondSystem.contains("Earlier conversations"))
        // The rules never leave, whatever the turn.
        assertTrue(secondSystem.contains("Answer rules"))
        assertTrue(secondSystem.startsWith("Be brief"))
    }

    @Test
    fun `an old tool output is shortened while the newest one stays whole`() = runTest {
        val conversation = "c-tools"
        chat.conversations += Conversation(
            id = conversation,
            title = "Refactor",
            createdAt = 100,
            updatedAt = 200,
            providerId = "p1",
            modelId = "p1::gpt-4o",
        )
        val big = "x".repeat(9_000)
        chat.messages += ChatMessage(
            id = "t-old",
            conversationId = conversation,
            role = MessageRole.TOOL,
            content = "OLD-START" + big,
            createdAt = 101,
            status = MessageStatus.COMPLETE,
        )
        // Five newer results push the first one out of the "recent" window.
        repeat(5) { index ->
            chat.messages += ChatMessage(
                id = "t-new-$index",
                conversationId = conversation,
                role = MessageRole.TOOL,
                content = "NEW-$index-" + "y".repeat(50),
                createdAt = 102L + index,
                status = MessageStatus.COMPLETE,
            )
        }

        val client = FakeProviderClient()
        useCase(client).invoke(conversation, "continue", null).toList()

        val tools = client.requests.last().messages.filter { it.role == MessageRole.TOOL }
        val old = tools.first { it.content.startsWith("OLD-START") }
        assertTrue("the old result must be cut", old.content.length < 2_000)
        assertTrue("and it has to say so", old.content.contains("shortened"))
        assertTrue("the newest results stay intact", tools.last().content == "NEW-4-" + "y".repeat(50))
    }

    private fun receiveDetail(): String {
        val step = tasks.steps.lastOrNull { it.name == TaskStepName.RECEIVE_RESPONSE }
        assertTrue(
            "no RECEIVE_RESPONSE step; the log holds ${tasks.steps.map { it.name }}",
            step != null,
        )
        return step?.detail.orEmpty()
    }

    @Test
    fun `the log records the first token and the speed`() = runTest {
        val streamed = FakeProviderClient(
            chunks = listOf(
                ChatChunk.Delta("one "),
                ChatChunk.Delta("two "),
                ChatChunk.Delta("three"),
                ChatChunk.Completed,
            ),
        )
        useCase(streamed).invoke(null, "count", null).toList()

        val detail = receiveDetail()
        assertTrue("first token missing in: $detail", detail.contains("first token"))
        assertTrue("speed missing in: $detail", detail.contains("ch/s"))
        assertFalse(detail.contains("sent as one block"))
    }

    @Test
    fun `a provider that ignores stream is named in the log`() = runTest {
        // One delta carrying the whole answer: exactly what a gateway that ignores
        // stream=true looks like from here.
        val block = FakeProviderClient(
            chunks = listOf(ChatChunk.Delta("a".repeat(400)), ChatChunk.Completed),
        )
        useCase(block).invoke(null, "again", null).toList()

        val detail = receiveDetail()
        assertTrue("not named in: $detail", detail.contains("sent as one block"))
    }
}
