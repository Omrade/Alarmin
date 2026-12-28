package com.omrade.alarmin.qa;

import android.app.Activity;
import android.app.Instrumentation;
import android.app.UiAutomation;
import android.content.ContentValues;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.net.Uri;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;
import java.time.LocalDate;
import java.util.concurrent.FutureTask;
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
        {"Разработчик форка Alarmin", "GitHub", "https://github.com/Omrade"},
        {null, "4PDA", "https://4pda.to/forum/index.php?showuser=8353053"},
        {"Разработчик оригинального приложения Alarmius", "Андрей (Sikambr)", "https://github.com/Sikambr"}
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
            var value = control(nodes, name);
            if (value != null && (title == null || nodes.stream().anyMatch(n -> exact(n.getText(), title))))
                return value;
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
        throw new AssertionError("Missing credit or link " + title + " / " + name);
    }

    private static Rect textBounds(List<AccessibilityNodeInfo> nodes, String label) {
        for (var n : nodes) {
            if (n.isVisibleToUser() && exact(n.getText(), label)) {
                Rect rect = new Rect();
                n.getBoundsInScreen(rect);
                if (!rect.isEmpty()) return rect;
            }
        }
        throw new AssertionError("Missing or clipped " + label);
    }

    private void verifyLayout(boolean modern) {
        var nodes = new ArrayList<AccessibilityNodeInfo>();
        walk(ui.getRootInActiveWindow(), nodes, 0);
        for (var n : nodes) {
            String text = String.valueOf(n.getText());
            check(!text.contains("Профиль"), "Redundant profile label");
            if (modern) check(!exact(text, "Назад"), "Unexpected textual Back");
        }
        check(control(nodes, "Område") == null, "Fork author must be plain text");
        Rect name = textBounds(nodes, "Område");
        Rect git = textBounds(nodes, "GitHub");
        Rect forum = textBounds(nodes, "4PDA");
        check(git.left >= name.right && forum.left >= git.right
                && Math.abs(name.centerY() - git.centerY()) <= 4 && Math.abs(git.centerY() - forum.centerY()) <= 4,
                "Inline credit and independent links " + name + " " + git + " " + forum);
        Rect role = textBounds(nodes, ROWS[0][0]);
        Rect original = textBounds(nodes, ROWS[2][0]);
        Rect license = textBounds(nodes, "GPL-3.0-or-later");
        check(Math.abs(role.left - original.left) <= 2 && Math.abs(role.left - license.left) <= 2
                && license.top >= textBounds(nodes, ROWS[2][1]).bottom,
                "License alignment " + role + " " + original + " " + license);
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

    private static volatile boolean lightClassic;

    // DeviceDefault and Holo may both be dark on the device. Exercise a light framework
    // theme on the real activities in instrumentation only, without changing Android settings.
    static void classicTheme(Activity activity) {
        if (lightClassic) activity.setTheme(android.R.style.Theme_Holo_Light);
    }

    private static SharedPreferences isolated(Context app, boolean modern) {
        check(APP.equals(app.getPackageName()), "Wrong target");
        var db = app.getSharedPreferences("database", 0);
        String path = app.getSharedPreferences("qa_alpha_3_update_work", 0).getString("path", "");
        check(path.startsWith(app.getFilesDir() + "/alarmin-qa3-") && db.getBoolean("custom_enabled", false)
                && path.equals(db.getString("custom_folder", null)), "Isolated Alarmin database required");
        var prefs = app.createDeviceProtectedStorageContext().getSharedPreferences("appearance", 0);
        check(prefs.getBoolean("expressive", false) == modern, "Select the requested shell");
        for (String p : new String[]{android.Manifest.permission.READ_CONTACTS,
                android.Manifest.permission.READ_CALENDAR, android.Manifest.permission.WRITE_CALENDAR})
            check(app.checkSelfPermission(p) != PackageManager.PERMISSION_GRANTED, "Local-only test session required");
        return prefs;
    }

    private static void verifyClassicTheme(Activity activity) {
        var colors = activity.obtainStyledAttributes(new int[]{android.R.attr.colorBackground});
        int bg = colors.getColor(0, 0);
        colors.recycle();
        check((android.graphics.Color.luminance(bg) > .5f) == lightClassic, "Classic background " + Integer.toHexString(bg));
    }

    private static void close(Instrumentation runner, Instrumentation.ActivityMonitor monitor) {
        Activity active = monitor.getLastActivity();
        if (active != null && !active.isDestroyed() && !active.isFinishing()) runner.runOnMainSync(active::finish);
        runner.removeMonitor(monitor);
        runner.waitForIdleSync();
    }

    public static String run(Instrumentation runner, Context app, boolean modern, IntConsumer orientation) {
        var prefs = isolated(app, modern);
        String selected = prefs.getString("expressive_selected", null);
        var colors = app.getSharedPreferences("alarmin_expressive", 0);
        String previous = colors.getString("appearance_mode", null);
        AboutProbe probe = new AboutProbe(runner);
        String shell = modern ? "expressive" : "classic";
        try {
            for (String theme : new String[]{"light", "dark"}) {
                lightClassic = !modern && theme.equals("light");
                if (modern) check(colors.edit().putString("appearance_mode", theme).commit(), "Set theme");
                probe.about(modern, orientation, "alpha5-about-" + shell + "-" + theme + "-");
            }
            return "PASS " + shell + " About, plain Område, aligned GPL, three blocked exact HTTPS VIEWs per theme, rotation";
        } finally {
            orientation.accept(-1);
            lightClassic = false;
            if (modern) check(colors.edit().putString("appearance_mode", previous).commit()
                    && prefs.edit().putString("expressive_selected", selected).commit(), "Restore About preferences");
        }
    }

    private void about(boolean modern, IntConsumer orientation, String prefix) {
        String cls = APP + (modern ? ".expressive.ExpressiveMainActivity" : ".AboutActivity");
        var monitor = runner.addMonitor(cls, null, false);
        try {
            orientation.accept(1);
            runner.startActivitySync(new Intent().setClassName(APP, cls).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            Activity first = oriented(monitor, 1);
            if (modern) {
                click(await(null, "Дополнительно"));
                click(await(null, "Об Alarmin"));
            } else verifyClassicTheme(first);
            await(ROWS[0][0], ROWS[0][1]);
            // The first semantics snapshot can still contain the scale of the entry transition.
            SystemClock.sleep(850);
            if (Build.VERSION.SDK_INT >= 34) ui.clearCache();
            else ((ProbeRunner) runner).announceHost(ui);
            runner.waitForIdleSync();
            verifyLayout(modern);
            verifyLinks();
            Shots.show(prefix + "portrait");
            orientation.accept(0);
            runner.runOnMainSync(() -> first.setRequestedOrientation(0));
            oriented(monitor, 2);
            for (String[] row : ROWS) await(null, row[1]);
            // Show the end of the page when the landscape window needs scrolling.
            var nodes = new ArrayList<AccessibilityNodeInfo>();
            walk(ui.getRootInActiveWindow(), nodes, 0);
            for (var n : nodes) {
                if (n.isScrollable() && act(n, AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)) {
                    SystemClock.sleep(650);
                    break;
                }
            }
            Shots.show(prefix + "landscape");
            if (modern) {
                check(ours(ui.getRootInActiveWindow()), "Expected About window");
                runner.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK);
                await(null, "Дополнительно");
            }
        } finally {
            close(runner, monitor);
        }
    }

    private static final String[] EVENTS = {"День рождения", "Годовщина"};
    private static final Uri TABLE = Uri.parse("content://" + APP + ".DatabaseProvider/custom/events");

    private static void icon(ImageView image, boolean active) {
        String name = active ? "ex_bell_active" : "ex_bell_muted";
        String label = active ? "Напоминание включено" : "Без напоминания";
        check(image != null && image.isShown() && image.getDrawable() != null
                && label.contentEquals(image.getContentDescription()) && !image.isClickable(), "Bell semantics " + label);
        int size = image.getWidth();
        check(size > 0 && size == image.getHeight()
                && size <= Math.ceil(image.getResources().getDisplayMetrics().density * 20), "Bell size " + size);
        // Compare rendered alpha, so dynamic accent colors do not affect the shape assertion.
        var expected = image.getContext().getDrawable(image.getResources().getIdentifier(name, "drawable", APP));
        var actual = image.getDrawable().getConstantState().newDrawable(image.getResources());
        Bitmap reference = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Bitmap copy = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        expected.setBounds(0, 0, size, size);
        actual.setBounds(0, 0, size, size);
        expected.draw(new Canvas(reference));
        actual.draw(new Canvas(copy));
        int painted = 0;
        for (int y = 0; y < size; y++) for (int x = 0; x < size; x++) {
            int alpha = copy.getPixel(x, y) >>> 24;
            check((reference.getPixel(x, y) >>> 24) == alpha, "Incorrect icon for " + label);
            if (alpha > 0) painted++;
        }
        check(painted > 0, "Empty icon");
        reference.recycle();
        copy.recycle();
    }

    private static boolean inspect(Activity activity, LocalDate today) {
        var fragment = (android.app.ListFragment) activity.getFragmentManager().findFragmentByTag("classic:events");
        if (fragment == null || !fragment.isVisible() || !fragment.getUserVisibleHint()) return false;
        var list = fragment.getListView();
        if (list.getChildCount() != 2 || !list.isShown()) return false;
        for (int i = 0; i < 2; i++) {
            ViewGroup row = (ViewGroup) list.getChildAt(i);
            TextView title = row.findViewById(android.R.id.text1);
            TextView detail = row.findViewById(android.R.id.text2);
            TextView remaining = null;
            ImageView image = null;
            for (int index = 0; index < row.getChildCount(); index++) {
                var child = row.getChildAt(index);
                if (child instanceof ImageView bell) image = bell;
                if (child instanceof TextView text) {
                    check(!text.getText().toString().contains("Напоминание включено")
                            && !text.getText().toString().contains("Без напоминания"), "Reminder text in row");
                    if (text != title && text != detail) remaining = text;
                }
            }
            int days = 42 + i;
            LocalDate original = today.plusDays(days).minusYears(10);
            String summary = detail.getText().toString();
            check(EVENTS[i].contentEquals(title.getText()) && summary.contains("На устройстве")
                    && summary.contains(Integer.toString(original.getYear())) && summary.contains("9 лет")
                    && remaining != null && remaining.isShown() && remaining.getText().toString().contains(Integer.toString(days)),
                    "Missing title, date, age, origin or countdown: " + summary);
            icon(image, i == 0);
            check(detail.getRight() <= image.getLeft() && image.getBottom() <= row.getHeight()
                    && image.getTop() >= remaining.getBottom() - 3
                    && detail.getLineCount() <= 2 && detail.getLayout().getEllipsisCount(detail.getLineCount() - 1) == 0,
                    "Clipped or overlapping event detail");
        }
        return true;
    }

    private static void checkEvents(Instrumentation runner, LocalDate today, String theme) throws Exception {
        String cls = APP + ".MainActivity";
        var monitor = runner.addMonitor(cls, null, false);
        try {
            runner.startActivitySync(new Intent().setClassName(APP, cls)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra("tab", 2));
            Activity activity = oriented(monitor, 1);
            verifyClassicTheme(activity);
            long until = SystemClock.elapsedRealtime() + 7000;
            do {
                var pass = new FutureTask<Boolean>(() -> inspect(activity, today));
                runner.runOnMainSync(pass);
                if (pass.get()) {
                    Shots.show("alpha5-events-classic-" + theme + "-bells");
                    return;
                }
                SystemClock.sleep(120);
            } while (SystemClock.elapsedRealtime() < until);
            throw new AssertionError("Missing real Classic event list");
        } finally {
            close(runner, monitor);
        }
    }

    public static String bells(Instrumentation runner, Context app, IntConsumer orientation) throws Exception {
        var prefs = isolated(app, false);
        String visible = "classic_visible_events", selected = "classic_selected";
        var restore = prefs.edit().putString(selected, prefs.getString(selected, null));
        if (prefs.contains(visible)) restore.putBoolean(visible, prefs.getBoolean(visible, false));
        else restore.remove(visible);
        var resolver = app.getContentResolver();
        try (var rows = resolver.query(TABLE, new String[]{"_id"}, null, null, null)) {
            check(rows != null && !rows.moveToFirst(), "Expected an empty isolated events table");
        }
        var today = LocalDate.now();
        var key = "QA-bells-" + java.util.UUID.randomUUID() + "-";
        try {
            check(prefs.edit().putBoolean(visible, true).commit(), "Enable Classic events");
            for (int i = 0; i < EVENTS.length; i++) {
                LocalDate date = today.plusDays(42 + i).minusYears(10);
                var event = new ContentValues();
                event.put("event_key", key + i);
                event.put("title", EVENTS[i]);
                event.put("day", date.getDayOfMonth());
                event.put("month", date.getMonthValue());
                event.put("year", date.getYear());
                event.put("yearly", 1);
                event.put("reminder", i == 0 ? 1 : 0);
                check(resolver.insert(TABLE, event) != null, "Insert isolated test event");
            }
            orientation.accept(1);
            for (String theme : new String[]{"light", "dark"}) {
                lightClassic = theme.equals("light");
                checkEvents(runner, today, theme);
            }
            return "PASS two Classic themes, active and muted bell shapes, accessibility, date, age, countdown, local origin";
        } finally {
            lightClassic = false;
            orientation.accept(-1);
            try {
                for (int i = 0; i < EVENTS.length; i++) resolver.delete(TABLE, "event_key=? AND title=?",
                        new String[]{key + i, EVENTS[i]});
            } finally {
                check(restore.commit(), "Restore Classic event visibility and selection");
            }
        }
    }
}
