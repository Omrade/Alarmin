package com.omrade.alarmin;

import com.omrade.alarmin.clock.TimerMath;

/** Check each countdown boundary independently of Android, the wall clock and UI polling. */
public final class TimerMathTest {
    private static void expect(long expected, long actual) {
        if (expected != actual) throw new AssertionError("Expected " + expected + ", got " + actual);
    }

    public static void main(String[] args) {
        expect(359_999_000L, TimerMath.MAX_MILLIS);
        for (long ms : new long[]{1, 999, 1000, 1001, 60_000, 3_600_000, TimerMath.MAX_MILLIS}) {
            long start = 10_000_000L;
            long wall = 2_000_000_000_000L;
            for (long spent : new long[]{0, 1, ms / 2, ms - 1, ms, ms + 100}) {
                long left = Math.max(0, ms - spent);
                // Changing the wall clock or timezone must never change this boot's remaining time.
                for (long correction : new long[]{-86_400_000, 0, 86_400_000}) {
                    expect(left, TimerMath.remaining(start + ms, start + spent, wall + ms,
                            wall + spent + correction, ms, 10, 10));
                }
                // A new boot invalidates elapsedRealtime, even when it resembles a valid tick.
                expect(left, TimerMath.remaining(start + ms, 1000, wall + ms, wall + spent, ms, 10, 11));
                // After a pause, even a clock rollback during power-off cannot restore spent time.
                expect(left, TimerMath.remaining(start + ms, 1000, wall + left, wall - 1000, left, 10, 11));
            }
        }
        expect(0, TimerMath.seconds(-1));
        expect(0, TimerMath.seconds(0));
        for (long sec = 1; sec <= 359_999; sec++) {
            expect(sec, TimerMath.seconds(sec * 1000 - 999));
            expect(sec, TimerMath.seconds(sec * 1000));
        }
        System.out.println("PASS countdown boundaries, pause limit, clock corrections, reboot and 99:59:59");
    }
}
