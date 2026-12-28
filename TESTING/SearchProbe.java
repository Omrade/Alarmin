package com.omrade.alarmin.qa;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.graphics.Rect;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.inputmethod.InputMethodManager;

import java.lang.reflect.Method;
import java.util.List;

/** search5 → new instrumentation process → searchAfter5. searchClean5 recovers an interrupted pair. */
final class SearchProbe {
    private static final String APP = "com.omrade.alarmin", ADVANCED = "settings_advanced";
    private static final String SEARCH = "Поиск по настройкам", CLEAR = "Очистить запрос";
    private static final String EMPTY = "Ничего не найдено", MISS = "НеизвестныйПараметр7391";
    private static final String[] TERMS = {
            "Будильник", "Звук", "Вибрация", "Откладывание", "Уведомления", "Пропуск",
            "Задачи", "Подзадачи", "События", "Контакты", "Календарь", "Таймер", "Секундомер",
            "Мировое время", "Виджеты", "Прозрачность", "Циферблат", "Секунды", "Тема",
            "Интерфейс", "Иконка", "История секундомера", "Кнопки громкости"
    };

    private final ProbeRunner runner;
    private final Context app;
    private final ModeProbe menu;
    private final SharedPreferences prefs, marker;
    private final String path, shell;
    private final boolean modern;
    private final Method lookup;
    private Method indexedSearch;
    private Object index;
    private Activity root, search;
    private int baseline;

    private SearchProbe(ProbeRunner runner, Context app) throws Exception {
        this.runner = runner;
        this.app = app;
        var db = app.getSharedPreferences("database", 0);
        path = app.getSharedPreferences("qa_alpha_3_update_work", 0).getString("path", "");
        check(APP.equals(app.getPackageName()) && db.getBoolean("custom_enabled", false)
                && path.startsWith(app.getFilesDir() + "/alarmin-qa3-")
                && path.equals(db.getString("custom_folder", null)), "Isolated search session required");
        prefs = app.createDeviceProtectedStorageContext().getSharedPreferences("appearance", 0);
        marker = app.getSharedPreferences("qa_search5", 0);
        modern = prefs.getBoolean("expressive", false);
        shell = modern ? "expressive" : "classic";
        menu = new ModeProbe(runner, app);
        lookup = Class.forName(APP + ".settings.SettingsSearch", true, app.getClassLoader())
                .getMethod("search", Context.class, String.class);
    }

    private static void check(boolean ok, String why) { if (!ok) throw new AssertionError(why); }
    private void shot(String step) { Shots.show("alpha5-search-" + shell + "-" + step); }

    private void prepare() {
        check(marker.getAll().isEmpty(), "Finish pending search test first");
        var save = marker.edit().putString("path", path).putString("shell", shell)
                .putInt("pid", android.os.Process.myPid());
        if (prefs.contains(ADVANCED)) save.putBoolean(ADVANCED, prefs.getBoolean(ADVANCED, false));
        check(save.commit(), "Cannot save search test preferences");
    }

    private void restore() {
        var edit = prefs.edit();
        if (marker.contains(ADVANCED)) edit.putBoolean(ADVANCED, marker.getBoolean(ADVANCED, false));
        else edit.remove(ADVANCED);
        check(edit.commit() && marker.edit().clear().commit(), "Cannot restore settings mode");
    }

    private static Rect bounds(AccessibilityNodeInfo node) {
        Rect rect = new Rect();
        node.getBoundsInScreen(rect);
        return rect;
    }

    private int bottom(Activity activity) {
        Rect frame = new Rect();
        runner.runOnMainSync(() -> activity.getWindow().getDecorView().getWindowVisibleDisplayFrame(frame));
        return frame.bottom;
    }

