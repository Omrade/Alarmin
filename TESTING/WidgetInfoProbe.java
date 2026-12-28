package com.omrade.alarmin.qa;

import android.app.Activity;
import android.appwidget.AppWidgetHost;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProviderInfo;
import android.content.ComponentName;
import android.content.ContentUris;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.drawable.ColorDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.AnalogClock;
import android.widget.FrameLayout;
import android.widget.RemoteViews;
import android.widget.TextClock;
import android.widget.TextView;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.Calendar;
import java.util.HashSet;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.ThreadLocalRandom;

/** Real Android host bindings, scoped to the isolated database and our own random host. */
final class WidgetInfoProbe {
    private static final String APP = "com.omrade.alarmin";
    private static final String CLOCK = APP + ".clock.ClockWidgetProvider";
    private static final String ALARM = APP + ".alarms.AlarmWidgetProvider";
    private static final Uri ROWS = Uri.parse("content://" + APP + ".DatabaseProvider/alarms");
    private static final String CITY = "Asia/Tokyo";
    private static final int[] FACES = {3, 3, 0, 1, 2, 4, 7, -1};
    private static final int[] OPACITY = {100, 25, 50, 75, 100, 0, 75, 100};
    private final int[] ids = new int[FACES.length];
    private final View[] tiles = new View[FACES.length];
    private final ProbeRunner runner;
    private final Context app;
    private final String path;
    private final AppWidgetManager manager;
    private final SharedPreferences marker, prefs, backgrounds;
    private final Constructor<?> labels;
    private final Method configure, read, opacity, refresh, preview, alarmPreview;
    private final float scale;
    private AppWidgetHost host;
    private Activity activity;
    private FrameLayout stage;
    private boolean listening;
    private int width, height;

    private WidgetInfoProbe(ProbeRunner runner, Context app) throws Exception {
        this.app = app;
        this.runner = runner;
        var db = app.getSharedPreferences("database", 0);
        path = app.getSharedPreferences("qa_alpha_3_update_work", 0).getString("path", "");
        check(APP.equals(app.getPackageName()) && db.getBoolean("custom_enabled", false)
                && path.startsWith(app.getFilesDir() + "/alarmin-qa3-")
                && path.equals(db.getString("custom_folder", null)), "Isolated database required");
        marker = app.getSharedPreferences("qa_widget_info_101", 0);
        prefs = app.getSharedPreferences("clock_widgets", 0);
        backgrounds = app.getSharedPreferences("widget_backgrounds", 0);
        manager = AppWidgetManager.getInstance(app);
        scale = app.getResources().getDisplayMetrics().density;
        var info = load(APP + ".clock.WidgetInfo");
        var clock = load(CLOCK);
        labels = info.getConstructor(boolean.class, int.class, boolean.class, int.class, int.class);
        read = info.getMethod("read", Context.class, int.class);
        configure = clock.getMethod("configure", Context.class, int.class, int.class, boolean.class,
                String.class, info);
        preview = clock.getMethod("preview", Context.class, int.class, int.class, int.class, boolean.class,
                int.class, String.class, info);
        alarmPreview = load(ALARM).getMethod("preview", Context.class, int.class);
        opacity = load(APP + ".clock.WidgetOpacity").getMethod("set", Context.class, int.class, int.class);
        refresh = load(APP + ".alarms.AlarmReceiver").getMethod("updateAll", Context.class, String.class);
    }

    private Class<?> load(String name) throws Exception { return Class.forName(name, true, app.getClassLoader()); }
    private static void check(boolean ok, String why) { if (!ok) throw new AssertionError(why); }
    private int dp(int value) { return Math.round(scale * value); }
    private int boot() { return Settings.Global.getInt(app.getContentResolver(), Settings.Global.BOOT_COUNT, -1); }
    private <T> T main(Callable<T> code) throws Exception {
        FutureTask<T> call = new FutureTask<>(code);
        runner.runOnMainSync(call);
        return call.get();
    }

    private ComponentName provider(int i) { return new ComponentName(APP, FACES[i] < 0 ? ALARM : CLOCK); }
    private boolean member(int id) { return id > 0 && Arrays.stream(host.getAppWidgetIds()).anyMatch(v -> v == id); }
    private void owned(int i) {
        var info = manager.getAppWidgetInfo(ids[i]);
        check(member(ids[i]) && info != null && provider(i).equals(info.provider), "Lost QA binding " + i);
    }

