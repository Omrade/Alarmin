package com.omrade.alarmin;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.ContentUris;
import android.content.ContentValues;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.service.notification.StatusBarNotification;
import android.util.Log;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

/** Test-only. Call from an Instrumentation worker thread on an authorized physical phone. */
public final class AlarmProbe {
    private static final String APP = "com.omrade.alarmin";
    private static final String TAG = "AlarminProbe";
    private static final Uri ROWS = Uri.parse("content://" + APP + ".DatabaseProvider/alarms");
    private static final String[] OPTIONS = {"alarm_time_message", "alarm_skip_upcoming",
            "alarm_notice_lead", "alarm_notice_after", "notice_end_wall", "notice_end_tick", "notice_end_boot"};
    private final String label = "QA Alarmin " + UUID.randomUUID();
    private final List<Long> ids = new ArrayList<>();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Context target;
    private final Class<?> ring, item;
    private final Method update;
    private final SharedPreferences options;
    private final Map<String, ?> before;

    private AlarmProbe(Context context) throws Exception {
        check(APP.equals(context.getPackageName()), "Wrong target");
        check(Looper.myLooper() != Looper.getMainLooper(), "Call on a worker thread");
        target = context;
        ring = load("alarms.RingControl");
        item = load("alarms.RingControl$Item");
        update = load("alarms.AlarmReceiver").getMethod("updateAll", Context.class, String.class);
        options = (SharedPreferences) load("database.DatabaseSnapshots")
                .getMethod("notificationPreferences", Context.class).invoke(null, context);
        before = options.getAll();
    }

    private Class<?> load(String suffix) throws Exception {
        return Class.forName(APP + "." + suffix, true, target.getClassLoader());
    }

    private static void check(boolean pass, String message) {
        if (!pass) throw new AssertionError(message);
    }

    private <T> T main(Callable<T> code) throws Exception {
        FutureTask<T> call = new FutureTask<>(code);
        handler.post(call);
        return call.get(10, TimeUnit.SECONDS);
    }

    private void refresh() throws Exception {
        main(() -> update.invoke(null, target, "Instrumentation"));
    }

    private long create(long when, boolean daily, boolean pulse, int auto) {
        Calendar local = Calendar.getInstance();
        local.setTimeInMillis(when);
        ContentValues row = new ContentValues();
        row.put("name", label);
        row.put("state_id", 1);
        row.put("time_minutes", local.get(Calendar.HOUR_OF_DAY) * 60 + local.get(Calendar.MINUTE));
        row.put("next_millis", when);
        row.put("offset_millis_utc_to_local", local.getTimeZone().getOffset(when));
        row.put("repeat_id", daily ? 50 : 0);
        row.put("snooze_minutes", 5);
        row.put("autostop_seconds", auto);
        row.put("sound_flag", pulse ? 1 : 0);
        row.put("volume_percent", 10);
        row.put("fade_in_seconds", 0);
        row.put("vibrate_flag", pulse ? 1 : 0);
        row.put("vibrate_pattern_text", "0 40 60000");
        row.put("voice_flag", 0);
        long id = ContentUris.parseId(target.getContentResolver().insert(ROWS, row));
        ids.add(id);
        return id;
    }

    private String[] key(long id) { return new String[]{Long.toString(id), label}; }

    private long[] state(long id) {
        try (Cursor cursor = target.getContentResolver().query(ROWS,
                new String[]{"state_id", "next_millis", "snooze_minutes", "repeat_id"},
                "_id=? AND name=?", key(id), null)) {
            check(cursor != null && cursor.moveToFirst(), "Missing fixture");
            return new long[]{cursor.getInt(0), cursor.getLong(1), cursor.getInt(2), cursor.getInt(3)};
        }
    }

