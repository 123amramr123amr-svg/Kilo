package com.personalaiagent.platform

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import com.personalaiagent.BuildConfig
import com.personalaiagent.core.AppInfo
import java.util.Locale

/**
 * Opens the user's own mail app on a pre-filled message to the developer.
 *
 * `ACTION_SENDTO` with a `mailto:` URI is the only form that *guarantees* the
 * chooser shows mail apps instead of every app that accepts a text share. It is
 * resolved first, because on Android 11+ an unresolvable intent would otherwise
 * throw `ActivityNotFoundException` in the user's face.
 */
object SupportMail {

    fun intent(context: Context): Intent? {
        val uri = Uri.parse("mailto:${AppInfo.SUPPORT_EMAIL}")
        val mail = Intent(Intent.ACTION_SENDTO, uri).apply {
            putExtra(Intent.EXTRA_SUBJECT, AppInfo.mailSubject(BuildConfig.VERSION_NAME))
            putExtra(
                Intent.EXTRA_TEXT,
                AppInfo.mailBody(
                    versionName = BuildConfig.VERSION_NAME,
                    versionCode = BuildConfig.VERSION_CODE,
                    androidRelease = Build.VERSION.RELEASE.orEmpty(),
                    deviceModel = "${Build.MANUFACTURER} ${Build.MODEL}".trim(),
                    language = Locale.getDefault().toLanguageTag(),
                ),
            )
        }
        val handler = context.packageManager
            .resolveActivity(mail, android.content.pm.PackageManager.MATCH_DEFAULT_ONLY)
        return if (handler == null) null else mail
    }

    /** True when tapping "contact us" can actually open something. */
    fun isAvailable(context: Context): Boolean = intent(context) != null
}
