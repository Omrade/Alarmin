package com.omrade.alarmin.qa;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.os.SystemClock;
import android.util.Log;
import android.view.View;
import com.omrade.alarmin.AlarmProbe;
import com.omrade.alarmin.database.DatabaseProbe;

/** Separate local test package, never included in the application. */
public final class ProbeRunner extends Instrumentation {
    private static final String APP = "com.omrade.alarmin";
    private Bundle args;
    @Override public void onCreate(Bundle bundle) {
        args = bundle;
        start();
    }
    private Context app;
    private void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }
    private void log(String message) { Log.i("AlarminProbe", message); }
    private Activity screen(String name) {
        Activity a = startActivitySync(new Intent().setClassName(APP, APP + "." + name).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        waitForIdleSync();
        SystemClock.sleep(650);
        check(!a.isFinishing() && !a.isDestroyed(), "Screen failed " + name);
        log("OPEN " + name);
        return a;
    }
    private void tap(Activity a, String id) {
        int key = a.getResources().getIdentifier(id, "id", APP);
        runOnMainSync(() -> {
            View button = a.findViewById(key);
            check(button != null && button.isShown() && button.performClick(), "click " + id);
        });
        waitForIdleSync();
    }
    private void launcher(boolean expected) {
        Intent q = new Intent(Intent.ACTION_MAIN).setPackage(APP).addCategory(Intent.CATEGORY_LAUNCHER);
        var matches = app.getPackageManager().queryIntentActivities(q, 0);
        check(matches.size() == 1, "launcher count " + matches.size());
        check(matches.get(0).activityInfo.name.equals(APP + (expected ? ".ExpressiveLauncher" : ".ClassicLauncher")), "launcher name");
        log("PASS single launcher modern=" + expected);
    }
    private SharedPreferences prefs() {
        return app.createDeviceProtectedStorageContext().getSharedPreferences("appearance", Context.MODE_PRIVATE);
    }
    private void mode(boolean modern) throws Exception {
        boolean current = prefs().getBoolean("expressive", false);
        launcher(current);
        Activity a = screen(current ? "expressive.ExpressiveMainActivity" : "MainActivity");
        if (current == modern) return;
        var ui = Class.forName(APP + ".UiSettings", true, app.getClassLoader());
        ActivityMonitor monitor = addMonitor(APP + (modern ? ".expressive.ExpressiveMainActivity" : ".MainActivity"), null, false);
        if (!current) {
            a = screen("settings.SettingsActivity");
            tap(a,"choose_shell");
        }
        final Activity owner = a;
        var change = ui.getMethod("switchTo", Activity.class, boolean.class);
        runOnMainSync(() -> {
            try { change.invoke(null, owner, modern); }
            catch (Exception e) { throw new RuntimeException(e); }
        });
        Activity next = waitForMonitorWithTimeout(monitor, 9000);
        removeMonitor(monitor);
        check(next != null, "switch did not route");
        waitForIdleSync();
        SystemClock.sleep(1100);
        launcher(modern);
        check(prefs().getBoolean("expressive",false) == modern && !next.isFinishing(), "mode not saved");
        log("PASS mode " + next.getClass().getName());
    }
    private void classic() throws Exception {
        check(!prefs().getBoolean("expressive",false), "Classic required");
        launcher(false);
        Activity main = screen("MainActivity");
        var editor = addMonitor(APP + ".alarms.AlarmInfoActivity", null, false);
        tap(main, "btn_add");
        Activity e = waitForMonitorWithTimeout(editor, 6000);
        removeMonitor(editor);
        check(e != null, "No editor");
        waitForIdleSync();
        runOnMainSync(e::finish);
        for (String page : new String[]{"settings.SettingsActivity","settings.ExtraSettings","database.DatabaseActivity","AboutActivity","PermissionsActivity"}) {
            Activity a = screen(page);
            runOnMainSync(a::finish);
            waitForIdleSync();
        }
        log("PASS Classic screens");
    }
    private void sections() {
        check(!prefs().getBoolean("expressive",false), "Classic required");
        String[] keys = {"tasks","events","nearest"};
        for (String key : keys) check(!prefs().getBoolean(key,false), "Not a fresh configuration");
        try {
            prefs().edit().putBoolean("tasks",true).putBoolean("events",true).putBoolean("nearest",true).commit();
            for (int page : new int[]{0,1,2}) {
                Activity a = startActivitySync(new Intent().setClassName(APP, APP + ".MainActivity")
                    .putExtra("tab",page).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                waitForIdleSync();
                SystemClock.sleep(900);
                final int selected = page;
                runOnMainSync(() -> {
                    String tag = new String[]{"ALARMS", "TASKS", "EVENTS"}[selected];
                    var fragment = a.getFragmentManager().findFragmentByTag("classic:" + tag);
                    check(fragment != null && fragment.isVisible(), tag);
                    if (selected == 0) {
                        int key = a.getResources().getIdentifier("nearest", "id", APP);
                        check(a.findViewById(key).isShown(), "next card hidden");
                    }
                    log("PASS " + tag);
                    a.finish();
                });
                waitForIdleSync();
            }
        } finally {
            prefs().edit().putBoolean("tasks",false).putBoolean("events",false).putBoolean("nearest",false).commit();
        }
    }

    private void command(Intent intent) {
        app.startActivity(intent.setPackage(APP).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        SystemClock.sleep(900);
        waitForIdleSync();
    }

    private void systemCommands() throws Exception {
        var clock = java.util.Calendar.getInstance();
        clock.add(java.util.Calendar.MINUTE, 25);
        var uri = android.net.Uri.parse("content://" + APP + ".DatabaseProvider/alarms");
        String label = "AlarminCommand" + java.util.UUID.randomUUID().toString().replace("-", "");
        String[] where = new String[]{label};
        String home = prefs().getBoolean("expressive",false) ? "expressive.ExpressiveMainActivity" : "MainActivity";
        screen(home);
        try {
            var set = new Intent(android.provider.AlarmClock.ACTION_SET_ALARM)
                    .putExtra(android.provider.AlarmClock.EXTRA_HOUR, clock.get(java.util.Calendar.HOUR_OF_DAY))
                    .putExtra(android.provider.AlarmClock.EXTRA_MINUTES, clock.get(java.util.Calendar.MINUTE))
                    .putExtra(android.provider.AlarmClock.EXTRA_MESSAGE, label)
                    .putExtra(android.provider.AlarmClock.EXTRA_RINGTONE, android.provider.AlarmClock.VALUE_RINGTONE_SILENT)
                    .putExtra(android.provider.AlarmClock.EXTRA_VIBRATE, false)
                    .putExtra(android.provider.AlarmClock.EXTRA_SKIP_UI, true);
            command(new Intent(set));
            command(new Intent(set));
            try (var c = app.getContentResolver().query(uri, new String[]{"state_id","repeat_id","next_millis"},
                    "name=?", where, null)) {
                check(c != null && c.getCount()==1 && c.moveToFirst() && c.getInt(0)==1 && c.getInt(1)==25
                        && c.getLong(2)>System.currentTimeMillis(), "SET_ALARM did not create one active temporary record");
            }
            command(new Intent(android.provider.AlarmClock.ACTION_SHOW_ALARMS));
            command(new Intent(android.provider.AlarmClock.ACTION_DISMISS_ALARM)
                .putExtra(android.provider.AlarmClock.EXTRA_ALARM_SEARCH_MODE, android.provider.AlarmClock.ALARM_SEARCH_MODE_LABEL)
                .putExtra(android.provider.AlarmClock.EXTRA_MESSAGE, label));
            try (var c = app.getContentResolver().query(uri, new String[]{"_id"}, "name=?",where,null)) {
                check(c!=null && !c.moveToFirst(),"DISMISS_ALARM did not remove temporary record");
            }
            log("PASS SET_ALARM, reuse, SHOW_ALARMS, DISMISS_ALARM by unique label");
        } finally {
            if (app.getContentResolver().delete(uri,"_id>0 AND name=?",where)>0)
                Class.forName(APP + ".alarms.AlarmReceiver", true, app.getClassLoader())
                    .getMethod("updateAll", Context.class, String.class).invoke(null, app, "test recovery");
        }
    }

    private void timed() throws Exception {
        boolean modern = prefs().getBoolean("expressive",false);
        launcher(modern);
        screen(modern ? "expressive.ExpressiveMainActivity" : "MainActivity");
        ActivityMonitor pop = addMonitor(APP + ".alarms.AlarmAlertActivity",null,false);
        try {
            AlarmProbe.run(app);
            log("Observed ring windows=" + pop.getHits() + ", modern=" + modern);
        } finally { removeMonitor(pop); }
    }

    private void records() throws Exception {
        String tag = "AlarminProbe-" + java.util.UUID.randomUUID();
        var tasks = android.net.Uri.parse("content://" + APP + ".DatabaseProvider/tasks");
        var events = android.net.Uri.parse("content://" + APP + ".DatabaseProvider/custom/events");
        String[] match = {tag};
        try {
            var task = new android.content.ContentValues();
            task.put("name",tag);
            task.put("notify_flag",0);
            check(app.getContentResolver().insert(tasks,task)!=null,"Insert task");
            var event = new android.content.ContentValues();
            event.put("event_key",tag); event.put("title",tag);
            event.put("year",2000); event.put("month",2); event.put("day",29);
            event.put("yearly",1); event.put("reminder",0);
            check(app.getContentResolver().insert(events,event)!=null,"Insert event");
            if (!prefs().getBoolean("expressive",false)) sections();
            try(var c=app.getContentResolver().query(tasks,new String[]{"name"},"name=?",match,null)) {
                check(c!=null && c.moveToFirst() && tag.equals(c.getString(0)), "Hidden task");
            }
            try(var c=app.getContentResolver().query(events,new String[]{"day"},"event_key=?",match,null)) {
                check(c!=null && c.moveToFirst() && c.getInt(0)==29, "Hidden event");
            }
            log("PASS task and local Feb 29 event remain in hidden sections");
        } finally {
            app.getContentResolver().delete(tasks,"_id>0 AND name=?",match);
            app.getContentResolver().delete(events,"event_key=?",match);
        }
    }

    @Override public void onStart() {
        Bundle result = new Bundle();
        app = getTargetContext();
        String test = args.getString("test","db");
        try {
            check(APP.equals(app.getPackageName()), "Target mismatch");
            switch (test) {
            case "commands": systemCommands(); break;
            case "records": records(); break;
            case "db": result.putString("details", DatabaseProbe.run(app)); break;
            case "alarms": timed(); break;
            case "sections": sections(); break;
            case "classic": classic(); break;
            case "toModern": mode(true); break;
            case "toClassic": mode(false); break;
            default: throw new IllegalArgumentException(test);
            }
            result.putString("checked", test);
            finish(Activity.RESULT_OK, result);
        } catch (Throwable problem) {
            Log.e("AlarminProbe", "Failed " + test, problem);
            result.putString("error", Log.getStackTraceString(problem));
            finish(Activity.RESULT_CANCELED, result);
        }
    }
}
