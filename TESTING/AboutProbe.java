package com.omrade.alarmin.qa;

import android.app.Activity;
import android.app.Instrumentation;
import android.app.UiAutomation;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Build;
import android.os.SystemClock;
import android.util.Log;
import android.view.accessibility.AccessibilityNodeInfo;
import java.util.ArrayList;
import java.util.List;
import java.util.function.IntConsumer;

/** Instrumentation-only. Every outbound VIEW stays inside the test process. */
public final class AboutProbe {
    private static final String APP = "com.omrade.alarmin";
    private static final String[][] ROWS = {
        {"Разработчик форка", "Område", "https://github.com/Omrade"},
        {"Разработчик оригинального приложения Alarmius", "Андрей (Sikambr)", "https://github.com/Sikambr"},
        {"4PDA", "Профиль Område", "https://4pda.to/forum/index.php?showuser=8353053"}
    };
    private final Instrumentation runner;
    private final UiAutomation ui;

    private AboutProbe(Instrumentation runner) {
        this.runner = runner;
        ui = runner.getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES);
    }

    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }

    private static boolean ours(AccessibilityNodeInfo node) {
        return node != null && APP.equals(String.valueOf(node.getPackageName()));
    }

    private static void walk(AccessibilityNodeInfo node, List<AccessibilityNodeInfo> result, int depth) {
        if (!ours(node) || depth > 34 || result.size() >= 350) return;
        result.add(node);
        for (int i = 0; i < node.getChildCount(); i++) walk(node.getChild(i), result, depth + 1);
    }

    private static boolean exact(CharSequence raw, String label) {
        if (raw != null) {
            for (String part : raw.toString().split("[\\r\\n]+|, +")) {
                if (part.trim().equals(label)) return true;
            }
        }
        return false;
    }

    private static AccessibilityNodeInfo control(List<AccessibilityNodeInfo> nodes, String label) {
        for (var node : nodes) {
            if (!node.isVisibleToUser() || !(exact(node.getText(), label)
                    || exact(node.getContentDescription(), label))) continue;
            for (int i = 0; i < 10 && ours(node); i++, node = node.getParent()) {
                if (node.isEnabled() && node.isVisibleToUser() && (node.isClickable()
                        || node.getActionList().contains(AccessibilityNodeInfo.AccessibilityAction.ACTION_CLICK)))
                    return node;
            }
        }
        return null;
    }

    private boolean act(AccessibilityNodeInfo node, int action) {
        var root = ui.getRootInActiveWindow();
        return ours(root) && ours(node) && root.getWindowId() == node.getWindowId()
                && node.isVisibleToUser() && node.isEnabled() && node.performAction(action);
    }

    private AccessibilityNodeInfo await(String title, String name) {
        long end = SystemClock.elapsedRealtime() + 6000;
        int attempts = 0;
        do {
            if (Build.VERSION.SDK_INT >= 34) ui.clearCache();
            List<AccessibilityNodeInfo> nodes = new ArrayList<>();
            walk(ui.getRootInActiveWindow(), nodes, 0);
            var heading = control(nodes, title);
            var value = name == null ? heading : control(nodes, name);
            if (heading != null && heading.equals(value)) return heading;
            if (++attempts % 4 == 0) {
                for (var node : nodes) {
                    if (node.isScrollable() && act(node, AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)) {
                        SystemClock.sleep(400);
                        break;
                    }
                }
            }
            SystemClock.sleep(130);
        } while (SystemClock.elapsedRealtime() < end);
        throw new AssertionError("Missing or non-shared clickable row " + title);
    }

    private void click(AccessibilityNodeInfo node) {
        check(act(node, AccessibilityNodeInfo.ACTION_CLICK), "App click failed");
    }

    private static final class Capture extends Instrumentation.ActivityMonitor {
        volatile String uri;
        volatile int count;
        @Override public Instrumentation.ActivityResult onStartActivity(Intent intent) {
            if (Intent.ACTION_VIEW.equals(intent.getAction())) {
                uri = intent.getDataString();
                count++;
                // Only let plain HTTPS intents reach the blocking IntentFilter below.
                if (!"https".equals(intent.getScheme()) || intent.getType() != null
                        || intent.getCategories() != null)
                    return new Instrumentation.ActivityResult(Activity.RESULT_CANCELED, null);
            }
            return null;
        }
    }

    private void verifyLinks() {
        var capture = new Capture();
        IntentFilter filter = new IntentFilter(Intent.ACTION_VIEW);
        filter.addDataScheme("https");
        runner.addMonitor(capture);
        var blocker = runner.addMonitor(filter, new Instrumentation.ActivityResult(Activity.RESULT_CANCELED, null), true);
        try {
            for (int i = 0; i < ROWS.length; i++) {
                String[] row = ROWS[i];
                click(await(row[0], row[1]));
                long end = SystemClock.elapsedRealtime() + 3000;
                while (blocker.getHits() <= i && SystemClock.elapsedRealtime() < end) SystemClock.sleep(75);
                runner.waitForIdleSync();
                check(blocker.getHits() == i + 1 && capture.count == i + 1, "Expected one direct HTTPS VIEW per row");
                check(row[2].equals(capture.uri), "Incorrect profile URL at row " + i);
                Log.i("AlarminProbe", "PASS blocked exact VIEW " + row[2]);
            }
        } finally {
            runner.removeMonitor(blocker);
            runner.removeMonitor(capture);
        }
    }

    private static Activity oriented(Instrumentation.ActivityMonitor monitor, int expected) {
        long end = SystemClock.elapsedRealtime() + 8000;
        do {
            Activity a = monitor.getLastActivity();
            if (a != null && !a.isDestroyed() && !a.isFinishing() && a.hasWindowFocus()
                    && a.getResources().getConfiguration().orientation == expected) {
                SystemClock.sleep(450);
                return a;
            }
            SystemClock.sleep(150);
        } while (SystemClock.elapsedRealtime() < end);
        throw new AssertionError("About orientation " + expected);
    }

    public static String run(Instrumentation runner, Context app, boolean modern, IntConsumer orientation) {
        check(APP.equals(app.getPackageName()), "Wrong target");
        AboutProbe probe = new AboutProbe(runner);
        String shell = modern ? "Expressive" : "Classic";
        String cls = APP + (modern ? ".expressive.ExpressiveMainActivity" : ".AboutActivity");
        var monitor = runner.addMonitor(cls, null, false);
        try {
            orientation.accept(1);
            runner.startActivitySync(new Intent().setClassName(APP, cls).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            Activity first = oriented(monitor, 1);
            if (modern) {
                probe.click(probe.await("Дополнительно", null));
                probe.click(probe.await("Об Alarmin", null));
            }
            probe.verifyLinks();
            Log.i("AlarminProbe", "SHOW " + shell + " portrait");
            SystemClock.sleep(4000);
            orientation.accept(0);
            runner.runOnMainSync(() -> first.setRequestedOrientation(0));
            oriented(monitor, 2);
            for (String[] row : ROWS) probe.await(row[0], row[1]);
            // A partially visible final row is actionable. For the landscape capture
            // also show its supporting text and the end of the scrollable page.
            var nodes = new ArrayList<AccessibilityNodeInfo>();
            walk(probe.ui.getRootInActiveWindow(), nodes, 0);
            for (var n : nodes) {
                if (n.isScrollable() && probe.act(n, AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)) {
                    SystemClock.sleep(650);
                    break;
                }
            }
            Log.i("AlarminProbe", "SHOW " + shell + " landscape");
            SystemClock.sleep(4000);
            return "PASS " + shell + " About, three title/name pairs, three exact blocked HTTPS VIEW intents, rotation";
        } finally {
            orientation.accept(-1);
            Activity active = monitor.getLastActivity();
            if (active != null && !active.isDestroyed() && !active.isFinishing()) runner.runOnMainSync(active::finish);
            runner.removeMonitor(monitor);
        }
    }
}
