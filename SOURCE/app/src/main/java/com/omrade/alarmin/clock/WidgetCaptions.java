package com.omrade.alarmin.clock;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.format.DateFormat;
import android.text.style.StyleSpan;
import android.text.style.TypefaceSpan;
import android.util.TypedValue;
import android.view.View;
import android.widget.RemoteViews;

import com.omrade.alarmin.PlatformAlarm;
import com.omrade.alarmin.R;
import com.omrade.alarmin.UiSettings;
import com.omrade.alarmin.database.DatabaseProvider;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Calendar;
import java.util.Locale;
import java.util.TimeZone;

/** Reserve separate rows for labels. The actual clock stays a native launcher child. */
public final class WidgetCaptions {
    private static final String[] DATES = {
            "EEE, d MMM", "EEEE, d MMMM", "dd.MM.yyyy", "d MMM yyyy",
            "d MMMM", "dd.MM", "EEE", "EEEE"
    };

    private WidgetCaptions() {}

    public static String dateExample(Context c, int format) {
        return new java.text.SimpleDateFormat(DATES[format], c.getResources().getConfiguration()
                .getLocales().get(0)).format(new java.util.Date());
    }

    private static long nextAlarm(Context c) {
        try (var rows = c.getContentResolver().query(DatabaseProvider.CONTENT_URI_ALARMS,
                new String[]{"_id", "next_millis"}, "_id>0 AND state_id IN (1,2) AND next_millis>0",
                null, "next_millis,_id")) {
            if (rows != null && PlatformAlarm.findNext(rows)) return rows.getLong(1);
        } catch (RuntimeException unavailable) {
            android.util.Log.w("AlarminClocks", "Next alarm unavailable", unavailable);
        }
        return 0;
    }

    private static String alarmLabel(Context c, long at, int format, long now) {
        String time = DateFormat.getTimeFormat(c).format(new java.util.Date(at));
        if (format == 0) return time;
        ZoneId zone = ZoneId.systemDefault();
        LocalDate day = Instant.ofEpochMilli(at).atZone(zone).toLocalDate();
        LocalDate today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate();
        Locale locale = c.getResources().getConfiguration().getLocales().get(0);
        String prefix;
        if (format == 1 && day.equals(today)) prefix = c.getString(R.string.today);
        else if (format == 1 && day.equals(today.plusDays(1))) prefix = c.getString(R.string.tomorrow);
        else if (format == 2 || (format == 1 && day.isBefore(today.plusDays(7)))) {
            String name = DateFormat.format("EEE", at).toString();
            prefix = name.substring(0, 1).toUpperCase(locale) + name.substring(1);
        } else prefix = DateFormat.format("dd.MM", at).toString();
        return prefix + " " + time;
    }

    private record Style(int layout, String font, boolean bold, int size, int gap,
                         int ink, int plate, int accent, int icon) {}

    private static Style palette(Context c, int face, int selected) {
        int type = selected != 0 ? selected : switch (face) {
            case 0 -> 2;
            case 1 -> 3;
            case 2 -> 4;
            default -> 1;
        };
        boolean dark = type == 1 ? Color.luminance(c.getColor(R.color.widget_digit_container)) < .4
                : UiSettings.darkComponent(c, type == 4, UiSettings.appDark(c));
        return switch (type) {
            case 2 -> new Style(R.layout.widget_info_classic, "serif", true, 14, 2,
                    dark ? 0xfffff1d8 : 0xff382111, dark ? 0xff30292a : 0xfffcf3dc,
                    dark ? 0xffffb48d : 0xff87381f, R.drawable.widget_caption_alarm);
            case 3 -> new Style(R.layout.widget_info_roman, "serif", false, 15, 3,
                    dark ? 0xffffe7b5 : 0xff482e14, dark ? 0xff352312 : 0xffffedc5,
                    dark ? 0xffedc17a : 0xff79501c, R.drawable.widget_caption_alarm);
            case 4 -> new Style(R.layout.widget_info_drum, "monospace", true, 12, 1,
                    dark ? 0xffeff2f5 : 0xff17191f, dark ? 0xff25272d : 0xffe6e8ed,
                    dark ? 0xffffbc91 : 0xff8a391f, R.drawable.ex_symbol_alarm);
            default -> new Style(R.layout.widget_info_material, "sans-serif-medium", false, 13, 2,
                    c.getColor(R.color.widget_digit_ink), c.getColor(R.color.widget_digit_container),
                    c.getColor(R.color.widget_dial_primary), R.drawable.ex_symbol_alarm);
        };
    }

