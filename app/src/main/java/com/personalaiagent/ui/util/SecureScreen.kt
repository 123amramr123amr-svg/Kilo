package com.personalaiagent.ui.util

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.view.WindowManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalView

/**
 * Marks the current window as secure while this screen is on top.
 *
 * Used on the screens where an API key can appear in the clear (the key field
 * with its "show" toggle, and the keys list). Without it:
 *  * the key is captured in the recents-app thumbnail,
 *  * and any screen recorder — including a background one — sees it.
 *
 * The flag is cleared on dispose, so the chat stays screenshot-friendly.
 */
@Composable
fun SecureScreen() {
    val view = LocalView.current
    val activity = view.context.findActivity() ?: return
    DisposableEffect(activity) {
        activity.window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        onDispose { activity.window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
