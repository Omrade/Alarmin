package com.omrade.alarmin.qa;

import android.content.Context;
import android.content.pm.ActivityInfo;
import android.database.Cursor;
import android.graphics.Rect;
import android.net.Uri;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.accessibility.AccessibilityNodeInfo;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** Real stopwatch tab in the current shell. Use only in an empty, isolated working database.
 * watchHistory5 → watchHistoryResume5, or watchHistoryBoot5 → reinstall -r / reboot → watchHistoryAfter5. */
final class HistoryProbe {
    private static final Uri TABLE = Uri.parse("content://com.omrade.alarmin.DatabaseProvider/custom/stopwatch_history");
    private static final String HISTORY = "История секундомера", SAVE = "Сохранить результат";
    private static final String SHOW = "Показывать кнопку истории", BUTTON = "stopwatch_history_button";
    private static final String EMPTY = "Сохранённых результатов пока нет";
    private static final int UP = KeyEvent.KEYCODE_VOLUME_UP, DOWN = KeyEvent.KEYCODE_VOLUME_DOWN;
    private final WatchKeysProbe tab;
    private final Context app;
    private final ModeProbe menu;

    private HistoryProbe(ProbeRunner runner, Context app) throws Exception {
        this.app = app;
        tab = new WatchKeysProbe(runner, app, true);
        menu = tab.menu;
    }

    private static void check(boolean ok, String why) { if (!ok) throw new AssertionError(why); }
    private void shot(String step) { Shots.show("alpha5-history-" + tab.shell + "-" + step); }
    private long updated() throws Exception {
        return app.getPackageManager().getPackageInfo(app.getPackageName(), 0).lastUpdateTime;
    }
    private static String time(long millis) {
        return String.format(Locale.ROOT, "%02d:%02d.%03d", millis / 60000, millis / 1000 % 60, millis % 1000);
    }

    private static final class Result {
        final long id, saved, total;
        final String run, name, snapshot;
        final long[] laps;

        Result(Cursor c) {
            id = c.getLong(0);
            run = c.getString(1);
            name = c.getString(2);
            saved = c.getLong(3);
            snapshot = c.getString(4);
            var fields = snapshot.split(":");
            check("1".equals(fields[0]) && "-1".equals(fields[2]) && "-1".equals(fields[3]), "Not a frozen snapshot");
            total = Long.parseLong(fields[1]);
            laps = new long[fields.length - 4];
            for (int i = 0; i < laps.length; i++) laps[i] = Long.parseLong(fields[i + 4]);
        }

        String date() {
            return new SimpleDateFormat("dd.MM.yyyy HH:mm:ss", Locale.ROOT).format(new Date(saved));
        }
        String exact() { return id + "/" + run + "/" + saved + "/" + snapshot + "/" + name; }
    }

    private List<Result> rows() {
        var config = app.getSharedPreferences("database", 0);
        check(config.getBoolean("custom_enabled", false) && tab.path.equals(config.getString("custom_folder", "")),
                "Isolated database changed");
        List<Result> result = new ArrayList<>();
        String[] columns = {"_id", "run_id", "title", "saved_at", "snapshot"};
        try (Cursor c = app.getContentResolver().query(TABLE, columns, null, null, "saved_at DESC, _id DESC")) {
            check(c != null, "History query failed");
            while (c.moveToNext()) result.add(new Result(c));
        }
        return result;
    }

    private void cleanup() {
        for (var row : rows()) {
            if (!tab.marker.getBoolean("ours:" + row.run, false)) continue;
            String[] args = {Long.toString(row.id), row.run};
            check(app.getContentResolver().delete(TABLE, "_id=? AND run_id=?", args) == 1, "Remove isolated history");
        }
        for (var row : rows()) check(!tab.marker.getBoolean("ours:" + row.run, false), "History cleanup incomplete");
        tab.restore();
    }

