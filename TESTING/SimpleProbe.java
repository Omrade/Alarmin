package com.omrade.alarmin.qa;

import android.app.Activity;
import android.app.Instrumentation;
import android.app.NotificationManager;
import android.app.UiAutomation;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Build;
import android.os.SystemClock;
import android.util.Log;
import android.view.accessibility.AccessibilityNodeInfo;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.function.BooleanSupplier;

/** Test the simple settings against UpgradeProbe's private, disposable database only. */
public final class SimpleProbe {
    private static final String APP = "com.omrade.alarmin";
    private static final String LOG = "AlarminProbe";
    private static final Uri ALARMS = Uri.parse("content://" + APP + ".DatabaseProvider/alarms");
    private static final String NOTICE = "alarm_time_message";
    private static final String[] ROWS = {"Интерфейс", "Тема", "Мелодия", "Вибрация",
            "Длительность откладывания", "Уведомление о ближайшем будильнике",
            "Показывать раздел Задачи", "Показывать раздел События"};
    private final Instrumentation runner;
    private final Context app;
    private final boolean modern;
    private final UiAutomation ui;
    private final Class<?> snapshots;
    private final SharedPreferences appearance, notifications;
    private final String marker = "QA-Simple-" + UUID.randomUUID();
    private final Uri tone = Uri.parse("android.resource://" + APP + "/raw/" + marker);
    private Activity home, settings;
    private int scrolls;

