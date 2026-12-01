package com.personalaiagent.data.backup

import com.personalaiagent.core.AppConstants

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupSerializationTest {

    private val json = Json { ignoreUnknownKeys = true; prettyPrint = true; encodeDefaults = true }

    private fun sampleBundle() = BackupBundle(
        version = 1,
        exportedAt = 1_700_000_000_000,
        appVersion = "1.0.0",
        settings = BackupSettings(language = "ar", displayName = "Ahmed"),
        providers = listOf(
            BackupProvider(
                id = "p1",
                name = "OpenAI",
                kind = "OPENAI_COMPATIBLE",
                baseUrl = "https://api.openai.com/v1",
                isDefault = true,
                status = "CONNECTED",
                lastCheckedAt = 1_700_000_000_000,
                createdAt = 1_700_000_000_000,
            ),
        ),
        models = listOf(
            BackupModel(
                id = "p1::gpt-4o",
                providerId = "p1",
                remoteId = "gpt-4o",
                displayName = "gpt-4o",
                capabilities = "TEXT,VISION",
                contextWindow = 128_000,
                enabled = true,
                isDefault = true,
                temperature = 0.7f,
                maxTokens = 1024,
                topP = 1f,
                systemPrompt = "",
                streaming = true,
                sortOrder = 0,
            ),
        ),
        conversations = listOf(
            BackupConversation("c1", "Hello", 1, 2, "p1", "p1::gpt-4o"),
        ),
        messages = listOf(
            BackupMessage("m1", "c1", "USER", "مرحبا", 1, "COMPLETE"),
        ),
    )

    @Test
    fun `round trips through json`() {
        val encoded = json.encodeToString(BackupBundle.serializer(), sampleBundle())
        val decoded = json.decodeFromString(BackupBundle.serializer(), encoded)
        assertEquals(sampleBundle(), decoded)
    }

    @Test
    fun `arabic content survives serialisation`() {
        val encoded = json.encodeToString(BackupBundle.serializer(), sampleBundle())
        val decoded = json.decodeFromString(BackupBundle.serializer(), encoded)
        assertEquals("مرحبا", decoded.messages.single().content)
    }

    @Test
    fun `backup never claims to contain keys`() {
        val encoded = json.encodeToString(BackupBundle.serializer(), sampleBundle())
        assertFalse(sampleBundle().keysIncluded)
        assertFalse(encoded.contains("\"apiKey\""))
        assertFalse(encoded.contains("sk-"))
    }

    @Test
    fun `the team travels with the backup, without any key`() {
        val bundle = sampleBundle().copy(
            teamRoles = listOf(
                BackupTeamRole(
                    id = "r1",
                    name = "الباحث",
                    emoji = "🔎",
                    instructions = "اجمع الحقائق فقط",
                    kind = "ANTHROPIC",
                    baseUrl = "https://api.anthropic.com/v1",
                    modelId = "claude-test",
                    enabled = true,
                    position = 0,
                ),
            ),
        )
        val encoded = json.encodeToString(BackupBundle.serializer(), bundle)
        val decoded = json.decodeFromString(BackupBundle.serializer(), encoded)

        assertEquals(bundle.teamRoles, decoded.teamRoles)
        assertEquals("🔎", decoded.teamRoles.single().emoji)
        // A role carries no secret: the key stays in the Keystore.
        assertFalse(encoded.contains("apiKey"))
        assertFalse(encoded.contains("cache_control"))
    }

    @Test
    fun `a file written before the team existed still imports`() {
        // Exactly what version 1 of the schema produced: no teamRoles field.
        val legacy = """{"version":1,"exportedAt":1,"appVersion":"1.0","keysIncluded":false,
            "providers":[],"models":[],"conversations":[],"messages":[]}"""
        val decoded = json.decodeFromString(BackupBundle.serializer(), legacy.trimIndent())

        assertEquals(1, decoded.version)
        assertTrue(decoded.teamRoles.isEmpty())
    }

    @Test
    fun `future schema versions are detectable`() {
        val bundle = sampleBundle().copy(version = 99)
        val encoded = json.encodeToString(BackupBundle.serializer(), bundle)
        val decoded = json.decodeFromString(BackupBundle.serializer(), encoded)
        assertTrue(decoded.version > AppConstants.BACKUP_SCHEMA_VERSION)
    }
}
