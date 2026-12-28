package com.omrade.alarmin.clock;

import android.content.Context;
import android.icu.text.TimeZoneNames;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.View;
import android.widget.RemoteViews;

import com.omrade.alarmin.R;

import static com.omrade.alarmin.clock.ClockWidgetProvider.*;

/** The launcher displays the same monotonic interval as the tool, without a ticking service. */
final class ToolWidget {
    private ToolWidget() {}

    static RemoteViews create(Context context, int face, int opacity, String city) {
        var views = new RemoteViews(context.getPackageName(), R.layout.widget_tool);
        views.setInt(R.id.widget_tool_background, "setImageAlpha", WidgetOpacity.alpha(opacity));
        boolean world = face == WORLD;
        boolean timer = face == TIMER;
        boolean running = false;
        long value = 0;
        String label;
        if (world) {
            views.setString(R.id.widget_tool_world, "setTimeZone", zone(city));
            label = cityLabel(context, city);
        } else if (timer) {
            TimerEngine.State current = TimerEngine.read(context);
            running = current.phase == TimerEngine.RUNNING && current.left > 0;
            value = current.left;
            label = context.getString(R.string.a4_timer);
        } else {
            int boot;
            try {
                boot = Settings.Global.getInt(context.getContentResolver(), Settings.Global.BOOT_COUNT, -1);
            } catch (SecurityException unavailable) {
                boot = -1;
            }
            var prefs = context.getSharedPreferences("alarmin_stopwatch", Context.MODE_PRIVATE);
            var watch = Stopwatch.restore(prefs.getString("state", null), SystemClock.elapsedRealtime(), boot);
            running = watch.isRunning();
            value = watch.elapsedAt(SystemClock.elapsedRealtime());
            label = context.getString(R.string.a4_stopwatch);
        }
        views.setTextViewText(R.id.widget_tool_label, label);
        views.setViewVisibility(R.id.widget_tool_world, world ? View.VISIBLE : View.GONE);
        views.setViewVisibility(R.id.widget_tool_live, running ? View.VISIBLE : View.GONE);
        views.setViewVisibility(R.id.widget_tool_value, world || running ? View.GONE : View.VISIBLE);
        views.setChronometerCountDown(R.id.widget_tool_live, timer);
        long now = SystemClock.elapsedRealtime();
        views.setChronometer(R.id.widget_tool_live, now + (timer ? value : -value), null, running);
        if (!world && !running) {
            String text = Stopwatch.time(timer ? (value + 999) / 1000 * 1000 : value);
            views.setTextViewText(R.id.widget_tool_value, timer ? text.substring(0, text.length() - 4) : text);
        }
        return views;
    }

    private static String zone(String city) {
        int alias = city.indexOf('#');
        return alias < 0 ? city : city.substring(0, alias);
    }

    static String cityLabel(Context context, String city) {
        String zone = zone(city);
        if (zone.equals("UTC")) return context.getString(R.string.world_utc);
        var resources = context.getResources();
        if (city.contains("#")) {
            String[] aliases = resources.getStringArray(R.array.world_alias_ids);
            for (int i = 0; i < aliases.length; i++) {
                if (aliases[i].equals(city)) return resources.getStringArray(R.array.world_alias_names)[i];
            }
        }
        var names = TimeZoneNames.getInstance(resources.getConfiguration().getLocales().get(0));
        String label = names.getExemplarLocationName(zone);
        return label != null ? label : zone.substring(zone.lastIndexOf('/') + 1).replace('_', ' ');
    }
}
