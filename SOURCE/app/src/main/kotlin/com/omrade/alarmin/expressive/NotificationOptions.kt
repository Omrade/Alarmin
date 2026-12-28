package com.omrade.alarmin.expressive

import android.content.Context
import android.os.Bundle
import com.omrade.alarmin.database.DatabaseSnapshots

internal object NotificationOptions {
    const val MESSAGE = "alarm_time_message"
    const val COUNTDOWN = "alarm_card_countdown"
    const val SWIPE = "alarm_swipe_to_stop"
    const val WEAR = com.omrade.alarmin.PlatformAlarm.WEAR
    const val SKIP = "alarm_skip_upcoming"
    const val WAKE = "alarm_wake_screen"
    const val AUTO_NEW = "alarm_auto_new"
    const val AUTO_EDIT = "alarm_auto_edit"
    const val LEAD = "alarm_notice_lead"
    const val AFTER = "alarm_notice_after"
    const val MAX_MINUTES = 999 * 60 + 59
    private val keys = listOf(MESSAGE, COUNTDOWN, SWIPE, SKIP, WAKE, WEAR)

    fun showMessage(context: Context) =
        DatabaseSnapshots.notificationPreferences(context).getBoolean(MESSAGE, false)

    fun showCountdown(context: Context) =
        DatabaseSnapshots.notificationPreferences(context).getBoolean(COUNTDOWN, false)

    fun read(context: Context, target: Bundle) {
        val prefs = DatabaseSnapshots.notificationPreferences(context)
        for (key in keys) target.putInt(key, if (prefs.getBoolean(key, key == WAKE)) 1 else 0)
        target.putInt(AUTO_NEW, if (prefs.getBoolean(AUTO_NEW, false)) 1 else 0)
        target.putInt(AUTO_EDIT, if (prefs.getBoolean(AUTO_EDIT, false)) 1 else 0)
        target.putInt(LEAD, prefs.getInt(LEAD, 0).takeIf { it in 0..MAX_MINUTES } ?: 0)
        target.putInt(AFTER, prefs.getInt(AFTER, -1).takeIf { it in -1..MAX_MINUTES } ?: -1)
    }

    fun contains(key: String) = key in keys
}
