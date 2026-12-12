package com.personalaiagent.platform

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The share inbox holds one pending text. The risky cases are a rotation replaying
 * the same share and a shared subject being duplicated into the message.
 */
class ShareInboxTest {

    @Test
    fun `offer then consume hands the text over exactly once`() {
        val inbox = ShareInbox()
        inbox.offer(subject = null, text = "text")
        assertEquals("text", inbox.pending.value?.text)
        assertEquals("text", inbox.consume()?.text)
        assertNull(inbox.consume())
        assertNull(inbox.pending.value)
    }

    @Test
    fun `a shared subject is prepended once`() {
        val inbox = ShareInbox()
        inbox.offer(subject = "Why Arabic search is hard", text = "The article body")
        val text = inbox.consume()?.composerText ?: ""
        assertTrue(text.startsWith("Why Arabic search is hard"))
        assertTrue(text.contains("The article body"))
        assertEquals(1, Regex("Why Arabic search is hard").findAll(text).count())
    }

    @Test
    fun `a subject already inside the text is not repeated`() {
        val shared = SharedText(
            subject = "عنوان المقال",
            text = "عنوان المقال: التفاصيل الكاملة",
        )
        assertEquals(shared.text, shared.composerText)
    }

    @Test
    fun `blank text is refused, so nothing arrives as an empty composer`() {
        val inbox = ShareInbox()
        inbox.offer(subject = "x", text = "   ")
        assertNull(inbox.pending.value)
    }

    @Test
    fun `clear drops a pending share`() {
        val inbox = ShareInbox()
        inbox.offer(subject = null, text = "hello")
        inbox.clear()
        assertNull(inbox.consume())
    }
}
