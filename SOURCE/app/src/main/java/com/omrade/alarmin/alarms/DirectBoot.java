package com.omrade.alarmin.alarms;

import android.app.AlarmManager;
import android.app.Activity;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.ContentProvider;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.net.Uri;
import android.os.UserManager;
import android.util.AtomicFile;
import android.util.Log;

import com.omrade.alarmin.PlatformAlarm;
import com.omrade.alarmin.ScheduleCalendar;
import com.omrade.alarmin.AlarmTimezone;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.locks.ReentrantLock;

/** Device protected projection of the next alarm and its playback options. */
public final class DirectBoot {
    public static final int SOUND_PROFILES = 1;
    public static final int SHAKE = 2;
    public static final int FLIP = 4;
    public static final int LONG_PRESS = 8;
    private static final int DEFAULT_OPTIONS = SHAKE | FLIP | LONG_PRESS;
    private static final int FILE_FORMAT = 4;
    private static final long EARLY_TOLERANCE = 500;
    private static final String LOG = "AlarminDirectBoot";
    private static final String TIMER = "com.omrade.alarmin.DIRECT_BOOT_ALARM";
    private static final String EPOCH = "alarm_epoch";
    private static final Uri ALARMS = Uri.parse("content://com.omrade.alarmin.DatabaseProvider/alarms");
    private static final Uri RAW_ALARMS = Uri.parse("content://com.omrade.alarmin.DatabaseProvider/custom/alarms");
    private static final Uri SETTINGS = Uri.parse("content://com.omrade.alarmin.DatabaseProvider/settings");
    private static final String[] ALARM_COLUMNS = {
        "_id", "state_id", "next_millis", "offset_millis_utc_to_local", "startdate_millis_utc",
        "time_minutes", "repeat_id", "everyweek_exclude_mask", "everymonth_include_mask",
        "schedule_workdays", "schedule_holidays", "snooze_minutes", "autostop_seconds",
        "sound_flag", "sound_delay_seconds", "volume_percent", "fade_in_seconds",
        "vibrate_flag", "vibrate_delay_seconds"
    };
    private static final String ACTIVE_ROWS = "_id>0 AND state_id>0 AND next_millis>0";
    private static final String[] OPTION_COLUMNS = {"use_device_sound_profiles", "alarm_shake_to_stop",
            "alarm_flip_to_stop", "alarm_long_click_to_stop"};

    // Components and the database provider all run in the default process.
    private static final ReentrantLock lock = new ReentrantLock();
    private static final ThreadLocal<Boolean> applying = new ThreadLocal<>();
    private static final ThreadLocal<Change> currentChange = new ThreadLocal<>();
    private static final Map<Long, Long> active = new HashMap<>();
    private static final Map<Long, Long> rejected = new HashMap<>();
    private static long registeredEpoch;

    private DirectBoot() {}

    public static boolean unlocked(Context context) {
        return context.getSystemService(UserManager.class).isUserUnlocked();
    }

    public static boolean isBootAlarm(AlarmInfo alarm) {
        return alarm != null && alarm.getId() < Long.MIN_VALUE / 2;
    }

    public static boolean ownsOriginal(long id, long epoch) {
        lock.lock();
        try {
            return Long.valueOf(epoch).equals(active.get(id));
        } finally {
            lock.unlock();
        }
    }

    /** A redelivered service intent may recreate an in-flight alarm after process death. */
    public static boolean trackStart(Context context, AlarmInfo alarm) {
        if (!isBootAlarm(alarm)) return true;
        lock.lock();
        try {
            long id = alarm.getId() & Long.MAX_VALUE;
            long time = alarm.getNextMillis();
            Snapshot state = read(context);
            if (!state.valid || state.rows.stream().noneMatch(row -> row.id == id && row.epoch == time && row.state > 0)) {
                active.remove(id, time);
                return false;
            }
            active.put(id, time);
            return true;
        } finally {
            lock.unlock();
        }
    }

