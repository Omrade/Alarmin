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
        var launchers = app.getSystemService(android.content.pm.LauncherApps.class)
            .getActivityList(APP,android.os.Process.myUserHandle());
        int primary = app.getResources().getIdentifier("ex_launcher","mipmap",APP);
        check(primary!=0 && app.getApplicationInfo().icon==primary, "Expressive package icon");
        int icon = app.getResources().getIdentifier(expected ? "ex_launcher" : "classic_launcher","mipmap",APP);
        check(launchers.size()==1 && icon!=0 && matches.get(0).activityInfo.getIconResource()==icon
            && launchers.get(0).getComponentName().getClassName().equals(matches.get(0).activityInfo.name)
            && launchers.get(0).getIcon(0) instanceof android.graphics.drawable.AdaptiveIconDrawable, "Launcher icon resolution");
        log("PASS single launcher adaptive icon modern=" + expected);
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
        if (!current && !prefs().getBoolean("settings_advanced", false)) {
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

    private void timed(boolean byIntent) throws Exception {
        boolean modern = prefs().getBoolean("expressive",false);
        launcher(modern);
        screen(modern ? "expressive.ExpressiveMainActivity" : "MainActivity");
        ActivityMonitor pop = addMonitor(APP + ".alarms.AlarmAlertActivity",null,false);
        try {
            AlarmProbe.run(app, byIntent, () -> {
                var a = pop.getLastActivity();
                if (a == null || a.isDestroyed() || a.isFinishing()) return false;
                var button = a.findViewById(a.getResources().getIdentifier("alarm_alert_snooze_textview","id",APP));
                if (button == null || !button.isShown()) return false;
                var name = (android.widget.TextView) a.findViewById(a.getResources().getIdentifier("alarm_alert_name","id",APP));
                check(name.getCompoundDrawablesRelative()[0] instanceof android.graphics.drawable.AdaptiveIconDrawable,
                        "Full-screen alarm icon");
                check((a.findViewById(a.getResources().getIdentifier("ex_ring_instructions","id",APP)) != null) == modern,
                        "Wrong alert layout");
                return button.isLongClickable() ? button.performLongClick() : button.performClick();
            });
            log("Observed ring windows=" + pop.getHits() + ", modern=" + modern);
        } finally { removeMonitor(pop); }
    }

    // The phone stays on the bench. Reapply the requested test orientation to
    // the replacement Activity after onStart reloads the user's sensor preference.
    private volatile int qaOrientation = -1;
    private volatile Activity qaForeground;
    Activity alarmWindow() {
        Activity a = qaForeground;
        return a != null && a.getClass().getName().equals(APP + ".alarms.AlarmAlertActivity") ? a : null;
    }
    @Override public void callActivityOnResume(Activity a) {
        super.callActivityOnResume(a);
        if (APP.equals(a.getPackageName())) qaForeground = a;
    }
    // Some API 28 accessibility sessions keep the closed selection dialog as
    // the active window. Re-announce only our own focused host in the QA process.
    void announceHost(android.app.UiAutomation ui) {
        if (android.os.Build.VERSION.SDK_INT >= 34) return;
        ui.setServiceInfo(ui.getServiceInfo());
        runOnMainSync(() -> {
            Activity a = qaForeground;
            if (a != null && !a.isDestroyed() && a.hasWindowFocus())
                a.getWindow().getDecorView().sendAccessibilityEvent(
                    android.view.accessibility.AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED);
        });
    }
    void setQaOrientation(int value) { qaOrientation = value; }
    @Override public void callActivityOnCreate(Activity a, Bundle state) {
        String action = args.getString("test", "");
        if ((action.equals("aboutClassic") || action.equals("aboutBells")) && APP.equals(a.getPackageName()))
            AboutProbe.classicTheme(a);
        super.callActivityOnCreate(a, state);
    }

    @Override public void callActivityOnStart(Activity a) {
        super.callActivityOnStart(a);
        String action = args.getString("test","");
        if (APP.equals(a.getPackageName()) && (action.equals("modes") || action.startsWith("simple")
                || action.startsWith("fab") || action.startsWith("dial") || action.startsWith("wheel") || action.startsWith("drum") || action.startsWith("dials") || action.startsWith("about")
                || action.startsWith("search") || action.startsWith("persisted") || action.startsWith("alarm") || action.startsWith("icons"))) {
            a.getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        }
        if(qaOrientation>=0 && APP.equals(a.getPackageName())) a.setRequestedOrientation(qaOrientation);
    }

    private static final class Tracker implements android.app.Application.ActivityLifecycleCallbacks {
        volatile Activity live;
        @Override public void onActivityResumed(Activity a){ live=a; }
        @Override public void onActivityPaused(Activity a){ if(live==a) live=null; }
        @Override public void onActivityStarted(Activity a){}
        @Override public void onActivityStopped(Activity a){}
        @Override public void onActivityCreated(Activity a,Bundle state){}
        @Override public void onActivityDestroyed(Activity a){}
        @Override public void onActivitySaveInstanceState(Activity a,Bundle state){}
    }

    private void layouts(boolean populated) throws Exception {
        check(prefs().getBoolean("expressive",false),"Expressive required");
        check(!prefs().getBoolean("tasks",false) && !prefs().getBoolean("events",false)
                && !prefs().getBoolean("nearest",false),"Expected initial visibility");
        var rows=android.net.Uri.parse("content://"+APP+".DatabaseProvider/alarms");
        var resolver=app.getContentResolver();
        try(var cursor=resolver.query(rows,new String[]{"_id"},"_id>0",null,null)) {
            check(cursor!=null && !cursor.moveToFirst(),"Expected empty alarm list");
        }
        var keys=new java.util.ArrayList<String[]>();
        var title=new String[]{"Подъём","Прогулка","Встреча"};
        try {
            prefs().edit().putBoolean("tasks",true).putBoolean("events",true).commit();
            if(populated) for(int i=0;i<3;i++) {
                var row=new android.content.ContentValues();
                row.put("name",title[i]); row.put("state_id",0); row.put("time_minutes",435+180*i);
                row.put("repeat_id",i==0?50:0);
                String stamp="QA-"+java.util.UUID.randomUUID();
                row.put("insert_datetime",stamp);
                long id=android.content.ContentUris.parseId(resolver.insert(rows,row));
                keys.add(new String[]{Long.toString(id),stamp,title[i]});
            }
            Activity a=screen("expressive.ExpressiveMainActivity");
            log("LAYOUT portrait populated="+populated);
            SystemClock.sleep(6500);
            qaOrientation=0;
            runOnMainSync(() -> a.setRequestedOrientation(0));
            waitForIdleSync();
            log("LAYOUT landscape populated="+populated);
            SystemClock.sleep(7200);
        } finally {
            qaOrientation=-1;
            prefs().edit().putBoolean("tasks",false).putBoolean("events",false).commit();
            for(String[] key:keys) check(resolver.delete(rows,"_id=? AND insert_datetime=? AND name=?",key)==1,"Layout cleanup");
        }
    }

    private void rotations() throws Exception {
        boolean modern = prefs().getBoolean("expressive",false);
        var opts = (SharedPreferences)Class.forName(APP + ".database.DatabaseSnapshots", true, app.getClassLoader())
                .getMethod("notificationPreferences", Context.class).invoke(null, app);
        String key = "interface_density";
        int previous = opts.getInt(key,-1);
        String page = modern ? "expressive.ExpressiveMainActivity" : "MainActivity";
        Tracker tracker=new Tracker();
        var application=(android.app.Application)app.getApplicationContext();
        application.registerActivityLifecycleCallbacks(tracker);
        try {
            for(int density=0;density<=2;density++) {
                opts.edit().putInt(key,density).commit();
                Activity a = screen(page);
                for(int orientation: new int[]{0,1}) {
                    var current = a;
                    qaOrientation=orientation;
                    runOnMainSync(() -> current.setRequestedOrientation(orientation));
                    int goal = orientation==0?2:1;
                    long end = SystemClock.elapsedRealtime()+8000;
                    while(SystemClock.elapsedRealtime()<end) {
                        SystemClock.sleep(300);
                        Activity b = tracker.live;
                        if(b!=null && !b.isDestroyed()) a=b;
                        if(!a.isDestroyed() && a.getResources().getConfiguration().orientation==goal
                            && a.hasWindowFocus()) break;
                    }
                    waitForIdleSync();
                    SystemClock.sleep(500);
                    if(tracker.live!=null) a=tracker.live;
                    log("requested="+orientation+" observed="+a.getResources().getConfiguration().orientation
                        +" destroyed="+a.isDestroyed()+" class="+a.getLocalClassName());
                    check(!a.isDestroyed() && a.getResources().getConfiguration().orientation==goal,
                            "rotation " + orientation + " density=" + density);
                }
                qaOrientation=-1;
                runOnMainSync(a::finish);
                waitForIdleSync();
                log("PASS landscape + portrait, density=" + density + " modern=" + modern);
            }
        } finally {
            qaOrientation=-1;
            application.unregisterActivityLifecycleCallbacks(tracker);
            if (previous==-1) opts.edit().remove(key).commit();
            else opts.edit().putInt(key,previous).commit();
        }
    }

    /** Run only on a dedicated test install after disabling its notification permission.
     * The calling harness restores the permission even if the test process stops. */
    private String restoreTasks() throws Exception {
        check(android.os.Build.VERSION.SDK_INT>=33 && !prefs().getBoolean("tasks",false), "Need API 33+, hidden tasks");
        var notifications=app.getSystemService(android.app.NotificationManager.class);
        check(!notifications.areNotificationsEnabled(), "Start with Alarmin notifications blocked");
        var resolver=app.getContentResolver();
        var tasks=android.net.Uri.parse("content://"+APP+".DatabaseProvider/tasks");
        try (var rows=resolver.query(tasks,new String[]{"_id"},"_id>0",null,null)) {
            check(rows!=null && !rows.moveToFirst(), "Expected an empty task list");
        }
        String id="QA-Restore-"+java.util.UUID.randomUUID();
        String[] names={id+"-0",id+"-25",id+"-50"};
        String filter="_id>0 AND name IN (?,?,?)";
        long due=System.currentTimeMillis()+3000L;
        var refresh=Class.forName(APP+".tasks.TaskReceiver",true,app.getClassLoader()).getMethod("updateAll",Context.class);
        try {
            for(int i=0;i<names.length;i++){
                var row=new android.content.ContentValues();
                row.put("name",names[i]); row.put("notify_flag",1); row.put("state_id",1);
                row.put("repeat_id",25*i); row.put("notify_start_millis",due); row.put("notify_next_millis",due);
                row.put("notify_sound_flag",0); row.put("notify_vibrate_flag",0);
                check(resolver.insert(tasks,row)!=null,"Insert test task");
            }
            refresh.invoke(null,app);
            SystemClock.sleep(4400);
            try(var rows=resolver.query(tasks,new String[]{"_id"},filter+" AND state_id=1 AND notify_next_millis="+due,names,null)){
                check(!notifications.areNotificationsEnabled() && rows!=null && rows.getCount()==3,"Task lost during notification block");
            }
            var ui=getUiAutomation(android.app.UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES);
            ui.grantRuntimePermission(APP,android.Manifest.permission.POST_NOTIFICATIONS);
            check(notifications.areNotificationsEnabled(),"Notification permission did not return");
            screen(prefs().getBoolean("expressive",false)?"expressive.ExpressiveMainActivity":"MainActivity");
            long end=SystemClock.elapsedRealtime()+20000;
            do {
                java.util.Set<String> shown=new java.util.HashSet<>();
                for(var entry:notifications.getActiveNotifications()){
                    String title=entry.getNotification().extras.getString(android.app.Notification.EXTRA_TITLE,"");
                    if(java.util.Arrays.asList(names).contains(title)) shown.add(title);
                }
                if(shown.size()==3){
                    try(var c=resolver.query(tasks,new String[]{"name","state_id","notify_next_millis"},filter,names,null)){
                        boolean done=false,repeated=false;
                        while(c!=null && c.moveToNext()){
                            done |= names[0].equals(c.getString(0)) && c.getInt(1)==0;
                            repeated |= names[2].equals(c.getString(0)) && c.getInt(1)==1 && c.getLong(2)>due;
                        }
                        if(done && repeated && c.getCount()==2) return "PASS three blocked deadlines retained, then posted, finished, deleted and repeated";
                    }
                }
                SystemClock.sleep(350);
            } while(SystemClock.elapsedRealtime()<end);
            throw new AssertionError("Overdue tasks were not delivered after permission returned");
        } finally {
            for(var n:notifications.getActiveNotifications()){
                if(java.util.Arrays.asList(names).contains(n.getNotification().extras.getString(android.app.Notification.EXTRA_TITLE,"")))
                    notifications.cancel(n.getTag(),n.getId());
            }
            resolver.delete(tasks,filter,names);
            refresh.invoke(null,app);
        }
    }

    private void taskAlert() throws Exception {
        String tag="AlarminTask-"+java.util.UUID.randomUUID();
        var uri=android.net.Uri.parse("content://"+APP+".DatabaseProvider/tasks");
        var refresh=Class.forName(APP+".tasks.TaskReceiver",true,app.getClassLoader()).getMethod("updateAll",Context.class);
        var resolver=app.getContentResolver();
        var notifications=app.getSystemService(android.app.NotificationManager.class);
        var birthday=Class.forName(APP+".birthdays.ContactEventDate",true,app.getClassLoader()).getMethod("parse",String.class);
        check(birthday.invoke(null,"--02-29")!=null && birthday.invoke(null,"2000-02-29")!=null
            && birthday.invoke(null,"1999-02-29")==null && birthday.invoke(null,"--13-01")==null,"Contact date parser");
        check(!prefs().getBoolean("tasks",false),"Expected tasks hidden");
        String[] where={tag};
        var row=new android.content.ContentValues();
        row.put("name",tag);
        row.put("state_id",1);
        row.put("notify_flag",1);
        row.put("notify_sound_flag",0);
        row.put("notify_vibrate_flag",0);
        row.put("notify_next_millis",System.currentTimeMillis()+9000L);
        try {
            check(resolver.insert(uri,row)!=null,"Insert scheduled task");
            refresh.invoke(null,app);
            long end=SystemClock.elapsedRealtime()+24000;
            do {
                SystemClock.sleep(300);
                for(var entry:notifications.getActiveNotifications()){
                    if(tag.contentEquals(entry.getNotification().extras.getCharSequence(android.app.Notification.EXTRA_TITLE,""))){
                        Shots.icon(app, entry.getNotification(), "task");
                        log("PASS hidden task delivery and date parser");
                        return;
                    }
                }
            } while(SystemClock.elapsedRealtime()<end);
            throw new AssertionError("Hidden reminder missing");
        } finally {
            for(var entry:notifications.getActiveNotifications())
                if(tag.contentEquals(entry.getNotification().extras.getCharSequence(android.app.Notification.EXTRA_TITLE,"")))
                    notifications.cancel(entry.getTag(),entry.getId());
            resolver.delete(uri,"_id>0 AND name=?",where);
            refresh.invoke(null,app);
        }
    }

    /** A real, silent event at the next minute, followed by a duplicate-delivery check. */
    private String eventAlert() throws Exception {
        check(!prefs().getBoolean("events",false), "Expect events hidden");
        for (String right : new String[]{android.Manifest.permission.READ_CONTACTS, android.Manifest.permission.READ_CALENDAR})
            check(app.checkSelfPermission(right) != PackageManager.PERMISSION_GRANTED, "Isolated run only");
        var resolver = app.getContentResolver();
        var events = android.net.Uri.parse("content://"+APP+".DatabaseProvider/custom/events");
        var settings = android.net.Uri.parse("content://"+APP+".DatabaseProvider/custom/settings");
        try (var rows = resolver.query(events,new String[]{"_id"},null,null,null)) {
            check(rows!=null && !rows.moveToFirst(), "Expected an empty event table");
        }
        var manager = app.getSystemService(android.app.NotificationManager.class);
        var refresh = Class.forName(APP+".birthdays.BirthdayReceiver",true,app.getClassLoader())
                .getMethod("updateAll",Context.class);
        String[] columns = {"birthdays_notify_enabled","birthdays_notify_time_minutes",
                "birthdays_notify_sound_flag","birthdays_notify_vibrate_flag",
                "birthdays_notify_before_days","birthdays_notify_before_days_everyday"};
        var saved = new android.content.ContentValues();
        try (var row = resolver.query(settings,columns,"_id=1",null,null)) {
            check(row!=null,"Need settings cursor");
            if (row.moveToFirst()) for (int i=0;i<columns.length;i++) {
                if (row.isNull(i)) saved.putNull(columns[i]); else saved.put(columns[i],row.getInt(i));
            }
        }
        String id = "QA-"+java.util.UUID.randomUUID();
        String tag = "alarmin-event:"+id;
        var due = java.time.ZonedDateTime.now().plusSeconds(8).plusMinutes(1).withSecond(0).withNano(0);
        long deadline = due.toInstant().toEpochMilli();
        var history = app.getSharedPreferences("event_reminders",Context.MODE_PRIVATE);
        String key = tag+"/"+due.toLocalDate();
        check(!history.contains(key), "Synthetic event already present");
        var config = new android.content.ContentValues();
        for (String column : columns) config.put(column,0);
        config.put(columns[0],1);
        config.put(columns[1],due.getHour()*60+due.getMinute());
        var event = new android.content.ContentValues();
        event.put("event_key",id); event.put("title",id); event.put("day",due.getDayOfMonth());
        event.put("month",due.getMonthValue()); event.put("year",due.getYear());
        event.put("yearly",1); event.put("reminder",1);
        try {
            if (saved.size()==0) {
                config.put("_id",1);
                check(resolver.insert(settings,config)!=null,"Insert initial test settings");
            } else check(resolver.update(settings,config,"_id=1",null)==1, "Event settings");
            check(resolver.insert(events,event)!=null, "Event insert");
            refresh.invoke(null,app);
            log("Waiting for hidden event at "+deadline);
            long end = SystemClock.elapsedRealtime() + 85000;
            while (SystemClock.elapsedRealtime()<end) {
                for (var n : manager.getActiveNotifications()) {
                    if (!tag.equals(n.getTag())) continue;
                    check(id.contentEquals(n.getNotification().extras.getCharSequence(android.app.Notification.EXTRA_TITLE,""))
                            && n.getPostTime()>=deadline && n.getNotification().contentIntent!=null, "Wrong event");
                    Shots.icon(app, n.getNotification(), "event");
                    check(history.getLong(key,-1)==due.toLocalDate().toEpochDay(), "Delivery not recorded");
                    manager.cancel(tag,n.getId());
                    SystemClock.sleep(450);
                    refresh.invoke(null,app);
                    SystemClock.sleep(500);
                    for (var after : manager.getActiveNotifications()) check(!tag.equals(after.getTag()),"Event duplicate");
                    return "PASS hidden annual event, actual delayMs="+(n.getPostTime()-deadline)+", no duplicate";
                }
                SystemClock.sleep(220);
            }
            throw new AssertionError("Event notification missing");
        } finally {
            resolver.delete(events,"event_key=? AND title=?",new String[]{id,id});
            if (saved.size()==0) {
                resolver.delete(settings,"_id=1 AND birthdays_notify_time_minutes=? AND birthdays_notify_enabled=1"
                        +" AND birthdays_notify_sound_flag=0 AND birthdays_notify_vibrate_flag=0",
                        new String[]{config.getAsString(columns[1])});
            } else resolver.update(settings,saved,"_id=1",null);
            refresh.invoke(null,app);
            for (var n : manager.getActiveNotifications()) if(tag.equals(n.getTag())) manager.cancel(tag,n.getId());
            history.edit().remove(key).commit();
        }
    }

    private void showClock() throws Exception {
        String home = prefs().getBoolean("expressive",false) ? "expressive.ExpressiveMainActivity" : "MainActivity";
        var next = app.getSystemService(android.app.AlarmManager.class).getNextAlarmClock();
        check(next!=null && next.getShowIntent()!=null && APP.equals(next.getShowIntent().getCreatorPackage()),"Wrong owner");
        screen(home);
        var monitor=addMonitor(APP + "." + home,null,false);
        next.getShowIntent().send();
        SystemClock.sleep(1600);
        waitForIdleSync();
        log("ShowIntent sent to Alarmin, activity creations="+monitor.getHits());
        removeMonitor(monitor);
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
            Shots.start(this, app, "yes".equals(args.getString("capture")));
            switch (test) {
            case "widgets101": case "widgetsBoot101": case "widgetsAfter101": case "widgetsClean101":
                result.putString("details", WidgetInfoProbe.run(this, app, test)); break;
            case "wearSave101": case "wearRead101":
                result.putString("details", com.omrade.alarmin.WearProbe.persist(app, test)); break;
            case "wear101": result.putString("details", com.omrade.alarmin.WearProbe.run(app)); break;
            case "durationInput": result.putString("details", DurationInputProbe.run(this, app)); break;
            case "dialsClassic": case "dialsModern":
                result.putString("details", WheelProbe.dials(this, app, test.endsWith("Modern"), value -> qaOrientation = value)); break;
            case "wheelClassic": case "wheelModern": case "drumClassic": case "drumModern":
                result.putString("details", WheelProbe.run(this, app, test.endsWith("Modern"), test.startsWith("drum"), value -> qaOrientation = value)); break;
            case "fabNav": result.putString("details", FabProbe.runNavigation(this, app)); break;
            case "fabFull": case "fabEmpty":
                result.putString("details", FabProbe.run(this, app, test.equals("fabFull"))); break;
            case "isolate": case "restore": case "verifyRestore": case "saveModes": case "checkModes": case "resetModes":
                result.putString("details", UpgradeProbe.session(app, test, args.getString("priorReboots"))); break;
            case "persisted": case "persistedShots":
                result.putString("details", ModeProbe.persisted(this, app, test.equals("persistedShots"))); break;
            case "modes": result.putString("details", ModeProbe.run(this, app)); break;
            case "simpleClassic": case "simpleModern":
                result.putString("details", SimpleProbe.run(this, app, test.equals("simpleModern"))); break;
            case "defaultsState": case "defaultsFresh": case "defaultsDisable": case "defaultsDisabled":
                // Instrumentation starts before Application.onCreate on some Android versions.
                waitForIdleSync();
                result.putString("details", UpgradeProbe.defaults(app, test));
                launcher(prefs().getBoolean("expressive", false));
                break;
            case "counts": result.putString("details", UpgradeProbe.counts(app)); break;
            case "classic4": result.putString("details", ClassicTasksProbe.run(this, app)); break;
            case "widgets4": case "widgetsBoot": case "widgetsAfter": case "widgetsClean":
            case "secondsSettings4": case "seconds4": case "secondsBoot4": case "secondsAfter4": case "secondsWake4": case "secondsClean4":
                result.putString("details", WidgetProbe.run(this, app, test)); break;
            case "systemIcon": launcher(prefs().getBoolean("expressive", false)); Shots.settingsIcon(app); break;
            case "nav4": case "navQuick4": case "navClean4": case "navResume4":
            case "order4": case "orderResume4": case "orderBoot4": case "orderAfterBoot4":
                result.putString("details", NavigationProbe.run(this, app, test)); break;
            case "faces4": result.putString("details", FaceThemeProbe.run(this, app)); break;
            case "chrono4": result.putString("details", ChronoProbe.run(this, app)); break;
            case "tools4": result.putString("details", ModeProbe.clocks(this, app)); break;
            case "watchHistory5": case "watchHistoryResume5": case "watchHistoryBoot5":
            case "watchHistoryAfter5": case "watchHistoryClean5":
                result.putString("details", HistoryProbe.run(this, app, test)); break;
            case "volume5": case "watchKeys5": case "watchResume5": case "watchBoot5": case "watchAfter5": case "watchClean5":
                result.putString("details", WatchKeysProbe.run(this, app, test)); break;
            case "opacity5": case "opacityPrepare5": case "opacityLive5": case "opacityCheck5": case "opacityAfter5": case "opacityClean5":
                result.putString("details", OpacityProbe.run(this, app, test)); break;
            case "editors5": result.putString("details", FabProbe.runEditors(this, app)); break;
            case "world4": result.putString("details", WorldTimeProbe.run(this, app)); break;
            case "watch4": case "watch4Resume": case "watch4Clean":
                result.putString("details", StopwatchProbe.run(this, app, test)); break;
            case "timer": case "timerPrepare": case "timerVerify": case "timerClean":
                result.putString("details", TimerProbe.run(this, app, test)); break;
            case "labels4": result.putString("details", ModeProbe.labels(this, app)); break;
            case "tasks4": result.putString("details", ExpressiveTasksProbe.run(this, app)); break;
            case "dial": case "dialFire": result.putString("details", DialProbe.run(this, app, test.equals("dialFire"))); break;
            case "comparePublication": result.putString("details", UpgradeProbe.comparePublication(app)); break;
            case "beforeUpgrade": case "afterUpgrade":
                result.putString("details", UpgradeProbe.run(app, test.equals("beforeUpgrade"))); break;
            case "empty": case "populated": layouts(test.equals("populated")); break;
            case "search5": case "searchAfter5": case "searchClean5":
                result.putString("details", SearchProbe.run(this, app, test)); break;
            case "aboutBells":
                result.putString("details", AboutProbe.bells(this, app, value -> qaOrientation = value)); break;
            case "aboutClassic": case "aboutModern":
                result.putString("details", AboutProbe.run(this, app, test.equals("aboutModern"), value -> qaOrientation = value));
                break;
            case "classicTask": case "classicEvent": case "modernTask": case "modernEvent":
                result.putString("details", SectionsProbe.run(this, app, test.startsWith("modern"), test.endsWith("Event")));
                break;
            case "sources": result.putString("details", SourceProbe.run(app)); break;
            case "taskEditor": result.putString("details", TaskEditorProbe.run(app)); break;
            case "eventAlert": result.putString("details", eventAlert()); break;
            case "rotations": rotations(); break;
            case "showClock": showClock(); break;
            case "restoreTasks": result.putString("details",restoreTasks()); break;
            case "taskAlert": taskAlert(); break;
            case "template": case "preview": case "previewEdit":
                screen("expressive.ExpressiveMainActivity");
                result.putString("details", ExpressiveProbe.run(this, app, test));
                break;
            case "commands": systemCommands(); break;
            case "records": records(); break;
            case "db": result.putString("details", DatabaseProbe.run(app)); break;
            case "checkUpcoming": Shots.verifyUpcoming(app); break;
            case "prepareWake": case "prepareBoot": case "checkBoot": case "cleanBoot":
                result.putString("details", BootProbe.run(app, test)); break;
            case "prepareIcons": case "stageLegacy": case "checkIcons": case "replayIcons": case "cleanIcons":
                result.putString("details",Shots.migration(app,test)); break;
            case "sample":
                screen(prefs().getBoolean("expressive",false) ? "expressive.ExpressiveMainActivity" : "MainActivity");
                AlarmProbe.sample(app);
                break;
            case "alarms": case "alarmIntent": timed(test.equals("alarmIntent")); break;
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
