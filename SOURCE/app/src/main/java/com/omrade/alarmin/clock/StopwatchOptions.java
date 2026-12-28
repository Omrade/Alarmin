package com.omrade.alarmin.clock;

import android.content.Context;
import android.content.SharedPreferences;

import com.omrade.alarmin.R;
import com.omrade.alarmin.UiSettings;
import com.omrade.alarmin.clock.Stopwatch.Command;

import java.util.Locale;

/** Shared between shells. A key can have one command in each distinct phase. */
public final class StopwatchOptions {
    public static final int NONE = 0, UP = 1, DOWN = 2;
    public static final String VOLUME = "stopwatch_volume_keys", DIGITS = "stopwatch_digits";
    private final SharedPreferences prefs;

    public StopwatchOptions(Context context) {
        prefs = UiSettings.prefs(context);
    }

    public static final String HISTORY = "stopwatch_history_button";
    public boolean historyButton() { return prefs.getBoolean(HISTORY, true); }
    public void setHistoryButton(boolean show) { prefs.edit().putBoolean(HISTORY, show).apply(); }

    public boolean enabled() { return prefs.getBoolean(VOLUME, true); }
    public boolean digits() { return prefs.getBoolean(DIGITS, true); }
    public void setEnabled(boolean enabled) { prefs.edit().putBoolean(VOLUME, enabled).apply(); }
    public void setDigits(boolean show) { prefs.edit().putBoolean(DIGITS, show).apply(); }

    public static int title(Command command) {
        return switch (command) {
            case START -> R.string.stopwatch_key_start;
            case LAP -> R.string.stopwatch_key_lap;
            case PAUSE -> R.string.stopwatch_pause;
            case RESUME -> R.string.stopwatch_key_resume;
            case RESET -> R.string.stopwatch_key_reset;
        };
    }

    private static String key(Command command) {
        return "stopwatch_key_" + command.name().toLowerCase(Locale.ROOT);
    }

    public int button(Command command) {
        int initial = switch (command) {
            case START, LAP, RESUME -> UP;
            case PAUSE, RESET -> DOWN;
        };
        int value = prefs.getInt(key(command), initial);
        return value >= NONE && value <= DOWN ? value : NONE;
    }

    public Command conflict(Command command, int button) {
        if (button != NONE) {
            for (Command other : Command.values()) {
                if (other != command && other.phase == command.phase && button(other) == button) return other;
            }
        }
        return null;
    }

    // Only release the exact conflicting command that the user agreed to replace.
    public boolean assign(Command command, int button, Command replace) {
        if (button < NONE || button > DOWN || conflict(command, button) != replace) return false;
        var editor = prefs.edit().putInt(key(command), button);
        if (replace != null) editor.putInt(key(replace), NONE);
        editor.apply();
        return true;
    }

    public boolean assigned(int button) {
        if (button == NONE) return false;
        for (Command command : Command.values()) if (button(command) == button) return true;
        return false;
    }

    public Command resolve(Stopwatch watch, int button) {
        if (button == NONE || !enabled()) return null;
        Command match = null;
        for (Command command : Command.values()) {
            if (watch.phase() == command.phase && button(command) == button) {
                if (match != null) return null; // Reject ambiguous imported settings.
                match = command;
            }
        }
        return match;
    }
}
