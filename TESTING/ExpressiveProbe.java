package com.omrade.alarmin.qa;

import android.app.Activity;
import android.app.Instrumentation;
import android.app.UiAutomation;
import android.content.ContentUris;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.graphics.Rect;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

/** Russian Expressive UI. Operate on app nodes only, with no global clicks, keys or gestures. */
public final class ExpressiveProbe {
    private static final String APP = "com.omrade.alarmin";
    private static final String ALERT = APP + ".alarms.AlarmAlertActivity";
    private static final Uri ROWS = Uri.parse("content://" + APP + ".DatabaseProvider/alarms");
    private static final String TEST = "Проверить сигнал";
    private static final String ADD = "Добавить будильник";
    private final Instrumentation runner;
    private final UiAutomation automation;
    private final Context app;
    private final String label = "QA-" + UUID.randomUUID().toString().substring(0, 12);
    private final long[] ids = new long[2];

    private ExpressiveProbe(Instrumentation runner, Context app) {
        check(APP.equals(app.getPackageName()), "Expected target context");
        check(Looper.myLooper() != Looper.getMainLooper(), "Call on instrumentation worker");
        this.runner = runner;
        this.app = app;
        automation = runner.getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES);
    }

    private static void check(boolean ok, String reason) {
        if (!ok) throw new AssertionError(reason);
    }

    private static boolean ours(AccessibilityNodeInfo node) {
        return node != null && APP.contentEquals(node.getPackageName() == null ? "" : node.getPackageName());
    }

    private static Rect bounds(AccessibilityNodeInfo node) {
        Rect rect = new Rect();
        node.getBoundsInScreen(rect);
        return rect;
    }

    private static final class Screen {
        final List<AccessibilityNodeInfo> nodes = new ArrayList<>();
        private int visited;

        Screen(AccessibilityNodeInfo root) {
            collect(root, 0);
        }

        private void collect(AccessibilityNodeInfo node, int depth) {
            if (!ours(node) || depth > 30 || ++visited > 400) return;
            if (node.isVisibleToUser() && !bounds(node).isEmpty()) nodes.add(node);
            for (int i = 0; i < node.getChildCount() && visited < 400; i++) collect(node.getChild(i), depth + 1);
        }

        AccessibilityNodeInfo find(String title) {
            for (AccessibilityNodeInfo node : nodes) {
                String text = node.getText() == null ? "" : node.getText().toString().trim();
                if (title.equals(text) || title.startsWith("QA-") && text.contains(title)) return node;
                if (node.getContentDescription() != null && title.contentEquals(node.getContentDescription())) return node;
            }
            return null;
        }
    }

    private Screen screen() {
        if (android.os.Build.VERSION.SDK_INT >= 34) automation.clearCache();
        return new Screen(automation.getRootInActiveWindow());
    }

    private Screen await(String title) {
        long end = SystemClock.elapsedRealtime() + 5500;
        do {
            Screen s = screen();
            if (s.find(title) != null) return s;
            SystemClock.sleep(120);
        } while (SystemClock.elapsedRealtime() < end);
        throw new AssertionError("Missing " + (title.startsWith("QA-") ? "synthetic alarm" : title));
    }

    private boolean action(AccessibilityNodeInfo node, int command) {
        AccessibilityNodeInfo root = automation.getRootInActiveWindow();
        return ours(root) && ours(node) && root.getWindowId() == node.getWindowId()
                && node.isEnabled() && node.isVisibleToUser() && node.performAction(command);
    }

    private void click(String title) {
        AccessibilityNodeInfo node = await(title).find(title);
        for (int i = 0; i < 8 && ours(node); i++, node = node.getParent()) {
            if (node.isClickable() || node.getActionList().contains(AccessibilityNodeInfo.AccessibilityAction.ACTION_CLICK)) {
                check(!node.isCheckable() && !node.isEditable(), "Unexpected control");
                check(action(node, AccessibilityNodeInfo.ACTION_CLICK), "App click failed");
                return;
            }
        }
        throw new AssertionError("No clickable app parent");
    }

    private boolean scroll(Screen screen, boolean down) {
        // Use an ordinary short touch drag. A full accessibility page can skip a
        // small button, especially with a very tall Sound item in the lazy list.
        var root=automation.getRootInActiveWindow();
        if (!ours(root) || screen.find("Сохранить")==null) return false;
        if (android.os.Build.VERSION.SDK_INT < 34) {
            var command = down ? AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD
                    : AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD;
            AccessibilityNodeInfo list = null;
            for (var node : screen.nodes) {
                if (!node.isEditable() && node.isScrollable() && node.getActionList().contains(command)
                        && (list == null || bounds(node).height() > bounds(list).height())) list = node;
            }
            if (list != null && action(list,command.getId())) {
                SystemClock.sleep(560);
                return true;
            }
        }
        Rect page=bounds(root);
        float x=page.left+page.width()*0.10f;
        long start=SystemClock.uptimeMillis();
        for(int i=0;i<=22;i++) {
            float y=page.top + page.height()*(down ? 0.78f-0.31f*i/22f : 0.47f+0.31f*i/22f);
            int kind=i==0 ? android.view.MotionEvent.ACTION_DOWN :
                    i==22 ? android.view.MotionEvent.ACTION_UP : android.view.MotionEvent.ACTION_MOVE;
            var event=android.view.MotionEvent.obtain(start,SystemClock.uptimeMillis(),kind,x,y,0);
            event.setSource(android.view.InputDevice.SOURCE_TOUCHSCREEN);
            try { automation.injectInputEvent(event,true); } finally { event.recycle(); }
            SystemClock.sleep(15);
        }
        SystemClock.sleep(390);
        return true;
    }

    private void locatePreview() {
        boolean soundSeen = false, previewSeen = false;
        long end = SystemClock.elapsedRealtime() + 26000;
        for (int i = 0; i < 14 && SystemClock.elapsedRealtime() < end; i++) {
            Screen s = screen();
            var sound = s.find("Звук");
            var button = s.find(TEST);
            var vibration = s.find("Вибрация");
            Log.i("AlarminProbe", "step="+i+" sound="+(sound!=null)+" preview="+(button!=null)
                +" vibration="+(vibration!=null)+" save="+(s.find("Сохранить")!=null)
                +" time="+(s.find("Время и название")!=null)+" auto="+(s.find("Отложить и выключить")!=null)
                +" repeat="+(s.find("Повтор")!=null)+" nodes="+s.nodes.size());
            if (sound != null) soundSeen = true;
            if (button != null) {
                check(soundSeen && (sound == null || bounds(sound).top < bounds(button).top),
                        "Preview should follow Sound");
                previewSeen = true;
            }
            if (vibration != null) {
                check(previewSeen && (button == null || bounds(button).top < bounds(vibration).top),
                        "Preview should precede Vibration");
                for (int j = 0; j < 3 && s.find(TEST) == null; j++) {
                    if (!scroll(s, false)) break;
                    s = screen();
                }
                check(s.find(TEST) != null, "Preview no longer visible");
                return;
            }
            if (!scroll(s, true)) SystemClock.sleep(180);
        }
        throw new AssertionError("Missing Sound / Preview / Vibration order");
    }

    private void testWindow(String expectedName) throws Exception {
        var monitor = runner.addMonitor(ALERT, null, false);
        try {
            click(TEST);
            Activity window = runner.waitForMonitorWithTimeout(monitor, 5500);
            check(window != null && ALERT.equals(window.getClass().getName()) && APP.equals(window.getPackageName()),
                    "Preview alert window missing");
            SystemClock.sleep(1150);
            FutureTask<Boolean> stop = new FutureTask<>(() -> {
                Object alarm = window.getIntent().getParcelableExtra("AlarmInfo");
                check(alarm != null && Boolean.TRUE.equals(alarm.getClass().getMethod("isTesting").invoke(alarm)),
                        "Refusing to stop a non-preview alert");
                boolean sound = (Boolean)alarm.getClass().getMethod("getSoundFlag").invoke(alarm);
                boolean vibrate = (Boolean)alarm.getClass().getMethod("getVibrateFlag").invoke(alarm);
                boolean playing = false;
                for (var player:app.getSystemService(android.media.AudioManager.class).getActivePlaybackConfigurations()) {
                    if(player.getAudioAttributes().getUsage()==android.media.AudioAttributes.USAGE_ALARM) playing=true;
                }
                Log.i("AlarminProbe","Preview draft sound="+sound+" vibration="+vibrate+" alarmStreamActive="+playing);
                int key = app.getResources().getIdentifier("alarm_alert_stop_imagebutton", "id", APP);
                View button = window.findViewById(key);
                check(button != null && button.isShown() && (button.performClick() || button.performLongClick()),
                        "Could not stop preview");
                return expectedName == null || (sound && vibrate &&
                        expectedName.equals(alarm.getClass().getMethod("getName").invoke(alarm)));
            });
            new Handler(Looper.getMainLooper()).post(stop);
            check(stop.get(4, TimeUnit.SECONDS), "Preview did not use selected draft");
            long end = SystemClock.elapsedRealtime() + 3000;
            while (!window.isFinishing() && !window.isDestroyed() && SystemClock.elapsedRealtime() < end)
                SystemClock.sleep(100);
            check(window.isFinishing() || window.isDestroyed(), "Preview still visible");
            await("Сохранить");
        } finally {
            runner.removeMonitor(monitor);
        }
    }

    private List<List<String>> snapshot() {
        List<List<String>> rows = new ArrayList<>();
        try (Cursor c = app.getContentResolver().query(ROWS, null, "_id>0", null, "_id")) {
            check(c != null && c.getCount() <= 2, "Unexpected alarm list");
            while (c.moveToNext()) {
                long id = c.getLong(c.getColumnIndexOrThrow("_id"));
                check(id == ids[0] || id == ids[1], "Expected an empty list or QA records only");
                check(c.getInt(c.getColumnIndexOrThrow("state_id")) == 0, "Alarm became active");
                List<String> row = new ArrayList<>();
                for (int i = 0; i < c.getColumnCount(); i++) row.add(c.getString(i));
                rows.add(row);
            }
        }
        return rows;
    }

    private void addFixtures() {
        for (int i = 0; i < 2; i++) {
            ContentValues row = new ContentValues();
            row.put("name", label + i);
            row.put("state_id", 0);
            row.put("time_minutes", 421 + i);
            row.put("repeat_id", 0);
            row.put("autostop_seconds", 5);
            row.put("voice_flag", 0);
            row.put("sound_flag", 1);
            row.put("volume_percent", 10);
            row.put("fade_in_seconds", 0);
            row.put("vibrate_flag", 1);
            row.put("vibrate_pattern_text", "0 40 60000");
            ids[i] = ContentUris.parseId(app.getContentResolver().insert(ROWS, row));
            check(ids[i] > 0, "QA insert failed");
        }
    }

    private String exercise(String test) throws Exception {
        var prefs = app.createDeviceProtectedStorageContext().getSharedPreferences("appearance", Context.MODE_PRIVATE);
        check(prefs.getBoolean("expressive", false) && !prefs.getBoolean("events", false)
                && !prefs.getBoolean("tasks", false), "Expected Expressive with hidden sections");
        check(snapshot().isEmpty(), "Empty list required");
        Screen start = await("Добавьте первый будильник.");
        await(ADD);
        if ("template".equals(test)) {
            check(start.find("Будильники") == null && start.find("Действия с будильниками") == null,
                    "Redundant header or actions remain");
            click("Дополнительно");
            click("Изменить шаблон");
            await("Шаблон будильника");
            check(snapshot().isEmpty(), "Template navigation inserted an alarm");
            return "PASS empty list, no redundant heading, template in main menu";
        }
        boolean edit = "previewEdit".equals(test);
        check(edit || "preview".equals(test), "Unknown Expressive action");
        try {
            if (edit) addFixtures();
            var before = snapshot();
            check(before.size() == (edit ? 2 : 0), "Unexpected fixture count");
            click(edit ? label + 0 : ADD);
            await("Время и название");
            if (edit) await(label + 0);
            SystemClock.sleep(320);
            locatePreview();
            testWindow(edit ? label + 0 : null);
            check(before.equals(snapshot()), "Preview wrote to the alarms table");
            return "PASS " + test + ", Sound / Preview / Vibration, test window stopped, records unchanged";
        } finally {
            for (int i = 0; i < ids.length; i++) if (ids[i] > 0) {
                app.getContentResolver().delete(ROWS, "_id=? AND name=?",
                        new String[]{Long.toString(ids[i]), label + i});
            }
            if (edit) check(snapshot().isEmpty(), "QA cleanup incomplete");
        }
    }

    public static String run(Instrumentation runner, Context app, String test) throws Exception {
        String details = new ExpressiveProbe(runner, app).exercise(test);
        Log.i("AlarminProbe", details);
        return details;
    }
}