    private Object live(long id, boolean head) throws Exception {
        for (Object candidate : (List<?>) ring.getMethod("active", Context.class).invoke(null, target)) {
            if (item.getField("id").getLong(candidate) == id
                    && label.equals(item.getField("name").get(candidate))
                    && item.getField("ringing").getBoolean(candidate) == head) return candidate;
        }
        return null;
    }

    private void waitFor(String message, long timeout, Callable<Boolean> condition) throws Exception {
        long end = SystemClock.elapsedRealtime() + timeout;
        do {
            if (condition.call()) return;
            SystemClock.sleep(120);
        } while (SystemClock.elapsedRealtime() < end);
        throw new AssertionError(message);
    }

    private Notification notice(int id, long time) {
        for (StatusBarNotification row : target.getSystemService(NotificationManager.class).getActiveNotifications()) {
            Notification n = row.getNotification();
            if (row.getId() == id && label.contentEquals(n.extras.getCharSequence(Notification.EXTRA_TITLE, ""))
                    && (time == 0 || time == n.when)) return n;
        }
        return null;
    }

    private void skipFromNotification(long first) throws Exception {
        if (!target.getSystemService(NotificationManager.class).areNotificationsEnabled()) {
            Log.i(TAG, "INFO Notifications disabled, skip action not exercised");
            return;
        }
        options.edit().putBoolean("alarm_time_message", true).putBoolean("alarm_skip_upcoming", true)
                .putInt("alarm_notice_lead", 0).putInt("alarm_notice_after", -1).commit();
        refresh();
        long due = state(first)[1];
        waitFor("Upcoming notification missing", 4000, () -> notice(10, due) != null);
        Notification n = notice(10, due);
        check(n != null && n.deleteIntent != null && n.actions != null && n.actions.length > 0,
                "Upcoming controls missing");
        check(n.extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER)
                && n.extras.getBoolean(Notification.EXTRA_CHRONOMETER_COUNT_DOWN), "Countdown missing");
        PendingIntent skip = n.actions[0].actionIntent;
        skip.send();
        waitFor("Skip did not disable one-shot", 4000, () -> state(first)[0] == 0);
        try { skip.send(); } catch (PendingIntent.CanceledException expected) { }
        SystemClock.sleep(250);
        check(state(first)[0] == 0, "Expired command changed alarm");
        Log.i(TAG, "PASS countdown, notification skip action and expired command");
    }

    private void verifyEditorValues() throws Exception {
        Class<?> info = load("alarms.AlarmInfo");
        Object alarm = info.getConstructor().newInstance();
        String[] fields = {"SnoozeMinutes", "AutostopSeconds", "VibrateDelaySeconds",
                "SoundDelaySeconds", "FadeInSeconds", "VolumePercent"};
        int[] typed = {7, 12, 17, 23, 13, 37};
        int[] maximum = {1440, 3600, 3600, 3600, 3600, 100};
        for (int i = 0; i < fields.length; i++) {
            Method setter = info.getMethod("set" + fields[i], int.class);
            Method getter = info.getMethod("get" + fields[i]);
            for (int value : new int[]{-1, 0, 1, typed[i], maximum[i], maximum[i] + 1}) {
                setter.invoke(alarm, value);
                int expected = Math.min(maximum[i], Math.max(0, value));
                check((Integer) getter.invoke(alarm) == expected, "Unexpected " + fields[i] + " for " + value);
            }
        }
        Log.i(TAG, "PASS exact editor values and boundaries for snooze, auto-stop, effects and volume");
    }

    private void exercise() throws Exception {
        long first = create(System.currentTimeMillis() + 900_000L, false, false, 3);
        skipFromNotification(first);
        long due = System.currentTimeMillis() + 12_000L;
        long following = due + 10_000L;
        long one = create(due, false, true, 10);
        long daily = create(due, true, false, 10);
        long last = create(following, false, false, 3);
        refresh();
        AlarmManager manager = target.getSystemService(AlarmManager.class);
        waitFor("No system registration", 3500, () -> manager.getNextAlarmClock() != null
                && manager.getNextAlarmClock().getTriggerTime() <= due);
        boolean exact = manager.getNextAlarmClock().getTriggerTime() == due;
        Log.i(TAG, "System next matches synthetic deadline=" + exact);
        waitFor("Pair not delivered to queue", 24000, () ->
                main(() -> live(one, true) != null && live(daily, false) != null));
        Log.i(TAG, "PASS same-time queue, observed delayMs=" + (System.currentTimeMillis() - due)
                + ", requested sound=10%, vibration=40ms, foregroundNotification=" + (notice(11, 0) != null));
        SystemClock.sleep(1000);
        long[] times = main(() -> {
            Object current = live(one, true);
            long start = System.currentTimeMillis();
            boolean sent = (Boolean) ring.getMethod("snooze", Context.class, item, int.class)
                    .invoke(null, target, current, 1);
            check(sent, "Snooze rejected");
            return new long[]{start, System.currentTimeMillis()};
        });
        long[] snoozed = state(one);
        check(snoozed[0] == 2 && snoozed[1] >= times[0] + 60_000L && snoozed[1] <= times[1] + 60_000L
                && snoozed[2] == 5, "Incorrect snooze interval or altered default");
        main(() -> {
            Object current = live(daily, true);
            check(current != null, "Waiting alarm not promoted");
            check((Boolean)ring.getMethod("dismiss", Context.class, item).invoke(null, target, current), "Dismiss failed");
            return null;
        });
        long[] repeated = state(daily);
        check(repeated[0] == 1 && repeated[1] > due && repeated[3] == 50, "Daily alarm failed to advance");
        check(state(one)[1] == snoozed[1], "Neighbor affected snooze");
        Log.i(TAG, "PASS snooze deltaMs=" + (snoozed[1] - times[0]) + ", daily recurrence, independent stop");
        waitFor("Sequential alarm never started", 17500, () -> main(() -> live(last, true) != null));
        waitFor("One-shot not disabled by auto-stop", 9000, () -> state(last)[0] == 0);
        Log.i(TAG, "PASS sequential one-shot and auto-stop");
    }

    private void cleanup() throws Exception {
        try {
            main(() -> {
                for (int i = ids.size() - 1; i >= 0; i--) {
                    long id = ids.get(i);
                    Object current = live(id, false);
                    if (current == null) current = live(id, true);
                    if (current != null) ring.getMethod("dismiss", Context.class, item).invoke(null, target, current);
                }
                return null;
            });
        } finally {
            for (Long id : ids) target.getContentResolver().delete(ROWS, "_id=? AND name=?", key(id));
            SharedPreferences.Editor restore = options.edit();
            for (String key : OPTIONS) {
                Object value = before.get(key);
                if (value == null) restore.remove(key);
                if (value instanceof Integer) restore.putInt(key, (Integer) value);
                if (value instanceof Long) restore.putLong(key, (Long) value);
                if (value instanceof Boolean) restore.putBoolean(key, (Boolean) value);
            }
            restore.commit();
            refresh();
            try (Cursor cursor = target.getContentResolver().query(ROWS, new String[]{"_id"},
                    "name=?", new String[]{label}, null)) {
                check(cursor != null && !cursor.moveToFirst(), "Fixture cleanup failed");
            }
            Log.i(TAG, "PASS cleaned only synthetic alarms and restored timing options");
        }
    }

    public static void run(Context context) throws Exception {
        AlarmProbe probe = new AlarmProbe(context);
        probe.verifyEditorValues();
        try (Cursor rows = context.getContentResolver().query(ROWS, new String[]{"_id"},
                "_id>0 AND state_id>0", null, null)) {
            check(rows != null && !rows.moveToFirst(), "Active alarms exist, skipped to protect them");
        }
        try { probe.exercise(); } finally { probe.cleanup(); }
    }
}
