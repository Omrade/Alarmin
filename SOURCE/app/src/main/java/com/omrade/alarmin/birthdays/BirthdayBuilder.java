package com.omrade.alarmin.birthdays;

import android.content.Context;
import android.text.format.DateFormat;

import java.text.SimpleDateFormat;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

/** Preserves the original presentation while sharing civil date rules with the Events tab. */
public final class BirthdayBuilder {
    private static final int DAYS = com.omrade.alarmin.R.string.days;
    private static final int TODAY = com.omrade.alarmin.R.string.today;
    private static final int TOMORROW = com.omrade.alarmin.R.string.tomorrow;

    private final Context context;
    private final java.text.DateFormat fullFormat;
    private final java.text.DateFormat yearlessFormat;
    private ZoneId zone;
    private LocalDate today;
    private LocalDate occurrence;
    private ContactEventDate event;

    public BirthdayBuilder(Context context) {
        this.context = context;
        Locale locale = context.getResources().getConfiguration().getLocales().get(0);
        fullFormat = DateFormat.getDateFormat(context);
        yearlessFormat = new SimpleDateFormat(DateFormat.getBestDateTimePattern(locale, "MMMMd"), locale);
        onNewDay();
    }

    public void onNewDay() {
        zone = ZoneId.systemDefault();
        today = LocalDate.now(zone);
        TimeZone timeZone = TimeZone.getTimeZone(zone);
        fullFormat.setTimeZone(timeZone);
        yearlessFormat.setTimeZone(timeZone);
    }

    public boolean newBirthday(String value) {
        return setDate(ContactEventDate.parse(value), today);
    }

    boolean setDate(ContactEventDate value, LocalDate from) {
        event = value;
        occurrence = value == null ? null : value.nextOnOrAfter(from);
        return occurrence != null;
    }

    public int getAge() {
        return event == null ? -1 : event.ageOn(today);
    }

    public long getBirthDateMillis() {
        return event == null || event.original == null ? Long.MIN_VALUE : atMidnight(event.original);
    }

    public long getNextDateMillis() {
        return occurrence == null ? Long.MIN_VALUE : atMidnight(occurrence);
    }

    public int getNextMonthCount() {
        return occurrence == null ? 0 : (int) ChronoUnit.DAYS.between(today, occurrence);
    }

    public String getListItemText() {
        int age = getAge();
        int days = getNextMonthCount();
        String remaining;
        if (days == 0) remaining = context.getString(TODAY);
        else if (days == 1) remaining = context.getString(TOMORROW);
        else remaining = days + " " + context.getString(DAYS);
        return getNotifyText() + (age >= 0 ? " (" + age + ")" : "") + " " + remaining;
    }

    public String getNotifyText() {
        if (occurrence == null) return "";
        return event.original == null
                ? yearlessFormat.format(new Date(getNextDateMillis()))
                : fullFormat.format(new Date(getBirthDateMillis()));
    }

    private long atMidnight(LocalDate date) {
        return date.atStartOfDay(zone).toInstant().toEpochMilli();
    }
}
