package com.omrade.alarmin.clock;

import java.text.Normalizer;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Locale;
import java.util.regex.Pattern;

/** All rows use the same instant, including the local row. Never persist an offset. */
public final class WorldTime {
    private static final Pattern MARKS = Pattern.compile("\\p{M}+");
    private static final Pattern SEPARATORS = Pattern.compile("[^\\p{L}\\p{N}]+");

    private WorldTime() {}

    public static ZonedDateTime at(long millis, String zoneId) {
        return Instant.ofEpochMilli(millis).atZone(ZoneId.of(zoneId));
    }

    /** Examples: London to New York is −05:00 or −04:00 during different DST periods. */
    public static String difference(ZonedDateTime local, ZonedDateTime city, Locale locale) {
        int seconds = city.getOffset().getTotalSeconds() - local.getOffset().getTotalSeconds();
        int minutes = Math.abs(seconds) / 60;
        return String.format(locale, "%s%02d:%02d", seconds < 0 ? "−" : "+", minutes / 60, minutes % 60);
    }

    /** Search both CLDR city names and IANA spellings (São Paulo, Sao_Paulo, Нью-Йорк). */
    public static String normalize(String text) {
        String decomposed = Normalizer.normalize(text.toLowerCase(Locale.ROOT), Normalizer.Form.NFD);
        return SEPARATORS.matcher(MARKS.matcher(decomposed).replaceAll("")).replaceAll(" ").trim();
    }
}
