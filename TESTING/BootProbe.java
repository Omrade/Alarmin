package com.omrade.alarmin.qa;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.ContentUris;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.os.SystemClock;
import android.os.UserManager;
import android.provider.Settings;
import android.util.Log;

import java.util.Calendar;
import java.util.UUID;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

/** Local instrumentation only. Neither reboots nor kills anything. Run after unlocking the phone. */
public final class BootProbe {
    private static final String APP = "com.omrade.alarmin";
    private static final Uri ROWS = Uri.parse("content://" + APP + ".DatabaseProvider/alarms");
    private static final String FILE = "qa_alarmin_boot_v1";
    private static final String PREFIX = "AlarminBootQA-";
    private static final String MATCH = "_id=? AND name=? AND next_millis=? AND repeat_id=0"
            + " AND sound_flag=0 AND voice_flag=0 AND vibrate_flag=0 AND autostop_seconds IN (3,12)";
    private final Context app, device;
    private final AlarmManager manager;
    private final SharedPreferences saved;

    private BootProbe(Context app) {
        require(APP.equals(app.getPackageName()), "Expected Alarmin target context");
        require(Looper.myLooper() != Looper.getMainLooper(), "Call on instrumentation worker");
        require(app.getSystemService(UserManager.class).isUserUnlocked(), "Unlock target before probing");
        this.app = app;
        device = app.createDeviceProtectedStorageContext();
        manager = app.getSystemService(AlarmManager.class);
        saved = device.getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    private static void require(boolean valid, String message) {
        if (!valid) throw new AssertionError(message);
    }

    private String generation() {
        return app.getSharedPreferences("alarm_registration", Context.MODE_PRIVATE).getString("generation", "");
    }

    private int bootCount() {
        try {
            return Settings.Global.getInt(app.getContentResolver(), Settings.Global.BOOT_COUNT, -1);
        } catch (SecurityException unavailable) {
            return -1;
        }
    }

    private boolean mode() {
        boolean modern = device.getSharedPreferences("appearance", Context.MODE_PRIVATE)
                .getBoolean("expressive", false);
        Intent launcher = new Intent(Intent.ACTION_MAIN).setPackage(APP).addCategory(Intent.CATEGORY_LAUNCHER);
        var matches = app.getPackageManager().queryIntentActivities(launcher, 0);
        String expected = APP + (modern ? ".ExpressiveLauncher" : ".ClassicLauncher");
        require(matches.size() == 1 && expected.equals(matches.get(0).activityInfo.name),
                "Launcher and saved mode differ");
        return modern;
    }

    private void refresh() throws Exception {
        FutureTask<Void> task = new FutureTask<>(() -> {
            Class.forName(APP + ".alarms.AlarmReceiver", true, app.getClassLoader())
                    .getMethod("updateAll", Context.class, String.class).invoke(null, app, "BootProbe");
            return null;
        });
        new Handler(Looper.getMainLooper()).post(task);
        task.get(10, TimeUnit.SECONDS);
    }

    private boolean registered(long due) {
        AlarmManager.AlarmClockInfo clock = manager.getNextAlarmClock();
        if (clock == null || clock.getTriggerTime() != due) return false;
        PendingIntent show = clock.getShowIntent();
        return show != null && APP.equals(show.getCreatorPackage())
                && show.getCreatorUid() == app.getApplicationInfo().uid;
    }

    private void expectRegistration(long due, boolean present) {
        long end = SystemClock.elapsedRealtime() + 5_000L;
        while (registered(due) != present && SystemClock.elapsedRealtime() < end) SystemClock.sleep(100);
        require(registered(due) == present, present
                ? "Expected Alarmin deadline is not the system next alarm"
                : "Synthetic Alarmin deadline still registered");
    }

    private String[] fixture() {
        String tag = saved.getString("tag", "");
        long due = saved.getLong("due", 0);
        require(tag.startsWith(PREFIX) && tag.equals(PREFIX + UUID.fromString(tag.substring(PREFIX.length())))
                && due > 0, "Invalid QA marker");
        require(generation().equals(saved.getString("generation", null)), "Original database required");
        long id = saved.getLong("id", 0);
        // Recover an interrupted prepare between the provider insert and the second commit.
        if (id == 0) {
            try (Cursor rows = app.getContentResolver().query(ROWS, new String[]{"_id"},
                    "_id>0 AND name=? AND next_millis=?", new String[]{tag, Long.toString(due)}, null)) {
                require(rows != null && rows.getCount() <= 1, "Ambiguous pending QA marker");
                if (rows.moveToFirst()) id = rows.getLong(0);
            }
        }
        return new String[]{Long.toString(id), tag, Long.toString(due)};
    }

    private void verifyRow(String[] keys) {
        try (Cursor row = app.getContentResolver().query(ROWS, new String[]{"state_id"}, MATCH, keys, null)) {
            require(row != null && row.getCount() == 1 && row.moveToFirst() && row.getInt(0) == 1,
                    "Expected one active silent QA row with the original id and deadline");
        }
    }

    private String prepare(boolean wake) throws Exception {
        require(saved.getAll().isEmpty(), "Existing probe found. Run cleanBoot first");
        try (Cursor rows = app.getContentResolver().query(ROWS, new String[]{"_id"},
                "_id>0 AND state_id>0", null, null)) {
            require(rows != null && !rows.moveToFirst(), "Active alarms exist, refusing to interfere");
        }
        long due = System.currentTimeMillis() + (wake ? 35_000L : 600_000L);
        AlarmManager.AlarmClockInfo previous = manager.getNextAlarmClock();
        require(previous == null || previous.getTriggerTime() > due,
                "An earlier system alarm prevents verification of a ten-minute fixture");
        boolean modern = mode();
        String tag = PREFIX + UUID.randomUUID();
        Calendar time = Calendar.getInstance();
        time.setTimeInMillis(due);
        ContentValues row = new ContentValues();
        row.put("name", tag);
        row.put("time_minutes", time.get(Calendar.HOUR_OF_DAY) * 60 + time.get(Calendar.MINUTE));
        row.put("next_millis", due);
        row.put("offset_millis_utc_to_local", time.getTimeZone().getOffset(due));
        row.put("state_id", 1);
        row.put("repeat_id", 0);
        row.put("snooze_minutes", 0);
        row.put("autostop_seconds", wake ? 12 : 3);
        row.put("sound_flag", 0);
        row.put("voice_flag", 0);
        row.put("vibrate_flag", 0);
        row.put("volume_percent", 0);

        require(saved.edit().putString("tag", tag).putLong("due", due).putBoolean("modern", modern)
                .putString("generation", generation()).putInt("boot", bootCount())
                .putLong("elapsed", SystemClock.elapsedRealtime()).putInt("pid", Process.myPid())
                .putLong("start", Process.getStartElapsedRealtime()).commit(), "Cannot save pending marker");
        try {
            long id = ContentUris.parseId(app.getContentResolver().insert(ROWS, row));
            require(id > 0 && saved.edit().putLong("id", id).commit(), "Cannot save QA row id");
            refresh();
            verifyRow(fixture());
            expectRegistration(due, true);
            return "prepared id=" + id + " due=" + due + " modern=" + modern + " registered=true";
        } catch (Exception | AssertionError failure) {
            try { clean(); } catch (Exception | AssertionError cleanup) { failure.addSuppressed(cleanup); }
            throw failure;
        }
    }

    private String check() {
        require(saved.getLong("id", 0) > 0, "No completed prepareBoot");
        long due = saved.getLong("due", 0);
        require(due > System.currentTimeMillis(), "Ten-minute deadline expired. Run cleanBoot");
        // Observe AlarmManager before opening the database. Never re-arm during this check.
        expectRegistration(due, true);
        boolean modern = mode();
        require(modern == saved.getBoolean("modern", !modern), "Interface changed");
        verifyRow(fixture());
        int before = saved.getInt("boot", -1), current = bootCount();
        String reboot = before >= 0 && current >= 0 ? Boolean.toString(current > before)
                : SystemClock.elapsedRealtime() < saved.getLong("elapsed", 0) ? "true" : "unknown";
        boolean restarted = Process.myPid() != saved.getInt("pid", -1)
                || Process.getStartElapsedRealtime() != saved.getLong("start", -1);
        return "verified id=" + saved.getLong("id", 0) + " due=" + due + " registered=true modern="
                + modern + " newProcess=" + restarted + " bootChanged=" + reboot;
    }

    private String clean() throws Exception {
        if (saved.getAll().isEmpty()) return "no pending QA marker";
        String[] keys = fixture();
        long due = Long.parseLong(keys[2]);
        int removed = 0;
        if (Long.parseLong(keys[0]) > 0) {
            removed = app.getContentResolver().delete(ROWS, MATCH, keys);
            try (Cursor rows = app.getContentResolver().query(ROWS, new String[]{"_id"},
                    "_id=? AND name=?", new String[]{keys[0], keys[1]}, null)) {
                require(rows != null && !rows.moveToFirst(), "QA row was edited, refusing a broader delete");
            }
            refresh();
            expectRegistration(due, false);
        }
        require(saved.edit().clear().commit(), "Cannot clear QA marker");
        device.deleteSharedPreferences(FILE);
        return "cleaned rows=" + removed + " QA registration absent";
    }

    public static String run(Context app, String action) throws Exception {
        BootProbe probe = new BootProbe(app);
        String details;
        switch (action) {
            case "prepareWake": details = probe.prepare(true); break;
            case "prepareBoot": details = probe.prepare(false); break;
            case "checkBoot": details = probe.check(); break;
            case "cleanBoot": details = probe.clean(); break;
            default: throw new IllegalArgumentException("Unknown boot probe action");
        }
        Log.i("AlarminProbe", details);
        return details;
    }
}
