package com.omrade.alarmin;

import com.omrade.alarmin.qa.Shots;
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
            "alarm_notice_lead", "alarm_notice_after", "notice_end_wall", "notice_end_tick", "notice_end_boot", "alarm_swipe_to_stop", "alarm_auto_new", "alarm_auto_edit"};
    private final String label = "Alarmin · QA " + UUID.randomUUID().toString().substring(0,8);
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
        Shots.icon(target, n, "upcoming");
        PendingIntent skip = n.actions[0].actionIntent;
        skip.send();
        waitFor("Skip did not disable one-shot", 4000, () -> state(first)[0] == 0);
        try { skip.send(); } catch (PendingIntent.CanceledException expected) { }
        SystemClock.sleep(250);
        check(state(first)[0] == 0, "Expired command changed alarm");
        Log.i(TAG, "PASS countdown, notification skip action and expired command");
        long daily = create(System.currentTimeMillis() + 720_000L, true, false, 3);
        long time = state(daily)[1];
        options.edit().putBoolean("alarm_skip_upcoming",false).putInt("alarm_notice_lead",5).commit();
        refresh();
        SystemClock.sleep(300);
        check(notice(10,time)==null, "Upcoming lead not respected");
        options.edit().putInt("alarm_notice_lead",60).commit();
        refresh();
        waitFor("Notice not published at longer lead",5000,()->notice(10,time)!=null);
        Notification info = notice(10,time);
        check(info.actions==null || info.actions.length==0,"Skip incorrectly enabled");
        info.deleteIntent.send();
        waitFor("Upcoming not hidden",4000,()->notice(10,time)==null);
        check(state(daily)[0]==1 && state(daily)[1]==time,"Hidden alarm skipped");
        options.edit().putBoolean("alarm_skip_upcoming",true).putInt("alarm_notice_lead",0).commit();
        refresh();
        waitFor("Daily notice not restored",5000,()->notice(10,time)!=null);
        notice(10,time).deleteIntent.send();
        waitFor("Recurring occurrence not skipped",5000,()->state(daily)[1]>time);
        check(state(daily)[0]==1 && state(daily)[3]==50,"Lost recurrence");
        Log.i(TAG,"PASS lead 5/60, hide only, deleteIntent skips daily without disabling");
        long card = create(System.currentTimeMillis()+900_000L,false,false,3);
        long deadline=state(card)[1];
        var change = new ContentValues();
        var skipCard = load("PlatformAlarm").getMethod("skipSelected", Context.class,long.class,long.class);
        for(int lock: new int[]{1,0}) {
            change.put("lock_flag",lock);
            target.getContentResolver().update(ROWS,change,"_id=? AND name=?",key(card));
            boolean accepted = main(() -> (Boolean)skipCard.invoke(null,target,card,deadline));
            check(accepted==(lock==0) && state(card)[0]==lock,"Card lock/skip");
        }
        Log.i(TAG,"PASS lock and one-shot card skip");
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

    private Object field(Class<?> owner, Object instance, String name) throws Exception {
        var f = owner.getDeclaredField(name);
        f.setAccessible(true);
        return f.get(instance);
    }

    private void media() throws Exception {
        var owner = (java.lang.ref.WeakReference<?>)field(ring, null, "owner");
        Object service = owner.get();
        Object player = field(service.getClass(), service, "soundPlayer");
        var playing = player == null ? null : (android.media.MediaPlayer)field(player.getClass(), player, "playing");
        var motor = (android.os.Vibrator)field(service.getClass(), service, "vibrator");
        Shots.report("System playback=" + (playing != null && playing.isPlaying())
            + ", vibratorRequested=" + (motor != null && motor.hasVibrator())
            + ", amplitudeControl=" + (motor != null && motor.hasAmplitudeControl())
            + ", interactive=" + target.getSystemService(android.os.PowerManager.class).isInteractive()
            + ", keyguard=" + target.getSystemService(android.app.KeyguardManager.class).isKeyguardLocked());
    }

    private void preview() throws Exception {
        var vibration = load("AlarmVibrationPattern");
        var preview = vibration.getMethod("preview",Context.class,String.class,int.class,int.class);
        long duration = (Long)preview.invoke(null,target,"0 40 60 40",40,1);
        SystemClock.sleep(220);
        vibration.getMethod("stopPreview").invoke(null);
        check((Long)preview.invoke(null, target, "invalid",40,1)==0, "Invalid pattern accepted");
        Log.i(TAG, "Preview with ramp duration=" + duration + " ms, rejected invalid input");
    }

    private void edit() throws Exception {
        Class<?> info = load("alarms.AlarmInfo");
        Class<?> action = load("CustomInfo$ActionKind");
        var save = info.getMethod("saveEditor",Context.class,action,int.class,int.class);
        var make = info.getMethod("createFor",Context.class,action,long.class);
        long id = 0;
        for (int step=0; step<3; step++) {
            options.edit().putBoolean("alarm_auto_new",false).putBoolean("alarm_auto_edit",step==2).commit();
            Object kind = action.getField(step==0?"ADD":"EDIT").get(null);
            Object value = make.invoke(null,target,kind,id);
            if (step == 0) {
                CharSequence pattern = (CharSequence) info.getMethod("getDefaultVoiceText",Context.class).invoke(value,target);
                info.getMethod("setVoiceText",Context.class,CharSequence.class)
                    .invoke(value,target,new android.text.SpannableStringBuilder(pattern));
                check(info.getMethod("getVoiceText").invoke(value)==null, "Unchanged voice editor altered the draft");
            }
            info.getMethod("setName",CharSequence.class).invoke(value,label);
            info.getMethod("setTimeMinutes",int.class).invoke(value, (Calendar.getInstance().get(Calendar.HOUR_OF_DAY)*60 + 35
                + Calendar.getInstance().get(Calendar.MINUTE) + step)%1440);
            info.getMethod("setSnoozeMinutes",int.class).invoke(value,7+step);
            info.getMethod("setSoundFlag",boolean.class).invoke(value,false);
            info.getMethod("setVoiceFlag",boolean.class).invoke(value,false);
            info.getMethod("setVibrateFlag",boolean.class).invoke(value,false);
            info.getMethod("setVibratePatternText",CharSequence.class).invoke(value,"0 40 60 40");
            var repeat = info.getMethod("getRepeatData").invoke(value);
            repeat.getClass().getMethod("setRepeatId",int.class).invoke(repeat,50);
            check((Boolean)main(() -> save.invoke(value,target,kind,45,2)),"Editor save");
            try (var rows = target.getContentResolver().query(ROWS,new String[]{"_id","vibrate_pattern_text"},
                    "name=?",new String[]{label},null)) {
                check(rows != null && rows.getCount()==1 && rows.moveToFirst(), "Expected editor row");
                if(step==0) { id = rows.getLong(0); ids.add(id); }
                check(rows.getLong(0)==id && "0 40 60 40".equals(rows.getString(1)), "Changed editor ID or lost pattern");
            }
            var snapshot = state(id);
            check(snapshot[0]==(step==2?1:0) && snapshot[2]==7+step && snapshot[3]==50,"Activation or precision");
            int[] effect = (int[])load("database.DatabaseSnapshots").getMethod("vibration",Context.class,long.class)
                    .invoke(null,target,id);
            check(effect[0]==45 && effect[1]==2,"Lost vibration parameters");
        }
        check(target.getContentResolver().delete(ROWS,"_id=? AND name=?",key(id))==1,"Editor cleanup");
        ids.remove(Long.valueOf(id));
        refresh();
        Log.i(TAG,"PASS add disabled, edit disabled, edit enabled, exact snooze and custom vibration");
    }

    private void exercise(boolean byIntent, Callable<Boolean> click) throws Exception {
        edit();
        preview();
        long first = create(System.currentTimeMillis() + 900_000L, false, false, 3);
        skipFromNotification(first);
        options.edit().putBoolean("alarm_swipe_to_stop", false).commit();
        long due = System.currentTimeMillis() + 12_000L;
        long following = due + (byIntent ? 13_000L : 22_000L);
        long one = create(due, false, true, byIntent ? 10 : 20);
        if (!byIntent) {
            var change = new ContentValues();
            change.put("snooze_minutes",1);
            target.getContentResolver().update(ROWS,change,"_id=? AND name=?",key(one));
        }
        long daily = create(due, true, false, 10);
        long last = create(following, false, false, 3);
        refresh();
        AlarmManager manager = target.getSystemService(AlarmManager.class);
        waitFor("No system registration", 3500, () -> manager.getNextAlarmClock() != null
                && manager.getNextAlarmClock().getTriggerTime() <= due);
        boolean exact = manager.getNextAlarmClock().getTriggerTime() == due;
        Shots.report("System next matches synthetic deadline=" + exact);
        waitFor("Pair not delivered to queue", 24000, () ->
                main(() -> live(one, true) != null && live(daily, false) != null));
        Shots.report("PASS same-time queue, observed delayMs=" + (System.currentTimeMillis() - due)
                + ", requested sound=10%, vibration=40ms, foregroundNotification=" + (notice(11, 0) != null));
        waitFor("Ringing notice missing", 3500, () -> notice(11,0) != null);
        Notification active = notice(11,0);
        Shots.icon(target, active, "ring");
        check(active.fullScreenIntent != null && active.actions != null && active.actions.length > 0, "Ring commands");
        SystemClock.sleep(1300);
        main(() -> { media(); return null; });
        if (!byIntent) Shots.ringing(target, label);
        long[] times;
        if (byIntent) {
            long start = System.currentTimeMillis();
            target.startActivity(new android.content.Intent(android.provider.AlarmClock.ACTION_SNOOZE_ALARM)
                    .setPackage(APP).putExtra(android.provider.AlarmClock.EXTRA_ALARM_SNOOZE_DURATION,1)
                    .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK));
            waitFor("SNOOZE_ALARM not accepted", 5000, () -> state(one)[0] == 2);
            times = new long[]{start, System.currentTimeMillis()};
            Log.i(TAG, "PASS SNOOZE_ALARM intent");
        } else {
            long start = System.currentTimeMillis();
            waitFor("No visible snooze button",2500,() -> main(click));
            waitFor("Snooze button not accepted",3000,()->state(one)[0]==2);
            times = new long[]{start,System.currentTimeMillis()};
            Log.i(TAG,"PASS live snooze button");
        }
        long[] snoozed = state(one);
        check(snoozed[0] == 2 && snoozed[1] >= times[0] + 60_000L && snoozed[1] <= times[1] + 60_000L
                && snoozed[2] == (byIntent?5:1), "Incorrect snooze interval or altered default");
        main(() -> {
            Object current = live(daily, true);
            check(current != null, "Waiting alarm not promoted");
            check((Boolean)ring.getMethod("dismiss", Context.class, item).invoke(null, target, current), "Dismiss failed");
            return null;
        });
        long[] repeated = state(daily);
        check(repeated[0] == 1 && repeated[1] > due && repeated[3] == 50, "Daily alarm failed to advance");
        check(state(one)[1] == snoozed[1], "Neighbor affected snooze");
        Shots.report("PASS snooze deltaMs=" + (snoozed[1] - times[0]) + ", daily recurrence, independent stop");
        if (byIntent) options.edit().putBoolean("alarm_swipe_to_stop",true).commit();
        waitFor("Countdown did not advance to following alarm",5000, () -> notice(10,following)!=null);
        Log.i(TAG,"PASS countdown for following alarm");
        waitFor("Sequential alarm never started", 22000, () -> main(() -> live(last, true) != null));
        if (byIntent) {
            waitFor("Swipe notification missing",1800, () -> swipe()!=null);
            swipe().send();
            waitFor("Swipe to stop failed",2000,() -> state(last)[0]==0);
            Log.i(TAG,"PASS foreground swipe deleteIntent, independent from previous alarm");
        } else {
            waitFor("One-shot not disabled by auto-stop", 9000, () -> state(last)[0] == 0);
            Log.i(TAG, "PASS sequential one-shot and auto-stop");
            waitFor("Snoozed signal did not ring again", 68000, () -> main(() -> live(one, true) != null));
            check(System.currentTimeMillis() >= snoozed[1] - 1000, "Early repeat");
            waitFor("Snoozed notification missing",3500,() -> notice(11,0)!=null);
            Shots.icon(target, notice(11,0), "snoozed");
            main(() -> {
                Object current = live(one, true);
                check(current != null && (Boolean)ring.getMethod("dismiss", Context.class, item)
                        .invoke(null, target, current), "Dismiss after snooze failed");
                return null;
            });
            waitFor("Snoozed one-shot still active", 3000, () -> state(one)[0] == 0);
            Shots.report("PASS second live signal after one-minute snooze and final dismiss");
        }
    }

    private PendingIntent swipe() {
        for (var entry : target.getSystemService(NotificationManager.class).getActiveNotifications()) {
            var n = entry.getNotification();
            if (entry.getId()!=10 && n.deleteIntent!=null &&
                    label.contentEquals(n.extras.getCharSequence(Notification.EXTRA_TITLE,""))) return n.deleteIntent;
        }
        return null;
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

    /** Observe the schedule saved by the editor. Do not write a trigger or reschedule here. */
    public static void fromDial(Context app, long due, int selected, java.util.function.Consumer<String> save)
            throws Exception {
        var p = new AlarmProbe(app);
        try {
            check(p.options.edit().putBoolean("alarm_auto_new", true).commit(), "Auto-enable in QA");
            save.accept(p.label);
            long id;
            try (var row = app.getContentResolver().query(ROWS, new String[]{"_id","time_minutes","next_millis","state_id"},
                    "_id>0 AND name=?",new String[]{p.label},null)) {
                check(row != null && row.moveToFirst() && row.getCount() == 1, "Saved QA alarm missing");
                id = row.getLong(0);
                p.ids.add(id);
                check(row.getInt(1) == selected && row.getLong(2) == due && row.getInt(3)==1, "Saved time or deadline");
            }
            var manager = app.getSystemService(AlarmManager.class);
            p.waitFor("Dial time missing from AlarmManager",4000,() -> {
                var next = manager.getNextAlarmClock();
                return next != null && next.getTriggerTime()==due && next.getShowIntent()!=null
                        && APP.equals(next.getShowIntent().getCreatorPackage());
            });
            Shots.report("PASS dial carry to minute of day " + selected + ", saved and registered " + due);
            p.waitFor("No live alarm for saved ID",95000,() -> p.main(() -> p.live(id,true)!=null));
            long delay = System.currentTimeMillis()-due;
            check(delay >= -1000 && delay < 15000, "Delivery delay " + delay);
            p.waitFor("Missing service notification", 3500, () -> p.notice(11,0)!=null);
            Shots.icon(app,p.notice(11,0),"dial ring");
            Shots.report("PASS editor -> AlarmManager -> live saved ID, observed delayMs=" + delay);
            SystemClock.sleep(1300);
            Shots.alarmWindow("classic-dial-ring");
        } finally {
            // Recover only our unique tagged fixture if an earlier assertion interrupted the check.
            if (p.ids.isEmpty()) try (var c = app.getContentResolver().query(ROWS,new String[]{"_id"},
                    "_id>0 AND name=?", new String[]{p.label},null)) {
                if (c!=null && c.moveToFirst()) p.ids.add(c.getLong(0));
            }
            p.cleanup();
        }
    }

    /** Short silent signal with a unique title for capturing only our own SystemUI card. */
    public static void sample(Context context) throws Exception {
        check(context.getSharedPreferences("database",0).getString("custom_folder","").contains("/alarmin-qa3-"),
                "Requires isolated QA profile");
        var p = new AlarmProbe(context);
        try {
            check(p.options.edit().putBoolean("alarm_time_message",true).putBoolean("alarm_skip_upcoming",true)
                    .putInt("alarm_notice_lead",0).putInt("alarm_notice_after",-1).commit(),"Countdown options");
            long due = System.currentTimeMillis() + 12000L;
            long id = p.create(due,false,false,18);
            p.refresh();
            p.waitFor("Expected countdown",3500,() -> p.notice(10,due)!=null);
            Shots.icon(context,p.notice(10,due),"sample upcoming");
            SystemClock.sleep(900);
            Shots.shade(context,p.label);
            p.waitFor("Expected ringing",17500,() -> p.notice(11,0)!=null);
            Shots.icon(context,p.notice(11,0),"sample ring");
            SystemClock.sleep(8500);
            String shell=context.createDeviceProtectedStorageContext().getSharedPreferences("appearance",0)
                    .getBoolean("expressive",false) ? "expressive" : "classic";
            Shots.alarmWindow(shell+"-full");
            p.waitFor("Auto-stop",15000,() -> p.state(id)[0]==0);
        } finally { p.cleanup(); }
    }

    public static void run(Context context, boolean byIntent, Callable<Boolean> click) throws Exception {
        AlarmProbe probe = new AlarmProbe(context);
        probe.verifyEditorValues();
        try (Cursor rows = context.getContentResolver().query(ROWS, new String[]{"_id"},
                "_id>0 AND state_id>0", null, null)) {
            check(rows != null && !rows.moveToFirst(), "Active alarms exist, skipped to protect them");
        }
        try { probe.exercise(byIntent, click); } finally { probe.cleanup(); }
    }
}
