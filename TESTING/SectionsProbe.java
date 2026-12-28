package com.omrade.alarmin.qa;

import android.Manifest;
import android.app.Activity;
import android.app.Instrumentation;
import android.app.ListFragment;
import android.app.UiAutomation;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.ListView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;

/** Exercise the real list, editor and Save controls. Only local records on a clean test installation. */
public final class SectionsProbe {
    private static final String APP = "com.omrade.alarmin";
    private static final String LOG = "AlarminProbe";
    private static final long TIMEOUT = 12000;
    private final Instrumentation runner;
    private final Context app;
    private final boolean modern, events;
    private final Uri rows;
    private final String column, section, add;
    private final String first = "QA-" + UUID.randomUUID().toString().replace("-", "").substring(0, 18);
    private final String revised = first + "-2";
    private final String[] names = {first, revised};
    private Activity home, editor;
    private UiAutomation ui;

    private SectionsProbe(Instrumentation runner, Context app, boolean modern, boolean events) {
        this.runner = runner;
        this.app = app;
        this.modern = modern;
        this.events = events;
        this.rows = Uri.parse("content://" + APP + ".DatabaseProvider/" + (events ? "custom/events" : "tasks"));
        this.column = events ? "title" : "name";
        this.section = events ? "events" : "tasks";
        this.add = events ? "Добавить событие" : "Добавить задачу";
    }

