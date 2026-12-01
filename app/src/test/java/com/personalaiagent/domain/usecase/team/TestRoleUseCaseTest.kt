package com.personalaiagent.domain.usecase.team

import com.personalaiagent.core.AppError
import com.personalaiagent.core.Outcome
import com.personalaiagent.data.remote.ChatChunk
import com.personalaiagent.data.remote.ProviderClientRouter
import com.personalaiagent.domain.model.ProviderKind
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TestRoleUseCaseTest {

    private fun useCase(client: RoleAwareClient) =
        TestRoleUseCase(ProviderClientRouter(client, client))

    @Test
    fun `a working role answers and reports what it said`() = runTest {
        val client = RoleAwareClient(
            answers = mapOf("m-one" to listOf(ChatChunk.Delta("OK"), ChatChunk.Completed)),
        )

        val result = useCase(client)(
            kind = ProviderKind.OPENAI_COMPATIBLE,
            baseUrl = "https://example.test/v1",
            modelId = "m-one",
            apiKey = "sk-1",
            roleName = "Researcher",
        )

        val success = result as Outcome.Success
        assertEquals("OK", success.value.reply)
        // The test hits the role's own triple, not a generic provider probe.
        assertEquals("m-one", client.requests.single().modelId)
        assertEquals("sk-1", client.requests.single().apiKey)
        assertEquals("https://example.test/v1", client.requests.single().baseUrl)
        assertTrue(client.requests.single().tools.isEmpty())
    }

    @Test
    fun `a role with a missing key is rejected before any request`() = runTest {
        val client = RoleAwareClient(answers = emptyMap())

        val result = useCase(client)(
            kind = ProviderKind.OPENAI_COMPATIBLE,
            baseUrl = "https://example.test/v1",
            modelId = "m-one",
            apiKey = "",
            roleName = "Analyst",
        )

        assertEquals(Outcome.Failure(AppError.MissingKey("Analyst")), result)
        assertTrue(client.requests.isEmpty())
    }

    @Test
    fun `a role with no model is rejected before any request`() = runTest {
        val client = RoleAwareClient(answers = emptyMap())

        val result = useCase(client)(
            kind = ProviderKind.ANTHROPIC,
            baseUrl = "https://example.test/v1",
            modelId = " ",
            apiKey = "sk-1",
            roleName = "Analyst",
        )

        assertEquals(Outcome.Failure(AppError.InvalidInput("role_model")), result)
        assertTrue(client.requests.isEmpty())
    }

    @Test
    fun `the provider's real error is what the user sees`() = runTest {
        val client = RoleAwareClient(
            answers = emptyMap(),
            failOnModel = "m-bad",
            failure = AppError.HttpNotFound,
        )

        val result = useCase(client)(
            kind = ProviderKind.OPENAI_COMPATIBLE,
            baseUrl = "https://example.test/v1",
            modelId = "m-bad",
            apiKey = "sk-1",
            roleName = "Builder",
        )

        assertEquals(Outcome.Failure(AppError.HttpNotFound), result)
    }
}