    public static void release(AlarmInfo alarm) {
        if (!isBootAlarm(alarm)) return;
        lock.lock();
        try {
            active.remove(alarm.getId() & Long.MAX_VALUE, alarm.getNextMillis());
        } finally {
            lock.unlock();
        }
    }

    public static void presented(Context context, AlarmInfo alarm) {
        if (!isBootAlarm(alarm)) return;
        lock.lock();
        try {
            long id = alarm.getId() & Long.MAX_VALUE;
            long epoch = alarm.getNextMillis();
            Snapshot state = read(context);
            for (Entry entry : state.rows) {
                if (entry.id == id && entry.epoch == epoch && entry.presented != epoch) {
                    entry.presented = epoch;
                    write(context, state);
                    break;
                }
            }
        } catch (RuntimeException exception) {
            Log.e(LOG, "Could not record Direct Boot presentation", exception);
        } finally {
            lock.unlock();
        }
    }

    public static void screenResumed(Activity activity) {
        Intent intent = activity.getIntent();
        if (PlatformAlarm.isCurrentStop(intent)) {
            presented(activity, intent.getParcelableExtra(AlarmInfo.INFO_KEY));
        }
    }

    public static int options(Context context) {
        lock.lock();
        try {
            return read(context).options;
        } finally {
            lock.unlock();
        }
    }

    public static boolean longPress(Context context, AlarmInfo alarm) {
        if (isBootAlarm(alarm) || !unlocked(context)) {
            return (options(context) & LONG_PRESS) != 0;
        }
        return (readOptions(context.getContentResolver()) & LONG_PRESS) != 0;
    }

    public static boolean longPressFor(Activity activity) {
        return longPress(activity, activity.getIntent().getParcelableExtra(AlarmInfo.INFO_KEY));
    }

    /** Called before a relevant provider write, including the legacy raw alarm URI. */
    public static boolean beginWrite(ContentProvider provider, Uri uri) {
        if (Boolean.TRUE.equals(applying.get()) || lock.isHeldByCurrentThread()) return false;
        String table = uri.getLastPathSegment();
        if (!"alarms".equals(table) && !"settings".equals(table) && !"timezone_changed".equals(table)) {
            return false;
        }
        beginChange(provider.getContext(), true);
        return true;
    }

    private static Change beginChange(Context context, boolean providerTransaction) {
        lock.lock();
        try {
            Change change = new Change(read(context), providerTransaction);
            currentChange.set(change);
            return change;
        } catch (RuntimeException exception) {
            lock.unlock();
            throw exception;
        }
    }

    /** Invoked with the actual CE write transaction still open on this SQLite connection. */
    public static void beforeCommit(ContentProvider provider, SQLiteDatabase database) {
        Change change = currentChange.get();
        if (change == null || !change.providerTransaction) return;
        if (!database.inTransaction()) throw new IllegalStateException("Projection requires a transaction");
        stage(provider.getContext(), change.before, project(database, change.before), false);
    }

    /**
     * The selected database is switched by a separate preferences commit. Read the
     * already validated replacement before that commit so unchanged records survive it.
     */
    public static void beginDatabaseChange(Context context, boolean custom, String folder) {
        Change change = beginChange(context, false);
        try {
            File candidate = custom ? new File(folder, "alarmin.db") : context.getDatabasePath("alarmin.db");
            Snapshot after = new Snapshot();
            if (candidate.isFile()) {
                try (SQLiteDatabase database = SQLiteDatabase.openDatabase(candidate.getPath(), null,
                        SQLiteDatabase.OPEN_READONLY)) {
                    after = project(database, new Snapshot());
                    rebaseSnapshot(after, change.zone);
                } catch (RuntimeException unavailable) {
                    Log.w(LOG, "Could not read replacement projection", unavailable);
                }
            }
            stage(context, change.before, after, true);
        } catch (RuntimeException failure) {
            abandonChange();
            throw failure;
        }
    }

