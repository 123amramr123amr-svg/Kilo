package com.personalaiagent.ui.util

import android.content.Context
import android.text.format.DateUtils
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * Human day labels for the chat: "اليوم", "أمس", then a short date.
 *
 * [DateUtils] is asked first because it already knows the user's locale and the
 * 12/24-hour setting; the fallback date is formatted with the language the app is
 * running in, not the phone's.
 */
object TimeText {

    /** "اليوم" / "أمس" / "12 مارس" — a label for a day divider. */
    fun dayLabel(context: Context, millis: Long, locale: Locale): String {
        val flags = DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH
        val relative = DateUtils.getRelativeTimeSpanString(
            millis,
            System.currentTimeMillis(),
            DateUtils.DAY_IN_MILLIS,
            flags,
        ).toString()
        // DateUtils answers "اليوم"/"أمس" or a date; keep whichever it produced.
        return if (relative.isBlank()) formatDate(millis, locale) else relative
    }

    /** "14:05" or "2:05 م" depending on the phone's 12/24-hour setting. */
    fun time(context: Context, millis: Long): String =
        DateUtils.formatDateTime(
            context,
            millis,
            DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_ABBREV_TIME,
        )

    fun formatDate(millis: Long, locale: Locale): String =
        SimpleDateFormat("d MMM", locale).format(Date(millis))

    /** True when the two stamps fall on different calendar days. */
    fun differentDays(first: Long, second: Long): Boolean {
        val a = Calendar.getInstance().apply { timeInMillis = first }
        val b = Calendar.getInstance().apply { timeInMillis = second }
        return a.get(Calendar.YEAR) != b.get(Calendar.YEAR) ||
            a.get(Calendar.DAY_OF_YEAR) != b.get(Calendar.DAY_OF_YEAR)
    }
}