    private static int px(Context c, int dp) {
        return Math.round(c.getResources().getDisplayMetrics().density * dp);
    }

    private static float width(Paint p, CharSequence label) {
        return p.measureText(label.toString()) * 1.08f;
    }

    // A TextClock can change its day and month while the provider process is absent.
    private static float dateWidth(Paint p, String pattern, Calendar day, Locale locale) {
        float measured = width(p, DateFormat.format(pattern, day));
        if (!pattern.contains("E") && !pattern.contains("MMM")) return measured;
        var symbols = java.text.DateFormatSymbols.getInstance(locale);
        String sample = pattern.replace("dd", "28").replace("d", "28").replace("yyyy", "2026");
        if (sample.contains("E")) {
            String[] days = sample.contains("EEEE") ? symbols.getWeekdays() : symbols.getShortWeekdays();
            sample = sample.replaceFirst("E+", java.util.regex.Matcher.quoteReplacement(longest(p, days)));
        }
        if (sample.contains("MMM")) {
            String[] months = sample.contains("MMMM") ? symbols.getMonths() : symbols.getShortMonths();
            sample = sample.replaceFirst("M{3,}", java.util.regex.Matcher.quoteReplacement(longest(p, months)));
        }
        return Math.max(measured, width(p, sample.replace("MM", "12")));
    }

    private static String longest(Paint p, String[] choices) {
        String best = "";
        for (String value : choices) if (value != null && p.measureText(value) > p.measureText(best)) best = value;
        return best;
    }

