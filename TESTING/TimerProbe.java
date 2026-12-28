package com.omrade.alarmin.qa;

import android.app.Activity;
import android.app.Notification;
import android.app.NotificationManager;
import android.app.UiAutomation;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.service.notification.StatusBarNotification;
import android.view.accessibility.AccessibilityNodeInfo;

import java.util.ArrayList;
import java.util.List;

/** Only the isolated QA work area and an idle timer. Never clear another active countdown. */
public final class TimerProbe {
    private static final String APP = "com.omrade.alarmin";
    private final ProbeRunner runner;
    private final Context app;
    private final SharedPreferences timer, marker;
    private final String path;
    private final UiAutomation ui;
    private Activity activity;

    private TimerProbe(ProbeRunner runner, Context app) {
        this.app = app;
        this.runner = runner;
        path = app.getSharedPreferences("qa_alpha_3_update_work", 0).getString("path", "");
        var db = app.getSharedPreferences("database", 0);
        check(APP.equals(app.getPackageName()) && db.getBoolean("custom_enabled", false)
                && path.startsWith(app.getFilesDir() + "/alarmin-qa3-")
                && path.equals(db.getString("custom_folder", null)), "Isolated timer session required");
        timer = app.createDeviceProtectedStorageContext().getSharedPreferences("alarm_timer", 0);
        marker = app.getSharedPreferences("qa_alpha4_timer", 0);
        ui = runner.getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES);
    }

    private static void check(boolean ok, String why) { if (!ok) throw new AssertionError(why); }
    private int phase() { return timer.getInt("phase", 0); }
    private String token() { return timer.getString("token", ""); }

    private String label(String key) {
        return app.getString(app.getResources().getIdentifier("timer_" + key, "string", APP));
    }

    private static boolean ours(AccessibilityNodeInfo node) {
        return node != null && APP.contentEquals(String.valueOf(node.getPackageName()));
    }

    private static void collect(AccessibilityNodeInfo node, String label, List<AccessibilityNodeInfo> result) {
        if (!ours(node)) return;
        if (node.isVisibleToUser() && (label == null ? node.isEditable()
                : label.equals(String.valueOf(node.getText())) || label.equals(String.valueOf(node.getContentDescription())))) {
            result.add(node);
        }
        for (int i = 0; i < node.getChildCount(); i++) collect(node.getChild(i), label, result);
    }

    private AccessibilityNodeInfo find(String key, int index) {
        long end = SystemClock.elapsedRealtime() + 8500;
        String label = key == null ? null : label(key);
        for (int i = 0; SystemClock.elapsedRealtime() < end; i++) {
            if (Build.VERSION.SDK_INT >= 34) ui.clearCache();
            var root = ui.getRootInActiveWindow();
            if (ours(root) && Build.VERSION.SDK_INT < 34) root.refresh();
            var result = new ArrayList<AccessibilityNodeInfo>();
            collect(root, label, result);
            if (result.size() > index) return result.get(index);
            if (Build.VERSION.SDK_INT < 34 && i % 5 == 4) runner.announceHost(ui);
            SystemClock.sleep(120);
        }
        throw new AssertionError("Timer missing " + key + "/" + index);
    }

    private void click(String key) {
        var node = find(key, 0);
        while (ours(node) && !node.isClickable()) node = node.getParent();
        var root = ui.getRootInActiveWindow();
        check(ours(root) && ours(node) && root.getWindowId() == node.getWindowId() && node.isEnabled()
                && node.performAction(AccessibilityNodeInfo.ACTION_CLICK), "Timer button " + key);
        runner.waitForIdleSync();
        SystemClock.sleep(250);
    }

    private void enter(int index, String value) {
        var args = new Bundle();
        args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, value);
        check(find(null, index).performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args), "Timer field " + index);
        runner.waitForIdleSync();
        SystemClock.sleep(180);
    }

    private void open(String key) {
        activity = runner.startActivitySync(new Intent().setClassName(APP, APP + ".expressive.ClockToolsActivity")
                .putExtra("tool", "timer").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        runner.waitForIdleSync();
        find(key, 0);
    }

    private void close() {
        if (activity == null) return;
        runner.runOnMainSync(activity::finish);
        runner.waitForIdleSync();
        for (int i = 0; i < 30 && !activity.isDestroyed(); i++) SystemClock.sleep(100);
        check(activity.isDestroyed(), "Timer did not close");
        activity = null;
    }

    private void track(long duration) {
        check(phase() == 1 && !token().isEmpty() && timer.getLong("duration", -1) == duration,
                "Timer did not start or persisted another duration");
        check(marker.edit().putString("token", token()).commit(), "Timer QA ownership");
    }

    private StatusBarNotification card() {
        StatusBarNotification found = null;
        for (var n : app.getSystemService(NotificationManager.class).getActiveNotifications()) {
            if (!"timer_signal".equals(n.getNotification().getChannelId())) continue;
            check(found == null, "Duplicate timer card");
            found = n;
        }
        return found;
    }

    private void replay(String token) {
        app.sendBroadcast(new Intent(APP + ".TIMER_EXPIRE").setClassName(APP, APP + ".clock.TimerReceiver")
                .setData(Uri.parse("alarmin://timer/" + token)));
        SystemClock.sleep(550);
    }

    private String delivery() throws Exception {
        String run = marker.getString("token", "");
        check(!run.isEmpty() && run.equals(token()), "Lost timer state");
        long due = timer.getLong("elapsed", 0);
        long now = SystemClock.elapsedRealtime();
        check(due > 0 && due <= now + 31_000, "Timer deadline out of bounds");
        while (SystemClock.elapsedRealtime() <= due + 45_000 && card() == null) SystemClock.sleep(150);
        long late = SystemClock.elapsedRealtime() - due;
        var posted = card();
        check(phase() == 3 && posted != null && late >= 0, "Timer background expiry/notification");
        var notification = posted.getNotification();
        Shots.icon(app, notification, "timer");
        check((notification.flags & Notification.FLAG_FOREGROUND_SERVICE) != 0
                && notification.actions != null && notification.actions.length == 1
                && label("stop").contentEquals(notification.actions[0].title)
                && notification.contentIntent != null, "Timer service or Stop command");
        SystemClock.sleep(900);
        replay(run);
        var second = card();
        check(phase() == 3 && second != null && second.getPostTime() == posted.getPostTime(),
                "Repeated timer delivery");
        notification.actions[0].actionIntent.send();
        for (int i = 0; i < 50 && (phase() != 0 || card() != null); i++) SystemClock.sleep(100);
        check(phase() == 0 && card() == null, "Stop did not dismiss timer");
        replay(run);
        check(phase() == 0 && card() == null, "Completed timer restarted");
        return "PASS timer background, FGS notification at +" + late + " ms, stop, stale and repeated expiry";
    }

    private String exercise() throws Exception {
        open("start");
        enter(0, "1");
        enter(1, "2");
        enter(2, "3");
        click("start");
        track(3_723_000);
        String old = token();
        long due = timer.getLong("elapsed", 0);
        click("pause");
        long frozen = timer.getLong("interval", -1);
        check(phase() == 2 && frozen > 0 && frozen < 3_723_000, "Pause");
        var shell = app.createDeviceProtectedStorageContext().getSharedPreferences("appearance", 0);
        Shots.show("alpha4-timer-" + (shell.getBoolean("expressive", false) ? "expressive" : "classic"));
        close();
        SystemClock.sleep(550);
        open("resume");
        check(timer.getLong("interval", 0) == frozen, "Paused interval changed");
        click("resume");
        track(3_723_000);
        long revised = timer.getLong("elapsed", 0);
        check(!old.equals(token()) && revised > due + 450, "Resume did not exclude pause");
        close();
        open("pause");
        check(timer.getLong("elapsed", 0) == revised, "Relaunch moved the deadline");
        replay(old);
        check(phase() == 1 && card() == null && token().equals(marker.getString("token", null)),
                "Stale timer affected the current run");
        click("reset");
        check(phase() == 0, "Reset");
        enter(0, "0");
        enter(1, "0");
        enter(2, "7");
        click("start");
        track(7000);
        close();
        return "PASS input, pause, reopen, resume, reset. " + delivery();
    }

    private void isolate() {
        check(marker.getAll().isEmpty(), "Use timerVerify or timerClean first");
        check(phase() == 0 && card() == null && timer.getAll().keySet().stream().allMatch("duration"::equals),
                "Existing timer active or unrecognized settings");
        check(marker.edit().putString("path", path).putLong("original", timer.getLong("duration", -1))
                .putInt("pid", android.os.Process.myPid()).commit(), "Timer QA marker");
    }

    private void restore() throws Exception {
        check(path.equals(marker.getString("path", null)), "Missing timer QA marker");
        if (phase() != 0) {
            String saved = marker.getString("token", null);
            check(token().equals(saved), "Refuse to stop a different timer");
            var engine = Class.forName(APP + ".clock.TimerEngine", true, app.getClassLoader());
            var reset = engine.getMethod("reset", Context.class, String.class);
            check(Boolean.TRUE.equals(reset.invoke(null, app, saved)), "Timer cleanup");
        }
        long prior = marker.getLong("original", -1);
        var edit = timer.edit().clear();
        if (prior >= 0) edit.putLong("duration", prior);
        check(edit.commit() && marker.edit().clear().commit(), "Restore idle timer draft");
    }

    /** Start a long input-test countdown and restore the idle timer before it can ring. */
    static void verifyEnteredDuration(ProbeRunner runner, Context app, long expected) throws Exception {
        var probe = new TimerProbe(runner, app);
        probe.isolate();
        try {
            probe.click("start");
            long actual = probe.timer.getLong("duration", -1);
            probe.track(actual);
            check(actual == expected, "Timer expected " + expected + " ms, got " + actual);
        } finally {
            probe.restore();
        }
    }

    static String run(ProbeRunner runner, Context app, String test) throws Exception {
        var probe = new TimerProbe(runner, app);
        if (test.equals("timer") || test.equals("timerPrepare")) probe.isolate();
        else check(probe.path.equals(probe.marker.getString("path", null)), "No marked QA timer");
        boolean pending = false;
        try {
            if (test.equals("timerClean")) return "PASS timer cleanup";
            if (test.equals("timerVerify")) {
                check(probe.marker.getInt("pid", -1) != android.os.Process.myPid(), "Expected a new process");
                return probe.delivery();
            }
            if (test.equals("timerPrepare")) {
                probe.open("start");
                probe.enter(0, "0");
                probe.enter(1, "0");
                probe.enter(2, "30");
                probe.click("start");
                probe.track(30_000);
                probe.close();
                pending = true;
                return "PASS timer prepared for process restart, elapsed deadline=" + probe.timer.getLong("elapsed", 0);
            }
            return probe.exercise();
        } finally {
            try { probe.close(); } finally { if (!pending) probe.restore(); }
        }
    }
}
