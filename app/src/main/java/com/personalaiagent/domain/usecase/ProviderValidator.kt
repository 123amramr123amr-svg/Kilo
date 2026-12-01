package com.personalaiagent.domain.usecase

import com.personalaiagent.core.AppError
import com.personalaiagent.domain.model.ProviderDraft

/**
 * Validation shared by the provider form and by tests.
 *
 * Security note: plain HTTP is accepted only where it is both safe and permitted
 * by the platform — a server on this same device. See [isLocalHost] and
 * `res/xml/network_security_config.xml`; the two must stay in step.
 */
object ProviderValidator {

    fun normalizeBaseUrl(raw: String): String = raw.trim().trimEnd('/')

    fun validate(draft: ProviderDraft): AppError? {
        if (draft.name.isBlank()) return AppError.InvalidInput("name")
        return validateBaseUrl(draft.baseUrl)
    }

    /**
     * One rule for every screen that asks for a base URL (providers and team
     * roles used to disagree, and the team one accepted any string containing
     * "localhost").
     */
    fun validateBaseUrl(raw: String): AppError? {
        val url = normalizeBaseUrl(raw)
        if (url.isBlank()) return AppError.InvalidInput("url")
        // Control characters, spaces and anything over a sane length are refused
        // before a URI parser ever sees them.
        if (url.length > MAX_URL_LENGTH || url.any { it.code < 0x21 || it.code == 0x7F }) {
            return AppError.InvalidInput("url")
        }
        val uri = runCatching { java.net.URI(url) }.getOrNull()
            ?: return AppError.InvalidInput("url")
        val scheme = uri.scheme?.lowercase()
        if (scheme != "http" && scheme != "https") return AppError.InvalidInput("url")
        // "https://user:pass@host" would put a secret in the URL, in logs and in
        // error messages. Keys belong in the key field, never in the address.
        if (!uri.userInfo.isNullOrEmpty()) return AppError.InvalidInput("url")
        val host = uri.host
        if (host.isNullOrBlank()) return AppError.InvalidInput("url")
        if (scheme == "http" && !isLocalHost(host)) return AppError.InvalidInput("insecure_url")
        return null
    }

    /**
     * Hosts where plain http is genuinely safe *and* actually permitted by
     * `res/xml/network_security_config.xml`: the server is on this same device (or
     * the emulator's host alias), so the bytes never cross a network.
     *
     * A LAN address (192.168.x, 10.x, 172.16-31.x) is deliberately **not** in this
     * list: the platform blocks cleartext for it, so accepting it here would only
     * move the failure from the form to the chat.
     */
    fun isLocalHost(host: String): Boolean {
        val h = host.lowercase().trim('[', ']')
        return h == "localhost" || h == "127.0.0.1" || h == "10.0.2.2" || h.startsWith("127.")
    }

    private const val MAX_URL_LENGTH = 2_048
}
