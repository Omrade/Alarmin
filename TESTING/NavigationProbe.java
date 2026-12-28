package com.omrade.alarmin.qa;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.content.res.Configuration;
import android.graphics.Rect;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.WindowManager;
import android.view.MotionEvent;
import android.view.InputDevice;
import android.view.accessibility.AccessibilityNodeInfo;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.FutureTask;

/** Per shell, run nav4 → navResume4, order4 → orderResume4 or orderBoot4 → reboot → orderAfterBoot4.
 * A second invocation must be a separate instrumentation process. navClean4 handles interrupted pairs.
 */
public final class NavigationProbe implements Application.ActivityLifecycleCallbacks {
    private static final String APP = "com.omrade.alarmin";
    private static final String[] TAB = {"Будильники", "Задачи", "События", "Секундомер", "Таймер", "Мировое время"};
    private static final String[] ADD = {"Добавить будильник", "Добавить задачу", "Добавить событие"};
    private static final String[] FLAGS = {"", "tasks", "events", "show_stopwatch", "show_timer", "show_world"};
    private static final String[] KEY = {"alarms", "tasks", "events", "stopwatch", "timer", "world"};
    private static final String DEFAULT = String.join(",", KEY);
    private static final String CUSTOM = "events,tasks,timer,alarms,world,stopwatch";
    private static final List<String> SETTINGS = new ArrayList<>(java.util.Arrays.asList("tasks", "events", "show_stopwatch", "show_timer", "show_world",
            "settings_advanced", "classic_tab", "expressive_tab", "classic_section_labels", "section_labels"));
    static {
        for (String shell : new String[]{"classic", "expressive"}) {
            SETTINGS.add(shell + "_selected");
            SETTINGS.add(shell + "_order");
            for (String id : KEY) SETTINGS.add(shell + "_visible_" + id);
        }
    }
    private static final int ALL = 63, LISTS = 7, TOOLS = 57;
    private final ProbeRunner runner;
    private final Context app;
    private final ModeProbe mode;
    private final SharedPreferences prefs, marker, timer, watch;
    private final String path;
    private final boolean original;
    private final Class<?> engine;
    private final float scale;
    private volatile Activity live;
    private final List<Activity> opened = new ArrayList<>();

    private NavigationProbe(ProbeRunner runner, Context app) throws Exception {
        this.app = app;
        this.runner = runner;
        path = app.getSharedPreferences("qa_alpha_3_update_work", 0).getString("path", "");
        var db = app.getSharedPreferences("database", 0);
        check(APP.equals(app.getPackageName()) && db.getBoolean("custom_enabled", false)
                && path.startsWith(app.getFilesDir() + "/alarmin-qa3-")
                && path.equals(db.getString("custom_folder", null)), "Isolated navigation session required");
        var device = app.createDeviceProtectedStorageContext();
        prefs = device.getSharedPreferences("appearance", 0);
        timer = device.getSharedPreferences("alarm_timer", 0);
        watch = app.getSharedPreferences("alarmin_stopwatch", 0);
        marker = app.getSharedPreferences("qa_nav4_state", 0);
        original = marker.getBoolean("original", modern());
        engine = Class.forName(APP + ".clock.TimerEngine", true, app.getClassLoader());
        mode = new ModeProbe(runner, app);
        scale = app.getResources().getDisplayMetrics().density;
    }

    private static void check(boolean ok, String why) { if (!ok) throw new AssertionError(why); }
    private boolean modern() { return prefs.getBoolean("expressive", false); }
    private String shell() { return modern() ? "expressive" : "classic"; }
    private String tabKey() { return shell() + "_selected"; }
    private String flag(int index) { return shell() + "_visible_" + KEY[index]; }
    private String orderKey() { return shell() + "_order"; }
    private String labelsKey() { return modern() ? "section_labels" : "classic_section_labels"; }
    private String homeName() { return APP + (modern() ? ".expressive.ExpressiveMainActivity" : ".MainActivity"); }
    private void shot(String what) { Shots.show("alpha4-nav-" + shell() + "-" + what); }

