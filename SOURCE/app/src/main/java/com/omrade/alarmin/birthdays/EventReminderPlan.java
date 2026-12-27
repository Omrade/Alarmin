package com.omrade.alarmin.birthdays;

import java.time.LocalDate;

/** Determines the civil day of a reminder independently of the alarm clock and time zone. */
final class EventReminderPlan {
    private EventReminderPlan() {}

    static LocalDate firstDeliveryDay(LocalDate occurrence, LocalDate from, int leadDays,
            boolean everyDay) {
        if (occurrence == null || occurrence.isBefore(from)) return null;
        LocalDate first = occurrence.minusDays(leadDays);
        if (!first.isBefore(from)) return first;
        return everyDay ? from : occurrence;
    }

    static boolean dueOn(LocalDate occurrence, LocalDate today, int leadDays, boolean everyDay) {
        return today.equals(firstDeliveryDay(occurrence, today, leadDays, everyDay));
    }
}
