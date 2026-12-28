package com.omrade.alarmin;

import android.Manifest;
import android.app.Activity;
import android.app.ActivityManager;
import android.app.AlarmManager;
import android.app.AlertDialog;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.ActivityNotFoundException;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.database.Cursor;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.PowerManager;
import android.os.Build;
import android.os.VibrationAttributes;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.provider.Settings;
import android.util.Log;

import com.omrade.alarmin.alarms.AlarmInfo;
import com.omrade.alarmin.alarms.AlarmReceiver;
import com.omrade.alarmin.alarms.DirectBoot;
import com.omrade.alarmin.database.DatabaseProvider;
import com.omrade.alarmin.database.DatabaseSnapshots;

import java.util.concurrent.ConcurrentHashMap;
import java.util.Map;

/** Android adapter shared by the two shells and the alert service. */
public final class PlatformAlarm {
    private static final String LOG = "AlarminPlatform";
    public static final String WEAR = "alarm_wear_os";
    private static final String RING_CHANNEL = "alarm";
    private static final String STATUS_CHANNEL = "alarmin_alarm_status";
    private static final String DELIVERY_TIME = "scheduled_at";
    private static final String STOP_ACTION = "com.omrade.alarmin.ALARM_ALERT_SERVICE_STOP";
    private static final String STOP_TOKEN = "alarm_stop_token";
    private static final String DELETE_ACTION = "com.omrade.alarmin.ALARM_NOTIFICATION_DISMISSED";
    private static final String DELETE_ALARM_ID = "dismissed_alarm_id";
    private static final String SWIPE_CONTROL = "alarmin_swipe_control";
    private static final String FINISH_ACTION = "com.omrade.alarmin.ALARM_ALERT_ACTIVITY_FINISH";
    private static final int ALERT_NOTIFICATION = 11;
    private static final int UPCOMING_NOTIFICATION = 10;
    private static final String UPCOMING_KEY = "upcoming_key";
    private static final String UPCOMING_HIDDEN = "upcoming_hidden";
    private static final String UPCOMING_MATCH = "upcoming_match";
    // Keep id and time first for findNext(), and name last for showUpcoming().
    private static final String[] UPCOMING_COLUMNS = {
            "_id", "next_millis", "state_id", "repeat_id", "time_minutes", "startdate_millis_utc",
            "everyweek_exclude_mask", "everymonth_include_mask", "schedule_workdays",
            "schedule_holidays", "offset_millis_utc_to_local", "name"
    };

    // Both the receiver and the ringing service run in the default process.
    private static final Map<Long, Long> activeDeliveries = new ConcurrentHashMap<>();
    private static final Map<Long, Long> rejectedDeliveries = new ConcurrentHashMap<>();
    private static final String PUBLISH = "com.omrade.alarmin.PUBLISH_UPCOMING";
    private static final String FINISHED_AT = "notice_end_wall";
    private static final String FINISHED_TICK = "notice_end_tick";
    private static final String FINISHED_BOOT = "notice_end_boot";
    private static long noticeAt;
    private static volatile boolean ringing;
    private static volatile long registeredAlarmTime;
    private static PowerManager.WakeLock handoff;
    private static AudioFocusRequest alarmFocus;
    private static Uri currentStop;
    private static SwipeStop currentSwipe;

    private PlatformAlarm() {}

    /** Call with an active row. A claimed occurrence stays in SQLite until the service completes it. */
    public static boolean isPending(long id, long time) {
        return id > 0 && time > 0 && !Long.valueOf(time).equals(activeDeliveries.get(id))
                && !Long.valueOf(time).equals(rejectedDeliveries.get(id)) && !DirectBoot.ownsOriginal(id, time);
    }

    public static boolean findNext(Cursor cursor) {
        while (cursor.moveToNext()) {
            if (isPending(cursor.getLong(0), cursor.getLong(1))) return true;
        }
        return false;
    }

    public static void setDeliveryTime(Intent intent, long time) {
        intent.putExtra(DELIVERY_TIME, time);
    }

    public static void consumeTimer(Intent intent) {
        long time = intent.getLongExtra(DELIVERY_TIME, 0);
        if (time == registeredAlarmTime && time <= System.currentTimeMillis() + 500) {
            registeredAlarmTime = 0;
        }
    }

    public static boolean claimDelivery(Intent intent, long id, long time, int state) {
        if (state <= 0 || time <= 0 || intent.getLongExtra(DELIVERY_TIME, 0) != time
                || time > System.currentTimeMillis() + 500
                || DirectBoot.ownsOriginal(id, time)
                || Long.valueOf(time).equals(activeDeliveries.get(id))
                || Long.valueOf(time).equals(rejectedDeliveries.get(id))) {
            return false;
        }
        activeDeliveries.put(id, time);
        Log.i(LOG, "Alarm delivered after " + (System.currentTimeMillis() - time) + " ms");
        return true;
    }

    public static long[] coincidentAlarmIds(Context context, Uri alarms, Intent delivery, long primaryId) {
        long due = delivery.getLongExtra(DELIVERY_TIME, 0);
        if (due <= 0 || due > System.currentTimeMillis() + 500) {
            return new long[0];
        }
        try (Cursor cursor = context.getContentResolver().query(alarms, new String[]{"_id"},
                "state_id > 0 AND next_millis = ? AND _id <> ?",
                new String[]{Long.toString(due), Long.toString(primaryId)}, "_id")) {
            if (cursor == null) {
                return new long[0];
            }
            long[] ids = new long[cursor.getCount()];
            for (int i = 0; cursor.moveToNext(); i++) {
                ids[i] = cursor.getLong(0);
            }
            return ids;
        }
    }

