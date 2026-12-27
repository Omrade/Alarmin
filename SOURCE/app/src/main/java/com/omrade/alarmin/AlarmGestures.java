package com.omrade.alarmin;

/** Evaluates motion from a single alarm's accelerometer subscription. */
public final class AlarmGestures {
    public static final int SHAKE = 1;
    public static final int FLIP = 2;

    private static final long SHAKE_SAMPLE_MILLIS = 100;
    private static final long SHAKE_TIMEOUT_MILLIS = 500;
    private static final int SHAKE_IMPULSES = 5;
    private static final double SHAKE_DELTA_PER_MILLISECOND = 0.07;

    private static final long FACE_STABILITY_MILLIS = 160;
    private static final long MAX_FACE_SAMPLE_GAP_MILLIS = 250;
    private static final double FLAT_Z_RATIO = Math.cos(Math.toRadians(20));
    private static final double MIN_GRAVITY_SQUARED = 6.5 * 6.5;
    private static final double MAX_GRAVITY_SQUARED = 13.0 * 13.0;

    private final boolean shakeEnabled;
    private final boolean flipEnabled;
    private long lastEventMillis = -1;
    private long lastShakeSample = -1;
    private long lastImpact = -1;
    private float lastX;
    private float lastY;
    private float lastZ;
    private int impacts;
    private int stableFace;
    private int candidateFace;
    private long faceSince;

    public AlarmGestures(boolean shakeEnabled, boolean flipEnabled) {
        this.shakeEnabled = shakeEnabled;
        this.flipEnabled = flipEnabled;
    }

    public void reset() {
        lastEventMillis = -1;
        lastShakeSample = -1;
        lastImpact = -1;
        impacts = 0;
        stableFace = 0;
        candidateFace = 0;
        faceSince = 0;
    }

    public int accept(long eventNanos, float[] acceleration) {
        long millis = eventNanos / 1_000_000L;
        if (acceleration == null || acceleration.length < 3 || millis <= lastEventMillis) {
            return 0;
        }
        float x = acceleration[0];
        float y = acceleration[1];
        float z = acceleration[2];
        if (!Float.isFinite(x) || !Float.isFinite(y) || !Float.isFinite(z)) {
            return 0;
        }
        if (lastEventMillis >= 0 && millis - lastEventMillis > MAX_FACE_SAMPLE_GAP_MILLIS) {
            candidateFace = 0;
        }
        lastEventMillis = millis;
        if (shakeEnabled && shake(millis, x, y, z)) {
            return SHAKE;
        }
        return flipEnabled && flip(millis, x, y, z) ? FLIP : 0;
    }

    private boolean shake(long millis, float x, float y, float z) {
        long elapsed = millis - lastShakeSample;
        if (lastShakeSample >= 0 && elapsed < SHAKE_SAMPLE_MILLIS) {
            return false;
        }
        double dx = (double) x - lastX;
        double dy = (double) y - lastY;
        double dz = (double) z - lastZ;
        boolean comparable = lastShakeSample >= 0 && elapsed <= SHAKE_TIMEOUT_MILLIS;
        lastShakeSample = millis;
        lastX = x;
        lastY = y;
        lastZ = z;
        if (lastImpact >= 0 && millis - lastImpact > SHAKE_TIMEOUT_MILLIS) {
            impacts = 0;
        }
        double threshold = elapsed * SHAKE_DELTA_PER_MILLISECOND;
        if (!comparable || dx * dx + dy * dy + dz * dz <= threshold * threshold) {
            return false;
        }
        lastImpact = millis;
        if (++impacts < SHAKE_IMPULSES) {
            return false;
        }
        impacts = 0;
        return true;
    }

    private boolean flip(long millis, float x, float y, float z) {
        double normalSquared = (double) z * z;
        double magnitudeSquared = (double) x * x + (double) y * y + normalSquared;
        boolean flat = magnitudeSquared >= MIN_GRAVITY_SQUARED && magnitudeSquared <= MAX_GRAVITY_SQUARED
                && normalSquared >= FLAT_Z_RATIO * FLAT_Z_RATIO * magnitudeSquared;
        int face = flat ? (z > 0 ? 1 : -1) : 0;
        if (face != candidateFace) {
            candidateFace = face;
            faceSince = millis;
            return false;
        }
        if (face == 0 || face == stableFace || millis - faceSince < FACE_STABILITY_MILLIS) {
            return false;
        }
        boolean changed = stableFace != 0;
        stableFace = face;
        return changed;
    }
}
