package com.omrade.alarmin.database;

import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import java.io.File;
import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/**
 * Invoke from a separate Instrumentation on a physical test phone. The test only
 * opens uniquely named files in cache. It never activates a copy or queries user data.
 */
public final class DatabaseProbe {
    private static final String APP = "com.omrade.alarmin";
    private static final String STAMP = "2026-12-27T07:01:02.321000000+00:00";
    private final Sandbox context;
    private final Class<?> snapshots;

    private static final class Sandbox extends ContextWrapper {
        private final String prefix = "qa_" + UUID.randomUUID() + "_";
        private final Set<String> names = new HashSet<>();

        Sandbox(Context base) { super(base); }

        @Override public SharedPreferences getSharedPreferences(String name, int mode) {
            String own = prefix + UUID.nameUUIDFromBytes(name.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            names.add(own);
            return super.getSharedPreferences(own, MODE_PRIVATE);
        }
        @Override public Context createDeviceProtectedStorageContext() { return this; }
        @Override public Context getApplicationContext() { return this; }

        void dispose() {
            for (String name : names) getBaseContext().deleteSharedPreferences(name);
        }
    }

    private DatabaseProbe(Context target) throws Exception {
        check(APP.equals(target.getPackageName()), "Target package");
        context = new Sandbox(target);
        snapshots = load("database.DatabaseSnapshots");
    }

    public static String run(Context target) throws Exception {
        DatabaseProbe probe = new DatabaseProbe(target);
        try {
            probe.exercise(33, false);
            probe.exercise(34, false);
            probe.exercise(34, true);
            probe.exercise(35, true);
            probe.exercise(36, true);
            return "DB PASS 33/34/34+extensions/35/36 -> 37 -> 37, migration, stopwatch history, task tree, settings, integrity, rejection";
        } finally {
            probe.context.dispose();
        }
    }

    private Class<?> load(String name) throws Exception {
        return Class.forName(APP + "." + name, true, context.getClassLoader());
    }

    private static void check(boolean ok, String field) {
        if (!ok) throw new AssertionError(field);
    }

    private Object call(String name, Class<?>[] types, Object... args) throws Exception {
        Method method = snapshots.getDeclaredMethod(name, types);
        method.setAccessible(true);
        try {
            return method.invoke(null, args);
        } catch (InvocationTargetException wrapped) {
            if (wrapped.getCause() instanceof Exception) throw (Exception) wrapped.getCause();
            throw wrapped;
        }
    }

    private void verify(Path file) throws Exception {
        call("verifySnapshot", new Class<?>[]{File.class}, file.toFile());
    }

    private void copy(Path source, Path target, boolean export) throws Exception {
        verify(source);
        try (SQLiteDatabase input = SQLiteDatabase.openDatabase(source.toString(), null, SQLiteDatabase.OPEN_READONLY)) {
            call("writeDatabase", new Class<?>[]{Context.class, SQLiteDatabase.class, Path.class, boolean.class},
                    context, input, target, export);
        }
        verify(target);
    }