    @Override public void onActivityResumed(Activity a) { if (APP.equals(a.getPackageName())) live = a; }
    @Override public void onActivityPaused(Activity a) { if (live == a) live = null; }
    @Override public void onActivityStarted(Activity a) {
        if (APP.equals(a.getPackageName())) a.getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }
    @Override public void onActivityCreated(Activity a, Bundle state) { if (APP.equals(a.getPackageName())) opened.add(a); }
    @Override public void onActivityDestroyed(Activity a) { opened.remove(a); }
    @Override public void onActivityStopped(Activity a) {}
    @Override public void onActivitySaveInstanceState(Activity a, Bundle state) {}

    private Activity home() {
        for (int i = 0; i < 90; i++) {
            var a = live;
            if (a != null && a.hasWindowFocus() && !a.isFinishing() && !a.isDestroyed()
                    && homeName().equals(a.getClass().getName())) return a;
            SystemClock.sleep(120);
        }
        throw new AssertionError("Expected foreground " + homeName());
    }

    private void launch() {
        runner.startActivitySync(new Intent().setClassName(APP,homeName())
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
        home();
        runner.waitForIdleSync();
        SystemClock.sleep(650);
    }

    private void close() {
        runner.runOnMainSync(() -> {
            for (var a : new ArrayList<>(opened)) if (!a.isFinishing()) a.finish();
        });
        runner.waitForIdleSync();
        for (int i = 0; i < 40; ++i) {
            var done = new java.util.concurrent.atomic.AtomicBoolean();
            runner.runOnMainSync(() -> done.set(opened.isEmpty()));
            if (done.get()) return;
            SystemClock.sleep(100);
        }
        throw new AssertionError("Navigation window not closed");
    }

    private void rotate(boolean landscape, int expected) {
        int requested = landscape ? ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE : ActivityInfo.SCREEN_ORIENTATION_PORTRAIT;
        int orientation = landscape ? Configuration.ORIENTATION_LANDSCAPE : Configuration.ORIENTATION_PORTRAIT;
        var a = home();
        runner.setQaOrientation(requested);
        runner.runOnMainSync(() -> a.setRequestedOrientation(requested));
        SystemClock.sleep(750);
        for (int i = 0; i < 55; i++) {
            var next = live;
            if (next != null && next.hasWindowFocus() && !next.isDestroyed()
                    && next.getResources().getConfiguration().orientation == orientation) {
                runner.waitForIdleSync();
                SystemClock.sleep(450);
                selected(expected);
                return;
            }
            SystemClock.sleep(120);
        }
        throw new AssertionError("Rotation " + landscape);
    }

    private static boolean ours(AccessibilityNodeInfo node) {
        return node != null && APP.contentEquals(String.valueOf(node.getPackageName()));
    }

    private static Rect bounds(AccessibilityNodeInfo node) {
        Rect r = new Rect();
        node.getBoundsInScreen(r);
        return r;
    }

    private static AccessibilityNodeInfo control(AccessibilityNodeInfo node) {
        for (int i = 0; i < 7 && ours(node); ++i, node = node.getParent()) {
            if (node.isVisibleToUser() && node.isEnabled() && (node.isSelected() || node.isClickable()
                    || node.getActionList().contains(AccessibilityNodeInfo.AccessibilityAction.ACTION_CLICK))) return node;
        }
        return null;
    }

    private static boolean matches(CharSequence actual, String expected) {
        return actual != null && expected.equalsIgnoreCase(actual.toString().trim());
    }

    private static AccessibilityNodeInfo tabNode(List<AccessibilityNodeInfo> nodes, int i, boolean labels) {
        for (var n : nodes) {
            if (!(labels ? matches(n.getText(), TAB[i]) : matches(n.getContentDescription(), TAB[i]))) continue;
            var button = control(n);
            if (button != null && !bounds(button).isEmpty()) return button;
        }
        return null;
    }

    // Only the navigation scroller may move when looking for a tab. Do not scroll list content.
    private void reveal(List<AccessibilityNodeInfo> nodes, int index) {
        for (int i = 0; i < TAB.length; i++) {
            var item = tabNode(nodes,i,true);
            if (item == null) continue;
            for (var parent = item.getParent(); ours(parent); parent = parent.getParent()) {
                if (!parent.isScrollable()) continue;
                if (parent.performAction(index < i ? AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
                        : AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)) {
                    SystemClock.sleep(450);
                    return;
                }
            }
        }
    }

    private AccessibilityNodeInfo tab(int index, boolean active) {
        boolean labels = prefs.getBoolean(labelsKey(), true);
        long end = SystemClock.elapsedRealtime() + 8500;
        for (int i = 0; SystemClock.elapsedRealtime() < end; i++) {
            var nodes = mode.nodes();
            var node = tabNode(nodes, index, labels);
            if (node != null && (!active || node.isSelected() || node.isChecked())) return node;
            if (nodes.isEmpty()) runner.announceHost(runner.getUiAutomation(
                    android.app.UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES));
            else if (node == null && labels && i % 3 == 2) reveal(nodes, index);
            SystemClock.sleep(140);
        }
        throw new AssertionError("Missing " + shell() + " tab " + index + " active=" + active + " labels=" + labels);
    }

    private void selected(int index) {
        home();
        tab(index, true);
        check(KEY[index].equals(prefs.getString(tabKey(), index == 0 ? KEY[0] : null)), "Selected tab was not persisted " + index);
    }

    private void select(int index) {
        var before = home();
        var action = tab(index, false);
        if (!action.isSelected() && !action.isChecked()) {
            check(action.performAction(AccessibilityNodeInfo.ACTION_CLICK), "Select " + TAB[index]);
            runner.waitForIdleSync();
            SystemClock.sleep(450);
        }
        selected(index);
        check(home() == before, "Tab opened another activity");
        if (index < 3) fab(index);
        else if (index == 5) mode.await("Добавить город", true, true);
    }

    private void fab(int index) {
        if (!modern()) return;
        var action = mode.await(ADD[index], true, true);
        Rect add = bounds(action);
        check(add.width() >= 45 * scale && add.height() >= 45 * scale, "Small FAB " + add);
        boolean labels = prefs.getBoolean(labelsKey(), true);
        var all = mode.nodes();
        for (int i = 0; i < TAB.length; ++i) {
            var item = tabNode(all, i, labels);
            if (item != null) check(!Rect.intersects(add, bounds(item)), "FAB overlaps " + TAB[i]);
        }
        for (var n : all) if (n.isCheckable() && n.isEnabled() && !n.isSelected()) {
            check(!Rect.intersects(add, bounds(n)), "FAB overlaps control");
        }
    }

    private void compact(int active) {
        selected(active);
        var all = mode.nodes();
        Rect[] region = new Rect[TAB.length];
        for (int i = 0; i < TAB.length; i++) {
            var item = tabNode(all, i, false);
            check(item != null, "Missing accessible icon " + TAB[i]);
            check(tabNode(all, i, true) == null, "Caption still visible " + TAB[i]);
            region[i] = bounds(item);
            check(region[i].width() >= 45 * scale && region[i].height() >= 45 * scale,
                    "Undersized touch target " + TAB[i] + " " + region[i]);
            for (int j = 0; j < i; j++) check(!Rect.intersects(region[i], region[j]),
                    "Overlapping tabs " + i + "/" + j);
            if (i > 0) check(region[i].centerX() > region[i-1].centerX()
                            || region[i].centerY() > region[i-1].centerY(), "Order " + TAB[i]);
        }
    }

    private void visibility(int mask) {
        var editor = prefs.edit().putString(tabKey(), KEY[0]);
        for (int i = 0; i < KEY.length; i++) editor.putBoolean(flag(i), (mask & 1 << i) != 0);
        check(editor.commit(), "Cannot configure section visibility");
        launch();
        fab(0);
        if (mask != 1) selected(0);
        for (int i = 1; i < TAB.length; i++) {
            if ((mask & 1 << i) != 0) select(i);
            else {
                var all = mode.nodes();
                check(tabNode(all, i, true) == null && tabNode(all, i, false) == null,
                        "Disabled section visible " + i);
            }
        }
        if (mask != 1) select(0);
    }

    private void settings() {
        home();
        if (modern()) mode.press("Дополнительно");
        else mode.openClassicOverflow("Alarmin");
        mode.await("Настройки", false, true);
        var menu = mode.nodes();
        for (String label : TAB) check(ModeProbe.find(menu, label) == null, "Section in overflow: " + label);
        mode.press("Настройки");
    }

    private void leaveSettings() {
        mode.back();
        mode.back();
        home();
        SystemClock.sleep(450);
    }

    private void labels(boolean show) {
        String other = modern() ? "classic_section_labels" : "section_labels";
        boolean previous = prefs.getBoolean(other, true);
        settings();
        mode.press("Оформление");
        mode.press("Подписи разделов");
        mode.press(show ? "Показывать названия" : "Только иконки");
        check(prefs.getBoolean(labelsKey(), true) == show && prefs.getBoolean(other, true) == previous,
                "Label switch must affect one shell only");
        leaveSettings();
    }

    private void openOrder() {
        mode.press("Навигация");
        mode.press("Порядок разделов");
        mode.await("Переместить Будильники", true, true);
        check(live != null && live.hasWindowFocus()
                && live.getClass().getName().equals(APP + ".expressive.NavigationOrderActivity"), "Order activity");
    }

    private void toggle(int i, boolean enabled) {
        mode.press("Показывать " + TAB[i]);
        check(prefs.getBoolean(flag(i), true) == enabled, "Wrong visibility " + KEY[i]);
    }

    private void confirmOrder(String expected) {
        String actual = prefs.getString(orderKey(), DEFAULT);
        check(expected.equals(actual), "Order expected " + expected + " got " + actual);
        // The popup can still be the accessibility root on API 28 after its command
        // has updated the preference. Require all six handles in one settled tree.
        long until = SystemClock.elapsedRealtime() + 6000;
        String failed = "";
        do {
            var all = mode.nodes();
            int last = -1;
            failed = "";
            for (String id : expected.split(",")) {
                int i = java.util.Arrays.asList(KEY).indexOf(id);
                var handle = ModeProbe.find(all, "Переместить " + TAB[i]);
                if (handle == null || bounds(handle).centerY() <= last) {
                    failed = id;
                    break;
                }
                last = bounds(handle).centerY();
            }
            if (failed.isEmpty()) return;
            runner.announceHost(runner.getUiAutomation(android.app.UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES));
            SystemClock.sleep(200);
        } while (SystemClock.elapsedRealtime() < until);
        throw new AssertionError("Row position " + failed);
    }

    private void touch(long down, int action, float x, float y) {
        var event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, x, y, 0);
        event.setSource(InputDevice.SOURCE_TOUCHSCREEN);
        try {
            var ui = runner.getUiAutomation(android.app.UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES);
            check(ui.injectInputEvent(event, true), "Cannot inject drag step " + action);
        } finally { event.recycle(); }
    }

