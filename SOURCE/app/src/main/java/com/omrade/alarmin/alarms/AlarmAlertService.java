package com.omrade.alarmin.alarms;

import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.database.Cursor;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.media.AudioManager;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.Vibrator;
import android.text.TextUtils;
import android.util.Log;

import androidx.core.content.ContextCompat;

import com.omrade.alarmin.AlarmGestures;
import com.omrade.alarmin.AlarmVibrationPattern;
import com.omrade.alarmin.Misc;
import com.omrade.alarmin.PlatformAlarm;
import com.omrade.alarmin.R;
import com.omrade.alarmin.ScheduleCalendar;
import com.omrade.alarmin.Setup;
import com.omrade.alarmin.tables.Tables;

import java.util.ArrayDeque;
import java.util.Queue;

/** One foreground service owns playback, sensors, commands and the ordered queue. */
public class AlarmAlertService extends Service implements Tables.Alarms {
    private static final String LOG = "AlarminAlert";
    static final String EVENT_KEY = "event";
    private static final String MATCH = "_id=? AND next_millis=? AND state_id IN (1,2)";

    public enum StopEvent {
        UNKNOWN, BACK_BUTTON, STOP_BUTTON, SNOOZE_BUTTON, SCREEN_CLICK, AUTOSTOP, SHAKE, FLIP
    }

    static final class AlertInfo {
        private final AlarmInfo alarm;
        private final String generation;
        AlertInfo(AlarmInfo alarm, String generation) {
            this.alarm = alarm;
            this.generation = generation;
        }
        AlarmInfo getAlarmInfo() { return alarm; }

        boolean matchesDatabase(Context context) {
            return DirectBoot.isBootAlarm(alarm) || (DirectBoot.unlocked(context)
                    && PlatformAlarm.generation(context).equals(generation));
        }

        String[] matchingArgs() {
            return new String[]{Long.toString(alarm.getId()), Long.toString(alarm.getNextMillis())};
        }

        AlarmInfo current(Context context) {
            if (!matchesDatabase(context)) return null;
            if (alarm.isTesting() || DirectBoot.isBootAlarm(alarm)) return alarm;
            try (Cursor row = context.getContentResolver().query(TABLE_CONTENT_URI, null, MATCH, matchingArgs(), null)) {
                return row != null && row.moveToFirst() ? new AlarmInfo(row) : null;
            }
        }
    }

    final Queue<AlertInfo> alertQueue = new ArrayDeque<>();
    boolean databaseChanged;
    private final Handler effects = new Handler(Looper.getMainLooper());
    private int latestStartId;
    private PowerManager.WakeLock wakeLock;
    private AlarmSoundPlayer soundPlayer;
    private Vibrator vibrator;
    private SensorListener sensorListener;
    private boolean voiceStarted;
    private boolean foreground;

