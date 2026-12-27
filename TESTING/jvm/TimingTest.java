package com.omrade.alarmin;

import java.time.Instant;
import java.util.SplittableRandom;

/** Port of the Expressive 4183 standalone timing test. Run SCRIPTS/Test-AlarmCore.ps1. */
public final class TimingTest {
    private static final long M = 60_000L;
    private static final long START = Instant.parse("2026-12-16T07:00:00+07:00").toEpochMilli();
    private static final int MAX = 999 * 60 + 59;
    private static final int[] LEAD = {0, 5, 10, 15, 30, 60, 120, 180, 360, 720, 1440};
    private static final int[] AFTER = {-1, 0, 5, 10, 15, 30, 60, 120, 180};
    private static final int[] INVALID = {Integer.MIN_VALUE, -2, 60_000, Integer.MAX_VALUE};
    private static final long[] AGE = {Long.MIN_VALUE, -1, 0, 1, M-1, M, M+1, 60*M, Long.MAX_VALUE};
    private static long calls;

    private static void expect(long expected, long now, long due, int lead, int after,
                               boolean ringing, long age) {
        long got = UpcomingPolicy.publication(now, due, lead, after, ringing, age);
        calls++;
        if (got != expected || (got > 0 && (got <= now || got >= due))) {
            throw new AssertionError("now=" + now + " due=" + due + " lead=" + lead +
                    " after=" + after + " ringing=" + ringing + " age=" + age +
                    " expected=" + expected + " actual=" + got);
        }
    }

    private static void examples() {
        long stop = START + 3*M, nextDay = START + 1440*M;
        // A 07:00 alarm is still ringing at 07:02. Only the stop at 07:03 starts the delay.
        for (long due : new long[]{nextDay, START + 15*M, START + 120*M}) {
            expect(-1, START + 2*M, due, 30, 0, true, -1);
            expect(-1, START + 2*M, due, 30, 60, true, -1);
        }
        expect(nextDay - 30*M, stop, nextDay, 30, 0, false, 0);
        expect(0, stop, START + 15*M, 30, 0, false, 0);
        expect(START + 90*M, stop, START + 120*M, 30, 60, false, 0);
        expect(START + 10*M, stop, START + 15*M, 0, 60, false, 0);
        expect(START + 10*M, stop, START + 15*M, 30, 60, false, 0);
        expect(START + 13*M, stop, START + 15*M, 2, 60, false, 0);
        // When the delay controls the decision, the measured deadline is 08:03, not 08:00.
        expect(START + 63*M, stop, START + 120*M, 0, 60, false, 0);
        expect(START + 63*M, START + 60*M, START + 120*M, 0, 60, false, 57*M);
        System.out.println("PASS examples 1..4: next day 06:30; 07:03; 08:30; 07:10 for 07:15 due");
        System.out.println("PASS delay measured from stop 07:03 -> 08:03; 2 min lead overrides 5 min reserve -> 07:13");
    }

    // Independent predicate: is publication allowed at a specific instant?
    // All simulation timestamps are nonnegative Unix milliseconds, except expired due times.
    private static boolean eligible(long t, long now, long due, int lead, int after, long age) {
        long left = due - t;
        if (lead >= 1 && lead <= MAX && left > lead*M) return false;
        if (left <= 5*M || after < 1 || after > MAX || age < 0 || age >= after*M) return true;
        return t - now >= after*M - age;
    }

    // Find the first eligible millisecond by binary search rather than using the policy's formula.
    private static void verify(long now, long due, int lead, int after, boolean ringing, long age) {
        if (due <= now || (ringing && after >= 0 && after <= MAX)) {
            expect(-1, now, due, lead, after, ringing, age);
            return;
        }
        long lo = now, hi = due - 1;
        while (lo < hi) {
            long mid = lo + (hi - lo) / 2;
            if (eligible(mid, now, due, lead, after, age)) hi = mid;
            else lo = mid + 1;
        }
        expect(lo == now ? 0 : lo, now, due, lead, after, ringing, age);
        // Rechecking a delayed broadcast must keep the same absolute deadline,
        // show at the exact boundary, and discard any delivery at or beyond due.
        if (lo > now) {
            expect(lo, lo - 1, due, lead, after, ringing, advance(age, lo - now - 1));
            expect(0, lo, due, lead, after, ringing, advance(age, lo - now));
        }
        expect(0, due-1, due, lead, after, ringing, advance(age, due-1-now));
        expect(-1, due, due, lead, after, ringing, advance(age, due-now));
    }

