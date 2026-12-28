package com.omrade.alarmin.qa;

import android.Manifest;
import android.app.Activity;
import android.app.Instrumentation;
import android.app.UiAutomation;
import android.content.ContentUris;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.Rect;
import android.net.Uri;
import android.os.Build;
import android.os.SystemClock;
import android.util.Log;
import android.view.View;
import android.view.WindowInsetsController;
import android.view.accessibility.AccessibilityNodeInfo;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import java.util.function.Predicate;

/** Exercise the three actual Compose lists. Never grant permissions or click external windows. */
public final class FabProbe {
    private static final String APP = "com.omrade.alarmin";
    private static final String ACTIVITY = APP + ".expressive.ExpressiveMainActivity";
    private static final String LOG = "AlarminProbe";
    private static final String TEMPLATE = "Настройки шаблона задачи";
    private static final String SEARCH = "Поиск события";
    private static final String MENU = "Дополнительно";
    private static final String CALENDAR = "Календарь событий";
    private static final String[] SECTION = {"alarm", "task", "event"};
    private static final String[] TAB = {"Будильники", "Задачи", "События"};
    private static final String[] ADD = {"Добавить будильник", "Добавить задачу", "Добавить событие"};
    private static final String[] EDITOR = {"Настройки будильника", "Параметры задачи", "Новое событие"};
    private static final String[] EMPTY = {"Добавьте первый будильник.", "Задач пока нет", "Событий пока нет"};
    private static final String[][] TITLES = {
            {"Подъём", "Завтрак", "Прогулка", "Поездка", "Перерыв", "Тренировка", "Чтение", "Отдых"},
            {"Полить цветы", "Купить фрукты", "Разобрать книги", "Забрать заказ", "Позвонить в сервис",
                    "Сдать книги", "Составить список", "Проверить почту", "Заказать билеты",
                    "Сдать отчёт", "Настроить часы", "Записаться в бассейн"},
            {"Экскурсия", "Выставка", "Концерт", "Спектакль", "Соревнования", "Урок музыки", "Поход", "Фестиваль",
                    "Матч", "Лекция", "Поездка за город", "Встреча"}
    };
    private final ProbeRunner runner;
    private final Context app;
    private final boolean full;
    private final UiAutomation ui;
    private final SharedPreferences appearance, theme, options;
    private final List<String[]> inserted = new ArrayList<>();
    private Rect work;
    private float scale;

