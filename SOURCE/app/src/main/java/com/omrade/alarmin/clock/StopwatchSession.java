package com.omrade.alarmin.clock;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.SystemClock;
import android.provider.Settings;

import java.util.UUID;

/** A run identity survives pauses and checkpoints but never follows a reset. */
public final class StopwatchSession {
    public final String runId;
    public final Stopwatch watch;
    public final boolean running;
    private static final String RUN_ID = "run_id";

    private StopwatchSession(String runId, Stopwatch watch, long now) {
        this.runId = runId;
        this.running = watch.isRunning();
        this.watch = watch.pause(now);
    }

    public static void store(SharedPreferences preferences, Stopwatch watch, boolean newRun) {
        var edit = preferences.edit().putString("state", watch.encode());
        if (watch.isEmpty()) edit.remove(RUN_ID);
        else if (newRun || !preferences.contains(RUN_ID)) edit.putString(RUN_ID, UUID.randomUUID().toString());
        edit.apply();
    }

    /** The dialog reads a frozen copy. The live stopwatch continues on elapsedRealtime. */
    public static StopwatchSession current(Context context) {
        long now = SystemClock.elapsedRealtime();
        var prefs = context.getSharedPreferences("alarmin_stopwatch", Context.MODE_PRIVATE);
        int boot;
        try {
            boot = Settings.Global.getInt(context.getContentResolver(), Settings.Global.BOOT_COUNT, -1);
        } catch (SecurityException unavailable) {
            boot = -1;
        }
        var watch = Stopwatch.restore(prefs.getString("state", null), now, boot);
        String id = prefs.getString(RUN_ID, "");
        if (id.isEmpty() && !watch.isEmpty()) {
            // An unfinished run from alpha.4 predates history.
            id = UUID.randomUUID().toString();
            prefs.edit().putString(RUN_ID, id).apply();
        }
        return new StopwatchSession(id, watch, now);
    }
}
