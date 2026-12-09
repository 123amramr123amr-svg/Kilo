package com.personalaiagent.domain.repository

import com.personalaiagent.core.Outcome

/** A launchable app on the phone, as seen by the agent. */
data class AppInfo(val label: String, val packageName: String)

/**
 * Deliberately narrow device automation: the agent may *open* apps and URLs and
 * start a web search, but it never taps inside another app's UI.
 */
interface DeviceControl {
    /** Apps with a launcher entry. Empty when the platform refuses the query. */
    suspend fun launchableApps(limit: Int = 60): List<AppInfo>

    /** Opens the best match for [query] (label or package) or returns the candidates. */
    suspend fun openApp(query: String): Outcome<String>

    suspend fun openUrl(url: String): Outcome<String>

    suspend fun webSearch(query: String): Outcome<String>

    suspend fun shareText(text: String): Outcome<String>

    /**
     * Hands an APK to the system installer.
     *
     * The app never installs silently: it writes the file to its own cache, grants
     * a one-shot read URI and opens the platform installer, so the person still
     * sees the package name and permissions and presses install. `REQUEST_INSTALL_PACKAGES`
     * only allows that screen to appear.
     */
    suspend fun installApk(bytes: ByteArray, fileName: String): Outcome<String>
}
