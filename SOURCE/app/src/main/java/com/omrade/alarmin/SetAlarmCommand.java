package com.omrade.alarmin;

import android.app.Activity;
import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.ContentValues;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.provider.AlarmClock;
import android.provider.Settings;
import android.util.Log;

import com.omrade.alarmin.alarms.AlarmInfo;
import com.omrade.alarmin.alarms.AlarmReceiver;
import com.omrade.alarmin.alarms.RingControl;
import com.omrade.alarmin.database.DatabaseProvider;

import java.io.IOException;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.regex.Pattern;

/** Only called by the permission-protected command activity after unlock. */
public final class SetAlarmCommand {
    private static final int ONCE = 0, DISPOSABLE = 25, DAILY = 50, WEEKLY = 100;
    private static final int EVERY_DAY = 0x7f;
    private static final Pattern MEDIA_PATH = Pattern.compile(
            "/(?:internal|external|external_primary|[0-9a-fA-F]{4}-[0-9a-fA-F]{4})/audio/media/[0-9]{1,19}");
    private SetAlarmCommand() {}

    /** A positive value identifies a saved row; zero means the user is still editing. */
    public static long set(Activity owner, Intent command) {
        if (!AlarmClock.ACTION_SET_ALARM.equals(command.getAction()) || command.getData() != null) return -1;
        try {
            Bundle extras = command.getExtras();
            if (extras == null) extras = Bundle.EMPTY;
            int hour = option(extras, AlarmClock.EXTRA_HOUR, Integer.class, -1);
            int minute = option(extras, AlarmClock.EXTRA_MINUTES, Integer.class, 0);
            boolean skip = option(extras, AlarmClock.EXTRA_SKIP_UI, Boolean.class, false);
            boolean vibrate = option(extras, AlarmClock.EXTRA_VIBRATE, Boolean.class, true);
            String name = option(extras, AlarmClock.EXTRA_MESSAGE, String.class, "");
            String tone = option(extras, AlarmClock.EXTRA_RINGTONE, String.class, null);
            int days = days(extras);
            if ((extras.containsKey(AlarmClock.EXTRA_HOUR) && (hour < 0 || hour > 23))
                    || minute < 0 || minute > 59 || name.length() > 4096 || name.indexOf('\0') >= 0)
                return -1;

            boolean silent = AlarmClock.VALUE_RINGTONE_SILENT.equals(tone);
            ContentResolver resolver = owner.getContentResolver();
            String soundUri = silent || tone == null ? null : ringtone(resolver, tone);
            boolean immediate = hour >= 0 && skip;
            AlarmInfo info = AlarmInfo.createFor(owner, CustomInfo.ActionKind.ADD, -1L);
            if (info == null) return -1;
            // Each setter also marks the corresponding field for AlarmInfo.getContentValues().
            info.setStateId(1);
            info.setLockFlag(false);
            info.setName(name);
            if (hour >= 0 || extras.containsKey(AlarmClock.EXTRA_MINUTES)) {
                info.setTime(hour >= 0 ? hour : info.getTimeMinutes() / 60, minute);
            }
            info.setStartDateMillisUTC(LocalDate.now().atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli());
            RepeatData schedule = info.getRepeatData();
            schedule.setRepeatId(days == 0 ? ONCE : days == EVERY_DAY ? DAILY : WEEKLY);
            schedule.setEveryweekExcludeMask(schedule.getRepeatId() == WEEKLY
                    ? EVERY_DAY ^ days : schedule.getEveryweekExcludeMask());
            schedule.setEverymonthIncludeMask(schedule.getEverymonthIncludeMask());
            schedule.setScheduleWorkdays(schedule.getScheduleWorkdays());
            schedule.setScheduleHolidays(schedule.getScheduleHolidays());

            // Keep the template's snooze policy, including an explicit "disabled".
            info.setSnoozeMinutes(hasTemplate(resolver) ? info.getSnoozeMinutes() : 10);
            info.setAutostopSeconds(info.getAutostopSeconds());
            info.setVibrateFlag(vibrate);
            info.setVibratePatternText(info.getVibratePatternText());
            info.setVibrateDelaySeconds(info.getVibrateDelaySeconds());
            info.setVoiceFlag(false);
            info.setVoiceText(null);
            info.setSoundFlag(!silent);
            info.setSoundSourceId(1);
            info.setSoundFileUriString(soundUri);
            info.setSoundFolder(null);
            info.setSoundDelaySeconds(info.getSoundDelaySeconds());
            info.setFadeInSeconds(info.getFadeInSeconds());
            info.setVolumePercent(info.getVolumePercent());

            if (!immediate) {
                // Use the same private editor, ADD action and parcel as AlarmInfoActivity.show().
                // Neither the caller's Intent nor the caller's extras cross this boundary.
                Intent editor = new Intent().setClassName(owner, owner.getPackageName() +
                        (UiSettings.expressive(owner) ? ".expressive.ExpressiveMainActivity" : ".alarms.AlarmInfoActivity"));
                editor.putExtra("externalSetAlarm", true);
                editor.putExtra("actionKind", CustomInfo.ActionKind.ADD);
                editor.putExtra(AlarmInfo.INFO_KEY, info);
                owner.startActivity(editor);
                return 0;
            }

            if (!PlatformAlarm.exactAllowed(owner)) {
                // Do not report a silent SET_ALARM success while exact registration is blocked.
                owner.startActivity(RouterActivity.intent(owner, 0));
                return -1;
            }
            long now = System.currentTimeMillis();
            ContentValues values = new ContentValues();
            info.getContentValues(values, now);
            if (info.getNextMillis() <= now || !Integer.valueOf(1).equals(values.getAsInteger("state_id")))
                return -1;
            long existing = reuse(owner, values);
            if (existing < 0) return -1;
            long id = existing;
            if (id == 0) {
                if (days == 0) {
                    // Only a new headless one-shot receives the built-in delete-on-stop repeat type.
                    schedule.setRepeatId(DISPOSABLE);
                    values.clear();
                    info.getContentValues(values, now);
                    RingControl.stampTemporary(values);
                }
                Uri inserted = resolver.insert(DatabaseProvider.CONTENT_URI_ALARMS, values);
                if (inserted == null) return -1;
                id = ContentUris.parseId(inserted);
            }
            AlarmReceiver.updateAll(owner, "SET_ALARM");
            return id;
        } catch (IllegalArgumentException invalid) {
            return -1;
        } catch (RuntimeException failure) {
            // Viewer data may contain unparcelable values. Do not log labels or supplied URIs.
            Log.w("Alarmin", "SET_ALARM failed: " + failure.getClass().getSimpleName());
            return -1;
        }
    }