    private FabProbe(Instrumentation runner, Context app, boolean full) throws Exception {
        this.runner = (ProbeRunner) runner;
        this.app = app;
        this.full = full;
        ui = runner.getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES);
        appearance = app.createDeviceProtectedStorageContext().getSharedPreferences("appearance", Context.MODE_PRIVATE);
        theme = app.getSharedPreferences("alarmin_expressive", Context.MODE_PRIVATE);
        options = (SharedPreferences) Class.forName(APP + ".database.DatabaseSnapshots", true, app.getClassLoader())
                .getMethod("notificationPreferences", Context.class).invoke(null, app);
    }

    private static void check(boolean ok, String msg) {
        if (!ok) throw new AssertionError(msg);
    }

    private static Uri table(int page) {
        return Uri.parse("content://" + APP + ".DatabaseProvider/"
                + new String[]{"alarms", "tasks", "custom/events"}[page]);
    }

    private void empty() {
        for (int page = 0; page < 3; page++) {
            try (var c = app.getContentResolver().query(table(page), new String[]{"_id"}, "_id>0", null, null)) {
                check(c != null && !c.moveToFirst(), "Expected an empty " + SECTION[page] + " list");
            }
        }
    }

    private void populate() {
        for (int page = 0; page < 3; page++) for (int i = 0; i < TITLES[page].length; i++) {
            String title = TITLES[page][i];
            String stamp = "QA-Fab-" + UUID.randomUUID();
            ContentValues row = new ContentValues();
            if (page == 2) {
                LocalDate date = LocalDate.now().plusDays(35 + 5L * i);
                row.put("title", title);
                row.put("event_key", stamp);
                row.put("day", date.getDayOfMonth());
                row.put("month", date.getMonthValue());
                row.put("year", date.getYear());
                row.put("yearly", 0);
                row.put("reminder", i == 0 ? 1 : 0); // Keep the first reminder beyond the maximum lead time.
            } else {
                row.put("name", title);
                row.put("insert_datetime", stamp);
                row.put("state_id", page == 0 ? 0 : 1);
                if (page == 0) row.put("time_minutes", 435 + i * 95);
                else row.put("notify_flag", 0);
            }
            long id = ContentUris.parseId(app.getContentResolver().insert(table(page), row));
            inserted.add(new String[]{String.valueOf(page), String.valueOf(id), stamp, title});
        }
    }

    private void cleanup() {
        int deleted = 0;
        for (String[] row : inserted) {
            int page = Integer.parseInt(row[0]);
            deleted += app.getContentResolver().delete(table(page),
                    page == 2 ? "_id=? AND event_key=? AND title=? AND calendar_id=0"
                            : "_id=? AND insert_datetime=? AND name=?", new String[]{row[1], row[2], row[3]});
        }
        check(deleted == inserted.size(), "Synthetic records missing or changed");
        empty();
    }

    private static Runnable restore(SharedPreferences prefs, String... keys) {
        var before = prefs.getAll();
        return () -> {
            var edit = prefs.edit();
            for (String key : keys) {
                Object value = before.get(key);
                if (value == null) edit.remove(key);
                else if (value instanceof Boolean b) edit.putBoolean(key, b);
                else if (value instanceof Integer i) edit.putInt(key, i);
                else edit.putString(key, (String) value);
            }
            check(edit.commit(), "Cannot restore preferences");
        };
    }

    private static boolean ours(AccessibilityNodeInfo node) {
        return node != null && APP.equals(String.valueOf(node.getPackageName()));
    }

    private static Rect bounds(AccessibilityNodeInfo node) {
        Rect r = new Rect();
        node.getBoundsInScreen(r);
        return r;
    }

    private static void collect(AccessibilityNodeInfo node, List<AccessibilityNodeInfo> result, int depth) {
        if (!ours(node) || depth > 36 || result.size() >= 400) return;
        if (node.isVisibleToUser() && !bounds(node).isEmpty()) result.add(node);
        for (int i = 0; i < node.getChildCount(); ++i) collect(node.getChild(i), result, depth + 1);
    }

    private List<AccessibilityNodeInfo> nodes() {
        if (Build.VERSION.SDK_INT >= 34) ui.clearCache();
        var root = ui.getRootInActiveWindow();
        if (ours(root) && Build.VERSION.SDK_INT < 34) root.refresh();
        List<AccessibilityNodeInfo> result = new ArrayList<>();
        collect(root, result, 0);
        return result;
    }

    private List<AccessibilityNodeInfo> await(String name, Predicate<List<AccessibilityNodeInfo>> match) {
        long end = SystemClock.elapsedRealtime() + 7000;
        int attempts = 0;
        do {
            var all = nodes();
            if (match.test(all)) return all;
            // Android 9 can cache an editor or dismissed popup after the list is visible.
            if (Build.VERSION.SDK_INT < 34 && ++attempts % 5 == 0) runner.announceHost(ui);
            SystemClock.sleep(115);
        } while (SystemClock.elapsedRealtime() < end);
        StringBuilder state = new StringBuilder();
        for (var n : nodes()) {
            if (n.getText() != null || n.getContentDescription() != null)
                state.append(" [").append(n.getText()).append("/").append(n.getContentDescription())
                        .append(" click=").append(n.isClickable()).append(" selected=").append(n.isSelected()).append("]");
        }
        throw new AssertionError("Missing or stale " + name + " " + state);
    }

    private static boolean label(AccessibilityNodeInfo n, String value) {
        return value.equals(String.valueOf(n.getText())) || value.equals(String.valueOf(n.getContentDescription()));
    }

    private static boolean has(List<AccessibilityNodeInfo> nodes, String value) {
        for (var n : nodes) if (label(n, value)) return true;
        return false;
    }

    private static AccessibilityNodeInfo button(AccessibilityNodeInfo node) {
        for (int i = 0; i < 7 && ours(node); ++i, node = node.getParent()) {
            if (node.isVisibleToUser() && node.isEnabled() && (node.isClickable()
                    || node.getActionList().contains(AccessibilityNodeInfo.AccessibilityAction.ACTION_CLICK))) return node;
        }
        return null;
    }

    private static AccessibilityNodeInfo control(List<AccessibilityNodeInfo> nodes, String title) {
        for (var n : nodes) if (label(n, title)) {
            var b = button(n);
            if (b != null) return b;
        }
        return null;
    }

    private static AccessibilityNodeInfo tab(List<AccessibilityNodeInfo> all, String title) {
        for (var n : all) if (label(n, title)) {
            for (int i = 0; i < 6 && ours(n); i++, n = n.getParent())
                if (n.isVisibleToUser() && (n.isSelected() || n.isClickable())) return n;
        }
        return null;
    }

    private void act(AccessibilityNodeInfo node, int command) {
        var root = ui.getRootInActiveWindow();
        check(ours(root) && ours(node) && root.getWindowId() == node.getWindowId()
                && node.isVisibleToUser() && node.isEnabled() && !node.isEditable() && node.performAction(command),
                "App action failed " + command);
    }

    private void click(String title) {
        var all = await(title, a -> control(a, title) != null);
        act(control(all, title), AccessibilityNodeInfo.ACTION_CLICK);
    }

    private static String cards(List<AccessibilityNodeInfo> nodes, int page) {
        StringBuilder found = new StringBuilder();
        for (var n : nodes) for (String s : TITLES[page]) {
            if (String.valueOf(n.getText()).contains(s) || String.valueOf(n.getContentDescription()).contains(s))
                found.append(s).append(bounds(n).top);
        }
        return found.toString();
    }

    private Rect verify(List<AccessibilityNodeInfo> all, int page, boolean icon, boolean landscape) {
        var actions = new HashSet<AccessibilityNodeInfo>();
        boolean description = false;
        for (var node : all) for (int i = 0; i < ADD.length; i++) if (label(node, ADD[i])) {
            check(i == page, "Inactive FAB visible");
            description |= ADD[i].equals(String.valueOf(node.getContentDescription()));
            actions.add(button(node));
        }
        check(actions.size() == 1 && !actions.contains(null) && description, "Expected one labelled FAB");
        var fab = actions.iterator().next();
        Rect r = bounds(fab);
        check(r.height() >= 46 * scale && (icon ? Math.abs(r.width() - r.height()) <= 3 * scale
                : r.width() > r.height() * 1.6f), "Wrong FAB shape " + r);
        Rect first = bounds(tab(all, TAB[0]));
        Rect last = bounds(tab(all, TAB[2]));
        boolean rail = Math.abs(first.centerY() - last.centerY()) > Math.abs(first.centerX() - last.centerX());
        check(rail == landscape, "Unexpected navigation orientation");
        int right = work.right - r.right;
        int bottom = (rail ? work.bottom : first.top) - r.bottom;
        check(work.contains(r) && right >= 0 && right <= 36 * scale && bottom >= 0 && bottom <= 42 * scale
                && (!rail || r.left > first.right), "FAB outside lower right corner " + r
                + " safe=" + work + " nav=" + first);
        for (String title : TAB)
            check(!Rect.intersects(r, bounds(tab(all, title))), "FAB covered navigation " + title);
        if (full) {
            // A shortened viewport (portrait) or reserved side lane (landscape) must fail.
            Rect viewport = bounds(scrollList(all));
            check(viewport.contains(r) && viewport.right - r.right >= 10 * scale
                    && viewport.bottom - r.bottom >= 8 * scale,
                    "FAB not over full list " + SECTION[page] + " rect=" + r + " list=" + viewport);
        }
        return r;
    }

    private static AccessibilityNodeInfo scrollList(List<AccessibilityNodeInfo> all) {
        return all.stream().filter(n -> n.isScrollable() && !n.isEditable())
                .max(java.util.Comparator.comparingInt(n -> bounds(n).height()))
                .orElseThrow(() -> new AssertionError("Expected scrollable list"));
    }

    private static Rect finalCard(List<AccessibilityNodeInfo> all, int page) {
        String title = TITLES[page][TITLES[page].length - 1];
        Rect card = new Rect();
        for (var n : all) {
            if (!String.valueOf(n.getText()).contains(title)
                    && !String.valueOf(n.getContentDescription()).contains(title)) continue;
            // The alarm's toggle and overflow also contain its title. Use the complete
            // clickable row, not the label or an individual trailing control.
            for (var row = n; ours(row) && !row.isScrollable(); row = row.getParent()) {
                if (row.isClickable() && row.isEnabled() && bounds(row).width() > card.width())
                    card = bounds(row);
            }
        }
        return card;
    }

    private void scrollToLast(List<AccessibilityNodeInfo> all, int index, boolean icon, boolean landscape, Rect fab) {
        for (int step = 0; step < TITLES[index].length; ++step) {
            var scroll = scrollList(all);
            Rect view = bounds(scroll);
            Rect last = finalCard(all, index);
            if (step > 0 && last.width() >= view.width() - 40 * scale && last.height() >= 46 * scale
                    && view.contains(last) && last.bottom <= fab.top - 6 * scale) {
                Shots.report("PASS overlay " + SECTION[index] + " viewport=" + view + " last=" + last
                        + " fab=" + fab + " scrolls=" + step);
                return;
            }
            // The accessibility scroll action can disappear before the final
            // animated frame. Re-read the same geometry after settling.
            if (!scroll.getActionList().contains(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD)
                    && step > 0) {
                SystemClock.sleep(650);
                runner.announceHost(ui);
                SystemClock.sleep(250);
                Shots.show("fab-tail-" + SECTION[index] + (landscape ? "-landscape" : "-portrait"));
                all = await("settled list", a -> control(a, ADD[index]) != null);
                check(fab.equals(verify(all,index,icon,landscape)), "FAB moved during settle");
                last = finalCard(all, index);
                Shots.report("Settled " + SECTION[index] + " last=" + last + " fab=" + fab);
                check(last.width() >= view.width() - 40 * scale && last.height() >= 46 * scale
                        && view.contains(last) && last.bottom <= fab.top - 6 * scale,
                        "Last card not clear of FAB after settle " + SECTION[index] + " last=" + last + " fab=" + fab);
                return;
            }
            check(scroll.getActionList().contains(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD),
                    "Last card not clear of FAB " + SECTION[index] + " last=" + last + " fab=" + fab);
            String before = cards(all, index);
            act(scroll, AccessibilityNodeInfo.ACTION_SCROLL_FORWARD);
            SystemClock.sleep(600);
            runner.announceHost(ui);
            SystemClock.sleep(200);
            all = await("scroll " + SECTION[index], a -> !cards(a, index).isEmpty()
                    && !cards(a, index).equals(before) && control(a, ADD[index]) != null);
            check(fab.equals(verify(all, index, icon, landscape)), "FAB moved with list");
        }
        throw new AssertionError("Final card unreachable " + SECTION[index]);
    }

    private void checkTopBar(List<AccessibilityNodeInfo> all, int index) {
        var menu = control(all, MENU);
        check(menu != null && has(all, "Alarmin"), "Missing global top bar");
        check((control(all, TEMPLATE) != null) == (index == 1), "Template on wrong tab");
        check((control(all, SEARCH) != null) == (index == 2), "Search on wrong tab");
        check(!has(all, "Шаблон задачи") && !has(all, CALENDAR) && !has(all, "Показать даты контактов")
                && all.stream().noneMatch(AccessibilityNodeInfo::isEditable), "Redundant header or search field");
        var tabBounds = bounds(tab(all, TAB[index]));
        for (var n : all) if (label(n, TAB[index]))
            check(Rect.intersects(tabBounds, bounds(n)), "Duplicate section heading " + TAB[index]);
        if (index != 0) {
            var action = bounds(control(all, index == 1 ? TEMPLATE : SEARCH));
            var more = bounds(menu);
            check(action.centerX() < more.centerX() && Math.abs(action.centerY() - more.centerY()) < 4 * scale,
                    "Context action must precede overflow");
        }
    }

    private void back() {
        check(ours(ui.getRootInActiveWindow()), "Expected Alarmin before Back");
        runner.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK);
        SystemClock.sleep(460);
        runner.announceHost(ui);
    }

    private List<AccessibilityNodeInfo> list(int page) {
        // Scaffold composes its toolbar and content independently. After closing an
        // editor a traversal can see the new FAB while still seeing the old toolbar.
        // Require the list and the matching actions in the same accessibility tree.
        var all = await("list and app bar " + TAB[page], a ->
                control(a, ADD[page]) != null && tab(a, TAB[0]) != null && tab(a, TAB[1]) != null
                && tab(a, TAB[2]) != null && (full ? !cards(a, page).isEmpty() : has(a, EMPTY[page]))
                && has(a, "Alarmin") && control(a, MENU) != null
                && (control(a, TEMPLATE) != null) == (page == 1)
                && (control(a, SEARCH) != null) == (page == 2)
                && !has(a, "Шаблон задачи") && !has(a, "Закрыть поиск")
                && a.stream().noneMatch(AccessibilityNodeInfo::isEditable));
        checkTopBar(all, page);
        return all;
    }

    private void setQuery(String query) {
        var all = await("event search", a -> control(a, "Закрыть поиск") != null
                && a.stream().anyMatch(AccessibilityNodeInfo::isEditable));
        var input = all.stream().filter(AccessibilityNodeInfo::isEditable).findFirst().orElseThrow(AssertionError::new);
        var root = ui.getRootInActiveWindow();
        var args = new android.os.Bundle();
        args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, query);
        check(ours(root) && root.getWindowId() == input.getWindowId()
                && input.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args), "Update search text");
    }

    private void navigation(Activity host) {
        list(0);
        click(MENU);
        var alarms = await("alarm menu", a -> has(a, "Изменить шаблон"));
        check(!has(alarms, CALENDAR), "Calendar outside Events");
        back();
        click(TAB[1]);
        list(1);
        Shots.show("tasks");
        click(MENU);
        var tasks = await("task menu", a -> has(a, "Об Alarmin"));
        check(!has(tasks, CALENDAR) && !has(tasks, "Изменить шаблон"), "Wrong task menu");
        back();
        click(TEMPLATE);
        await("template editor", a -> has(a, "Шаблон задачи") && has(a, "Сохранить") && !has(a, TEMPLATE));
        Shots.show("task-template");
        back();
        list(1);

        click(TAB[2]);
        list(2);
        verifyBells();
        Shots.show("events");
        click(MENU);
        await("event menu", a -> has(a, CALENDAR) && has(a, "Показать даты контактов") && has(a, "Об Alarmin"));
        Shots.show("event-menu");
        click(CALENDAR);
        await("calendar picker", a -> has(a, "Выбрать календарь") && has(a, "Разрешить доступ к календарю"));
        Shots.show("event-calendar");
        click("Отмена");
        SystemClock.sleep(440);
        runner.announceHost(ui);
        list(2);

        click(SEARCH);
        setQuery("КОНЦ");
        // Do not include an external keyboard or suggestions in app screenshots.
        SystemClock.sleep(480);
        runner.runOnMainSync(() -> host.getSystemService(android.view.inputmethod.InputMethodManager.class)
                .hideSoftInputFromWindow(host.getWindow().getDecorView().getWindowToken(), 0));
        await("filtered list", a -> cards(a, 2).contains("Концерт") && !cards(a, 2).contains("Экскурсия")
                && !cards(a, 2).contains("Выставка") && control(a, "Очистить поиск") != null);
        Shots.show("event-search");
        setQuery("Нет такого события");
        await("empty search", a -> has(a, "Ничего не найдено") && cards(a, 2).isEmpty());
        click("Очистить поиск");
        await("cleared filter", a -> cards(a, 2).contains("Экскурсия") && !has(a, "Очистить поиск"));
        click("Закрыть поиск");
        list(2);
        click(SEARCH);
        await("search back", a -> has(a, "Закрыть поиск"));
        SystemClock.sleep(420);
        back();
        if (has(nodes(), "Закрыть поиск")) back(); // IME may consume the first Back.
        list(2);
        click(TAB[0]);
        list(0);
        Log.i(LOG, "PASS context actions, task template, calendar picker, event filter, reset and Back");
    }

    private void verifyBells() {
        int status;
        try {
            var reminders = Class.forName(APP + ".birthdays.EventReminders", true, app.getClassLoader());
            status = (int) reminders.getMethod("statusLabel", Context.class).invoke(null, app);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
        String enabled = app.getString(status);
        String disabled = app.getString(app.getResources().getIdentifier("event_reminder_off", "string", APP));
        var all = await("bell descriptions", a -> a.stream().anyMatch(n ->
                String.valueOf(n.getContentDescription()).contains(enabled))
                && a.stream().anyMatch(n -> String.valueOf(n.getContentDescription()).contains(disabled)));
        for (var n : all) {
            String text = String.valueOf(n.getText());
            check(!text.contains(enabled) && !text.contains(disabled), "Repeated event status text");
        }
        Shots.report("PASS compact event reminder states and accessible descriptions");
    }

    private Rect saveButton(List<AccessibilityNodeInfo> all, Rect add) {
        check(!has(all, "Отмена"), "Unexpected editor cancel button");
        var save = new HashSet<Rect>();
        for (var node : all) {
            check(!"Сохранить".contentEquals(String.valueOf(node.getText())), "Text save button");
            if ("Сохранить".contentEquals(String.valueOf(node.getContentDescription()))) save.add(bounds(node));
        }
        check(save.size() == 1, "Expected a single accessible save icon");
        Rect rect = save.iterator().next();
        check(rect.height() >= 46 * scale && Math.abs(rect.width() - rect.height()) <= 3 * scale
                && Math.abs(rect.right - add.right) <= 4 * scale && Math.abs(rect.bottom - add.bottom) <= 4 * scale,
                "Save position " + rect + ", add " + add);
        // A short form need not scroll. A scrollable one must use both dimensions behind the FAB.
        for (var node : all) if (node.isScrollable() && !node.isEditable()
                && bounds(node).width() >= work.width() * .65f) {
            Rect viewport = bounds(node);
            check(viewport.contains(rect), "Reserved editor panel " + viewport + " save=" + rect);
        }
        return rect;
    }

    private void page(int index, int pass) {
        boolean landscape = pass >= 2;
        boolean icon = pass % 2 == 1;
        if (index != 0) click(TAB[index]);
        var all = list(index);
        Rect position = verify(all, index, icon, landscape);
        boolean capture = (full ? new int[]{3, 0, 1} : new int[]{0, 3, 2})[index] == pass;
        String shot = "fab-" + SECTION[index] + (icon ? "-icon-" : "-label-")
                + (landscape ? "landscape" : "portrait");
        if (full || capture) Shots.show(full ? shot : shot + "-empty");
        if (full) {
            scrollToLast(all, index, icon, landscape, position);
            if (capture) Shots.show(shot + "-end");
        }
        if (capture) {
            click(ADD[index]);
            var form = await(EDITOR[index], a -> has(a, EDITOR[index]) && has(a, "Сохранить") && !has(a, ADD[index]));
            SystemClock.sleep(450);
            form = await("settled editor", a -> has(a, EDITOR[index]) && has(a, "Сохранить") && !has(a, ADD[index]));
            String frame = "editor-" + SECTION[index] + (landscape ? "-landscape" : "-portrait");
            Shots.show(frame);
            Rect save = saveButton(form, position);
            if (index == 0) {
                act(scrollList(form), AccessibilityNodeInfo.ACTION_SCROLL_FORWARD);
                SystemClock.sleep(600);
                var scrolled = await("scrolled editor", a -> has(a, "Сохранить") && !has(a, EDITOR[index]));
                check(save.equals(saveButton(scrolled, position)), "Save moved with the form");
                Shots.show(frame + "-scrolled");
            }
            back();
            list(index);
            if (!full) empty();
        }
        Log.i(LOG, "PASS fab " + SECTION[index] + " pass=" + pass + " rect=" + position);
    }

    private void window(Activity a, boolean dark) {
        View decor = a.getWindow().getDecorView();
        var bars = decor.getRootWindowInsets();
        int[] xy = new int[2];
        decor.getLocationOnScreen(xy);
        work = new Rect(xy[0] + bars.getSystemWindowInsetLeft(), xy[1] + bars.getSystemWindowInsetTop(),
                xy[0] + decor.getWidth() - bars.getSystemWindowInsetRight(),
                xy[1] + decor.getHeight() - bars.getSystemWindowInsetBottom());
        scale = a.getResources().getDisplayMetrics().density;
        boolean lightBars = Build.VERSION.SDK_INT >= 30
                ? (a.getWindow().getInsetsController().getSystemBarsAppearance()
                        & WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS) != 0
                : (decor.getSystemUiVisibility() & View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR) != 0;
        check(lightBars != dark, "Incorrect theme status bar");
    }

    private void pass(int pass, boolean navigationOnly, Editors editors) {
        boolean landscape = editors == null ? pass >= 2 : pass == 1;
        boolean icon = pass % 2 == 1;
        boolean dark = editors != null ? pass != 0 : full ? pass == 1 || pass == 2 : icon;
        int density = (pass + (full ? 1 : 0)) % 3;
        check(appearance.edit().putBoolean("add_icon_only", icon).commit()
                && options.edit().putInt("interface_density", density).commit()
                && theme.edit().putString("appearance_mode", dark ? "dark" : "light")
                .putBoolean("wallpaper_colors", false).commit(), "Cannot prepare FAB preferences");
        Log.i(LOG, "FAB pass=" + pass + " populated=" + full + " dark=" + dark
                + " density=" + density + " icon=" + icon + " landscape=" + landscape);
        int expected = landscape ? Configuration.ORIENTATION_LANDSCAPE : Configuration.ORIENTATION_PORTRAIT;
        runner.setQaOrientation(landscape ? ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
                : ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);
        var monitor = runner.addMonitor(ACTIVITY, null, false);
        try {
            runner.startActivitySync(new Intent().setClassName(APP, ACTIVITY)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra("tab", 0));
            long end = SystemClock.elapsedRealtime() + 10000;
            do {
                Activity a = monitor.getLastActivity();
                if (a != null && !a.isFinishing() && !a.isDestroyed() && a.hasWindowFocus()
                        && a.getResources().getConfiguration().orientation == expected) {
                    runner.waitForIdleSync();
                    SystemClock.sleep(450);
                    if (a != monitor.getLastActivity() || !a.hasWindowFocus()) continue;
                    var checkWindow = new java.util.concurrent.FutureTask<Void>(() -> { window(a, dark); return null; });
                    runner.runOnMainSync(checkWindow);
                    try { checkWindow.get(); } catch (Exception e) { throw new AssertionError(e); }
                    if (editors != null) {
                        for (int page = 0; page < 3; page++) editors.form(a, page, pass);
                        return;
                    }
                    if (full && pass == 0) navigation(a);
                    if (!navigationOnly) for (int i = 0; i < 3; i++) page(i, pass);
                    return;
                }
                SystemClock.sleep(120);
            } while (SystemClock.elapsedRealtime() < end);
            throw new AssertionError("Orientation unavailable");
        } finally {
            var last = monitor.getLastActivity();
            if (last != null && !last.isDestroyed()) runner.runOnMainSync(last::finish);
            runner.removeMonitor(monitor);
            runner.waitForIdleSync();
        }
    }

    private String exercise(boolean navigationOnly) {
        check(appearance.getBoolean("expressive", false), "Select Expressive");
        for (String permission : new String[]{Manifest.permission.READ_CONTACTS,
                Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR})
            check(app.checkSelfPermission(permission) != PackageManager.PERMISSION_GRANTED,
                    "Use a local-only test installation");
        empty();
        Runnable layout = restore(appearance, "tasks", "events", "nearest", "add_icon_only");
        Runnable colors = restore(theme, "appearance_mode", "wallpaper_colors");
        Runnable spacing = restore(options, "interface_density");
        try {
            check(appearance.edit().putBoolean("tasks", true).putBoolean("events", true)
                    .putBoolean("nearest", false).commit(), "Cannot enable sections");
            if (full) populate();
            for (int pass = 0; pass < (navigationOnly ? 1 : 4); ++pass) pass(pass, navigationOnly, null);
        } finally {
            runner.setQaOrientation(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED);
            try { cleanup(); }
            finally {
                try { layout.run(); }
                finally { try { colors.run(); } finally { spacing.run(); } }
            }
        }
        if (navigationOnly) return "PASS context actions, template, calendar picker, event filter, clear and Back";
        return "PASS 12 FAB layouts populated=" + full + ", both styles/orientations/themes, three densities,"
                + " three editors, accessibility labels, fixed geometry, cleanup"
                + (full ? ", overlay and final card clearance" : "");
    }

    /** Alpha.5 exercises the real FAB on the local, initially empty, isolated database.
     * Each pass uses all three forms, so the second and third reopen the previous pass's rows. */
    private final class Editors {
        private final String run = UUID.randomUUID().toString().substring(0, 8);
        private final String[][] saved = new String[3][];
        private final String[][] fields = {
                {"_id", "name", "state_id", "time_minutes", "startdate_millis_utc", "repeat_id",
                        "everyweek_exclude_mask", "sound_flag", "sound_source_id", "volume_percent", "vibrate_flag",
                        "vibrate_pattern_text", "snooze_minutes", "autostop_seconds", "fade_in_seconds", "voice_flag"},
                {"_id", "name", "notify_flag", "notify_start_millis", "notify_sound_flag", "notify_vibrate_flag",
                        "repeat_id", "everyweek_exclude_mask", "state_id", "lock_flag", "due_day", "parent_id"},
                {"_id", "title", "reminder", "event_key", "calendar_id", "calendar_event_id", "day", "month", "year", "yearly"}
        };

        private String title(int page, int step) {
            return TITLES[page][step] + " " + run;
        }

        private void verifyRow(int page, int step) {
            var names = fields[page];
            try (var row = app.getContentResolver().query(table(page), names, "_id>0", null, null)) {
                check(row != null && row.getCount() == 1 && row.moveToFirst(), "Expected a single " + SECTION[page]);
                check(title(page, Math.min(1, step)).equals(row.getString(1)), "Unexpected stored name");
                check(row.getInt(2) == 0, "Test alarms and reminders must stay disabled");
                if (page == 0) check(row.getInt(3) >= 0 && row.getInt(3) < 1440 && row.getInt(5) == 100
                        && row.getInt(6) == 67, "Weekly alarm or excluded weekdays");
                if (page == 2) check(!row.isNull(3) && row.getLong(4) == 0 && row.getLong(5) == 0
                        && row.getInt(9) == 1, "Local yearly event");
                if (step == 0) saved[page] = new String[names.length];
                for (int i = 0; i < names.length; i++) {
                    if (i == 1) continue;
                    if (step == 0) saved[page][i] = row.getString(i);
                    else check(java.util.Objects.equals(saved[page][i], row.getString(i)),
                            "Changed " + SECTION[page] + " field " + names[i]);
                }
            }
        }

        private void removeRows() {
            for (int page = 0; page < 3; ++page) {
                String where = "_id>0 AND " + fields[page][1] + " IN (?,?,?)";
                if (page == 2) where += " AND calendar_id=0 AND calendar_event_id=0";
                app.getContentResolver().delete(table(page), where,
                        new String[]{title(page, 0), title(page, 1), title(page, 2)});
            }
            empty();
        }

        private AccessibilityNodeInfo name(List<AccessibilityNodeInfo> all, String expected) {
            for (var n : all) if (n.isEditable()
                    && (expected == null || String.valueOf(n.getText()).contains(expected))) return n;
            return null;
        }

        private int keyboardTop(Activity host, boolean shown) {
            Rect visible = new Rect();
            View window = host.getWindow().getDecorView();
            for (int i = 0; i < 50; ++i) {
                runner.runOnMainSync(() -> window.getWindowVisibleDisplayFrame(visible));
                if ((work.bottom - visible.bottom > 72 * scale) == shown) {
                    SystemClock.sleep(350);
                    runner.runOnMainSync(() -> window.getWindowVisibleDisplayFrame(visible));
                    if ((work.bottom - visible.bottom > 72 * scale) == shown) return visible.bottom;
                }
                SystemClock.sleep(100);
            }
            throw new AssertionError("Expected keyboard visible=" + shown + ", window=" + visible + " safe=" + work);
        }

        private void type(Activity host, int page, int step, Rect save) {
            String previous = step == 0 ? null : title(page, step - 1);
            var all = await("name", a -> name(a, previous) != null);
            var input = name(all, previous);
            if (step == 0) {
                check(input.performAction(AccessibilityNodeInfo.ACTION_CLICK), "Focus name");
                int keyboard = keyboardTop(host, true);
                var withIme = await("IME and checkmark", a -> has(a, "Сохранить") && name(a, previous) != null);
                Rect lifted = bounds(withIme.stream().filter(n -> label(n, "Сохранить")).findFirst().orElseThrow(AssertionError::new));
                Rect field = bounds(name(withIme, previous));
                check(work.contains(lifted) && lifted.bottom <= keyboard && lifted.bottom < save.bottom
                        && Math.abs(save.right - lifted.right) <= 4 * scale && field.centerY() < keyboard
                        && !lifted.contains(field.centerX(), field.centerY()),
                        "IME occlusion " + lifted + " keyboard=" + keyboard + " field=" + field);
                Shots.report("PASS IME " + SECTION[page] + " keyboardTop=" + keyboard + " save=" + lifted + " field=" + field);
                input = name(withIme, previous);
            }
            String value = title(page, step);
            var args = new android.os.Bundle();
            args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, value);
            check(input.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args), "Type name");
            await("changed name", a -> name(a, value) != null);
            if (step == 0) {
                runner.runOnMainSync(() -> host.getSystemService(android.view.inputmethod.InputMethodManager.class)
                        .hideSoftInputFromWindow(host.getWindow().getDecorView().getWindowToken(), 0));
                keyboardTop(host, false);
                runner.announceHost(ui);
            }
        }

        private AccessibilityNodeInfo seek(String text) {
            for (int i = 0; i < 8; i++) {
                var all = await("editor controls", a -> has(a, "Сохранить"));
                var n = control(all, text);
                if (n != null) return n;
                act(scrollList(all), AccessibilityNodeInfo.ACTION_SCROLL_FORWARD);
                SystemClock.sleep(500);
            }
            throw new AssertionError("Editor control " + text);
        }

        private void configure(int page) {
            if (page == 0) {
                act(seek("Один раз"), AccessibilityNodeInfo.ACTION_CLICK);
                click("По дням недели");
                SystemClock.sleep(500);
                var monday = new java.text.DateFormatSymbols(app.getResources().getConfiguration()
                        .getLocales().get(0)).getShortWeekdays()[2];
                act(seek(monday), AccessibilityNodeInfo.ACTION_CLICK);
            } else {
                var reminder = seek("Напоминание");
                check(reminder.isCheckable(), "Reminder control");
                if (reminder.isChecked()) act(reminder, AccessibilityNodeInfo.ACTION_CLICK);
            }
            SystemClock.sleep(300);
        }

        private void scrollEnd(int page, Rect save, Rect add) {
            String last = page == 2 ? "Выбрать календарь" : "Сохранить как шаблон";
            for (int step = 0; step < 22; step++) {
                var all = await("editor scroll", a -> control(a, "Сохранить") != null);
                check(save.equals(saveButton(all, add)), "Save moved during scroll");
                var list = scrollList(all);
                check(bounds(list).contains(save), "Editor viewport ends before checkmark");
                var tail = control(all, last);
                if (step > 0 && tail != null && bounds(list).contains(bounds(tail))
                        && bounds(tail).bottom <= save.top && bounds(tail).height() >= 40 * scale) {
                    Shots.report("PASS full viewport " + SECTION[page] + " " + bounds(list)
                            + " last=" + bounds(tail) + " save=" + save);
                    return;
                }
                check(list.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD), "Cannot clear save button " + last);
                SystemClock.sleep(500);
                runner.announceHost(ui);
            }
            throw new AssertionError("End of editor inaccessible " + last);
        }

        private AccessibilityNodeInfo record(List<AccessibilityNodeInfo> all, String title) {
            for (var n : all) if (!n.isEditable() && String.valueOf(n.getText()).contains(title)) {
                var target = button(n);
                if (target != null && !target.isCheckable()) return target;
            }
            return null;
        }

        private void save(int page) {
            var all = await("checkmark", a -> control(a, "Сохранить") != null);
            var action = control(all, "Сохранить");
            act(action, AccessibilityNodeInfo.ACTION_CLICK);
            // Use the very same semantics node. A second coordinate tap may otherwise hit Add.
            boolean accepted = action.performAction(AccessibilityNodeInfo.ACTION_CLICK);
            Shots.report("Double click " + SECTION[page] + " second action accepted=" + accepted);
        }

        private void form(Activity host, int page, int step) {
            if (page != 0) click(TAB[page]);
            String old = step == 0 ? null : title(page, step - 1);
            var all = await("ready " + TAB[page], a -> control(a, ADD[page]) != null
                    && (old == null ? has(a, EMPTY[page]) : record(a, old) != null));
            Rect add = bounds(control(all, ADD[page]));
            if (step == 0) {
                click(ADD[page]);
                await("clean form", a -> has(a, EDITOR[page]) && has(a, "Сохранить"));
                back();
                await("Back without changes", a -> control(a, ADD[page]) != null);
                click(ADD[page]);
            } else act(record(all, old), AccessibilityNodeInfo.ACTION_CLICK);
            await("editor", a -> has(a, "Сохранить") && !has(a, ADD[page]));
            SystemClock.sleep(450);
            var first = await("settled editor", a -> has(a, "Сохранить") && !has(a, ADD[page]));
            Rect save = saveButton(first, add);
            check(work.contains(save) && Math.abs(56 * scale - save.height()) <= 3 * scale, "Save size or insets");
            for (String section : TAB) {
                var nav = tab(first, section);
                if (nav != null) check(!Rect.intersects(save, bounds(nav)), "Save overlaps navigation");
            }
            String frame = "alpha5-editor-" + SECTION[page] + new String[]{"-light", "-landscape", "-compact"}[step];
            Shots.show(frame);
            type(host, page, step, save);
            if (step == 0) configure(page);
            if (step == 1) {
                scrollEnd(page, save, add);
                Shots.show(frame + "-end");
            }
            if (step == 2) {
                back();
                await("discard confirmation", a -> has(a, "Отменить изменения?"));
                click("Продолжить");
                await("recover draft", a -> name(a, title(page, step)) != null);
                SystemClock.sleep(300);
                back();
                click("Отменить");
            } else save(page);
            await("saved list", a -> control(a, ADD[page]) != null
                    && record(a, title(page, Math.min(step, 1))) != null && !has(a, "Сохранить"));
            verifyRow(page, step);
        }

        private void run() {
            var db = app.getSharedPreferences("database", 0);
            String path = app.getSharedPreferences("qa_alpha_3_update_work", 0).getString("path", "");
            check(APP.equals(app.getPackageName()) && appearance.getBoolean("expressive", false)
                    && path.startsWith(app.getFilesDir() + "/alarmin-qa3-") && db.getBoolean("custom_enabled", false)
                    && path.equals(db.getString("custom_folder", null)), "Expected isolated Expressive session");
            for (String permission : new String[]{Manifest.permission.READ_CONTACTS,
                    Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR})
                check(app.checkSelfPermission(permission) != PackageManager.PERMISSION_GRANTED, "Local-only test required");
            empty();
            Runnable layout = restore(appearance, "nearest", "add_icon_only", "section_labels", "expressive_order",
                    "expressive_selected", "expressive_visible_alarms", "expressive_visible_tasks", "expressive_visible_events",
                    "expressive_visible_timer", "expressive_visible_stopwatch", "expressive_visible_world");
            Runnable colors = restore(theme, "appearance_mode", "wallpaper_colors");
            Runnable spacing = restore(options, "interface_density", "alarm_auto_new", "alarm_auto_edit");
            try {
                check(appearance.edit().remove("expressive_order").putBoolean("nearest", false)
                        .putBoolean("expressive_visible_alarms", true).putBoolean("expressive_visible_tasks", true)
                        .putBoolean("expressive_visible_events", true).putBoolean("expressive_visible_timer", false)
                        .putBoolean("expressive_visible_stopwatch", false).putBoolean("expressive_visible_world", false)
                        .putBoolean("section_labels", true).commit() && options.edit().putBoolean("alarm_auto_new", false)
                        .putBoolean("alarm_auto_edit", false).commit(), "Could not set editor test profile");
                for (int step = 0; step < 3; step++) pass(step, false, this);
            } finally {
                runner.setQaOrientation(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED);
                try { removeRows(); }
                finally {
                    try { layout.run(); }
                    finally { try { colors.run(); } finally { spacing.run(); } }
                }
            }
        }
    }

    public static String runEditors(Instrumentation runner, Context app) throws Exception {
        new FabProbe(runner, app, false).new Editors().run();
        return "PASS three local editors: full viewport, IME, portrait/landscape, 3 densities, light/dark, "
                + "create, double click, edit same ID, retained fields, unchanged Back and discard draft";
    }

    public static String run(Instrumentation runner, Context app, boolean populated) throws Exception {
        check(APP.equals(app.getPackageName()), "Expected Alarmin target context");
        return new FabProbe(runner, app, populated).exercise(false);
    }

    public static String runNavigation(Instrumentation runner, Context app) throws Exception {
        check(APP.equals(app.getPackageName()), "Expected Alarmin target context");
        return new FabProbe(runner, app, true).exercise(true);
    }
}