    private static void stage(Context context, Snapshot before, Snapshot after, boolean rebaseOnUnlock) {
        if ((!before.valid && !rebaseOnUnlock) || (before.valid && after.valid && equivalent(before, after))) return;
        Snapshot common = new Snapshot();
        common.valid = true;
        common.pending = true;
        common.rebaseOnUnlock = rebaseOnUnlock || before.rebaseOnUnlock;
        // Keep only shared gesture flags and require long press if either version does.
        common.options = before.options & after.options;
        common.options |= (before.options | after.options) & LONG_PRESS;
        Map<Long, Entry> proposed = rowsById(after);
        for (Entry entry : before.rows) {
            if (before.valid && entry.matches(proposed.get(entry.id))) common.rows.add(entry);
        }
        write(context, common);
    }

    private static boolean equivalent(Snapshot before, Snapshot after) {
        if (before.options != after.options || before.rows.size() != after.rows.size()) return false;
        Map<Long, Entry> proposed = rowsById(after);
        return before.rows.stream().allMatch(row -> row.matches(proposed.get(row.id)));
    }

    private static Map<Long, Entry> rowsById(Snapshot snapshot) {
        Map<Long, Entry> byId = new HashMap<>();
        for (Entry row : snapshot.rows) byId.put(row.id, row);
        return byId;
    }

    public static void endWrite(ContentProvider provider, boolean guarded) {
        if (guarded) endChange(provider.getContext(), false);
    }

    public static void abandonChange() {
        currentChange.remove();
        lock.unlock();
    }

    public static void endChange(Context context, boolean replaced) {
        try {
            Snapshot previous = read(context);
            Change change = currentChange.get();
            Snapshot outcomes = replaced ? new Snapshot() : change.before;
            if (replaced) {
                active.clear();
                rejected.clear();
            } else if (change.providerTransaction && change.before.rebaseOnUnlock) {
                AlarmTimezone.rebase(context, change.zone);
            }
            Snapshot committed = project(context, outcomes);
            if (!previous.valid || previous.pending || !equivalent(previous, committed)) write(context, committed);
        } catch (RuntimeException exception) {
            // The staged intersection remains safe for both outcomes of the CE write.
            Log.e(LOG, "Could not publish alarm projection", exception);
        } finally {
            abandonChange();
        }
    }

    public static void prepareUnlocked(Context context) {
        if (!unlocked(context) || lock.isHeldByCurrentThread()) return;
        lock.lock();
        try {
            cancelLocked(context);
            registeredEpoch = 0;
            Snapshot previous = read(context);
            long now = System.currentTimeMillis();
            for (Entry entry : previous.rows) {
                if (entry.state > 0 && entry.presented == entry.epoch
                        && !Long.valueOf(entry.epoch).equals(active.get(entry.id))) {
                    advance(entry, now, false);
                }
            }
            boolean applyOutcomes = previous.rows.stream().anyMatch(Entry::changed);
            if (applyOutcomes) {
                ContentResolver resolver = context.getContentResolver();
                applying.set(true);
                try {
                    for (Entry entry : previous.rows) {
                        if (!entry.changed()) continue;
                        String[] where = {Long.toString(entry.id), Long.toString(entry.sourceEpoch),
                                Integer.toString(entry.sourceState)};
                        String compare = "_id=? AND next_millis=? AND state_id=?";
                        if (entry.state < 0) {
                            resolver.delete(RAW_ALARMS, compare, where);
                        } else {
                            var values = new ContentValues();
                            values.put("state_id", entry.state);
                            values.put("next_millis", entry.epoch);
                            values.put("offset_millis_utc_to_local", entry.offset);
                            resolver.update(RAW_ALARMS, values, compare, where);
                        }
                    }
                } finally {
                    applying.remove();
                }
                resolver.notifyChange(ALARMS, null, false);
            }
            if (previous.rebaseOnUnlock) AlarmTimezone.rebase(context, ZoneId.systemDefault());
            if (applyOutcomes || !previous.valid || previous.pending) {
                write(context, project(context, applyOutcomes ? new Snapshot() : previous));
            }
        } catch (RuntimeException exception) {
            Log.e(LOG, "Could not reconcile alarm projection", exception);
        } finally {
            lock.unlock();
        }
    }