    private static boolean hasTemplate(ContentResolver resolver) {
        try (Cursor cursor = resolver.query(DatabaseProvider.CONTENT_URI_ALARMS,
                new String[]{"_id"}, "_id=0", null, null)) {
            return cursor != null && cursor.moveToFirst();
        }
    }

    @SuppressWarnings("deprecation") // Bundle.get checks the actual class, including wrong-typed primitive extras.
    private static <T> T option(Bundle bundle, String key, Class<T> type, T fallback) {
        if (!bundle.containsKey(key)) return fallback;
        Object value = bundle.get(key);
        if (!type.isInstance(value)) throw new IllegalArgumentException();
        return type.cast(value);
    }

    private static int days(Bundle extras) {
        ArrayList<?> list = option(extras, AlarmClock.EXTRA_DAYS, ArrayList.class, null);
        int mask = 0;
        if (list != null) {
            if (list.size() > 7) throw new IllegalArgumentException();
            for (Object value : list) {
                if (!(value instanceof Integer)) throw new IllegalArgumentException();
                int day = (Integer) value;
                if (day < Calendar.SUNDAY || day > Calendar.SATURDAY) throw new IllegalArgumentException();
                mask |= 1 << (day - Calendar.SUNDAY);
            }
        }
        return mask;
    }

