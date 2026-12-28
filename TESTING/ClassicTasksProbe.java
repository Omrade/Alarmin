package com.omrade.alarmin.qa;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.DialogFragment;
import android.app.ListFragment;
import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.ListView;
import android.widget.TextView;
import java.time.LocalDate;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;

/** Requires an isolated QA working database. Test rows never schedule real reminders. */
public final class ClassicTasksProbe {
    private static final String APP = "com.omrade.alarmin";
    private static final String PROVIDER = "content://" + APP + ".DatabaseProvider/";
    private static final Uri TASKS = Uri.parse(PROVIDER + "tasks");
    private static final Uri RAW = Uri.parse(PROVIDER + "custom/tasks");
    private static final Uri TRASH = Uri.parse(PROVIDER + "task_trash");
    private static final String[] KEYS = {"tasks","task_swipes","task_swipe_left","task_swipe_right","subtasks"};
    private final String parent = "CT-" + UUID.randomUUID().toString().substring(0, 10);
    private final String child = parent + "-1", sibling = parent + "-2";
    private final ProbeRunner runner;
    private final Context app;
    private final SharedPreferences prefs;
    private final ContentResolver resolver;
    private Activity home, editor;

    private ClassicTasksProbe(ProbeRunner runner, Context app) {
        this.app = app;
        this.runner = runner;
        resolver = app.getContentResolver();
        prefs = app.createDeviceProtectedStorageContext().getSharedPreferences("appearance", 0);
    }

