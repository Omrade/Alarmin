package com.omrade.alarmin.qa;

import android.app.Activity;
import android.app.UiAutomation;
import android.appwidget.AppWidgetHost;
import android.appwidget.AppWidgetManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.provider.Settings;
import android.text.format.DateFormat;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.AnalogClock;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.RemoteViews;
import android.widget.TextClock;

import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.ThreadLocalRandom;

/** A private instrumentation host in an Alarmin window. Never inspect a launcher or edit its IDs. */
public final class WidgetProbe {
    private static final String APP = "com.omrade.alarmin";
    private static final String PROVIDER = APP + ".clock.ClockWidgetProvider";
    private static final String[] STYLES = {"classic", "roman", "mechanical", "digital", "analog"};
    private final ProbeRunner runner;
    private final Context app;
    private final SharedPreferences marker, prefs, appearance;
    private final String path;
    private final AppWidgetManager manager;
    private final ComponentName provider = new ComponentName(APP, PROVIDER);
    private final Method render, configure, style, seconds;
    private static final int[] SECONDS_FACES = {0, 1, 2, 3, 4, 2};
    private final int root, plate, clock, hour, minute, digital;
    private AppWidgetHost host;
    private Activity activity;
    private FrameLayout stage;
    private View[] views;
    private int[] ids;
    private boolean bound, preserveOptions;
    private String theme;
    private float scale;

    private WidgetProbe(ProbeRunner runner, Context app) throws Exception {
        this.app = app;
        this.runner = runner;
        path = app.getSharedPreferences("qa_alpha_3_update_work", 0).getString("path", "");
        var db = app.getSharedPreferences("database", 0);
        check(APP.equals(app.getPackageName()) && db.getBoolean("custom_enabled", false)
                && path.startsWith(app.getFilesDir() + "/alarmin-qa3-")
                && path.equals(db.getString("custom_folder", null)), "Isolated widget session required");
        marker = app.getSharedPreferences("qa_alpha4_widget_host", 0);
        prefs = app.getSharedPreferences("clock_widgets", 0);
        appearance = app.createDeviceProtectedStorageContext().getSharedPreferences("appearance", 0);
        manager = AppWidgetManager.getInstance(app);
        var type = Class.forName(PROVIDER, true, app.getClassLoader());
        render = type.getMethod("render", Context.class, int.class, int.class, int.class, boolean.class);
        configure = type.getMethod("configure", Context.class, int.class, int.class, boolean.class);
        seconds = type.getMethod("seconds", Context.class, int.class, int.class);
        style = type.getMethod("style", Context.class, int.class);
        root = resource("clock_widget_root");
        plate = resource("widget_dial_plate");
        clock = resource("widget_dial_clock");
        hour = resource("widget_digit_hour");
        minute = resource("widget_digit_minute");
        digital = resource("widget_digit_time");
    }

    private static void check(boolean ok, String why) { if (!ok) throw new AssertionError(why); }

    private int resource(String name) {
        int found = app.getResources().getIdentifier(name, "id", APP);
        check(found != 0, "Missing " + name);
        return found;
    }

    private <T> T main(Callable<T> code) throws Exception {
        FutureTask<T> task = new FutureTask<>(code);
        runner.runOnMainSync(task);
        return task.get();
    }

    private int boot() {
        return Settings.Global.getInt(app.getContentResolver(), Settings.Global.BOOT_COUNT, -1);
    }