    private void action(String expected) {
        long end = SystemClock.elapsedRealtime() + 8000;
        int attempts = 0;
        do {
            var all = menu.nodes();
            var save = ModeProbe.find(all, SAVE);
            var history = ModeProbe.find(all, HISTORY);
            if (!all.isEmpty() && (save != null) == SAVE.equals(expected) && (history != null) == HISTORY.equals(expected)) {
                if (expected == null) return;
                var icon = save != null ? save : history;
                if (expected.contentEquals(String.valueOf(icon.getContentDescription()))
                        && (icon.getText() == null || icon.getText().length() == 0)) return;
            }
            if (++attempts % 5 == 0) tab.runner.announceHost(tab.runner.getUiAutomation(
                    android.app.UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES));
            SystemClock.sleep(160);
        } while (SystemClock.elapsedRealtime() < end);
        shot("action-failure");
        throw new AssertionError("Wrong stopwatch action, expected " + expected + ", nodes=" + menu.nodes().size());
    }

    private void toggle(boolean show) {
        tab.settings();
        menu.await(SHOW, false, true);
        menu.press(SHOW);
        check(tab.prefs.getBoolean(BUTTON, true) == show, "History button preference");
        if (!show) shot("disabled");
        tab.leave();
        action(show ? HISTORY : null);
    }

