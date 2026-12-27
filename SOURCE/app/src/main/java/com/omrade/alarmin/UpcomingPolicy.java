package com.omrade.alarmin;

/** Pure timing rules for the optional status notification. All timestamps are in ms. */
public final class UpcomingPolicy {
    private UpcomingPolicy() {}
    public static final long WAIT_FOR_FINISH = -1;
    public static final long SHOW = 0;
    private static final long MINUTE = 60_000L;

    /** Return a future wall time, SHOW, or WAIT_FOR_FINISH (also used for expired rows). */
    public static long publication(long now, long due, int lead, int after,
                                   boolean ringing, long sinceFinish) {
        if (due <= now) return WAIT_FOR_FINISH;
        if (lead < 0 || lead > 59999) lead = 0;
        if (after < -1 || after > 59999) after = -1;
        if (after >= 0 && ringing) return WAIT_FOR_FINISH;
        long at = lead == 0 ? now : due - lead * MINUTE;
        if (after > 0 && sinceFinish >= 0) {
            long remaining = after * MINUTE - sinceFinish;
            // Keep up to five minutes for a skip, but never start before the lead window.
            long latest = due - 5 * MINUTE;
            if (remaining > 0 && latest > now) at = Math.max(at, now + Math.min(latest - now, remaining));
        }
        return at <= now ? SHOW : at;
    }
}
