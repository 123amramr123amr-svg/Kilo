package com.personalaiagent.platform

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.personalaiagent.MainActivity
import com.personalaiagent.R
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * "Your answer is ready" — the notification a background run owes the user.
 *
 * Two rules, both deliberate:
 *  * it is **silent when the app is on screen**; a banner for something already
 *    visible is noise;
 *  * it never contains the answer or the prompt. `VISIBILITY_SECRET` keeps even
 *    the generic line off the lock screen, which matters for a chat whose whole
 *    premise is that it stays on this phone.
 */
interface RunNotifier {
    fun answerReady()
    fun runFailed()
    fun scheduledFinished(succeeded: Boolean, scheduleTitle: String)
}

/**
 * The Android implementation. The interface exists so the run pipeline (which
 * decides *when* to notify) is testable without a Context or a NotificationManager.
 */
@Singleton
class AndroidRunNotifier @Inject constructor(
    @ApplicationContext private val context: Context,
) : RunNotifier {

    override fun answerReady() = post(
        id = ANSWER_ID,
        text = context.getString(R.string.run_done_body),
    )

    override fun runFailed() = post(
        id = FAILED_ID,
        text = context.getString(R.string.run_failed_body),
    )

    /** A scheduled task finished while the app was closed. */
    override fun scheduledFinished(succeeded: Boolean, scheduleTitle: String) = post(
        id = SCHEDULE_ID,
        text = if (succeeded) {
            context.getString(R.string.schedule_done_body, scheduleTitle)
        } else {
            context.getString(R.string.schedule_failed_body, scheduleTitle)
        },
    )

    private fun post(id: Int, text: String) {
        if (AppVisibility.isForeground) return
        val manager = NotificationManagerCompat.from(context)
        // Android 13+: without the runtime permission this would be dropped anyway;
        // asking here, from a background thread, would be wrong.
        if (!manager.areNotificationsEnabled()) return
        ensureChannel()
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_agent)
            .setContentTitle(context.getString(R.string.run_done_title))
            .setContentText(text)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setVisibility(NotificationCompat.VISIBILITY_SECRET)
            .setContentIntent(openApp())
            .build()
        runCatching { manager.notify(id, notification) }
    }

    private fun openApp(): PendingIntent {
        val intent = Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        return PendingIntent.getActivity(
            context,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                context.getString(R.string.run_channel),
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply { setShowBadge(true) },
        )
    }

    private companion object {
        const val CHANNEL_ID = "run_results"
        const val ANSWER_ID = 42
        const val FAILED_ID = 43
        const val SCHEDULE_ID = 44
    }
}