    private void seed(Path file, int version, boolean extras) throws Exception {
        try (SQLiteDatabase db = SQLiteDatabase.openOrCreateDatabase(file.toFile(), null)) {
            Object[] tables = (Object[])load("tables.Tables").getField("TABLE_INFO_LIST").get(null);
            for (Object table : tables)
                table.getClass().getMethod("createTable", SQLiteDatabase.class).invoke(table, db);
            if (version >= 34) {
                load("events.EventStore").getMethod("createSchema", SQLiteDatabase.class).invoke(null, db);
                db.execSQL("INSERT INTO events(_id,event_key,title,month,day,year,yearly,reminder,calendar_id,calendar_event_id,calendar_dirty)"
                        + " VALUES(1,'897f3b61-7fb7-4266-8ded-168a08469f4b','QA',2,29,0,1,1,2,7,1)");
            }
            db.execSQL("INSERT INTO alarms (_id,name,vibrate_pattern_text) VALUES(0,'template','0 123 12 321')");
            db.execSQL("INSERT INTO alarms (_id,name,state_id,next_millis,repeat_id,insert_datetime)"
                    + " VALUES(1,'snooze',2,1900000000123,25,?)", new Object[]{STAMP});
            db.execSQL("INSERT INTO alarms (_id) VALUES(90)");
            db.execSQL("DELETE FROM alarms WHERE _id=90");
            db.execSQL("INSERT INTO tasks(_id,name,notify_sound_flag,notify_vibrate_flag) "
                    + "VALUES(3,'QA','notify_sound_flag','notify_vibrate_flag')");
            if (extras) {
                db.execSQL("ALTER TABLE alarms ADD COLUMN vibration_strength_percent INTEGER DEFAULT 72");
                db.execSQL("ALTER TABLE alarms ADD COLUMN vibration_ramp_seconds INTEGER DEFAULT 21");
                db.execSQL("ALTER TABLE settings ADD COLUMN expressive_notification_flags INTEGER DEFAULT 23");
                db.execSQL("ALTER TABLE settings ADD COLUMN alarm_notice_lead INTEGER DEFAULT 125");
                db.execSQL("ALTER TABLE settings ADD COLUMN alarm_auto_edit INTEGER DEFAULT 1");
                db.execSQL("INSERT INTO settings(_id,alarm_shake_to_stop) VALUES(1,'alarm_shake_to_stop')");
            }
            if (version >= 36) {
                call("addTaskColumns", new Class<?>[]{SQLiteDatabase.class}, db);
                db.execSQL("INSERT INTO tasks(_id,parent_id,due_day,trashed_at,trashed_by) "
                        + "VALUES (9,3,20002,1800000000010,9)");
            }
            db.setVersion(version);
        }
    }

    private static void row(SQLiteDatabase db, String sql, String expected) {
        try (Cursor row = db.rawQuery(sql, null)) {
            check(row.moveToFirst() && expected.equals(row.getString(0)) && !row.moveToNext(), sql);
        }
    }

    private static void inspect(Path file, int version, boolean extras) {
        try (SQLiteDatabase db = SQLiteDatabase.openDatabase(file.toString(), null, SQLiteDatabase.OPEN_READONLY)) {
            check(db.getVersion() == 37, "Version");
            row(db, "PRAGMA integrity_check", "ok");
            row(db, "SELECT count(*) FROM alarms", "2");
            row(db, "SELECT seq FROM sqlite_sequence WHERE name='alarms'", "90");
            row(db, "SELECT vibrate_pattern_text FROM alarms WHERE _id=0", "0 123 12 321");
            row(db, "SELECT insert_datetime FROM alarms WHERE _id=1 AND state_id=2 AND next_millis=1900000000123 AND repeat_id=25", STAMP);
            row(db, "SELECT vibration_strength_percent || '/' || vibration_ramp_seconds FROM alarms WHERE _id=1", extras ? "72/21" : "0/0");
            row(db, "SELECT name FROM tasks WHERE _id=3 AND notify_sound_flag=1 AND notify_vibrate_flag=1", "QA");
            row(db, "SELECT name FROM tasks WHERE _id=3 AND parent_id=0 AND due_day=0 AND trashed_at=0 AND trashed_by=0", "QA");
            row(db, "SELECT count(*) FROM events", version == 33 ? "0" : "1");
            if (version >= 34)
                row(db, "SELECT title FROM events WHERE year=0 AND month=2 AND day=29 AND reminder=1 "
                        + "AND calendar_id=2 AND calendar_event_id=7 AND calendar_dirty=1", "QA");
            if (extras) row(db, "SELECT alarm_shake_to_stop FROM settings WHERE _id=1", "1");
        }
    }