    public static void timezoneChanged(Context context) {
        prepareUnlocked(context);
        Change change = beginChange(context, false);
        try {
            Snapshot proposed = project(context, change.before);
            rebaseSnapshot(proposed, change.zone);
            stage(context, change.before, proposed, true);
            AlarmTimezone.rebase(context, change.zone);
        } finally {
            endChange(context, false);
        }
    }

    public static void rebaseAfterDatabaseChange(Context context) {
        AlarmTimezone.rebase(context, currentChange.get().zone);
    }

    private static void rebaseSnapshot(Snapshot snapshot, ZoneId zone) {
        for (Entry entry : snapshot.rows) {
            if (entry.state != 1) continue;
            entry.epoch = ScheduleCalendar.rebaseAlarm(entry.epoch, entry.offset, entry.minute, zone);
            entry.offset = offset(entry.epoch, zone);
        }
    }

    public static void finish(Context context, AlarmInfo alarm, boolean snooze) {
        long id = alarm.getId() & Long.MAX_VALUE;
        lock.lock();
        try {
            active.remove(id, alarm.getNextMillis());
            Snapshot snapshot = read(context);
            Entry entry = snapshot.rows.stream().filter(row -> row.id == id && row.epoch == alarm.getNextMillis())
                    .findFirst().orElse(null);
            if (entry != null) {
                advance(entry, System.currentTimeMillis(), snooze);
                write(context, snapshot);
            }
            if (!unlocked(context)) scheduleLocked(context, snapshot);
        } catch (RuntimeException exception) {
            Log.e(LOG, "Could not record Direct Boot stop", exception);
        } finally {
            lock.unlock();
        }
        Log.i(LOG, "Direct Boot alarm stopped");
        if (unlocked(context)) AlarmReceiver.updateAll(context, "Direct Boot stop");
    }

    private static void advance(Entry entry, long now, boolean snooze) {
        if (snooze && entry.snooze > 0) {
            entry.state = 2;
            entry.epoch = ScheduleCalendar.snoozeAt(now, entry.snooze);
        } else if (entry.repeat == 0 || entry.repeat == 25) {
            entry.state = entry.repeat == 25 ? -1 : 0;
            entry.epoch = 0;
        } else {
            entry.state = 1;
            entry.epoch = ScheduleCalendar.nextAlarm(entry.startDate, entry.minute,
                    Math.max(now, entry.epoch), entry.repeat, entry.weekly, entry.monthly,
                    entry.workdays, entry.restDays);
            if (entry.epoch <= 0) entry.state = 0;
        }
        entry.offset = offset(entry.epoch);
        entry.presented = 0;
    }

    private static Snapshot project(Context context, Snapshot previous) {
        ContentResolver resolver = context.getContentResolver();
        try (Cursor cursor = resolver.query(ALARMS, ALARM_COLUMNS, ACTIVE_ROWS, null, "next_millis,_id")) {
            return project(cursor, readOptions(resolver), previous);
        }
    }

    private static Snapshot project(SQLiteDatabase database, Snapshot previous) {
        try (Cursor cursor = database.query("alarms", ALARM_COLUMNS, ACTIVE_ROWS,
                null, null, null, "next_millis,_id");
             Cursor options = database.query("settings", OPTION_COLUMNS, "_id=1",
                null, null, null, null)) {
            return project(cursor, readOptions(options), previous);
        }
    }

    private static Snapshot project(Cursor cursor, int options, Snapshot previous) {
        Snapshot state = new Snapshot();
        state.options = options;
        Map<Long, Entry> outcomes = new HashMap<>();
        for (Entry entry : previous.rows) {
            if (entry.changed() || entry.presented != 0) outcomes.put(entry.id, entry);
        }
        if (cursor == null) throw new IllegalStateException("Alarm table unavailable");
        while (cursor.moveToNext()) {
            Entry entry = new Entry(cursor);
            Entry pending = outcomes.get(entry.id);
            if (pending != null && pending.sourceEpoch == entry.sourceEpoch
                    && pending.sourceState == entry.sourceState) {
                entry.epoch = pending.epoch;
                entry.state = pending.state;
                entry.offset = pending.offset;
                entry.presented = pending.presented;
            }
            state.rows.add(entry);
        }
        state.valid = true;
        return state;
    }

