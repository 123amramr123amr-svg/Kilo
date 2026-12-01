package com.personalaiagent.domain.usecase.team

import com.personalaiagent.domain.model.ProviderKind
import com.personalaiagent.domain.model.TeamDefaults
import com.personalaiagent.domain.model.TeamRole
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TeamRoleTest {

    @Test
    fun `the seeded team is the four stages the brief asked for`() {
        val roles = TeamDefaults.roles()

        assertEquals(4, roles.size)
        assertEquals(
            listOf("الباحث", "المحلل", "البنّاء", "المراجع"),
            roles.map { it.name },
        )
        assertEquals(listOf(0, 1, 2, 3), roles.map { it.position })
        assertEquals(roles.size, roles.map { it.id }.distinct().size)
        // A role with no brief would just be four copies of the same model.
        assertTrue(roles.all { it.instructions.length > 120 })
        assertTrue(roles.all { it.instructions.isNotBlank() })
        // Nothing is ready before the user enters a key: no silent defaults.
        assertTrue(roles.none { it.isReady })
        assertTrue(roles.all { it.baseUrl.isBlank() })
    }

    @Test
    fun `a role is ready only with a url, a model and a key`() {
        val complete = testRole("r1", "R", "m1")
        assertTrue(complete.isReady)
        assertTrue(complete.missing.isEmpty())

        assertFalse(complete.copy(baseUrl = "").isReady)
        assertFalse(complete.copy(remoteModelId = "").isReady)
        assertFalse(complete.copy(hasKey = false).isReady)
        assertEquals(listOf("baseUrl", "model", "key"), complete.copy(
            baseUrl = "",
            remoteModelId = "",
            hasKey = false,
        ).missing)
    }

    @Test
    fun `each role can point at a different provider kind`() {
        val anthropic = testRole("r1", "R", "claude-x").copy(kind = ProviderKind.ANTHROPIC)
        assertEquals(ProviderKind.ANTHROPIC, anthropic.kind)
        assertTrue(anthropic.isReady)
    }

    @Test
    fun `the limits keep a role editable without letting it swallow a prompt`() {
        assertEquals(8, TeamRole.MAX_ROLES)
        assertTrue(TeamRole.MAX_INSTRUCTIONS in 2_000..20_000)
        assertTrue(TeamRole.MAX_NAME >= 20)
    }
}
