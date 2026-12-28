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
    public static final int TIMER = 5, WATCH = 6, WORLD = 7;

    public static String city(Context context, int id) {
        return prefs(context).getString("city_" + id, "UTC");
    }

    public static String cityLabel(Context context, int id) {
        return ToolWidget.cityLabel(context, city(context, id));
    }

    static SharedPreferences prefs(Context context) {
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

    private static String secondsKey(int id) { return "seconds_" + id; }

    public static boolean seconds(Context context, int id, int face) {
        return style(context, id) == face && prefs(context).getBoolean(secondsKey(id), false);
    }

    public static RemoteViews render(Context context, int style, int widthDp, int heightDp) {
        return render(context, style, widthDp, heightDp, false);
    }

    public static RemoteViews render(Context context, int style, int widthDp, int heightDp, boolean seconds) {
        return render(context, style, widthDp, heightDp, seconds, 100, "UTC", WidgetInfo.NONE);
    }

    private static RemoteViews render(Context context, int style, int widthDp, int heightDp, boolean seconds,
                                      int opacity, String city, WidgetInfo info) {
        RemoteViews view = preview(context, style, widthDp, heightDp, seconds, opacity, city, info);
        int page = switch (style) { case TIMER -> 4; case WATCH -> 3; case WORLD -> 5; default -> 0; };
        var open = PendingIntent.getActivity(context, 0x434c4b + page, RouterActivity.intent(context, page)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        view.setOnClickPendingIntent(R.id.clock_widget_root, open);
        if (view.getLayoutId() == R.layout.widget_info) {
            view.setOnClickPendingIntent(R.id.widget_info_layout, open);
        }
        return view;
    }

    public static RemoteViews preview(Context context, int style, int widthDp, int heightDp) {
        return preview(context, style, widthDp, heightDp, false);
    }

    public static RemoteViews preview(Context context, int style, int widthDp, int heightDp, boolean seconds) {
        return preview(context, style, widthDp, heightDp, seconds, 100, "UTC");
    }

    public static RemoteViews preview(Context context, int style, int widthDp, int heightDp, boolean seconds,
                                       int opacity, String city) {
        return preview(context, style, widthDp, heightDp, seconds, opacity, city, WidgetInfo.NONE);
    }

    public static RemoteViews preview(Context context, int style, int widthDp, int heightDp, boolean seconds,
                                      int opacity, String city, WidgetInfo info) {
        if (WidgetInfo.supported(style) && (info.date || info.alarm)) {
            return WidgetCaptions.compose(context, style, widthDp, heightDp, seconds, opacity, city, info);
        }
        return face(context, style, widthDp, heightDp, seconds, opacity, city);
    }

    static RemoteViews face(Context context, int style, int widthDp, int heightDp, boolean seconds,
                            int opacity, String city) {
        return switch (style) {
            case 0, 1, 4 -> WidgetDials.create(context, style, widthDp, heightDp, seconds, opacity);
            case 2, 3 -> WidgetDigits.create(context, style, widthDp, heightDp, seconds, opacity);
            case TIMER, WATCH, WORLD -> ToolWidget.create(context, style, opacity, city);
            default -> throw new IllegalArgumentException("Invalid clock face");
        };
    }

    public static boolean configure(Context context, int id, int style) {
        return configure(context, id, style, seconds(context, id, style));
    }

    public static boolean configure(Context context, int id, int style, boolean seconds) {
        return configure(context, id, style, seconds, city(context, id));
    }

    public static boolean configure(Context context, int id, int style, boolean seconds, String city) {
        return configure(context, id, style, seconds, city, WidgetInfo.read(context, id));
    }

    public static boolean configure(Context context, int id, int style, boolean seconds, String city, WidgetInfo info) {
        if (style < 0 || style > WORLD || !owns(context, id)) return false;
        var manager = AppWidgetManager.getInstance(context);
        seconds = style < TIMER && seconds;
        if (!update(context, manager, id, style, seconds, city, manager.getAppWidgetOptions(id),
                WidgetOpacity.read(context, id, 100), info)) return false;
        var edit = prefs(context).edit().putInt(Integer.toString(id), style).putBoolean(secondsKey(id), seconds)
                .putString("city_" + id, city);
        info.save(edit, id);
        boolean saved = edit.commit();
        scheduleDayChange(context);
        return saved;
    }

    private static int size(Bundle options, String key) {
        int value = options.getInt(key, 0);
        return value <= 0 ? 145 : Math.min(value, 650);
    }

    static boolean publish(Context context, AppWidgetManager manager, int id, int opacity) {
        int face = style(context, id);
        return face >= 0 && update(context, manager, id, face, seconds(context, id, face),
                city(context, id), manager.getAppWidgetOptions(id), opacity, WidgetInfo.read(context, id));
    }

    private static boolean update(Context context, AppWidgetManager manager, int id, int face, boolean seconds,
                                  String city, Bundle options, int opacity, WidgetInfo info) {
        try {
            // The launcher gives extrema for the two device orientations.
            boolean wide = context.getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;
            int width = size(options, wide ? OPTION_APPWIDGET_MAX_WIDTH : OPTION_APPWIDGET_MIN_WIDTH);
            int height = size(options, wide ? OPTION_APPWIDGET_MIN_HEIGHT : OPTION_APPWIDGET_MAX_HEIGHT);
            var view = render(context, face, width, height, seconds, opacity, city, info);
            manager.updateAppWidget(id, view);
            return true;
        } catch (RuntimeException error) {
            Log.w("AlarminClocks", "Clock update failed", error);
            return false;
        }
    }

    @Override public void onUpdate(Context context, AppWidgetManager manager, int[] ids) {
        for (int id : ids) {
            publish(context, manager, id, WidgetOpacity.read(context, id, 100));
        }
    }

    @Override public void onAppWidgetOptionsChanged(Context context, AppWidgetManager manager, int id, Bundle options) {
        int face = style(context, id);
        if (face >= 0) update(context, manager, id, face, seconds(context, id, face),
                city(context, id), options, WidgetOpacity.read(context, id, 100), WidgetInfo.read(context, id));
    }

    @Override public void onDeleted(Context context, int[] ids) {
        WidgetOpacity.deleted(context, ids);
        var edit = prefs(context).edit();
        for (int id : ids) remove(edit, id);
        edit.apply();
        scheduleDayChange(context);
    }

    @Override public void onRestored(Context context, int[] before, int[] after) {
        WidgetOpacity.restored(context, before, after);
        var edit = prefs(context).edit();
        for (int id : before) remove(edit, id);
        // Do not publish removals before reading the old pairs. ID ranges may overlap.
        for (int i = 0; i < Math.min(before.length, after.length); i++) {
            int face = Math.max(0, style(context, before[i]));
            WidgetInfo.read(context, before[i]).save(edit, after[i]);
            edit.putInt(Integer.toString(after[i]), face)
                    .putBoolean(secondsKey(after[i]), seconds(context, before[i], face))
                    .putString("city_" + after[i], city(context, before[i]));
        }
        edit.apply();
        scheduleDayChange(context);
    }

    private static void remove(SharedPreferences.Editor edit, int id) {
        edit.remove(Integer.toString(id)).remove(secondsKey(id)).remove("city_" + id);
        WidgetInfo.remove(edit, id);
    }

    /** Date clocks tick in the launcher. Only relative alarm captions need a midnight refresh. */
    private static final String MIDNIGHT = "com.omrade.alarmin.clock.REFRESH_DAY";

    private static void scheduleDayChange(Context context) {
        try {
            var manager = AppWidgetManager.getInstance(context);
            boolean relative = false;
            for (int id : manager.getAppWidgetIds(new ComponentName(context, ClockWidgetProvider.class))) {
                WidgetInfo info = WidgetInfo.read(context, id);
                if (WidgetInfo.supported(style(context, id)) && info.alarm && info.alarmFormat == 1) {
                    relative = true;
                    break;
                }
            }
            var token = PendingIntent.getBroadcast(context, 0,
                    new Intent(context, ClockWidgetProvider.class).setAction(MIDNIGHT),
                    PendingIntent.FLAG_IMMUTABLE | (relative ? 0 : PendingIntent.FLAG_NO_CREATE));
            if (token == null) return;
            var alarms = context.getSystemService(android.app.AlarmManager.class);
            if (!relative) {
                alarms.cancel(token);
                token.cancel();
                return;
            }
            long midnight = java.time.LocalDate.now().plusDays(1).atStartOfDay(java.time.ZoneId.systemDefault())
                    .toInstant().toEpochMilli();
            alarms.set(android.app.AlarmManager.RTC, midnight, token);
        } catch (RuntimeException unavailable) {
            Log.w("AlarminClocks", "Date refresh unavailable", unavailable);
        }
    }

    public static void refreshAlarms(Context context) {
        var manager = AppWidgetManager.getInstance(context);
        if (manager == null) return;
        for (int id : manager.getAppWidgetIds(new ComponentName(context, ClockWidgetProvider.class))) {
            if (WidgetInfo.supported(style(context, id)) && WidgetInfo.read(context, id).alarm) {
                publish(context, manager, id, WidgetOpacity.read(context, id, 100));
            }
        }
    }

    /** Refresh on a command or a change of state. Never wake the app to render ticks. */
    public static void refreshTool(Context context, int face) {
        try {
            var manager = AppWidgetManager.getInstance(context);
            int[] ids = manager.getAppWidgetIds(new ComponentName(context, ClockWidgetProvider.class));
            for (int id : ids) {
                if (style(context, id) == face) {
                    publish(context, manager, id, WidgetOpacity.read(context, id, 100));
                }
            }
        } catch (RuntimeException unavailable) {
            // A locked user profile or unavailable host must not affect clock commands.
            Log.w("AlarminClocks", "Widget refresh unavailable", unavailable);
        }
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
                    Intent.ACTION_TIMEZONE_CHANGED, Intent.ACTION_TIME_CHANGED, Intent.ACTION_DATE_CHANGED, MIDNIGHT -> {
                scheduleDayChange(context);
                refresh(context);
                if (Intent.ACTION_LOCALE_CHANGED.equals(action) || Intent.ACTION_DATE_CHANGED.equals(action)
                        || MIDNIGHT.equals(action)) {
                    com.omrade.alarmin.alarms.AlarmWidgetProvider.updateAllWidgets(context);
                }
            }
            default -> super.onReceive(context, intent);
        }
    }
}
