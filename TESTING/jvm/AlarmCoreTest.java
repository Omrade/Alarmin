package com.omrade.alarmin;

import java.time.Instant;
import java.time.ZoneId;
import java.util.Arrays;

public final class AlarmCoreTest {
    private static int cases;
    private static long at(String time) { return Instant.parse(time).toEpochMilli(); }
    private static void test(boolean ok) {
        ++cases;
        if (!ok) throw new AssertionError("case " + cases);
    }
    private static void calendar() {
        ZoneId zone = ZoneId.of("Europe/Berlin");
        long start = at("2024-03-30T00:00:00Z");
        long spring = at("2024-03-31T01:30:00Z");
        long autumn = at("2024-10-27T01:30:00Z");
        // Gap jumps by one hour. Autumn overlap rings once, using the later UTC instant.
        test(ScheduleCalendar.nextAlarm(start, 150, start + 2 * 3600000, 50, 0, 0, 5, 2, zone) == spring);
        test(ScheduleCalendar.nextAlarm(start, 150, autumn - 3600000, 50, 0, 0, 5, 2, zone) == autumn);
        test(ScheduleCalendar.nextAlarm(start, 150, autumn, 50, 0, 0, 5, 2, zone) == autumn + 86400000);
        test(ScheduleCalendar.nextAlarm(start, 150, start, 100, 65, 0, 5, 2, zone) == at("2024-04-01T00:30:00Z"));
        test(ScheduleCalendar.nextAlarm(start, 150, start, 100, 127, 0, 5, 2, zone) == 0L);
        test(ScheduleCalendar.nextAlarm(start, 150, start, 150, 0, 1 << 14, 5, 2, zone) == at("2024-04-15T00:30:00Z"));
        test(ScheduleCalendar.nextAlarm(start, 150, spring, 200, 0, 0, 2, 2, zone) == at("2024-04-03T00:30:00Z"));
        // 00:30 in UTC+7 belongs to the following calendar date.
        test(ScheduleCalendar.rebaseAlarm(at("2024-04-01T17:30:00Z"), 7 * 3600000, 30, zone)
                == at("2024-04-01T22:30:00Z"));
        long tap = at("2024-04-02T07:00:10.123Z");
        test(ScheduleCalendar.snoozeAt(tap, 5) == at("2024-04-02T07:05:10.123Z"));
        for (int minutes = 1; minutes <= 1440; minutes++) {
            test(ScheduleCalendar.snoozeAt(tap, minutes) - tap == minutes * 60_000L);
        }
        for (int minutes : new int[]{-1, 0, 1441}) {
            try { ScheduleCalendar.snoozeAt(tap, minutes); test(false); }
            catch (IllegalArgumentException expected) { test(true); }
        }
        try { ScheduleCalendar.snoozeAt(Long.MAX_VALUE, 1); test(false); }
        catch (ArithmeticException expected) { test(true); }
    }

    private static void vibration() {
        long[] source = {0, 200, 100, 300};
        test(Arrays.equals(source, AlarmVibrationWave.parse("0, 200 100,300", true)));
        test(Arrays.equals(source, AlarmVibrationWave.parse("0;200:100-300", false)));
        for (String invalid : new String[]{"100", "-1 100", "3 0 4 0", "0 3600001", "0 99999999999999999999"})
            test(AlarmVibrationWave.parse(invalid, true) == null);
        AlarmVibrationWave plain = AlarmVibrationWave.plan(source, false, 75, 4, false);
        test(plain.amplitudes == null && plain.repeat == 0 && Arrays.equals(source, plain.timings));
        test(!AlarmVibrationWave.canRamp(new long[]{0, 1}, 120));
        AlarmVibrationWave preview = AlarmVibrationWave.plan(new long[]{0, 60000}, true, 80, 120, true);
        test(preview.repeat == -1 && preview.duration == 30_000);
        for (int strength = 1; strength <= 100; strength++) {
            for (int sec = 1; sec <= 120; sec++) {
                AlarmVibrationWave wave = AlarmVibrationWave.plan(source, true, strength, sec, false);
                test(wave.timings.length == wave.amplitudes.length && wave.timings.length <= 4096);
                long elapsed = 0;
                for (int i = 0; i < wave.timings.length; i++) {
                    if (i == wave.repeat) test(elapsed >= sec * 1000L && elapsed % 600 == 0);
                    boolean pause = elapsed % 600 >= 200 && elapsed % 600 < 300;
                    if ((wave.amplitudes[i] == 0) != pause || wave.timings[i] <= 0)
                        throw new AssertionError("Pulse timing mismatch");
                    elapsed += wave.timings[i];
                }
                test(wave.repeat > 0 && elapsed == wave.duration);
                test(wave.amplitudes[wave.repeat] == AlarmVibrationWave.amplitude(true, strength));
            }
        }
    }

    private static void gestures() {
        AlarmGestures gestures = new AlarmGestures(false, true);
        float[] up = {0, 0, 9.8f}, down = {0, 0, -9.8f};
        test(gestures.accept(0, up) == 0 && gestures.accept(200_000_000L, up) == 0);
        test(gestures.accept(240_000_000L, down) == 0 && gestures.accept(300_000_000L, down) == 0);
        test(gestures.accept(400_000_000L, down) == AlarmGestures.FLIP);
        test(gestures.accept(500_000_000L, down) == 0);
        gestures.reset();
        test(gestures.accept(0, up) == 0 && gestures.accept(300_000_000L, up) == 0);
        test(gestures.accept(400_000_000L, down) == 0 && gestures.accept(600_000_000L, down) == 0);
    }

    public static void main(String[] args) {
        calendar();
        vibration();
        gestures();
        System.out.println("PASS " + cases + " schedule, snooze, vibration and gesture checks");
    }
}
