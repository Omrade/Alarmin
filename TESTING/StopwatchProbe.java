package com.omrade.alarmin.qa;

import android.app.Activity;
import android.app.UiAutomation;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.SystemClock;
import android.view.accessibility.AccessibilityNodeInfo;
import java.util.Locale;

/** Two real instrumentation processes. Keep the prior stopwatch in the same atomic preferences edit. */
public final class StopwatchProbe {
    private static final String APP = "com.omrade.alarmin";
    private static final String MARKER = "qa_watch4_path";
    private static final String RUN_ID = "qa_watch4_run_id";
    private static final String ORIGINAL = "qa_watch4_original";
    private static final String PID = "qa_watch4_pid";
    private static final String SAVED = "qa_watch4_saved";
    private final ProbeRunner runner;
    private final Context app;
    private final SharedPreferences prefs;
    private final UiAutomation ui;
    private final String path;
    private Activity activity;

    private StopwatchProbe(ProbeRunner runner, Context app) {
        this.app = app;
        this.runner = runner;
        path = app.getSharedPreferences("qa_alpha_3_update_work", 0).getString("path", "");
        var db = app.getSharedPreferences("database", 0);
        check(APP.equals(app.getPackageName()) && db.getBoolean("custom_enabled", false)
                && path.startsWith(app.getFilesDir() + "/alarmin-qa3-")
                && path.equals(db.getString("custom_folder", null)), "Isolated stopwatch session required");
        prefs = app.getSharedPreferences("alarmin_stopwatch", 0);
        ui = runner.getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES);
    }

    private static void check(boolean ok, String why) { if (!ok) throw new AssertionError(why); }

    private String text(String key, Object... args) {
        int id = app.getResources().getIdentifier("stopwatch_" + key, "string", APP);
        return app.getString(id, args);
    }

    private static boolean ours(AccessibilityNodeInfo node) {
        return node != null && APP.contentEquals(String.valueOf(node.getPackageName()));
    }

    private static AccessibilityNodeInfo find(AccessibilityNodeInfo node, String label, boolean action) {
        if (!ours(node)) return null;
        if (node.isVisibleToUser() && (label.equals(String.valueOf(node.getText()))
                || label.equals(String.valueOf(node.getContentDescription())))) {
            if (!action) return node;
            for (var candidate = node; ours(candidate); candidate = candidate.getParent()) {
                if (candidate.isEnabled() && (candidate.isClickable() || candidate.getActionList()
                        .contains(AccessibilityNodeInfo.AccessibilityAction.ACTION_CLICK))) return candidate;
            }
        }
        for (int i = 0; i < node.getChildCount(); ++i) {
            var match = find(node.getChild(i), label, action);
            if (match != null) return match;
        }
        return null;
    }

    private void expect(String label) { waitFor(label, false); }

    private AccessibilityNodeInfo waitFor(String label, boolean action) {
        long end = SystemClock.elapsedRealtime() + 8500;
        int n = 0;
        do {
            if (Build.VERSION.SDK_INT >= 34) ui.clearCache();
            var root = ui.getRootInActiveWindow();
            if (ours(root) && Build.VERSION.SDK_INT < 34) root.refresh();
            var node = find(root, label, action);
            if (node != null) return node;
            if (Build.VERSION.SDK_INT < 34 && ++n % 5 == 0) runner.announceHost(ui);
            SystemClock.sleep(120);
        } while (SystemClock.elapsedRealtime() < end);
        throw new AssertionError("Stopwatch label: " + label);
    }

    private void click(String key) {
        var node = waitFor(text(key), true);
        var root = ui.getRootInActiveWindow();
        check(ours(root) && ours(node) && node.getWindowId() == root.getWindowId() && node.isEnabled()
                && node.performAction(AccessibilityNodeInfo.ACTION_CLICK), "Stopwatch action " + key);
        runner.waitForIdleSync();
        SystemClock.sleep(230);
    }

    private void launch(String action) {
        activity = runner.startActivitySync(new Intent().setClassName(APP, APP + ".expressive.ClockToolsActivity")
                .putExtra("tool", "stopwatch").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        runner.waitForIdleSync();
        expect(text(action));
    }

    private void close() {
        if (activity == null) return;
        runner.runOnMainSync(activity::finish);
        runner.waitForIdleSync();
        for (int i = 0; i < 30 && !activity.isDestroyed(); ++i) SystemClock.sleep(100);
        check(activity.isDestroyed(), "Stopwatch did not close");
        activity = null;
    }

    private String raw() { return prefs.getString("state", ""); }

    private long[] state(boolean running, int laps) {
        String[] parts = raw().split(":");
        check(parts.length == 4 + laps && parts[0].equals("1"), "Stopwatch lap count " + laps);
        long[] result = new long[parts.length];
        for (int i = 1; i < parts.length; ++i) result[i] = Long.parseLong(parts[i]);
        check((result[2] >= 0) == running, "Stopwatch running=" + running);
        return result;
    }

    private static String time(long millis) {
        return (millis < 3600000 ? "" : millis / 3600000 + ":") + String.format(Locale.ROOT,
                "%02d:%02d.%03d", millis / 60000 % 60, millis / 1000 % 60, millis % 1000);
    }

    private static void elapsed(long[] start, long earliest, long[] stop) {
        long instant = stop[1] - start[1] + start[2];
        check(earliest <= instant && instant <= SystemClock.elapsedRealtime(), "Monotonic time mismatch");
    }

    private String prepare() {
        launch("start");
        expect(time(0));
        long before = SystemClock.elapsedRealtime();
        click("start");
        var first = state(true, 0);
        check(first[1] == 0 && first[2] >= before && first[2] <= SystemClock.elapsedRealtime(), "Start anchor");
        before = SystemClock.elapsedRealtime();
        click("lap");
        var lap = state(true, 1);
        elapsed(first, before, lap);
        check(lap[1] == lap[4] && lap[4] > 0, "First lap");
        before = SystemClock.elapsedRealtime();
        click("pause");
        var paused = state(false, 1);
        elapsed(first, before, paused);
        String snapshot = raw();
        close();
        SystemClock.sleep(500);
        launch("resume");
        expect(time(paused[1]));
        check(snapshot.equals(raw()), "Pause did not survive reopen");
        before = SystemClock.elapsedRealtime();
        click("resume");
        var resumed = state(true, 1);
        check(resumed[1] == paused[1] && resumed[2] >= before, "Pause interval leaked into total");
        before = SystemClock.elapsedRealtime();
        click("lap");
        var second = state(true, 2);
        elapsed(resumed, before, second);
        check(second[4] == lap[4] && second[5] == second[1] && second[5] > paused[1], "Second lap");
        close();
        state(true, 2);
        check(prefs.edit().putString(SAVED, raw()).commit(), "Persist running test checkpoint");
        return "PASS stopwatch start/laps/pause/reopen/resume. Run watch4Resume before leaving isolation";
    }

    private String verify() {
        check(prefs.getInt(PID, -1) != android.os.Process.myPid(), "Expected a new instrumentation process");
        check(raw().equals(prefs.getString(SAVED, null)), "Running stopwatch lost at process restart");
        var saved = state(true, 2);
        launch("pause");
        long before = SystemClock.elapsedRealtime();
        click("pause");
        var paused = state(false, 2);
        elapsed(saved, before, paused);
        check(paused[1] > saved[1] && paused[4] == saved[4] && paused[5] == saved[5], "Restored laps");
        expect(time(paused[1]));
        expect(text("result", 2, time(paused[5] - paused[4]), time(paused[5])));
        expect(text("result", 1, time(paused[4]), time(paused[4])));
        var shell = app.createDeviceProtectedStorageContext().getSharedPreferences("appearance", 0);
        Shots.show("alpha4-stopwatch-" + (shell.getBoolean("expressive", false) ? "expressive" : "classic"));
        click("reset");
        check(state(false, 0)[1] == 0, "Reset total");
        expect(text("start"));
        expect(time(0));
        return "PASS stopwatch process restart, +" + (paused[1] - saved[1]) + " ms, lap splits, reset";
    }

    private void restore() {
        check(path.equals(prefs.getString(MARKER, null)), "Stopwatch QA marker");
        check(prefs.edit().putString("state", prefs.getString(ORIGINAL, null))
                .putString("run_id", prefs.getString(RUN_ID, null)).remove(RUN_ID)
                .remove(ORIGINAL).remove(MARKER).remove(PID).remove(SAVED).commit(), "Restore prior stopwatch");
    }

    static String run(ProbeRunner runner, Context app, String test) {
        var watch = new StopwatchProbe(runner, app);
        boolean begin = test.equals("watch4");
        if (begin) {
            check(!watch.prefs.contains(MARKER), "Pending run. Use watch4Resume or watch4Clean");
            check(watch.prefs.edit().putString(MARKER, watch.path).putString(ORIGINAL, watch.prefs.getString("state", null))
                    .putString(RUN_ID, watch.prefs.getString("run_id", null)).remove("run_id")
                    .putInt(PID, android.os.Process.myPid()).remove("state").commit(), "Isolate stopwatch");
        } else {
            check(watch.path.equals(watch.prefs.getString(MARKER, null)), "Missing stopwatch QA marker");
        }
        boolean pending = false;
        try {
            if (test.equals("watch4Clean")) return "PASS stopwatch cleanup";
            String result = begin ? watch.prepare() : watch.verify();
            pending = begin;
            return result;
        } finally {
            try { watch.close(); } finally { if (!pending) watch.restore(); }
        }
    }
}