    public static void finishDelivery(long id, long time) {
        activeDeliveries.remove(id, time);
    }

    public static boolean isDelivering(long id, long time) {
        return Long.valueOf(time).equals(activeDeliveries.get(id)) || DirectBoot.ownsOriginal(id, time);
    }

    public static void databaseReopened(Context context) {
        context.getSharedPreferences("alarm_registration", Context.MODE_PRIVATE).edit()
                .putString("generation", java.util.UUID.randomUUID().toString()).apply();
        rejectedDeliveries.clear();
        activeDeliveries.clear();
        registeredAlarmTime = 0;
        noticeAt = 0;
    }

    public static String generation(Context context) {
        return context.getSharedPreferences("alarm_registration", Context.MODE_PRIVATE).getString("generation", "");
    }

    /** Reclaim a valid service intent redelivered by Android after process death. */
    public static boolean resumeDelivery(AlarmInfo alarm) {
        long id = alarm.getId(), time = alarm.getNextMillis();
        if (time <= 0 || DirectBoot.ownsOriginal(id, time)) return false;
        Long old = activeDeliveries.putIfAbsent(id, time);
        return old == null || old == time;
    }

    public static boolean sameOccurrence(AlarmInfo first, AlarmInfo second) {
        return first.getId() == second.getId() && first.getNextMillis() == second.getNextMillis()
                && first.isTesting() == second.isTesting();
    }

    public static void releaseClaim(AlarmInfo alarm) {
        if (DirectBoot.isBootAlarm(alarm)) {
            DirectBoot.release(alarm);
        } else if (!alarm.isTesting()) {
            finishDelivery(alarm.getId(), alarm.getNextMillis());
        }
    }

    public static boolean startRinging(Context context, Intent intent) {
        try {
            context.startForegroundService(intent);
            Log.i(LOG, "Ringing service requested");
            return true;
        } catch (IllegalStateException | SecurityException exception) {
            Log.e(LOG, "Could not start alarm playback service", exception);
            return false;
        }
    }

    public static void rejectDelivery(Context context, long id, long time) {
        finishDelivery(id, time);
        rejectedDeliveries.put(id, time);
        releaseHandoff();
        context.getSystemService(NotificationManager.class).notify(13, statusNotification(context)
                .setContentTitle(context.getText(R.string.alarm))
                .setContentText(context.getText(R.string.error) + " · "
                        + android.text.format.DateFormat.getTimeFormat(context).format(new java.util.Date(time)))
                .build());
    }

