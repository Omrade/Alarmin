package com.omrade.alarmin;

import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.ContentUris;
import android.content.ContentValues;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.service.notification.StatusBarNotification;
import android.text.format.DateFormat;

import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

/** Phone-side tests only. No listener, watch, simulated bridge, audio or vibration. */
public final class WearProbe {
    private static final String APP = "com.omrade.alarmin";
    private static final String KEY = "alarm_wear_os", CARD = "alarmin_wear_alarm";
    private static final String SWIPE = "alarm_swipe_to_stop", SKIP = "alarm_skip_upcoming";
    private static final Uri ROWS = Uri.parse("content://" + APP + ".DatabaseProvider/alarms");
    private final String label = "QA-Wear-" + UUID.randomUUID().toString().substring(0, 8);
    private final Context app;
    private final NotificationManager manager;
    private final Class<?> settings;
    private final SharedPreferences prefs;
    private final Map<String, ?> before;

    private WearProbe(Context context) throws Exception {
        app = context;
        manager = app.getSystemService(NotificationManager.class);
        settings = load("expressive.SettingsStorageKt");
        prefs = (SharedPreferences) load("database.DatabaseSnapshots")
                .getMethod("notificationPreferences", Context.class).invoke(null, app);
        before = prefs.getAll();
    }

    private Class<?> load(String suffix) throws Exception {
        return Class.forName(APP + "." + suffix, true, app.getClassLoader());
    }

    private static void check(boolean ok, String why) {
        if (!ok) throw new AssertionError(why);
    }

    private static void waitFor(String what, Callable<Boolean> condition) throws Exception {
        long end = SystemClock.elapsedRealtime() + 12000;
        do {
            if (condition.call()) return;
            SystemClock.sleep(120);
        } while (SystemClock.elapsedRealtime() < end);
        throw new AssertionError(what);
    }

    private static void main(Callable<?> action) throws Exception {
        FutureTask<?> task = new FutureTask<>(action);
        new Handler(Looper.getMainLooper()).post(task);
        task.get(10, TimeUnit.SECONDS);
    }

    private void refresh() throws Exception {
        main(() -> load("alarms.AlarmReceiver").getMethod("updateAll", Context.class, String.class)
                .invoke(null, app, "WearProbe"));
    }

    private Bundle read() throws Exception {
        return (Bundle) settings.getMethod("readSettings", Context.class).invoke(null, app);
    }

    private void wear(boolean value) throws Exception {
        Bundle saved = read();
        settings.getMethod("storeSetting", Context.class, Bundle.class, String.class, Object.class)
                .invoke(null, app, saved, KEY, value ? 1 : 0);
        settings.getMethod("applySetting", Context.class, String.class).invoke(null, app, KEY);
        main(() -> null);
        Bundle after = read();
        check(after.getInt(KEY, -1) == (value ? 1 : 0) && prefs.getBoolean(KEY, false) == value, "Wear setting");
        check(saved.getInt(SKIP) == after.getInt(SKIP) && saved.getInt(SWIPE) == after.getInt(SWIPE),
                "Wear setting changed swipe preferences");
    }

    private long create(long due) {
        Calendar time = Calendar.getInstance();
        time.setTimeInMillis(due);
        ContentValues row = new ContentValues();
        row.put("name", label);
        row.put("time_minutes", time.get(Calendar.HOUR_OF_DAY) * 60 + time.get(Calendar.MINUTE));
        row.put("next_millis", due);
        row.put("offset_millis_utc_to_local", time.getTimeZone().getOffset(due));
        row.put("repeat_id", 0);
        row.put("snooze_minutes", 3);
        row.put("autostop_seconds", 35);
        row.put("state_id", 1);
        row.put("sound_flag", 0);
        row.put("vibrate_flag", 0);
        row.put("voice_flag", 0);
        return ContentUris.parseId(app.getContentResolver().insert(ROWS, row));
    }

    private long[] state(long id) {
        try (Cursor row = app.getContentResolver().query(ROWS, new String[]{"state_id", "next_millis"},
                "_id=? AND name=?", new String[]{Long.toString(id), label}, null)) {
            check(row != null && row.moveToFirst(), "Lost Wear fixture");
            return new long[]{row.getLong(0), row.getLong(1)};
        }
    }

    private Notification find(String key) {
        Notification match = null;
        for (StatusBarNotification entry : manager.getActiveNotifications()) {
            Notification card = entry.getNotification();
            if (!label.contentEquals(card.extras.getCharSequence(Notification.EXTRA_TITLE, ""))) continue;
            if ("upcoming".equals(key) ? entry.getId() != 10
                    : "alarm".equals(key) ? !key.equals(card.getChannelId()) : !key.equals(entry.getTag())) continue;
            check(match == null, "Duplicate " + key);
            match = card;
        }
        return match;
    }

