package com.omrade.alarmin.events;

import com.omrade.alarmin.R;

import java.time.LocalDate;
import java.time.MonthDay;

/** Calendar dates are civil dates and do not move when the device time zone changes. */
public final class EventDates {
    private EventDates() {}

    public static LocalDate next(EventStore.Event event, LocalDate from) {
        return next(event.month, event.day, event.year, event.yearly, from);
    }

    public static LocalDate next(int month, int day, int year, boolean yearly, LocalDate from) {
        if (!yearly) {
            LocalDate once = LocalDate.of(year, month, day);
            return once.isBefore(from) ? null : once;
        }
        LocalDate anchor = year > 0 ? LocalDate.of(year, month, day) : from;
        LocalDate threshold = anchor.isAfter(from) ? anchor : from;
        MonthDay monthDay = MonthDay.of(month, day);
        for (int candidate = threshold.getYear(); candidate <= 9999; candidate++) {
            if (monthDay.isValidYear(candidate)) {
                LocalDate date = monthDay.atYear(candidate);
                if (!date.isBefore(threshold)) return date;
            }
        }
        return null;
    }
}
