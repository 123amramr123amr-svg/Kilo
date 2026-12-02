package com.personalaiagent.domain.usecase

import com.personalaiagent.core.AppError
import com.personalaiagent.domain.model.ProviderDraft
import com.personalaiagent.domain.model.ProviderKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProviderValidatorTest {

    private fun draft(name: String = "My provider", url: String = "https://api.example.com/v1") =
        ProviderDraft(name = name, kind = ProviderKind.OPENAI_COMPATIBLE, baseUrl = url)

    @Test
    fun `accepts https url`() {
        assertNull(ProviderValidator.validate(draft()))
    }

    @Test
    fun `rejects blank name`() {
        val error = ProviderValidator.validate(draft(name = "   "))
        assertTrue(error is AppError.InvalidInput)
        assertEquals("name", (error as AppError.InvalidInput).reason)
    }

    @Test
    fun `rejects malformed url`() {
        val error = ProviderValidator.validate(draft(url = "not a url"))
        assertEquals("url", (error as AppError.InvalidInput).reason)
    }

    @Test
    fun `rejects unsupported scheme`() {
        val error = ProviderValidator.validate(draft(url = "ftp://example.com/v1"))
        assertEquals("url", (error as AppError.InvalidInput).reason)
    }

    @Test
    fun `rejects plain http for public hosts`() {
        val error = ProviderValidator.validate(draft(url = "http://api.example.com/v1"))
        assertEquals("insecure_url", (error as AppError.InvalidInput).reason)
    }

    @Test
    fun `allows plain http only where the platform allows it too`() {
        // These three are the hosts named in res/xml/network_security_config.xml.
        assertNull(ProviderValidator.validate(draft(url = "http://localhost:1234/v1")))
        assertNull(ProviderValidator.validate(draft(url = "http://127.0.0.1:11434/v1")))
        assertNull(ProviderValidator.validate(draft(url = "http://10.0.2.2:8080/v1")))
    }

    @Test
    fun `refuses plain http to a LAN address instead of failing later`() {
        // The old rule accepted this, then Android blocked the request and the user
        // saw a network error. The form now says why, before anything is saved.
        val error = ProviderValidator.validate(draft(url = "http://192.168.1.20:8080/v1"))
        assertEquals("insecure_url", (error as AppError.InvalidInput).reason)
    }

    @Test
    fun `refuses credentials embedded in the url`() {
        // "https://user:key@host" would leak the secret into logs and error text.
        val error = ProviderValidator.validate(draft(url = "https://user:sk-secret@api.example.com/v1"))
        assertEquals("url", (error as AppError.InvalidInput).reason)
    }

    @Test
    fun `refuses control characters, spaces and absurd lengths`() {
        assertEquals("url", (ProviderValidator.validateBaseUrl("https://api.example.com/v1\nX") as AppError.InvalidInput).reason)
        assertEquals("url", (ProviderValidator.validateBaseUrl("https://api example.com") as AppError.InvalidInput).reason)
        assertEquals(
            "url",
            (ProviderValidator.validateBaseUrl("https://api.example.com/" + "a".repeat(3000)) as AppError.InvalidInput).reason,
        )
    }

    @Test
    fun `normalises trailing slashes and whitespace`() {
        assertEquals(
            "https://api.example.com/v1",
            ProviderValidator.normalizeBaseUrl("  https://api.example.com/v1///  "),
        )
    }

    @Test
    fun `classifies loopback and emulator hosts only`() {
        assertTrue(ProviderValidator.isLocalHost("127.0.0.1"))
        assertTrue(ProviderValidator.isLocalHost("127.9.9.9"))
        assertTrue(ProviderValidator.isLocalHost("localhost"))
        assertTrue(ProviderValidator.isLocalHost("10.0.2.2"))
        // Private but routable: not in the platform's cleartext allow-list.
        assertTrue(!ProviderValidator.isLocalHost("172.16.5.4"))
        assertTrue(!ProviderValidator.isLocalHost("192.168.1.20"))
        assertTrue(!ProviderValidator.isLocalHost("8.8.8.8"))
    }
}