    private void keepAwake(Activity activity) {
        runner.runOnMainSync(() -> activity.getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON));
    }

    private void launch() {
        root = runner.startActivitySync(new Intent().setClassName(APP, APP + (modern
                ? ".expressive.ExpressiveMainActivity" : ".settings.SettingsActivity"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
        keepAwake(root);
        if (modern) {
            menu.press("Дополнительно");
            menu.press("Настройки");
        }
        menu.await("Настройки", true, false);
        baseline = bottom(root);
    }

    private void settings(boolean advanced) {
        menu.await("Настройки", true, false);
        menu.await(advanced ? "Оформление" : "Интерфейс", true, true);
        check(prefs.getBoolean(ADVANCED, false) == advanced, "Wrong settings mode");
        if (!advanced) {
            check(ModeProbe.find(menu.nodes(), SEARCH) == null, "Search shown in simple mode");
            return;
        }
        var icon = bounds(menu.await(SEARCH, true, true));
        var title = bounds(menu.await("Настройки", true, false));
        check(!icon.isEmpty() && icon.left >= title.right, "Search overlaps title");
        for (var n : menu.nodes()) {
            if (!n.isEnabled() || !n.isClickable()) continue;
            var other = bounds(n);
            if (other.left >= icon.right && other.top <= icon.centerY() && other.bottom >= icon.centerY()) return;
        }
        throw new AssertionError("Search not beside the overflow button");
    }

    private static AccessibilityNodeInfo input(List<AccessibilityNodeInfo> nodes) {
        for (var node : nodes) if (node.isEditable()) return node;
        return null;
    }

    private AccessibilityNodeInfo blank() {
        long end = SystemClock.elapsedRealtime() + 5000;
        do {
            var nodes = menu.nodes();
            var field = input(nodes);
            if (field != null && (field.getText() == null || field.getText().length() == 0
                    || field.isShowingHintText() || SEARCH.contentEquals(field.getText()))
                    && ModeProbe.find(nodes, CLEAR) == null && ModeProbe.find(nodes, EMPTY) == null
                    && nodes.stream().noneMatch(n -> n.isScrollable() && !n.isEditable())) return field;
            SystemClock.sleep(130);
        } while (SystemClock.elapsedRealtime() < end);
        throw new AssertionError("Search retained a query or stale results");
    }

    private int keyboard(boolean visible) {
        float limit = 72 * app.getResources().getDisplayMetrics().density;
        for (int i = 0; i < 45; ++i) {
            if ((baseline - bottom(search) > limit) == visible) {
                SystemClock.sleep(300);
                int y = bottom(search);
                if ((baseline - y > limit) == visible) return y;
            }
            SystemClock.sleep(110);
        }
        throw new AssertionError("Expected keyboard visible=" + visible + " frame=" + bottom(search) + "/" + baseline);
    }

    private void hideKeyboard() {
        runner.runOnMainSync(() -> search.getSystemService(InputMethodManager.class)
                .hideSoftInputFromWindow(search.getWindow().getDecorView().getWindowToken(), 0));
        keyboard(false);
    }

    private void open() throws Exception {
        var monitor = runner.addMonitor(APP + ".expressive.SettingsSearchActivity", null, false);
        try {
            menu.press(SEARCH);
            search = runner.waitForMonitorWithTimeout(monitor, 6500);
            check(search != null, "Search activity missing");
            keepAwake(search);
        } finally { runner.removeMonitor(monitor); }
        menu.await("Назад", true, true);
        blank();
        index = lookup.getDeclaringClass().getMethod("index", Context.class).invoke(null, search);
        indexedSearch = index.getClass().getMethod("search", String.class);
    }

    private List<?> results(String term) throws Exception {
        return (List<?>) indexedSearch.invoke(index, term);
    }

    private static boolean contains(AccessibilityNodeInfo node, String text) {
        if (String.valueOf(node.getText()).contains(text)
                || String.valueOf(node.getContentDescription()).contains(text)) return true;
        for (int i = 0; i < node.getChildCount(); ++i) {
            var child = node.getChild(i);
            if (child != null && contains(child, text)) return true;
        }
        return false;
    }

    private void type(String term) {
        var field = input(menu.nodes());
        var args = new Bundle();
        args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, term);
        check(field != null && field.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args), "Type " + term);
    }

    // Match a clickable row containing both the indexed title and its category. Never click the
    // input itself, even when the query is an exact setting title.
    private AccessibilityNodeInfo query(String term, String title, String category) throws Exception {
        var hits = results(term);
        check(!hits.isEmpty(), "No index entry for " + term);
        String expected = null, section = null;
        for (var hit : hits) {
            var cls = hit.getClass();
            String label = (String) cls.getField("title").get(hit);
            String group = (String) cls.getField("category").get(hit);
            int id = cls.getField("section").getInt(hit);
            check(!label.trim().isEmpty() && group.equals(root.getString(id)), "Invalid index category for " + term);
            if (expected == null && (title == null || title.equals(label)) && (category == null || category.equals(group))) {
                expected = label;
                section = group;
            }
        }
        check(expected != null, "Missing " + title + " in " + category);
        type(term);
        long end = SystemClock.elapsedRealtime() + 6000;
        do {
            var all = menu.nodes();
            var field = input(all);
            if (field != null && String.valueOf(field.getText()).contains(term.trim()) && ModeProbe.find(all, CLEAR) != null) {
                for (var node : all) if (node.isClickable() && !node.isEditable() && node.isEnabled()
                        && contains(node, expected) && contains(node, section)) return node;
            }
            SystemClock.sleep(130);
        } while (SystemClock.elapsedRealtime() < end);
        throw new AssertionError("Missing result " + term + " → " + section + " / " + expected);
    }

    private void exerciseQueries() throws Exception {
        open();
        check(results("").isEmpty() && results("   ").isEmpty() && results(MISS).isEmpty(), "Unexpected index hit");
        var field = blank();
        if (!field.isFocused()) check(field.performAction(AccessibilityNodeInfo.ACTION_CLICK), "Focus search");
        int keyboardTop = keyboard(true);
        var first = query(TERMS[0], null, null);
        Rect inputRect = bounds(input(menu.nodes())), resultRect = bounds(first);
        check(!resultRect.isEmpty() && inputRect.bottom <= resultRect.top
                && resultRect.bottom <= keyboardTop, "Search row under keyboard " + resultRect + "/" + keyboardTop);
        Shots.report("PASS input=" + inputRect + " result=" + resultRect + " IME top=" + keyboardTop);
        // Keep any personal keyboard suggestions out of screenshots.
        hideKeyboard();
        shot("alarm");
        for (int i = 1; i < TERMS.length; ++i) query(TERMS[i], null, null);
        Shots.report("PASS " + TERMS.length + " searches with indexed, clickable titles and categories in " + shell);
        type(MISS);
        menu.await(EMPTY, false, false);
        check(ModeProbe.find(menu.nodes(), "Управление кнопками громкости") == null, "Old results still visible");
        hideKeyboard();
        shot("empty");
        menu.press(CLEAR);
        blank();
        query("  ИСТОРИЯ   секундомера ", "Показывать кнопку истории", "Секундомер");
        menu.press("Назад");
        settings(true);
        open();
        query("Подзадачи", "Подзадачи", "Задачи и события");
        hideKeyboard();
        menu.back();
        settings(true);
    }

    private void visit(String term, String title, String category, String step) throws Exception {
        open();
        hideKeyboard();
        var result = query(term, title, category);
        if ("history".equals(step)) shot("results");
        check(result.performAction(AccessibilityNodeInfo.ACTION_CLICK), "Open result " + title);
        // Wait for the transition so the result row cannot impersonate the destination.
        for (int i = 0; i < 50 && !search.isDestroyed(); ++i) SystemClock.sleep(120);
        check(search.isDestroyed(), "Result did not close search");
        menu.await(category, true, false);
        menu.await(title, false, true);
        shot(step);
        if ("navigation".equals(step)) {
            menu.press(title);
            menu.await("Переместить Будильники", true, true);
            menu.back();
            menu.await(category, true, false);
            menu.await(title, false, true);
        }
        menu.back();
        settings(true);
    }

    private String exercise() throws Exception {
        launch();
        if (prefs.getBoolean(ADVANCED, false)) menu.switchLevel(modern, false, null);
        settings(false);
        check(((List<?>) lookup.invoke(null, root, "Тема")).isEmpty(), "Index available in simple mode");
        shot("simple");
        menu.switchLevel(modern, true, null);
        settings(true);
        shot("advanced");
        exerciseQueries();
        visit("История секундомера", "Показывать кнопку истории", "Секундомер", "history");
        visit("Подзадачи", "Подзадачи", "Задачи и события", "subtasks");
        visit("Прозрачность", "Непрозрачность фона", "Виджеты", "widgets");
        menu.switchLevel(modern, false, null);
        settings(false);
        menu.switchLevel(modern, true, null);
        settings(true);
        return "PASS " + shell + ": 23 queries, IME, empty/clear, arrow/Back, three real settings. Run searchAfter5";
    }

    private String resume() throws Exception {
        check(marker.getInt("pid", -1) != android.os.Process.myPid() && prefs.getBoolean(ADVANCED, false),
                "Restart required with advanced mode retained");
        launch();
        settings(true);
        shot("restored");
        visit("Порядок разделов", "Порядок разделов", "Навигация", "navigation");
        return "PASS " + marker.getString("shell", "") + " → " + shell
                + " advanced mode and fresh search after restart, navigation order screen and Back";
    }

    private void close() {
        runner.runOnMainSync(() -> {
            if (search != null && !search.isDestroyed() && !search.isFinishing()) search.finish();
            if (root != null && !root.isDestroyed() && !root.isFinishing()) root.finish();
        });
        runner.waitForIdleSync();
    }

    static String run(ProbeRunner runner, Context app, String test) throws Exception {
        var probe = new SearchProbe(runner, app);
        boolean begin = test.equals("search5"), clean = test.equals("searchClean5");
        if (begin) probe.prepare();
        else {
            if (clean && probe.marker.getAll().isEmpty()) return "PASS no pending search session";
            check(probe.path.equals(probe.marker.getString("path", null)), "Missing isolated search test");
        }
        boolean keep = false;
        runner.setQaOrientation(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);
        try {
            if (clean) return "PASS restored settings mode";
            if (!begin) return probe.resume();
            var message = probe.exercise();
            keep = true;
            return message;
        } finally {
            try { probe.close(); }
            finally {
                runner.setQaOrientation(-1);
                if (!keep) probe.restore();
            }
        }
    }
}
