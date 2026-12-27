package com.omrade.alarmin.alarms;

import android.content.Context;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.Log;

import com.omrade.alarmin.PlatformAlarm;
import com.omrade.alarmin.tables.Tables;

import java.io.File;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** Slow removable storage and document providers must not block the stop/snooze controls. */
public final class AlarmSoundPlayer implements Tables.Alarms {
    private static final String LOG = "AlarminSound";
    private static final ExecutorService CUSTOM = new ThreadPoolExecutor(0, 2, 10, TimeUnit.SECONDS,
            new SynchronousQueue<>());
    private static final ExecutorService DEFAULT = Executors.newSingleThreadExecutor();

    private final Context app;
    private final AlarmInfo alarm;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final float target;
    private final long fadeMillis;

    private MediaPlayer playing;
    private long started;
    private boolean released, useDefault;
    private Runnable onStarted;
    private final Runnable ramp = this::updateVolume;
    private final Runnable timeout = this::fallback;

    private AlarmSoundPlayer(Context context, AlarmInfo alarm) {
        this.app = context.getApplicationContext();
        this.alarm = alarm;
        target = PlatformAlarm.volumeScale(alarm.getVolumePercent());
        fadeMillis = alarm.getFadeInSeconds() * 1000L;
    }

    public static AlarmSoundPlayer create(Context context, AlarmInfo alarm) {
        return new AlarmSoundPlayer(context, alarm);
    }

    private Uri selected() {
        if (alarm.getSoundSourceId() == Constraints.SOUND_SOURCE_FOLDER) {
            return AlarmSoundDocuments.chooseFolderSound(app, alarm.getSoundFolder());
        }
        String text = alarm.getSoundFileUriString();
        if (text == null || text.isEmpty()) return null;
        if (text.startsWith("/")) return Uri.fromFile(new File(text));
        Uri uri = Uri.parse(text);
        return "content".equals(uri.getScheme()) || "file".equals(uri.getScheme()) ? uri : null;
    }

    public void start(Runnable onStarted) {
        this.onStarted = onStarted;
        if (DirectBoot.isBootAlarm(alarm) || (alarm.getSoundSourceId() == Constraints.SOUND_SOURCE_FILE
                && alarm.getSoundFileUriString() == null)) {
            fallback();
            return;
        }
        main.postDelayed(timeout, 1500);
        try {
            CUSTOM.execute(() -> {
                try {
                    Uri uri = selected();
                    MediaPlayer player = uri == null ? null : AlarmSoundDocuments.createAlarmPlayer(app, uri);
                    main.post(() -> prepared(player, false));
                } catch (RuntimeException unavailable) {
                    main.post(this::fallback);
                }
            });
        } catch (RejectedExecutionException busy) {
            fallback();
        }
    }

    private void fallback() {
        if (released || useDefault || playing != null) return;
        useDefault = true;
        DEFAULT.execute(() -> {
            MediaPlayer player = AlarmSoundDocuments.createAlarmPlayer(app, Settings.System.DEFAULT_ALARM_ALERT_URI);
            main.post(() -> prepared(player, true));
        });
    }

    private void prepared(MediaPlayer player, boolean system) {
        if (released || system != useDefault) {
            if (player != null) player.release();
            return;
        }
        if (player == null) {
            if (!system) fallback();
            else Log.w(LOG, "System and fallback alarm tones unavailable");
            return;
        }
        playing = player;
        try {
            player.setLooping(true);
            player.setOnErrorListener((failed, what, extra) -> {
                if (failed == playing) playbackFailed();
                return true;
            });
            started = SystemClock.elapsedRealtime();
            updateVolume();
            player.start();
            onStarted.run();
        } catch (RuntimeException failure) {
            playbackFailed();
        }
    }

    private void playbackFailed() {
        if (playing != null) playing.release();
        playing = null;
        main.removeCallbacks(timeout);
        main.removeCallbacks(ramp);
        if (!useDefault) fallback();
        else Log.w(LOG, "Playback failed");
    }

    private void updateVolume() {
        if (playing == null || released) return;
        long elapsed = SystemClock.elapsedRealtime() - started;
        float gain = fadeMillis == 0 ? target : target * Math.min(1f, (float) elapsed / fadeMillis);
        try {
            playing.setVolume(gain, gain);
            if (elapsed < fadeMillis) main.postDelayed(ramp, 50L);
        } catch (IllegalStateException unavailable) {
            playbackFailed();
        }
    }

    public void release() {
        released = true;
        // Keep completion callbacks alive so late player instances are released too.
        main.removeCallbacks(timeout);
        main.removeCallbacks(ramp);
        if (playing != null) playing.release();
        playing = null;
        onStarted = null;
    }
}