    private void enterName(String value) {
        var args = new Bundle();
        args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, value);
        long end = SystemClock.elapsedRealtime() + 4500;
        do {
            for (var node : menu.nodes()) {
                if (node.isEditable() && node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) {
                    menu.await(value, false, false);
                    return;
                }
            }
            SystemClock.sleep(160);
        } while (SystemClock.elapsedRealtime() < end);
        throw new AssertionError("Missing stopwatch title input");
    }

    private void create(int count, String title, boolean live, boolean visible) {
        var before = rows();
        tab.assigned(UP, true, 0);
        for (int i = 0; i < count; ++i) {
            SystemClock.sleep(140 + 110L * i);
            tab.assigned(UP, true, i + 1);
        }
        if (!live) tab.assigned(DOWN, false, count);
        menu.await(live ? "Пауза" : "Продолжить", true, true);
        String run = tab.watch.getString("run_id", "");
        check(!run.isEmpty() && !tab.marker.contains("ours:" + run)
                && tab.marker.edit().putBoolean("ours:" + run, true).commit(), "Expected distinct run ID");
        long[] state = tab.state(live, count);
        long origin = state[2] - state[1];
        long[] boundaries = Arrays.copyOfRange(state, 4, state.length);
        action(visible ? SAVE : null);
        if (count == 0) {
            menu.press(SAVE);
            menu.press("Отмена");
            menu.await("Продолжить", true, true);
            check(rows().isEmpty() && Arrays.equals(state, tab.state(false, 0)), "Cancel changed stopwatch");
        }
        if (!visible) {
            tab.overflow();
            menu.await(HISTORY, false, true);
            menu.await(SAVE, false, true);
            shot("menu");
        } else if (live) shot("running");
        long earliest = SystemClock.elapsedRealtime() - origin;
        menu.press(SAVE);
        menu.await("Сохранить", false, true);
        long latest = SystemClock.elapsedRealtime() - origin;
        var dialog = menu.nodes();
        if (title != null) enterName(title);
        if (live) {
            shot("dialog");
            SystemClock.sleep(1200);  // Recomputing the time on confirmation must fail the bound below.
        }
        menu.press("Сохранить");
        menu.await(live ? "Пауза" : "Продолжить", true, true);
        var saved = rows();
        check(saved.size() == before.size() + 1, "Missing or duplicate saved result");
        for (int i = 0; i < before.size(); ++i)
            check(before.get(i).exact().equals(saved.get(i + 1).exact()), "Earlier session changed");
        var first = saved.get(0);
        check(first.id > 0 && first.saved > 0 && run.equals(first.run)
                && (title != null ? title : "Замер " + first.date()).equals(first.name), "Saved run identity or title");
        check(Arrays.equals(boundaries, first.laps), "Stored laps changed");
        check(ModeProbe.find(dialog, time(first.total) + " · Кругов · " + count) != null,
                "Stored total or lap count differs from the save dialog");
        check(live ? first.total >= earliest && first.total <= latest : first.total == state[1], "Incorrect snapshot time");
        check(tab.marker.edit().putString("row:" + first.run, first.exact()).commit(), "Record expected result");
        long[] after = tab.state(live, count);
        check(run.equals(tab.watch.getString("run_id", null)) && Arrays.equals(boundaries,
                Arrays.copyOfRange(after, 4, after.length)), "Saving lost a lap or changed run");
        if (live) {
            check(after[2] - after[1] == origin, "Saving interrupted the running clock");
            tab.assigned(UP, true, count + 1);
            tab.assigned(DOWN, false, count + 1);
            check(tab.state(false, count + 1)[1] > first.total + 900, "Saving did not preserve elapsed time");
        } else {
            check(Arrays.equals(state, after), "Saving changed the paused time");
            action(visible ? HISTORY : null);
            tab.overflow();
            menu.await(HISTORY, false, true);
            check(ModeProbe.find(menu.nodes(), SAVE) == null, "Identical result can be saved again");
            menu.back();
        }
        tab.runner.announceHost(tab.runner.getUiAutomation(android.app.UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES));
        menu.await("Продолжить", true, true);
        menu.press("Сброс");
        menu.await("Старт", true, true);
        action(visible ? HISTORY : null);
        check(first.exact().equals(rows().get(0).exact()), "Reset modified a saved result");
    }

    private void details(Result row) {
        menu.await(row.name, true, true);
        menu.press(row.name);
        menu.await("Удалить результат", true, true);
        menu.await(row.name, false, false);
        menu.await(row.date(), false, false);
        menu.await(time(row.total), false, false);
        menu.await("Кругов · " + row.laps.length, false, false);
        long prev = 0;
        for (int i = 0; i < row.laps.length; ++i) {
            long lap = row.laps[i];
            menu.await("Круг " + (i + 1) + ". Время круга " + time(lap - prev)
                    + ". Общее время " + time(lap) + ".", false, false);
            prev = lap;
        }
    }

    private void list(List<Result> results, boolean visible, String stage) {
        if (!visible) tab.overflow();
        menu.press(HISTORY);
        menu.await(results.get(0).name, true, true);
        shot(stage);
        var position = new Rect();
        int previous = -1;
        for (var row : results) {
            var n = menu.await(row.name, false, false);
            n.getBoundsInScreen(position);
            check(position.top > previous, "Incorrect list order");
            previous = position.top;
            menu.await(row.date(), false, false);
            menu.await(time(row.total), false, false);
            menu.await("Кругов · " + row.laps.length, false, false);
        }
        details(results.get(0));
        shot(stage + "-detail");
        menu.back();
        menu.await(HISTORY, true, false);
    }

    private void deleteOne(List<Result> results) {
        var target = results.get(1);
        details(target);
        menu.press("Удалить результат");
        menu.await("Удалить результат?", false, false);
        shot("confirm");
        menu.press("Отмена");
        menu.await("Удалить результат", true, true);
        check(rows().size() == results.size(), "Delete cancellation lost data");
        menu.press("Удалить результат");
        menu.press("Удалить");
        menu.await(HISTORY, true, false);
        var left = rows();
        check(left.size() == 2 && left.get(0).exact().equals(results.get(0).exact())
                && left.get(1).exact().equals(results.get(2).exact()), "Deleted wrong result");
        menu.await(left.get(1).name, false, true);
        check(ModeProbe.find(menu.nodes(), target.name) == null, "Deleted result still visible");
        shot("deleted");
    }

    private String exercise(boolean boot) throws Exception {
        tab.prepare();
        check(tab.marker.edit().putLong("updated", updated()).commit(), "Record initial package time");
        tab.open();
        action(null);
        if (boot) {
            tab.historyFace(true);
        } else {
            tab.overflow();
            menu.press(HISTORY);
            menu.await(EMPTY, false, false);
            shot("empty");
            menu.back();
            menu.await("Старт", true, true);
            create(0, null, false, true);
            toggle(false);
            tab.styleMenu(0);
            menu.back();
            create(1, "Тест скорости", false, false);
            toggle(true);
        }
        create(3, "Тренировка бега", true, true);
        list(rows(), true, "list");
        menu.back();
        menu.await("Старт", true, true);
        if (!boot) toggle(false);
        else {
            check("1:0:-1:-1".equals(tab.raw()) && !tab.watch.contains("run_id")
                    && tab.prefs.getInt(tab.styleKey, -1) == WatchKeysProbe.ROMAN,
                    "Expected idle watch with Roman face before leaving history");
            check(tab.marker.edit().putInt(WatchKeysProbe.HISTORY_FACE, WatchKeysProbe.ROMAN).commit(),
                    "Mark prepared history profile");
        }
        return "PASS " + tab.shell + " live snapshot and subsequent keys, "
                + (boot ? "update or reboot before watchHistoryAfter5"
                : "0/1/3 laps, automatic and named, hidden save, list and details, run watchHistoryResume5");
    }

    private String resume(boolean boot) throws Exception {
        check(tab.marker.getBoolean("reboot", false) == boot, "Wrong continuation");
        int previous = tab.marker.getInt("boot", -1);
        boolean rebooted = previous >= 0 && tab.boot() > previous;
        boolean updated = updated() > tab.marker.getLong("updated", Long.MAX_VALUE);
        check(rebooted || android.os.Process.myPid() != tab.marker.getInt("pid", -1), "Expected new process");
        check(boot ? rebooted || updated : !rebooted && !updated, "Wrong package or reboot state");
        var results = rows();
        check(results.size() == (boot ? 1 : 3), "Saved count changed");
        for (var entry : results)
            check(entry.exact().equals(tab.marker.getString("row:" + entry.run, "")), "Saved record changed");
        check(tab.prefs.getBoolean(BUTTON, true) == boot, "Button preference lost");
        tab.open();
        // Pre-existing QA sessions do not have a face marker. Keep their original checks.
        if (boot && tab.marker.contains(WatchKeysProbe.HISTORY_FACE)) {
            check("1:0:-1:-1".equals(tab.raw()) && !tab.watch.contains("run_id"), "Not idle after history restart");
            check(tab.prefs.contains(tab.styleKey) && tab.prefs.getInt(tab.styleKey, -1)
                    == tab.marker.getInt(WatchKeysProbe.HISTORY_FACE, -1), "Lost history face");
            tab.historyFace(false);
            Shots.report("PASS " + tab.shell + " Roman face and selected menu item after update or reboot");
        }
        action(boot ? HISTORY : null);
        list(results, boot, rebooted ? "reboot" : updated ? "updated" : "restart");
        if (!boot) deleteOne(results);
        menu.back();
        menu.await("Старт", true, true);
        if (!boot) toggle(true);
        action(HISTORY);
        return "PASS " + tab.shell + " history retained by ID, title, time and exact laps. Updated=" + updated
                + " reboot=" + rebooted + (boot ? "" : " hidden menu, delete cancel, single deletion and restore button");
    }

    static String run(ProbeRunner runner, Context app, String test) throws Exception {
        var probe = new HistoryProbe(runner, app);
        var tab = probe.tab;
        boolean begin = test.equals("watchHistory5") || test.equals("watchHistoryBoot5");
        boolean boot = test.equals("watchHistoryBoot5") || test.equals("watchHistoryAfter5");
        boolean clean = test.equals("watchHistoryClean5");
        if (begin) {
            check(probe.rows().isEmpty(), "Empty isolated stopwatch history required");
            tab.isolate(boot);
        } else {
            if (clean && tab.marker.getAll().isEmpty()) return "PASS no pending history test";
            check(tab.path.equals(tab.marker.getString("path", null)) && tab.shell.equals(tab.marker.getString("shell", null)),
                    "Missing history QA session in this shell");
        }
        boolean keep = false;
        runner.setQaOrientation(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);
        try {
            if (clean) return "PASS restored history QA preferences and removed test rows";
            if (!begin) return probe.resume(boot);
            String message = probe.exercise(boot);
            keep = true;
            return message;
        } finally {
            try { tab.close(); }
            finally {
                runner.setQaOrientation(-1);
                if (!keep) probe.cleanup();
            }
        }
    }
}
