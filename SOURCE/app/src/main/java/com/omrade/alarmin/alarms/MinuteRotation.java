package com.omrade.alarmin.alarms;

/**
 * Unwrap a single drag in units of minutes. The first point selects a minute in
 * the existing hour. Only subsequent motion can carry across an hour boundary.
 */
public final class MinuteRotation {
    private double previous = Double.NaN;
    private double position;
    private final double touchSlop;
    private double dragThreshold;

    public MinuteRotation(double touchSlop) {
        this.touchSlop = touchSlop;
    }


    public void reset() {
        previous = Double.NaN;
        dragThreshold = 0;
    }

    /** Coordinates relative to the centre, with y increasing down the screen. */
    public int sample(int time, double x, double y) {
        double angle = Math.atan2(x, -y) * (30.0 / Math.PI);
        if (Double.isNaN(previous)) {
            // The same jitter sweeps a larger angle near the spindle. Keep a deliberate
            // single-tick drag possible even on a small face.
            double slopMinutes = touchSlop * (30.0 / Math.PI) / Math.hypot(x, y);
            dragThreshold = Math.min(.9, Math.max(.45, slopMinutes));
            long tick = Math.round(angle);
            // Anchor to the nearest tick, even within half a minute of twelve.
            position = time / 60 * 60 + Math.floorMod((int)tick, 60) + (angle - tick);
        } else {
            double delta = angle - previous;
            if (delta > 30) delta -= 60;
            if (delta < -30) delta += 60;
            // Do not turn a stationary tap near a rounding boundary into an hour change.
            if (Math.abs(delta) < dragThreshold) return time;
            dragThreshold = 0;
            position += delta;
        }
        previous = angle;
        return Math.floorMod((int)Math.round(position), 1440);
    }

    /** Fractional progress for both hands while the digital readout stays integral. */
    public float fraction() {
        return Double.isNaN(previous) ? 0f : (float)(position - Math.round(position));
    }
}
