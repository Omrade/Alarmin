package com.omrade.alarmin.expressive

import com.omrade.alarmin.R

import android.content.Context
import android.text.format.DateUtils

/** Both presentations use the actual saved occurrence, including forced and snoozed times. */
internal fun alarmCountdown(context: Context, next: Long, now: Long, compact: Boolean): String? {
    if (next <= now) return null
    // As in the original alarm message, count complete units of elapsed time, not local dates.
    val minutes = (next - now) / DateUtils.MINUTE_IN_MILLIS
    if (minutes == 0L) return context.getString(
        if (compact) R.string.ex_countdown_under_minute else R.string.ex_alarm_under_minute
    )
    val duration = buildList<String> {
        fun unit(value: Long, short: Int, full: Int) {
            if (value == 0L) return
            add(if (compact) context.getString(short, value)
                else context.resources.getQuantityString(full, value.toInt(), value))
        }
        unit(minutes / 1440, R.string.ex_countdown_days, R.plurals.ex_alarm_days)
        unit(minutes / 60 % 24, R.string.ex_countdown_hours, R.plurals.ex_alarm_hours)
        unit(minutes % 60, R.string.ex_countdown_minutes, R.plurals.ex_alarm_minutes)
    }.joinToString(" ")
    return context.getString(if (compact) R.string.ex_countdown_in else R.string.ex_alarm_in, duration)
}