    private static Bundle options(int width, int height) {
        var result = new Bundle();
        result.putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, width);
        result.putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, width);
        result.putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, height);
        result.putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, height);
        result.putInt(AppWidgetManager.OPTION_APPWIDGET_HOST_CATEGORY, AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN);
        return result;
    }

    private void create() throws Exception {
        check(marker.getAll().isEmpty(), "Finish widgetsClean101 first");
        try (var rows = app.getContentResolver().query(ROWS, new String[]{"_id"},
                "_id>0 AND state_id>0", null, null)) {
            check(rows != null && rows.getCount() == 0, "Other active alarm in QA session");
        }
        int number = ThreadLocalRandom.current().nextInt(0x61000000, 0x6fffffff);
        host = main(() -> new AppWidgetHost(app, number));
        check(host.getAppWidgetIds().length == 0, "Host collision");
        check(marker.edit().putString("path", path).putInt("host", number).putInt("boot", boot())
                .putInt("pid", android.os.Process.myPid()).commit(), "Cannot mark host");
        for (int i = 0; i < ids.length; ++i) {
            int id = ids[i] = host.allocateAppWidgetId();
            check(id > 0 && marker.edit().putInt("id" + i, id).commit(), "Cannot mark QA ID");
            check(manager.bindAppWidgetIdIfAllowed(id, provider(i), options(168, 126)), "Host binding required");
            owned(i);
            if (FACES[i] >= 0) {
                var defaults = read.invoke(null, app, id);
                check(!flag(defaults, "date") && !flag(defaults, "alarm"), "Extra labels must be opt-in");
                save(i);
            }
            check((boolean) opacity.invoke(null, app, id, OPACITY[i]), "Opacity write " + i);
        }
    }

    private void recover() throws Exception {
        int number = marker.getInt("host", -1);
        check(path.equals(marker.getString("path", null)) && number >= 0x61000000 && number < 0x6fffffff,
                "Missing matching test host");
        host = main(() -> new AppWidgetHost(app, number));
        for (int i = 0; i < ids.length; ++i) ids[i] = marker.getInt("id" + i, 0);
    }

    private boolean flag(Object settings, String field) throws Exception {
        return settings.getClass().getField(field).getBoolean(settings);
    }
    private static boolean seconds(int i) { return i != 0 && i != 2 && FACES[i] >= 0 && FACES[i] < 5; }
    private static boolean date(int i) { return i != 1; }
    private static boolean alarm(int i) { return i != 0; }
    private void save(int i) throws Exception {
        Object value = labels.newInstance(date(i), i, alarm(i), i % 4, i % 5);
        check(main(() -> (boolean) configure.invoke(null, app, ids[i], FACES[i], seconds(i), CITY, value)),
                "Configure " + i);
    }
    private void verify() throws Exception {
        for (int i = 0; i < ids.length; i++) {
            owned(i);
            String key = Integer.toString(ids[i]);
            check(backgrounds.getInt(key, -1) == OPACITY[i], "Background " + i);
            if (FACES[i] < 0) continue;
            var value = read.invoke(null, app, ids[i]);
            check(flag(value, "date") == date(i) && flag(value, "alarm") == alarm(i)
                    && value.getClass().getField("dateFormat").getInt(value) == i
                    && value.getClass().getField("alarmFormat").getInt(value) == i % 4
                    && value.getClass().getField("style").getInt(value) == i % 5, "Label settings " + i);
            check(prefs.getInt(key, -1) == FACES[i] && prefs.getBoolean("seconds_" + key, false) == seconds(i)
                    && (FACES[i] != 7 || CITY.equals(prefs.getString("city_" + key, ""))), "Face/seconds/city " + i);
        }
    }

    private void open() throws Exception {
        activity = runner.startActivitySync(new Intent().setClassName(APP, APP + ".AboutActivity")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        main(() -> {
            if (activity.getActionBar() != null) activity.getActionBar().hide();
            activity.getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            stage = new FrameLayout(activity);
            stage.setBackgroundColor(0xff535267);
            activity.setContentView(stage);
            host.startListening();
            listening = true;
            for (int i = 0; i < ids.length; i++) {
                owned(i);
                tiles[i] = host.createView(activity, ids[i], manager.getAppWidgetInfo(ids[i]));
                tiles[i].setPadding(0, 0, 0, 0);
                stage.addView(tiles[i], new FrameLayout.LayoutParams(1, 1));
            }
            return null;
        });
        runner.waitForIdleSync();
        for (int i = 0; i < 50 && !main(() -> activity.hasWindowFocus() && stage.getWidth() > 0); ++i)
            SystemClock.sleep(120);
        grid(168, 126, false);
    }

    private void grid(int w, int h, boolean resize) throws Exception {
        main(() -> {
            check(stage.getWidth() > 0 && activity.hasWindowFocus(), "Host not visible");
            int columns = stage.getWidth() > stage.getHeight() ? 4 : 2;
            int dx = stage.getWidth() / columns, dy = stage.getHeight() / (tiles.length / columns);
            width = Math.min(w, (int) (dx / scale) - 4);
            height = Math.min(h, (int) (dy / scale) - 4);
            for (int i = 0; i < ids.length; i++) {
                var lp = new FrameLayout.LayoutParams(dp(width), dp(height), Gravity.TOP | Gravity.START);
                lp.leftMargin = dx * (i % columns) + (dx - lp.width) / 2;
                lp.topMargin = dy * (i / columns) + (dy - lp.height) / 2;
                tiles[i].setLayoutParams(lp);
                if (resize) manager.updateAppWidgetOptions(ids[i], options(width, height));
            }
            return null;
        });
        runner.waitForIdleSync();
        SystemClock.sleep(420);
    }

    private <T extends View> T find(View parent, String name) {
        int id = app.getResources().getIdentifier(name, "id", APP);
        check(id != 0, "Missing " + name);
        return parent.findViewById(id);
    }

    private static boolean visible(View view) {
        return view != null && view.isShown() && view.getWidth() > 0 && view.getHeight() > 0;
    }

    private static Rect bounds(View view) {
        int[] xy = new int[2];
        view.getLocationInWindow(xy);
        return new Rect(xy[0], xy[1], xy[0] + view.getWidth(), xy[1] + view.getHeight());
    }

    private static boolean readable(TextView text) {
        return visible(text) && text.length() > 0 && text.getLayout() != null
                && Color.alpha(text.getCurrentTextColor()) > 120 && text.getLayout().getLineCount() == 1
                && text.getLayout().getEllipsisCount(0) == 0
                && text.getLayout().getLineWidth(0) <= text.getWidth()
                        - text.getCompoundPaddingLeft() - text.getCompoundPaddingRight() + 2;
    }

    private static double contrast(int a, int b) {
        double x = Color.luminance(a) + 0.05, y = Color.luminance(b) + 0.05;
        return Math.max(x / y, y / x);
    }

    private String inspect(View tile, int face, boolean seconds, boolean date, boolean alarm, boolean strict) {
        if (face < 0) {
            View panel = find(tile, "alarm_widget_layout");
            TextView time = find(tile, "alarm_widget_time_text");
            if (!readable(time)) return "unreadable next alarm time";
            if (panel.getBackground() instanceof ColorDrawable bg && Color.alpha(bg.getColor()) == 255
                    && contrast(bg.getColor(), time.getCurrentTextColor()) < 4.5)
                return "low time contrast " + Integer.toHexString(time.getCurrentTextColor());
            return null;
        }
        View main = find(tile, switch (face) {
            case 2 -> "widget_digit_hour";
            case 3 -> "widget_digit_time";
            case 7 -> "widget_tool_world";
            default -> "widget_dial_clock";
        });
        if (!visible(main)) return "clock hidden";
        if (face == 2 || face == 3 || face == 7) {
            if (!(main instanceof TextClock clock) || !readable(clock)) return "primary digits";
            if (face == 2 && !readable(find(tile, "widget_digit_minute"))) return "minute";
            if (face != 7 && (visible(find(tile, "widget_digit_seconds")) != seconds
                    || seconds && !readable(find(tile, "widget_digit_seconds")))) return "seconds";
        } else if (!(main instanceof AnalogClock)) return "dial";
        TextClock day = find(tile, "widget_info_date");
        TextView next = find(tile, "widget_info_alarm");
        if ((!date || strict) && visible(day) != date) return "date visibility expected " + date;
        if ((!alarm || strict) && visible(next) != alarm) return "alarm visibility expected " + alarm;
        if (visible(day)) {
            if (!readable(day)) return "date does not fit";
            if (face == 7 && !CITY.equals(day.getTimeZone())) return "date in wrong time zone";
            if (Rect.intersects(bounds(main), bounds(day))) return "date overlaps time";
        }
        if (visible(next)) {
            if (!readable(next)) return "alarm does not fit";
            if (Rect.intersects(bounds(main), bounds(next))) return "alarm overlaps time";
            if (visible(day) && Rect.intersects(bounds(day), bounds(next))) return "labels overlap";
        }
        return null;
    }

    private void await(int minute) throws Exception {
        verify();
        long end = SystemClock.elapsedRealtime() + 8000;
        while (true) {
            String error = main(() -> {
                for (int i = 0; i < ids.length; ++i) {
                    var root = find(tiles[i], FACES[i] < 0 ? "alarm_widget_layout" : "clock_widget_root");
                    if (!visible(root) || !root.hasOnClickListeners()) return "host not ready " + i;
                    String issue = inspect(tiles[i], FACES[i], seconds(i), date(i), minute >= 0 && alarm(i),
                            height >= 120 && width >= 160);
                    if (issue != null) return "instance " + i + " " + issue;
                    TextView next = find(tiles[i], FACES[i] < 0 ? "alarm_widget_time_text" : "widget_info_alarm");
                    if (minute >= 0 && visible(next) && !next.getText().toString().contains(":" + minute)) {
                        return "stale time " + i + " " + next.getText();
                    }
                }
                return null;
            });
            if (error == null) return;
            check(SystemClock.elapsedRealtime() < end, error + " " + width + "x" + height);
            SystemClock.sleep(120);
        }
    }

    // An isolated silent fixture. The observable label must change on updateAll without reconfiguration.
    private void fixture(int state, int minute) throws Exception {
        Calendar due = Calendar.getInstance();
        due.add(Calendar.DATE, 1);
        due.set(Calendar.HOUR_OF_DAY, 8);
        due.set(Calendar.MINUTE, minute);
        due.set(Calendar.SECOND, 0);
        due.set(Calendar.MILLISECOND, 0);
        String label = marker.getString("alarm", null);
        boolean insert = label == null;
        if (insert) {
            label = "QA-WidgetInfo-" + UUID.randomUUID();
            check(marker.edit().putString("alarm", label).commit(), "Record QA alarm");
        }
        ContentValues row = new ContentValues();
        row.put("name", label);
        row.put("state_id", state);
        row.put("time_minutes", 8 * 60 + (state == 2 ? 16 : minute));
        row.put("next_millis", due.getTimeInMillis());
        row.put("offset_millis_utc_to_local", due.getTimeZone().getOffset(due.getTimeInMillis()));
        row.put("repeat_id", 0);
        row.put("snooze_minutes", 5);
        row.put("autostop_seconds", 2);
        for (String key : new String[]{"sound_flag", "vibrate_flag", "voice_flag"}) row.put(key, 0);
        if (insert) {
            long id = ContentUris.parseId(app.getContentResolver().insert(ROWS, row));
            check(id > 0 && marker.edit().putLong("row", id).commit(), "Insert silent QA alarm");
        } else {
            check(app.getContentResolver().update(ROWS, row, "_id=? AND name=?",
                    new String[]{Long.toString(marker.getLong("row", -1)), label}) == 1, "Edit QA alarm");
        }
        main(() -> refresh.invoke(null, app, "WidgetInfoProbe"));
        await(state > 0 ? minute : -1);
    }

    private void removeAlarm() throws Exception {
        String label = marker.getString("alarm", null);
        if (label == null) return;
        check(label.matches("QA-WidgetInfo-[a-f0-9-]{36}"), "Bad alarm marker");
        long row = marker.getLong("row", -1);
        if (row > 0) {
            app.getContentResolver().delete(ROWS, "_id=? AND name=?", new String[]{Long.toString(row), label});
        } else {
            // Recovery after interruption between insertion and saving the generated ID.
            app.getContentResolver().delete(ROWS, "_id>0 AND name=?", new String[]{label});
        }
        try (var rows = app.getContentResolver().query(ROWS, new String[]{"_id"},
                "name=?", new String[]{label}, null)) {
            check(rows != null && rows.getCount() == 0, "Test alarm still present");
        }
        main(() -> refresh.invoke(null, app, "WidgetInfoProbe done"));
        check(marker.edit().remove("alarm").remove("row").commit(), "Clear alarm marker");
    }

    /** Additional RemoteViews layouts on this phone. No change to system locale, time or display settings. */
    private View layout(Context context, RemoteViews remote, int w, int h) {
        View v = remote.apply(context, stage);
        v.setAlpha(0f);
        stage.addView(v, new FrameLayout.LayoutParams(dp(w), dp(h)));
        v.measure(View.MeasureSpec.makeMeasureSpec(dp(w), View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(dp(h), View.MeasureSpec.EXACTLY));
        v.layout(0, 0, dp(w), dp(h));
        return v;
    }

    private void matrix() throws Exception {
        var dates = new HashSet<String>();
        var alarms = new HashSet<String>();
        for (int variant = 0; variant < 8; ++variant) {
            int n = variant;
            var config = new Configuration(app.getResources().getConfiguration());
            config.uiMode = (config.uiMode & ~Configuration.UI_MODE_NIGHT_MASK)
                    | ((n & 1) == 0 ? Configuration.UI_MODE_NIGHT_NO : Configuration.UI_MODE_NIGHT_YES);
            config.fontScale = (n & 2) == 0 ? 1f : 1.4f;
            config.setLocale(n < 4 ? Locale.forLanguageTag("ru-RU") : Locale.US);
            Context context = app.createConfigurationContext(config);
            for (int face : new int[]{0, 1, 2, 3, 4, 7}) {
                boolean ticking = face < 5 && (n & 1) != 0;
                var info = labels.newInstance(true, n, true, n % 4, n % 5);
                main(() -> {
                    RemoteViews views = (RemoteViews) preview.invoke(null, context, face, 316, 205, ticking,
                            n % 5 * 25, CITY, info);
                    View tile = layout(context, views, 316, 205);
                    try {
                        String issue = inspect(tile, face, ticking, true, true, true);
                        check(issue == null, "Face " + face + " preset " + n + " " + issue);
                        if (face == 3) {
                            TextClock date = find(tile, "widget_info_date");
                            TextView alarm = find(tile, "widget_info_alarm");
                            dates.add(String.valueOf(date.is24HourModeEnabled() ? date.getFormat24Hour()
                                    : date.getFormat12Hour()));
                            if (n < 4) alarms.add(alarm.getText().toString());
                        }
                    } finally { stage.removeView(tile); }
                    return null;
                });
                if (n >= 3) continue;
                boolean date = n == 1, next = n == 2;
                var partial = labels.newInstance(date, 1, next, 1, 0);
                main(() -> {
                    RemoteViews views = (RemoteViews) preview.invoke(null, context, face, 178, 138, ticking,
                            100, CITY, partial);
                    View tile = layout(context, views, 178, 138);
                    try {
                        String issue = inspect(tile, face, ticking, date, next, true);
                        check(issue == null, "Face " + face + " flags " + n + " " + issue);
                    } finally { stage.removeView(tile); }
                    return null;
                });
            }
            main(() -> {
                for (int w : new int[]{112, 184, 316}) {
                    View tile = layout(context, (RemoteViews) alarmPreview.invoke(null, context, 100), w, w / 2);
                    try {
                        String issue = inspect(tile, -1, false, false, false, true);
                        check(issue == null, "Alarm preview " + w + " preset " + n + " " + issue);
                    } finally { stage.removeView(tile); }
                }
                return null;
            });
        }
        check(dates.size() == 8 && alarms.size() == 4, "Distinct formats " + dates + " " + alarms);
        Shots.report("PASS 66 clock layouts, 24 alarm layouts, 8 date + 4 alarm formats, 5 styles, RU/EN, day/night, 1/1.4 font contexts");
    }

    private void cleanup() throws Exception {
        check(path.equals(marker.getString("path", null)), "Unmarked host");
        try { removeAlarm(); }
        finally {
            for (int i = 0; i < ids.length; i++) {
                if (!member(ids[i])) continue;
                var info = manager.getAppWidgetInfo(ids[i]);
                check(info == null || provider(i).equals(info.provider), "Refuse to delete another provider");
                host.deleteAppWidgetId(ids[i]);
            }
            check(host.getAppWidgetIds().length == 0, "Unexpected IDs on private host");
            host.deleteHost();
        }
        for (int id : ids) {
            if (id <= 0) continue;
            String key = Integer.toString(id);
            for (int i = 0; i < 80 && (prefs.contains(key) || backgrounds.contains(key)); ++i)
                SystemClock.sleep(100);
            check(!backgrounds.contains(key) && !prefs.contains(key) && !prefs.contains("seconds_" + key)
                    && !prefs.contains("city_" + key), "Orphan widget prefs " + id);
            for (String prefix : new String[]{"date_", "date_format_", "alarm_", "alarm_format_", "caption_style_"}) {
                check(!prefs.contains(prefix + id), "Orphan setting " + prefix + id);
            }
        }
        check(marker.edit().clear().commit(), "Cannot clear host marker");
    }

    private void exercise() throws Exception {
        Shots.show("widgets101-empty");
        fixture(1, 16);
        Shots.show("widgets101-next");
        reopenPicker();
        matrix();
        fixture(2, 37);
        grid(92, 48, true);
        await(37);
        Shots.show("widgets101-small");
        grid(168, 126, true);
        fixture(0, 37);
        fixture(1, 46);
        removeAlarm();
        await(-1);
    }

    private void reopenPicker() throws Exception {
        owned(3);
        var picker = runner.startActivitySync(new Intent(AppWidgetManager.ACTION_APPWIDGET_CONFIGURE)
                .setClassName(APP, APP + ".expressive.ClockWidgetActivity")
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, ids[3]).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        try {
            runner.waitForIdleSync();
            var mode = new ModeProbe(runner, app);
            String apply = picker.getString(picker.getResources().getIdentifier("clock_widget_apply", "string", APP));
            String title = picker.getString(picker.getResources().getIdentifier("widget_info_title", "string", APP));
            mode.await(apply, false, true);
            Shots.show("widgets101-settings");
            mode.press(title);
            String ok = picker.getString(android.R.string.ok);
            mode.await(ok, false, true);
            Shots.show("widgets101-info");
            mode.press(ok);
            mode.press(apply);
            for (int i = 0; i < 50 && !picker.isFinishing(); i++) SystemClock.sleep(100);
            check(picker.isFinishing(), "Widget settings did not close");
        } finally {
            if (!picker.isFinishing()) runner.runOnMainSync(picker::finish);
        }
        runner.waitForIdleSync();
        await(16);
    }

    static String run(ProbeRunner runner, Context app, String test) throws Exception {
        var q = new WidgetInfoProbe(runner, app);
        boolean keep = false;
        boolean after = test.equals("widgetsAfter101");
        if (after || test.equals("widgetsClean101")) q.recover();
        else check(q.marker.getAll().isEmpty(), "Finish previous widgetsClean101");
        try {
            if (test.equals("widgetsClean101")) return "PASS cleaned private widgets";
            if (!after) q.create();
            q.verify();
            q.open();
            q.await(-1);
            if (after) {
                int before = q.marker.getInt("boot", -1);
                check(before >= 0 && q.boot() > before || android.os.Process.myPid() != q.marker.getInt("pid", -1),
                        "No restart observed");
                Shots.show("widgets101-restored");
                return "PASS 8 bindings and saved settings after " + (before >= 0 && q.boot() > before
                        ? "reboot " + before + " -> " + q.boot() : "process restart only");
            }
            if (test.equals("widgetsBoot101")) {
                keep = true;
                return "PASS 8 private bindings retained for widgetsAfter101, boot=" + q.boot();
            }
            q.exercise();
            return "PASS 8 Android host bindings, independent digital instances, resize, active/snoozed/off/deleted";
        } finally {
            try {
                q.main(() -> {
                    if (q.listening) q.host.stopListening();
                    if (q.activity != null && !q.activity.isDestroyed()) q.activity.finish();
                    return null;
                });
            } finally {
                if (!keep && q.host != null && q.marker.contains("host")) q.cleanup();
            }
        }
    }
}
