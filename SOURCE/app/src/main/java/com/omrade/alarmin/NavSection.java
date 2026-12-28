package com.omrade.alarmin;

import android.content.Context;
import java.util.ArrayList;
import java.util.List;

/** Stable section identities shared by both shells. Order never encodes visibility. */
public enum NavSection {
    ALARMS("alarms", R.string.alarms, R.drawable.classic_nav_alarm, R.drawable.ex_nav_alarm),
    TASKS("tasks", R.string.tasks, R.drawable.classic_nav_tasks, R.drawable.ex_nav_tasks),
    EVENTS("events", R.string.events_title, R.drawable.classic_nav_events, R.drawable.ex_nav_events),
    STOPWATCH("stopwatch", R.string.a4_stopwatch, R.drawable.classic_nav_stopwatch, R.drawable.ex_nav_stopwatch),
    TIMER("timer", R.string.a4_timer, R.drawable.classic_nav_timer, R.drawable.ex_nav_timer),
    WORLD("world", R.string.a4_world, R.drawable.classic_nav_world, R.drawable.ex_nav_world);

    public final String key;
    public final int title;
    private final int classicIcon, expressiveIcon;

    NavSection(String key, int title, int classicIcon, int expressiveIcon) {
        this.key = key;
        this.title = title;
        this.classicIcon = classicIcon;
        this.expressiveIcon = expressiveIcon;
    }

    public int icon(Context context) {
        return UiSettings.expressive(context) ? expressiveIcon : classicIcon;
    }

    private static String prefix(Context context) {
        return UiSettings.expressive(context) ? "expressive_" : "classic_";
    }

    /** Old tab extras and alpha.4 preferences use fixed protocol codes, never a filtered position. */
    public static NavSection fromLegacy(int id) {
        return switch (id) {
            case 0 -> ALARMS;
            case 1 -> TASKS;
            case 2 -> EVENTS;
            case 3 -> STOPWATCH;
            case 4 -> TIMER;
            case 5 -> WORLD;
            default -> null;
        };
    }

    private static NavSection find(String key) {
        for (NavSection section : values()) if (section.key.equals(key)) return section;
        return null;
    }

    public static List<NavSection> order(Context context) {
        String raw = UiSettings.prefs(context).getString(prefix(context) + "order", "");
        var list = new ArrayList<NavSection>();
        for (String id : raw.split(",")) {
            NavSection section = find(id);
            if (section != null && !list.contains(section)) list.add(section);
        }
        // Keep known positions when upgrading a partial or older preference.
        for (NavSection section : values()) if (!list.contains(section)) list.add(section);
        return list;
    }

    public static boolean move(Context context, NavSection item, int toIndex) {
        List<NavSection> order = order(context);
        if (toIndex < 0 || toIndex >= order.size() || order.get(toIndex) == item || !order.remove(item))
            return false;
        order.add(toIndex, item);
        var ids = new ArrayList<String>();
        for (NavSection section : order) ids.add(section.key);
        UiSettings.prefs(context).edit().putString(prefix(context) + "order", String.join(",", ids)).apply();
        return true;
    }

    public static void resetOrder(Context context) {
        UiSettings.prefs(context).edit().remove(prefix(context) + "order").apply();
    }

    private boolean enabled(Context context) {
        var prefs = UiSettings.prefs(context);
        // Keep shared pre-upgrade values as immutable defaults for either shell.
        boolean previous = switch (this) {
            case ALARMS -> true;
            case TASKS, EVENTS -> prefs.getBoolean(key, false);
            default -> prefs.getBoolean("show_" + key, false);
        };
        return prefs.getBoolean(prefix(context) + "visible_" + key, previous);
    }

    public static List<NavSection> visibleOrder(Context context) {
        List<NavSection> sections = order(context);
        sections.removeIf(section -> !section.enabled(context));
        if (sections.isEmpty()) sections.add(ALARMS);
        return sections;
    }

    public boolean visible(Context context) {
        return visibleOrder(context).contains(this);
    }

    public boolean setVisible(Context context, boolean on) {
        var active = visibleOrder(context);
        if (!on && active.size() == 1 && active.contains(this)) return false;
        UiSettings.prefs(context).edit().putBoolean(prefix(context) + "visible_" + key, on).apply();
        return true;
    }

    public static NavSection selected(Context context) {
        var prefs = UiSettings.prefs(context);
        String shell = prefix(context);
        NavSection saved = find(prefs.getString(shell + "selected", null));
        if (saved == null) saved = fromLegacy(prefs.getInt(shell + "tab", 0));
        List<NavSection> active = visibleOrder(context);
        return active.contains(saved) ? saved : active.get(0);
    }

    public void select(Context context) {
        if (!visible(context)) return;
        var prefs = UiSettings.prefs(context);
        String target = prefix(context) + "selected";
        if (!key.equals(prefs.getString(target, null))) prefs.edit().putString(target, key).apply();
    }
}