    private void drag(int item, int direction) {
        var ids = java.util.Arrays.asList(prefs.getString(orderKey(), DEFAULT).split(","));
        int from = ids.indexOf(KEY[item]), to = from + direction;
        int other = java.util.Arrays.asList(KEY).indexOf(ids.get(to));
        Rect start = bounds(mode.await("Переместить " + TAB[item], true, true));
        Rect end = bounds(mode.await("Переместить " + TAB[other], true, true));
        var window = live;
        check(window != null && window.hasWindowFocus()
                && window.getClass().getName().equals(APP + ".expressive.NavigationOrderActivity")
                && !start.isEmpty() && !end.isEmpty(), "Cannot locate handles");
        float x = start.exactCenterX(), y = start.exactCenterY();
        long down = SystemClock.uptimeMillis();
        touch(down, MotionEvent.ACTION_DOWN, x, y);
        try {
            SystemClock.sleep(Math.max(800, android.view.ViewConfiguration.getLongPressTimeout() + 180));
            for (int step = 1; step <= 12; ++step) {
                check(window == live && window.hasWindowFocus(), "Lost drag window");
                y = start.exactCenterY() + (end.exactCenterY() - start.exactCenterY()) * step / 12;
                touch(down, MotionEvent.ACTION_MOVE, x, y);
                SystemClock.sleep(24);
            }
            SystemClock.sleep(90);
        } finally {
            touch(down, window == live && window.hasWindowFocus() ? MotionEvent.ACTION_UP : MotionEvent.ACTION_CANCEL, x, y);
        }
        SystemClock.sleep(550);
        java.util.Collections.swap(ids, from, to);
        confirmOrder(String.join(",", ids));
    }