    private static long advance(long age, long elapsed) {
        if (age < 0) return age;
        return Long.MAX_VALUE - age < elapsed ? Long.MAX_VALUE : age + elapsed;
    }

    private static void intervals() {
        for (int lead : LEAD) for (int after : AFTER) {
            for (long age : AGE) for (boolean ringing : new boolean[]{true, false}) {
                for (long offset : new long[]{0, M, 5*M, lead*M, after*M, (5+after)*M, 7*1440*M}) {
                    for (int d = -1; d <= 1; d++) verify(START, START + offset + d, lead, after, ringing, age);
                }
            }
        }
        System.out.println("PASS 11 lead options x 9 after options, idle/ringing, 9 ages, +/-1 ms boundaries");
        for (int t = 1; t <= MAX; t++) {
            long due = START + t*M;
            expect(START + 1, START, due + 1, t, -1, false, -1);
            expect(0, START, due, t, -1, true, -1);
            expect(0, START, due - 1, t, -1, false, -1);
            expect(-1, START, due, 0, t, true, 0);
            expect(due, START, due + 6*M, 0, t, false, 0);
            expect(START + 1, START, due + 6*M, 0, t, false, t*M - 1);
            expect(0, START, due + 6*M, 0, t, false, t*M);
            expect(0, START, due + 6*M, 0, t, false, t*M + 1);
        }
        System.out.println("PASS every custom minute 1..59999 (999 h 59 min), separately for both settings");
    }

    private static void extremes() {
        for (int bad : INVALID) {
            verify(START, START + 1440*M, bad, bad, true, 0);
            verify(START, START + 1440*M, bad, 5, false, 0);
            verify(START, START + 1440*M, 10, bad, false, 0);
        }
        verify(0, 1, -1, -1, true, Long.MIN_VALUE);
        verify(START, Long.MIN_VALUE, MAX, MAX, false, 0);
        verify(START, 0, 0, -1, false, 0);
        verify(0, Long.MAX_VALUE, MAX, MAX, false, 0);
        verify(Long.MAX_VALUE - 10*M, Long.MAX_VALUE, 0, 60, false, 0);
        verify(Long.MAX_VALUE - 1, Long.MAX_VALUE, MAX, MAX, false, 1);
        verify(Long.MAX_VALUE, Long.MAX_VALUE, 1, -1, false, -1);
        System.out.println("PASS corrupt preferences, stale alarms, negative/maximum ages, extreme Unix timestamps");
    }

    private static void randomized() {
        SplittableRandom rng = new SplittableRandom(4183);
        for (int i = 0; i < 100_000; i++) {
            int lead = rng.nextBoolean() ? LEAD[rng.nextInt(LEAD.length)] : rng.nextInt(MAX+1);
            int after = rng.nextBoolean() ? AFTER[rng.nextInt(AFTER.length)] : rng.nextInt(-1,MAX+1);
            long age = rng.nextBoolean() ? AGE[rng.nextInt(AGE.length)] : rng.nextLong(MAX*M+1);
            long delta = rng.nextBoolean() ? rng.nextLong(-M, 120*M) : rng.nextLong(1, 2*MAX*M);
            long now = i % 4 == 0 ? Long.MAX_VALUE - Math.max(0,delta) : START + rng.nextLong(365*1440*M);
            verify(now, now + delta, lead, after, rng.nextBoolean(), age);
        }
        System.out.println("PASS 100000 randomized combinations (seed 4183), independently searched first eligible time");
    }

    public static void main(String[] args) {
        examples();
        intervals();
        extremes();
        randomized();
        System.out.println("PASS " + calls + " calls to UpcomingPolicy.publication. JVM only, simulated timestamps.");
    }
}
