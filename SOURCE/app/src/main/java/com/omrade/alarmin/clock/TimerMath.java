package com.omrade.alarmin.clock;

/** Monotonic time is authoritative. Consult the saved wall deadline only after a reboot. */
public final class TimerMath {
    private TimerMath() {}

    public static final long MAX_MILLIS = 100L * 3_600_000L - 1000;

    public static long remaining(long elapsedDeadline, long elapsedNow, long wallDeadline, long wallNow,
                          long interval, int startedBoot, int currentBoot) {
        long left = startedBoot == currentBoot ? elapsedDeadline - elapsedNow : wallDeadline - wallNow;
        return Math.max(0, Math.min(interval, left));
    }

    public static long seconds(long left) {
        return (Math.max(0, left) + 999) / 1000;
    }
}
