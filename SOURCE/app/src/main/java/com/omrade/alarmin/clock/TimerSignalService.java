package com.omrade.alarmin.clock;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.graphics.drawable.Icon;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.Vibrator;
import android.provider.Settings;
import android.util.Log;

import com.omrade.alarmin.AlarmVibrationPattern;
import com.omrade.alarmin.NotificationAppearance;
import com.omrade.alarmin.PlatformAlarm;
import com.omrade.alarmin.R;
import com.omrade.alarmin.alarms.AlarmInfo;
import com.omrade.alarmin.alarms.AlarmSoundPlayer;
import com.omrade.alarmin.expressive.ClockToolsActivity;
import com.omrade.alarmin.tables.Tables;

/** A short-lived foreground signal only at zero. Never joins or stops the database alarm queue. */
public final class TimerSignalService extends Service {
    private static final String LOG = "AlarminTimer";
    private static final String CHANNEL = "timer_signal";
    private static final String FALLBACK_CHANNEL = "timer_notification";
    private static final int NOTICE = 0x54494d45;
    private static final long TIMEOUT = 60_000;
    private static final long[] PULSE = {0, 250, 150, 250, 1000};

    private static PowerManager.WakeLock handoff;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private String session;
    private PowerManager.WakeLock wake;
    private AlarmSoundPlayer player;
    private AudioFocusRequest focus;
    private Vibrator motor;

    static void signal(Context context, String token) {
        try {
            handoff = context.getSystemService(PowerManager.class)
                    .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Alarmin:timer-delivery");
            handoff.acquire(15_000);
            context.startForegroundService(new Intent(context, TimerSignalService.class)
                    .putExtra("token", token));
        } catch (RuntimeException blocked) {
            releaseHandoff();
            fallback(context, token, blocked);
        }
    }

    private static void releaseHandoff() {
        if (handoff != null && handoff.isHeld()) handoff.release();
        handoff = null;
    }

    static void dismiss(Context context) {
        context.stopService(new Intent(context, TimerSignalService.class));
        context.getSystemService(NotificationManager.class).cancel(NOTICE);
    }

    private static Notification notification(Context context, String token, boolean fallback) {
        String id = fallback ? FALLBACK_CHANNEL : CHANNEL;
        var channel = new NotificationChannel(id, context.getText(fallback
                ? R.string.timer_channel_fallback : R.string.timer_channel), NotificationManager.IMPORTANCE_HIGH);
        if (fallback) {
            channel.setSound(Settings.System.DEFAULT_ALARM_ALERT_URI, PlatformAlarm.audioAttributes());
            channel.setVibrationPattern(PULSE);
        } else {
            // Foreground service owns both effects. The notification must not play another tone.
            channel.setSound(null, null);
            channel.enableVibration(false);
        }
        context.getSystemService(NotificationManager.class).createNotificationChannel(channel);
        var stop = TimerEngine.command(context, TimerReceiver.STOP, token, 0);
        var open = new Intent(context, ClockToolsActivity.class)
                .putExtra(ClockToolsActivity.EXTRA_TOOL, ClockTool.TIMER.key)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        var builder = NotificationAppearance.apply(context, new Notification.Builder(context, id))
                .setContentTitle(context.getText(R.string.timer_finished))
                .setContentText(context.getText(R.string.timer_channel))
                .setCategory(Notification.CATEGORY_ALARM)
                .setOnlyAlertOnce(true)
                .setOngoing(!fallback)
                .setContentIntent(PendingIntent.getActivity(context, NOTICE, open,
                        PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT))
                .setDeleteIntent(stop)
                .addAction(new Notification.Action.Builder((Icon) null,
                        context.getText(R.string.timer_stop), stop).build());
        if (Build.VERSION.SDK_INT >= 31 && !fallback) {
            builder.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE);
        }
        return builder.build();
    }

    private static void fallback(Context context, String token, RuntimeException blocked) {
        Log.w(LOG, "Timer service restricted, using Android notification", blocked);
        try {
            context.getSystemService(NotificationManager.class)
                    .notify(NOTICE, notification(context, token, true));
        } catch (RuntimeException unavailable) {
            Log.w(LOG, "Timer notification unavailable", unavailable);
        }
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        String token = intent == null ? null : intent.getStringExtra("token");
        try {
            TimerEngine.State current = TimerEngine.read(this);
            boolean valid = current.phase == TimerEngine.FINISHED && current.token.equals(token);
            if (session != null && (!valid || session.equals(token))) return START_NOT_STICKY;
            if (session != null) releaseEffects();
            var card = notification(this, current.token, false);
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(NOTICE, card, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
            } else {
                startForeground(NOTICE, card);
            }
            if (!valid) {
                // A reset may precede the delivery of a foreground start request.
                stopForeground(STOP_FOREGROUND_REMOVE);
                stopSelf(startId);
                return START_NOT_STICKY;
            }
            session = token;
            wake = getSystemService(PowerManager.class)
                    .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Alarmin:timer-signal");
            wake.acquire(TIMEOUT + 15_000);
            handler.postDelayed(() -> TimerEngine.reset(this, token), TIMEOUT);
            play();
        } catch (RuntimeException blocked) {
            stopForeground(STOP_FOREGROUND_REMOVE);
            stopSelf(startId);
            if (token != null && TimerEngine.read(this).token.equals(token)) fallback(this, token, blocked);
        } finally {
            releaseHandoff();
        }
        return START_NOT_STICKY;
    }

    private void play() {
        // This focus request belongs to this service. A timer stop must not release alarm focus.
        try {
            var request = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                    .setAudioAttributes(PlatformAlarm.audioAttributes()).build();
            if (getSystemService(AudioManager.class).requestAudioFocus(request)
                    == AudioManager.AUDIOFOCUS_REQUEST_GRANTED) focus = request;
        } catch (RuntimeException unavailable) {
            Log.w(LOG, "Timer audio focus unavailable", unavailable);
        }
        var sound = new AlarmInfo();
        sound.setSoundSourceId(Tables.Alarms.Constraints.SOUND_SOURCE_FILE);
        sound.setVolumePercent(100);
        player = AlarmSoundPlayer.create(this, sound);
        player.start(() -> Log.i(LOG, "Timer playback started"));

        if (AlarmVibrationPattern.isAlertActive()) return;
        try {
            motor = getSystemService(Vibrator.class);
            PlatformAlarm.vibrate(motor, PULSE, PULSE);
        } catch (RuntimeException unavailable) {
            Log.w(LOG, "Timer vibration unavailable", unavailable);
        }
    }

    private void releaseEffects() {
        handler.removeCallbacksAndMessages(null);
        if (player != null) player.release();
        if (motor != null && !AlarmVibrationPattern.isAlertActive()) {
            try { motor.cancel(); }
            catch (RuntimeException unavailable) { Log.w(LOG, "Cannot cancel timer vibration"); }
        }
        if (focus != null) {
            try { getSystemService(AudioManager.class).abandonAudioFocusRequest(focus); }
            catch (RuntimeException unavailable) { Log.w(LOG, "Cannot release timer focus"); }
        }
        if (wake != null && wake.isHeld()) wake.release();
        motor = null;
        player = null;
        focus = null;
        wake = null;
        session = null;
    }

    @Override public void onDestroy() {
        releaseEffects();
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent) { return null; }
}