    private static Bundle options(int width, int height) {
        var o = new Bundle();
        o.putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, width);
        o.putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, width);
        o.putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, height);
        o.putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, height);
        o.putInt(AppWidgetManager.OPTION_APPWIDGET_HOST_CATEGORY,
                android.appwidget.AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN);
        return o;
    }

    private void create(int count) throws Exception {
        check(marker.getAll().isEmpty(), "Finish previous widgetsAfter/widgetsClean first");
        int number = ThreadLocalRandom.current().nextInt(0x41000000, 0x4fffffff);
        host = main(() -> new AppWidgetHost(app, number));
        check(host.getAppWidgetIds().length == 0, "Host collision");
        check(marker.edit().putString("path", path).putInt("host", number)
                .putInt("pid", android.os.Process.myPid()).putInt("boot", boot())
                .putInt("count", count).commit(), "Cannot mark QA host");
        ids = new int[count];
        for (int i = 0; i < count; i++) {
            int id = host.allocateAppWidgetId();
            check(id > 0, "Invalid allocated widget ID");
            ids[i] = id;
            check(marker.edit().putInt("id" + i, id).commit(), "Save QA binding");
            boolean accepted;
            try {
                accepted = manager.bindAppWidgetIdIfAllowed(id, provider, options(180, 180));
            } catch (SecurityException unavailable) {
                accepted = false;
            }
            if (!accepted) {
                check(i == 0, "Binding failed after a partial grant");
                Shots.report("AppWidgetHost bind unavailable. Showing RemoteViews.apply in the QA window only");
                return;
            }
            check(owned(id), "Wrong provider after binding");
            configure(i, count == SECONDS_FACES.length ? SECONDS_FACES[i] : i);
        }
        bound = true;
        check(host.getAppWidgetIds().length == count, "Missing QA bindings");
    }

    private boolean owned(int id) {
        if (id <= 0 || Arrays.stream(host.getAppWidgetIds()).noneMatch(it -> it == id)) return false;
        var info = manager.getAppWidgetInfo(id);
        return info != null && provider.equals(info.provider);
    }

    private void recover() throws Exception {
        int number = marker.getInt("host", -1);
        int count = marker.getInt("count", -1);
        check(path.equals(marker.getString("path", null)) && number >= 0x41000000 && number < 0x4fffffff
                && (count == 2 || count == 5 || count == SECONDS_FACES.length), "No matching private QA widget host");
        host = main(() -> new AppWidgetHost(app, number));
        ids = new int[count];
        for (int i = 0; i < count; i++) ids[i] = marker.getInt("id" + i, 0);
    }

    private int style(int id) throws Exception { return (int) style.invoke(null, app, id); }

    private void configure(int index, int value) throws Exception {
        configure(index, value, false);
    }

    private boolean seconds(int index) throws Exception {
        return (boolean) seconds.invoke(null, app, ids[index], SECONDS_FACES[index]);
    }

    private void configure(int index, int value, boolean enable) throws Exception {
        check(main(() -> (boolean) configure.invoke(null, app, ids[index], value, enable)), "Cannot configure " + index);
        check(style(ids[index]) == value && prefs.contains(Integer.toString(ids[index])), "Style not saved");
    }

    private void open() throws Exception {
        activity = runner.startActivitySync(new Intent().setClassName(APP, APP + ".AboutActivity")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        main(() -> {
            if (activity.getActionBar() != null) activity.getActionBar().hide();
            activity.getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            var resources = activity.getResources();
            boolean dark = (resources.getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                    == Configuration.UI_MODE_NIGHT_YES;
            theme = dark ? "dark" : "light";
            scale = resources.getDisplayMetrics().density;
            stage = new FrameLayout(activity);
            stage.setBackgroundColor(dark ? 0xff14151e : 0xfff0eff7);
            activity.setContentView(stage);
            views = new View[ids.length];
            if (bound) host.startListening();
            for (int i = 0; i < ids.length; i++) {
                if (bound) {
                    var info = manager.getAppWidgetInfo(ids[i]);
                    check(info != null && provider.equals(info.provider), "Lost widget " + i);
                    views[i] = host.createView(activity, ids[i], info);
                } else {
                    views[i] = apply(activity, i, 180, 180);
                }
                stage.addView(views[i], new FrameLayout.LayoutParams(dp(180), dp(180), Gravity.CENTER));
            }
            return null;
        });
        runner.waitForIdleSync();
        for (int i=0; i<50 && !main(() -> activity.hasWindowFocus() && stage.getWidth()>0); i++)
            SystemClock.sleep(150);
        SystemClock.sleep(700);
    }

    private View apply(Context context, int which, int width, int height) throws Exception {
        var remote = (RemoteViews) render.invoke(null, context, which, width, height, false);
        return remote.apply(context, stage);
    }

    private int dp(int value) { return Math.round(value * scale); }

    private void place(int index, int x, int y, int width, int height) throws Exception {
        if (bound) {
            if (!preserveOptions) manager.updateAppWidgetOptions(ids[index], options(width, height));
        } else {
            stage.removeView(views[index]);
            views[index] = apply(activity, index, width, height);
            stage.addView(views[index]);
        }
        views[index].setVisibility(View.VISIBLE);
        var params = new FrameLayout.LayoutParams(dp(width), dp(height), Gravity.TOP | Gravity.START);
        params.leftMargin = x;
        params.topMargin = y;
        views[index].setLayoutParams(params);
    }

    private void layout(int selected) throws Exception {
        main(() -> {
            int w = stage.getWidth(), h = stage.getHeight();
            check(w > 0 && h > 0 && activity.hasWindowFocus(), "Host window not visible");
            if (selected >= 0) {
                for (View v : views) v.setVisibility(View.GONE);
                boolean wide = selected == 2 || selected == 3 || selected == 5;
                int width = Math.min(wide ? 300 : 256, (int) (w / scale) - 16);
                int height = Math.min(wide ? 142 : width, (int) (h / scale) - 16);
                place(selected, (w - dp(width)) / 2, (h - dp(height)) / 2, width, height);
            } else {
                int columns = w > h ? 3 : 2;
                int rows = (views.length + columns - 1) / columns;
                int dx = w / columns, dy = Math.min(h / rows, dx);
                int width = selected == -2 ? 92 : Math.min(196, (int) (dx / scale) - 6);
                int height = selected == -2 ? 48 : Math.min(196, (int) (dy / scale) - 6);
                for (int i = 0; i < views.length; i++) {
                    int x = dx * (i % columns) + (dx - dp(width)) / 2;
                    if (i == views.length - 1 && i % columns == 0) x = (w - dp(width)) / 2;
                    int y = (h - rows * dy) / 2 + dy * (i / columns) + (dy - dp(height)) / 2;
                    place(i, x, y, width, height);
                }
            }
            return null;
        });
        runner.waitForIdleSync();
        SystemClock.sleep(500);
    }

    private static boolean current(TextClock clock) {
        if (clock == null || !clock.isShown()) return false;
        CharSequence format = clock.is24HourModeEnabled() ? clock.getFormat24Hour() : clock.getFormat12Hour();
        String expected = format == null
                ? DateFormat.getTimeFormat(clock.getContext()).format(new java.util.Date())
                : DateFormat.format(format, System.currentTimeMillis()).toString();
        return expected.equals(clock.getText().toString());
    }

    private boolean loaded(int index, int expected) {
        View widget = views[index].findViewById(root);
        if (widget == null || !widget.isShown() || widget.getWidth() <= 0 || widget.getHeight() <= 0
                || !widget.hasOnClickListeners()) return false;
        if (expected == 2) return current(widget.findViewById(hour)) && current(widget.findViewById(minute));
        if (expected == 3) return current(widget.findViewById(digital));
        ImageView dial = widget.findViewById(plate);
        return dial != null && dial.getDrawable() != null && widget.findViewById(clock) instanceof AnalogClock;
    }

    private void await(int index, int expected) throws Exception {
        long end = SystemClock.elapsedRealtime() + 7000;
        while (!main(() -> loaded(index, expected))) {
            check(SystemClock.elapsedRealtime() < end, "Widget " + index + " missing style " + expected
                    + ", click, or current system time");
            SystemClock.sleep(150);
        }
        if (bound) check(style(ids[index]) == expected, "Wrong persisted style");
    }

    private Bitmap capture(int i) {
        View content = views[i].findViewById(root);
        var bmp = Bitmap.createBitmap(content.getWidth(), content.getHeight(), Bitmap.Config.ARGB_8888);
        content.draw(new Canvas(bmp));
        return bmp;
    }

    private void minuteBoundary() throws Exception {
        long boundary = (System.currentTimeMillis() / 60_000 + 1) * 60_000;
        if (boundary - System.currentTimeMillis() < 1500) boundary += 60_000;
        Shots.report("Waiting for natural minute change in the visible Alarmin widget host");
        SystemClock.sleep(Math.max(0, boundary - System.currentTimeMillis() - 1300));
        Bitmap[] before = main(() -> {
            Bitmap[] result = new Bitmap[views.length];
            for (int i = 0; i < views.length; i++) result[i] = capture(i);
            return result;
        });
        try {
            SystemClock.sleep(Math.max(0, boundary - System.currentTimeMillis() + 1600));
            for (int i = 0; i < views.length; i++) {
                await(i, i);
                int index = i;
                Bitmap after = main(() -> capture(index));
                check(!after.sameAs(before[i]), "No visible minute change " + STYLES[i]);
                after.recycle();
            }
        } finally {
            for (var image : before) image.recycle();
        }
    }

    private static boolean ours(AccessibilityNodeInfo node) {
        return node != null && APP.contentEquals(String.valueOf(node.getPackageName()));
    }

    private static AccessibilityNodeInfo find(AccessibilityNodeInfo node, String label) {
        if (!ours(node)) return null;
        if (node.isVisibleToUser() && (label.equals(String.valueOf(node.getText()))
                || label.equals(String.valueOf(node.getContentDescription())))) return node;
        for (int i = 0; i < node.getChildCount(); ++i) {
            var match = find(node.getChild(i), label);
            if (match != null) return match;
        }
        return null;
    }

    private void choose(String label) {
        var ui = runner.getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES);
        for (int i = 0; i < 50; i++) {
            if (Build.VERSION.SDK_INT >= 34) ui.clearCache();
            var active = ui.getRootInActiveWindow();
            if (ours(active) && Build.VERSION.SDK_INT < 34) active.refresh();
            var target = find(active, label);
            while (ours(target) && !target.isClickable()) target = target.getParent();
            if (ours(target) && target.isEnabled() && target.getWindowId() == active.getWindowId()
                    && target.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                runner.waitForIdleSync();
                SystemClock.sleep(250);
                return;
            }
            if (Build.VERSION.SDK_INT < 34 && i % 5 == 4) runner.announceHost(ui);
            SystemClock.sleep(140);
        }
        throw new AssertionError("Widget configuration action " + label);
    }

    private void picker() throws Exception {
        var picker = runner.startActivitySync(new Intent(AppWidgetManager.ACTION_APPWIDGET_CONFIGURE)
                .setClassName(APP, APP + ".expressive.ClockWidgetActivity")
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, ids[0]).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        try {
            runner.waitForIdleSync();
            var res = picker.getResources();
            String[] labels = res.getStringArray(res.getIdentifier("clock_widget_faces", "array", APP));
            check(labels.length == 8, "Expected eight configuration options");
            choose(labels[1]);
            Shots.show("alpha4-clock-" + theme + "-picker");
            choose(picker.getString(res.getIdentifier("clock_widget_apply", "string", APP)));
            for (int i = 0; i < 35 && !picker.isFinishing(); i++) SystemClock.sleep(100);
            check(picker.isFinishing() && style(ids[0]) == 1, "Picker did not apply Roman face");
        } finally {
            if (!picker.isFinishing()) runner.runOnMainSync(picker::finish);
        }
        runner.waitForIdleSync();
        SystemClock.sleep(450);
    }

    private void shot(String kind) {
        Shots.show("alpha4-seconds-" + theme + "-" + kind);
    }

    private static String label(int face) {
        return switch (face) {
            case 2 -> "Дополнительный барабан секунд";
            case 3 -> "Показывать секунды";
            default -> "Секундная стрелка";
        };
    }

    private void pickerSeconds(int index, boolean enabled) throws Exception {
        int face = SECONDS_FACES[index];
        check(style(ids[index]) == face && seconds(index) != enabled, "Initial setting for " + index);
        var picker = runner.startActivitySync(new Intent(AppWidgetManager.ACTION_APPWIDGET_CONFIGURE)
                .setClassName(APP, APP + ".expressive.ClockWidgetActivity")
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, ids[index]).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        try {
            var mode = new ModeProbe(runner, app);
            String key = label(face);
            var row = mode.await(key, false, true);
            check(row.isCheckable() && row.isChecked() != enabled, "Wrong initial seconds switch " + face);
            choose(key);
            row = mode.await(key, false, true);
            check(row.isCheckable() && row.isChecked() == enabled && seconds(index) != enabled,
                    "Seconds toggle must be preview-only until Apply " + face);
            if (enabled) shot("picker-" + STYLES[face]);
            choose(picker.getString(picker.getResources().getIdentifier("clock_widget_apply", "string", APP)));
            for (int i = 0; i < 50 && !picker.isFinishing(); i++) SystemClock.sleep(100);
            check(picker.isFinishing() && style(ids[index]) == face && seconds(index) == enabled,
                    "Seconds setting not saved for " + face);
        } finally {
            if (!picker.isFinishing()) runner.runOnMainSync(picker::finish);
        }
        runner.waitForIdleSync();
        SystemClock.sleep(450);
    }

    private void verifyBindings(boolean enabled) throws Exception {
        check(ids.length == SECONDS_FACES.length, "Expected six saved QA widgets");
        for (int i = 0; i < ids.length; ++i) {
            check(owned(ids[i]) && style(ids[i]) == SECONDS_FACES[i] && seconds(i) == (enabled && i != 5),
                    "Changed widget style, ownership or seconds setting " + i);
        }
    }

    // Compare the moving pixels in the hand's outer half with the two successive wall-clock rays.
    // This detects a moving but offset hand and does not rely on private AnalogClock fields.
    private static void hand(Bitmap a, Bitmap b, long wall, int index) {
        int w = a.getWidth(), h = a.getHeight(), side = Math.min(w, h);
        int[] old = new int[w * h], now = new int[w * h];
        a.getPixels(old, 0, w, 0, 0, w, h);
        b.getPixels(now, 0, w, 0, 0, w, h);
        double angle = ((wall / 1000) % 60 - .5) * Math.PI / 30;
        double sin = Math.sin(angle), cos = Math.cos(angle);
        int changed = 0, aligned = 0;
        for (int p = 0; p < old.length; p++) {
            int from = old[p], to = now[p];
            if (from == to) continue;
            // Ignore subpixel antialiasing of the hour and minute hands on newer hosts.
            int delta = Math.abs((from & 255) - (to & 255))
                    + Math.abs(((from >> 8) & 255) - ((to >> 8) & 255))
                    + Math.abs(((from >> 16) & 255) - ((to >> 16) & 255));
            if (delta < 90) continue;
            double x = p % w + .5 - w / 2., y = p / w + .5 - h / 2.;
            double radius = Math.hypot(x, y);
            if (radius < .22 * side || radius > .45 * side) continue;
            changed++;
            // A 12-degree sector allows a one-tick host delay or a sub-second sweep.
            if (x * sin - y * cos >= .978 * radius) aligned++;
        }
        check(aligned >= Math.max(8, side / 16) && aligned * 2 > changed,
                "Second hand " + index + " at " + wall / 1000 % 60 + "s: aligned " + aligned + "/" + changed);
    }

    private Bitmap[] readFrame(boolean enabled, long at) {
        check(activity.hasWindowFocus() && stage.isShown(), "Inactive widget window");
        if (Build.VERSION.SDK_INT < 31) {
            for (int i : new int[]{0, 1, 4}) {
                TextClock hand = views[i].findViewById(resource("widget_dial_second"));
                check((hand != null && hand.isShown()) == enabled, "Missing or unexpected hand " + i);
            }
        }
        int field = resource("widget_digit_seconds");
        for (int i : new int[]{2, 3, 5}) {
            TextClock digits = views[i].findViewById(field);
            if (!enabled || i == 5) check(digits == null || !digits.isShown(), "Unexpected seconds " + i);
            else {
                check(digits != null && digits.isShown() && digits.getWidth() > 0 && digits.getHeight() > 0,
                        "Missing seconds field " + i);
                String actual = digits.getText().toString();
                // Android 9 TextClock ticks on uptime boundaries and may lag real time by one tick.
                check(actual.equals(DateFormat.format("ss", at).toString())
                        || actual.equals(DateFormat.format("ss", at - 1000).toString()),
                        "Wrong seconds " + i + " " + actual + " at " + at / 1000 % 60);
                check(digits.getPaint().measureText(actual) <= digits.getWidth() + 1,
                        "Clipped seconds " + i);
            }
        }
        Bitmap[] result = new Bitmap[views.length];
        for (int i = 0; i < views.length; i++) result[i] = capture(i);
        return result;
    }

    private void sample(boolean enabled) throws Exception {
        // Stay in a single minute so the reference drum and all disabled faces remain unchanged.
        long now = System.currentTimeMillis();
        // Keep clear of both uptime and wall-clock second boundaries on older TextClock hosts.
        long phase = Build.VERSION.SDK_INT < 31 ? Math.floorMod(now - SystemClock.uptimeMillis(), 1000L) : 0;
        long offset = phase < 500 ? (1000 + phase) / 2 : phase / 2;
        long start = now / 1000 * 1000 + 1000 + offset;
        if (start % 60_000 > 56_000) start = (start / 60_000 + 1) * 60_000 + 1000 + offset;
        Bitmap[][] frames = new Bitmap[3][];
        try {
            for (int i = 0; i < frames.length; i++) {
                long target = start + i * 1000L;
                SystemClock.sleep(Math.max(0, target - System.currentTimeMillis()));
                frames[i] = main(() -> readFrame(enabled, System.currentTimeMillis()));
                check(System.currentTimeMillis() / 1000 == target / 1000, "Missed sampling window");
            }
            for (int i = 1; i < frames.length; ++i) {
                for (int j = 0; j < views.length; ++j) {
                    var before = frames[i-1][j];
                    var after = frames[i][j];
                    boolean ticking = enabled && j != 5;
                    check(ticking != before.sameAs(after), "Unexpected movement " + j + " seconds=" + ticking);
                    if (ticking && (j == 0 || j == 1 || j == 4)) hand(before, after, start + i * 1000L, j);
                }
            }
        } finally {
            for (var frame : frames) if (frame != null) for (var picture : frame) picture.recycle();
        }
        Shots.report("PASS 3 consecutive second samples " + theme + " enabled=" + enabled + " across six live bindings");
    }

    private void waitGrid(boolean enabled) throws Exception {
        verifyBindings(enabled);
        for (int i = 0; i < ids.length; ++i) await(i, SECONDS_FACES[i]);
    }

    private String secondsExercise() throws Exception {
        var snapshot = marker.edit().putBoolean("forced", true);
        for (String key : new String[]{"dial_theme", "drum_theme"})
            if (appearance.contains(key)) snapshot.putInt(key, appearance.getInt(key, 0));
        check(snapshot.commit(), "Cannot back up theme settings");
        open();
        for (int tone : new int[]{1, 2}) {
            check(appearance.edit().putInt("dial_theme", tone).putInt("drum_theme", tone).commit(),
                    "Cannot set widget face theme");
            theme = tone == 1 ? "light" : "dark";
            runner.runOnMainSync(() -> stage.setBackgroundColor(tone == 1 ? 0xfff0eff7 : 0xff14151e));
            // Only refresh our six bindings, leaving unrelated widget instances intact.
            for (int i = 0; i < ids.length; ++i) configure(i, SECONDS_FACES[i], false);
            testPalette();
        }
        return "PASS six bound widgets, light/dark dial and drum, switches on/off, simultaneous 3 analog + digital + 2 drums, resize and cleanup";
    }

    private void testPalette() throws Exception {
        layout(-1);
        waitGrid(false);
        sample(false);
        shot("off");
        for (int i = 0; i < 5; i++) pickerSeconds(i, true);
        waitGrid(true);
        sample(true);
        shot("on");
        for (int i = 0; i < ids.length; i++) {
            layout(i);
            await(i, SECONDS_FACES[i]);
            shot(i == 5 ? "mechanical-off" : STYLES[i]);
        }
        layout(-2);
        waitGrid(true);
        shot("minimum");
        layout(-1);
        waitGrid(true);
        sample(true);
        for (int i = 0; i < 5; i++) pickerSeconds(i, false);
        waitGrid(false);
        sample(false);
    }

    private String secondsPrepare() throws Exception {
        for (int i = 0; i < 5; i++) configure(i, SECONDS_FACES[i], true);
        open();
        layout(-1);
        waitGrid(true);
        sample(true);
        shot("before");
        return "PASS six seconds QA bindings saved. Run secondsAfter4 after reboot or secondsWake4 after wake, boot=" + boot();
    }

    private boolean onlyTestWidgets() {
        int[] actual = manager.getAppWidgetIds(provider), expected = ids.clone();
        Arrays.sort(actual);
        Arrays.sort(expected);
        return expected.length == 6 && Arrays.equals(expected, actual);
    }

    private AccessibilityNodeInfo drumRow(ModeProbe menu) {
        String title = "ID " + ids[2] + " · Механические часы";
        // Never dump labels from a list which could also contain personal widget IDs.
        for (int attempt = 0; attempt < 36; ++attempt) {
            var nodes = menu.nodes();
            var row = ModeProbe.find(nodes, title);
            if (ours(row)) {
                String description = row.getText() + " " + row.getContentDescription();
                check(description.contains("С секундами"), "Drum status not shown");
                while (ours(row) && !row.isClickable()) row = row.getParent();
                if (ours(row) && row.isEnabled()) return row;
            }
            if (attempt % 4 == 3) {
                for (var item : nodes) if (item.isScrollable()
                        && item.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)) break;
            }
            SystemClock.sleep(180);
        }
        throw new AssertionError("Missing test drum in widget settings");
    }

    private String secondsSettings() throws Exception {
        verifyBindings(true);
        var menu = new ModeProbe(runner, app);
        boolean modern = appearance.getBoolean("expressive", false);
        String shell = modern ? "expressive" : "classic";
        var restore = appearance.edit();
        if (appearance.contains("settings_advanced"))
            restore.putBoolean("settings_advanced", appearance.getBoolean("settings_advanced", false));
        else restore.remove("settings_advanced");
        String active = shell + "_selected";
        restore.putString(active, appearance.getString(active, null));
        var monitor = runner.addMonitor(APP + ".expressive.ClockWidgetActivity", null, false);
        Activity picker = null;
        try {
            check(appearance.edit().putBoolean("settings_advanced", true).commit(), "Advanced settings");
            activity = runner.startActivitySync(new Intent().setClassName(APP, APP
                    + (modern ? ".expressive.ExpressiveMainActivity" : ".settings.SettingsActivity"))
                    .putExtra("tab", 0).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
            runner.waitForIdleSync();
            if (modern) {
                menu.press("Дополнительно");
                menu.press("Настройки");
            }
            menu.press("Виджеты");
            boolean privateList = onlyTestWidgets();
            menu.press("Часы на рабочем столе");
            var target = drumRow(menu);
            if (privateList && onlyTestWidgets()) Shots.show("alpha4-seconds-settings-" + shell);
            check(target.performAction(AccessibilityNodeInfo.ACTION_CLICK), "Choose QA drum ID");
            picker = runner.waitForMonitorWithTimeout(monitor, 8000);
            check(picker != null && AppWidgetManager.ACTION_APPWIDGET_CONFIGURE.equals(picker.getIntent().getAction())
                    && picker.getIntent().getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, -1) == ids[2],
                    "Unexpected widget picker or ID");
            String key = label(2);
            check(menu.await(key, false, true).isChecked(), "Drum seconds not loaded");
            menu.press(key);
            check(!menu.await(key, false, true).isChecked(), "Drum preview still enabled");
            verifyBindings(true);
            menu.press(picker.getString(android.R.string.cancel));
            check(picker.isFinishing() || picker.isDestroyed(), "Picker not dismissed");
            menu.await("Часы на рабочем столе", false, true);
            verifyBindings(true);
            menu.back();
            menu.back();
            return "PASS " + shell + " widget settings, QA drum ID, seconds toggled then cancelled, all six bindings unchanged";
        } finally {
            runner.removeMonitor(monitor);
            try {
                if (picker != null && !picker.isFinishing()) runner.runOnMainSync(picker::finish);
                close();
            } finally { check(restore.commit(), "Cannot restore settings mode"); }
        }
    }

    private String secondsRestored(boolean reboot) throws Exception {
        int previous = marker.getInt("boot", -1);
        check(marker.getInt("pid", -1) != android.os.Process.myPid() && previous >= 0
                && (reboot ? boot() > previous : boot() == previous), "Wrong restart condition");
        verifyBindings(true);
        bound = true;
        open();
        // Keep the host options from the first process. No forced resize, configure or refresh.
        preserveOptions = true;
        layout(-1);
        waitGrid(true);
        sample(true);
        shot(reboot ? "reboot" : "wake");
        return "PASS six existing widget bindings and seconds after " + (reboot ? "reboot" : "same-boot host restart");
    }

    private void click() throws Exception {
        boolean modern = app.createDeviceProtectedStorageContext().getSharedPreferences("appearance", 0)
                .getBoolean("expressive", false);
        var monitor = runner.addMonitor(APP + (modern ? ".expressive.ExpressiveMainActivity" : ".MainActivity"),
                null, false);
        try {
            check(main(() -> views[0].findViewById(root).performClick()), "Root not clickable");
            var launched = runner.waitForMonitorWithTimeout(monitor, 9000);
            check(launched != null && APP.equals(launched.getPackageName()), "Clock did not route to Alarmin");
            runner.runOnMainSync(launched::finish);
        } finally {
            runner.removeMonitor(monitor);
        }
    }

    private void close() throws Exception {
        main(() -> {
            if (bound && host != null) host.stopListening();
            if (activity != null && !activity.isDestroyed()) activity.finish();
            return null;
        });
        runner.waitForIdleSync();
    }

    private void cleanup() throws Exception {
        check(path.equals(marker.getString("path", null)), "No marked QA host for cleanup");
        if (marker.getBoolean("forced", false)) {
            var restore = appearance.edit();
            for (String key : new String[]{"dial_theme", "drum_theme"}) {
                if (marker.contains(key)) restore.putInt(key, marker.getInt(key, 0));
                else restore.remove(key);
            }
            check(restore.commit() && marker.edit().remove("forced").commit(), "Cannot restore widget theme");
        }
        for (int id : ids) {
            if (id <= 0) continue;
            if (Arrays.stream(host.getAppWidgetIds()).anyMatch(value -> value == id)) {
                var info = manager.getAppWidgetInfo(id);
                check(info == null || provider.equals(info.provider), "Refuse to delete another provider");
                host.deleteAppWidgetId(id);
            }
        }
        check(host.getAppWidgetIds().length == 0, "Unrecognized widget IDs on QA host");
        host.deleteHost();
        for (int id : ids) {
            if (id <= 0) continue;
            String key = Integer.toString(id);
            for (int i = 0; i < 80 && (prefs.contains(key) || prefs.contains("seconds_" + key)); i++)
                SystemClock.sleep(100);
            check(!prefs.contains(key) && !prefs.contains("seconds_" + key) && style(id) == -1,
                    "Widget preferences not released: " + id);
        }
        check(marker.edit().clear().commit(), "Cannot clear widget test marker");
    }

    private String exercise() throws Exception {
        open();
        for (int i = 0; i < 5; i++) {
            layout(i);
            await(i, i);
            Shots.show("alpha4-clock-" + theme + "-" + STYLES[i]);
        }
        layout(-2);
        for (int i = 0; i < views.length; i++) await(i, i);
        Shots.show("alpha4-clock-" + theme + "-minimum");
        layout(-1);
        for (int i = 0; i < views.length; i++) await(i, i);
        if (bound) {
            picker();
            configure(0, 3);
            await(0, 3);
            for (int i = 1; i < views.length; i++) await(i, i);
            configure(0, 0);
            await(0, 0);
        }
        Shots.show("alpha4-clock-" + theme + "-grid");
        minuteBoundary();
        click();
        return bound ? "PASS AppWidgetHost: 5 bound instances, minimum and larger sizes, picker, independent reconfigure, live minute, click, cleanup"
                : "PARTIAL RemoteViews.apply: 5 styles, resize, live minute and click. Binding unavailable";
    }

    private String after() throws Exception {
        check(ids.length == 2 && marker.getInt("pid", -1) != android.os.Process.myPid(), "Expected host restart");
        for (int i = 0; i < ids.length; i++) check(owned(ids[i]) && style(ids[i]) == i, "Lost binding #" + i);
        bound = true;
        open();
        // Inspect restored remote content before sending any resize/configuration commands.
        await(0, 0);
        await(1, 1);
        layout(-1);
        await(0, 0);
        await(1, 1);
        Shots.show("alpha4-clock-" + theme + "-restored");
        int from = marker.getInt("boot", -1), now = boot();
        return "PASS two saved bindings, styles, rendering and deletion after "
                + (from >= 0 && now > from ? "reboot " + from + " -> " + now : "process restart only");
    }

    static String run(ProbeRunner runner, Context app, String test) throws Exception {
        var probe = new WidgetProbe(runner, app);
        boolean pending = false;
        boolean begin = test.equals("widgets4") || test.equals("widgetsBoot")
                || test.equals("seconds4") || test.equals("secondsBoot4");
        if (!begin) probe.recover();
        else check(probe.marker.getAll().isEmpty(), "Existing widget test. Run widgetsClean");
        // This intermediate check must retain all six binding IDs even when a UI assertion fails.
        if (test.equals("secondsSettings4")) return probe.secondsSettings();
        try {
            if (test.equals("widgetsClean") || test.equals("secondsClean4")) return "PASS cleaned QA widget host";
            if (test.startsWith("seconds")) {
                if (!begin) return probe.secondsRestored(test.equals("secondsAfter4"));
                probe.create(SECONDS_FACES.length);
                check(probe.bound, "Seconds test requires a real grant for six widgets");
                if (test.equals("seconds4")) return probe.secondsExercise();
                String message = probe.secondsPrepare();
                pending = true;
                return message;
            }
            if (test.equals("widgetsAfter")) return probe.after();
            if (test.equals("widgets4")) {
                probe.create(5);
                return probe.exercise();
            }
            check(test.equals("widgetsBoot"), "Unexpected case");
            probe.create(2);
            if (!probe.bound) return "SKIP no binding grant, no reboot instances left";
            probe.open();
            probe.layout(-1);
            probe.await(0, 0);
            probe.await(1, 1);
            pending = true;
            return "PASS two configured QA instances for widgetsAfter, boot=" + probe.boot();
        } finally {
            try { probe.close(); }
            finally {
                if (!pending && probe.ids != null && probe.marker.contains("host")) probe.cleanup();
            }
        }
    }
}
