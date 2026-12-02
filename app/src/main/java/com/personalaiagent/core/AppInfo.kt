package com.personalaiagent.core

/**
 * Who built this app and how to reach them.
 *
 * Kept in one place so the credit, the support address and the mail template can
 * never drift apart between screens or languages.
 */
object AppInfo {

    /** Both scripts on purpose: the app is Arabic-first but shared in English too. */
    const val AUTHOR_AR = "عمرو أحمد"
    const val AUTHOR_EN = "Amr Ahmed"

    /** Shown on the About card and on the last onboarding page. */
    const val BUILT_BY = "تم بناؤه من قبل عمرو أحمد · Amr Ahmed"

    /** Support inbox. No tracking, no third-party form: a plain e-mail. */
    const val SUPPORT_EMAIL = "amrahmedssupprt@gmail.com"

    /**
     * A report the user can send without typing anything: version, device and
     * language only. No key, no conversation, no file is ever attached.
     */
    fun mailSubject(versionName: String): String = "Kilo · feedback (v$versionName)"

    fun mailBody(
        versionName: String,
        versionCode: Int,
        androidRelease: String,
        deviceModel: String,
        language: String,
    ): String = buildString {
        appendLine("مرحبًا عمرو،")
        appendLine()
        appendLine("(اكتب رسالتك أو المشكلة هنا)")
        appendLine()
        appendLine("---- لا تُرسل مفاتيح API في هذه الرسالة ----")
        append("App: ")
        appendLine("v$versionName ($versionCode)")
        append("Android: ")
        appendLine(androidRelease)
        append("Device: ")
        appendLine(deviceModel)
        append("Language: ")
        append(language)
    }

    /** True when a string looks like a support address we are willing to open. */
    fun isSupportAddress(value: String): Boolean = value.trim().equals(SUPPORT_EMAIL, ignoreCase = true)
}
