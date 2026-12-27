package com.omrade.alarmin;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;

/** Computes Alarmin occurrences from stored dates, local times, and repeat settings. */
public final class ScheduleCalendar {
    private static final int WEEKLY = 100;
    private static final int MONTHLY = 150;
    private static final int SHIFT_SCHEDULE = 200;
    private static final int MIN_SHIFT_DAYS = 1;
    private static final int MAX_SHIFT_DAYS = 14;
    private static final int SEARCH_DAYS = 65;

    private ScheduleCalendar() {}

    /** Preserve seconds and milliseconds. All commands measure the delay from the actual tap. */
    public static long snoozeAt(long requestedAt, int minutes) {
        if (minutes < 1 || minutes > 1440) throw new IllegalArgumentException("Invalid snooze interval");
        return Math.addExact(requestedAt, minutes * 60_000L);
    }

    public static long nextAlarm(long startDateMillisUtc, int minuteOfDay, long afterMillis,
            int repeatId, int weeklyExcludeMask, int monthlyIncludeMask, int workDays, int restDays) {
        return nextAlarm(startDateMillisUtc, minuteOfDay, afterMillis,
                repeatId, weeklyExcludeMask, monthlyIncludeMask, workDays, restDays,
                ZoneId.systemDefault());
    }

    static long nextAlarm(long startDateMillisUtc, int minuteOfDay, long afterMillis,
            int repeatId, int weeklyExcludeMask, int monthlyIncludeMask, int workDays, int restDays,
            ZoneId zone) {
        LocalDate anchor = Instant.ofEpochMilli(startDateMillisUtc).atOffset(ZoneOffset.UTC).toLocalDate();
        return next(anchor, timeAtMinute(minuteOfDay), afterMillis,
                repeatId, weeklyExcludeMask, monthlyIncludeMask, workDays, restDays, zone);
    }

    public static long nextFromInstant(long startMillis, long afterMillis, int repeatId,
            int weeklyExcludeMask, int monthlyIncludeMask, int workDays, int restDays) {
        ZoneId zone = ZoneId.systemDefault();
        ZonedDateTime anchor = Instant.ofEpochMilli(startMillis).atZone(zone);
        LocalTime time = anchor.toLocalTime().truncatedTo(ChronoUnit.MINUTES);
        return next(anchor.toLocalDate(), time, afterMillis,
                repeatId, weeklyExcludeMask, monthlyIncludeMask, workDays, restDays, zone);
    }

    public static long rebaseAlarm(long nextMillis, int previousOffsetMillis, int minuteOfDay) {
        return rebaseAlarm(nextMillis, previousOffsetMillis, minuteOfDay, ZoneId.systemDefault());
    }

    public static long rebaseAlarm(long nextMillis, int previousOffsetMillis, int minuteOfDay, ZoneId zone) {
        // The stored offset describes the pending occurrence, even if its old zone has DST.
        LocalDate wallDate = Instant.ofEpochMilli(nextMillis).plusMillis(previousOffsetMillis)
                .atOffset(ZoneOffset.UTC).toLocalDate();
        return resolve(wallDate, timeAtMinute(minuteOfDay), zone).toInstant().toEpochMilli();
    }

    private static long next(LocalDate anchor, LocalTime time, long afterMillis, int repeatId,
            int weeklyExcludeMask, int monthlyIncludeMask, int workDays, int restDays, ZoneId zone) {
        LocalDate date = Instant.ofEpochMilli(afterMillis).atZone(zone).toLocalDate();
        if (date.isBefore(anchor)) {
            date = anchor;
        }
        int work = clampShiftDays(workDays);
        int cycle = work + clampShiftDays(restDays);

        for (int checked = 0; checked < SEARCH_DAYS; checked++, date = date.plusDays(1)) {
            if (!includes(date, anchor, repeatId, weeklyExcludeMask, monthlyIncludeMask, work, cycle)) {
                continue;
            }
            ZonedDateTime occurrence = resolve(date, time, zone);
            // Some zones historically skipped an entire date. Do not ring a missing date on its successor.
            if (occurrence.toLocalDate().equals(date) || date.atStartOfDay(zone).toLocalDate().equals(date)) {
                long millis = occurrence.toInstant().toEpochMilli();
                if (millis > afterMillis) {
                    return millis;
                }
            }
        }
        return 0L;
    }

    private static boolean includes(LocalDate date, LocalDate anchor, int repeatId,
            int weeklyExcludeMask, int monthlyIncludeMask, int workDays, int cycleDays) {
        switch (repeatId) {
            case WEEKLY:
                DayOfWeek weekday = date.getDayOfWeek();
                int sundayFirstIndex = weekday.getValue() % 7;
                return (weeklyExcludeMask & (1 << sundayFirstIndex)) == 0;
            case MONTHLY:
                return (monthlyIncludeMask & (1 << (date.getDayOfMonth() - 1))) != 0;
            case SHIFT_SCHEDULE:
                return ChronoUnit.DAYS.between(anchor, date) % cycleDays < workDays;
            default:
                return true;
        }
    }

    private static int clampShiftDays(int days) {
        return Math.max(MIN_SHIFT_DAYS, Math.min(MAX_SHIFT_DAYS, days));
    }

    private static LocalTime timeAtMinute(int minutes) {
        int validMinutes = Math.max(0, Math.min(1_439, minutes));
        return LocalTime.of(validMinutes / 60, validMinutes % 60);
    }

    private static ZonedDateTime resolve(LocalDate date, LocalTime time, ZoneId zone) {
        // Calendar selected the later offset in overlaps. A gap shifts this occurrence by the gap duration.
        return date.atTime(time).atZone(zone).withLaterOffsetAtOverlap();
    }
}
