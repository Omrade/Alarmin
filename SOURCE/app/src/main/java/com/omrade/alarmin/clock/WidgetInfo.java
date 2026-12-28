package com.omrade.alarmin.clock;

import android.content.Context;
import android.content.SharedPreferences;

/** Opt-in captions live alongside the face, city and seconds of one launcher instance. */
public final class WidgetInfo {
    public final boolean date, alarm;
    public final int dateFormat, alarmFormat, style;
    public static final WidgetInfo NONE = new WidgetInfo(false, 0, false, 0, 0);

    public WidgetInfo(boolean date, int dateFormat, boolean alarm, int alarmFormat, int style) {
        this.date = date;
        this.dateFormat = dateFormat >= 0 && dateFormat < 8 ? dateFormat : 0;
        this.alarm = alarm;
        this.alarmFormat = alarmFormat >= 0 && alarmFormat < 4 ? alarmFormat : 0;
        this.style = style >= 0 && style < 5 ? style : 0;
    }

    public static boolean supported(int face) {
        return (face >= 0 && face < ClockWidgetProvider.TIMER) || face == ClockWidgetProvider.WORLD;
    }

    public static WidgetInfo read(Context context, int id) {
        var p = ClockWidgetProvider.prefs(context);
        return new WidgetInfo(p.getBoolean("date_" + id, false), p.getInt("date_format_" + id, 0),
                p.getBoolean("alarm_" + id, false), p.getInt("alarm_format_" + id, 0),
                p.getInt("caption_style_" + id, 0));
    }

    void save(SharedPreferences.Editor editor, int id) {
        editor.putBoolean("date_" + id, date).putInt("date_format_" + id, dateFormat)
                .putBoolean("alarm_" + id, alarm).putInt("alarm_format_" + id, alarmFormat)
                .putInt("caption_style_" + id, style);
    }

    static void remove(SharedPreferences.Editor editor, int id) {
        editor.remove("date_" + id).remove("date_format_" + id).remove("alarm_" + id)
                .remove("alarm_format_" + id).remove("caption_style_" + id);
    }
}
