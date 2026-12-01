package com.personalaiagent.core

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The credit and the support address are user-visible promises: the address has
 * to be the real one, and the pre-filled mail must never carry anything private.
 */
class AppInfoTest {

    @Test
    fun `the credit carries both names`() {
        assertTrue(AppInfo.BUILT_BY.contains(AppInfo.AUTHOR_AR))
        assertTrue(AppInfo.BUILT_BY.contains(AppInfo.AUTHOR_EN))
        assertTrue(AppInfo.BUILT_BY.startsWith("تم بناؤه"))
    }

    @Test
    fun `the support address is the owner's inbox`() {
        assertTrue(AppInfo.SUPPORT_EMAIL == "amrahmedssupprt@gmail.com")
        assertTrue(AppInfo.SUPPORT_EMAIL.contains('@'))
        assertFalse(AppInfo.SUPPORT_EMAIL.any { it.isWhitespace() })
    }

    @Test
    fun `the address check ignores case and padding but not impostors`() {
        assertTrue(AppInfo.isSupportAddress("  AMRAHMEDSSUPPRT@gmail.com "))
        assertFalse(AppInfo.isSupportAddress("amrahmedssupprt@gmail.com.evil.test"))
        assertFalse(AppInfo.isSupportAddress("someone@else.test"))
    }

    @Test
    fun `the pre-filled mail says what phone it came from and asks for no secrets`() {
        val body = AppInfo.mailBody(
            versionName = "1.0.0",
            versionCode = 1,
            androidRelease = "15",
            deviceModel = "Google Pixel 8",
            language = "ar-EG",
        )
        assertTrue(body.contains("1.0.0"))
        assertTrue(body.contains("Android: 15"))
        assertTrue(body.contains("Google Pixel 8"))
        assertTrue(body.contains("ar-EG"))
        // It must be impossible for the template itself to ship a credential.
        assertFalse(body.contains("sk-"))
        assertFalse(body.lowercase().contains("authorization"))
    }

    @Test
    fun `the subject names the app and the version`() {
        val subject = AppInfo.mailSubject("1.0.0")
        assertTrue(subject.contains("Kilo"))
        assertTrue(subject.contains("1.0.0"))
    }
}
