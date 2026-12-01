package com.personalaiagent.platform

import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Text another app shared into this one ("Share → Kilo").
 *
 * The `Intent` arrives at [MainActivity][com.personalaiagent.MainActivity], which
 * lives outside the Compose tree; the chat screen is what actually needs the text.
 * This singleton is the hand-off point between them.
 *
 * It never auto-sends. A share pre-fills the composer so the user can add an
 * instruction (or just press send) — spending money on a request the user did not
 * write would be the wrong default.
 */
@Singleton
class ShareInbox @Inject constructor() {

    private val _pending = MutableStateFlow<SharedText?>(null)
    val pending: StateFlow<SharedText?> = _pending.asStateFlow()

    /** Called from the Activity. Ignores blank shares. */
    fun offer(subject: String?, text: String?) {
        val body = text?.trim().orEmpty()
        if (body.isEmpty()) return
        _pending.value = SharedText(subject = subject?.trim().orEmpty(), text = body)
    }

    /** Takes the pending share and empties the inbox, so a rotation cannot replay it. */
    fun consume(): SharedText? {
        val value = _pending.value
        _pending.value = null
        return value
    }

    fun clear() {
        _pending.value = null
    }
}

data class SharedText(val subject: String, val text: String) {

    /**
     * What the composer receives. A link shared from a browser carries the page
     * title as the subject, and keeping it gives the model the context the raw
     * URL does not.
     */
    val composerText: String
        get() = when {
            subject.isBlank() -> text
            text.startsWith(subject, ignoreCase = true) -> text
            else -> "$subject\n$text"
        }
}
