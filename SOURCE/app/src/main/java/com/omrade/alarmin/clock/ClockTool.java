package com.omrade.alarmin.clock;

import android.app.AlertDialog;
import android.content.Context;
import com.omrade.alarmin.NavSection;
import com.omrade.alarmin.R;
import com.omrade.alarmin.UiSettings;

/** Tab visibility is independent of running clocks and their saved state. */
public enum ClockTool {
    TIMER("timer", R.string.a4_timer, R.id.a4_timer),
    STOPWATCH("stopwatch", R.string.a4_stopwatch, R.id.a4_stopwatch),
    WORLD("world", R.string.a4_world, R.id.a4_world);

    public final String key;
    public final int title, id;

    ClockTool(String key, int title, int id) {
        this.key = key;
        this.title = title;
        this.id = id;
    }

    public boolean visible(Context context) {
        return NavSection.valueOf(name()).visible(context);
    }

    public void setVisible(Context context, boolean visible) {
        NavSection.valueOf(name()).setVisible(context, visible);
    }

    public String styleKey(Context context) {
        return (UiSettings.expressive(context) ? "expressive_" : "classic_") + key + "_style";
    }

    public int style(Context context) {
        if (this == WORLD) return 0;
        int choice = UiSettings.prefs(context).getInt(styleKey(context), 0);
        return choice >= 0 && choice <= 4 ? choice : 0;
    }

    public void chooseStyle(Context context, int title, Runnable onChanged) {
        new AlertDialog.Builder(context).setTitle(title)
                .setSingleChoiceItems(R.array.chrono_styles, style(context), (dialog, index) -> {
                    setStyle(context, index);
                    dialog.dismiss();
                    onChanged.run();
                }).setNegativeButton(android.R.string.cancel, null).show();
    }

    public void setStyle(Context context, int style) {
        if (this == WORLD || style < 0 || style > 4) throw new IllegalArgumentException("Invalid tool style");
        UiSettings.prefs(context).edit().putInt(styleKey(context), style).apply();
    }
}
