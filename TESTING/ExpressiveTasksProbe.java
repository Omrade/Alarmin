package com.omrade.alarmin.qa;

import android.app.Activity;
import android.app.UiAutomation;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Rect;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;

/** Exercise the actual Compose UI and cross-check membership and IDs in the isolated QA database. */
public final class ExpressiveTasksProbe {
    private static final String APP = "com.omrade.alarmin";
    private static final Uri TASKS = Uri.parse("content://" + APP + ".DatabaseProvider/tasks");
    private static final Uri TRASH = Uri.parse("content://" + APP + ".DatabaseProvider/task_trash");
    private static final String ADD = "Добавить задачу";
    private static final String MORE = "Действия с задачей";
    private static final String SAVE = "Сохранить";
    private static final String REMOVE = "Удалить навсегда";
    private static final String EXPAND = "Развернуть подзадачи · 1";
    private static final String FOLD = "Свернуть подзадачи · 1";
    private static final String[] KEYS = {"tasks","task_swipes","task_swipe_left","task_swipe_right","subtasks"};
    private final String tag = "QA " + UUID.randomUUID().toString().substring(0, 7);
    private final String parent = tag + " План", child = tag + " Макет", edited = tag + " Эскиз";
    private final ProbeRunner runner;
    private final Context app;
    private final UiAutomation ui;
    private final SharedPreferences prefs;
    private Activity activity;

