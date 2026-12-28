package com.omrade.alarmin.qa;

import android.content.Context;
import android.net.Uri;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.TreeMap;
import java.util.UUID;

/** Compare in place. Only the digest and first install time cross the APK update. */
final class UpgradeProbe {
    private static final String APP = "com.omrade.alarmin";
    private static final String PREFIX = "content://" + APP + ".DatabaseProvider/";
    private static final String STORE = "qa_alpha_3_update";
    private static final Uri ALARMS = Uri.parse(PREFIX + "alarms");

    private static void require(boolean ok, String why) { if (!ok) throw new AssertionError(why); }

    private static String snapshot(Context app) throws Exception {
        return snapshot(app,false);
    }

    private static int boot(Context app) {
        return android.provider.Settings.Global.getInt(app.getContentResolver(),
                android.provider.Settings.Global.BOOT_COUNT, -1);
    }

    private static String snapshot(Context app, boolean includeNonce) throws Exception {
        return snapshot(app, includeNonce, -1);
    }

    private static String snapshot(Context app, boolean includeNonce, int initialBoot) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        for (String path : new String[]{"settings","alarms","tasks","custom/events"}) {
            try (var rows = app.getContentResolver().query(Uri.parse(PREFIX + path), null, null, null, "_id")) {
                require(rows != null, path);
                while (rows.moveToNext()) {
                    for (int i = 0; i < rows.getColumnCount(); i++) {
                        // Schema 36 appends four task columns. Compare migrated defaults to absence
                        // on alpha.3, retaining non-default values when checking later restores.
                        if (path.equals("tasks") && rows.getType(i)==android.database.Cursor.FIELD_TYPE_INTEGER
                                && rows.getLong(i)==0 && java.util.Arrays.asList(
                                "parent_id","due_day","trashed_at","trashed_by").contains(rows.getColumnName(i))) continue;
                        digest.update((byte)rows.getType(i));
                        if (!rows.isNull(i)) digest.update(rows.getString(i).getBytes(StandardCharsets.UTF_8));
                        digest.update((byte)0);
                    }
                }
            }
        }
        var ui = app.createDeviceProtectedStorageContext().getSharedPreferences("appearance", 0);
        var options = (android.content.SharedPreferences)Class.forName(APP + ".database.DatabaseSnapshots", true,
                app.getClassLoader()).getMethod("notificationPreferences", Context.class).invoke(null, app);
        for (var prefs : new android.content.SharedPreferences[]{ui, options,
                app.getSharedPreferences("clock_widgets",0),app.getSharedPreferences("widget_backgrounds",0)}) {
            var values = new TreeMap<String,Object>(prefs.getAll());
            // showUpcoming issues a fresh one-use dismissal key on every publication.
            if (prefs==options && !includeNonce) values.remove("upcoming_key");
            // PlatformAlarm.upcomingMatch embeds BOOT_COUNT in the live notification identity.
            // Recreate just this prefix in the local copy. Keep the whole tail in the comparison.
            if (prefs==options && initialBoot >= 0 && values.get("upcoming_match") instanceof String match) {
                int current = boot(app);
                require(current > initialBoot && match.startsWith(current + ":"), "Unexpected boot prefix");
                values.put("upcoming_match", initialBoot + match.substring(match.indexOf(':')));
            }
            digest.update(values.toString().getBytes(StandardCharsets.UTF_8));
        }
        return android.util.Base64.encodeToString(digest.digest(), android.util.Base64.NO_WRAP);
    }

    // Read the same effective values as the router and both navigation bars.
    // Never edit the owner's settings, even if a setup case is selected by mistake.
    static String defaults(Context app, String test) throws Exception {
        var info = app.getPackageManager().getPackageInfo(APP, 0);
        var ui = Class.forName(APP + ".UiSettings", true, app.getClassLoader());
        var prefs = app.createDeviceProtectedStorageContext().getSharedPreferences("appearance", 0);
        if (test.equals("defaultsDisable")) {
            require(!android.os.Process.myUserHandle().equals(android.os.UserHandle.getUserHandleForUid(0)),
                    "Requires a separate test user");
            ui.getMethod("setTasks", Context.class, boolean.class).invoke(null, app, false);
            ui.getMethod("setEvents", Context.class, boolean.class).invoke(null, app, false);
            // Instrumentation.finish can terminate this process before queued apply() writes finish.
            require(prefs.edit().commit(), "Wait for section preferences to reach disk");
        }
        boolean modern = (boolean)ui.getMethod("expressive", Context.class).invoke(null, app);
        boolean tasks = (boolean)ui.getMethod("tasks", Context.class).invoke(null, app);
        boolean events = (boolean)ui.getMethod("events", Context.class).invoke(null, app);
        var nav = Class.forName(APP + ".NavSection", true, app.getClassLoader());
        var visible = (java.util.List<?>)nav.getMethod("visibleOrder", Context.class).invoke(null, app);
        if (test.equals("defaultsFresh")) {
            require(info.versionCode == 6 && "1.0.0".equals(info.versionName), "Stable expected");
            require(modern && tasks && events && "[ALARMS, TASKS, EVENTS]".equals(visible.toString()),
                    "Incorrect first launch");
            for (String key : new String[]{"expressive", "tasks", "events"})
                require(prefs.getBoolean(key, false), "Missing initial " + key);
        } else if (test.equals("defaultsDisable") || test.equals("defaultsDisabled")) {
            String prefix = modern ? "expressive_visible_" : "classic_visible_";
            require(!tasks && !events && !prefs.getBoolean(prefix + "tasks", true)
                    && !prefs.getBoolean(prefix + "events", true), "Visibility not preserved");
        }
        return "version=" + info.versionName + " installed=" + info.firstInstallTime
                + " modern=" + modern + " tasks=" + tasks + " events=" + events
                + " tabs=" + visible + " digest=" + snapshot(app);
    }

    static String counts(Context app) {
        StringBuilder s = new StringBuilder();
        for (String path : new String[]{"settings","alarms","tasks","custom/events"}) {
            try (var rows = app.getContentResolver().query(Uri.parse(PREFIX+path), new String[]{"_id"},
                    null, null, null)) {
                s.append(path).append("=").append(rows.getCount()).append(" ");
            }
        }
        try (var active = app.getContentResolver().query(ALARMS, new String[]{"_id"},
                "_id>0 AND state_id>0", null,null)) {
            s.append("active=").append(active.getCount());
        }
        var ui = app.createDeviceProtectedStorageContext().getSharedPreferences("appearance", 0);
        for (String key : new String[]{"expressive","tasks","events","nearest","settings_advanced","add_icon_only","wheel_time"})
            s.append(" ").append(key).append("=").append(ui.getBoolean(key,false));
        return s.toString();
    }

    // Exercise the product's separate working-database support. Never replace or truncate a database.
    // Requires a new instrumentation process for each transition and a clear test window.
    static String session(Context app, String test, String priorReboots) throws Exception {
        var config = app.getSharedPreferences("database", 0);
        var ui = app.createDeviceProtectedStorageContext().getSharedPreferences("appearance", 0);
        String session = STORE + "_work";
        var saved = app.getSharedPreferences(session, 0);
        String[] keys = {"tasks","events","nearest","settings_advanced","add_icon_only","wheel_time","section_labels","show_timer","show_stopwatch","show_world","subtasks","task_swipes","classic_section_labels","stopwatch_digits","stopwatch_history_button","stopwatch_volume_keys"};
        var flags = new java.util.ArrayList<>(java.util.Arrays.asList(keys));
        var navigation = new java.util.ArrayList<String>();
        for (String shell : new String[]{"classic_", "expressive_"}) {
            for (String id : new String[]{"alarms","tasks","events","stopwatch","timer","world"})
                flags.add(shell + "visible_" + id);
            navigation.add(shell + "order");
            navigation.add(shell + "selected");
        }
        keys = flags.toArray(new String[0]);
        String[] styles = {"classic_dial_style","classic_wheel_style","expressive_dial_style","expressive_wheel_style","task_swipe_left","task_swipe_right","classic_tab","expressive_tab",
                "classic_timer_style","classic_stopwatch_style","expressive_timer_style","expressive_stopwatch_style","drum_theme","dial_theme",
                "stopwatch_key_start","stopwatch_key_lap","stopwatch_key_pause","stopwatch_key_resume","stopwatch_key_reset"};
        String path = saved.getString("path", "");
        if (test.equals("isolate")) {
            require(path.isEmpty() && !config.getBoolean("custom_enabled",false), "Existing work area");
            boolean initialModern = ui.getBoolean("expressive",false);
            checkWindow(app,ALARMS,"next_millis","_id>0 AND state_id>0");
            checkWindow(app,Uri.parse(PREFIX+"tasks"),"notify_next_millis",
                    "_id>0 AND state_id>0 AND notify_flag=1 AND notify_next_millis>0");
            for (var row : app.getSystemService(android.app.NotificationManager.class).getActiveNotifications()) {
                require(row.getId()==10 && "alarmin_alarm_status".equals(row.getNotification().getChannelId()),
                        "User notifications already visible");
            }
            var directory = java.nio.file.Files.createTempDirectory(app.getFilesDir().toPath(),"alarmin-qa3-");
            path = directory.toString();
            java.nio.file.Files.createFile(directory.resolve("alarmin.db"));
            var store = saved.edit().putString("path", path).putBoolean("initialModern",initialModern)
                    .putInt("initialBoot",boot(app)).putString("digest", snapshot(app));
            for (String key : keys) if (ui.contains(key)) store.putBoolean(key,ui.getBoolean(key,false));
            for (String key : navigation) if (ui.contains(key)) store.putString(key, ui.getString(key,null));
            for (String key : styles) if (ui.contains(key)) store.putInt(key,ui.getInt(key,0));
            if (config.contains("custom_enabled")) store.putBoolean("custom_enabled",false);
            if (config.contains("custom_folder")) store.putString("custom_folder",config.getString("custom_folder", ""));
            require(store.commit(), "Cannot save state");
            var edit = ui.edit();
            for (String key : keys) edit.remove(key);
            for (String key : styles) edit.remove(key);
            for (String key : navigation) edit.remove(key);
            require(edit.commit() && config.edit().putString("custom_folder",path).putBoolean("custom_enabled",true)
                    .commit(), "Select QA work area");
            return "PASS prepared independent working database for next process";
        }
        var dir = new java.io.File(path);
        require(!path.isEmpty() && dir.getParentFile().getCanonicalFile().equals(app.getFilesDir().getCanonicalFile())
                && dir.getName().matches("alarmin-qa3-[A-Za-z0-9-]+"), "QA path");
        if (test.equals("verifyRestore")) {
            require(!config.getBoolean("custom_enabled",false), "Original database required");
            restoreRegistration(app);
            String expected = saved.getString("digest","");
            boolean bootPrefix = !snapshot(app).equals(expected);
            if (bootPrefix) {
                int original = saved.getInt("initialBoot",-1);
                // Old QA sessions did not persist BOOT_COUNT. Only accept an explicitly
                // observed number of reboots for these sessions, never change the baseline.
                if (!saved.contains("initialBoot") && priorReboots != null)
                    original = boot(app) - Integer.parseInt(priorReboots);
                require(original >= 0 && original < boot(app) && snapshot(app,false,original).equals(expected),
                        "Original database/settings mismatch");
            }
            var db = new java.io.File(dir, "alarmin.db");
            require(android.database.sqlite.SQLiteDatabase.deleteDatabase(db) && dir.delete(),"Remove QA database");
            app.deleteSharedPreferences("alarm_notifications_" + UUID.nameUUIDFromBytes(path.getBytes(StandardCharsets.UTF_8)));
            require(app.deleteSharedPreferences(session),"Remove QA marker");
            return "PASS registration verified, original records and preferences unchanged, QA work area removed"
                    + ", boot prefix adjusted for comparison=" + bootPrefix;
        }
        require(config.getBoolean("custom_enabled",false) && path.equals(config.getString("custom_folder","")), "Wrong DB");
        if (test.equals("saveModes") || test.equals("resetModes")) {
            boolean on = test.equals("saveModes");
            require(ui.edit().putInt(styles[0],on?2:0).putInt(styles[1],on?1:0)
                    .putInt(styles[2],on?1:0).putInt(styles[3],0)
                    .putBoolean("settings_advanced", on).putBoolean("add_icon_only",on).putBoolean("wheel_time",on).commit(),"Save modes");
            var options = (android.content.SharedPreferences)Class.forName(APP + ".database.DatabaseSnapshots", true,
                    app.getClassLoader()).getMethod("notificationPreferences", Context.class).invoke(null, app);
            require(options.edit().putBoolean("alarm_time_message",on).putInt("alarm_notice_lead",0)
                    .putInt("alarm_notice_after",-1).putBoolean("alarm_auto_new",on).putBoolean("alarm_auto_edit",on).commit(),"Save activation");
            return "PASS test settings set " + on;
        }
        if (test.equals("checkModes")) {
            require(ui.getBoolean("settings_advanced",false) && ui.getBoolean("add_icon_only",false)
                    && ui.getBoolean("wheel_time",false), "Modes lost");
            require(ui.getInt(styles[0],-1)==2 && ui.getInt(styles[1],-1)==1 &&
                    ui.getInt(styles[2],-1)==1 && ui.getInt(styles[3],-1)==0, "Styles lost");
            return "PASS advanced + both style pairs + wheel + compact FAB persisted, shell=" + (ui.getBoolean("expressive",false)?"Expressive":"Classic");
        }
        require(test.equals("restore") && ui.getBoolean("expressive",false)==saved.getBoolean("initialModern",true),
                "Return to the initial shell before restoring");
        for (String table : new String[]{"alarms","tasks","custom/events"}) {
            try (var rows = app.getContentResolver().query(Uri.parse(PREFIX+table), new String[]{"_id"},
                    "_id>0", null,null)) { require(rows != null && !rows.moveToFirst(), "Unexpected rows " + table); }
        }
        var edit = ui.edit();
        for (String key : keys) {
            if (saved.contains(key)) edit.putBoolean(key,saved.getBoolean(key,false));
            else edit.remove(key);
        }
        for (String key : navigation) edit.putString(key, saved.getString(key,null));
        for (String key : styles) {
            if (saved.contains(key)) edit.putInt(key,saved.getInt(key,0));
            else edit.remove(key);
        }
        var restore = config.edit().remove("custom_enabled").remove("custom_folder");
        if (saved.contains("custom_enabled")) restore.putBoolean("custom_enabled",false);
        if (saved.contains("custom_folder")) restore.putString("custom_folder",saved.getString("custom_folder",""));
        require(edit.commit() && restore.commit(),"Restore original working database");
        return "PASS selected original working database for next process";
    }

    // If an older probe captured the per-publication identifier, retain its result separately.
    // Reproduce the change on the same APK before running an independent install comparison.
    static String comparePublication(Context app) throws Exception {
        var info = app.getPackageManager().getPackageInfo(APP, 0);
        var state=app.getSharedPreferences(STORE,0);
        require(info.versionName.equals("1.0.0-alpha.5") &&
                info.firstInstallTime==state.getLong("installed",0),"Install identity");
        String raw=snapshot(app,true), stable=snapshot(app);
        boolean hasKey=!raw.equals(stable);
        boolean originalMatched=raw.equals(state.getString("before",""));
        require(!app.getSharedPreferences("database",0).getBoolean("custom_enabled",false),"Original DB");
        restoreRegistration(app);
        boolean changed=!raw.equals(snapshot(app,true));
        require(stable.equals(snapshot(app)),"Stable data changed during refresh");
        require(state.edit().putString("repeat", stable).commit(),"Repeat marker");
        return "install identity preserved, previous raw digest matched="+originalMatched
                +", has notification nonce="+hasKey+", raw changed on refresh="+changed
                +", identical rows and preferences excluding nonce before/after refresh";
    }

    static String run(Context app, boolean before) throws Exception {
        var info = app.getPackageManager().getPackageInfo(APP, 0);
        require(info.versionName.equals("1.0.0-alpha.5") || (before && info.versionName.equals("1.0.0-alpha.4"))
                || (before && info.versionName.equals("1.0.0") && info.versionCode == 6)
                || (info.versionName.equals("1.0.1") && info.versionCode == 7), "Version");
        var state=app.getSharedPreferences(STORE,0);
        if (before) {
            require(state.getAll().isEmpty(), "Snapshot already present");
            require(state.edit().putString("version",info.versionName).putLong("installed",info.firstInstallTime)
                    .putString("before",snapshot(app)).commit(),"Snapshot");
            return "PASS " + info.versionName + " digest without inserting data";
        }
        require(state.getLong("installed",0)==info.firstInstallTime, "Install identity");
        boolean repeat=state.contains("repeat");
        require(snapshot(app).equals(state.getString(repeat?"repeat":"before","")), "Data mismatch");
        String previous = state.getString("version","alpha.2");
        require(app.deleteSharedPreferences(STORE), "Snapshot cleanup");
        return "PASS " + (repeat?info.versionName + " repeat install":"in-place " + previous + " -> " + info.versionName) + ", install time, prefs, settings, alarms, tasks, events";
    }

    private static void checkWindow(Context app, Uri uri, String field, String where) {
        try (var c=app.getContentResolver().query(uri,new String[]{field},where,null,null)) {
            require(c!=null,"Missing deadline check");
            while(c.moveToNext()) require(c.getLong(0)>System.currentTimeMillis()+8*3600000L,
                    "Refuse to select a temporary database near a user deadline");
        }
    }

    private static void restoreRegistration(Context app) throws Exception {
        Class.forName(APP+".alarms.AlarmReceiver",true,app.getClassLoader())
                .getMethod("updateAll",Context.class,String.class).invoke(null,app,"Return to original database");
        Class.forName(APP+".tasks.TaskReceiver",true,app.getClassLoader())
                .getMethod("updateAll",Context.class).invoke(null,app);
        try (var c=app.getContentResolver().query(ALARMS,new String[]{"next_millis"},
                "_id>0 AND state_id>0",null,"next_millis")) {
            require(c!=null,"Pending rows missing");
            if (c.moveToFirst()) {
                var clock=app.getSystemService(android.app.AlarmManager.class).getNextAlarmClock();
                require(clock!=null && clock.getTriggerTime()==c.getLong(0)
                        && clock.getShowIntent()!=null && APP.equals(clock.getShowIntent().getCreatorPackage()),
                        "Confirm original registration in AlarmManager");
            }
        }
    }
}
