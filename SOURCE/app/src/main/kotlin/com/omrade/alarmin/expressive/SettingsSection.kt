package com.omrade.alarmin.expressive

import android.content.Context
import android.os.Bundle
import androidx.annotation.ArrayRes
import androidx.annotation.DrawableRes
import androidx.annotation.IdRes
import androidx.annotation.StringRes
import com.omrade.alarmin.R
import com.omrade.alarmin.UiSettings

/** One ordered index for Classic and Expressive. The two screens supply their own controls. */
internal enum class SettingsSection(
    @IdRes val id: Int,
    @StringRes val title: Int,
    @StringRes val detail: Int,
    @DrawableRes val icon: Int,
) {
    Appearance(R.id.classic_appearance, R.string.cs_appearance, R.string.cs_appearance_detail, R.drawable.ex_symbol_dark),
    Navigation(R.id.navigation_settings, R.string.nav_category, R.string.nav_summary, R.drawable.ex_nav_tasks),
    Alarms(R.id.classic_alarms, R.string.alarms, R.string.cs_alarms_detail, R.drawable.ex_symbol_alarm),
    Stop(R.id.classic_stop, R.string.cs_stop, R.string.cs_stop_detail, R.drawable.ex_symbol_repeat),
    Notifications(R.id.classic_notifications, R.string.cs_notifications, R.string.cs_notifications_detail, R.drawable.ex_symbol_info),
    Events(R.id.classic_events, R.string.cs_events, R.string.cs_events_detail, R.drawable.ex_symbol_event),
    Stopwatch(R.id.stopwatch_settings, R.string.a4_stopwatch, R.string.stopwatch_settings_detail, R.drawable.ex_nav_stopwatch),
    Widgets(R.id.classic_widgets, R.string.cs_widgets, R.string.cs_widgets_detail, R.drawable.ex_symbol_widgets),
    Voice(R.id.classic_voice, R.string.settings_voice_features, R.string.settings_voice_detail, R.drawable.ex_symbol_sound),
    Data(R.id.classic_data, R.string.cs_data, R.string.cs_data_detail, R.drawable.ex_symbol_backup);

    // Keep a saved engine editable even if it is no longer installed.
    fun available(values: Bundle, engines: Map<String, String>): Boolean =
        this != Voice || engines.isNotEmpty() || !values.getString("voice_tts_engine").isNullOrBlank()
}

/** The choice order is the persisted value order. Both styles can be set before changing method. */
internal enum class TimePickerOption(@IdRes val id: Int, @StringRes val title: Int, @ArrayRes val choices: Int) {
    Method(R.id.classic_time_picker, R.string.time_picker_method, R.array.time_picker_methods),
    DialStyle(R.id.classic_dial_style, R.string.time_picker_dial_style, R.array.time_picker_dial_styles),
    WheelStyle(R.id.classic_wheel_style, R.string.time_picker_wheel_style, R.array.time_picker_wheel_styles);

    fun read(context: Context): Int = when (this) {
        Method -> if (UiSettings.isWheelTime(context)) 1 else 0
        DialStyle -> UiSettings.dialStyle(context)
        WheelStyle -> UiSettings.wheelStyle(context)
    }

    fun save(context: Context, index: Int) = when (this) {
        Method -> UiSettings.setWheelTime(context, index == 1)
        DialStyle -> UiSettings.setDialStyle(context, index)
        WheelStyle -> UiSettings.setWheelStyle(context, index)
    }
}
