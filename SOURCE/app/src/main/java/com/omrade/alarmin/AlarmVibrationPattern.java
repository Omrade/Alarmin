package com.omrade.alarmin;

import android.content.Context;
import android.os.Build;
import android.os.VibrationAttributes;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.os.VibratorManager;
import android.util.Log;

import com.omrade.alarmin.alarms.AlarmInfo;
import com.omrade.alarmin.alarms.DirectBoot;
import com.omrade.alarmin.database.DatabaseSnapshots;

/** Existing service and Compose share one vibrator in the app process. */
public final class AlarmVibrationPattern {
    private static final String TAG = "AlarminVibration";
    private static Vibrator previewOwner;
    private static boolean alertActive;

    public static synchronized boolean isAlertActive() { return alertActive; }
    private static int strength;
    private static int ramp;
    private static int[] nextTest;

    private AlarmVibrationPattern() {}

    public static long[] parse(String encoded, long[] fallback) {
        long[] pattern = AlarmVibrationWave.parse(encoded, false);
        return pattern != null ? pattern : fallback;
    }

    public static long[] validate(String encoded) {
        return AlarmVibrationWave.parse(encoded, true);
    }

    public static String standard() {
        return AlarmVibrationWave.STANDARD;
    }

    public static boolean canRamp(String encoded, int seconds) {
        return AlarmVibrationWave.canRamp(validate(encoded), seconds);
    }

    private static Vibrator motor(Context context) {
        try {
            Vibrator motor;
            if (Build.VERSION.SDK_INT >= 31) {
                VibratorManager manager = context.getApplicationContext().getSystemService(VibratorManager.class);
                motor = manager == null ? null : manager.getDefaultVibrator();
            } else {
                motor = context.getSystemService(Vibrator.class);
            }
            return motor != null && motor.hasVibrator() ? motor : null;
        } catch (RuntimeException unavailable) {
            return null;
        }
    }

    public static boolean hasVibrator(Context context) {
        return motor(context) != null;
    }

    private static boolean supportsLevels(Vibrator motor) {
        try {
            return motor != null && motor.hasAmplitudeControl();
        } catch (RuntimeException unavailable) {
            return false;
        }
    }

    public static boolean hasAmplitude(Context context) {
        return supportsLevels(motor(context));
    }

    private static void play(Vibrator motor, AlarmVibrationWave wave) {
        VibrationEffect effect = wave.amplitudes == null
                ? VibrationEffect.createWaveform(wave.timings, wave.repeat)
                : VibrationEffect.createWaveform(wave.timings, wave.amplitudes, wave.repeat);
        PlatformAlarm.vibrateAlarm(motor, effect);
    }

    public static synchronized long preview(Context context, String text, int percent, int seconds) {
        if (alertActive) return 0;
        stopPreview();
        Vibrator motor = motor(context);
        long[] pattern = validate(text);
        if (motor == null || pattern == null) return 0;
        long firstPulse = 0;
        for (int i = 0; i < pattern.length; i++) {
            if ((i & 1) != 0 && pattern[i] > 0) break;
            firstPulse += pattern[i];
        }
        if (firstPulse >= AlarmVibrationWave.PREVIEW_LIMIT) return 0;
        try {
            AlarmVibrationWave wave = AlarmVibrationWave.plan(pattern, supportsLevels(motor), percent, seconds, true);
            play(motor, wave);
            previewOwner = motor;
            return wave.duration;
        } catch (RuntimeException unavailable) {
            return 0;
        }
    }

    public static synchronized void touch(Context context, int percent, long maxDurationMs) {
        if (alertActive) return;
        stopPreview();
        Vibrator motor = motor(context);
        if (motor == null || maxDurationMs <= 0) return;
        try {
            int level = AlarmVibrationWave.amplitude(supportsLevels(motor), percent);
            long duration = Math.min(maxDurationMs, AlarmVibrationWave.PREVIEW_LIMIT);
            VibrationEffect effect = VibrationEffect.createOneShot(duration, level);
            if (Build.VERSION.SDK_INT >= 33) {
                motor.vibrate(effect, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_TOUCH));
            } else {
                motor.vibrate(effect);
            }
            previewOwner = motor;
        } catch (RuntimeException unavailable) {
            // Recording is independent of haptic feedback.
        }
    }

    public static synchronized void stopPreview() {
        if (previewOwner == null || alertActive) return;
        Vibrator owner = previewOwner;
        previewOwner = null;
        try {
            owner.cancel();
        } catch (RuntimeException unavailable) {
            Log.w(TAG, "Could not cancel finite preview");
        }
    }

    /** Unsaved editor options for the existing 'Test alarm' command only. */
    public static synchronized void testOptions(int percent, int seconds) {
        nextTest = new int[] { percent, seconds };
    }

    /** Acquire ownership even for a silent alarm and during its vibration delay. */
    public static synchronized void beginAlert(Context context, AlarmInfo alarm, boolean enabled) {
        stopPreview();
        alertActive = true;
        strength = ramp = 0;
        try {
            int[] options;
            if (alarm.isTesting()) {
                options = nextTest;
                nextTest = null;
            } else {
                if (!enabled || DirectBoot.isBootAlarm(alarm) || !DirectBoot.unlocked(context)) return;
                options = DatabaseSnapshots.vibration(context, alarm.getId());
            }
            if (enabled && options != null && options.length == 2) {
                strength = options[0];
                ramp = options[1];
            }
        } catch (RuntimeException unavailable) {
            Log.w(TAG, "Using default alarm amplitude");
        }
    }

    /** Called once by the original delayed VIBRATE message. No ramp timers. */
    public static synchronized void ring(Vibrator motor, long[] pattern, long[] fallback) {
        if (!alertActive || motor == null) return;
        if (strength > 0 && supportsLevels(motor)) {
            try {
                play(motor, AlarmVibrationWave.plan(pattern, true, strength, ramp, false));
                return;
            } catch (RuntimeException unavailable) {
                Log.w(TAG, "Retrying with system amplitude");
            }
        }
        try {
            PlatformAlarm.vibrate(motor, pattern, fallback);
        } catch (RuntimeException unavailable) {
            Log.w(TAG, "Vibrator unavailable");
        }
    }

    /** The service has already removed delayed messages and cancelled its motor. */
    public static synchronized void endAlert() {
        alertActive = false;
        strength = ramp = 0;
    }
}