    private static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError("Classic tasks: " + what);
    }

    private void isolated() {
        var config = app.getSharedPreferences("database", 0);
        String path = app.getSharedPreferences("qa_alpha_3_update_work", 0).getString("path", "");
        check(config.getBoolean("custom_enabled", false) && path.startsWith(app.getFilesDir() + "/alarmin-qa3-")
                && path.equals(config.getString("custom_folder", null)), "Isolated task test database required");
    }

    private long field(Uri table, String name, String column) {
        try (var rows = resolver.query(table, new String[]{column}, "name=?", new String[]{name}, null)) {
            check(rows != null && rows.getCount() <= 1, "Unique test row " + name);
            return rows.moveToFirst() ? rows.getLong(0) : -1;
        }
    }

    private int count(Uri table) {
        try (var rows = resolver.query(table, new String[]{"name"}, "_id>0", null, null)) {
            check(rows != null, "Task query");
            while (rows.moveToNext()) {
                String name = rows.getString(0);
                check(parent.equals(name) || child.equals(name) || sibling.equals(name), "Unexpected task");
            }
            return rows.getCount();
        }
    }

    private <T> T main(Callable<T> code) throws Exception {
        FutureTask<T> call = new FutureTask<>(code);
        runner.runOnMainSync(call);
        return call.get();
    }

    private void until(String what, Callable<Boolean> condition) throws Exception {
        long end = SystemClock.elapsedRealtime() + 10000;
        do {
            if (main(condition)) return;
            SystemClock.sleep(120);
        } while (SystemClock.elapsedRealtime() < end);
        throw new AssertionError(what);
    }

    private int id(String name) {
        int resource = app.getResources().getIdentifier(name, "id", APP);
        check(resource != 0, "Missing control " + name);
        return resource;
    }

    private ListFragment page() {
        return (ListFragment)home.getFragmentManager().findFragmentByTag("classic:TASKS");
    }

    private View row(String text) {
        if (page() == null || !page().isVisible() || !home.hasWindowFocus()) return null;
        ListView list = page().getListView();
        for (int i = 0; i < list.getChildCount(); i++) {
            View view = list.getChildAt(i);
            TextView label = view.findViewById(id("name_textview"));
            if (label != null && text.contentEquals(label.getText())) return view;
        }
        return null;
    }

    private void launch(boolean nested, boolean swipes) {
        close();
        check(prefs.edit().putBoolean("tasks", true).putBoolean("task_swipes", swipes)
                .putBoolean("subtasks", nested).putInt("task_swipe_left", 1)
                .putInt("task_swipe_right", 2).commit(), "Configure Classic");
        home = runner.startActivitySync(new Intent().setClassName(APP, APP + ".MainActivity")
                .putExtra("tab", 1).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        runner.waitForIdleSync();
    }

    private void close() {
        for (Activity current : new Activity[]{editor, home}) {
            if (current != null) runner.runOnMainSync(current::finish);
        }
        runner.waitForIdleSync();
        editor = home = null;
    }

    private long add(String name, long parentId) {
        ContentValues values = new ContentValues();
        values.put("name", name);
        values.put("notify_flag", 0);
        values.put("state_id", 1);
        values.put("parent_id", parentId);
        return ContentUris.parseId(resolver.insert(TASKS, values));
    }

    private void createChild() throws Exception {
        String cls = APP + ".tasks.TaskInfoActivity";
        var monitor = runner.addMonitor(cls, null, false);
        try {
            until("Add subtask", () -> row(parent) != null && row(parent).findViewById(id("task_child_action")).performClick());
            editor = runner.waitForMonitorWithTimeout(monitor, 10000);
        } finally {
            runner.removeMonitor(monitor);
        }
        check(editor != null, "Open subtask editor");
        until("Subtask ready", () -> editor.hasWindowFocus() && editor.findViewById(id("name_edit")) != null);
        runner.runOnMainSync(() -> {
            ((EditText) editor.findViewById(id("name_edit"))).setText(child);
            CheckBox notify = editor.findViewById(id("task_notify_enabled_checkbox"));
            if (notify.isChecked()) notify.performClick();
        });
        check(runner.invokeMenuActionSync(editor, id("action_positive"), 0), "Save subtask");
        until("Subtask visible", () -> row(child) != null);
        editor = null;
    }

    private void swipe(float distance) throws Exception {
        until("Parent visible", () -> row(parent) != null);
        runner.runOnMainSync(() -> {
            View item = row(parent);
            int[] xy = new int[2];
            item.getLocationInWindow(xy);
            long start = SystemClock.uptimeMillis();
            for (int i = 0; i <= 12; i++) {
                int phase = i == 0 ? MotionEvent.ACTION_DOWN : i == 12 ? MotionEvent.ACTION_UP : MotionEvent.ACTION_MOVE;
                MotionEvent move = MotionEvent.obtain(start, start + i * 12L, phase,
                        xy[0] + item.getWidth() * (0.5f + distance * i / 12f), xy[1] + item.getHeight() / 2f, 0);
                try { home.dispatchTouchEvent(move); } finally { move.recycle(); }
            }
        });
        runner.waitForIdleSync();
    }

    private boolean action(String name, long key) throws Exception {
        return (Boolean)Class.forName(APP + ".tasks.TaskActions", true, app.getClassLoader())
                .getMethod(name, Context.class, long.class).invoke(null, app, key);
    }

    private void checkDisposable(long key, String name, boolean removed) throws Exception {
        long epoch = System.currentTimeMillis();
        ContentValues values = new ContentValues();
        values.put("state_id", 1);
        values.put("notify_flag", 1);
        values.put("repeat_id", 25);
        values.put("notify_next_millis", epoch);
        // Only invoke the state transition following successful delivery. No audible signal or AlarmManager.
        check(resolver.update(RAW, values, "_id=?", new String[]{Long.toString(key)}) == 1, "Seed disposable");
        Class<?> info = Class.forName(APP + ".tasks.TaskInfo", true, app.getClassLoader());
        var task = info.getMethod("createById", Context.class, long.class).invoke(null, app, key);
        var advance = Class.forName(APP + ".tasks.TaskReminders", true, app.getClassLoader())
                .getDeclaredMethod("advance", ContentResolver.class, info, long.class);
        advance.setAccessible(true);
        check((Boolean)advance.invoke(null, resolver, task, epoch), "Advance once");
        check(field(removed ? TRASH : TASKS, name, "state_id") == 0, "Disposable complete");
        check(!(Boolean)advance.invoke(null, resolver, task, epoch), "Reject stale occurrence");
    }

    private void exercise() throws Exception {
        long root = add(parent, 0);
        launch(true, true);
        createChild();
        long kid = field(TASKS, child, "_id");
        check(kid > 0 && field(TASKS, child, "parent_id") == root, "Saved hierarchy");
        until("Fold", () -> row(parent).findViewById(id("task_child_action")).performClick());
        until("Hidden", () -> row(child) == null && page().getListView().getCount() == 1);
        until("Unfold", () -> row(parent).findViewById(id("task_child_action")).performClick());
        until("Complete child", () -> row(child) != null && row(child).findViewById(id("state_layout")).performClick());
        check(field(RAW, child, "state_id") == 0 && field(RAW, parent, "state_id") == 1, "Independent completion");
        swipe(-.08f);
        check(count(TRASH) == 0, "Short swipe");
        swipe(.45f);
        check(field(TASKS, parent, "due_day") == LocalDate.now().toEpochDay()
                && field(TASKS, parent, "notify_flag") == 0, "Today");
        swipe(-.45f);
        check(count(RAW) == 0 && count(TRASH) == 2, "Trash hidden from scheduler");
        until("Undo", () -> page().getView().findViewById(id("task_undo")).performClick());
        check(count(TRASH) == 0 && field(TASKS, child, "parent_id") == root, "Undo hierarchy");
        launch(false, false);
        until("Flat list", () -> row(child) != null && row(parent) != null
                && !row(parent).findViewById(id("task_child_action")).isShown());
        swipe(-.45f);
        check(count(TRASH) == 0 && field(RAW, child, "parent_id") == root, "Disabled gestures preserve data");
        launch(true, true);
        until("Hierarchy restored", () -> row(child) != null && row(child).getPaddingStart() > row(parent).getPaddingStart());
        long other = add(sibling, root);
        check(action("trash", kid) && action("trash", root), "Separate and group removal");
        check(runner.invokeMenuActionSync(home, id("task_trash_menu"), 0), "Trash menu");
        until("Trash dialog", () -> {
            var dialog = (DialogFragment)page().getChildFragmentManager().findFragmentByTag("task-trash");
            if (dialog == null || !(dialog.getDialog() instanceof AlertDialog alert) || !alert.isShowing()) return false;
            if (!alert.getButton(AlertDialog.BUTTON_NEGATIVE).isEnabled()) return false;
            dialog.dismiss();
            return true;
        });
        close();
        check(action("restore", root) && field(TRASH, child, "_id") == kid && count(TASKS) == 2, "Independent trash");
        check(action("trash", root) && action("restore", kid) && field(TASKS, parent, "_id") == root
                && field(TRASH, sibling, "trashed_by") == other, "Restore child with parent only");
        check(action("restore", other), "Restore sibling");
        checkDisposable(root, parent, false);
        checkDisposable(kid, child, true);
        check(action("trash", root) && action("purge", root), "Purge full tree");
        check(count(TRASH) == 0 && count(RAW) == 0, "No orphan");
    }

    static String run(ProbeRunner runner, Context app) throws Exception {
        var test = new ClassicTasksProbe(runner, app);
        test.isolated();
        check(!test.prefs.getBoolean("expressive", false), "Select Classic");
        check(test.count(TASKS) == 0 && test.count(TRASH) == 0, "Empty QA tables required");
        var before = test.prefs.getAll();
        try {
            test.exercise();
            return "PASS Classic: child editor, fold, completion, swipes, Undo, disabled/flat list, trash, restore, disposal";
        } finally {
            try {
                test.close();
                test.isolated();
                for (String name : new String[]{test.child, test.sibling, test.parent})
                    test.resolver.delete(TASKS, "_id>0 AND name=?", new String[]{name});
                check(test.count(TASKS) == 0 && test.count(TRASH) == 0, "Cleanup");
            } finally {
                var settings = test.prefs.edit();
                for (String key : KEYS) {
                    Object original = before.get(key);
                    if (original instanceof Boolean b) settings.putBoolean(key, b);
                    else if (original instanceof Integer i) settings.putInt(key, i);
                    else settings.remove(key);
                }
                check(settings.commit(), "Restore preferences");
            }
        }
    }
}
