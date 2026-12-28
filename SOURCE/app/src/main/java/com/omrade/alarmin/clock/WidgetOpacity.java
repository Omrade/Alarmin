package com.omrade.alarmin.clock;

import android.appwidget.AppWidgetManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import com.omrade.alarmin.alarms.AlarmWidgetProvider;

/** A widget ID is unique within the user. Keep presentation out of the alarm database. */
public final class WidgetOpacity {
    private WidgetOpacity() {}

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences("widget_backgrounds", Context.MODE_PRIVATE);
    }

    private static String key(int id) { return Integer.toString(id); }
    private static int clamp(int value) { return Math.min(100, Math.max(0, value)); }
    public static int alpha(int opacity) { return clamp(opacity) * 255 / 100; }

    public static int read(Context context, int id, int fallback) {
        return clamp(prefs(context).getInt(key(id), fallback));
    }

    public static boolean set(Context context, int id, int opacity) {
        if (id <= 0 || opacity < 0 || opacity > 100) return false;
        try {
            var manager = AppWidgetManager.getInstance(context);
            var info = manager.getAppWidgetInfo(id);
            if (info == null) return false;
            if (new ComponentName(context, ClockWidgetProvider.class).equals(info.provider)) {
                if (!ClockWidgetProvider.publish(context, manager, id, opacity)) return false;
            } else if (new ComponentName(context, AlarmWidgetProvider.class).equals(info.provider)) {
                manager.updateAppWidget(id, AlarmWidgetProvider.forHost(context, id, opacity));
            } else return false;
            // Do not advance the slider's saved value if preparing or sending RemoteViews failed.
            prefs(context).edit().putInt(key(id), opacity).apply();
            return true;
        } catch (RuntimeException unavailable) {
            Log.w("AlarminClocks", "Widget opacity update failed", unavailable);
            return false;
        }
    }

    public static void deleted(Context context, int[] ids) {
        var edit = prefs(context).edit();
        for (int id : ids) edit.remove(key(id));
        edit.apply();
    }

    public static void restored(Context context, int[] before, int[] after) {
        var store = prefs(context);
        var edit = store.edit();
        for (int id : before) edit.remove(key(id));
        for (int i = 0; i < Math.min(before.length, after.length); i++) {
            if (store.contains(key(before[i]))) edit.putInt(key(after[i]), store.getInt(key(before[i]), 100));
            else edit.remove(key(after[i]));
        }
        edit.apply();
    }
}
