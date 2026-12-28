package com.omrade.alarmin.expressive

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.speech.tts.TextToSpeech
import android.content.SharedPreferences
import com.omrade.alarmin.database.DatabaseProvider.CONTENT_URI_SETTINGS as SETTINGS_URI
import android.os.Bundle
import com.omrade.alarmin.PlatformAlarm
import com.omrade.alarmin.UiSettings
import com.omrade.alarmin.alarms.AlarmWidgetProvider
import com.omrade.alarmin.birthdays.BirthdayReceiver
import com.omrade.alarmin.database.DatabaseSnapshots
import com.omrade.alarmin.settings.SettingsValues
import java.io.File
import kotlinx.coroutines.sync.Mutex

// A recreated screen must read after any accepted edit, including the first DB row insert.
internal val settingsMutex = Mutex()

internal const val TASKS_VISIBLE = "tasksVisible"
internal const val EVENTS_VISIBLE = "eventsVisible"
internal const val NEAREST_VISIBLE = "nearestVisible"

private val NUMERIC_SETTINGS = linkedMapOf(
    "theme_id" to 0, "show_tabs_menu" to 1, "show_tabs_panel" to 1, "ignore_screen_rotation" to 0,
    "use_device_sound_profiles" to 0, "alarm_icon_in_statusbar" to 1, "alarm_notify_in_statusbar" to 0,
    "alarm_shake_to_stop" to 1, "alarm_flip_to_stop" to 1, "alarm_long_click_to_stop" to 1,
    "widget_transp_percent" to 50, "birthdays_notify_enabled" to 1, "birthdays_notify_time_minutes" to 660,
    "birthdays_notify_sound_flag" to 1, "birthdays_notify_vibrate_flag" to 1,
    "birthdays_notify_before_days" to 0, "birthdays_notify_before_days_everyday" to 1, "log_enabled" to 0,
)
private val TEXT_SETTINGS = listOf("voice_tts_engine", "log_folder", "log_filename")

internal fun readSettings(context: Context): Bundle {
    val projection = (NUMERIC_SETTINGS.keys + TEXT_SETTINGS).toTypedArray()
    return Bundle().also { result ->
        context.contentResolver.query(SETTINGS_URI, projection, "_id=1", null, null)?.use { cursor ->
            // Fresh databases have no row yet. The provider creates _id=1 on the first update.
            if (!cursor.moveToFirst()) {
                NUMERIC_SETTINGS.forEach { (key, fallback) -> result.putInt(key, fallback) }
                TEXT_SETTINGS.forEach { result.putString(it, "") }
                return@use
            }
            NUMERIC_SETTINGS.forEach { (key, fallback) ->
                val index = cursor.getColumnIndexOrThrow(key)
                result.putInt(key, if (cursor.isNull(index)) fallback else cursor.getInt(index))
            }
            TEXT_SETTINGS.forEach { key -> result.putString(key, cursor.getString(cursor.getColumnIndexOrThrow(key)).orEmpty()) }
        } ?: error("Settings provider returned no cursor")
        NotificationOptions.read(context, result)
        result.putInt(TASKS_VISIBLE, if (UiSettings.tasks(context)) 1 else 0)
        result.putInt(EVENTS_VISIBLE, if (UiSettings.events(context)) 1 else 0)
        result.putInt(NEAREST_VISIBLE, if (UiSettings.nearest(context)) 1 else 0)
        val density = DatabaseSnapshots.notificationPreferences(context)
            .getInt(InterfaceDensity.KEY, InterfaceDensity.STANDARD.code)
        result.putInt(InterfaceDensity.KEY, InterfaceDensity.from(density).code)
        val appearance = context.getSharedPreferences(APPEARANCE_PREFS, Context.MODE_PRIVATE)
        result.putString(APPEARANCE_MODE, appearance.getString(APPEARANCE_MODE, "system"))
        result.putInt(WALLPAPER_COLORS, if (appearance.getBoolean(WALLPAPER_COLORS, true)) 1 else 0)
    }
}

// commit() can fail after updating the in-memory map. Restore just this preference
// so the active theme and notification readers cannot retain a rejected change.
internal fun SharedPreferences.commitSetting(key: String, value: Any?) {
    fun editValue(item: Any?): SharedPreferences.Editor = edit().apply {
        when (item) {
            null -> remove(key)
            is Boolean -> putBoolean(key, item)
            is Int -> putInt(key, item)
            is String -> putString(key, item)
            else -> error("Invalid preference value")
        }
    }
    val previous = all[key]
    if (previous == value) return
    if (!editValue(value).commit()) {
        editValue(previous).apply()
        error("Could not save setting")
    }
}

internal fun installedVoices(context: Context): Map<String, String> = runCatching {
    val manager = context.packageManager
    manager.queryIntentServices(Intent(TextToSpeech.Engine.INTENT_ACTION_TTS_SERVICE), 0)
        .mapNotNull { entry ->
            val service = entry.serviceInfo ?: return@mapNotNull null
            val pkg = service.packageName
            if (service.exported && validTextSetting("voice_tts_engine", pkg)) {
                pkg to entry.loadLabel(manager).toString()
            } else null
        }
        .distinctBy { it.first }.sortedBy { it.second }.toMap()
}.getOrDefault(emptyMap())