    private void customTabs(String order, int mask, int active) {
        selected(active);
        var nodes = mode.nodes();
        int last = -1;
        for (String id : order.split(",")) {
            int i = java.util.Arrays.asList(KEY).indexOf(id);
            var n = tabNode(nodes, i, false);
            if ((mask & (1 << i)) == 0) check(n == null, "Hidden tab " + id);
            else {
                check(n != null && bounds(n).centerX() > last, "Wrong navigation position " + id);
                last = bounds(n).centerX();
            }
        }
        check(order.equals(prefs.getString(orderKey(), DEFAULT)), "Order lost");
    }

    private void orderShot(String name) { Shots.show("alpha4-order-" + shell() + "-" + name); }

    private static final int NO_TASKS = ALL & ~(1 << 1);

    private int bootCount() {
        return android.provider.Settings.Global.getInt(app.getContentResolver(),
                android.provider.Settings.Global.BOOT_COUNT, -1);
    }

    private String order(boolean boot) throws Exception {
        defaults(false);
        check(marker.edit().putBoolean("boot", boot).putInt("boots", bootCount()).commit(), "Boot marker");
        launch();
        compact(0); // Old visibility flags before either shell has a private order.
        if (!boot) startClocks();
        select(4);
        settings();
        openOrder();
        confirmOrder(DEFAULT);
        orderShot("default");
        if (boot) {
            mode.press("Переместить Таймер");
            mode.press("Переместить вверх");
            confirmOrder("alarms,tasks,events,timer,stopwatch,world");
        } else {
            for (int i : new int[]{0, 2, 3, 5, 1, 4}) drag(i, i == 0 || i == 3 || i == 1 ? 1 : -1);
            confirmOrder(CUSTOM);
            orderShot("drag");
            mode.press("Переместить Таймер");
            orderShot("menu");
            mode.press("Переместить вверх");
            confirmOrder("events,timer,tasks,alarms,world,stopwatch");
            mode.press("Переместить Таймер");
            mode.press("Переместить вниз");
            confirmOrder(CUSTOM);
            for (int i : new int[]{0, 1, 2, 3, 5}) toggle(i, false);
            toggle(4, true); // Last remaining switch refuses to turn off.
            for (int i : new int[]{0, 1, 2, 3, 5}) toggle(i, true);
            confirmOrder(CUSTOM);
        }
        toggle(1, false);
        orderShot("hidden");
        mode.back();
        leaveSettings();
        String expected = boot ? "alarms,tasks,events,timer,stopwatch,world" : CUSTOM;
        customTabs(expected, NO_TASKS, 4);
        orderShot("home");
        if (!boot) {
            clocks();
            switchTo(!original);
            customTabs(DEFAULT, ALL, 0);
            switchTo(original);
            customTabs(CUSTOM, NO_TASKS, 4);
            clocks();
        }
        close();
        return "PASS " + shell() + (boot ? " reordered, hidden Tasks. Reboot and run orderAfterBoot4"
                : " six real drags, marker menu, visibility guard, active timer and running stopwatch, shell independence. Run orderResume4");
    }

