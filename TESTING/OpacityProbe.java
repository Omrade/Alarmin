package com.omrade.alarmin.qa;

import android.app.Activity;
import android.appwidget.AppWidgetHost;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProviderInfo;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.AnalogClock;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextClock;
import android.widget.TextView;

import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.ThreadLocalRandom;

/** Exercise real, isolated Android host bindings. Never reuse launcher widgets or simulate delivery. */
public final class OpacityProbe {
    private static final String APP = "com.omrade.alarmin";
    private static final String CLOCK = APP + ".clock.ClockWidgetProvider";
    private static final String ALARM = APP + ".alarms.AlarmWidgetProvider";
    private static final int[] STYLES = {0, 0, 1, 2, 3, 4, 5, 6, 7, -1};
    private static final int[] MIXED = {25, 75, 0, 50, 100, 75, 50, 25, 100, 75};
    private static final String[] THEMES = {"dial_theme", "drum_theme"};
    private final int[] ids = new int[STYLES.length];
    private final int[] opacity = new int[STYLES.length];
    private final View[] tiles = new View[STYLES.length];
    private final TextView[] captions = new TextView[STYLES.length];
    private final ProbeRunner runner;
    private final Context app;
    private final AppWidgetManager manager;
    private final SharedPreferences marker, clocks, backgrounds, appearance;
    private final Method set, read, configure;
    private final String path, theme;
    private final boolean dark;
    private final float scale;
    private AppWidgetHost host;
    private Activity activity;
    private FrameLayout stage;
    private boolean listening;

