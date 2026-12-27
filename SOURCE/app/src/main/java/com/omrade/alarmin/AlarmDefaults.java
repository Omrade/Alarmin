package com.omrade.alarmin;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.media.RingtoneManager;
import android.net.Uri;
import android.provider.Settings;

import androidx.core.content.IntentCompat;

import com.omrade.alarmin.alarms.AlarmInfo;
import com.omrade.alarmin.alarms.AlarmSoundDocuments;
import com.omrade.alarmin.database.DatabaseProvider;
import com.omrade.alarmin.tables.AlarmsTable.Columns;
import com.omrade.alarmin.tables.AlarmsTable.Constraints;

/** Shortcuts into the current database's existing new-alarm template, shared by both shells. */
public final class AlarmDefaults {
    public final boolean vibration;
    public final int snooze;
    public final String soundLabel;

    private AlarmDefaults(Context c, AlarmInfo alarm) {
        vibration = alarm.getVibrateFlag();
        snooze = alarm.getSnoozeMinutes();
        soundLabel = label(c, alarm);
    }

    public static AlarmDefaults read(Context c) {
        return new AlarmDefaults(c, AlarmInfo.createByDefault(c));
    }

    public static int[] snoozeChoices() {
        int[] values = new int[Constraints.SNOOZE_PARAMS.getProgressMax() + 1];
        for (int i = 0; i < values.length; i++) values[i] = Constraints.SNOOZE_PARAMS.convertProgressToValue(i);
        return values;
    }

    private static String label(Context c, AlarmInfo alarm) {
        if (!alarm.getSoundFlag()) return c.getString(R.string.default_alarm_silent);
        if (alarm.getSoundSourceId() == Constraints.SOUND_SOURCE_FOLDER) return c.getString(R.string.folder);
        String value = alarm.getSoundFileUriString();
        if (value == null || value.isEmpty() || RingtoneManager.isDefault(Uri.parse(value)))
            return c.getString(R.string.by_default);
        try {
            String name = AlarmSoundDocuments.displayName(c, Uri.parse(value));
            if (name != null && !name.isEmpty()) return name;
        } catch (RuntimeException unavailable) {
            // Access to a custom document may have been revoked since it was picked.
        }
        return c.getString(R.string.file);
    }

    public static Intent ringtoneIntent(Context c) {
        AlarmInfo alarm = AlarmInfo.createByDefault(c);
        String saved = alarm.getSoundFileUriString();
        Uri selected = !alarm.getSoundFlag() ? null :
                alarm.getSoundSourceId() == Constraints.SOUND_SOURCE_FILE && saved != null && !saved.isEmpty()
                        ? Uri.parse(saved) : Settings.System.DEFAULT_ALARM_ALERT_URI;
        return new Intent(RingtoneManager.ACTION_RINGTONE_PICKER)
                .putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_ALARM)
                .putExtra(RingtoneManager.EXTRA_RINGTONE_DEFAULT_URI, Settings.System.DEFAULT_ALARM_ALERT_URI)
                .putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
                .putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, true)
                .putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, selected);
    }

    public static boolean hasPicker(Context c) {
        return new Intent(RingtoneManager.ACTION_RINGTONE_PICKER).resolveActivity(c.getPackageManager()) != null;
    }

    public static boolean setSound(Context c, boolean on) {
        return saveTone(c, new Intent().putExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI,
                on ? Settings.System.DEFAULT_ALARM_ALERT_URI : (Uri) null));
    }

    public static boolean saveTone(Context c, Intent result) {
        if (result == null || !result.hasExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI)) return false;
        Uri uri = IntentCompat.getParcelableExtra(result, RingtoneManager.EXTRA_RINGTONE_PICKED_URI, Uri.class);
        ContentValues values = new ContentValues();
        values.put(Columns.SOUND_FLAG, uri != null);
        if (uri != null) {
            values.put(Columns.SOUND_SOURCE_ID, Constraints.SOUND_SOURCE_FILE);
            values.put(Columns.SOUND_FILE_URI, Settings.System.DEFAULT_ALARM_ALERT_URI.equals(uri) ? null : uri.toString());
        }
        return save(c, values);
    }

    public static boolean setVibration(Context c, boolean enabled) {
        ContentValues values = new ContentValues();
        values.put(Columns.VIBRATE_FLAG, enabled);
        return save(c, values);
    }

    public static boolean setSnooze(Context c, int minutes) {
        if (Constraints.SNOOZE_PARAMS.adjustValue(minutes) != minutes) return false;
        ContentValues values = new ContentValues();
        values.put(Columns.SNOOZE_MINUTES, minutes);
        return save(c, values);
    }

    // Write only edited columns. On first use the table supplies the same defaults as AlarmInfo.
    // No read-modify-write of the schedule, custom vibration, volume, folder or repeat fields.
    private static synchronized boolean save(Context c, ContentValues values) {
        ContentResolver resolver = c.getContentResolver();
        Uri uri = DatabaseProvider.CONTENT_URI_ALARMS;
        try {
            if (resolver.update(uri, values, Columns.ID + "=" + Constraints.VALUE_TEMPLATE_ID, null) == 1) return true;
            values.put(Columns.ID, Constraints.VALUE_TEMPLATE_ID);
            return resolver.insert(uri, values) != null;
        } catch (android.database.SQLException | IllegalStateException failure) {
            return false;
        }
    }
}
