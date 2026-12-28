package com.omrade.alarmin;

import com.omrade.alarmin.clock.Stopwatch;
import com.omrade.alarmin.clock.Stopwatch.Command;
import com.omrade.alarmin.clock.Stopwatch.Phase;

public final class StopwatchTest {
    private static int checks;
    private static void verify(boolean ok) {
        if (!ok) throw new AssertionError("stopwatch #" + checks);
        checks++;
    }

    public static void main(String[] args) {
        Stopwatch zero = Stopwatch.ZERO;
        verify(zero.isEmpty() && !zero.isRunning() && zero.elapsedAt(500) == 0);
        verify(zero.lap(1) == zero && zero.pause(2) == zero);
        Stopwatch run = zero.start(500, 7);
        verify(run.start(520, 7) == run && run.lap(500) == run);
        Stopwatch one = run.lap(1024);
        verify(run.lapCount() == 0 && one.lapCount() == 1 && one.lapDuration(0) == 524);
        verify(one.lap(1024) == one && one.elapsedAt(1025) == 525);
        Stopwatch paused = one.pause(1624);
        verify(!paused.isRunning() && paused.elapsedAt(20000) == 1124 && paused.lap(22000) == paused);
        // Each button has one legal phase. Stale clicks and unavailable commands do nothing.
        verify(zero.phase() == Phase.READY && run.phase() == Phase.RUNNING && paused.phase() == Phase.PAUSED);
        for (Stopwatch watch : new Stopwatch[] { zero, run, paused }) {
            for (Command command : Command.values()) {
                Stopwatch result = watch.execute(command, 2000, 7);
                verify((watch.phase() == command.phase) == (result != watch));
            }
        }
        Stopwatch commands = zero.execute(Command.START, 500, 7)
                .execute(Command.LAP, 1024, 7).execute(Command.PAUSE, 1624, 7);
        verify(commands.encode().equals(paused.encode()));
        commands = commands.execute(Command.RESUME, 3000, 7)
                .execute(Command.LAP, 3001, 7).execute(Command.LAP, 3002, 7);
        verify(commands.isRunning() && commands.lapCount() == 3 && commands.lapDuration(2) == 1);
        verify(commands.execute(Command.PAUSE, 3003, 7).execute(Command.RESET, 3004, 7) == zero);
        Stopwatch resumed = Stopwatch.restore(paused.encode(), 30000, 7).start(40000, 7);
        Stopwatch two = resumed.lap(40400);
        verify(two.isRunning() && two.lapCount() == 2 && two.lapDuration(1) == 1000);
        verify(two.lapTotal(1) == 1524 && two.elapsedAt(40401) == 1525);
        Stopwatch frozen = two.snapshotAt(1124, 1);
        verify(!frozen.isRunning() && frozen.elapsedAt(Long.MAX_VALUE) == 1124);
        verify(frozen.lapCount() == 1 && frozen.lapDuration(0) == 524);
        verify(two.isRunning() && two.lapCount() == 2);
        verify(Stopwatch.restore(frozen.encode(), 9, 8).encode().equals(frozen.encode()));
        verify(two.snapshotAt(300, 0).lapCount() == 0);
        for (int[] invalid : new int[][] {{-1, 0}, {2, -1}, {523, 1}, {1524, 3}}) {
            try {
                two.snapshotAt(invalid[0], invalid[1]);
                throw new AssertionError("Invalid snapshot accepted");
            } catch (IllegalArgumentException expected) { verify(true); }
        }
        Stopwatch saved = two.checkpoint(40500);
        Stopwatch restored = Stopwatch.restore(saved.encode(), 99999, 7);
        verify(restored.isRunning() && restored.lapCount() == 2 && restored.lapTotal(1) == 1524);
        verify(restored.elapsedAt(99999) == 1624 + 99999 - 40500);
        // No dependency on refresh rate, intermediate checkpoints or a missed day in sleep.
        for (long t = 100000; t <= 90000000; t += 1273) {
            verify(restored.elapsedAt(t) == two.elapsedAt(t));
            if (t % 23 == 0) restored = Stopwatch.restore(restored.checkpoint(t).encode(), t, 7);
        }
        Stopwatch afterBoot = Stopwatch.restore(saved.encode(), 80000, 8);
        verify(!afterBoot.isRunning() && afterBoot.elapsedAt(80000) == 1624 && afterBoot.lapCount() == 2);
        verify(afterBoot.start(81000, 8).lap(81100).lapDuration(2) == 200);
        verify(!Stopwatch.restore(saved.encode(), 1, -1).isRunning());
        for (String invalid : new String[]{null, "", "2:4:5:6", "1:4:5:6:5", "1:4:5:6:3:3", "1:-1:5:6", "1:4:a:6"}) {
            verify(Stopwatch.restore(invalid, 100, 1).isEmpty());
        }
        verify(Stopwatch.time(0).equals("00:00.000"));
        verify(Stopwatch.time(1).equals("00:00.001"));
        verify(Stopwatch.time(61032).equals("01:01.032"));
        verify(Stopwatch.time(3599999).equals("59:59.999"));
        verify(Stopwatch.time(3600000).equals("1:00:00.000"));
        verify(Stopwatch.time(90000951).equals("25:00:00.951"));
        System.out.println("PASS stopwatch monotonic elapsed/laps/process/boot/format checks=" + checks);
    }
}