    private SimpleProbe(Instrumentation runner, Context app, boolean modern) throws Exception {
        this.runner = runner;
        this.app = app;
        this.modern = modern;
        ui = runner.getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES);
        snapshots = type("database.DatabaseSnapshots");
        appearance = app.createDeviceProtectedStorageContext().getSharedPreferences("appearance", 0);
        notifications = (SharedPreferences) snapshots.getMethod("notificationPreferences", Context.class)
                .invoke(null, app);
    }

    private Class<?> type(String name) throws Exception {
        return Class.forName(APP + "." + name, true, app.getClassLoader());
    }

    private static void require(boolean ok, String why) {
        if (!ok) throw new AssertionError(why);
    }

    private void checkDatabase() throws Exception {
        var config = app.getSharedPreferences("database", 0);
        String path = config.getString("custom_folder", "");
        File folder = new File(path).getCanonicalFile();
        File db = new File(folder, "alarmin.db");
        require(config.getBoolean("custom_enabled", false)
                && path.equals(app.getSharedPreferences("qa_alpha_3_update_work", 0).getString("path", null))
                && app.getFilesDir().getCanonicalFile().equals(folder.getParentFile())
                && folder.getName().matches("alarmin-qa3-[A-Za-z0-9-]+")
                && db.isFile() && db.getCanonicalFile().equals(db), "Isolated QA database required");
        if (home != null) {
            String actual = (String) snapshots.getMethod("activeName", Activity.class).invoke(null, home);
            require(db.equals(new File(actual).getCanonicalFile()), "QA database not active");
        }
    }

    private void noAlarms() {
        try (var c = app.getContentResolver().query(ALARMS, new String[]{"_id"}, null, null, null)) {
            require(c != null && !c.moveToFirst(), "Expected an empty QA database including template");
        }
    }

    private void template() {
        ContentValues row = new ContentValues();
        row.put("_id", 0);
        row.put("state_id", 0);
        row.put("insert_datetime", marker);
        row.put("snooze_minutes", 3);
        row.put("sound_flag", 0);
        row.put("sound_source_id", 50);
        row.put("sound_folder", marker);
        row.put("vibrate_flag", 1);
        row.put("volume_percent", 43);
        row.put("autostop_seconds", 123);
        row.put("vibrate_delay_seconds", 7);
        row.put("vibrate_pattern_text", "140 310 280");
        row.put("sound_delay_seconds", 11);
        row.put("fade_in_seconds", 13);
        row.put("repeat_id", 50);
        row.put("voice_text", marker);
        require(app.getContentResolver().insert(ALARMS, row) != null, "QA template not inserted");
    }

    private Map<String, String> row() {
        Map<String, String> result = new TreeMap<>();
        try (var c = app.getContentResolver().query(ALARMS, null, "_id=0 AND insert_datetime=?",
                new String[]{marker}, null)) {
            require(c != null && c.moveToFirst(), "Lost QA template");
            for (int i = 0; i < c.getColumnCount(); i++)
                result.put(c.getColumnName(i), c.isNull(i) ? null : c.getString(i));
        }
        return result;
    }

    private static boolean ours(AccessibilityNodeInfo node) {
        return node != null && APP.equals(String.valueOf(node.getPackageName()));
    }

    private static void collect(AccessibilityNodeInfo node, List<AccessibilityNodeInfo> result, int depth) {
        if (!ours(node) || depth > 34 || result.size() >= 350) return;
        result.add(node);
        for (int i = 0; i < node.getChildCount(); ++i) collect(node.getChild(i), result, depth + 1);
    }

    private static boolean exact(CharSequence raw, String title) {
        if (raw != null) for (String line : raw.toString().split("[\\r\\n]+|, +"))
            if (title.equals(line.trim())) return true;
        return false;
    }

    private boolean act(AccessibilityNodeInfo node, int action) {
        var root = ui.getRootInActiveWindow();
        return ours(root) && ours(node) && root.getWindowId() == node.getWindowId()
                && node.isVisibleToUser() && node.isEnabled() && !node.isEditable() && node.performAction(action);
    }

    private AccessibilityNodeInfo find(String title, boolean clickable, boolean scroll) {
        long end = SystemClock.elapsedRealtime() + 7000;
        int misses = 0;
        do {
            if (Build.VERSION.SDK_INT >= 34) ui.clearCache();
            var root = ui.getRootInActiveWindow();
            if (Build.VERSION.SDK_INT < 34 && ours(root)) root.refresh();
            var nodes = new ArrayList<AccessibilityNodeInfo>();
            collect(root, nodes, 0);
            for (var n : nodes) {
                if (!n.isVisibleToUser() || !(exact(n.getText(), title) || exact(n.getContentDescription(), title))) continue;
                if (!clickable) return n;
                for (int i = 0; i < 7 && ours(n); ++i, n = n.getParent()) {
                    if (n.isVisibleToUser() && n.isEnabled() && (n.isClickable() || n.getActionList()
                            .contains(AccessibilityNodeInfo.AccessibilityAction.ACTION_CLICK))) return n;
                }
            }
            if (nodes.isEmpty()) ((ProbeRunner)runner).announceHost(ui);
            if (scroll && ++misses % 6 == 0) {
                for (var n : nodes) if (n.isScrollable() && act(n, AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)) {
                    scrolls++;
                    SystemClock.sleep(430);
                    break;
                }
            }
            SystemClock.sleep(100);
        } while (SystemClock.elapsedRealtime() < end);
        var visible = new ArrayList<AccessibilityNodeInfo>();
        collect(ui.getRootInActiveWindow(),visible,0);
        StringBuilder text = new StringBuilder();
        for (var n : visible) if (n.getText() != null) text.append(" [").append(n.getText()).append("]");
        throw new AssertionError("Missing simple setting " + title + text);
    }

    private void click(String title) {
        require(act(find(title, true, true), AccessibilityNodeInfo.ACTION_CLICK), "Click failed " + title);
        runner.waitForIdleSync();
    }

    private static void await(BooleanSupplier done, String reason) {
        long end = SystemClock.elapsedRealtime() + 5500;
        do {
            if (done.getAsBoolean()) return;
            SystemClock.sleep(100);
        } while (SystemClock.elapsedRealtime() < end);
        throw new AssertionError(reason);
    }

    private void selectTone() {
        Intent answer = new Intent().putExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI, tone);
        var blocked = runner.addMonitor(new IntentFilter(RingtoneManager.ACTION_RINGTONE_PICKER),
                new Instrumentation.ActivityResult(Activity.RESULT_OK, answer), true);
        try {
            click(ROWS[2]);
            await(() -> blocked.getHits() == 1 && tone.toString().equals(row().get("sound_file_uri")),
                    "Blocked ringtone result not applied");
            Log.i(LOG, "PASS simple blocked ringtone picker, synthetic PICKED_URI");
        } finally {
            runner.removeMonitor(blocked);
        }
    }

    private void flip(int index, SharedPreferences prefs, String key) {
        boolean old = prefs.getBoolean(key, false);
        click(ROWS[index]);
        await(() -> prefs.getBoolean(key, old) != old, "Not persisted " + ROWS[index]);
    }

    private void checkDraft() throws Exception {
        Class<?> alarm = type("alarms.AlarmInfo");
        Class<?> action = type("CustomInfo$ActionKind");
        Object draft = alarm.getMethod("createFor", Context.class, action, long.class)
                .invoke(null, app, action.getField("ADD").get(null), -1L);
        require(draft != null && (long) alarm.getMethod("getId").invoke(draft) < 0, "New alarm draft required");
        Object[][] fields = {{"getSoundFlag", true}, {"getSoundSourceId", 1},
                {"getSoundFileUriString", tone.toString()}, {"getVibrateFlag", false}, {"getSnoozeMinutes", 10},
                {"getVolumePercent", 43}, {"getAutostopSeconds", 123}, {"getSoundFolder", marker},
                {"getVibrateDelaySeconds", 7}, {"getVibratePatternText", "140 310 280"},
                {"getSoundDelaySeconds", 11}, {"getFadeInSeconds", 13}, {"getVoiceText", marker}};
        for (Object[] field : fields) require(field[1].equals(alarm.getMethod((String) field[0]).invoke(draft)),
                "New alarm failed to inherit " + field[0]);
    }

    private static void restore(SharedPreferences prefs, Map<String, ?> before, String... keys) {
        var edit = prefs.edit();
        for (String key : keys) {
            if (before.containsKey(key)) edit.putBoolean(key, (Boolean) before.get(key));
            else edit.remove(key);
        }
        require(edit.commit(), "Preference restoration failed");
    }

    private Activity start(String name) {
        var activity = runner.startActivitySync(new Intent().setClassName(APP, APP + "." + name)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        runner.waitForIdleSync();
        SystemClock.sleep(500);
        return activity;
    }

    private String exercise() throws Exception {
        checkDatabase();
        require(appearance.getBoolean("expressive", false) == modern && !appearance.getBoolean("settings_advanced", false),
                "Select the expected shell in simple mode");
        require(app.getSystemService(NotificationManager.class).areNotificationsEnabled(),
                "Enable notifications before this test on the dedicated installation");
        var beforeUi = appearance.getAll();
        var beforeNotices = notifications.getAll();
        boolean inserted = false;
        try {
            home = start(modern ? "expressive.ExpressiveMainActivity" : "MainActivity");
            checkDatabase();
            noAlarms();
            template();
            inserted = true;
            Map<String, String> expected = row();
            if (modern) {
                click("Дополнительно");
                click("Настройки");
            } else settings = start("settings.SettingsActivity");
            find(ROWS[0], true, true);
            find(ROWS[1], true, true);
            boolean wheel = appearance.getBoolean("wheel_time", false);
            click("Способ выбора времени");
            click(wheel ? "Циферблат" : "Колесо");
            await(() -> appearance.getBoolean("wheel_time", false) != wheel, "Time picker not persisted");
            SystemClock.sleep(650);
            require(expected.equals(row()), "Time picker changed alarm template");
            selectTone();
            expected.put("sound_flag", "1");
            expected.put("sound_source_id", "1");
            expected.put("sound_file_uri", tone.toString());
            require(expected.equals(row()), "Ringtone changed unrelated columns");
            click(ROWS[3]);
            expected.put("vibrate_flag", "0");
            await(() -> expected.equals(row()), "Vibration or unrelated fields changed incorrectly");
            click(ROWS[4]);
            click("10 мин");
            expected.put("snooze_minutes", "10");
            await(() -> expected.equals(row()), "Snooze or unrelated fields changed incorrectly");
            // Wait for the system dialog window to finish closing before scrolling settings.
            SystemClock.sleep(650);
            flip(5, notifications, NOTICE);
            flip(6, appearance, "tasks");
            flip(7, appearance, "events");
            require(expected.equals(row()), "Unexpected template change");
            checkDraft();
            return "PASS simple " + (modern ? "Expressive" : "Classic")
                    + " 9 rows, time picker, blocked tone, vibration, snooze, notification, tasks, events, "
                    + "template columns and ADD draft, scrolls=" + scrolls + ", restored";
        } finally {
            runner.runOnMainSync(() -> {
                if (settings != null) settings.finish();
                if (home != null) home.finish();
            });
            runner.waitForIdleSync();
            try {
                if (inserted) {
                    checkDatabase();
                    require(app.getContentResolver().delete(ALARMS, "_id=0 AND insert_datetime=?",
                            new String[]{marker}) == 1, "QA template cleanup");
                    noAlarms();
                }
            } finally {
                try { restore(appearance, beforeUi, "tasks", "events", "wheel_time"); }
                finally { restore(notifications, beforeNotices, NOTICE); }
            }
        }
    }

    public static String run(Instrumentation runner, Context app, boolean modern) throws Exception {
        require(APP.equals(app.getPackageName()), "Expected target application context");
        return new SimpleProbe(runner, app, modern).exercise();
    }
}