    private Notification card(long due) throws Exception {
        waitFor("Wear card not posted", () -> find(CARD) != null);
        Notification n = find(CARD);
        check(n.when == due && DateFormat.getTimeFormat(app).format(new Date(due))
                .contentEquals(n.extras.getCharSequence(Notification.EXTRA_TEXT, "")), "Incorrect occurrence time");
        check(Notification.CATEGORY_ALARM.equals(n.category) && CARD.equals(n.getChannelId()), "Wear category/channel");
        check((n.flags & (Notification.FLAG_ONGOING_EVENT | Notification.FLAG_NO_CLEAR | Notification.FLAG_LOCAL_ONLY
                | Notification.FLAG_FOREGROUND_SERVICE)) == 0, "Not bridgeable");
        check(n.getTimeoutAfter() == 35000L && n.deleteIntent == null && n.fullScreenIntent == null
                && n.sound == null && n.vibrate == null,
                "Wear controls must be silent and independent");
        var channel = manager.getNotificationChannel(CARD);
        check(channel != null && channel.getSound() == null && !channel.shouldVibrate(), "Phone channel alerts");
        check(n.actions != null && n.actions.length == 2 &&
                !n.actions[0].actionIntent.equals(n.actions[1].actionIntent), "Stop/snooze controls");
        check((find("alarm").flags & Notification.FLAG_ONGOING_EVENT) != 0, "Foreground card lost");
        return n;
    }

    private static void expired(PendingIntent action) throws Exception {
        try { action.send(); } catch (PendingIntent.CanceledException expected) { }
        SystemClock.sleep(280);
    }

    private void exercise() throws Exception {
        if (!prefs.contains(KEY)) check(read().getInt(KEY, -1) == 0, "Wear default");
        check(prefs.edit().putBoolean("alarm_time_message", false).putBoolean(SWIPE, false)
                .putBoolean(SKIP, true).commit(), "Test preferences");
        wear(false);
        long due = System.currentTimeMillis() + 5500;
        long first = create(due), second = create(due);
        refresh();
        waitFor("First alarm did not ring", () -> find("alarm") != null);
        check(find(CARD) == null && find("alarm").deleteIntent == null, "Wear or swipe enabled by default");
        wear(true);
        PendingIntent disabled = card(due).actions[0].actionIntent;
        wear(false);
        waitFor("Wear disable left a card", () -> find(CARD) == null);
        expired(disabled);
        check(find("alarm") != null && state(first)[0] == 1, "Disabling stopped playback");
        wear(true);
        Notification firstCard = card(due);
        check(find("alarm").deleteIntent == null, "Wear enabled swipe");
        check(prefs.edit().putBoolean(SWIPE, true).commit(), "Enable separate swipe target");
        long now = System.currentTimeMillis();
        firstCard.actions[1].actionIntent.send();
        waitFor("Snooze did not persist", () -> state(first)[0] == 2);
        long next = state(first)[1];
        check(Math.abs(next - now - 180000) < 5000 && state(second)[0] == 1, "Wrong snooze or neighbor");
        waitFor("Queued alarm not promoted", () -> find("alarmin_swipe_control") != null);
        Notification secondCard = card(due);
        check((find("alarmin_swipe_control").flags & Notification.FLAG_LOCAL_ONLY) != 0,
                "Duplicate watch controls");
        check(find("alarm").deleteIntent != null && !firstCard.actions[0].actionIntent.equals(secondCard.actions[0].actionIntent),
                "Swipe or new session identity");
        expired(firstCard.actions[0].actionIntent);
        expired(firstCard.actions[1].actionIntent);
        check(state(second)[0] == 1 && find(CARD) != null, "Stale action changed neighbor");
        secondCard.actions[0].actionIntent.send();
        waitFor("Stop or cleanup failed", () -> state(second)[0] == 0 && find(CARD) == null
                && find("alarm") == null && find("alarmin_swipe_control") == null);
        check(state(first)[0] == 2 && state(first)[1] == next, "Stop canceled pending snooze");
    }

    private void clean() throws Exception {
        try {
            main(() -> {
                var ring = load("alarms.RingControl");
                var item = load("alarms.RingControl$Item");
                var active = (List<?>) ring.getMethod("active", Context.class).invoke(null, app);
                for (int i = active.size() - 1; i >= 0; i--) {
                    Object target = active.get(i);
                    if (label.equals(item.getField("name").get(target)))
                        ring.getMethod("dismiss", Context.class, item).invoke(null, app, target);
                }
                return null;
            });
        } finally {
            app.getContentResolver().delete(ROWS, "name=? AND _id>0", new String[]{label});
            var edit = prefs.edit();
            for (String key : new String[]{KEY, SWIPE, SKIP, "alarm_time_message", "alarm_notice_lead", "alarm_notice_after"}) {
                Object saved = before.get(key);
                if (saved instanceof Integer) edit.putInt(key, (Integer) saved);
                else if (saved instanceof Boolean) edit.putBoolean(key, (Boolean) saved);
                else edit.remove(key);
            }
            check(edit.commit(), "Could not restore preferences");
            refresh();
        }
    }