    public static void schedule(Context context, long time, PendingIntent show, PendingIntent operation) {
        // Android may clamp a newly registered alarm that is already very near. Leave the existing
        // registration intact when a status refresh or the preceding alarm's cleanup runs again.
        if (registeredAlarmTime == time) {
            return;
        }
        AlarmManager manager = context.getSystemService(AlarmManager.class);
        try {
            manager.setAlarmClock(new AlarmManager.AlarmClockInfo(time, show), operation);
            registeredAlarmTime = time;
        } catch (SecurityException exception) {
            registeredAlarmTime = 0;
            Log.e(LOG, "Exact alarm scheduling unavailable", exception);
            // Keep a best-effort delivery while the user is restoring access.
            manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, time, operation);
        }
    }

    public static boolean exactAllowed(Context context) {
        return Build.VERSION.SDK_INT < 31 || context.getSystemService(AlarmManager.class).canScheduleExactAlarms();
    }

    public static void cancelTimer(Context context, PendingIntent operation) {
        context.getSystemService(AlarmManager.class).cancel(operation);
        registeredAlarmTime = 0;
    }

    public static void holdForService(Context context) {
        if (handoff == null) {
            handoff = context.getSystemService(PowerManager.class)
                    .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Alarmin:receiver-handoff");
            handoff.setReferenceCounted(false);
        }
        handoff.acquire(15_000);
    }

    public static void releaseHandoff() {
        if (handoff != null && handoff.isHeld()) {
            handoff.release();
        }
    }

    public static void sendInternal(Context context, Intent intent) {
        context.sendBroadcast(intent.setPackage(context.getPackageName()));
    }

    public static float volumeScale(int percent) {
        return Math.max(0, Math.min(percent, 100)) / 100f;
    }

    public static void requestNotifications(Activity activity) {
        var prefs = activity.getSharedPreferences("alarmin_platform", Context.MODE_PRIVATE);
        boolean russian = "ru".equals(activity.getResources().getConfiguration().getLocales().get(0).getLanguage());
        var applicationUri = Uri.fromParts("package", activity.getPackageName(), null);
        if (!exactAllowed(activity)) {
            if (!prefs.getBoolean("exact_alarm_warning_shown", false)) {
                prefs.edit().putBoolean("exact_alarm_warning_shown", true).apply();
                showPermissionSettings(activity, russian
                        ? "Android заблокировал точное расписание. Проверьте разрешения Alarmin."
                        : "Android blocked exact alarms. Check the permissions for Alarmin.",
                        new Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, applicationUri));
            }
            return;
        }
        if (prefs.getBoolean("exact_alarm_warning_shown", false)) {
            prefs.edit().remove("exact_alarm_warning_shown").apply();
            AlarmReceiver.updateAll(activity, "Exact alarm access restored");
        }
        if (Build.VERSION.SDK_INT >= 33 && activity.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            if (!prefs.getBoolean("notification_prompt_shown", false)) {
                prefs.edit().putBoolean("notification_prompt_shown", true).apply();
                activity.requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 8301);
            } else if (!prefs.getBoolean("notification_warning_shown", false)) {
                prefs.edit().putBoolean("notification_warning_shown", true).apply();
                showPermissionSettings(activity, russian
                        ? "Уведомления отключены. Android может скрыть окно остановки и напоминания."
                        : "Notifications are off. Android may hide the alarm screen and reminders.",
                        new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                .putExtra(Settings.EXTRA_APP_PACKAGE, activity.getPackageName()));
            }
            return;
        }
        if (prefs.getBoolean("notification_warning_shown", false)) {
            prefs.edit().remove("notification_warning_shown").apply();
        }
        if (DatabaseSnapshots.wakeEnabled(activity) && Build.VERSION.SDK_INT >= 34
                && !activity.getSystemService(NotificationManager.class).canUseFullScreenIntent()) {
            if (!prefs.getBoolean("full_screen_prompt_shown", false)) {
                prefs.edit().putBoolean("full_screen_prompt_shown", true).apply();
                showPermissionSettings(activity, russian
                        ? "Разрешите полноэкранные уведомления, чтобы открывать окно будильника на заблокированном экране."
                        : "Allow full-screen notifications to show the alarm on the lock screen.",
                        new Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, applicationUri));
            }
        } else if (prefs.getBoolean("full_screen_prompt_shown", false)) {
            prefs.edit().remove("full_screen_prompt_shown").apply();
        }
    }

    private static void showPermissionSettings(Activity activity, String message, Intent settings) {
        new AlertDialog.Builder(activity).setMessage(message)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(android.R.string.ok, (dialog, button) -> {
                    try {
                        activity.startActivity(settings);
                    } catch (ActivityNotFoundException exception) {
                        Log.w(LOG, "Alarm settings screen unavailable", exception);
                    }
                }).show();
    }

    private static Cursor upcomingRows(Context context) {
        return context.getContentResolver().query(DatabaseProvider.CONTENT_URI_ALARMS,
                UPCOMING_COLUMNS, "_id>0 AND state_id>0", null, "next_millis,_id");
    }

    // The preference file itself belongs to one working database. Neither the
    // path nor any alarm data is exposed in the immutable PendingIntent.
    private static String upcomingMatch(Context context, Cursor cursor, boolean skip) {
        int boot = Settings.Global.getInt(context.getContentResolver(), Settings.Global.BOOT_COUNT, 0);
        var match = new StringBuilder().append(boot).append(':').append(skip).append(':')
                .append(java.time.ZoneId.systemDefault().getId());
        if (skip) {
            try {
                match.append(':').append(context.getPackageManager()
                        .getPackageInfo(context.getPackageName(), 0).lastUpdateTime);
            } catch (PackageManager.NameNotFoundException impossible) {
                throw new IllegalStateException(impossible);
            }
        }
        for (int i = 0; i < UPCOMING_COLUMNS.length - 1; i++) match.append(':').append(cursor.getString(i));
        return match.toString();
    }

    /** Revoke the current database's capability before changing working copies. */
    public static synchronized void invalidateUpcoming(Context context) {
        var prefs = DatabaseSnapshots.notificationPreferences(context);
        if (prefs.contains(UPCOMING_KEY)) prefs.edit().remove(UPCOMING_KEY).apply();
        try {
            cancelPublication(context);
            context.getSystemService(NotificationManager.class).cancel(UPCOMING_NOTIFICATION);
        } catch (RuntimeException error) {
            Log.w(LOG, "Could not clear previous information row", error);
        }
    }

    // Called after the last item has been stopped and resources released. A subsequent
    // onDestroy is harmless. A claim arriving during the handoff keeps the gate closed.
    public static synchronized void queueFinished(Context context) {
        if (!ringing || !activeDeliveries.isEmpty()) return;
        ringing = false;
        try {
            if (!DirectBoot.unlocked(context)) return;
            var prefs = DatabaseSnapshots.notificationPreferences(context);
            if (!prefs.getBoolean("alarm_time_message", false)) return;
            prefs.edit().putLong(FINISHED_AT, System.currentTimeMillis())
                    .putLong(FINISHED_TICK, android.os.SystemClock.elapsedRealtime())
                    .putInt(FINISHED_BOOT, bootNumber(context)).apply();
            if (prefs.getInt("alarm_notice_after", -1) >= 0) refreshUpcoming(context);
        } catch (RuntimeException error) {
            Log.w(LOG, "Could not refresh after the last alert", error);
        }
    }

    private static int bootNumber(Context context) {
        return Settings.Global.getInt(context.getContentResolver(), Settings.Global.BOOT_COUNT, -1);
    }

    private static long publication(Context context, SharedPreferences prefs, long now, long due) {
        int after = prefs.getInt("alarm_notice_after", -1);
        long elapsed = -1;
        if (after > 0 && prefs.contains(FINISHED_AT)) {
            int boot = bootNumber(context);
            elapsed = boot >= 0 && boot == prefs.getInt(FINISHED_BOOT, -1)
                    ? android.os.SystemClock.elapsedRealtime() - prefs.getLong(FINISHED_TICK, 0)
                    : now - prefs.getLong(FINISHED_AT, 0);
        }
        return UpcomingPolicy.publication(now, due, prefs.getInt("alarm_notice_lead", 0), after,
                ringing || !activeDeliveries.isEmpty(), elapsed);
    }

    private static PendingIntent publicationIntent(Context context, int flags) {
        return PendingIntent.getBroadcast(context, 4183,
                new Intent(context, UpcomingReady.class).setAction(PUBLISH),
                PendingIntent.FLAG_IMMUTABLE | flags);
    }

    private static void cancelPublication(Context context) {
        // A cold process may inherit an outstanding alarm. Look it up once.
        if (noticeAt == -1) return;
        PendingIntent old = publicationIntent(context, PendingIntent.FLAG_NO_CREATE);
        if (old != null) {
            context.getSystemService(AlarmManager.class).cancel(old);
            old.cancel();
        }
        noticeAt = -1;
    }

    private static void schedulePublication(Context context, long at) {
        if (noticeAt > 0 && Math.abs(noticeAt - at) <= 10) return;
        AlarmManager alarms = context.getSystemService(AlarmManager.class);
        // One independent event. All databases reuse this identity. There is no
        // row id in the intent and no way to dismiss or change an actual alarm.
        PendingIntent event = publicationIntent(context, 0);
        try {
            alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, event);
        } catch (SecurityException unavailable) {
            alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, event);
        }
        noticeAt = at;
    }

    public static final class UpcomingReady extends BroadcastReceiver {
        @Override public void onReceive(Context context, Intent intent) {
            if (!PUBLISH.equals(intent.getAction()) || !DirectBoot.unlocked(context)) return;
            synchronized (AlarmReceiver.class) {
                synchronized (PlatformAlarm.class) {
                    noticeAt = 0;
                    refreshUpcoming(context);
                }
            }
        }
    }

    /** Re-read the current database and change only the optional information row. */
    public static synchronized void refreshUpcoming(Context context) {
        try {
            if (!DirectBoot.unlocked(context)) return;
            var manager = context.getSystemService(NotificationManager.class);
            var prefs = DatabaseSnapshots.notificationPreferences(context);
            if (prefs.getBoolean("alarm_time_message", false) && manager.areNotificationsEnabled()) {
                try (Cursor cursor = upcomingRows(context)) {
                    if (cursor != null && findNext(cursor) && cursor.getLong(1) > System.currentTimeMillis()) {
                        long at = publication(context, prefs, System.currentTimeMillis(), cursor.getLong(1));
                        if (at == UpcomingPolicy.SHOW) {
                            cancelPublication(context);
                            showUpcoming(context, manager, prefs, cursor);
                        } else {
                            // Programmatic withdrawal never sends the dismissal command.
                            // Revoke its capability first. Retain manual hide for this occurrence.
                            if (prefs.contains(UPCOMING_KEY)) prefs.edit().remove(UPCOMING_KEY).apply();
                            manager.cancel(UPCOMING_NOTIFICATION);
                            if (at > 0) schedulePublication(context, at);
                            else cancelPublication(context);
                        }
                        return;
                    }
                }
            }
            if (prefs.contains(UPCOMING_KEY) || prefs.contains(UPCOMING_MATCH)) {
                prefs.edit().remove(UPCOMING_KEY).remove(UPCOMING_MATCH).remove(UPCOMING_HIDDEN).apply();
            }
            manager.cancel(UPCOMING_NOTIFICATION);
            cancelPublication(context);
        } catch (RuntimeException error) {
            // Informational UI must never interrupt the alarm delivery or widget path.
            Log.w(LOG, "Could not update upcoming alarm notification", error);
        }
    }

    private static void showUpcoming(Context context, NotificationManager manager,
                                     SharedPreferences prefs, Cursor cursor) {
        long time = cursor.getLong(1);
        String name = cursor.getString(UPCOMING_COLUMNS.length - 1);
        boolean skip = DatabaseSnapshots.skipUpcomingEnabled(context);
        String match = upcomingMatch(context, cursor, skip);
        if (!skip && match.equals(prefs.getString(UPCOMING_MATCH, null)) && prefs.getBoolean(UPCOMING_HIDDEN, false)) {
            manager.cancel(UPCOMING_NOTIFICATION);
            return;
        }
        // A newly posted notification never reuses a previous skip command,
        // even if two schedules have the same timestamp or the clock was reset.
        String key = java.util.UUID.randomUUID().toString();
        prefs.edit().putString(UPCOMING_KEY, key).putString(UPCOMING_MATCH, match).remove(UPCOMING_HIDDEN).apply();
        var dismiss = new Intent(context, UpcomingDismissed.class)
                .setData(Uri.fromParts("alarmin-upcoming", key, null));
        var command = PendingIntent.getBroadcast(context, UPCOMING_NOTIFICATION, dismiss, PendingIntent.FLAG_IMMUTABLE);
        var tap = ShowAlarms.pending(context);
        var card = statusNotification(context)
                .setVisibility(Notification.VISIBILITY_PRIVATE)
                .setOnlyAlertOnce(true)
                .setContentTitle(name == null || name.trim().isEmpty() ? context.getText(R.string.alarm) : name)
                .setContentText(Misc.getFriendlyDateAtTimeText(context, time))
                .setContentIntent(tap).setDeleteIntent(command)
                .setWhen(time).setShowWhen(true)
                .setUsesChronometer(true).setChronometerCountDown(true);
        if (skip) {
            boolean ru = "ru".equals(context.getResources().getConfiguration().getLocales().get(0).getLanguage());
            card.addAction(new Notification.Action.Builder(null, ru ? "Пропустить" : "Skip", command).build());
        }
        manager.notify(UPCOMING_NOTIFICATION, card.build());
    }

    /** Card actions select a specific occurrence, which need not be the earliest one. */
    public static boolean skipSelected(Context context, long id, long due) {
        synchronized (AlarmReceiver.class) {
            if (!isPending(id, due)) return false;
            try (Cursor cursor = context.getContentResolver().query(DatabaseProvider.CONTENT_URI_ALARMS,
                    UPCOMING_COLUMNS, "_id=? AND next_millis=? AND lock_flag=0",
                    new String[]{Long.toString(id), Long.toString(due)}, null)) {
                if (cursor == null || !cursor.moveToFirst() || !skipUpcoming(context, cursor, true)) return false;
            } catch (RuntimeException error) {
                Log.w(LOG, "Could not skip the selected occurrence", error);
                return false;
            }
            AlarmReceiver.updateAll(context, "skipSelected");
            return true;
        }
    }

    /** Compare and update just the occurrence selected on a card or notification. */
    private static boolean skipUpcoming(Context context, Cursor cursor, boolean fromCard) {
        long due = cursor.getLong(1);
        int state = cursor.getInt(2);
        int repeat = cursor.getInt(3);
        if (state != 1 && state != 2) return false;
        var change = new ContentValues();
        if (repeat == 0 || repeat == 25) {
            // Even "once, then delete" is retained. The alarm has not rung.
            change.put("state_id", 0);
        } else {
            if (repeat != 50 && repeat != 100 && repeat != 150 && repeat != 200) return false;
            // The same calendar calculation used by AlarmInfo.saveEx. Its lower
            // bound is exclusive. A forced/snoozed occurrence returns to state 1.
            var alarm = new AlarmInfo(cursor);
            alarm.setStateId(1);
            var calculated = new ContentValues();
            alarm.getContentValues(calculated, due);
            if (alarm.getNextMillis() <= due || !Integer.valueOf(1).equals(calculated.getAsInteger("state_id"))) {
                return false;
            }
            change.put("state_id", 1);
            change.put("next_millis", alarm.getNextMillis());
            if (calculated.containsKey("offset_millis_utc_to_local"))
                change.put("offset_millis_utc_to_local", calculated.getAsLong("offset_millis_utc_to_local"));
        }
        // The provider runs this compare-and-set and the normal Direct Boot
        // projection in a single transaction. Its notifyChange refreshes Compose.
        var predicate = new StringBuilder();
        var expected = new String[UPCOMING_COLUMNS.length - 1];
        for (int i = 0; i < expected.length; i++) {
            if (i > 0) predicate.append(" AND ");
            predicate.append(UPCOMING_COLUMNS[i]).append(" IS ?");
            expected[i] = cursor.getString(i);
        }
        if (fromCard) predicate.append(" AND lock_flag=0");
        // claimDelivery accepts up to 500 ms early. Leave that interval to it.
        if (due <= System.currentTimeMillis() + 500) return false;
        return context.getContentResolver().update(DatabaseProvider.CONTENT_URI_ALARMS, change,
                predicate.toString(), expected) == 1;
    }

    // The timer receiver, database activation and this private receiver run on
    // the same main thread. Take scheduler locks in updateAlertTimer's order
    // to also serialize refreshes requested from background settings workers.
    public static final class UpcomingDismissed extends BroadcastReceiver {
        @Override public void onReceive(Context context, Intent intent) {
            Uri data = intent.getData();
            if (data == null || !"alarmin-upcoming".equals(data.getScheme()) || !DirectBoot.unlocked(context)) return;
            synchronized (AlarmReceiver.class) {
                try {
                    synchronized (PlatformAlarm.class) {
                        var prefs = DatabaseSnapshots.notificationPreferences(context);
                        String key = data.getSchemeSpecificPart();
                        if (key == null || !key.equals(prefs.getString(UPCOMING_KEY, null))) return;
                        prefs.edit().remove(UPCOMING_KEY).apply();
                        var manager = context.getSystemService(NotificationManager.class);
                        boolean skip = DatabaseSnapshots.skipUpcomingEnabled(context);
                        try (Cursor cursor = upcomingRows(context)) {
                            if (!prefs.getBoolean("alarm_time_message", false) || !manager.areNotificationsEnabled()
                                    || cursor == null || !findNext(cursor)
                                    || publication(context, prefs, System.currentTimeMillis(), cursor.getLong(1))
                                            != UpcomingPolicy.SHOW
                                    || !upcomingMatch(context, cursor, skip).equals(prefs.getString(UPCOMING_MATCH, null))) {
                                refreshUpcoming(context);
                                return;
                            }
                            if (!skip) {
                                prefs.edit().putBoolean(UPCOMING_HIDDEN, true).apply();
                                manager.cancel(UPCOMING_NOTIFICATION);
                                return;
                            }
                            if (!skipUpcoming(context, cursor, false)) {
                                refreshUpcoming(context);
                                return;
                            }
                        }
                    }
                    AlarmReceiver.updateAll(context, "UpcomingDismissed");
                    Log.i(LOG, "Skipped one upcoming alarm occurrence");
                } catch (RuntimeException error) {
                    Log.w(LOG, "Could not process upcoming alarm command", error);
                    refreshUpcoming(context);
                }
            }
        }
    }

    public static Notification.Builder statusNotification(Context context) {
        var channel = new NotificationChannel(STATUS_CHANNEL, context.getText(R.string.alarm),
                NotificationManager.IMPORTANCE_LOW);
        channel.setShowBadge(false);
        channel.setSound(null, null);
        context.getSystemService(NotificationManager.class).createNotificationChannel(channel);
        return NotificationAppearance.apply(context, new Notification.Builder(context, STATUS_CHANNEL));
    }

    private static void foreground(Service service, int id, Notification.Builder builder, boolean immediate) {
        if (Build.VERSION.SDK_INT >= 31) {
            builder.setForegroundServiceBehavior(immediate ? Notification.FOREGROUND_SERVICE_IMMEDIATE
                    : Notification.FOREGROUND_SERVICE_DEFERRED);
        }
        if (Build.VERSION.SDK_INT >= 29) {
            service.startForeground(id, builder.build(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
        } else {
            service.startForeground(id, builder.build());
        }
    }

    public static void completeRejectedForegroundStart(Service service) {
        var brief = statusNotification(service)
                .setContentTitle(service.getText(R.string.alarm));
        foreground(service, ALERT_NOTIFICATION, brief, false);
    }

    public static void configureAlarmWindow(Activity window) {
        boolean wake = DatabaseSnapshots.wakeEnabled(window);
        if (Build.VERSION.SDK_INT >= 27) {
            window.setShowWhenLocked(true);
            window.setTurnScreenOn(wake);
        } else {
            window.getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED);
            int turnOn = android.view.WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON;
            if (wake) window.getWindow().addFlags(turnOn);
            else window.getWindow().clearFlags(turnOn);
        }
        window.getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if (wake && Build.VERSION.SDK_INT <= 28) wakeLegacyDisplay(window);
        Log.i(LOG, "Alarm window wake=" + wake + " locked="
                + window.getSystemService(android.app.KeyguardManager.class).isKeyguardLocked());
    }

    // On some older devices the alarm window gets focus while the panel stays OFF.
    // Bridge only the first draw. KEEP_SCREEN_ON then follows the window lifecycle.
    @SuppressWarnings("deprecation")
    private static void wakeLegacyDisplay(Activity window) {
        PowerManager power = window.getSystemService(PowerManager.class);
        if (power == null || power.isInteractive()) return;
        try {
            PowerManager.WakeLock screen = power.newWakeLock(
                    PowerManager.SCREEN_BRIGHT_WAKE_LOCK | PowerManager.ACQUIRE_CAUSES_WAKEUP,
                    "Alarmin:alarmDisplay");
            screen.acquire(2_000L);
        } catch (RuntimeException error) {
            Log.w(LOG, "Display wake unavailable", error);
        }
    }

    public static void publishAlert(Service service, Intent alert, String name, boolean preview) {
        if (!preview) ringing = true;
        var channel = new NotificationChannel(RING_CHANNEL, service.getText(R.string.alarm),
                NotificationManager.IMPORTANCE_HIGH);
        channel.setSound(null, null);
        channel.setShowBadge(false);
        service.getSystemService(NotificationManager.class).createNotificationChannel(channel);

        currentStop = Uri.parse("alarmin://dismiss/" + java.util.UUID.randomUUID());
        attachCurrentAlert(alert);
        var show = PendingIntent.getActivity(service, 0, alert,
                PendingIntent.FLAG_CANCEL_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        var stopIntent = new Intent(service, StopReceiver.class).setData(currentStop);
        var stop = PendingIntent.getBroadcast(service, 0, stopIntent,
                PendingIntent.FLAG_IMMUTABLE);
        currentSwipe = preview ? null : SwipeStop.create(service, alert);
        var notification = NotificationAppearance.apply(service, new Notification.Builder(service, RING_CHANNEL))
                .setCategory(Notification.CATEGORY_ALARM)
                .setContentTitle(name)
                .setOngoing(true)
                .setVisibility(Notification.VISIBILITY_PRIVATE)
                .setContentIntent(show)
                .addAction(new Notification.Action.Builder(null, service.getText(android.R.string.cancel), stop).build());
        boolean wake = DatabaseSnapshots.wakeEnabled(service);
        // Android can provide an expanded heads-up notification if full-screen access is denied.
        // A user tap on the content intent always opens the controls.
        if (wake) notification.setFullScreenIntent(show, true);
        if (currentSwipe != null) notification.setDeleteIntent(currentSwipe.delete);
        foreground(service, currentSwipe == null ? ALERT_NOTIFICATION : currentSwipe.notificationId, notification, true);
        try {
            var manager = service.getSystemService(NotificationManager.class);
            var actual = manager.getNotificationChannel(RING_CHANNEL);
            Log.i(LOG, "Ring notification wake=" + wake + " fsi=" +
                    (Build.VERSION.SDK_INT < 34 || manager.canUseFullScreenIntent()) +
                    " importance=" + (actual == null ? -1 : actual.getImportance()));
        } catch (RuntimeException ignored) {
            // A vendor diagnostic failure must not interrupt playback.
        }
        if (!preview) WearAlarm.publish(service, currentStop);
        if (currentSwipe != null) currentSwipe.showControl(service, name, show);

        var process = new ActivityManager.RunningAppProcessInfo();
        ActivityManager.getMyMemoryState(process);
        // On Android 8–9 a heads-up notification can replace the full-screen intent
        // even while the alarm app is visible. Newer systems arbitrate background launches.
        if (preview || (wake && (Build.VERSION.SDK_INT <= 28
                || process.importance == ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND))) {
            try {
                service.startActivity(alert);
            } catch (SecurityException exception) {
                Log.w(LOG, "Alert activity could not be opened from the service", exception);
            }
        }
    }

    public static boolean isCurrentStop(Intent intent) {
        String key = intent.getStringExtra(STOP_TOKEN);
        if (key == null || currentStop == null || !key.equals(currentStop.toString())) return false;
        if (intent.hasExtra(DELETE_ALARM_ID)) {
            if (currentSwipe == null || !currentSwipe.accepted
                    || intent.getLongExtra(DELETE_ALARM_ID, -1) != currentSwipe.alarmId) return false;
            currentSwipe.accepted = false;
            if (!SwipeStop.enabled(currentSwipe.appContext)) return false;
            Log.i(LOG, "Stopping current alarm after notification deleteIntent");
        }
        return true;
    }

    public static void attachCurrentAlert(Intent intent) {
        if (currentStop != null) intent.putExtra(STOP_TOKEN, currentStop.toString());
    }

    public static void attachScreenToken(Context context, Intent command) {
        if (context instanceof Activity) {
            command.putExtra(STOP_TOKEN, ((Activity) context).getIntent().getStringExtra(STOP_TOKEN));
        }
    }

    // Both settings screens persist changes on a worker. Queue identity belongs to the main thread.
    public static void refreshWear(Context context) {
        Context app = context.getApplicationContext();
        new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> {
            WearAlarm.refresh(app, currentStop);
            if (currentSwipe != null) currentSwipe.refreshLocalOnly(app);
        });
    }

    public static void finishAlertActivity(Context context) {
        Uri key = currentStop;
        currentStop = null;
        SwipeStop swipe = currentSwipe;
        currentSwipe = null;
        WearAlarm.clear(context);
        if (swipe != null) swipe.clear(context);
        if (key != null) sendInternal(context, new Intent(FINISH_ACTION).putExtra(STOP_TOKEN, key.toString()));
    }

    public static boolean belongsToScreen(Activity activity, Intent command) {
        String key = command.getStringExtra(STOP_TOKEN);
        return key != null && key.equals(activity.getIntent().getStringExtra(STOP_TOKEN));
    }

    public static AudioAttributes audioAttributes() {
        return new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ALARM)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build();
    }

    public static void requestAudioFocus(Context service) {
        if (alarmFocus != null) return;
        AudioManager audio = service.getSystemService(AudioManager.class);
        if (audio == null) return;
        var request = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                .setAudioAttributes(audioAttributes()).build();
        try {
            if (audio.requestAudioFocus(request) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
                alarmFocus = request;
            }
        } catch (IllegalArgumentException | SecurityException exception) {
            Log.w(LOG, "Could not request alarm focus", exception);
        }
    }

    public static void releaseAudioFocus(Context service) {
        AudioFocusRequest request = alarmFocus;
        alarmFocus = null;
        if (request == null) return;
        AudioManager audio = service.getSystemService(AudioManager.class);
        if (audio != null) audio.abandonAudioFocusRequest(request);
    }

    public static MediaPlayer createPlayer(Context context, Uri uri) {
        MediaPlayer player = MediaPlayer.create(context, uri, null, audioAttributes(), 0);
        if (player == null && Settings.System.DEFAULT_ALARM_ALERT_URI.equals(uri)) {
            player = MediaPlayer.create(context, Settings.System.DEFAULT_RINGTONE_URI, null, audioAttributes(), 0);
        }
        return player;
    }

    public static void vibrate(Vibrator vibrator, long[] pattern, long[] fallback) {
        if (vibrator == null || !vibrator.hasVibrator()) {
            return;
        }
        try {
            vibrateAlarm(vibrator, VibrationEffect.createWaveform(pattern, 0));
        } catch (IllegalArgumentException exception) {
            vibrateAlarm(vibrator, VibrationEffect.createWaveform(fallback, 0));
        }
    }

    static void vibrateAlarm(Vibrator vibrator, VibrationEffect effect) {
        if (Build.VERSION.SDK_INT >= 33) {
            vibrator.vibrate(effect, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_ALARM));
        } else {
            vibrator.vibrate(effect, audioAttributes());
        }
    }

    // Managed on the service/receiver main thread. The same one-shot operation belongs to
    // both notifications, and the normal service receiver rechecks the occurrence token.
    private static final class SwipeStop {
        // Distinct SystemUI keys keep a delayed dismissal from targeting the next queue entry.
        private static int nextId = 0x40000000 | ((int) android.os.SystemClock.elapsedRealtime() & 0x1fffffff);
        final int notificationId = nextId++;
        final int controlId = nextId++;
        final long alarmId;
        final Context appContext;
        final PendingIntent delete;
        boolean accepted;

        private SwipeStop(Context context, long id) {
            alarmId = id;
            appContext = context.getApplicationContext();
            Intent dismissed = new Intent(context, StopReceiver.class)
                    .setAction(DELETE_ACTION).setData(currentStop).putExtra(DELETE_ALARM_ID, id)
                    .addFlags(Intent.FLAG_RECEIVER_FOREGROUND);
            delete = PendingIntent.getBroadcast(context, notificationId, dismissed,
                    PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_ONE_SHOT);
        }

        static boolean enabled(Context context) {
            try {
                return DirectBoot.unlocked(context) && DatabaseSnapshots.notificationPreferences(context)
                        .getBoolean("alarm_swipe_to_stop", false);
            } catch (RuntimeException error) {
                Log.w(LOG, "Swipe preference unavailable, keeping standard alarm controls", error);
                return false;
            }
        }

        static SwipeStop create(Context context, Intent alert) {
            if (!enabled(context)) return null;
            try {
                AlarmInfo alarm = alert.getParcelableExtra(AlarmInfo.INFO_KEY);
                if (alarm == null || alarm.isTesting() || DirectBoot.isBootAlarm(alarm)) return null;
                return new SwipeStop(context, alarm.getId());
            } catch (RuntimeException error) {
                Log.w(LOG, "Could not enable swipe for this alarm", error);
                return null;
            }
        }

        void showControl(Context context, String name, PendingIntent show) {
            // Android can force NO_CLEAR on a foreground notification. Wear OS does not
            // normally bridge ongoing or non-clearable notifications.
            try {
                NotificationManager manager = context.getSystemService(NotificationManager.class);
                if (!manager.areNotificationsEnabled()) return;
                for (var item : manager.getActiveNotifications()) {
                    if (SWIPE_CONTROL.equals(item.getTag()) && item.getId() != controlId) {
                        manager.cancel(SWIPE_CONTROL, item.getId()); // Orphan after a process restart.
                    }
                }
                boolean ru = "ru".equals(context.getResources().getConfiguration().getLocales().get(0).getLanguage());
                manager.notify(SWIPE_CONTROL, controlId, statusNotification(context)
                        .setCategory(Notification.CATEGORY_ALARM)
                        .setLocalOnly(WearAlarm.posted())
                        .setContentTitle(name).setContentText(ru ? "Смахните, чтобы остановить сигнал" : "Swipe to stop alarm")
                        .setVisibility(Notification.VISIBILITY_PRIVATE)
                        .setContentIntent(show).setDeleteIntent(delete).build());
            } catch (RuntimeException error) {
                Log.w(LOG, "Optional swipe control unavailable", error);
            }
        }

        // While the watch has its own actions, keep the separate swipe target on the phone.
        // Only update a still-visible card. Reposting a dismissed card could race StopReceiver.
        void refreshLocalOnly(Context context) {
            try {
                var manager = context.getSystemService(NotificationManager.class);
                for (var entry : manager.getActiveNotifications()) {
                    if (entry.getId() != controlId || !SWIPE_CONTROL.equals(entry.getTag())) continue;
                    Notification control = entry.getNotification();
                    if (((control.flags & Notification.FLAG_LOCAL_ONLY) != 0) != WearAlarm.posted()) {
                        manager.notify(SWIPE_CONTROL, controlId, Notification.Builder.recoverBuilder(context, control)
                                .setLocalOnly(WearAlarm.posted()).setOnlyAlertOnce(true).build());
                    }
                    return;
                }
            } catch (RuntimeException unavailable) {
                Log.w(LOG, "Could not update swipe control routing", unavailable);
            }
        }

        void clear(Context context) {
            try {
                delete.cancel();
                context.getSystemService(NotificationManager.class).cancel(SWIPE_CONTROL, controlId);
            } catch (RuntimeException error) {
                Log.w(LOG, "Could not remove the expired swipe control", error);
            }
        }
    }

    public static final class StopReceiver extends BroadcastReceiver {
        @Override
        public void onReceive(Context context, Intent intent) {
            Uri key = intent.getData();
            if (key == null || !key.equals(currentStop)) return;
            if (WearAlarm.handle(context, intent)) return;
            Intent command = new Intent(STOP_ACTION).putExtra(STOP_TOKEN, key.toString());
            if (DELETE_ACTION.equals(intent.getAction())) {
                SwipeStop swipe = currentSwipe;
                if (swipe == null || swipe.accepted || intent.getLongExtra(DELETE_ALARM_ID, -1) != swipe.alarmId
                        || !SwipeStop.enabled(context)) return;
                swipe.accepted = true;
                command.putExtra(DELETE_ALARM_ID, swipe.alarmId);
            } else if (intent.getAction() != null) {
                return;
            }
            sendInternal(context, command);
        }
    }
}
