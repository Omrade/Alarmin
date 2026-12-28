package com.omrade.alarmin.alarms;

import android.content.ContentProviderClient;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.net.Uri;
import android.os.Looper;
import android.util.Log;
import com.omrade.alarmin.alarms.AlarmAlertService.AlertInfo;
import com.omrade.alarmin.alarms.AlarmAlertService.StopEvent;
import com.omrade.alarmin.database.DatabaseProvider;
import com.omrade.alarmin.ScheduleCalendar;

import java.lang.ref.WeakReference;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.ResolverStyle;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/** Main-thread access to the actual in-process alert queue. No new IPC endpoint. */
public final class RingControl {
    private RingControl() {}

    private static final String LOG = "AlarminRing";
    private static final Uri ALARMS = Uri.parse("content://com.omrade.alarmin.DatabaseProvider/alarms");
    private static final String OCCURRENCE = "_id=? AND next_millis=? AND state_id IN (1,2)";
    private static final String[] FIELDS = {"name", "insert_datetime", "snooze_minutes", "repeat_id"};
    private static WeakReference<AlarmAlertService> owner = new WeakReference<>(null);
    private static WeakReference<SQLiteDatabase> store = new WeakReference<>(null);

    // Native repeat 25 already survives snooze and deletes itself on final stop,
    // including the existing Direct Boot reconciliation path. The earlier UI
    // also supports 25, so its value alone must not trigger deletion on cancel.
    // 4177 specifies DEFAULT datetime('now','localtime') with whole seconds.
    // Give only a NEW skip-UI disposable row a canonical UTC insertion time
    // (nine fractional places, millisecond precision, explicit numeric offset).
    // insert_datetime is not used in scheduling or copied by the native editor.
    private static final class Stamp {
        static final DateTimeFormatter UTC = DateTimeFormatter
                .ofPattern("uuuu-MM-dd'T'HH:mm:ss.SSSSSSSSSxxx", Locale.ROOT)
                .withResolverStyle(ResolverStyle.STRICT).withZone(ZoneOffset.UTC);
    }

    public static void stampTemporary(ContentValues values) {
        values.put("insert_datetime", Stamp.UTC.format(Instant.ofEpochMilli(System.currentTimeMillis())));
    }

    public static boolean isTemporary(int repeat, String inserted) {
        if (repeat != 25 || inserted == null || inserted.length() != 35
                || !inserted.endsWith("000000+00:00")) return false;
        try {
            return inserted.equals(Stamp.UTC.format(Instant.from(Stamp.UTC.parse(inserted))));
        } catch (DateTimeException invalid) {
            return false;
        }
    }

    /** Called before the original list toggle. Do not intercept ordinary alarms. */
    static boolean cancelTemporary(Context context, AlarmInfo alarm) {
        if (alarm.getId() <= 0 || alarm.getStateId() == 0
                || alarm.getRepeatData().getRepeatId() != 25) return false;
        long id = alarm.getId(), time = alarm.getNextMillis();
        try {
            String stamp;
            try (Cursor row = context.getContentResolver().query(ALARMS, FIELDS, OCCURRENCE,
                    new String[]{Long.toString(id), Long.toString(time)}, null)) {
                if (row == null || !row.moveToFirst()) return true;
                stamp = row.getString(1);
                if (!isTemporary(row.getInt(3), stamp)) return false;
            }
            for (Item item : active(context)) {
                if (item.id == id && item.time == time && stamp.equals(item.inserted)) {
                    dismiss(context, item);
                    return true;
                }
            }
            if (context.getContentResolver().delete(ALARMS,
                    OCCURRENCE + " AND repeat_id=25 AND insert_datetime=?",
                    new String[]{Long.toString(id), Long.toString(time), stamp}) == 1) {
                AlarmReceiver.updateAll(context, "Canceled temporary alarm");
            }
        } catch (RuntimeException unavailable) {
            Log.w(LOG, "Could not cancel temporary alarm", unavailable);
        }
        return true;
    }

    // A provider reopening invalidates all commands for the previous database,
    // even if another working copy contains the same row number and wall time.
    private static SQLiteDatabase database(Context context) {
        if (!DirectBoot.unlocked(context)) return null;
        try (ContentProviderClient client = context.getContentResolver().acquireContentProviderClient(ALARMS)) {
            if (client == null || !(client.getLocalContentProvider() instanceof DatabaseProvider)) return null;
            return ((DatabaseProvider) client.getLocalContentProvider()).getSchedulingDatabase();
        }
    }