    private void swipe() throws Exception {
        check(manager.areNotificationsEnabled(), "Notifications disabled");
        try (Cursor rows = app.getContentResolver().query(ROWS, new String[]{"_id"},
                "_id>0 AND state_id>0", null, null)) {
            check(rows != null && !rows.moveToFirst(), "Active alarms exist, skipped to protect them");
        }
        check(prefs.edit().putBoolean("alarm_time_message", true).putBoolean(SKIP, false)
                .putBoolean(SWIPE, true).putInt("alarm_notice_lead", 0).putInt("alarm_notice_after", -1)
                .commit(), "Could not set swipe options");
        long due = System.currentTimeMillis() + 600000;
        long future = create(due);
        refresh();
        waitFor("Upcoming card missing", () -> find("upcoming") != null);
        Notification info = find("upcoming");
        check(info.when == due && info.deleteIntent != null && (info.actions == null || info.actions.length == 0),
                "Unexpected upcoming controls");
        info.deleteIntent.send();
        waitFor("Hide failed", () -> find("upcoming") == null);
        check(state(future)[0] == 1 && state(future)[1] == due, "Hide changed schedule");
        check(prefs.edit().putBoolean(SKIP, true).commit(), "Could not enable skip");
        refresh();
        waitFor("Skip card missing", () -> find("upcoming") != null);
        Notification skip = find("upcoming");
        check(skip.when == due && skip.actions != null && skip.actions.length == 1 && skip.deleteIntent != null,
                "Missing skip command");
        skip.deleteIntent.send();
        waitFor("Skip failed", () -> state(future)[0] == 0 && find("upcoming") == null);
        check(prefs.edit().putBoolean("alarm_time_message", false).commit(), "Could not hide upcoming");
        long now = System.currentTimeMillis() + 4500;
        long id = create(now);
        refresh();
        Notification wear = card(now);
        waitFor("Missing swipe target", () -> find("alarmin_swipe_control") != null);
        Notification swipe = find("alarmin_swipe_control");
        check(swipe.deleteIntent != null && swipe.deleteIntent.equals(find("alarm").deleteIntent)
                && wear.deleteIntent == null, "Wrong swipe target");
        swipe.deleteIntent.send();
        waitFor("Swipe did not stop active alarm", () -> state(id)[0] == 0 && find(CARD) == null
                && find("alarm") == null && find("alarmin_swipe_control") == null);
        check(state(future)[0] == 0 && read().getInt(KEY) == 1, "Swipe changed Wear or earlier alarm");
    }

    private static final String PROCESS = UUID.randomUUID().toString();

    public static String persist(Context context, String test) throws Exception {
        var db = context.getSharedPreferences("database", 0);
        String path = context.getSharedPreferences("qa_alpha_3_update_work", 0).getString("path", "");
        check(APP.equals(context.getPackageName()) && Looper.myLooper() != Looper.getMainLooper()
                && db.getBoolean("custom_enabled", false) && path.startsWith(context.getFilesDir() + "/alarmin-qa3-")
                && path.equals(db.getString("custom_folder", null)), "Isolated database required");
        WearProbe probe = new WearProbe(context);
        SharedPreferences p = probe.prefs;
        String marker = "qa_wear101_process", original = "qa_wear101_before";
        if ("wearSave101".equals(test)) {
            check(!p.contains(marker) && !p.contains(original), "Finish wearRead101 first");
            int prior = !p.contains(KEY) ? -1 : p.getBoolean(KEY, false) ? 1 : 0;
            check(p.edit().putString(marker, PROCESS).putInt(original, prior).commit(), "Save Wear marker");
            probe.wear(true);
            return "PASS Wear enabled in isolated profile. Run wearRead101 after restart.";
        }
        check("wearRead101".equals(test) && p.contains(marker) && p.contains(original), "Missing wearSave101");
        check(!PROCESS.equals(p.getString(marker, "")), "Restart the application process first");
        int prior = p.getInt(original, -1);
        try {
            check(p.getBoolean(KEY, false) && probe.read().getInt(KEY) == 1, "Wear lost across restart");
            try { probe.swipe(); } finally { probe.clean(); }
        } finally {
            var edit = p.edit().remove(marker).remove(original);
            if (prior < 0) edit.remove(KEY);
            else edit.putBoolean(KEY, prior != 0);
            check(edit.commit() && p.contains(KEY) == (prior >= 0)
                    && p.getBoolean(KEY, false) == (prior == 1), "Wear setting restore failed");
        }
        return "PASS Wear process persistence, upcoming hide/skip, ringing swipe with Wear, original settings restored";
    }

    public static String run(Context context) throws Exception {
        check(APP.equals(context.getPackageName()) && Looper.myLooper() != Looper.getMainLooper(), "Wrong target/thread");
        WearProbe probe = new WearProbe(context);
        check(probe.manager.areNotificationsEnabled(), "Notifications disabled");
        try (Cursor rows = context.getContentResolver().query(ROWS, new String[]{"_id"},
                "_id>0 AND state_id>0", null, null)) {
            check(rows != null && !rows.moveToFirst(), "Active alarms exist, skipped to protect them");
        }
        try { probe.exercise(); } finally { probe.clean(); }
        return "PASS phone-side Wear notification, flags, silent channel, stop, snooze, stale actions, two alarms, swipe independence, options restored";
    }
}
