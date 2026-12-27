package com.omrade.alarmin;

import java.util.Arrays;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Pure millisecond/level calculations used by both preview and the alert service. */
final class AlarmVibrationWave {
    static final String STANDARD = "1000 1000 1000 1000 1000";
    static final long PREVIEW_LIMIT = 30_000L;
    private static final int MAX_STEPS = 4096;
    private static final int STEP_MS = 100;
    private static final int MAX_RAMP_SECONDS = 120;
    private static final Pattern MILLIS = Pattern.compile("[0-9]+");
    private static final Pattern SEPARATOR = Pattern.compile("\\s+|\\s*,\\s*");

    final long[] timings;
    final int[] amplitudes;  // null uses the original off/on Android overload
    final int repeat;
    final long duration;     // up to the end of one full steady cycle

    private AlarmVibrationWave(long[] timings, int[] amplitudes, int repeat, long duration) {
        this.timings = timings;
        this.amplitudes = amplitudes;
        this.repeat = repeat;
        this.duration = duration;
    }

    /**
     * Legacy rows used digit runs, including punctuation as separators. Keep those
     * playable. New editor input accepts only unsigned values and known separators.
     * Blank text selects the default without writing it into the saved string.
     */
    static long[] parse(String text, boolean editor) {
        if (text == null) return null;
        if (editor) {
            if (text.length() > 8192) return null;
            text = text.trim();
            if (text.isEmpty()) text = STANDARD;
        }
        Matcher numbers = MILLIS.matcher(text);
        Matcher separator = editor ? SEPARATOR.matcher(text) : null;
        int previous = 0;
        int count = 0;
        long[] result = new long[8];
        boolean hasPulse = false;
        long total = 0;
        while (numbers.find()) {
            if (editor && (count == 0 ? numbers.start() != 0
                    : !separator.region(previous, numbers.start()).matches())) return null;
            if (count >= (editor ? 512 : MAX_STEPS)) return null;
            long value;
            try {
                value = Long.parseLong(numbers.group());
            } catch (NumberFormatException e) {
                return null;
            }
            if (value > Long.MAX_VALUE - total) return null;
            total += value;
            if (editor && total > 3_600_000L) return null;
            if ((count & 1) != 0 && value > 0) hasPulse = true;
            if (count == result.length) result = Arrays.copyOf(result, count * 2);
            result[count++] = value;
            previous = numbers.end();
        }
        if (!hasPulse || (editor && previous != text.length())) return null;
        return Arrays.copyOf(result, count);
    }

    static int amplitude(boolean supported, int strength) {
        // Android DEFAULT_AMPLITUDE is -1. Zero is reserved for pauses.
        if (!supported || strength < 1 || strength > 100) return -1;
        return (strength * 255 + 50) / 100;
    }

    private static long cycleLength(long[] pattern) {
        long total = 0;
        for (long value : pattern) total += value;
        return total;
    }

    /** Bound the one Binder payload before expanding sub-second cycles. */
    private static int capacity(long[] pattern, long period, long ramp) {
        if (ramp == 0) return pattern.length;
        if (period <= 0 || period > Long.MAX_VALUE / 2) return 0;
        long nonZero = 0;
        for (long t : pattern) if (t > 0) nonZero++;
        long ascendingCycles = (ramp - 1) / period + 1;
        long bound = nonZero * (ascendingCycles + 1) + ramp / STEP_MS + 1;
        return bound <= MAX_STEPS ? (int) bound : 0;
    }

    static boolean canRamp(long[] pattern, int seconds) {
        return pattern != null && seconds >= 0 && seconds <= MAX_RAMP_SECONDS
                && capacity(pattern, cycleLength(pattern), seconds * 1000L) != 0;
    }

    /**
     * The prefix is a whole number of original cycles. During the ramp only
     * active segments are subdivided. A complete unchanged cycle at target
     * level follows, with the repeat point exactly on its first segment.
     */
    static AlarmVibrationWave plan(long[] pattern, boolean supported, int strength, int seconds, boolean preview) {
        int target = amplitude(supported, strength);
        long period = cycleLength(pattern);
        long ramp = target > 0 && canRamp(pattern, seconds) ? seconds * 1000L : 0;
        if (ramp == 0) {
            long[] times = pattern;
            long duration = period;
            if (preview && period > PREVIEW_LIMIT) {
                long time = 0;
                int index = 0;
                while (pattern[index] < PREVIEW_LIMIT - time) time += pattern[index++];
                times = Arrays.copyOf(pattern, index + 1);
                times[index] = PREVIEW_LIMIT - time;
                duration = PREVIEW_LIMIT;
            }
            int[] levels = null;
            if (target > 0) {
                levels = new int[times.length];
                for (int i = 1; i < levels.length; i += 2) levels[i] = target;
            }
            return new AlarmVibrationWave(times, levels, preview ? -1 : 0, duration);
        }

        int max = capacity(pattern, period, ramp);
        long[] times = new long[max];
        int[] levels = new int[max];
        long elapsed = 0;
        int startLevel = Math.max(1, target / 10);
        int count = 0;
        int repeatAt = -1;
        do {
            if (elapsed >= ramp) repeatAt = count;
            for (int i = 0; i < pattern.length; i++) {
                boolean pulse = (i & 1) != 0;
                long left = pattern[i];
                while (left > 0) {
                    long part = left;
                    int level = pulse ? target : 0;
                    if (pulse && elapsed < ramp) {
                        part = Math.min(left, Math.min(STEP_MS, ramp - elapsed));
                        level = startLevel + (int) ((target - startLevel) * elapsed / ramp);
                    }
                    if (preview) part = Math.min(part, PREVIEW_LIMIT - elapsed);
                    times[count] = part;
                    levels[count++] = level;
                    elapsed += part;
                    left -= part;
                    if (preview && elapsed == PREVIEW_LIMIT) {
                        return new AlarmVibrationWave(Arrays.copyOf(times, count),
                                Arrays.copyOf(levels, count), -1, elapsed);
                    }
                }
            }
        } while (repeatAt == -1);
        return new AlarmVibrationWave(Arrays.copyOf(times, count), Arrays.copyOf(levels, count),
                preview ? -1 : repeatAt, elapsed);
    }
}