    private OpacityProbe(ProbeRunner runner, Context app) throws Exception {
        this.runner = runner;
        this.app = app;
        path = app.getSharedPreferences("qa_alpha_3_update_work", 0).getString("path", "");
        var db = app.getSharedPreferences("database", 0);
        check(APP.equals(app.getPackageName()) && db.getBoolean("custom_enabled", false)
                && path.startsWith(app.getFilesDir() + "/alarmin-qa3-")
                && path.equals(db.getString("custom_folder", null)), "Isolated database required");
        marker = app.getSharedPreferences("qa_alpha5_opacity", 0);
        clocks = app.getSharedPreferences("clock_widgets", 0);
        backgrounds = app.getSharedPreferences("widget_backgrounds", 0);
        appearance = app.createDeviceProtectedStorageContext().getSharedPreferences("appearance", 0);
        manager = AppWidgetManager.getInstance(app);
        var type = Class.forName(APP + ".clock.WidgetOpacity", true, app.getClassLoader());
        set = type.getMethod("set", Context.class, int.class, int.class);
        read = type.getMethod("read", Context.class, int.class, int.class);
        configure = Class.forName(CLOCK, true, app.getClassLoader()).getMethod("configure",
                Context.class, int.class, int.class, boolean.class);
        dark = (app.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
        theme = dark ? "dark" : "light";
        scale = app.getResources().getDisplayMetrics().density;
    }

    private static void check(boolean ok, String why) { if (!ok) throw new AssertionError(why); }

    private <T> T main(Callable<T> code) throws Exception {
        FutureTask<T> task = new FutureTask<>(code);
        runner.runOnMainSync(task);
        return task.get();
    }

    private int boot() {
        return Settings.Global.getInt(app.getContentResolver(), Settings.Global.BOOT_COUNT, -1);
    }

    private long installed() throws Exception {
        return app.getPackageManager().getPackageInfo(APP, 0).lastUpdateTime;
    }

    private int resource(String name) {
        int id = app.getResources().getIdentifier(name, "id", APP);
        check(id != 0, "Missing " + name);
        return id;
    }

    private int dp(float value) { return Math.round(value * scale); }

    private ComponentName provider(int i) {
        return new ComponentName(APP, STYLES[i] == -1 ? ALARM : CLOCK);
    }

    private static Bundle options(int width, int height) {
        Bundle result = new Bundle();
        result.putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, width);
        result.putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, width);
        result.putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, height);
        result.putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, height);
        result.putInt(AppWidgetManager.OPTION_APPWIDGET_HOST_CATEGORY,
                AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN);
        return result;
    }

    private boolean member(int i) {
        return ids[i] > 0 && Arrays.stream(host.getAppWidgetIds()).anyMatch(id -> id == ids[i]);
    }

    private void owned(int i) {
        check(member(i), "Unknown QA host ID " + i);
        var info = manager.getAppWidgetInfo(ids[i]);
        check(info != null && provider(i).equals(info.provider), "Unexpected provider " + i);
    }

    private void create(boolean forceTheme) throws Exception {
        check(marker.getAll().isEmpty(), "Finish previous opacity session first");
        int number = ThreadLocalRandom.current().nextInt(0x51000000, 0x5fffffff);
        host = main(() -> new AppWidgetHost(app, number));
        check(host.getAppWidgetIds().length == 0, "Host collision");
        var save = marker.edit().putString("path", path).putInt("host", number).putInt("boot", boot())
                .putInt("pid", android.os.Process.myPid()).putLong("updated", installed());
        if (forceTheme) {
            save.putBoolean("forced", true);
            for (String key : THEMES) if (appearance.contains(key)) save.putInt(key, appearance.getInt(key, 0));
        }
        check(save.commit(), "Cannot record host");
        if (forceTheme) {
            var edit = appearance.edit();
            for (String key : THEMES) edit.putInt(key, dark ? 2 : 1);
            check(edit.commit(), "Cannot select theme");
        }
        int alarmDefault = (int) Class.forName(ALARM, true, app.getClassLoader())
                .getMethod("defaultOpacity", Context.class).invoke(null, app);
        for (int i = 0; i < ids.length; i++) {
            ids[i] = host.allocateAppWidgetId();
            check(ids[i] > 0 && marker.edit().putInt("id" + i, ids[i]).commit(), "Cannot mark QA ID");
            check(manager.bindAppWidgetIdIfAllowed(ids[i], provider(i), options(160, 104)),
                    "Real AppWidgetHost binding required for " + i);
            owned(i);
            if (STYLES[i] >= 0) {
                int index = i;
                check(main(() -> (boolean) configure.invoke(null, app, ids[index], STYLES[index],
                        index > 0 && STYLES[index] < 5)), "Configure " + i);
            }
            opacity[i] = STYLES[i] < 0 ? alarmDefault : 100;
            check(!backgrounds.contains(Integer.toString(ids[i])), "Unexpected stored opacity " + i);
        }
    }

    private void recover() throws Exception {
        int number = marker.getInt("host", -1);
        check(path.equals(marker.getString("path", null)) && number >= 0x51000000 && number < 0x5fffffff,
                "No marked QA opacity session");
        host = main(() -> new AppWidgetHost(app, number));
        for (int i = 0; i < ids.length; i++) ids[i] = marker.getInt("id" + i, 0);
        System.arraycopy(MIXED, 0, opacity, 0, ids.length);
    }

    private void verifySettings() throws Exception {
        for (int i = 0; i < ids.length; i++) {
            owned(i);
            String key = Integer.toString(ids[i]);
            check(backgrounds.getInt(key, -1) == opacity[i]
                    && (int) read.invoke(null, app, ids[i], 100) == opacity[i], "Opacity changed " + i);
            if (STYLES[i] >= 0)
                check(clocks.getInt(key, -1) == STYLES[i]
                        && clocks.getBoolean("seconds_" + key, false) == (i > 0 && STYLES[i] < 5),
                        "Style or seconds changed " + i);
        }
    }

    private void set(int i, int value) throws Exception {
        owned(i);
        check((boolean) set.invoke(null, app, ids[i], value), "Opacity write " + i);
        opacity[i] = value;
    }

    private void open() throws Exception {
        activity = runner.startActivitySync(new Intent().setClassName(APP, APP + ".AboutActivity")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        main(() -> {
            if (activity.getActionBar() != null) activity.getActionBar().hide();
            activity.getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            stage = new FrameLayout(activity);
            stage.setBackground(new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                    dark ? new int[]{0xff21283b, 0xff413942} : new int[]{0xffedf5ff, 0xffd6d5f0}));
            activity.setContentView(stage);
            host.startListening();
            listening = true;
            for (int i = 0; i < ids.length; i++) {
                owned(i);
                tiles[i] = host.createView(activity, ids[i], manager.getAppWidgetInfo(ids[i]));
                stage.addView(tiles[i], new FrameLayout.LayoutParams(1, 1));
                TextView caption = captions[i] = new TextView(activity);
                caption.setTextSize(12);
                caption.setGravity(Gravity.CENTER);
                caption.setTextColor(dark ? 0xffe6efff : 0xff1a3055);
                stage.addView(caption, new FrameLayout.LayoutParams(1, 1));
            }
            return null;
        });
        runner.waitForIdleSync();
        for (int i = 0; i < 50 && !main(() -> activity.hasWindowFocus() && stage.getWidth() > 0); i++)
            SystemClock.sleep(120);
        layout(false, false);
    }

    private FrameLayout.LayoutParams cell(int x, int y, int w, int h) {
        var p = new FrameLayout.LayoutParams(w, h, Gravity.TOP | Gravity.START);
        p.leftMargin = x;
        p.topMargin = y;
        return p;
    }

    private void layout(boolean resize, boolean compact) throws Exception {
        main(() -> {
            int w = stage.getWidth(), h = stage.getHeight();
            check(w > 0 && h > 0 && activity.hasWindowFocus(), "Host window not visible");
            int columns = w > h ? 5 : 2;
            int dx = w / columns, dy = h / (ids.length / columns);
            int label = dp(18);
            for (int i = 0; i < ids.length; i++) {
                int x = dx * (i % columns), y = dy * (i / columns);
                int width = dx - dp(compact ? 32 : 4), height = dy - label - dp(compact ? 16 : 1);
                int left = x + (dx - width) / 2, top = y + (dy - label - height) / 2;
                if (resize) manager.updateAppWidgetOptions(ids[i], options(
                        Math.round(width / scale), Math.round(height / scale)));
                tiles[i].setLayoutParams(cell(left, top, width, height));
                captions[i].setLayoutParams(cell(x, y + dy - label, dx, label));
            }
            return null;
        });
        runner.waitForIdleSync();
        SystemClock.sleep(400);
    }

    /** Measure actual child layers in the bound host, without a launcher wallpaper underneath. */
    private static Bitmap draw(View view) {
        Bitmap pixels = Bitmap.createBitmap(view.getWidth(), view.getHeight(), Bitmap.Config.ARGB_8888);
        view.draw(new Canvas(pixels));
        return pixels;
    }

    private static int strongest(Bitmap pixels) {
        int w = pixels.getWidth();
        int[] row = new int[w];
        int peak = 0;
        for (int y = 0; y < pixels.getHeight() && peak < 255; y++) {
            pixels.getPixels(row, 0, w, 0, y, w, 1);
            for (int px : row) peak = Math.max(peak, Color.alpha(px));
        }
        return peak;
    }

    private static boolean ink(View view) {
        if (view == null || !view.isShown() || view.getWidth() == 0 || view.getHeight() == 0
                || view.getAlpha() < .99f) return false;
        if (view instanceof TextView text && (text.length() == 0
                || Color.alpha(text.getCurrentTextColor()) < 175)) return false;
        var pixels = draw(view);
        try { return strongest(pixels) >= 180; }
        finally { pixels.recycle(); }
    }

    private String inspect(int i) {
        int face = STYLES[i], expected = opacity[i] * 255 / 100;
        View root = tiles[i].findViewById(resource(face < 0 ? "alarm_widget_layout" : "clock_widget_root"));
        if (root == null || !root.isShown() || !root.hasOnClickListeners()
                || root.getWidth() <= 0 || root.getHeight() <= 0 || root.getAlpha() < .99f) return "root";
        if (face < 0) {
            if (!(root.getBackground() instanceof ColorDrawable bg)
                    || Color.alpha(bg.getColor()) != expected) return "alarm background";
            if (!ink(root.findViewById(resource("alarm_widget_time_text")))) return "alarm time";
            if (!ink(root.findViewById(resource("alarm_widget_date_text")))) return "alarm date";
            return null;
        }
        String id = switch (face) {
            case 2 -> "widget_digit_housing";
            case 3 -> "widget_digit_surface";
            case 5, 6, 7 -> "widget_tool_background";
            default -> "widget_dial_plate";
        };
        ImageView layer = root.findViewById(resource(id));
        if (layer == null || layer.getWidth() <= 0 || layer.getHeight() <= 0
                || layer.getDrawable() == null) return id;
        Bitmap frame = draw(layer);
        try {
            int w = frame.getWidth(), h = frame.getHeight();
            int x = face == 2 ? w / 4 : w / 2;
            int pixel = Color.alpha(frame.getPixel(x, h / 2));
            if (Math.abs(pixel - expected) > 2) return id + " alpha=" + pixel + " expected=" + expected;
            if (face == 3 && Math.abs(Color.alpha(frame.getPixel(w * 82 / 100, h / 2)) - expected) > 2)
                return "seconds capsule";
            if (face <= 2 && strongest(frame) < 185) return "dial ink or punctuation";
        } finally { frame.recycle(); }
        if (face == 0 || face == 1 || face == 4) {
            View hands = root.findViewById(resource("widget_dial_clock"));
            if (!(hands instanceof AnalogClock) || !ink(hands)) return "hour/minute hands";
            if (face == 4 && !ink(root.findViewById(resource("widget_dial_marks")))) return "analog labels";
        } else if (face <= 3) {
            for (String name : face == 2 ? new String[]{"hour", "minute", "seconds"} : new String[]{"time", "seconds"}) {
                View value = root.findViewById(resource("widget_digit_" + name));
                if (!(value instanceof TextClock) || !ink(value)) return "digital " + name;
            }
        } else {
            if (!ink(root.findViewById(resource("widget_tool_label")))) return "tool caption";
            if (face == 7) {
                if (!ink(root.findViewById(resource("widget_tool_world")))) return "city time";
            } else if (!ink(root.findViewById(resource("widget_tool_value")))
                    && !ink(root.findViewById(resource("widget_tool_live")))) return "interval";
        }
        return null;
    }

    private void await() throws Exception {
        long until = SystemClock.elapsedRealtime() + 10000;
        boolean[] ready = new boolean[ids.length];
        while (true) {
            String error = main(() -> {
                for (int i = 0; i < ids.length; ++i) {
                    if (ready[i]) continue;
                    String problem = inspect(i);
                    if (problem != null) return "instance " + i + " (" + STYLES[i] + "): " + problem;
                    ready[i] = true;
                    captions[i].setText("ID " + ids[i] + "  ·  " + opacity[i] + "%");
                }
                return null;
            });
            if (error == null) return;
            check(SystemClock.elapsedRealtime() < until, error);
            SystemClock.sleep(120);
        }
    }

    private void grid(String phase) throws Exception {
        verifySettings();
        await();
        check(main(() -> activity.hasWindowFocus()), "Not in QA host window");
        Shots.show("alpha5-opacity-" + theme + "-" + phase);
    }

    private void mixed() throws Exception {
        for (int i = 0; i < ids.length; ++i) set(i, MIXED[i]);
        grid("grid");
    }

    private void slider() throws Exception {
        owned(0);
        Activity card = runner.startActivitySync(new Intent().setClassName(APP, APP + ".expressive.WidgetOpacityActivity")
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, ids[0]).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        try {
            runner.waitForIdleSync();
            var menu = new ModeProbe(runner, app);
            for (int tries = 0; tries < 55; tries++) {
                var nodes = menu.nodes();
                var slider = nodes.stream().filter(n -> n.getRangeInfo() != null && n.isEnabled()
                        && APP.contentEquals(n.getPackageName())
                        && n.getRangeInfo().getMin() == 0f && n.getRangeInfo().getMax() == 100f)
                        .findFirst().orElse(null);
                if (slider != null) {
                    check(Math.abs(slider.getRangeInfo().getCurrent() - MIXED[0]) < 0.1f, "Wrong initial slider value");
                    var value = new Bundle();
                    value.putFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE, 45f);
                    check(slider.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.getId(), value),
                            "Cannot operate opacity slider");
                    for (int i = 0; i < 50 && backgrounds.getInt(Integer.toString(ids[0]), -1) != 45; i++)
                        SystemClock.sleep(100);
                    opacity[0] = 45;
                    verifySettings();
                    check(main(card::hasWindowFocus), "Widget card is not visible");
                    Shots.show("alpha5-opacity-" + theme + "-slider");
                    return;
                }
                if (tries % 8 == 7) {
                    for (var item : nodes) if (item.isScrollable()
                            && item.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)) break;
                }
                SystemClock.sleep(140);
            }
            Shots.show("alpha5-opacity-" + theme + "-failure");
            for (var n : menu.nodes()) Shots.report("Card " + n.getClassName() + ": " + n.getText()
                    + " / " + n.getContentDescription() + " range=" + n.getRangeInfo());
            throw new AssertionError("Missing opacity slider");
        } finally {
            if (!card.isFinishing()) runner.runOnMainSync(card::finish);
            runner.waitForIdleSync();
        }
    }

    private String exercise() throws Exception {
        open();
        await();
        for (int value : new int[]{0, 25, 50, 75, 100}) {
            for (int i = 0; i < ids.length; i++) set(i, value);
            verifySettings();
            await();
            Shots.report("PASS ten bound widgets " + theme + " opacity=" + value + "% with foreground");
            if (value == 0 || value == 100) Shots.show("alpha5-opacity-" + theme + "-" + value);
        }
        mixed();
        layout(true, true);
        grid("resized");
        layout(true, false);
        await();
        slider();
        await();
        return "PASS 9 types, duplicate classic, 0/25/50/75/100, foreground pixels, resize, 45% UI, " + theme;
    }

    private String restored(boolean afterReboot) throws Exception {
        int previous = marker.getInt("pid", -1);
        int startBoot = marker.getInt("boot", -1), current = boot();
        int runs = marker.getInt("checks", 0);
        check(afterReboot ? startBoot >= 0 && current > startBoot : previous != android.os.Process.myPid()
                && current == startBoot, "Expected " + (afterReboot ? "a reboot" : "a new process"));
        boolean replaced = installed() > marker.getLong("updated", Long.MAX_VALUE);
        if (!afterReboot && runs > 0) check(replaced, "Expected an in-place package update");
        verifySettings();
        open();
        // Inspect the previously delivered content before any resize or provider update.
        grid(afterReboot ? "reboot" : replaced ? "updated" : "restarted");
        if (!afterReboot) check(marker.edit().putInt("checks", runs + 1)
                .putInt("pid", android.os.Process.myPid()).commit(), "Cannot record restart check");
        return "PASS 10 restored bindings, styles, seconds, opacity and host pixels. Replaced="
                + replaced + " boot=" + startBoot + " -> " + current;
    }

    private static final int TIMER_INDEX = 6, WATCH_INDEX = 7, WORLD_INDEX = 8;
    private static final String SAVED_RUN = "qa_opacity5_run_id";
    private static final String LIVE_MARKER = "qa_opacity5_path", SAVED_WATCH = "qa_opacity5_state";
    private SharedPreferences timer() {
        return app.createDeviceProtectedStorageContext().getSharedPreferences("alarm_timer", 0);
    }
    private SharedPreferences watch() { return app.getSharedPreferences("alarmin_stopwatch", 0); }

    private Class<?> engine() throws Exception {
        return Class.forName(APP + ".clock.TimerEngine", true, app.getClassLoader());
    }

    private void city(String zone) throws Exception {
        owned(WORLD_INDEX);
        Method choose = configure.getDeclaringClass().getMethod("configure",
                Context.class, int.class, int.class, boolean.class, String.class);
        check((boolean) choose.invoke(null, app, ids[WORLD_INDEX], 7, false, zone)
                        && zone.equals(clocks.getString("city_" + ids[WORLD_INDEX], null)),
                "City " + zone);
    }

    private void watchButton(String key) throws Exception {
        Activity screen = runner.startActivitySync(new Intent().setClassName(APP, APP + ".expressive.ClockToolsActivity")
                .putExtra("tool", "stopwatch").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        try {
            runner.waitForIdleSync();
            int id = app.getResources().getIdentifier("stopwatch_" + key, "string", APP);
            new ModeProbe(runner, app).press(screen.getString(id));
        } finally {
            runner.runOnMainSync(screen::finish);
            runner.waitForIdleSync();
            for (int i = 0; i < 50 && !screen.isDestroyed(); ++i) SystemClock.sleep(100);
            check(screen.isDestroyed(), "Stopwatch still visible");
        }
    }

    private boolean cityVisible(String zone) {
        TextClock city = tiles[WORLD_INDEX].findViewById(resource("widget_tool_world"));
        if (city == null || !city.isShown() || !zone.equals(city.getTimeZone())) return false;
        java.text.DateFormat format = android.text.format.DateFormat.getTimeFormat(city.getContext());
        format.setTimeZone(java.util.TimeZone.getTimeZone(zone));
        return format.format(new java.util.Date()).contentEquals(city.getText());
    }

    private void awaitTools(boolean live, String city) throws Exception {
        for (int n = 0; n < 80; ++n) {
            if (main(() -> {
                if (!activity.hasWindowFocus() || !cityVisible(city)) return false;
                for (int i : new int[]{TIMER_INDEX, WATCH_INDEX}) {
                    android.widget.Chronometer interval = tiles[i].findViewById(resource("widget_tool_live"));
                    if (interval == null || interval.isShown() != live || interval.isCountDown() != (i == TIMER_INDEX)
                            || !ink(tiles[i].findViewById(resource(live ? "widget_tool_live" : "widget_tool_value"))))
                        return false;
                }
                return true;
            })) return;
            SystemClock.sleep(130);
        }
        throw new AssertionError("Widget readout running=" + live + ", city=" + city);
    }

    private String reading(int i, boolean live) throws Exception {
        return main(() -> {
            TextView time = tiles[i].findViewById(resource(live ? "widget_tool_live" : "widget_tool_value"));
            check(time.isShown() && time.length() > 0, "Empty widget " + i);
            return time.getText().toString();
        });
    }

    private static int seconds(String reading) {
        int total = 0;
        for (String part : reading.split(":")) {
            int value = 0;
            for (int i = 0; i < part.length(); ++i) {
                int digit = Character.digit(part.charAt(i), 10);
                if (digit >= 0) value = value * 10 + digit;
            }
            total = total * 60 + value;
        }
        return total;
    }

    private void restoreTools() throws Exception {
        var clock = configure.getDeclaringClass().getMethod("refreshTool", Context.class, int.class);
        var engine = engine();
        try {
            synchronized (engine) {
                String token = marker.getString("timerToken", null);
                if (token != null) {
                    check(token.equals(timer().getString("token", null))
                            && (boolean) engine.getMethod("reset", Context.class, String.class)
                            .invoke(null, app, token), "Refuse to reset a different timer");
                    var draft = timer().edit();
                    if (marker.contains("timerDraft")) draft.putLong("duration", marker.getLong("timerDraft", 0));
                    else draft.remove("duration");
                    check(draft.commit() && marker.edit().remove("timerToken").commit(), "Timer draft restore");
                    clock.invoke(null, app, 5);
                }
            }
        } finally {
            try {
                if (path.equals(watch().getString(LIVE_MARKER, null))) {
                    check(watch().edit().putString("state", watch().getString(SAVED_WATCH, null))
                            .putString("run_id", watch().getString(SAVED_RUN, null)).remove(SAVED_RUN)
                            .remove(LIVE_MARKER).remove(SAVED_WATCH).commit(), "Stopwatch restore");
                    clock.invoke(null, app, 6);
                }
            } finally {
                if ("Asia/Tokyo".equals(clocks.getString("city_" + ids[WORLD_INDEX], null))) city("UTC");
            }
        }
        check(marker.edit().remove("live").remove("timerDraft").commit(), "Reset live marker");
    }

    private String live() throws Exception {
        verifySettings();
        check(!marker.contains("live") && !watch().contains(LIVE_MARKER) && !watch().contains("qa_watch4_path")
                && "UTC".equals(clocks.getString("city_" + ids[WORLD_INDEX], null)), "Pending test or unexpected city");
        open();
        await();
        var engine = engine();
        var originalDraft = timer().getAll();
        var originalWatch = watch().getString("state", null);
        var originalRun = watch().getString("run_id", null);
        check(originalDraft.keySet().stream().allMatch("duration"::equals)
                && app.getSharedPreferences("qa_alpha4_timer", 0).getAll().isEmpty(), "Idle timer required");
        var save = marker.edit().putBoolean("live", true);
        if (timer().contains("duration")) save.putLong("timerDraft", timer().getLong("duration", 0));
        check(save.commit(), "Remember idle draft");
        try {
            check(watch().edit().putString(LIVE_MARKER, path).putString(SAVED_WATCH, originalWatch)
                    .putString(SAVED_RUN, originalRun).remove("run_id").remove("state").commit(), "Isolate stopwatch");
            city("Asia/Tokyo");
            watchButton("start");
            String token;
            synchronized (engine) {
                check(timer().getAll().equals(originalDraft) && (boolean) engine.getMethod("start",
                        Context.class, long.class).invoke(null, app, 300_000L), "QA timer start");
                token = timer().getString("token", "");
                check(!token.isEmpty() && marker.edit().putString("timerToken", token).commit(), "Timer token");
            }
            awaitTools(true, "Asia/Tokyo");
            int remaining = seconds(reading(TIMER_INDEX, true)), elapsed = seconds(reading(WATCH_INDEX, true));
            grid("live");
            SystemClock.sleep(2100);
            check(seconds(reading(TIMER_INDEX, true)) < remaining && seconds(reading(WATCH_INDEX, true)) > elapsed,
                    "Expected running countdown and stopwatch");
            synchronized (engine) {
                check(token.equals(timer().getString("token", null))
                        && (boolean) engine.getMethod("pause", Context.class).invoke(null, app), "QA timer pause");
            }
            watchButton("pause");
            awaitTools(false, "Asia/Tokyo");
            String pausedTimer = reading(TIMER_INDEX, false), pausedWatch = reading(WATCH_INDEX, false);
            SystemClock.sleep(1350);
            check(pausedTimer.equals(reading(TIMER_INDEX, false)) && pausedWatch.equals(reading(WATCH_INDEX, false)),
                    "Paused values still moving");
            grid("paused");
        } finally {
            restoreTools();
        }
        check(timer().getAll().equals(originalDraft) && java.util.Objects.equals(originalWatch, watch().getString("state", null))
                && java.util.Objects.equals(originalRun, watch().getString("run_id", null)),
                "Prior drafts changed");
        verifySettings();
        await();
        for (int i = 0; i < 50 && !main(() -> cityVisible("UTC")); ++i) SystemClock.sleep(120);
        check(main(() -> cityVisible("UTC")), "UTC not restored");
        return "PASS live countdown, stopwatch UI, direction, pause, Tokyo and UTC, prior state restored";
    }

    private void close() throws Exception {
        main(() -> {
            if (listening) host.stopListening();
            if (activity != null && !activity.isDestroyed()) activity.finish();
            return null;
        });
        runner.waitForIdleSync();
    }

    private void cleanup() throws Exception {
        check(path.equals(marker.getString("path", null)), "Unmarked host");
        if (marker.getBoolean("live", false)) restoreTools();
        if (marker.getBoolean("forced", false)) {
            var restore = appearance.edit();
            for (String key : THEMES) {
                if (marker.contains(key)) restore.putInt(key, marker.getInt(key, 0));
                else restore.remove(key);
            }
            check(restore.commit() && marker.edit().remove("forced").commit(), "Restore component themes");
        }
        for (int i = 0; i < ids.length; i++) {
            if (!member(i)) continue;
            var info = manager.getAppWidgetInfo(ids[i]);
            check(info == null || provider(i).equals(info.provider), "Refuse to delete another provider");
            host.deleteAppWidgetId(ids[i]);
        }
        check(host.getAppWidgetIds().length == 0, "Other IDs in private host");
        host.deleteHost();
        for (int id : ids) {
            if (id <= 0) continue;
            String key = Integer.toString(id);
            for (int n = 0; n < 80 && (backgrounds.contains(key) || clocks.contains(key)); ++n)
                SystemClock.sleep(100);
            check(!backgrounds.contains(key) && !clocks.contains(key) && !clocks.contains("seconds_" + key)
                    && !clocks.contains("city_" + key), "Preferences retained for QA ID " + id);
        }
        check(marker.edit().clear().commit(), "Cannot remove host marker");
    }

    static String run(ProbeRunner runner, Context app, String test) throws Exception {
        var probe = new OpacityProbe(runner, app);
        boolean fresh = test.equals("opacity5") || test.equals("opacityPrepare5");
        boolean keep = test.equals("opacityCheck5") || test.equals("opacityLive5");
        if (!fresh) probe.recover();
        else check(probe.marker.getAll().isEmpty(), "Finish previous opacity session");
        try {
            if (test.equals("opacityClean5")) return "PASS private host removed";
            if (test.equals("opacityLive5")) return probe.live();
            if (!fresh) return probe.restored(test.equals("opacityAfter5"));
            probe.create(test.equals("opacity5"));
            if (test.equals("opacity5")) return probe.exercise();
            probe.open();
            probe.mixed();
            keep = true;
            return "PASS 10 QA instances retained for opacityCheck5 and opacityAfter5, boot=" + probe.boot();
        } finally {
            try { probe.close(); }
            finally {
                if (!keep && probe.host != null && probe.marker.contains("host")) probe.cleanup();
            }
        }
    }
}