    private ExpressiveTasksProbe(ProbeRunner runner, Context app) {
        this.app = app;
        this.runner = runner;
        ui = runner.getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES);
        prefs = app.createDeviceProtectedStorageContext().getSharedPreferences("appearance", 0);
    }

    private static void check(boolean ok, String why) { if (!ok) throw new AssertionError(why); }
    private void isolated() {
        var config = app.getSharedPreferences("database", 0);
        String path = app.getSharedPreferences("qa_alpha_3_update_work", 0).getString("path", "");
        check(config.getBoolean("custom_enabled", false) && path.startsWith(app.getFilesDir() + "/alarmin-qa3-")
                && path.equals(config.getString("custom_folder", null)), "Isolated task test database required");
    }

    private int count(Uri table) {
        try (var rows = app.getContentResolver().query(table, new String[]{"name"}, "_id>0", null, null)) {
            check(rows != null, "Task query");
            while (rows.moveToNext()) {
                var name = rows.getString(0);
                check(parent.equals(name) || child.equals(name) || edited.equals(name), "Unexpected task in test database");
            }
            return rows.getCount();
        }
    }

    private long field(Uri table, String name, String field) {
        try (var rows = app.getContentResolver().query(table, new String[]{field}, "_id>0 AND name=?", new String[]{name}, null)) {
            check(rows != null && rows.getCount() <= 1, "Duplicate task " + name);
            return rows.moveToFirst() ? rows.getLong(0) : -1;
        }
    }

    private void waitFor(String name, BooleanSupplier condition) {
        long end = SystemClock.elapsedRealtime() + 9000L;
        int n = 0;
        do {
            if (condition.getAsBoolean()) return;
            if (Build.VERSION.SDK_INT < 34 && ++n % 5 == 0) runner.announceHost(ui);
            SystemClock.sleep(120);
        } while (SystemClock.elapsedRealtime() < end);
        throw new AssertionError("Tasks: " + name);
    }

    private void counts(int normal, int bin) {
        waitFor("expected list/trash " + normal + "/" + bin, () -> count(TASKS) == normal && count(TRASH) == bin);
    }

    private static boolean ours(AccessibilityNodeInfo node) {
        return node != null && APP.contentEquals(String.valueOf(node.getPackageName()));
    }

    private static void collect(AccessibilityNodeInfo node, List<AccessibilityNodeInfo> result) {
        if (!ours(node) || result.size() >= 256) return;
        if (node.isVisibleToUser()) result.add(node);
        for (int i=0; i<node.getChildCount(); ++i) collect(node.getChild(i), result);
    }

    private List<AccessibilityNodeInfo> nodes() {
        if (Build.VERSION.SDK_INT >= 34) ui.clearCache();
        var root = ui.getRootInActiveWindow();
        if (ours(root) && Build.VERSION.SDK_INT < 34) root.refresh();
        List<AccessibilityNodeInfo> all = new ArrayList<>();
        collect(root, all);
        return all;
    }

    private static boolean label(AccessibilityNodeInfo node, String name) {
        return name.equals(String.valueOf(node.getText())) || name.equals(String.valueOf(node.getContentDescription()));
    }

    private boolean has(String name) { return nodes().stream().anyMatch(n -> label(n, name)); }

    private AccessibilityNodeInfo find(String name, Predicate<AccessibilityNodeInfo> matches) {
        AccessibilityNodeInfo[] found = {null};
        waitFor(name, () -> (found[0] = nodes().stream().filter(matches).findFirst().orElse(null)) != null);
        return found[0];
    }

    private AccessibilityNodeInfo button(String name) {
        AccessibilityNodeInfo[] target = {null};
        waitFor("button " + name, () -> {
            for (var entry : nodes()) {
                if (!label(entry, name)) continue;
                for (var node = entry; ours(node); node = node.getParent()) {
                    if (node.isEnabled() && (node.isClickable() || node.getActionList()
                            .contains(AccessibilityNodeInfo.AccessibilityAction.ACTION_CLICK))) {
                        target[0] = node;
                        return true;
                    }
                }
            }
            return false;
        });
        return target[0];
    }

    private void click(String name) { press(button(name), name); }

    private void press(AccessibilityNodeInfo target, String name) {
        var root = ui.getRootInActiveWindow();
        check(ours(root) && target.getWindowId() == root.getWindowId()
            && target.performAction(AccessibilityNodeInfo.ACTION_CLICK), "Click " + name);
        runner.waitForIdleSync();
        SystemClock.sleep(220);
    }

    private void back() {
        check(ours(ui.getRootInActiveWindow()), "Expected Alarmin before Back");
        runner.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK);
        SystemClock.sleep(420);
        runner.announceHost(ui);
    }

    private void close() {
        if (activity != null) {
            runner.runOnMainSync(activity::finish);
            runner.waitForIdleSync();
            SystemClock.sleep(220);
            activity = null;
        }
    }

    private void launch(boolean enabled, int left, int right, boolean nested) {
        close();
        check(prefs.edit().putBoolean("tasks", true).putBoolean("task_swipes", enabled)
                .putBoolean("subtasks", nested).putInt("task_swipe_left", left)
                .putInt("task_swipe_right", right).commit(), "Task preferences");
        activity = runner.startActivitySync(new Intent().setClassName(APP, APP + ".expressive.ExpressiveMainActivity")
                .putExtra("tab", 1).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        runner.waitForIdleSync();
        button(ADD);
    }

    private void edit(String name, boolean save) {
        var input = find("task title", AccessibilityNodeInfo::isEditable);
        var args = new Bundle();
        args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, name);
        check(input.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args), "Edit task name");
        waitFor("edited title", () -> has(name));
        var fab = button(SAVE);
        check(!has("Отмена") && !SAVE.equals(String.valueOf(fab.getText())), "Text editor actions remain");
        if (save) {
            var reminder = button("Напоминание");
            if (reminder.isChecked()) click("Напоминание");
            check(!button("Напоминание").isChecked(), "Unexpected task reminder");
            if (name.equals(parent)) Shots.show("alpha4-task-editor");
            click(SAVE);
            waitFor("new task", () -> has(name) && has(ADD));
        } else {
            back();
            if (has(SAVE)) back();
            button(ADD);
        }
    }

    private void drag(float fraction) {
        var card = button(parent);
        var bounds = new Rect();
        card.getBoundsInScreen(bounds);
        check(bounds.width() > 0 && activity.hasWindowFocus() && ours(ui.getRootInActiveWindow()), "Task bounds");
        long start = SystemClock.uptimeMillis();
        for (int i=0; i<=14; ++i) {
            int type = i == 0 ? MotionEvent.ACTION_DOWN : i == 14 ? MotionEvent.ACTION_UP : MotionEvent.ACTION_MOVE;
            float x = bounds.exactCenterX() + bounds.width()*fraction*i/14f;
            var event = MotionEvent.obtain(start, SystemClock.uptimeMillis(), type, x, bounds.exactCenterY(), 0);
            event.setSource(InputDevice.SOURCE_TOUCHSCREEN);
            try { check(ui.injectInputEvent(event,true), "Swipe"); } finally { event.recycle(); }
            SystemClock.sleep(18);
        }
        runner.waitForIdleSync();
        SystemClock.sleep(400);
    }

    private void trash() {
        click("Дополнительно");
        click("Корзина");
        button("Очистить корзину");
    }
    private void exercise() {
        launch(true, 1, 2, true);
        click(ADD);
        edit(parent, false);
        counts(0,0);
        click(ADD);
        edit(parent, true);
        counts(1,0);
        long root = field(TASKS, parent, "_id");
        check(root > 0 && field(TASKS, parent, "notify_flag") == 0, "Task save");
        drag(-.14f);
        counts(1,0);
        button(ADD);
        drag(.44f);
        waitFor("swipe Today", () -> field(TASKS, parent, "due_day") == LocalDate.now().toEpochDay());
        check(field(TASKS, parent, "notify_flag") == 0, "Today changed reminder");
        drag(-.44f);
        counts(0,1);
        click("Отменить");
        counts(1,0);
        check(field(TASKS, parent, "_id") == root, "Undo task ID");
        Shots.report("PASS task editor, Back, swipe threshold, Today, trash and Undo");

        click(MORE);
        click("Добавить подзадачу");
        edit(child, true);
        counts(2,0);
        long sub = field(TASKS, child, "_id");
        check(sub > 0 && field(TASKS, child, "parent_id") == root, "Subtask missing");
        click(child);
        edit(edited, true);
        check(field(TASKS, edited, "_id") == sub, "Edited subtask ID");
        button(FOLD);
        Rect childBounds = new Rect();
        button(edited).getBoundsInScreen(childBounds);
        var checkbox = find("child checkbox", n -> {
            Rect r = new Rect();
            n.getBoundsInScreen(r);
            return label(n,"Завершить задачу") && n.isClickable() && childBounds.contains(r.centerX(), r.centerY());
        });
        press(checkbox, "complete child");
        waitFor("independent completion", () -> field(TASKS, edited,"state_id") == 0);
        check(field(TASKS, parent, "state_id") == 1, "Child completion changed parent");
        Shots.show("alpha4-subtasks");
        click(FOLD);
        waitFor("fold", () -> !has(edited) && has(EXPAND));
        click(EXPAND);
        waitFor("unfold", () -> has(edited) && has(FOLD));

        launch(false, 1, 2, false);
        waitFor("flat tasks", () -> has(edited) && has(parent));
        check(!has(FOLD), "Subtask toggle still visible");
        click(MORE);
        button("Удалить");
        check(!has("Добавить подзадачу"), "Can create disabled subtask");
        back();
        drag(-.44f);
        counts(2,0);
        check(field(TASKS, edited, "parent_id") == root, "Subtask link lost");
        launch(true, 0, 1, true);
        button(FOLD);
        drag(-.44f);
        counts(2,0);
        button(ADD);
        drag(.44f);
        counts(0,2);
        trash();
        Shots.show("alpha4-task-trash");
        click("Восстановить · " + parent);
        counts(2,0);
        waitFor("restored tree", () -> has("Корзина пуста"));
        back();
        button(FOLD);
        check(field(TASKS, edited, "parent_id") == root && field(TASKS, edited, "_id") == sub, "Restored hierarchy");
        Shots.report("PASS child editor, fold, hide and restore, disable swipes, remap, restore task tree");

        // Select the menu for the first (parent) row, above its child.
        click(MORE);
        click("Удалить");
        counts(0,2);
        trash();
        click(REMOVE + " · " + edited);
        click("Отмена");
        counts(0,2);
        click(REMOVE + " · " + edited);
        click(REMOVE);
        counts(0,1);
        check(field(TRASH, parent, "_id") == root, "Wrong trash item");
        click("Очистить корзину");
        click("Отмена");
        counts(0,1);
        click("Очистить корзину");
        isolated();
        check(count(TRASH) == 1 && field(TRASH, parent, "_id") == root, "Clear only the isolated test trash");
        click(REMOVE);
        counts(0,0);
        waitFor("trash cleared", () -> has("Корзина пуста"));
        Shots.report("PASS menu trash, confirm/cancel permanent deletion and clear");
    }

    private void cleanup() {
        isolated();
        for (String name : new String[]{edited, child, parent}) {
            app.getContentResolver().delete(TASKS, "_id>0 AND name=?", new String[]{name});
        }
        check(count(TASKS) == 0 && count(TRASH) == 0, "Task cleanup");
    }

    static String run(ProbeRunner runner, Context app) {
        var test = new ExpressiveTasksProbe(runner, app);
        test.isolated();
        check(test.prefs.getBoolean("expressive", false), "Select Expressive");
        check(test.count(TASKS) == 0 && test.count(TRASH) == 0, "Empty QA task database required");
        var before = test.prefs.getAll();
        try {
            test.exercise();
            return "PASS Expressive tasks, gestures, Undo, hierarchy, trash and cleanup";
        } finally {
            try {
                test.close();
                test.cleanup();
            } finally {
                var settings = test.prefs.edit();
                for (String key : KEYS) {
                    Object original = before.get(key);
                    if (original instanceof Boolean b) settings.putBoolean(key, b);
                    else if (original instanceof Integer i) settings.putInt(key, i);
                    else settings.remove(key);
                }
                check(settings.commit(), "Restore task preferences");
            }
        }
    }
}
