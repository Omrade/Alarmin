package com.omrade.alarmin.clock;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.Log;

import com.omrade.alarmin.PlatformAlarm;

import java.util.UUID;

/**
 * One countdown shared by both shells. Keep its elapsed-time alarm independent of the
 * next database alarm (PlatformAlarm.schedule owns a single RTC alarm and its cache).
 * No per-tick writes, services or wake locks while counting.
 */
public final class TimerEngine {
    private TimerEngine() {}

    public static final int IDLE = 0, RUNNING = 1, PAUSED = 2, FINISHED = 3;
    private static final String LOG = "AlarminTimer";

    public static SharedPreferences prefs(Context context) {
        return context.createDeviceProtectedStorageContext()
                .getSharedPreferences("alarm_timer", Context.MODE_PRIVATE);
    }

    private static int boot(Context context) {
        try {
            return Settings.Global.getInt(context.getContentResolver(), Settings.Global.BOOT_COUNT, -1);
        } catch (SecurityException unavailable) {
            return -1;
        }
    }

    public static final class State {
        public final long duration, left;
        public final int phase;
        public final String token;
        public final boolean exact;

        private State(Context context, SharedPreferences p) {
            duration = p.getLong("duration", 0);
            phase = p.getInt("phase", IDLE);
            token = p.getString("token", "");
            exact = p.getBoolean("exact", true);
            switch (phase) {
                case RUNNING:
                    left = TimerMath.remaining(p.getLong("elapsed", 0), SystemClock.elapsedRealtime(),
                            p.getLong("wall", 0), System.currentTimeMillis(), p.getLong("interval", 0),
                            p.getInt("boot", -1), boot(context));
                    break;
                case PAUSED: left = p.getLong("interval", 0); break;
                case FINISHED: left = 0; break;
                default: left = duration;
            }
        }
    }

    public static synchronized State read(Context context) {
        return new State(context, prefs(context));
    }

    static PendingIntent command(Context context, String action, String token, int flags) {
        // PendingIntent identity ignores extras. Never let a queued old tap target a newer run.
        var intent = new Intent(context, TimerReceiver.class).setAction(action)
                .setData(Uri.parse("alarmin://timer/" + token)).addFlags(Intent.FLAG_RECEIVER_FOREGROUND);
        return PendingIntent.getBroadcast(context, 0, intent, flags | PendingIntent.FLAG_IMMUTABLE);
    }

    private static void cancel(Context context, String token) {
        if (token.isEmpty()) return;
        var alarm = command(context, TimerReceiver.EXPIRE, token, PendingIntent.FLAG_NO_CREATE);
        if (alarm == null) return;
        context.getSystemService(AlarmManager.class).cancel(alarm);
        alarm.cancel();
    }

    private static boolean schedule(Context context, String token, long elapsed) {
        var manager = context.getSystemService(AlarmManager.class);
        var alarm = command(context, TimerReceiver.EXPIRE, token, 0);
        if (PlatformAlarm.exactAllowed(context)) {
            try {
                manager.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, elapsed, alarm);
                return true;
            } catch (SecurityException denied) {
                Log.w(LOG, "Lost exact alarm access, using best-effort delivery");
            }
        }
        manager.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, elapsed, alarm);
        return false;
    }

    private static boolean arm(Context context, long duration, long interval) {
        var previous = read(context);
        String token = UUID.randomUUID().toString();
        long elapsed = SystemClock.elapsedRealtime() + interval;
        long wall = System.currentTimeMillis() + interval;
        try {
            boolean exact = schedule(context, token, elapsed);
            if (prefs(context).edit().putInt("phase", RUNNING).putString("token", token)
                    .putLong("duration", duration).putLong("interval", interval)
                    .putLong("elapsed", elapsed).putLong("wall", wall)
                    .putInt("boot", boot(context)).putBoolean("exact", exact).commit()) {
                cancel(context, previous.token);
                refreshWidget(context);
                return true;
            }
            // SharedPreferences can change in memory even if its disk commit fails.
            prefs(context).edit().putInt("phase", PAUSED).putLong("interval", interval).commit();
        } catch (RuntimeException unavailable) {
            Log.e(LOG, "Timer scheduling failed", unavailable);
        }
        cancel(context, token);
        return false;
    }

    public static synchronized boolean start(Context context, long duration) {
        return duration >= 1000 && duration <= TimerMath.MAX_MILLIS
                && read(context).phase == IDLE && arm(context, duration, duration);
    }

    public static synchronized boolean resume(Context context) {
        State state = read(context);
        return state.phase == PAUSED && state.left > 0 && arm(context, state.duration, state.left);
    }

    public static synchronized boolean pause(Context context) {
        State state = read(context);
        if (state.phase != RUNNING) return false;
        if (state.left == 0) {
            expire(context, state.token);
            return false;
        }
        boolean saved = prefs(context).edit().putInt("phase", PAUSED)
                .putLong("interval", state.left).commit();
        cancel(context, state.token);
        refreshWidget(context);
        return saved;
    }

    public static synchronized boolean reset(Context context, String token) {
        State state = read(context);
        if (!state.token.equals(token) || state.phase == IDLE) return false;
        boolean saved = prefs(context).edit().clear().putLong("duration", state.duration).commit();
        cancel(context, token);
        if (state.phase == FINISHED) TimerSignalService.dismiss(context);
        refreshWidget(context);
        return saved;
    }

    /** Both the visible UI deadline and an AlarmManager broadcast must acquire the same claim. */
    public static synchronized void expire(Context context, String token) {
        State state = read(context);
        if (state.phase != RUNNING || !state.token.equals(token)) return;
        if (state.left > 0) {
            // A vendor may deliver the operation early. Preserve the remaining interval.
            arm(context, state.duration, state.left);
            return;
        }
        prefs(context).edit().putInt("phase", FINISHED).commit();
        cancel(context, token);
        TimerSignalService.signal(context, token);
        refreshWidget(context);
    }

    private static void refreshWidget(Context context) {
        ClockWidgetProvider.refreshTool(context, ClockWidgetProvider.TIMER);
    }

    /** Called on screen entry and system changes, never during ordinary display ticks. */
    public static synchronized void restore(Context context, String action) {
        State state = read(context);
        if (state.phase != RUNNING) return;
        if (state.left == 0) {
            expire(context, state.token);
            return;
        }
        SharedPreferences p = prefs(context);
        if (p.getInt("boot", -1) != boot(context) || Intent.ACTION_MY_PACKAGE_REPLACED.equals(action)
                || state.exact != PlatformAlarm.exactAllowed(context)
                || command(context, TimerReceiver.EXPIRE, state.token, PendingIntent.FLAG_NO_CREATE) == null) {
            arm(context, state.duration, state.left);
        } else if (Intent.ACTION_TIME_CHANGED.equals(action)) {
            // Clock edits must not move this boot's countdown.
            p.edit().putLong("wall", System.currentTimeMillis() + state.left).commit();
        }
    }
}
