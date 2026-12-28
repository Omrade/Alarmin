package com.omrade.alarmin.expressive

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.Toast
import com.omrade.alarmin.R
import com.omrade.alarmin.clock.ClockWidgetProvider

/** The launcher may remove a widget while the user is choosing which clock to edit. */
internal class ClockWidgetChoice private constructor(private val id: Int, val label: String) {
    fun edit(context: Context) {
        if (!ClockWidgetProvider.owns(context, id)) {
            Toast.makeText(context, R.string.clock_widget_removed, Toast.LENGTH_SHORT).show()
            return
        }
        context.startActivity(Intent(context, ClockWidgetActivity::class.java)
            .setAction(AppWidgetManager.ACTION_APPWIDGET_CONFIGURE)
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id))
    }

    companion object {
        @JvmStatic
        fun active(context: Context): List<ClockWidgetChoice> {
            val manager = AppWidgetManager.getInstance(context) ?: return emptyList()
            val provider = ComponentName(context, ClockWidgetProvider::class.java)
            val styles = context.resources.getStringArray(R.array.clock_widget_faces)
            return manager.getAppWidgetIds(provider).sorted().map { id ->
                val style = ClockWidgetProvider.style(context, id)
                val label = if (style in styles.indices) {
                    val seconds = ClockWidgetProvider.seconds(context, id, style)
                    if (style >= ClockWidgetProvider.TIMER) "ID $id · ${styles[style]}"
                    else context.getString(R.string.clock_widget_instance, id, styles[style],
                        context.getString(if (seconds) R.string.clock_widget_seconds_on
                                          else R.string.clock_widget_seconds_off))
                } else context.getString(R.string.clock_widget_unset, id)
                ClockWidgetChoice(id, label)
            }
        }
    }
}
