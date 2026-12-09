package com.personalaiagent.domain.usecase.team

import com.personalaiagent.core.AppError
import com.personalaiagent.data.remote.ChatChunk
import com.personalaiagent.data.remote.ProviderClientRouter
import com.personalaiagent.domain.model.MessageRole
import com.personalaiagent.domain.model.MessageStatus
import com.personalaiagent.domain.model.TaskStatus
import com.personalaiagent.domain.model.TaskStepName
import com.personalaiagent.domain.usecase.FakeChatRepository
import com.personalaiagent.domain.usecase.FakeIds
import com.personalaiagent.domain.usecase.FakeSettingsRepository
import com.personalaiagent.domain.usecase.FakeSkillSource
import com.personalaiagent.domain.usecase.FakeTaskRepository
import com.personalaiagent.domain.usecase.FakeTime
import com.personalaiagent.domain.usecase.agent.ProjectMemory
import com.personalaiagent.domain.usecase.testExecutor
import com.personalaiagent.domain.usecase.FakeWorkspaceRepository
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RunTeamUseCaseTest {

    private val chatRepository = FakeChatRepository()
    private val taskRepository = FakeTaskRepository()
    private val settings = FakeSettingsRepository()

    private fun pipeline(
        team: FakeTeamRepository,
        client: RoleAwareClient,
    ): RunTeamUseCase = RunTeamUseCase(
        teamRepository = team,
        chatRepository = chatRepository,
        taskRepository = taskRepository,
        settingsRepository = settings,
        clients = ProviderClientRouter(client, client),
        toolExecutor = testExecutor(workspace = FakeWorkspaceRepository()),
        projectMemory = ProjectMemory(FakeWorkspaceRepository()),
        skillSource = FakeSkillSource(),
        time = FakeTime(),
        ids = FakeIds(),
    )

    private fun team(vararg roles: com.personalaiagent.domain.model.TeamRole): FakeTeamRepository {
        val repository = FakeTeamRepository(initial = roles.toList())
        roles.forEach { repository.withKey(it.id, "sk-${it.id}") }
        return repository
    }

    @Test
    fun `roles run in order and each one receives the previous output`() = runTest {
        val client = RoleAwareClient(
            answers = emptyMap(),
            answersInOrder = listOf(
                listOf(ChatChunk.Delta("RESEARCH NOTES"), ChatChunk.Completed),
                listOf(ChatChunk.Delta("THE PLAN"), ChatChunk.Completed),
                listOf(ChatChunk.Delta("THE DELIVERY"), ChatChunk.Completed),
            ),
        )
        val repository = team(
            testRole("r1", "Researcher", "m-one", position = 0),
            testRole("r2", "Analyst", "m-one", position = 1),
            testRole("r3", "Builder", "m-one", position = 2),
        )

        val events = pipeline(repository, client).invoke(null, "Build me a thing").toList()

        // One model, three stages: what changes between requests is the brief.
        assertEquals(3, client.requests.size)
        assertTrue(
            "every stage runs on the team's one model",
            client.requests.all { it.modelId == "m-one" },
        )
        val briefs = client.requests.map { request -> request.messages.first().content }
        assertTrue(briefs[0].contains("Researcher"))
        assertTrue(briefs[1].contains("Analyst"))
        assertTrue(briefs[2].contains("Builder"))
        // Everything the earlier role produced travels to the next stage.
        assertTrue(client.requests[1].messages.joinToString { it.content }.contains("RESEARCH NOTES"))
        assertTrue(client.requests[2].messages.joinToString { it.content }.contains("THE PLAN"))
        // …and the last role's text is what lands in the conversation.
        val completed = events.filterIsInstance<TeamEvent.Completed>().single()
        assertEquals("THE DELIVERY", completed.fullText)
        assertEquals(
            "THE DELIVERY",
            chatRepository.messages.first { it.role == MessageRole.ASSISTANT }.content,
        )
        assertEquals(MessageStatus.COMPLETE, chatRepository.messages.last().status)
        assertEquals(3, events.filterIsInstance<TeamEvent.RoleStarted>().size)
        assertTrue(events.filterIsInstance<TeamEvent.RoleDone>().all { it.ok })
        assertEquals(TaskStatus.SUCCEEDED, taskRepository.runs.single().status)
        assertEquals(3, taskRepository.steps.count { it.name == TaskStepName.TEAM_ROLE })
    }

    @Test
    fun `the whole team runs on the first role's model and key`() = runTest {
        val client = RoleAwareClient(answers = emptyMap())
        val repository = team(
            testRole("r1", "Researcher", "m-one", position = 0),
            testRole("r2", "Analyst", "m-two", position = 1),
        )

        pipeline(repository, client).invoke(null, "go").toList()

        // One team, one model: roles differ by their instructions, not by the
        // endpoint or the key, so two models cannot disagree about one workspace.
        assertEquals(listOf("sk-r1", "sk-r1"), client.requests.map { it.apiKey })
        assertEquals(listOf("m-one", "m-one"), client.requests.map { it.modelId })
        assertTrue(client.requests.all { it.baseUrl == "https://example.test/v1" })
    }

    @Test
    fun `a role with no key is skipped instead of breaking the runnable ones`() = runTest {
        val client = RoleAwareClient(answers = emptyMap())
        val repository = FakeTeamRepository(
            initial = listOf(
                testRole("r1", "Researcher", "m-one", position = 0),
                testRole("r2", "Builder", "m-two", position = 1),
            ),
        )
        repository.withKey("r2", "sk-r2")

        val events = pipeline(repository, client).invoke(null, "go").toList()

        val started = events.filterIsInstance<TeamEvent.Started>().single()
        assertEquals(1, started.stages.size)
        assertEquals("Builder", started.stages.single().name)
        assertEquals(listOf("m-two"), client.requests.map { it.modelId })
    }

    @Test
    fun `no usable role is reported instead of sending a request`() = runTest {
        val client = RoleAwareClient(answers = emptyMap())
        val repository = FakeTeamRepository(
            initial = listOf(testRole("r1", "Researcher", "m-one")),
        )

        val events = pipeline(repository, client).invoke(null, "go").toList()

        val failure = events.filterIsInstance<TeamEvent.Failed>().single()
        assertEquals(AppError.Unknown("team_not_configured"), failure.error)
        assertTrue(client.requests.isEmpty())
        assertTrue(chatRepository.messages.isEmpty())
    }

    @Test
    fun `a failing role stops the pipeline and keeps what was already delivered`() = runTest {
        val client = RoleAwareClient(
            answers = mapOf(
                "m-one" to listOf(ChatChunk.Delta("FIRST PART"), ChatChunk.Completed),
            ),
            // The team shares one model now, so the failure is staged on the second
            // stage rather than on a second model id.
            failOnCall = 2,
            failure = AppError.Auth,
        )
        val repository = team(
            testRole("r1", "Researcher", "m-one", position = 0),
            testRole("r2", "Analyst", "m-two", position = 1),
            testRole("r3", "Builder", "m-three", position = 2),
        )

        val events = pipeline(repository, client).invoke(null, "go").toList()

        val failed = events.filterIsInstance<TeamEvent.Failed>().single()
        assertEquals(AppError.Auth, failed.error)
        assertEquals("FIRST PART", failed.partialText)
        // The third role never ran, and every role used the team's one model.
        assertEquals(listOf("m-one", "m-one"), client.requests.map { it.modelId })
        assertEquals(
            MessageStatus.FAILED,
            chatRepository.messages.first { it.role == MessageRole.ASSISTANT }.status,
        )
        assertEquals(TaskStatus.FAILED, taskRepository.runs.single().status)
        val roleDone = events.filterIsInstance<TeamEvent.RoleDone>()
        assertTrue(roleDone.first().ok)
        assertFalse(roleDone.last().ok)
    }

    @Test
    fun `without a workspace the roles get no tools at all`() = runTest {
        val client = RoleAwareClient(answers = emptyMap())
        val repository = team(testRole("r1", "Researcher", "m-one"))

        pipeline(repository, client).invoke(null, "go").toList()

        assertTrue(client.requests.all { it.tools.isEmpty() })
        assertFalse(
            client.requests.first().messages.first().content.contains("write_file"),
        )
    }

    @Test
    fun `the role brief is what the model is told, not a generic instruction`() = runTest {
        val client = RoleAwareClient(answers = emptyMap())
        val repository = team(
            testRole("r1", "Researcher", "m-one", instructions = "Only gather facts. Never edit files."),
        )

        pipeline(repository, client).invoke(null, "go").toList()

        val system = client.requests.single().messages.first { it.role == MessageRole.SYSTEM }
        assertTrue(system.content.contains("Only gather facts"))
        assertTrue(system.content.contains("go"))
    }
}
