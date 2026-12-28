package com.omrade.alarmin.clock;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.os.Bundle;
import android.util.Log;
import android.widget.RemoteViews;

import com.omrade.alarmin.R;
import com.omrade.alarmin.RouterActivity;
import com.omrade.alarmin.alarms.WidgetDials;
import com.omrade.alarmin.alarms.WidgetDigits;

import static android.appwidget.AppWidgetManager.*;

/** The launcher owns the clock ticks. No service, alarm or per-minute bitmap IPC. */
public final class ClockWidgetProvider extends AppWidgetProvider {
    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences("clock_widgets", Context.MODE_PRIVATE);
    }

    public static boolean owns(Context context, int id) {
        if (id <= 0) return false;
        var info = AppWidgetManager.getInstance(context).getAppWidgetInfo(id);
        return info != null && new ComponentName(context, ClockWidgetProvider.class).equals(info.provider);
    }

    public static int style(Context context, int id) {
        return prefs(context).getInt(Integer.toString(id), -1);
    }

    public static RemoteViews render(Context context, int style, int widthDp, int heightDp) {
        RemoteViews view = preview(context, style, widthDp, heightDp);
        var open = PendingIntent.getActivity(context, 0x434c4b, RouterActivity.intent(context, 0)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        view.setOnClickPendingIntent(R.id.clock_widget_root, open);
        return view;
    }

    public static RemoteViews preview(Context context, int style, int widthDp, int heightDp) {
        return switch (style) {
            case 0, 1, 4 -> WidgetDials.create(context, style, widthDp, heightDp);
            case 2, 3 -> WidgetDigits.create(context, style, widthDp, heightDp);
            default -> throw new IllegalArgumentException("Invalid clock face");
        };
    }

    public static boolean configure(Context context, int id, int style) {
        if (style < 0 || style > 4 || !owns(context, id)) return false;
        var manager = AppWidgetManager.getInstance(context);
        if (!update(context, manager, id, style, manager.getAppWidgetOptions(id))) return false;
        return prefs(context).edit().putInt(Integer.toString(id), style).commit();
    }

    private static int size(Bundle options, String key) {
        int value = options.getInt(key, 0);
        return value <= 0 ? 145 : Math.min(value, 650);
    }

    private static boolean update(Context context, AppWidgetManager manager, int id, int face, Bundle options) {
        try {
            // The launcher gives extrema for the two device orientations.
            boolean wide = context.getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;
            int width = size(options, wide ? OPTION_APPWIDGET_MAX_WIDTH : OPTION_APPWIDGET_MIN_WIDTH);
            int height = size(options, wide ? OPTION_APPWIDGET_MIN_HEIGHT : OPTION_APPWIDGET_MAX_HEIGHT);
            var view = render(context, face, width, height);
            manager.updateAppWidget(id, view);
            return true;
        } catch (RuntimeException error) {
            Log.w("AlarminClocks", "Clock update failed", error);
            return false;
        }
    }

    @Override public void onUpdate(Context context, AppWidgetManager manager, int[] ids) {
        for (int id : ids) {
            int face = style(context, id);
            if (face >= 0) update(context, manager, id, face, manager.getAppWidgetOptions(id));
        }
    }

    @Override public void onAppWidgetOptionsChanged(Context context, AppWidgetManager manager, int id, Bundle options) {
        int face = style(context, id);
        if (face >= 0) update(context, manager, id, face, options);
    }

    @Override public void onDeleted(Context context, int[] ids) {
        var edit = prefs(context).edit();
        for (int id : ids) edit.remove(Integer.toString(id));
        edit.apply();
    }

    @Override public void onRestored(Context context, int[] before, int[] after) {
        var edit = prefs(context).edit();
        for (int id : before) edit.remove(Integer.toString(id));
        for (int i = 0; i < Math.min(before.length, after.length); i++)
            edit.putInt(Integer.toString(after[i]), Math.max(0, style(context, before[i])));
        edit.apply();
    }

    public static void refresh(Context context) {
        var manager = AppWidgetManager.getInstance(context);
        if (manager == null) return;
        int[] ids = manager.getAppWidgetIds(new ComponentName(context, ClockWidgetProvider.class));
        if (ids.length != 0) new ClockWidgetProvider().onUpdate(context, manager, ids);
    }

    @Override public void onReceive(Context context, Intent intent) {
        String action = intent.getAction();
        if (action == null) return;
        switch (action) {
            case Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED, Intent.ACTION_LOCALE_CHANGED,
                    Intent.ACTION_TIMEZONE_CHANGED, Intent.ACTION_TIME_CHANGED, Intent.ACTION_DATE_CHANGED -> {
                refresh(context);
            }
            default -> super.onReceive(context, intent);
        }
    }
}