    private SharedPreferences staged(Path file) throws Exception {
        call("importNotificationOptions", new Class<?>[]{Context.class, Path.class}, context, file);
        return (SharedPreferences)call("notificationPreferences", new Class<?>[]{Context.class, String.class},
                context, file.getParent().toString());
    }

    private void checkUpgrade(Path input, Path upgraded) throws Exception {
        Files.copy(input, upgraded);
        var constructor = load("database.DatabaseManager$DatabaseHelper")
                .getDeclaredConstructor(Context.class, String.class);
        constructor.setAccessible(true);
        // Invoke the production migration directly, without onOpen changing the live app's SettingsValues.
        try (SQLiteOpenHelper helper = (SQLiteOpenHelper)constructor.newInstance(context, upgraded.toString());
             SQLiteDatabase db = SQLiteDatabase.openOrCreateDatabase(upgraded.toFile(), null)) {
            int inputVersion = db.getVersion();
            db.beginTransaction();
            try {
                helper.onUpgrade(db, db.getVersion(), 37);
                db.setVersion(37);
                db.setTransactionSuccessful();
            } finally {
                db.endTransaction();
            }
            row(db, "PRAGMA integrity_check", "ok");
            row(db, "SELECT name FROM tasks WHERE _id=3 AND parent_id=0 AND due_day=0 AND trashed_at=0 AND trashed_by=0", "QA");
            row(db, "SELECT name FROM alarms WHERE _id=1 AND state_id=2 AND next_millis=1900000000123", "snooze");
            row(db, "SELECT count(*) FROM stopwatch_history", "0");
            row(db, "SELECT count(*) FROM tasks WHERE _id=9 AND parent_id=3 AND due_day=20002 AND trashed_by=9",
                    inputVersion == 36 ? "1" : "0");
        }
        verify(upgraded);
    }

