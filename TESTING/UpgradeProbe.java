package com.omrade.alarmin.qa;

import android.content.ContentValues;
import android.content.Context;
import android.net.Uri;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.TreeMap;
import java.util.UUID;

/** Compare in place. Only digests and the synthetic record ID cross the APK update. */
final class UpgradeProbe {
    private static final String APP = "com.omrade.alarmin";
    private static final String PREFIX = "content://" + APP + ".DatabaseProvider/";
    private static final String STORE = "qa_alpha_2_update";
    private static final Uri ALARMS = Uri.parse(PREFIX + "alarms");

    private static void require(boolean ok, String why) { if (!ok) throw new AssertionError(why); }

    private static String snapshot(Context app) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        for (String path : new String[]{"settings","alarms","tasks","custom/events"}) {
            try (var rows = app.getContentResolver().query(Uri.parse(PREFIX + path), null, null, null, "_id")) {
                require(rows != null, path);
                while (rows.moveToNext()) {
                    for (int i = 0; i < rows.getColumnCount(); i++) {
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
        for (var prefs : new android.content.SharedPreferences[]{ui, options})
            digest.update(new TreeMap<>(prefs.getAll()).toString().getBytes(StandardCharsets.UTF_8));
        return android.util.Base64.encodeToString(digest.digest(), android.util.Base64.NO_WRAP);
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
        for (String key : new String[]{"expressive","tasks","events","nearest","settings_advanced","add_icon_only"})
            s.append(" ").append(key).append("=").append(ui.getBoolean(key,false));
        return s.toString();
    }

    // Exercise the product's separate working-database support. Never replace or truncate a database.
    // Requires a new instrumentation process for each transition and no pending user alarms.
    static String session(Context app, String test) throws Exception {
        var config = app.getSharedPreferences("database", 0);
        var ui = app.createDeviceProtectedStorageContext().getSharedPreferences("appearance", 0);
        String session = STORE + "_work";
        var saved = app.getSharedPreferences(session, 0);
        String[] keys = {"tasks","events","nearest","settings_advanced","add_icon_only"};
        String path = saved.getString("path", "");
        if (test.equals("isolate")) {
            require(path.isEmpty() && !config.getBoolean("custom_enabled",false), "Existing work area");
            require(ui.getBoolean("expressive",false), "Expected initial Expressive");
            try (var cursor = app.getContentResolver().query(ALARMS,new String[]{"_id"},
                    "_id>0 AND state_id>0",null,null)) {
                require(cursor != null && !cursor.moveToFirst(), "Active alarms");
            }
            var directory = java.nio.file.Files.createTempDirectory(app.getFilesDir().toPath(),"alarmin-qa2-");
            path = directory.toString();
            java.nio.file.Files.createFile(directory.resolve("alarmin.db"));
            var store = saved.edit().putString("path", path).putString("digest", snapshot(app));
            for (String key : keys) if (ui.contains(key)) store.putBoolean(key,ui.getBoolean(key,false));
            if (config.contains("custom_enabled")) store.putBoolean("custom_enabled",false);
            if (config.contains("custom_folder")) store.putString("custom_folder",config.getString("custom_folder", ""));
            require(store.commit(), "Cannot save state");
            var edit = ui.edit();
            for (String key : keys) edit.remove(key);
            require(edit.commit() && config.edit().putString("custom_folder",path).putBoolean("custom_enabled",true)
                    .commit(), "Select QA work area");
            return "PASS prepared independent working database for next process";
        }
        var dir = new java.io.File(path);
        require(!path.isEmpty() && dir.getParentFile().getCanonicalFile().equals(app.getFilesDir().getCanonicalFile())
                && dir.getName().matches("alarmin-qa2-[A-Za-z0-9-]+"), "QA path");
        if (test.equals("verifyRestore")) {
            require(!config.getBoolean("custom_enabled",false) && snapshot(app).equals(saved.getString("digest","")),
                    "Original database/settings mismatch");
            var db = new java.io.File(dir, "alarmin.db");
            require(android.database.sqlite.SQLiteDatabase.deleteDatabase(db) && dir.delete(),"Remove QA database");
            app.deleteSharedPreferences("alarm_notifications_" + UUID.nameUUIDFromBytes(path.getBytes(StandardCharsets.UTF_8)));
            require(app.deleteSharedPreferences(session),"Remove QA marker");
            return "PASS original records and preferences unchanged, QA work area removed";
        }
        require(config.getBoolean("custom_enabled",false) && path.equals(config.getString("custom_folder","")), "Wrong DB");
        if (test.equals("saveModes") || test.equals("resetModes")) {
            boolean on = test.equals("saveModes");
            require(ui.edit().putBoolean("settings_advanced", on).putBoolean("add_icon_only",on).commit(),"Save modes");
            var options = (android.content.SharedPreferences)Class.forName(APP + ".database.DatabaseSnapshots", true,
                    app.getClassLoader()).getMethod("notificationPreferences", Context.class).invoke(null, app);
            require(options.edit().putBoolean("alarm_auto_new",on).putBoolean("alarm_auto_edit",on).commit(),"Save activation");
            return "PASS test settings set " + on;
        }
        if (test.equals("checkModes")) {
            require(ui.getBoolean("settings_advanced",false) && ui.getBoolean("add_icon_only",false), "Modes lost");
            return "PASS advanced + compact FAB persisted, shell=" + (ui.getBoolean("expressive",false)?"Expressive":"Classic");
        }
        require(test.equals("restore") && ui.getBoolean("expressive",false), "Return to Expressive before restoring");
        for (String table : new String[]{"alarms","tasks","custom/events"}) {
            try (var rows = app.getContentResolver().query(Uri.parse(PREFIX+table), new String[]{"_id"},
                    "_id>0", null,null)) { require(rows != null && !rows.moveToFirst(), "Unexpected rows " + table); }
        }
        var edit = ui.edit();
        for (String key : keys) {
            if (saved.contains(key)) edit.putBoolean(key,saved.getBoolean(key,false));
            else edit.remove(key);
        }
        var restore = config.edit().remove("custom_enabled").remove("custom_folder");
        if (saved.contains("custom_enabled")) restore.putBoolean("custom_enabled",false);
        if (saved.contains("custom_folder")) restore.putString("custom_folder",saved.getString("custom_folder",""));
        require(edit.commit() && restore.commit(),"Restore original working database");
        return "PASS selected original working database for next process";
    }

    static String run(Context app, boolean before) throws Exception {
        var info = app.getPackageManager().getPackageInfo(APP, 0);
        require(info.versionName.equals("1.0.0-alpha." + (before ? 1 : 2)), "Version");
        var state = app.getSharedPreferences(STORE, 0);
        var cr = app.getContentResolver();
        String marker = state.getString("marker", "");
        if (before) {
            require(marker.isEmpty(), "Snapshot already present");
            String original = snapshot(app);
            marker = "AlarminUpgrade-" + UUID.randomUUID();
            ContentValues v = new ContentValues();
            v.put("name", marker);
            v.put("state_id", 0);
            v.put("snooze_minutes", 15);
            v.put("volume_percent", 43);
            long id = android.content.ContentUris.parseId(cr.insert(ALARMS, v));
            try {
                require(id > 0 && state.edit().putString("marker",marker).putLong("id",id)
                        .putLong("installed",info.firstInstallTime).putString("before",original)
                        .putString("withRow",snapshot(app)).commit(),"Snapshot");
            } catch (Throwable ex) {
                cr.delete(ALARMS, "_id=? AND name=?", new String[]{Long.toString(id),marker});
                throw ex;
            }
            return "PASS alpha.1 snapshot and isolated disabled QA alarm";
        }
        require(marker.startsWith("AlarminUpgrade-") && state.getLong("installed",0) == info.firstInstallTime, "Install identity");
        require(snapshot(app).equals(state.getString("withRow","")), "Data changed after update");
        require(cr.delete(ALARMS, "_id=? AND name=? AND state_id=0",
                new String[]{Long.toString(state.getLong("id",-1)), marker}) == 1, "QA cleanup");
        require(snapshot(app).equals(state.getString("before","")), "Original data mismatch");
        require(app.deleteSharedPreferences(STORE), "Snapshot cleanup");
        return "PASS in-place alpha.1 -> alpha.2, install time, prefs, settings, alarms, tasks, events, removed QA only";
    }
}
