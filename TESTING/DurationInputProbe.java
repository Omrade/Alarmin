package com.omrade.alarmin.qa;

import android.app.Activity;
import android.app.UiAutomation;
import android.content.Context;
import android.content.Intent;
import android.graphics.Rect;
import android.os.Build;
import android.os.Bundle;
import android.os.Parcelable;
import android.os.SystemClock;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.inputmethod.InputMethodManager;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/** Real focus, taps and individual digit events. Never save or preview an alarm. */
final class DurationInputProbe {
    private static final String APP = "com.omrade.alarmin";
    private final ProbeRunner runner;
    private final Context app;
    private final UiAutomation ui;
    private final boolean expressive;
    private Activity activity;

    private DurationInputProbe(ProbeRunner runner, Context app) {
        this.runner = runner;
        this.app = app;
        String path = app.getSharedPreferences("qa_alpha_3_update_work", 0).getString("path", "");
        var db = app.getSharedPreferences("database", 0);
        require(APP.equals(app.getPackageName()) && db.getBoolean("custom_enabled", false)
                && path.startsWith(app.getFilesDir() + "/alarmin-qa3-")
                && path.equals(db.getString("custom_folder", null)), "Isolated QA database required");
        var device = app.createDeviceProtectedStorageContext();
        require(device.getSharedPreferences("alarm_timer", 0).getInt("phase", 0) == 0, "Timer is busy");
        expressive = device.getSharedPreferences("appearance", 0).getBoolean("expressive", true);
        ui = runner.getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES);
    }

    private static void require(boolean ok, String detail) {
        if (!ok) throw new AssertionError(detail);
    }

    private void open(String screen, Intent intent) {
        activity = runner.startActivitySync(intent.setClassName(APP, APP + screen)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_MULTIPLE_TASK));
        runner.waitForIdleSync();
        SystemClock.sleep(450);
    }

    private void close() {
        if (activity == null) return;
        runner.runOnMainSync(activity::finish);
        runner.waitForIdleSync();
        for (int i = 0; i < 40 && !activity.isDestroyed(); i++) SystemClock.sleep(100);
        require(activity.isDestroyed(), "Editor did not close");
        activity = null;
    }

    private static void collect(AccessibilityNodeInfo n, List<AccessibilityNodeInfo> result) {
        if (n == null || !APP.contentEquals(String.valueOf(n.getPackageName()))) return;
        if (n.isVisibleToUser()) result.add(n);
        for (int i = 0; i < n.getChildCount(); i++) collect(n.getChild(i), result);
    }

    private List<AccessibilityNodeInfo> nodes() {
        if (Build.VERSION.SDK_INT >= 34) ui.clearCache();
        var root = ui.getRootInActiveWindow();
        if (root != null && Build.VERSION.SDK_INT < 34) root.refresh();
        var result = new ArrayList<AccessibilityNodeInfo>();
        collect(root, result);
        return result;
    }

    private String diagnostics() {
        var all = nodes();
        StringBuilder out = new StringBuilder(" screen=").append(activity.getClass().getSimpleName())
                .append(" nodes=").append(all.size());
        for (var n : all) if (n.isEditable()) {
            Rect bounds = new Rect();
            n.getBoundsInScreen(bounds);
            String text = String.valueOf(n.getText());
            out.append(" edit[").append(text.matches("[0-9]{0,4}") ? text : "(non-numeric)")
                    .append(" focused=").append(n.isFocused()).append(" selected=")
                    .append(n.getTextSelectionStart()).append("..").append(n.getTextSelectionEnd())
                    .append(' ').append(bounds.toShortString()).append(']');
        }
        return out.toString();
    }

    private AccessibilityNodeInfo find(Predicate<AccessibilityNodeInfo> condition, String reason, boolean scroll) {
        return find(condition, reason, scroll, 0);
    }

    private AccessibilityNodeInfo find(Predicate<AccessibilityNodeInfo> condition, String reason, boolean scroll, int index) {
        long end = SystemClock.elapsedRealtime() + 7800;
        for (int i = 0; SystemClock.elapsedRealtime() < end; i++) {
            var all = nodes();
            int match = 0;
            for (var n : all) if (condition.test(n) && match++ == index) return n;
            if (i % 4 == 3) {
                if (Build.VERSION.SDK_INT < 34) runner.announceHost(ui);
                if (scroll) for (var n : all) {
                    if (n.isScrollable() && !n.isEditable()
                            && n.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)) {
                        SystemClock.sleep(460);
                        break;
                    }
                }
            }
            SystemClock.sleep(90);
        }
        throw new AssertionError("Duration field missing: " + reason + diagnostics());
    }

    private AccessibilityNodeInfo unit(String key) {
        // Material exposes the unit on the wrapper, separately from the editable node.
        // Use the same three ordered input nodes as TimerProbe on both shells.
        int index = switch (key) {
            case "hours" -> 0;
            case "minutes" -> 1;
            case "seconds" -> 2;
            default -> throw new AssertionError(key);
        };
        return find(AccessibilityNodeInfo::isEditable, key, false, index);
    }

    private void verify(String key, String expected) {
        String actual = String.valueOf(unit(key).getText());
        require(expected.equals(actual), key + " should be " + expected + ", got " + actual);
    }

    private void tapTimer(String key) {
        Rect bounds = new Rect();
        unit(key).getBoundsInScreen(bounds);
        runner.runOnMainSync(() -> {
            require(activity.hasWindowFocus() && !bounds.isEmpty(), "Timer lost window focus");
            int[] origin = new int[2];
            activity.getWindow().getDecorView().getLocationOnScreen(origin);
            long now = SystemClock.uptimeMillis();
            for (int action : new int[]{MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP}) {
                var event = MotionEvent.obtain(now, SystemClock.uptimeMillis(), action,
                        bounds.centerX() - origin[0], bounds.centerY() - origin[1], 0);
                event.setSource(InputDevice.SOURCE_TOUCHSCREEN);
                try { activity.dispatchTouchEvent(event); } finally { event.recycle(); }
            }
        });
        runner.waitForIdleSync();
        SystemClock.sleep(450);
        if (!unit(key).isFocused()) throw new AssertionError(key + " not focused after tap" + diagnostics());
    }

    private void digits(String expected) {
        String prefix = "";
        for (char digit : expected.toCharArray()) {
            find(n -> n.isEditable() && n.isFocused(), "focused app field", false);
            runner.sendKeyDownUpSync(KeyEvent.KEYCODE_0 + (digit - '0'));
            runner.waitForIdleSync();
            prefix += digit;
            String next = prefix;
            find(n -> n.isEditable() && n.isFocused() && next.equals(String.valueOf(n.getText())), "typed " + next, false);
        }
    }

    private void hideKeyboard() {
        runner.runOnMainSync(() -> {
            View view = activity.getWindow().getDecorView();
            activity.getSystemService(InputMethodManager.class).hideSoftInputFromWindow(view.getWindowToken(), 0);
        });
        SystemClock.sleep(450);
    }

    private void timer() throws Exception {
        open(".expressive.ClockToolsActivity", new Intent().putExtra("tool", "timer"));
        for (String key : new String[]{"hours", "minutes", "seconds"}) {
            var args = new Bundle();
            args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, "00");
            require(unit(key).performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args), "Initial " + key);
            runner.waitForIdleSync();
            SystemClock.sleep(180);
        }
        tapTimer("minutes");
        verify("minutes", "00");
        tapTimer("minutes");
        digits("10");
        tapTimer("seconds");
        digits("12");
        tapTimer("hours");
        digits("2");
        tapTimer("minutes");
        verify("hours", "02");
        verify("minutes", "10");
        verify("seconds", "12");
        digits("60");
        hideKeyboard();
        String error = app.getString(app.getResources().getIdentifier("timer_invalid", "string", APP));
        find(n -> error.equals(String.valueOf(n.getText())), "minute range", false);
        tapTimer("hours");
        tapTimer("minutes");
        digits("10");
        tapTimer("seconds");
        tapTimer("hours");
        verify("seconds", "12");
        hideKeyboard();
        TimerProbe.verifyEnteredDuration(runner, app, 7_812_000L);
    }

    private void classic(String key, String old, String next) {
        int id = app.getResources().getIdentifier("alarm_" + key + "_label", "id", APP);
        runner.runOnMainSync(() -> require(activity.findViewById(id).performClick(), "Dialog " + key));
        var field = find(n -> n.isEditable() && old.equals(String.valueOf(n.getText())), key, false);
        field.performAction(AccessibilityNodeInfo.ACTION_FOCUS);
        require(field.performAction(AccessibilityNodeInfo.ACTION_CLICK), "Select " + key);
        digits(next);
        String ok = app.getString(android.R.string.ok);
        var button = find(n -> ok.equalsIgnoreCase(String.valueOf(n.getText())) && n.isClickable(), "OK", false);
        require(button.performAction(AccessibilityNodeInfo.ACTION_CLICK), "Accept " + key);
        runner.waitForIdleSync();
        SystemClock.sleep(450);
    }

    private void modern(String original, String next) {
        var field = find(n -> n.isEditable() && original.equals(String.valueOf(n.getText())), "alarm " + original, true);
        require(field.performAction(AccessibilityNodeInfo.ACTION_CLICK), "Focus " + original);
        SystemClock.sleep(450);
        digits(next);
        hideKeyboard();
    }

    private void alarm() throws Exception {
        var action = Class.forName(APP + ".CustomInfo$ActionKind", true, app.getClassLoader());
        var type = Class.forName(APP + ".alarms.AlarmInfo", true, app.getClassLoader());
        Object draft = type.getMethod("createFor", Context.class, action, long.class)
                .invoke(null, app, action.getField("ADD").get(null), -1L);
        require(draft != null && (long) type.getMethod("getId").invoke(draft) < 0, "New draft required");
        type.getMethod("setSoundFlag", boolean.class).invoke(draft, true);
        type.getMethod("setSoundDelaySeconds", int.class).invoke(draft, 43);
        type.getMethod("setSnoozeMinutes", int.class).invoke(draft, 37);
        type.getMethod("setAutostopSeconds", int.class).invoke(draft, 74);
        open(expressive ? ".expressive.ExpressiveMainActivity" : ".alarms.AlarmInfoActivity",
                new Intent().putExtra("externalSetAlarm", true).putExtra("AlarmInfo", (Parcelable) draft));
        if (expressive) {
            modern("43", "12");
            modern("37", "10");
            modern("74", "15");
        } else {
            classic("sound_delay", "43", "12");
            classic("snooze", "37", "10");
            classic("autostop", "74", "15");
        }
    }

    static String run(ProbeRunner runner, Context app) throws Exception {
        var probe = new DurationInputProbe(runner, app);
        try {
            probe.timer();
            probe.close();
            probe.alarm();
            return "PASS " + (probe.expressive ? "Expressive" : "Classic")
                    + " timer repeated tap, digits 02:10:12, invalid 60, exact start/reset, alarm delay/snooze/auto-stop";
        } finally {
            probe.close();
        }
    }
}
