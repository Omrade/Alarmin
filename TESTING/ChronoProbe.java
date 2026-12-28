package com.omrade.alarmin.qa;

import android.app.Activity;
import android.app.UiAutomation;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Build;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityNodeInfo;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.FutureTask;

/** Run once per shell, in isolation. Never switch launchers or change any other tool's style. */
public final class ChronoProbe {
    private static final String APP = "com.omrade.alarmin";
    private static final String[] NAMES = {"modern", "classic", "roman", "wheel", "drum"};
    private final ProbeRunner runner;
    private final Context app;
    private final UiAutomation ui;
    private final SharedPreferences appearance, timer, watch;
    private final Class<?> engine;
    private final String shell;
    private final String[] labels;
    private Activity activity;
    private String tool;
    private String token;

    private ChronoProbe(ProbeRunner runner, Context app) throws Exception {
        this.app = app;
        this.runner = runner;
        var path = app.getSharedPreferences("qa_alpha_3_update_work", 0).getString("path", "");
        var db = app.getSharedPreferences("database", 0);
        check(APP.equals(app.getPackageName()) && db.getBoolean("custom_enabled", false)
                && path.startsWith(app.getFilesDir() + "/alarmin-qa3-")
                && path.equals(db.getString("custom_folder", null)), "Isolated chrono session required");
        var device = app.createDeviceProtectedStorageContext();
        appearance = device.getSharedPreferences("appearance", 0);
        timer = device.getSharedPreferences("alarm_timer", 0);
        watch = app.getSharedPreferences("alarmin_stopwatch", 0);
        shell = appearance.getBoolean("expressive", false) ? "expressive" : "classic";
        engine = Class.forName(APP + ".clock.TimerEngine", true, app.getClassLoader());
        labels = app.getResources().getStringArray(app.getResources().getIdentifier("chrono_styles", "array", APP));
        check(labels.length == 5, "Expected five styles");
        ui = runner.getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES);
    }

    private static void check(boolean ok, String why) { if (!ok) throw new AssertionError(why); }

    private String text(String key, Object... args) {
        return app.getString(app.getResources().getIdentifier(key, "string", APP), args);
    }

    private static boolean ours(AccessibilityNodeInfo node) {
        return node != null && APP.contentEquals(String.valueOf(node.getPackageName()));
    }

    private static void collect(AccessibilityNodeInfo node, List<AccessibilityNodeInfo> result) {
        if (!ours(node)) return;
        if (node.isVisibleToUser()) result.add(node);
        for (int i = 0; i < node.getChildCount(); ++i) collect(node.getChild(i), result);
    }

    private List<AccessibilityNodeInfo> nodes() {
        if (Build.VERSION.SDK_INT >= 34) ui.clearCache();
        var root = ui.getRootInActiveWindow();
        if (ours(root) && Build.VERSION.SDK_INT < 34) root.refresh();
        var all = new ArrayList<AccessibilityNodeInfo>();
        collect(root, all);
        return all;
    }

    private static boolean matches(String label, CharSequence content) {
        if (content == null) return false;
        String value = content.toString();
        return value.equals(label) || value.startsWith(label + ", ") || value.endsWith(", " + label);
    }

    private static void scroll(List<AccessibilityNodeInfo> all, boolean up) {
        for (var n : all) if (n.isScrollable() && n.performAction(up ?
                AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD : AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)) {
            SystemClock.sleep(300);
            return;
        }
    }

    private void await(String label, boolean click, boolean up) {
        long end = SystemClock.elapsedRealtime() + 8500;
        for (int attempt = 0; SystemClock.elapsedRealtime() < end; attempt++) {
            var all = nodes();
            for (var node : all) {
                if (!matches(label, node.getText()) && !matches(label, node.getContentDescription())) continue;
                if (!click) return;
                while (ours(node) && !node.isClickable()) node = node.getParent();
                if (ours(node) && node.isEnabled() && node.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                    runner.waitForIdleSync();
                    SystemClock.sleep(250);
                    return;
                }
            }
            if (attempt % 4 == 3) {
                if (all.isEmpty()) runner.announceHost(ui);
                else scroll(all, up);
            }
            SystemClock.sleep(130);
        }
        throw new AssertionError("Missing " + tool + " action or reading " + label);
    }

    private void open() {
        activity = runner.startActivitySync(new Intent().setClassName(APP, APP + ".expressive.ClockToolsActivity")
                .putExtra("tool", tool).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        runner.runOnMainSync(() -> activity.getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON));
        runner.waitForIdleSync();
        await(text("chrono_style"), false, true);
    }

    private void close() {
        if (activity == null) return;
        runner.runOnMainSync(activity::finish);
        runner.waitForIdleSync();
        for (int i = 0; i < 30 && !activity.isDestroyed(); i++) SystemClock.sleep(100);
        check(activity.isDestroyed(), "Clock session did not finish");
        activity = null;
    }

    static View findFace(View view) {
        if ("ChronoFace".equals(view.getClass().getSimpleName()) && view.isAttachedToWindow()
                && view.getWidth() > 0 && view.getHeight() > 0) return view;
        if (view instanceof ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) {
                View face = findFace(group.getChildAt(i));
                if (face != null) return face;
            }
        }
        return null;
    }

    private String key() { return shell + "_" + tool + "_style"; }

    private Bitmap frame() throws Exception {
        FutureTask<Bitmap> task = new FutureTask<>(() -> {
            View face = findFace(activity.getWindow().getDecorView());
            check(face != null && face.isShown(), "No live duration view");
            Bitmap image = Bitmap.createBitmap(face.getWidth(), face.getHeight(), Bitmap.Config.ARGB_8888);
            face.draw(new Canvas(image));
            return image;
        });
        runner.runOnMainSync(task);
        return task.get();
    }

    private void captureRunning(int style, String name) throws Exception {
        if (style == 0) {
            Shots.show(name);
            return;
        }
        Bitmap first = frame();
        try {
            long until = SystemClock.elapsedRealtime() + 1350;
            Shots.show(name);
            SystemClock.sleep(Math.max(0, until - SystemClock.elapsedRealtime()));
            Bitmap next = frame();
            try { check(!first.sameAs(next), "Static running face " + name); }
            finally { next.recycle(); }
        } finally { first.recycle(); }
    }

    private void face(int style) throws Exception {
        long end = SystemClock.elapsedRealtime() + 5500;
        do {
            FutureTask<Boolean> shown = new FutureTask<>(() -> {
                View window = activity.getWindow().getDecorView();
                View face = findFace(window);
                return style == 0 ? face == null : face != null && face.isShown()
                        && face.getWidth() <= window.getWidth() && face.getHeight() <= window.getHeight();
            });
            runner.runOnMainSync(shown);
            if (appearance.getInt(key(), 0) == style && shown.get()) return;
            SystemClock.sleep(170);
        } while (SystemClock.elapsedRealtime() < end);
        throw new AssertionError("Missing or oversized " + key() + " face " + style);
    }

    /** Return the run's fixed origin/deadline, or the exact frozen value in milliseconds. */
    private long anchor(boolean running) {
        if ("timer".equals(tool)) {
            check(timer.getInt("phase", 0) == (running ? 1 : 2), "Timer phase changed");
            return timer.getLong(running ? "elapsed" : "interval", -1);
        }
        String[] parts = watch.getString("state", "").split(":");
        check(parts.length == 4 && "1".equals(parts[0]), "Unexpected stopwatch state");
        long position = Long.parseLong(parts[1]);
        long start = Long.parseLong(parts[2]);
        check((start >= 0) == running, "Stopwatch phase changed");
        return running ? start - position : position;
    }

    private void frozen(long ms) {
        if ("timer".equals(tool)) {
            long seconds = (ms + 999) / 1000;
            await(text("timer_reading", seconds / 3600, seconds / 60 % 60, seconds % 60), false, true);
        } else {
            String hours = ms < 3600000 ? "" : ms / 3600000 + ":";
            await(hours + String.format(Locale.ROOT, "%02d:%02d.%03d",
                    ms / 60000 % 60, ms / 1000 % 60, ms % 1000), false, true);
        }
        check(anchor(false) == ms, "Pause advanced after changing style");
    }

    private void exercise() throws Exception {
        String key = key();
        boolean existed = appearance.contains(key);
        int prior = appearance.getInt(key, 0);
        try {
            open();
            if ("stopwatch".equals(tool)) await(text("stopwatch_resume"), true, false);
            for (int style : new int[]{1, 2, 3, 4, 0}) {
                long before = anchor(true);
                await(text("chrono_style"), true, true);
                await(labels[style], true, false);
                face(style);
                check(anchor(true) == before, "Style changed running clock anchor");
                String name = "alpha4-chrono-" + shell + "-" + tool + "-" + NAMES[style];
                captureRunning(style, name);
                await(text(tool + "_pause"), true, false);
                long paused = anchor(false);
                check(paused > 0, "Empty paused time");
                face(style);
                frozen(paused);
                close();
                open();
                face(style);
                frozen(paused);
                if (style == 4) Shots.show(name + "-paused");
                if (style != 0) {
                    await(text(tool + "_resume"), true, false);
                    if ("timer".equals(tool)) token = timer.getString("token", null);
                    anchor(true);
                }
            }
        } finally {
            try { close(); }
            finally {
                var edit = appearance.edit();
                if (existed) edit.putInt(key, prior); else edit.remove(key);
                check(edit.commit(), "Cannot restore style " + key);
            }
        }
    }

    private void timer() throws Exception {
        check(app.getSharedPreferences("qa_alpha4_timer", 0).getAll().isEmpty()
                && timer.getAll().keySet().stream().allMatch("duration"::equals), "Timer not idle");
        long oldDuration = timer.getLong("duration", -1);
        var start = engine.getMethod("start", Context.class, long.class);
        check(Boolean.TRUE.equals(start.invoke(null, app, 13_646_000L)), "Start QA countdown");
        token = timer.getString("token", null);
        tool = "timer";
        try {
            exercise();
        } finally {
            check(token != null && token.equals(timer.getString("token", null)), "Refuse to reset another timer");
            var reset = engine.getMethod("reset", Context.class, String.class);
            check(Boolean.TRUE.equals(reset.invoke(null, app, token)), "Reset QA countdown");
            var edit = timer.edit();
            if (oldDuration < 0) edit.remove("duration"); else edit.putLong("duration", oldDuration);
            check(edit.commit(), "Restore prior duration");
        }
    }

    private void stopwatch() throws Exception {
        check(!watch.contains("qa_watch4_path"), "Pending stopwatch QA session");
        String prior = watch.getString("state", null), runId = watch.getString("run_id", null);
        check(prior == null || "1:0:-1:-1".equals(prior), "Stopwatch not idle");
        // Seed a nonzero paused reading so overlapping hands at 12 cannot hide dial artwork.
        check(watch.edit().remove("run_id").putString("state", "1:4384237:-1:-1").commit(), "Seed test reading");
        tool = "stopwatch";
        var restore = appearance.edit();
        if (appearance.contains("stopwatch_digits"))
            restore.putBoolean("stopwatch_digits", appearance.getBoolean("stopwatch_digits", true));
        else restore.remove("stopwatch_digits");
        try {
            check(appearance.edit().putBoolean("stopwatch_digits", true).commit(), "Expose exact time");
            exercise();
        } finally {
            check(watch.edit().putString("state", prior).putString("run_id", runId).commit()
                    && restore.commit(), "Restore stopwatch");
        }
    }

    static String run(ProbeRunner runner, Context app) throws Exception {
        var probe = new ChronoProbe(runner, app);
        probe.timer();
        probe.stopwatch();
        return "PASS " + probe.shell + ": timer and stopwatch, five styles, pause, reopen, exact readings, resume";
    }
}