    static void attach(AlarmAlertService service, AlarmInfo alarm) {
        if (alarm.isTesting() || DirectBoot.isBootAlarm(alarm) || service.databaseChanged) return;
        try {
            if (owner.get() == service && store.get() != null) return;
            SQLiteDatabase db = database(service);
            if (db == null) return;
            owner = new WeakReference<>(service);
            store = new WeakReference<>(db);
        } catch (RuntimeException unavailable) {
            Log.w(LOG, "Alert not available to external commands", unavailable);
        }
    }

    static void detach(AlarmAlertService service) {
        if (owner.get() == service) {
            owner.clear();
            store.clear();
        }
    }

    public static final class Item {
        public final long id, time;
        public final int autostopSeconds;
        public final String name;
        public final boolean ringing, snoozeAllowed;
        private final AlertInfo entry;
        private final String inserted;
        private final int snoozeMinutes, repeat;

        private Item(AlertInfo entry, boolean head, Cursor row) {
            this.entry = entry;
            AlarmInfo alarm = entry.getAlarmInfo();
            id = alarm.getId();
            time = alarm.getNextMillis();
            autostopSeconds = alarm.getAutostopSeconds();
            name = row.isNull(0) ? "" : row.getString(0);
            inserted = row.getString(1);
            snoozeMinutes = row.getInt(2);
            repeat = row.getInt(3);
            ringing = head;
            snoozeAllowed = head && alarm.isSnoozeValid() && snoozeMinutes > 0;
        }
    }

    private static AlarmAlertService current(Context context) {
        if (Looper.myLooper() != Looper.getMainLooper()) return null;
        AlarmAlertService service = owner.get();
        SQLiteDatabase db = store.get();
        if (service == null || service.databaseChanged || db == null || !db.isOpen()) return null;
        return database(context) == db ? service : null;
    }

    private static Item read(Context context, AlarmAlertService service, AlertInfo entry) {
        AlarmInfo alarm = entry.getAlarmInfo();
        if (alarm.getId() <= 0 || alarm.isTesting() || DirectBoot.isBootAlarm(alarm)) return null;
        try (Cursor row = context.getContentResolver().query(ALARMS, FIELDS, OCCURRENCE,
                new String[]{Long.toString(alarm.getId()), Long.toString(alarm.getNextMillis())}, null)) {
            if (row == null || !row.moveToFirst()) return null;
            return new Item(entry, service.alertQueue.peek() == entry, row);
        }
    }

    public static List<Item> active(Context context) {
        try {
            AlarmAlertService service = current(context);
            if (service == null) return Collections.emptyList();
            List<Item> result = new ArrayList<>();
            for (AlertInfo entry : service.alertQueue) {
                Item item = read(context, service, entry);
                if (item != null) result.add(item);
            }
            return result;
        } catch (RuntimeException unavailable) {
            Log.w(LOG, "No available alert queue", unavailable);
            return Collections.emptyList();
        }
    }

    private static AlarmAlertService resolve(Context context, Item item) {
        if (item == null) return null;
        try {
            AlarmAlertService service = current(context);
            if (service == null || !service.alertQueue.contains(item.entry)) return null;
            Item now = read(context, service, item.entry);
            if (now == null || now.id != item.id || now.time != item.time
                    || !Objects.equals(now.inserted, item.inserted) || !now.name.equals(item.name)
                    || now.repeat != item.repeat || now.snoozeMinutes != item.snoozeMinutes) return null;
            return service;
        } catch (RuntimeException unavailable) {
            Log.w(LOG, "Alert no longer available", unavailable);
            return null;
        }
    }

    public static boolean valid(Context context, Item item) {
        return resolve(context, item) != null;
    }

    public static boolean dismiss(Context context, Item item) {
        AlarmAlertService service = resolve(context, item);
        if (service == null) return false;
        if (service.alertQueue.peek() == item.entry) {
            service.stopSelected(StopEvent.STOP_BUTTON, null, 0);
        } else {
            if (!service.alertQueue.remove(item.entry)) return false;
            service.stopSelected(StopEvent.STOP_BUTTON, item.entry, 0);
        }
        return true;
    }

    /** The caller uses zero for an absent duration. A disabled snooze always wins. */
    public static boolean snooze(Context context, Item item, int minutes) {
        if (item == null || !item.snoozeAllowed || minutes < 0 || minutes > 1440) return false;
        AlarmAlertService service = resolve(context, item);
        if (service == null || service.alertQueue.peek() != item.entry) return false;
        if (minutes == 0) minutes = item.snoozeMinutes;
        if (minutes < 1 || minutes > 1440) return false;
        service.stopSelected(StopEvent.SNOOZE_BUTTON, null, ScheduleCalendar.snoozeAt(System.currentTimeMillis(), minutes));
        return true;
    }
}
