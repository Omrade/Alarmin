package com.omrade.alarmin.birthdays;

import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.MonthDay;
import java.time.Period;
import java.time.Year;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** A contact's civil anniversary date, with an optional original year. */
public final class ContactEventDate {
    private static final Pattern YEARLESS = Pattern.compile("(?:--)?([0-9]{2})-([0-9]{2})");
    private static final Pattern BASIC_YEARLESS = Pattern.compile("--([0-9]{2})([0-9]{2})");
    private static final Pattern TIME = Pattern.compile(
            "([0-9]{2})(:?)([0-9]{2})(?:\\2([0-9]{2})(?:\\.?[0-9]{1,9})?)?"
            + "(Z|[+-][0-9]{2}(?::?[0-9]{2})?)?");

    final MonthDay monthDay;
    final LocalDate original;

    private ContactEventDate(MonthDay monthDay, LocalDate original) {
        this.monthDay = monthDay;
        this.original = original;
    }

    public LocalDate originalDate() {
        return original;
    }

    public static ContactEventDate parse(String value) {
        if (value == null) return null;
        String text = value.trim();
        int separator = text.indexOf('T');
        if (separator >= 0) {
            if (!validTime(text.substring(separator + 1))) return null;
            // Sync adapters can append an Exchange/ISO time. Keep the date they stored.
            text = text.substring(0, separator);
        }
        try {
            Matcher partial = YEARLESS.matcher(text);
            if (!partial.matches()) partial = BASIC_YEARLESS.matcher(text);
            if (partial.matches()) {
                MonthDay monthDay = MonthDay.of(Integer.parseInt(partial.group(1)),
                        Integer.parseInt(partial.group(2)));
                return new ContactEventDate(monthDay, null);
            }
            if (!text.matches("[0-9]{4}(?:-[0-9]{2}-[0-9]{2}|[0-9]{4})")) return null;
            LocalDate original = LocalDate.parse(text, text.length() == 8
                    ? DateTimeFormatter.BASIC_ISO_DATE : DateTimeFormatter.ISO_LOCAL_DATE);
            if (original.getYear() < 1) return null;
            return new ContactEventDate(MonthDay.from(original), original);
        } catch (DateTimeException exception) {
            return null;
        }
    }

    private static boolean validTime(String text) {
        Matcher match = TIME.matcher(text);
        if (!match.matches()) return false;
        try {
            String seconds = match.group(4);
            LocalTime.of(Integer.parseInt(match.group(1)), Integer.parseInt(match.group(3)),
                    seconds == null ? 0 : Integer.parseInt(seconds));
            if (match.group(5) != null) ZoneOffset.of(match.group(5));
            return true;
        } catch (DateTimeException exception) {
            return false;
        }
    }

    public LocalDate nextOnOrAfter(LocalDate from) {
        if (original != null && original.isAfter(from)) return original;
        int year = from.getYear();
        while (true) {
            if (monthDay.isValidYear(year)) {
                LocalDate candidate = monthDay.atYear(year);
                if (!candidate.isBefore(from)) return candidate;
            }
            if (year == Year.MAX_VALUE) return null;
            year++;
        }
    }

    public int ageOn(LocalDate today) {
        return original == null || today.isBefore(original) ? -1 : Period.between(original, today).getYears();
    }
}
