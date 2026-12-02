package com.personalaiagent.domain.usecase

import com.personalaiagent.domain.model.AppSettings
import com.personalaiagent.domain.usecase.team.FakeTeamRepository
import com.personalaiagent.domain.usecase.team.testRole
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * "Delete everything" has to mean everything. The team of agents was added after
 * this use case, and for one release its roles and API keys survived a wipe.
 */
class ClearLocalDataUseCaseTest {

    private val providers = FakeProviderRepository(SampleData.provider())
    private val models = FakeModelRepository(SampleData.model())
    private val chat = FakeChatRepository()
    private val tasks = FakeTaskRepository()
    private val settings = FakeSettingsRepository(AppSettings(displayName = "Ahmed"))
    private val credentials = FakeCredentialStore()
    private val team = FakeTeamRepository(
        initial = listOf(
            testRole("r1", "Researcher", "m-one", position = 0),
            testRole("r2", "Builder", "m-two", position = 1),
        ),
    )

    private fun useCase() = ClearLocalDataUseCase(
        providerRepository = providers,
        modelRepository = models,
        chatRepository = chat,
        taskRepository = tasks,
        settingsRepository = settings,
        credentialStore = credentials,
        teamRepository = team,
    )

    @Test
    fun `the team and its keys do not survive a full wipe`() = runTest {
        team.withKey("r1", "sk-role-1")
        team.withKey("r2", "sk-role-2")
        credentials.keys["p1"] = "sk-provider"

        useCase().invoke()

        assertTrue(team.roles().isEmpty())
        assertNull(team.readKey("r1"))
        assertNull(team.readKey("r2"))
        assertTrue(credentials.keys.isEmpty())
    }

    @Test
    fun `the rest of the data goes too`() = runTest {
        chat.appendMessage(
            com.personalaiagent.domain.model.ChatMessage(
                id = "m1",
                conversationId = "c1",
                role = com.personalaiagent.domain.model.MessageRole.USER,
                content = "hi",
                createdAt = 1L,
                status = com.personalaiagent.domain.model.MessageStatus.COMPLETE,
            ),
        )

        useCase().invoke()

        assertTrue(chat.messages.isEmpty())
        assertTrue(tasks.runs.isEmpty())
        assertEquals("", settings.current().displayName)
    }
}