    private static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
    }

    private <T> T main(Callable<T> code) throws Exception {
        FutureTask<T> call = new FutureTask<>(code);
        new Handler(Looper.getMainLooper()).post(call);
        return call.get(TIMEOUT, TimeUnit.MILLISECONDS);
    }

    private static void until(String what, Callable<Boolean> condition) throws Exception {
        long end = SystemClock.elapsedRealtime() + TIMEOUT;
        do {
            if (condition.call()) return;
            SystemClock.sleep(130);
        } while (SystemClock.elapsedRealtime() < end);
        throw new AssertionError(what);
    }

    private void localOnly() {
        check(APP.equals(app.getPackageName()), "Expected Alarmin target context");
        check(Looper.myLooper() != Looper.getMainLooper(), "Instrumentation worker required");
        if (events) {
            for (String p : new String[]{Manifest.permission.READ_CONTACTS, Manifest.permission.READ_CALENDAR,
                    Manifest.permission.WRITE_CALENDAR}) {
                check(app.checkSelfPermission(p) != PackageManager.PERMISSION_GRANTED,
                        "Local event probe requires a test installation without contacts/calendar permissions");
            }
        }
        try (Cursor c = app.getContentResolver().query(rows, new String[]{"_id"}, "_id>0", null, null)) {
            check(c != null && !c.moveToFirst(), "Expected an empty section. No changes made");
        }
    }

    private String match() {
        return "_id>0 AND " + column + " IN (?,?)";
    }

    private String verify(String wanted) throws Exception {
        String[] result = {null};
        until("Saved name not found in provider", () -> {
            String[] fields = events
                    ? new String[]{"_id", "title", "reminder", "event_key", "calendar_id", "calendar_event_id"}
                    : new String[]{"_id", "name", "notify_flag"};
            try (Cursor c = app.getContentResolver().query(rows, fields, match(), names, null)) {
                if (c == null || !c.moveToFirst()) return false;
                check(c.getCount() == 1, "Edit inserted a second QA row");
                if (!wanted.equals(c.getString(1))) return false;
                check(c.getInt(2) == 0, "Reminder unexpectedly enabled");
                if (events) check(c.getLong(4) == 0 && c.getLong(5) == 0 && !c.isNull(3),
                        "Expected an unlinked local event");
                result[0] = c.getString(0) + (events ? "/" + c.getString(3) : "");
                return true;
            }
        });
        return result[0];
    }

    private void cleanup() {
        // Discover the exact generated names even if the UI failed between insert and verification.
        List<String[]> keys = new ArrayList<>();
        String[] fields = events ? new String[]{"_id", "title", "event_key"} : new String[]{"_id", "name"};
        try (Cursor c = app.getContentResolver().query(rows, fields, match(), names, null)) {
            check(c != null, "QA cleanup query failed");
            while (c.moveToNext()) {
                check(first.equals(c.getString(1)) || revised.equals(c.getString(1)), "Unexpected cleanup name");
                keys.add(events ? new String[]{c.getString(0), c.getString(1), c.getString(2)}
                        : new String[]{c.getString(0), c.getString(1)});
            }
        }
        for (String[] key : keys) {
            String where = events ? "_id=? AND title=? AND event_key=? AND calendar_id=0 AND calendar_event_id=0"
                    : "_id=? AND name=?";
            app.getContentResolver().delete(rows, where, key);
        }
        try (Cursor c = app.getContentResolver().query(rows, new String[]{"_id"}, match(), names, null)) {
            check(c != null && !c.moveToFirst(), "QA cleanup incomplete");
        }
    }

    private int id(String name) {
        int id = app.getResources().getIdentifier(name, "id", APP);
        check(id != 0, "Missing control " + name);
        return id;
    }

    // Classic has several instances of btn_add in the pager. Resolve it inside the intended page.
    private boolean classicRow(String title, boolean open) {
        var page = home.getFragmentManager().findFragmentByTag("classic:" + (events ? "EVENTS" : "TASKS"));
        if (!(page instanceof ListFragment) || !page.isVisible() || !page.getUserVisibleHint()
                || !home.hasWindowFocus()) return false;
        if (title == null) {
            View button = page.getView().findViewById(id("btn_add"));
            return button != null && button.isShown() && button.isEnabled() && button.performClick();
        }
        ListView list = ((ListFragment) page).getListView();
        for (int i = 0; i < list.getChildCount(); i++) {
            View item = list.getChildAt(i);
            TextView label = item.findViewById(events ? android.R.id.text1 : id("name_textview"));
            if (label == null || !label.isShown() || !title.contentEquals(label.getText())) continue;
            int pos = list.getFirstVisiblePosition() + i;
            return !open || list.performItemClick(item, pos, list.getItemIdAtPosition(pos));
        }
        return false;
    }

    private void classicSave(String previous, String value) throws Exception {
        String cls = APP + (events ? ".events.EventEditor" : ".tasks.TaskInfoActivity");
        var monitor = runner.addMonitor(cls, null, false);
        try {
            until("Classic list control missing", () -> main(() -> classicRow(previous, true)));
            editor = runner.waitForMonitorWithTimeout(monitor, TIMEOUT);
        } finally {
            runner.removeMonitor(monitor);
        }
        check(editor != null && cls.equals(editor.getClass().getName()), "Classic editor did not open");
        until("Classic editor not ready", () -> main(() -> editor.hasWindowFocus()
                && editor.findViewById(id("name_edit")) != null));
        main(() -> {
            EditText field = editor.findViewById(id("name_edit"));
            if (previous != null) check(previous.contentEquals(field.getText()), "Wrong Classic row opened");
            field.setText(value);
            check(value.contentEquals(field.getText()), "Classic input failed");
            CheckBox notify = editor.findViewById(id(events ? "event_reminder" : "task_notify_enabled_checkbox"));
            if (notify.isChecked()) notify.performClick();
            check(!notify.isChecked(), "Cannot disable Classic reminder");
            return null;
        });
        check(runner.invokeMenuActionSync(editor, id("action_positive"), 0), "Classic Save missing");
        until("Classic Save did not close the editor", () -> editor.isFinishing() || editor.isDestroyed());
        editor = null;
    }

    private static boolean ours(AccessibilityNodeInfo n) {
        return n != null && APP.equals(String.valueOf(n.getPackageName()));
    }

    private static void collect(AccessibilityNodeInfo n, List<AccessibilityNodeInfo> result, int depth) {
        if (!ours(n) || depth > 32 || result.size() >= 400) return;
        result.add(n);
        for (int i = 0; i < n.getChildCount(); i++) collect(n.getChild(i), result, depth + 1);
    }

    private List<AccessibilityNodeInfo> nodes() {
        if (Build.VERSION.SDK_INT >= 34) ui.clearCache();
        List<AccessibilityNodeInfo> nodes = new ArrayList<>();
        var root = ui.getRootInActiveWindow();
        if (ours(root)) {
            if (Build.VERSION.SDK_INT < 34) root.refresh();
            collect(root, nodes, 0);
        }
        return nodes;
    }

    private static boolean label(AccessibilityNodeInfo n, String value) {
        if (value.equals(String.valueOf(n.getContentDescription()))) return true;
        String text = String.valueOf(n.getText());
        return text.equals(value) || value.startsWith("QA-") && text.contains(value);
    }

    private boolean act(AccessibilityNodeInfo node, int action, Bundle args) {
        var root = ui.getRootInActiveWindow();
        return ours(root) && ours(node) && root.getWindowId() == node.getWindowId() && node.isVisibleToUser()
                && node.isEnabled() && node.performAction(action, args);
    }

    private AccessibilityNodeInfo find(String what, Predicate<AccessibilityNodeInfo> predicate,
                                       boolean scroll) {
        long end = SystemClock.elapsedRealtime() + TIMEOUT;
        int scans = 0;
        do {
            var current = nodes();
            for (var item : current) {
                if (item.isVisibleToUser() && item.isEnabled() && predicate.test(item)) return item;
            }
            ++scans;
            if (Build.VERSION.SDK_INT < 34 && scans % 5 == 0 && runner instanceof ProbeRunner probe)
                probe.announceHost(ui);
            if (scroll && scans % 4 == 0) {
                for (var item : current) {
                    if (item.isScrollable() && !item.isEditable()
                            && act(item, AccessibilityNodeInfo.ACTION_SCROLL_FORWARD, null)) {
                        SystemClock.sleep(480);
                        break;
                    }
                }
            }
            SystemClock.sleep(125);
        } while (SystemClock.elapsedRealtime() < end);
        throw new AssertionError("Missing Expressive control " + what);
    }

    private AccessibilityNodeInfo text(String name, boolean scroll) {
        return find(name.startsWith("QA-") ? "QA row" : name, n -> label(n, name) && !n.isEditable(), scroll);
    }

    private void click(String name) {
        var node = text(name, name.startsWith("QA-"));
        for (int depth = 0; depth < 8 && ours(node); depth++, node = node.getParent()) {
            if (node.isClickable() || node.getActionList().contains(AccessibilityNodeInfo.AccessibilityAction.ACTION_CLICK)) {
                check(!node.isEditable() && !node.isCheckable()
                        && act(node, AccessibilityNodeInfo.ACTION_CLICK, null), "Expressive click failed");
                return;
            }
        }
        throw new AssertionError("No clickable app parent");
    }

    private AccessibilityNodeInfo reminder(boolean requireOff) {
        long end = SystemClock.elapsedRealtime() + TIMEOUT;
        int scans = 0;
        do {
            // Compose can put the switch's content description in a child
            // of the checkable semantics node. Never use an unrelated toggle.
            var all = nodes();
            for (var n : all) {
                if (!label(n, "Напоминание") || !n.isVisibleToUser()) continue;
                for (int i=0; i<4 && ours(n); i++,n=n.getParent()) {
                    if (n.isCheckable() && n.isVisibleToUser() && n.isEnabled()
                            && (!requireOff || !n.isChecked())) return n;
                }
            }
            if (++scans % 5 == 0) {
                for (var n : all) if (n.isVisibleToUser() && n.isScrollable() && !n.isEditable()
                        && act(n, AccessibilityNodeInfo.ACTION_SCROLL_FORWARD, null)) {
                    SystemClock.sleep(450);
                    break;
                }
            }
            SystemClock.sleep(160);
        } while (SystemClock.elapsedRealtime()<end);
        throw new AssertionError("Reminder toggle not found");
    }

    private void modernSave(String previous, String value) {
        click(previous == null ? add : previous);
        text(events ? (previous == null ? "Новое событие" : "Параметры события") : "Параметры задачи", false);
        var field = find("editor name", n -> n.isEditable() && (previous == null || label(n, previous)), false);
        Bundle args = new Bundle();
        args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, value);
        check(act(field, AccessibilityNodeInfo.ACTION_SET_TEXT, args), "Compose name input failed");
        find("typed name", n -> n.isEditable() && label(n, value), false);
        var notify = reminder(false);
        if (notify.isChecked()) {
            check(act(notify, AccessibilityNodeInfo.ACTION_CLICK, null), "Cannot disable Expressive reminder");
            reminder(true);
        }
        var save = find("save checkmark", n -> "Сохранить".equals(String.valueOf(n.getContentDescription()))
                && !n.isEditable(), false);
        for (int i = 0; i < 4 && ours(save) && !save.isClickable(); i++) save = save.getParent();
        check(ours(save) && save.isClickable() && !save.isCheckable(), "Missing save action");
        check(nodes().stream().noneMatch(n -> n.isVisibleToUser()
                && ("Сохранить".equals(String.valueOf(n.getText())) || "Отмена".equals(String.valueOf(n.getText())))),
                "Visible text actions in editor");
        check(act(save, AccessibilityNodeInfo.ACTION_CLICK, null), "Could not save with checkmark");
        // Repeat on the same accessible element only. A stale node may have been removed already.
        if (previous == null && save.refresh() && "Сохранить".equals(String.valueOf(save.getContentDescription())))
            act(save, AccessibilityNodeInfo.ACTION_CLICK, null);
        text(add, false);
    }

    private void discardDraft() {
        click(add);
        var field = find("editor name", AccessibilityNodeInfo::isEditable, false);
        var args = new Bundle();
        args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, first);
        check(act(field, AccessibilityNodeInfo.ACTION_SET_TEXT, args), "Draft input failed");
        find("unsaved name", n -> n.isEditable() && label(n, first), false);
        check(ours(ui.getRootInActiveWindow()), "Editor lost focus");
        runner.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK);
        SystemClock.sleep(600);
        if (ours(ui.getRootInActiveWindow()) && nodes().stream().anyMatch(n -> n.isEditable() && label(n, first)))
            runner.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK); // IME consumed first Back.
        text("Отменить изменения?", false);
        click("Отменить");
        text(add, false);
        localOnly();
        Shots.report("PASS Back discarded unsaved " + section + " draft");
    }

    private void finish(Activity a) throws Exception {
        if (a != null && !a.isFinishing() && !a.isDestroyed())
            main(() -> { a.finish(); return null; });
    }

    private String exercise() throws Exception {
        localOnly();
        SharedPreferences prefs = app.createDeviceProtectedStorageContext()
                .getSharedPreferences("appearance", Context.MODE_PRIVATE);
        check(prefs.getBoolean("expressive", false) == modern, "Select the expected shell first");
        String[] keys = {"tasks", "events"};
        boolean[] exists = {prefs.contains(keys[0]), prefs.contains(keys[1])};
        boolean[] before = {prefs.getBoolean(keys[0], false), prefs.getBoolean(keys[1], false)};
        try {
            check(prefs.edit().putBoolean("tasks", !events).putBoolean("events", events).commit(),
                    "Cannot expose test section");
            home = runner.startActivitySync(new Intent().setClassName(APP, APP + (modern
                    ? ".expressive.ExpressiveMainActivity" : ".MainActivity"))
                    .putExtra("tab", events ? 2 : 1).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            check(home != null && APP.equals(home.getPackageName()), "Wrong test activity");
            if (modern) {
                ui = runner.getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES);
                runner.waitForIdleSync();
                discardDraft();
            }
            if (modern) modernSave(null, first); else classicSave(null, first);
            String key = verify(first);
            Log.i(LOG, "PASS create local " + section + " without reminder");
            if (modern) modernSave(first, revised); else classicSave(first, revised);
            check(key.equals(verify(revised)), "Editing replaced the original record");
            if (modern) text(revised, true);
            else until("Revised Classic row not visible", () -> main(() -> classicRow(revised, false)));
            Log.i(LOG, "PASS rename, original id and visible updated name");
        } finally {
            try {
                try { finish(editor); finish(home); } finally { cleanup(); }
            } finally {
                var restore = prefs.edit();
                for (int i = 0; i < keys.length; i++) {
                    if (exists[i]) restore.putBoolean(keys[i], before[i]); else restore.remove(keys[i]);
                }
                check(restore.commit(), "Cannot restore section visibility");
            }
        }
        return "PASS " + (modern ? "Expressive " : "Classic ") + section
                + " create, edit, verify provider and list, cleanup and restore";
    }

    public static String run(Instrumentation runner, Context app, boolean modern, boolean events) throws Exception {
        return new SectionsProbe(runner, app, modern, events).exercise();
    }
}