    private void exercise(int version, boolean extras) throws Exception {
        Path folder = Files.createTempDirectory(context.getCacheDir().toPath(), "alarmin-qa-");
        Path input = folder.resolve("source.db");
        Path work = folder.resolve("work.db");
        Path upgraded = folder.resolve("upgraded.db");
        Path backup = folder.resolve("export.db");
        Path restored = folder.resolve("restored.db");
        try {
            seed(input, version, extras);
            byte[] pristine = Files.readAllBytes(input);
            checkUpgrade(input, upgraded);
            copy(input, work, false);
            inspect(work, version, extras);
            SharedPreferences incoming = staged(input);
            if (extras) {
                check(incoming.getInt("interface_density", 0) == 2, "Legacy density");
                check(incoming.getInt("alarm_notice_lead", 0) == 125, "Legacy interval");
                check(incoming.getBoolean("alarm_auto_edit", false), "Legacy activation");
            }
            check(Arrays.equals(pristine, Files.readAllBytes(input)), "Original database changed");
            SharedPreferences prefs = (SharedPreferences)call("notificationPreferences",
                    new Class<?>[]{Context.class}, context);
            prefs.edit().putBoolean("alarm_auto_new", true).putBoolean("alarm_auto_edit", false)
                    .putBoolean("alarm_skip_upcoming", true).putBoolean("alarm_wake_screen", false)
                    .putInt("interface_density", 1).putInt("alarm_notice_after", 72).apply();
            context.getSharedPreferences("appearance", 0).edit().putBoolean("expressive", true)
                    .putBoolean("tasks", true).putBoolean("events", false).putBoolean("nearest", true).apply();
            context.getSharedPreferences("alarmin_expressive", 0).edit().putString("appearance_mode", "dark")
                    .putBoolean("wallpaper_colors", false).apply();
            try (SQLiteDatabase db = SQLiteDatabase.openOrCreateDatabase(work.toFile(), null)) {
                row(db, "SELECT count(*) FROM stopwatch_history", "0");
                db.execSQL("INSERT INTO stopwatch_history(_id,run_id,title,saved_at,snapshot) "
                        + "VALUES(3,'e5827e93-4216-4305-8642-793e73e78200','QA laps',1800000000123,'1:6789:-1:-1:123:4567')");
                db.execSQL("INSERT INTO tasks(_id,parent_id,due_day,trashed_at,trashed_by) "
                        + "VALUES (4,3,20000,0,0),(5,3,20001,1800000000000,5),"
                        + "(6,0,0,1800000000001,6),(7,6,0,1800000000001,6)");
            }
            copy(work, backup, true);
            copy(backup, restored, false);
            inspect(restored, version, extras);
            try (SQLiteDatabase db = SQLiteDatabase.openOrCreateDatabase(restored.toFile(), null)) {
                row(db, "SELECT count(*) FROM tasks WHERE parent_id=3 AND due_day=20000 AND trashed_at=0", "1");
                row(db, "SELECT count(*) FROM tasks WHERE parent_id=3 AND due_day=20001 AND trashed_by=5", "1");
                row(db, "SELECT count(*) FROM tasks WHERE trashed_at=1800000000001 AND trashed_by=6", "2");
                row(db, "SELECT snapshot FROM stopwatch_history WHERE _id=3 AND title='QA laps' "
                        + "AND saved_at=1800000000123 AND run_id='e5827e93-4216-4305-8642-793e73e78200'",
                        "1:6789:-1:-1:123:4567");
                db.execSQL("UPDATE stopwatch_history SET snapshot='1:6789:-1:-1:500:400'");
            }
            try {
                verify(restored);
                throw new AssertionError("A decreasing lap boundary was accepted");
            } catch (IOException expected) { /* Rejected before activation. */ }
            try (SQLiteDatabase db = SQLiteDatabase.openOrCreateDatabase(restored.toFile(), null)) {
                db.execSQL("UPDATE stopwatch_history SET snapshot='1:6789:-1:-1:123:4567'");
                db.execSQL("UPDATE tasks SET parent_id=4 WHERE _id=5");
            }
            try {
                verify(restored);
                throw new AssertionError("A nested subtask was accepted");
            } catch (IOException expected) { /* Rejected before activation. */ }
            SharedPreferences result = staged(backup);
            check(result.getBoolean("alarm_auto_new", false) && !result.getBoolean("alarm_auto_edit", true), "Auto activation");
            check(result.getBoolean("alarm_skip_upcoming", false) && !result.getBoolean("alarm_wake_screen", true), "Skip and wake");
            check(result.getInt("interface_density", 0) == 1 && result.getInt("alarm_notice_after", 0) == 72, "Intervals");
            check(result.getBoolean("alarmin_expressive", false) && result.getBoolean("alarmin_tasks", false)
                    && !result.getBoolean("alarmin_events", true) && result.getBoolean("alarmin_nearest", false), "Shell settings");
            check("dark".equals(result.getString("appearance_mode", "")) && !result.getBoolean("wallpaper_colors", true), "Colors");
            try (SQLiteDatabase db = SQLiteDatabase.openOrCreateDatabase(backup.toFile(), null)) {
                db.execSQL("UPDATE settings SET expressive_notification_flags=24");
            }
            try {
                staged(backup);
                throw new AssertionError("Invalid density was accepted");
            } catch (IOException expected) { /* Rejected before activation. */ }
            try (SQLiteDatabase db = SQLiteDatabase.openOrCreateDatabase(backup.toFile(), null)) {
                db.execSQL("CREATE VIEW stale_view AS SELECT _id FROM alarms");
            }
            try {
                verify(backup);
                throw new AssertionError("Unexpected view was accepted");
            } catch (IOException expected) { /* Rejected before activation. */ }
        } finally {
            for (Path testFile : new Path[]{input, work, backup, restored, upgraded})
                SQLiteDatabase.deleteDatabase(testFile.toFile());
            Files.deleteIfExists(folder);
        }
    }
}