    private String orderResume(boolean boot) throws Exception {
        check(marker.contains("boot") && boot == marker.getBoolean("boot", false)
                && marker.getInt("pid", -1) != android.os.Process.myPid() && modern() == original,
                "Expected fresh process in matching order session");
        if (boot) check(marker.getInt("boots", -1) >= 0 && bootCount() > marker.getInt("boots", -1), "No reboot");
        else clocks();
        String expected = boot ? "alarms,tasks,events,timer,stopwatch,world" : CUSTOM;
        launch();
        customTabs(expected, NO_TASKS, 4);
        orderShot(boot ? "reboot" : "restored");
        rotate(true, 4);
        customTabs(expected, NO_TASKS, 4);
        orderShot("landscape");
        rotate(false, 4);
        customTabs(expected, NO_TASKS, 4);
        settings();
        openOrder();
        confirmOrder(expected);
        toggle(1, true);
        confirmOrder(expected);
        mode.press("Восстановить порядок по умолчанию");
        confirmOrder(DEFAULT);
        orderShot("reset");
        mode.back();
        leaveSettings();
        customTabs(DEFAULT, ALL, 4);
        if (!boot) clocks();
        return "PASS " + shell() + " restored order, visibility and active tab after "
                + (boot ? "reboot" : "process restart with both clocks running") + ", reset default order";
    }

    private void toggleTimer(boolean enable) {
        settings();
        openOrder();
        toggle(4, enable);
        mode.back();
        leaveSettings();
        if (!enable) {
            var all = mode.nodes();
            check(tabNode(all, 4, true) == null && tabNode(all, 4, false) == null, "Hidden timer still shown");
        }
    }

