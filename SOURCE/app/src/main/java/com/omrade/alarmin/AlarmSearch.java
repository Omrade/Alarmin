package com.omrade.alarmin;

import java.util.Locale;

/** AlarmClock time queries can specify any subset of the fields. No fuzzy cancellation. */
final class AlarmSearch {
    final Integer hour, minute;
    final Boolean pm;
    AlarmSearch(Integer hour, Integer minute, Boolean pm) {
        if (hour == null && minute == null && pm == null) throw new IllegalArgumentException();
        if (hour != null && (hour < 0 || hour > 23) || minute != null && (minute < 0 || minute > 59))
            throw new IllegalArgumentException();
        if (hour != null && pm != null && ((hour > 12 && !pm) || (hour == 0 && pm)))
            throw new IllegalArgumentException();
        this.hour = hour;
        this.minute = minute;
        this.pm = pm;
    }
    boolean ambiguous() { return pm == null && hour != null && hour >= 1 && hour <= 12; }
    boolean matches(int clockHour, int clockMinute) {
        if (minute != null && minute != clockMinute) return false;
        if (pm != null && pm != (clockHour >= 12)) return false;
        if (hour == null) return true;
        if (hour >= 1 && hour <= 12) return hour % 12 == clockHour % 12;
        return hour == clockHour;
    }
    static boolean contains(String name, String phrase) {
        return name != null && name.toLowerCase(Locale.ROOT).contains(phrase.toLowerCase(Locale.ROOT));
    }
}