    private final BroadcastReceiver receiver = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            String action = intent.getAction();
            if (Setup.INTENT_ACTION_ALARM_ALERT_SERVICE_STOP.equals(action)) {
                if (!PlatformAlarm.isCurrentStop(intent)) return;
                Object event = intent.getSerializableExtra(EVENT_KEY);
                stopAlert(event instanceof StopEvent ? (StopEvent) event : StopEvent.STOP_BUTTON);
            } else if (Setup.INTENT_ACTION_ALARM_ALERT_SERVICE_CHECK.equals(action)) {
                AlertInfo head = alertQueue.peek();
                if (head != null) startActivity(getAlertActivityIntent(head.alarm));
            } else if (Setup.INTENT_ACTION_DATABASE_REOPENED.equals(action)) {
                AlertInfo head = alertQueue.peek();
                if (head == null || !head.matchesDatabase(context)) {
                    databaseChanged = true;
                    stopSelfResult(latestStartId);
                }
            }
        }
    };

    @Override public void onCreate() {
        super.onCreate();
        IntentFilter filter = new IntentFilter(Setup.INTENT_ACTION_ALARM_ALERT_SERVICE_STOP);
        filter.addAction(Setup.INTENT_ACTION_ALARM_ALERT_SERVICE_CHECK);
        filter.addAction(Setup.INTENT_ACTION_DATABASE_REOPENED);
        ContextCompat.registerReceiver(this, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED);
    }

    @Override public void onDestroy() {
        unregisterReceiver(receiver);
        RingControl.detach(this);
        for (AlertInfo entry : alertQueue) {
            if (entry.matchesDatabase(this)) PlatformAlarm.releaseClaim(entry.alarm);
        }
        alertQueue.clear();
        relaxResources();
        finishQueue();
        PlatformAlarm.releaseHandoff();
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        latestStartId = startId;
        try {
            AlarmInfo alarm = intent == null ? null : intent.getParcelableExtra(AlarmInfo.INFO_KEY);
            if (alarm == null || databaseChanged) return rejectEmptyStart();
            for (AlertInfo item : alertQueue) {
                if (PlatformAlarm.sameOccurrence(item.alarm, alarm)) return START_NOT_STICKY;
            }
            boolean replay = (flags & START_FLAG_REDELIVERY) != 0;
            if (alarm.isTesting() && (replay || !alertQueue.isEmpty())) return rejectEmptyStart();
            AlertInfo entry = new AlertInfo(alarm, intent.getStringExtra(AlarmReceiver.GENERATION));
            if (!entry.matchesDatabase(this) || !DirectBoot.trackStart(this, alarm)) return rejectEmptyStart();
            if (!alarm.isTesting() && !DirectBoot.isBootAlarm(alarm)) {
                if (entry.current(this) == null || !PlatformAlarm.resumeDelivery(alarm)) {
                    PlatformAlarm.releaseClaim(alarm);
                    AlarmReceiver.updateAll(this, "Obsolete delivery");
                    return rejectEmptyStart();
                }
            }
            // An editor preview may never delay a real alarm.
            if (!alarm.isTesting() && !alertQueue.isEmpty() && alertQueue.element().alarm.isTesting()) {
                alertQueue.remove();
                relaxResources();
            }
            boolean first = alertQueue.isEmpty();
            alertQueue.add(entry);
            RingControl.attach(this, alarm);
            if (first) newAlert();
            if (replay && !DirectBoot.isBootAlarm(alarm)) AlarmReceiver.updateAll(this, "Service redelivery");
            return alarm.isTesting() ? START_NOT_STICKY : START_REDELIVER_INTENT;
        } finally {
            PlatformAlarm.releaseHandoff();
        }
    }

    private int rejectEmptyStart() {
        if (alertQueue.isEmpty()) {
            if (!foreground) PlatformAlarm.completeRejectedForegroundStart(this);
            stopForeground(STOP_FOREGROUND_REMOVE);
            foreground = false;
            stopSelfResult(latestStartId);
        }
        return START_NOT_STICKY;
    }

    public static boolean tryStartAlertExternal(Context context, AlarmInfo alarm) {
        if (alarm == null) return false;
        Intent intent = new Intent(context, AlarmAlertService.class).putExtra(AlarmInfo.INFO_KEY, alarm);
        if (!DirectBoot.isBootAlarm(alarm)) {
            if (!DirectBoot.unlocked(context)) return false;
            intent.putExtra(AlarmReceiver.GENERATION, PlatformAlarm.generation(context));
        }
        return PlatformAlarm.startRinging(context, intent);
    }

    public static void startAlertExternal(Context context, AlarmInfo alarm) {
        tryStartAlertExternal(context, alarm);
    }

    public static void showAlertExternal(Context context) {
        PlatformAlarm.sendInternal(context, new Intent(Setup.INTENT_ACTION_ALARM_ALERT_SERVICE_CHECK));
    }

    public static void stopAlertExternal(Context context, StopEvent event) {
        Intent command = new Intent(Setup.INTENT_ACTION_ALARM_ALERT_SERVICE_STOP).putExtra(EVENT_KEY, event);
        PlatformAlarm.attachScreenToken(context, command);
        PlatformAlarm.sendInternal(context, command);
    }

    private Intent getAlertActivityIntent(AlarmInfo alarm) {
        Intent intent = new Intent(this, AlarmAlertActivity.class)
                .putExtra(AlarmInfo.INFO_KEY, alarm)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PlatformAlarm.attachCurrentAlert(intent);
        return intent;
    }

    private void newAlert() {
        AlarmInfo alarm = null;
        while (!alertQueue.isEmpty()) {
            AlertInfo next = alertQueue.element();
            alarm = next.current(this);
            if (alarm != null) break;
            alertQueue.remove();
            if (next.matchesDatabase(this)) PlatformAlarm.releaseClaim(next.alarm);
        }
        if (alarm == null) {
            finishQueue();
            stopSelfResult(latestStartId);
            return;
        }

        long duration = alarm.getAutostopSeconds() * 1000L;
        if (duration <= 0) duration = 3_600_000L;
        wakeLock = getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Alarmin:ring");
        wakeLock.acquire(duration + 15_000L);
        effects.postDelayed(() -> stopAlert(StopEvent.AUTOSTOP), duration);

        String name = TextUtils.isEmpty(alarm.getName()) ? getString(R.string.alarm) : alarm.getName();
        PlatformAlarm.publishAlert(this, getAlertActivityIntent(alarm), name, alarm.isTesting());
        foreground = true;
        startEffects(alarm);
    }

    private void startEffects(AlarmInfo alarm) {
        boolean boot = DirectBoot.isBootAlarm(alarm);
        int preferences;
        String tts = null;
        if (boot) {
            preferences = DirectBoot.options(this);
        } else {
            String[] columns = {Tables.Settings.Columns.USE_DEVICE_SOUND_PROFILES,
                    Tables.Settings.Columns.ALARM_SHAKE_TO_STOP, Tables.Settings.Columns.ALARM_FLIP_TO_STOP};
            int[] values = {Tables.Settings.Constraints.USE_DEVICE_SOUND_PROFILES_DEFAULT,
                    Tables.Settings.Constraints.ALARM_SHAKE_TO_STOP_DEFAULT,
                    Tables.Settings.Constraints.ALARM_FLIP_TO_STOP_DEFAULT};
            Tables.getTableIntValues(this, Tables.Settings.TABLE_NAME,
                    Tables.Settings.Constraints.VALID_WHERE, columns, values);
            preferences = (values[0] != 0 ? DirectBoot.SOUND_PROFILES : 0)
                    | (values[1] != 0 ? DirectBoot.SHAKE : 0) | (values[2] != 0 ? DirectBoot.FLIP : 0);
            tts = Tables.getTableStringValue(this, Tables.Settings.TABLE_NAME,
                    Tables.Settings.Constraints.VALID_WHERE, Tables.Settings.Columns.VOICE_TTS_ENGINE, null);
        }
        int mode = (preferences & DirectBoot.SOUND_PROFILES) == 0 ? AudioManager.RINGER_MODE_NORMAL
                : getSystemService(AudioManager.class).getRingerMode();
        boolean audible = mode == AudioManager.RINGER_MODE_NORMAL;
        boolean vibrating = mode != AudioManager.RINGER_MODE_SILENT && alarm.getVibrateFlag();
        AlarmVibrationPattern.beginAlert(this, alarm, vibrating);
        if (audible && !boot && alarm.getVoiceFlag()) {
            try {
                PlatformAlarm.requestAudioFocus(this);
                AlarmVoiceService.voice(this, alarm.decodeVoiceText(this), tts);
                voiceStarted = true;
            } catch (RuntimeException unavailable) {
                Log.w(LOG, "Speech unavailable", unavailable);
            }
        }
        if (audible && alarm.getSoundFlag()) {
            effects.postDelayed(() -> {
                PlatformAlarm.requestAudioFocus(this);
                soundPlayer = AlarmSoundPlayer.create(this, alarm);
                if (soundPlayer != null) soundPlayer.start(() -> DirectBoot.presented(this, alarm));
            }, alarm.getSoundDelaySeconds() * 1000L);
        }
        if (vibrating) {
            effects.postDelayed(() -> {
                vibrator = getSystemService(Vibrator.class);
                long[] fallback = Constraints.VIBRATE_PATTERN_LONGS_DEFAULT;
                AlarmVibrationPattern.ring(vibrator, AlarmVibrationPattern.parse(alarm.getVibratePatternText(), fallback), fallback);
                if (vibrator != null && vibrator.hasVibrator()) DirectBoot.presented(this, alarm);
            }, alarm.getVibrateDelaySeconds() * 1000L);
        }
        boolean shake = (preferences & DirectBoot.SHAKE) != 0, flip = (preferences & DirectBoot.FLIP) != 0;
        if (shake || flip) sensorListener = new SensorListener(shake, flip);
    }

    private void relaxResources() {
        effects.removeCallbacksAndMessages(null);
        PlatformAlarm.finishAlertActivity(this);
        if (sensorListener != null) {
            sensorListener.unregister();
            sensorListener = null;
        }
        if (voiceStarted) {
            AlarmVoiceService.stop(this);
            voiceStarted = false;
        }
        if (soundPlayer != null) {
            soundPlayer.release();
            soundPlayer = null;
        }
        PlatformAlarm.releaseAudioFocus(this);
        if (vibrator != null) {
            try { vibrator.cancel(); }
            catch (RuntimeException unavailable) { Log.w(LOG, "Cannot cancel vibration"); }
            vibrator = null;
        }
        AlarmVibrationPattern.endAlert();
        if (wakeLock != null && wakeLock.isHeld()) wakeLock.release();
        wakeLock = null;
    }

    private void finishQueue() {
        if (foreground) stopForeground(STOP_FOREGROUND_REMOVE);
        foreground = false;
        PlatformAlarm.queueFinished(this);
        RingControl.detach(this);
    }

    public void stopAlert(StopEvent event) {
        stopSelected(event, null, 0);
    }

    /** RingControl removes a waiting item by identity. Only popping the head may affect playback. */
    final void stopSelected(StopEvent event, AlertInfo waiting, long requestedTime) {
        boolean head = waiting == null;
        AlertInfo entry = head ? alertQueue.poll() : waiting;
        if (entry == null) return;
        long now = System.currentTimeMillis();
        if (head) relaxResources();
        boolean snooze = event == StopEvent.SNOOZE_BUTTON || event == StopEvent.BACK_BUTTON
                || event == StopEvent.SCREEN_CLICK || event == StopEvent.SHAKE || event == StopEvent.FLIP;
        AlarmInfo alarm = entry.alarm;
        try {
            if (!databaseChanged && !alarm.isTesting() && entry.matchesDatabase(this)) {
                if (DirectBoot.isBootAlarm(alarm)) DirectBoot.finish(this, alarm, snooze);
                else {
                    try {
                        commitResult(entry, now, snooze, requestedTime);
                    } finally {
                        PlatformAlarm.releaseClaim(alarm);
                        AlarmReceiver.updateAll(this, "Alarm completed");
                    }
                }
            }
        } catch (RuntimeException error) {
            Log.e(LOG, "Could not commit alarm result", error);
        } finally {
            if (head) newAlert();
        }
    }

    private void commitResult(AlertInfo entry, long now, boolean snooze, long requestedTime) {
        AlarmInfo current = entry.current(this);
        if (current == null) return;
        ContentValues update = new ContentValues();
        if (snooze && current.isSnoozeValid()) {
            long next = requestedTime > 0 ? requestedTime : ScheduleCalendar.snoozeAt(now, current.getSnoozeMinutes());
            update.put(Columns.STATE_ID, Constraints.STATE_SNOOZE);
            update.put(Columns.NEXT_MILLIS, next);
            update.put(Columns.OFFSET_MILLIS_UTC_TO_LOCAL, Misc.offsetMillisUtcToLocal(next));
        } else if (current.getRepeatData().getRepeatId() == Constraints.REPEAT_DISPOSABLE) {
            getContentResolver().delete(TABLE_CONTENT_URI, MATCH, entry.matchingArgs());
            return;
        } else if (current.getRepeatData().getRepeatId() == Constraints.REPEAT_OFF) {
            update.put(Columns.STATE_ID, Constraints.STATE_OFF);
        } else {
            current.setStateId(Constraints.STATE_ON);
            current.getContentValues(update, Math.max(now, current.getNextMillis()));
        }
        getContentResolver().update(TABLE_CONTENT_URI, update, MATCH, entry.matchingArgs());
    }

    private final class SensorListener implements SensorEventListener {
        private final SensorManager sensors = getSystemService(SensorManager.class);
        private final AlarmGestures gestures;
        SensorListener(boolean shake, boolean flip) {
            gestures = new AlarmGestures(shake, flip);
            if (sensors == null) return;
            Sensor sensor = sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
            if (sensor != null) sensors.registerListener(this, sensor, SensorManager.SENSOR_DELAY_GAME);
        }
        void unregister() {
            if (sensors != null) sensors.unregisterListener(this);
        }
        @Override public void onSensorChanged(SensorEvent event) {
            if (sensorListener != this) return;
            int action = gestures.accept(event.timestamp, event.values);
            if (action == AlarmGestures.SHAKE) stopAlert(StopEvent.SHAKE);
            if (action == AlarmGestures.FLIP) stopAlert(StopEvent.FLIP);
        }
        @Override public void onAccuracyChanged(Sensor sensor, int accuracy) {}
    }
}