    static RemoteViews compose(Context c, int face, int w, int h, boolean seconds, int opacity,
                               String city, WidgetInfo info) {
        boolean analog = face == 0 || face == 1 || face == 4;
        Style style = palette(c, face, info.style);
        long now = System.currentTimeMillis();
        long next = info.alarm ? nextAlarm(c) : 0;
        int available = h - (analog ? 65 : face == ClockWidgetProvider.WORLD ? 44 : 34);
        int target = Math.round(style.size * Math.min(1.25f, c.getResources().getConfiguration().fontScale)
                * (w >= 245 && h >= 154 ? 1.22f : 1f));
        int gap = style.gap;
        int lines = (info.date ? 1 : 0) + (next > 0 ? 1 : 0);
        boolean compact = w < 130 || available < lines * (target * 1.45f + 2 * gap);
        if (compact) gap = 1;
        int line = Math.max(19, (int) Math.ceil(1.42 * Math.max(10, target)) + 2 * gap);
        boolean date = info.date;
        boolean alarm = next > 0;
        if (lines > 0 && available < line * lines) {
            target = Math.max(10, (int) ((available / lines - 2 * gap) / 1.42f));
            line = Math.max(19, (int) Math.ceil(target * 1.42) + 2 * gap);
            if (available < line * lines && alarm) date = false;
        }
        if (w < 70 || available < line || (!date && !alarm)) {
            return ClockWidgetProvider.face(c, face, w, h, seconds, opacity, city);
        }
        Paint measure = new Paint(Paint.ANTI_ALIAS_FLAG);
        measure.setTypeface(Typeface.create(style.font, style.bold ? Typeface.BOLD : Typeface.NORMAL));
        if (style.layout == R.layout.widget_info_roman) measure.setLetterSpacing(.055f);
        measure.setTextSize(target);
        Calendar clock = Calendar.getInstance();
        if (face == ClockWidgetProvider.WORLD) clock.setTimeZone(TimeZone.getTimeZone(ToolWidget.zone(city)));
        Locale locale = c.getResources().getConfiguration().getLocales().get(0);
        String pattern = DATES[info.dateFormat];
        if (date && (compact || dateWidth(measure, pattern, clock, locale) > w - 20)) {
            pattern = switch (info.dateFormat) {
                case 0, 1 -> "EEE, dd.MM";
                case 6, 7 -> "EEE";
                default -> "dd.MM";
            };
        }
        String text = alarm ? alarmLabel(c, next, info.alarmFormat, now) : "";
        if (alarm && width(measure, text) > w - 36) text = alarmLabel(c, next, 0, now);
        float ratio = 1;
        if (date) ratio = Math.min(ratio, (w - 20) / dateWidth(measure, pattern, clock, locale));
        if (alarm) ratio = Math.min(ratio, (w - 36) / width(measure, text));
        int size = Math.max(10, (int) (target * ratio));
        measure.setTextSize(size);
        if (date && dateWidth(measure, pattern, clock, locale) > w - 20) {
            if (info.dateFormat >= 6) date = false;
            else pattern = "dd.MM";
        }
        if (alarm && width(measure, text) > w - 34) alarm = false;
        if (!alarm && !date) return ClockWidgetProvider.face(c, face, w, h, seconds, opacity, city);

        var views = new RemoteViews(c.getPackageName(), R.layout.widget_info);
        views.setViewVisibility(R.id.widget_info_top, date ? View.VISIBLE : View.GONE);
        views.setViewVisibility(R.id.widget_info_bottom, alarm ? View.VISIBLE : View.GONE);
        int ink = opacity < 50 ? 0xfffaf8ff : style.ink;
        for (int id : new int[]{R.id.widget_info_date_bg, R.id.widget_info_alarm_bg}) {
            views.setInt(id, "setColorFilter", opacity < 50 ? 0xff242131 : style.plate);
            views.setInt(id, "setImageAlpha", WidgetOpacity.alpha(opacity));
        }
        views.removeAllViews(R.id.widget_info_date_slot);
        if (date) {
            var day = new RemoteViews(c.getPackageName(), style.layout);
            int id = R.id.widget_info_date;
            day.setCharSequence(id, "setFormat12Hour", pattern);
            day.setCharSequence(id, "setFormat24Hour", pattern);
            if (face == ClockWidgetProvider.WORLD) day.setString(id, "setTimeZone", ToolWidget.zone(city));
            day.setTextViewTextSize(id, TypedValue.COMPLEX_UNIT_DIP, size);
            day.setTextColor(id, ink);
            day.setViewPadding(id, px(c, 9), px(c, gap), px(c, 9), px(c, gap));
            views.addView(R.id.widget_info_date_slot, day);
        }
        if (alarm) {
            var label = new SpannableString(text);
            label.setSpan(new TypefaceSpan(style.font), 0, text.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            if (style.bold) label.setSpan(new StyleSpan(Typeface.BOLD), 0, text.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            int id = R.id.widget_info_alarm;
            views.setTextViewText(id, label);
            views.setTextColor(id, ink);
            views.setTextViewTextSize(id, TypedValue.COMPLEX_UNIT_DIP, size);
            views.setViewPadding(id, 0, px(c, gap), px(c, 8), px(c, gap));
            views.setImageViewResource(R.id.widget_info_icon, style.icon);
            views.setInt(R.id.widget_info_icon, "setColorFilter", opacity < 50 ? ink : style.accent);
        }
        int remaining = h - line * ((date ? 1 : 0) + (alarm ? 1 : 0));
        views.removeAllViews(R.id.widget_info_face);
        views.addView(R.id.widget_info_face, ClockWidgetProvider.face(c, face, w, remaining, seconds, opacity, city));
        return views;
    }
}
