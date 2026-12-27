package com.omrade.alarmin;

import com.omrade.alarmin.alarms.MinuteRotation;

/** Compare the digital value and both hand positions against elapsed eighths of a minute. */
public final class MinuteRotationTest {
    private static int checks;
    private static int sample(MinuteRotation rotation, int now, double mark) {
        double angle = mark * Math.PI / 30;
        return rotation.sample(now, Math.sin(angle), -Math.cos(angle));
    }

    private static void verify(boolean ok) {
        if (!ok) throw new AssertionError("minute rotation #" + checks);
        checks++;
    }

    public static void main(String[] args) {
        var rotation = new MinuteRotation(0);
        for (int time=0; time<1440; time++) {
            for (int tick=0; tick<60; tick++) {
                rotation.reset();
                int tapped = sample(rotation, time, tick);
                verify(tapped == time/60*60 + tick);
                verify(sample(rotation, tapped, tick) == tapped);
            }
        }
        for (int sign : new int[]{-1,1}) {
            for (int initial : new int[]{0,59,719,720,1439}) {
                rotation.reset();
                int now = sample(rotation,initial,initial%60);
                for (int i=1;i<=8*60*48;i++) {
                    double step = sign * i / 8.0;
                    now = sample(rotation,now,initial%60+step);
                    if (i<4) continue;
                    double ideal = initial + step;
                    // Accept either nearest tick at mathematical half-minute ties.
                    double distance = Math.IEEEremainder(now - ideal, 1440);
                    verify(Math.abs(distance) <= .500001);
                    verify(Math.abs(distance+rotation.fraction()) < .00001);
                    verify(sample(rotation,now,initial%60+step)==now);
                }
            }
        }
        int now = 1439;
        rotation.reset();
        for (int i=0;i<200;i++) {
            now = sample(rotation,now,59);
            verify(now==1439);
            now = sample(rotation,now,0);
            verify(now==0);
        }
        rotation.reset();
        now = sample(rotation,0,-.6);
        verify(now==59);
        verify(sample(rotation,now,-.4)==59);
        rotation.reset();
        verify(sample(rotation,now,0)==0);
        // Inner ring, finger drift smaller than Android's 8dp slop.
        for (int sign : new int[]{-1,1}) {
            rotation = new MinuteRotation(8);
            int start = sign > 0 ? 1439 : 0;
            double initial = -.5 - .1 * sign;
            for (double drift : new double[]{0, .2, .5, .15, .55}) {
                double angle = (initial + sign * drift) * Math.PI/30;
                verify(rotation.sample(start, 36*Math.sin(angle), -36*Math.cos(angle)) == start);
            }
            double angle = (initial + sign) * Math.PI / 30;
            verify(rotation.sample(start, 36*Math.sin(angle), -36*Math.cos(angle)) == 1439-start);
        }
        System.out.println("PASS "+checks+" minute rotation checks including fractional hand positions, taps and 48 turns");
    }
}