    /** null is the original player's default alarm tone. Never open a caller-selected file or provider. */
    private static String ringtone(ContentResolver resolver, String text) {
        if (text.length() > 2048 || text.indexOf('\0') >= 0) throw new IllegalArgumentException();
        Uri uri = Uri.parse(text);
        if (Settings.System.DEFAULT_ALARM_ALERT_URI.equals(uri)) return null;
        if (!"content".equals(uri.getScheme()) || !"media".equals(uri.getEncodedAuthority())
                || uri.getFragment() != null || uri.getEncodedPath() == null
                || !MEDIA_PATH.matcher(uri.getEncodedPath()).matches()) throw new IllegalArgumentException();
        // Keep only the audio row. The picker may append title and canonicalization parameters.
        uri = uri.buildUpon().clearQuery().build();
        try {
            String type = resolver.getType(uri);
            if (type == null || !type.startsWith("audio/")) return null;
            try (ParcelFileDescriptor file = resolver.openFileDescriptor(uri, "r")) {
                return file == null ? null : uri.toString();
            }
        } catch (IOException | RuntimeException inaccessible) {
            return null;
        }
    }

    /** Match a single ordinary alarm. Recheck all values atomically before changing only its activation. */
    private static long reuse(Activity owner, ContentValues expected) {
        ContentResolver resolver = owner.getContentResolver();
        StringBuilder where = new StringBuilder("_id>0 AND (state_id=0 OR (state_id=1 AND next_millis=?))");
        ArrayList<String> args = new ArrayList<>();
        args.add(expected.getAsString("next_millis"));
        for (String column : expected.keySet()) {
            // Only keys written by AlarmInfo.getContentValues() are used. User data is always bound.
            if (column.equals("state_id") || column.equals("next_millis")
                    || column.equals("offset_millis_utc_to_local")) continue;
            // Headless one-shots are persisted with repeat_id=25. Only match an
            // already active disposable created by us, never a user's delete-on-stop row.
            if (column.equals("repeat_id") && expected.getAsInteger(column) == ONCE) {
                where.append(" AND (repeat_id=0 OR (repeat_id=25 AND state_id=1))");
                continue;
            }
            where.append(" AND ").append(column);
            if (expected.get(column) == null) {
                where.append(" IS NULL");
            } else {
                where.append("=?");
                args.add(expected.getAsString(column));
            }
        }
        long id;
        int state;
        try (Cursor rows = resolver.query(DatabaseProvider.CONTENT_URI_ALARMS, new String[]{"_id", "state_id", "repeat_id", "insert_datetime"},
                where.toString(), args.toArray(new String[0]), null)) {
            if (rows == null) return -1;
            id = 0;
            state = 0;
            while (rows.moveToNext()) {
                if (rows.getInt(2) == DISPOSABLE && !RingControl.isTemporary(DISPOSABLE, rows.getString(3))) continue;
                if (id > 0) return 0;
                id = rows.getLong(0);
                state = rows.getInt(1);
            }
            if (id == 0) return 0;
        }
        for (RingControl.Item item : RingControl.active(owner)) if (item.id == id) return 0;
        if (state == 1) return id;
        ContentValues enable = new ContentValues();
        enable.put("state_id", 1);
        enable.put("next_millis", expected.getAsLong("next_millis"));
        enable.put("offset_millis_utc_to_local", expected.getAsInteger("offset_millis_utc_to_local"));
        where.append(" AND _id=? AND state_id=0");
        args.add(Long.toString(id));
        return resolver.update(DatabaseProvider.CONTENT_URI_ALARMS, enable, where.toString(),
                args.toArray(new String[0])) == 1 ? id : -1;
    }
}
