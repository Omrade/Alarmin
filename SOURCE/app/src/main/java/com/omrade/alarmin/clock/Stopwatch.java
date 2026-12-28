package com.omrade.alarmin.clock;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Immutable stopwatch. All readings belong to the same elapsedRealtime time base. */
public final class Stopwatch {
    private static final long PAUSED = -1;
    public static final Stopwatch ZERO = new Stopwatch(0, PAUSED, -1, Collections.emptyList());

    private final long total;
    private final long anchor;
    private final int boot;
    // Cumulative lap boundaries also preserve the unfinished lap across a pause.
    private final List<Long> laps;

    private Stopwatch(long total, long anchor, int boot, List<Long> laps) {
        this.total = total;
        this.anchor = anchor;
        this.boot = boot;
        this.laps = laps;
    }

    public boolean isRunning() { return anchor != PAUSED; }
    public boolean isEmpty() { return !isRunning() && total == 0 && laps.isEmpty(); }
    /** The screen and hardware keys share exactly the same state transitions. */
    public enum Phase { READY, RUNNING, PAUSED }

    public enum Command {
        START(Phase.READY), LAP(Phase.RUNNING), PAUSE(Phase.RUNNING),
        RESUME(Phase.PAUSED), RESET(Phase.PAUSED);

        public final Phase phase;
        Command(Phase phase) { this.phase = phase; }
    }

    public Phase phase() {
        return isRunning() ? Phase.RUNNING : isEmpty() ? Phase.READY : Phase.PAUSED;
    }

    public Stopwatch execute(Command command, long now, int bootCount) {
        if (phase() != command.phase) return this;
        return switch (command) {
            case START, RESUME -> start(now, bootCount);
            case LAP -> lap(now);
            case PAUSE -> pause(now);
            case RESET -> ZERO;
        };
    }

    public int lapCount() { return laps.size(); }
    public long lapTotal(int index) { return laps.get(index); }
    public long lapDuration(int index) { return lapTotal(index) - (index == 0 ? 0 : lapTotal(index - 1)); }

    public long elapsedAt(long now) {
        if (!isRunning() || now <= anchor) return total;
        return total + Math.min(now - anchor, Long.MAX_VALUE - total);
    }

    public Stopwatch start(long now, int bootCount) {
        return isRunning() ? this : new Stopwatch(total, now, bootCount, laps);
    }

    public Stopwatch pause(long now) {
        return isRunning() ? new Stopwatch(elapsedAt(now), PAUSED, boot, laps) : this;
    }

    /** Rebuild an immutable snapshot captured when the save dialog was opened. */
    public Stopwatch snapshotAt(long elapsed, int count) {
        if (count < 0 || count > laps.size() || elapsed < 0 ||
                (count > 0 && lapTotal(count - 1) > elapsed)) {
            throw new IllegalArgumentException("Invalid stopwatch snapshot");
        }
        return new Stopwatch(elapsed, PAUSED, -1, new ArrayList<>(laps.subList(0, count)));
    }

    public Stopwatch checkpoint(long now) {
        return isRunning() ? new Stopwatch(elapsedAt(now), now, boot, laps) : this;
    }

    public Stopwatch lap(long now) {
        if (!isRunning()) return this;
        long boundary = elapsedAt(now);
        if (boundary <= (laps.isEmpty() ? 0 : lapTotal(laps.size() - 1))) return this;
        var next = new ArrayList<>(laps);
        next.add(boundary);
        return new Stopwatch(boundary, now, boot, next);
    }

    // One preferences value, so a process can never restore laps from a different run.
    public String encode() {
        var out = new StringBuilder("1:").append(total).append(':').append(anchor).append(':').append(boot);
        for (long at : laps) out.append(':').append(at);
        return out.toString();
    }

    /** History has no running anchor or dependency on the phone's current boot. */
    String historyValue() {
        if (isRunning() || isEmpty()) throw new IllegalArgumentException("Expected a non-empty paused result");
        return new Stopwatch(total, PAUSED, -1, laps).encode();
    }

    public static Stopwatch restore(String value, long now, int bootCount) {
        if (value == null) return ZERO;
        String[] parts = value.split(":", -1);
        if (parts.length < 4 || !"1".equals(parts[0])) return ZERO;
        try {
            long total = Long.parseLong(parts[1]);
            long anchor = Long.parseLong(parts[2]);
            int boot = Integer.parseInt(parts[3]);
            if (total < 0 || anchor < PAUSED || boot < -1) return ZERO;
            var laps = new ArrayList<Long>(parts.length - 4);
            long previous = 0;
            for (int i = 4; i < parts.length; ++i) {
                long at = Long.parseLong(parts[i]);
                if (at <= previous || at > total) return ZERO;
                laps.add(at);
                previous = at;
            }
            // elapsedRealtime resets on reboot. Preserve the last known total and laps,
            // without adding time from a different boot or relying on the wall clock.
            if (anchor > now || (boot >= 0 && bootCount >= 0 && boot != bootCount)) anchor = PAUSED;
            return new Stopwatch(total, anchor, boot, laps);
        } catch (NumberFormatException invalid) {
            return ZERO;
        }
    }

    /** Fixed-width digits, no 24-hour wrap. Avoid allocating a Formatter on every frame. */
    public static String time(long millis) {
        long seconds = millis / 1000;
        var out = new StringBuilder(12);
        if (seconds >= 3600) out.append(seconds / 3600).append(':');
        int minutes = (int) (seconds / 60 % 60);
        if (minutes < 10) out.append('0');
        out.append(minutes).append(':');
        if (seconds % 60 < 10) out.append('0');
        int fraction = (int) (millis % 1000);
        out.append(seconds % 60).append('.');
        if (fraction < 100) out.append('0');
        if (fraction < 10) out.append('0');
        return out.append(fraction).toString();
    }
}