internal fun validTextSetting(key: String, value: String): Boolean {
    if (value.any { it.isISOControl() }) return false
    return when (key) {
        "voice_tts_engine" -> value.isBlank() || value.matches(Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+"))
        "log_filename" -> value.isBlank() || com.omrade.alarmin.UserLog.safeFilename(value)
        "log_folder" -> value.isBlank() || value.startsWith('/')
        else -> false
    }
}

// Input comes only from completed editor actions. Return a new snapshot after
// the authoritative store has accepted the change, never an editable draft.
internal fun storeSetting(context: Context, before: Bundle, key: String, value: Any): Bundle {
    val result = Bundle(before)
    when (value) {
        is Int -> {
            require(when (key) {
                InterfaceDensity.KEY -> InterfaceDensity.from(value).code == value
                NotificationOptions.LEAD -> value in 0..NotificationOptions.MAX_MINUTES
                NotificationOptions.AFTER -> value in -1..NotificationOptions.MAX_MINUTES
                "birthdays_notify_time_minutes" -> value in 0..1439
                "birthdays_notify_before_days" -> value in 0..7
                "widget_transp_percent" -> value in 0..100 && value % 10 == 0
                else -> value == 0 || value == 1
            })
            if (value == before.getInt(key)) return before
            result.putInt(key, value)
        }
        is String -> {
            require(if (key == APPEARANCE_MODE) value in listOf("light", "dark", "system") else validTextSetting(key, value))
            if (value == before.getString(key)) return before
            result.putString(key, value)
        }
        else -> error("Invalid setting type")
    }
    if (key == APPEARANCE_MODE || key == WALLPAPER_COLORS) {
        context.getSharedPreferences(APPEARANCE_PREFS, Context.MODE_PRIVATE).commitSetting(
            key, if (key == APPEARANCE_MODE) result.getString(key) else result.getInt(key) != 0,
        )
        if (key == APPEARANCE_MODE) com.omrade.alarmin.clock.ClockWidgetProvider.refresh(context)
        return result
    }

    // View preferences must never create a SQLite row or trigger alarm registration.
    when (key) {
        TASKS_VISIBLE -> {
            UiSettings.setTasks(context, result.getInt(key) != 0)
            result.putInt(key, if (UiSettings.tasks(context)) 1 else 0)
            return result
        }
        EVENTS_VISIBLE -> {
            UiSettings.setEvents(context, result.getInt(key) != 0)
            result.putInt(key, if (UiSettings.events(context)) 1 else 0)
            return result
        }
        NEAREST_VISIBLE -> {
            UiSettings.setNearest(context, result.getInt(key) != 0)
            return result
        }
    }

    // Store these only in the working copy's preferences. Creating the SQLite settings
    // row for a fresh database is the responsibility of the snapshot exporter.
    when (key) {
        InterfaceDensity.KEY, NotificationOptions.LEAD, NotificationOptions.AFTER -> {
            DatabaseSnapshots.notificationPreferences(context).commitSetting(key, result.getInt(key))
            return result
        }
        NotificationOptions.AUTO_NEW, NotificationOptions.AUTO_EDIT -> {
            DatabaseSnapshots.notificationPreferences(context).commitSetting(key, result.getInt(key) != 0)
            return result
        }
    }

    val notification = NotificationOptions.contains(key)
    val values = ContentValues()
    // The provider inserts row 1 with SettingsTable defaults when necessary.
    // A snapshot taken before that insert must not overwrite unrelated changes.
    when (key) {
        in NUMERIC_SETTINGS -> values.put(key, result.getInt(key))
        in TEXT_SETTINGS -> {
            val text = result.getString(key).orEmpty()
            if (key == "log_folder" && text.isNotEmpty()) {
                val folder = File(text).canonicalFile
                require(folder.isDirectory && folder.canWrite())
            }
            if (text.isEmpty()) values.putNull(key) else values.put(key, text)
        }
        else -> require(notification)
    }
    if (key.startsWith("log_") && result.getInt("log_enabled") != 0) {
        // The legacy logger will silently disable itself without a writable directory.
        if (result.getString("log_folder").isNullOrBlank()) {
            val folder = context.filesDir.path
            result.putString("log_folder", folder)
            values.put("log_folder", folder)
        }
        val file = requireNotNull(logDestination(result))
        require(if (file.exists()) file.isFile && file.canWrite() else file.parentFile?.canWrite() == true)
    }
    if (values.size() != 0) {
        SettingsValues.invalid()
        check(context.contentResolver.update(SETTINGS_URI, values, "_id=1", null) == 1)
    }
    if (notification) {
        DatabaseSnapshots.notificationPreferences(context).commitSetting(key, result.getInt(key) != 0)
    }
    return result
}

// The provider already refreshes SettingsValues and the Activity's navigation
// observer. A global SETTINGS_CHANGED would reschedule every alarm and task.
internal fun applySetting(context: Context, key: String) {
    when (key) {
        NotificationOptions.MESSAGE, NotificationOptions.SKIP,
        NotificationOptions.LEAD, NotificationOptions.AFTER -> PlatformAlarm.refreshUpcoming(context)
        NotificationOptions.WAKE -> DatabaseSnapshots.syncWakePreference(context)
        NotificationOptions.WEAR -> PlatformAlarm.refreshWear(context)
        "widget_transp_percent" -> AlarmWidgetProvider.updateAllWidgets(context)
        "birthdays_notify_enabled", "birthdays_notify_time_minutes", "birthdays_notify_before_days",
        "birthdays_notify_before_days_everyday", "birthdays_notify_sound_flag",
        "birthdays_notify_vibrate_flag" -> BirthdayReceiver.updateAll(context)
    }
}