    private static int readOptions(ContentResolver resolver) {
        try (Cursor cursor = resolver.query(SETTINGS, OPTION_COLUMNS, "_id=1", null, null)) {
            return readOptions(cursor);
        }
    }

    private static int readOptions(Cursor cursor) {
        if (cursor == null || !cursor.moveToFirst()) return DEFAULT_OPTIONS;
        int result = 0;
        for (int i = 0; i < OPTION_COLUMNS.length; i++) {
            if (cursor.getInt(i) != 0) result |= 1 << i;
        }
        return result;
    }

    private static void scheduleLocked(Context context, Snapshot state) {
        AlarmManager manager = context.getSystemService(AlarmManager.class);
        long epoch = state.valid ? state.rows.stream().filter(e -> e.state > 0 && e.epoch > 0
                && !Long.valueOf(e.epoch).equals(active.get(e.id))
                && !Long.valueOf(e.epoch).equals(rejected.get(e.id))).mapToLong(e -> e.epoch).min().orElse(0) : 0;
        if (epoch == registeredEpoch) return;
        if (epoch == 0) {
            cancelLocked(context);
            registeredEpoch = 0;
            return;
        }
        PendingIntent operation = operation(context, epoch);
        PendingIntent show = com.omrade.alarmin.ShowAlarms.pending(context);
        try {
            manager.setAlarmClock(new AlarmManager.AlarmClockInfo(epoch, show), operation);
        } catch (SecurityException unavailable) {
            manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, epoch, operation);
            Log.w(LOG, "Exact alarms unavailable before unlock");
            registeredEpoch = 0;
            return;
        }
        registeredEpoch = epoch;
        Log.i(LOG, "Direct Boot next alarm registered at " + epoch);
    }

    private static void cancelLocked(Context context) {
        PendingIntent existing = PendingIntent.getBroadcast(context, 41,
                new Intent(context, Receiver.class).setAction(TIMER),
                PendingIntent.FLAG_NO_CREATE | PendingIntent.FLAG_IMMUTABLE);
        if (existing != null) context.getSystemService(AlarmManager.class).cancel(existing);
    }

    private static PendingIntent operation(Context context, long epoch) {
        return PendingIntent.getBroadcast(context, 41, new Intent(context, Receiver.class).setAction(TIMER)
                .putExtra(EPOCH, epoch), PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private static int offset(long time) {
        return offset(time, ZoneId.systemDefault());
    }

    private static int offset(long time, ZoneId zone) {
        return time <= 0 ? 0 : zone.getRules().getOffset(Instant.ofEpochMilli(time))
                .getTotalSeconds() * 1_000;
    }

    private static AtomicFile file(Context context) {
        Context storage = context.createDeviceProtectedStorageContext();
        return new AtomicFile(new File(storage.getNoBackupFilesDir(), "alarm-projection.bin"));
    }

    private static Snapshot read(Context context) {
        try (var input = new DataInputStream(file(context).openRead())) {
            int version = input.readInt();
            if (version < 1 || version > FILE_FORMAT) throw new IOException("Unknown projection format");
            var state = new Snapshot();
            state.valid = input.readBoolean();
            if (version >= 3) {
                state.pending = input.readBoolean();
                state.revision = input.readLong();
            }
            if (version >= 4) state.rebaseOnUnlock = input.readBoolean();
            state.options = input.readInt();
            int size = input.readInt();
            if (size < 0 || size > 100_000) throw new IOException("Invalid projection size");
            for (int i = 0; i < size; i++) state.rows.add(new Entry(input, version));
            return state;
        } catch (FileNotFoundException absent) {
            return new Snapshot();
        } catch (IOException error) {
            Log.e(LOG, "Could not read alarm projection", error);
            return new Snapshot();
        }
    }

    private static void write(Context context, Snapshot state) {
        AtomicFile file = file(context);
        FileOutputStream stream = null;
        long revision = ThreadLocalRandom.current().nextLong(1, Long.MAX_VALUE);
        try {
            stream = file.startWrite();
            var output = new DataOutputStream(stream);
            output.writeInt(FILE_FORMAT);
            output.writeBoolean(state.valid);
            output.writeBoolean(state.pending);
            output.writeLong(revision);
            output.writeBoolean(state.rebaseOnUnlock);
            output.writeInt(state.options);
            output.writeInt(state.rows.size());
            for (Entry entry : state.rows) entry.write(output);
            output.flush();
            stream.getFD().sync();
            file.finishWrite(stream);
            stream = null;
            // Some AtomicFile implementations report failed renames only via logcat.
            if (read(context).revision != revision) throw new IOException("Projection revision not committed");
        } catch (IOException error) {
            if (stream != null) file.failWrite(stream);
            throw new IllegalStateException("Could not save alarm projection", error);
        }
    }

    public static final class Receiver extends BroadcastReceiver {
        @Override public void onReceive(Context context, Intent intent) {
            if (unlocked(context)) {
                if (TIMER.equals(intent.getAction())) AlarmReceiver.updateAll(context, "Direct Boot unlock race");
                return;
            }
            lock.lock();
            try {
                Snapshot state = read(context);
                if (TIMER.equals(intent.getAction())) {
                    long epoch = intent.getLongExtra(EPOCH, 0);
                    if (registeredEpoch == epoch) registeredEpoch = 0;
                    if (state.valid && epoch > 0 && epoch <= System.currentTimeMillis() + EARLY_TOLERANCE) {
                        List<Entry> due = state.rows.stream().filter(row -> row.state > 0 && row.epoch == epoch)
                                .sorted(Comparator.comparingLong(row -> row.id)).collect(java.util.stream.Collectors.toList());
                        for (Entry entry : due) {
                            if (Long.valueOf(epoch).equals(active.get(entry.id))
                                    || Long.valueOf(epoch).equals(rejected.get(entry.id))) continue;
                            PlatformAlarm.holdForService(context);
                            if (AlarmAlertService.tryStartAlertExternal(context, entry.toAlarm())) {
                                active.put(entry.id, epoch);
                                Log.i(LOG, "Direct Boot alarm dispatched after " + (System.currentTimeMillis() - epoch) + " ms");
                            } else {
                                PlatformAlarm.releaseHandoff();
                                // Keep later alarms eligible. Leave this occurrence for unlock.
                                rejected.put(entry.id, epoch);
                            }
                        }
                    }
                } else if (state.valid && Intent.ACTION_TIMEZONE_CHANGED.equals(intent.getAction())) {
                    for (Entry entry : state.rows) {
                        if (entry.state == 1 && !Long.valueOf(entry.epoch).equals(active.get(entry.id))) {
                            entry.epoch = ScheduleCalendar.rebaseAlarm(entry.epoch, entry.offset, entry.minute);
                            entry.offset = offset(entry.epoch);
                        }
                    }
                    write(context, state);
                }
                scheduleLocked(context, state);
            } catch (RuntimeException exception) {
                Log.e(LOG, "Direct Boot receiver failed", exception);
            } finally {
                lock.unlock();
            }
        }
    }

    private static final class Snapshot {
        boolean valid;
        boolean pending;
        boolean rebaseOnUnlock;
        long revision;
        int options = DEFAULT_OPTIONS;
        final List<Entry> rows = new ArrayList<>();
    }

    private static final class Change {
        final Snapshot before;
        final boolean providerTransaction;
        final ZoneId zone = ZoneId.systemDefault();

        Change(Snapshot before, boolean providerTransaction) {
            this.before = before;
            this.providerTransaction = providerTransaction;
        }
    }

    private static final class Entry {
        final long id;
        final int sourceState;
        final long sourceEpoch;
        int state;
        long epoch;
        long presented;
        int offset;
        final long startDate;
        final int minute, repeat, weekly, monthly, workdays, restDays, snooze, autoStop;
        final boolean sound, vibrate;
        final int soundDelay, volume, fade, vibrateDelay;

        Entry(Cursor c) {
            id = c.getLong(0); sourceState = state = c.getInt(1); sourceEpoch = epoch = c.getLong(2);
            offset = c.getInt(3); startDate = c.getLong(4); minute = c.getInt(5);
            repeat = c.getInt(6); weekly = c.getInt(7); monthly = c.getInt(8);
            workdays = c.getInt(9); restDays = c.getInt(10); snooze = c.getInt(11);
            autoStop = c.getInt(12); sound = c.getInt(13) != 0; soundDelay = c.getInt(14);
            volume = c.getInt(15); fade = c.getInt(16); vibrate = c.getInt(17) != 0;
            vibrateDelay = c.getInt(18);
        }

        Entry(DataInputStream d, int version) throws IOException {
            id = d.readLong(); sourceState = d.readInt(); sourceEpoch = d.readLong();
            state = d.readInt(); epoch = d.readLong(); offset = d.readInt();
            startDate = d.readLong(); minute = d.readInt(); repeat = d.readInt();
            weekly = d.readInt(); monthly = d.readInt(); workdays = d.readInt(); restDays = d.readInt();
            snooze = d.readInt(); autoStop = d.readInt(); sound = d.readBoolean();
            soundDelay = d.readInt(); volume = d.readInt(); fade = d.readInt();
            vibrate = d.readBoolean(); vibrateDelay = d.readInt();
            if (version >= 2) presented = d.readLong();
        }

        void write(DataOutputStream d) throws IOException {
            d.writeLong(id); d.writeInt(sourceState); d.writeLong(sourceEpoch);
            d.writeInt(state); d.writeLong(epoch); d.writeInt(offset);
            d.writeLong(startDate); d.writeInt(minute); d.writeInt(repeat);
            d.writeInt(weekly); d.writeInt(monthly); d.writeInt(workdays); d.writeInt(restDays);
            d.writeInt(snooze); d.writeInt(autoStop); d.writeBoolean(sound);
            d.writeInt(soundDelay); d.writeInt(volume); d.writeInt(fade);
            d.writeBoolean(vibrate); d.writeInt(vibrateDelay);
            d.writeLong(presented);
        }

        boolean changed() { return state != sourceState || epoch != sourceEpoch; }

        boolean matches(Entry other) {
            return other != null && id == other.id && sourceState == other.sourceState
                    && sourceEpoch == other.sourceEpoch && state == other.state && epoch == other.epoch
                    && presented == other.presented && offset == other.offset && startDate == other.startDate
                    && minute == other.minute && repeat == other.repeat && weekly == other.weekly
                    && monthly == other.monthly && workdays == other.workdays && restDays == other.restDays
                    && snooze == other.snooze && autoStop == other.autoStop && sound == other.sound
                    && vibrate == other.vibrate && soundDelay == other.soundDelay && volume == other.volume
                    && fade == other.fade && vibrateDelay == other.vibrateDelay;
        }

        AlarmInfo toAlarm() {
            var alarm = new AlarmInfo();
            alarm.setBootOccurrence(Long.MIN_VALUE | id, epoch);
            alarm.setStateId(state);
            alarm.setSnoozeMinutes(snooze);
            alarm.setAutostopSeconds(autoStop);
            alarm.setSoundFlag(sound);
            alarm.setSoundDelaySeconds(soundDelay);
            alarm.setVolumePercent(volume);
            alarm.setFadeInSeconds(fade);
            alarm.setVibrateFlag(vibrate);
            alarm.setVibrateDelaySeconds(vibrateDelay);
            return alarm;
        }
    }
}