    private void switchTo(boolean target) throws Exception {
        if (modern() == target) return;
        var current = home();
        var method = Class.forName(APP + ".UiSettings", true, app.getClassLoader())
                .getMethod("switchTo", Activity.class, boolean.class);
        FutureTask<Object> task = new FutureTask<>(() -> method.invoke(null, current, target));
        runner.runOnMainSync(task);
        task.get();
        check(modern() == target, "Shell did not change");
        home();
        runner.waitForIdleSync();
        SystemClock.sleep(650);
    }

    private long watchOrigin() {
        String[] parts = watch.getString("state", "").split(":");
        check(parts.length == 4 && "1".equals(parts[0]), "Unexpected stopwatch state");
        long start = Long.parseLong(parts[2]);
        check(start >= 0, "Stopwatch unexpectedly paused");
        return start - Long.parseLong(parts[1]);
    }

    private void startClocks() throws Exception {
        check(app.getSharedPreferences("qa_alpha4_timer", 0).getAll().isEmpty()
                && timer.getAll().keySet().stream().allMatch("duration"::equals), "Timer not idle");
        String prior = watch.getString("state", null);
        check(!watch.contains("qa_watch4_path") && (prior == null || "1:0:-1:-1".equals(prior)),
                "Stopwatch not idle");
        var start = engine.getMethod("start", Context.class, long.class);
        long oldDuration = timer.getLong("duration", -1);
        check(Boolean.TRUE.equals(start.invoke(null, app, 1_800_000L)), "Start QA timer");
        check(marker.edit().putString("token", timer.getString("token", null)).putLong("duration", oldDuration)
                .putLong("deadline", timer.getLong("elapsed", -1)).commit(), "Timer marker");
        select(3);
        check(marker.edit().putBoolean("watch", true).putString("before", prior)
                .putString("watchRunId", watch.getString("run_id", null)).commit(), "Watch marker");
        mode.press("Старт");
        check(marker.edit().putLong("origin", watchOrigin()).commit(), "Stopwatch origin");
        select(4);
        mode.await("Пауза", false, true);
        select(5);
        clocks();
        select(0);
    }

    private void clocks() {
        check(timer.getInt("phase", 0) == 1 && timer.getString("token", "").equals(marker.getString("token", null))
                && timer.getLong("elapsed", -1) == marker.getLong("deadline", 0)
                && timer.getLong("elapsed", -1) > SystemClock.elapsedRealtime(), "Countdown moved or reset");
        check(watchOrigin() == marker.getLong("origin", -1), "Stopwatch moved or reset");
    }

    private void endClocks() throws Exception {
        if (marker.contains("token")) {
            String token = marker.getString("token", null);
            check(token.equals(timer.getString("token", null)), "Refuse to reset a different timer");
            var reset = engine.getMethod("reset", Context.class, String.class);
            check(Boolean.TRUE.equals(reset.invoke(null, app, token)), "Timer reset");
            var edit = timer.edit();
            long duration = marker.getLong("duration", -1);
            if (duration < 0) edit.remove("duration"); else edit.putLong("duration", duration);
            check(edit.commit() && marker.edit().remove("token").commit(), "Restore idle duration");
        }
        if (marker.contains("watch")) {
            if (marker.contains("origin")) check(watchOrigin() == marker.getLong("origin", -1),
                    "Refuse to stop a different stopwatch");
            check(watch.edit().putString("state", marker.getString("before", null))
                    .putString("run_id", marker.getString("watchRunId", null)).commit()
                    && marker.edit().remove("watch").commit(), "Restore stopwatch");
        }
    }

    private void isolate() {
        check(marker.getAll().isEmpty(), "Run navResume4 or navClean4 before a new navigation case");
        var snapshot = marker.edit().putBoolean("original", original).putString("path", path)
                .putInt("pid", android.os.Process.myPid());
        var old = prefs.getAll();
        for (String key : SETTINGS) {
            Object value = old.get(key);
            if (value instanceof Boolean b) snapshot.putBoolean(key, b);
            else if (value instanceof Integer i) snapshot.putInt(key, i);
            else if (value instanceof String text) snapshot.putString(key, text);
            else check(value == null, "Unknown preference " + key);
        }
        check(snapshot.commit(), "Cannot save navigation preferences");
    }

    private void defaults(boolean labels) {
        var seed = prefs.edit();
        for (String key : SETTINGS) seed.remove(key);
        for (int i = 1; i < FLAGS.length; i++) seed.putBoolean(FLAGS[i], true);
        check(seed.putBoolean("settings_advanced", true)
                .putBoolean("classic_section_labels", labels).putBoolean("section_labels", labels)
                .putInt("classic_tab", 0).putInt("expressive_tab", 0).commit(), "Navigation defaults");
    }

    private void restore() throws Exception {
        check(path.equals(marker.getString("path", null)), "Missing navigation marker");
        try {
            try {
                if (modern() != original) {
                    launch();
                    switchTo(original);
                    close();
                }
            } finally { endClocks(); }
        } finally { restoreKeys(); }
        check(marker.edit().clear().commit(), "Clear navigation state");
    }

    private void restoreKeys() {
        var edit = prefs.edit();
        var old = marker.getAll();
        for (String key : SETTINGS) {
            Object value = old.get(key);
            if (value instanceof Boolean b) edit.putBoolean(key, b);
            else if (value instanceof Integer i) edit.putInt(key, i);
            else if (value instanceof String text) edit.putString(key, text);
            else edit.remove(key);
        }
        check(edit.commit(), "Restore navigation settings");
    }

    private void exercise(boolean quick) throws Exception {
        defaults(true);
        if (!quick) {
            visibility(1);
            shot("alarm-only");
            visibility(LISTS);
            shot("lists");
            visibility(TOOLS);
            shot("tools");
            startClocks();
        }
        visibility(ALL);
        shot("labels-portrait");
        select(5);
        shot("labels-end");
        if (!quick) {
            rotate(true, 5);
            shot("labels-landscape");
            rotate(false, 5);
        }
        select(0);
        labels(false);
        compact(0);
        shot("icons-portrait");
        toggleTimer(false);
        toggleTimer(true);
        compact(0);
        for (int i = 1; i < TAB.length; i++) {
            select(i);
            compact(i);
        }
        if (quick) {
            select(0);
            labels(true);
            selected(0);
            return;
        }
        clocks();
        rotate(true, 5);
        compact(5);
        shot("icons-landscape");
        select(0);
        select(1);
        select(2);
        select(4);
        rotate(false, 4);
        compact(4);
        clocks();
        select(0);
        switchTo(!original);
        check(prefs.getBoolean(labelsKey(), true), "Other shell did not keep default labels");
        selected(0);
        switchTo(original);
        compact(0);
        select(5);
        clocks();
        close();
        endClocks();
        check(KEY[5].equals(prefs.getString(tabKey(), null)) && !prefs.getBoolean(labelsKey(), true), "Restart setup");
    }

    private String resumed() {
        check(marker.getInt("pid", -1) != android.os.Process.myPid() && modern() == original,
                "Expected a new process in the original shell");
        launch();
        compact(5);
        mode.await("Добавить город", true, true);
        shot("restored");
        select(0);
        labels(true);
        selected(0);
        return "PASS " + shell() + " selected World and compact labels after process restart, restored captions";
    }

    static String run(ProbeRunner runner, Context app, String test) throws Exception {
        var nav = new NavigationProbe(runner, app);
        boolean order = test.equals("order4") || test.equals("orderBoot4");
        boolean begin = order || test.equals("nav4") || test.equals("navQuick4");
        if (begin) nav.isolate();
        else check(nav.path.equals(nav.marker.getString("path", null)), "Missing isolated navigation run");
        boolean keep = false;
        Application application = (Application) app.getApplicationContext();
        application.registerActivityLifecycleCallbacks(nav);
        runner.setQaOrientation(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);
        try {
            if (order) {
                String result = nav.order(test.equals("orderBoot4"));
                keep = true;
                return result;
            }
            if (test.equals("orderResume4") || test.equals("orderAfterBoot4"))
                return nav.orderResume(test.equals("orderAfterBoot4"));
            if (test.equals("navResume4")) return nav.resumed();
            if (test.equals("navClean4")) return "PASS restored navigation settings";
            check(begin, "Unknown navigation scenario");
            nav.exercise(test.equals("navQuick4"));
            keep = test.equals("nav4");
            return "PASS " + nav.shell() + (keep
                    ? " 1/3/4/6 tabs, labels, icons, rotation, running clocks, shell round trip. Run navResume4"
                    : " six tabs and label selector");
        } finally {
            try {
                try { nav.close(); } finally { if (!keep) nav.restore(); }
            } finally {
                runner.setQaOrientation(-1);
                application.unregisterActivityLifecycleCallbacks(nav);
            }
        }
    }
}
