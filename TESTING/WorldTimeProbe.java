package com.omrade.alarmin.qa;

import android.app.Activity;
import android.app.UiAutomation;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.icu.text.TimeZoneNames;
import android.icu.util.TimeZone;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.accessibility.AccessibilityNodeInfo;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.util.ArrayDeque;
import java.util.Locale;
import java.util.function.Predicate;

/** UI actions run only against an empty city list. No device time, locale or time zone changes. */
public final class WorldTimeProbe {
    private static final String APP = "com.omrade.alarmin";
    private static final String MOSCOW = "Europe/Moscow";
    private static final String TOKYO = "Asia/Tokyo";
    private static final String CITIES = "cities";

    private final ProbeRunner runner;
    private final Context app;
    private final UiAutomation ui;
    private final SharedPreferences preferences;
    private Activity activity;
    private Locale locale;

    private WorldTimeProbe(ProbeRunner runner, Context app) {
        this.runner = runner;
        this.app = app;
        ui = runner.getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES);
        preferences = app.getSharedPreferences("world_clock", 0);
    }

    private static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError("World clock: " + what);
    }

    private static boolean ours(AccessibilityNodeInfo node) {
        return node != null && APP.contentEquals(String.valueOf(node.getPackageName()));
    }

    private AccessibilityNodeInfo find(String what, Predicate<AccessibilityNodeInfo> target) {
        long until = SystemClock.elapsedRealtime() + 10000;
        while (SystemClock.elapsedRealtime() < until) {
            if (Build.VERSION.SDK_INT >= 34) ui.clearCache();
            AccessibilityNodeInfo root = ui.getRootInActiveWindow();
            if (ours(root)) {
                if (Build.VERSION.SDK_INT < 34) root.refresh();
                ArrayDeque<AccessibilityNodeInfo> pending = new ArrayDeque<>();
                pending.add(root);
                while (!pending.isEmpty()) {
                    AccessibilityNodeInfo node = pending.remove();
                    if (node.isVisibleToUser() && node.isEnabled() && target.test(node)) return node;
                    for (int i = 0; i < node.getChildCount(); i++) {
                        AccessibilityNodeInfo child = node.getChild(i);
                        if (ours(child)) pending.add(child);
                    }
                }
            }
            if (Build.VERSION.SDK_INT < 34) runner.announceHost(ui);
            SystemClock.sleep(120);
        }
        throw new AssertionError("World clock UI: " + what);
    }

    private void click(String what) {
        AccessibilityNodeInfo node = find(what, row -> what.equals(String.valueOf(row.getText()))
                || what.equals(String.valueOf(row.getContentDescription())));
        while (ours(node) && !node.isClickable()) node = node.getParent();
        check(ours(node) && node.performAction(AccessibilityNodeInfo.ACTION_CLICK), what);
        runner.waitForIdleSync();
        SystemClock.sleep(320);
    }

    private String label(String key, Object... args) {
        int resource = activity.getResources().getIdentifier(key, "string", APP);
        return activity.getString(resource, args);
    }

    private String name(String zone) {
        return TimeZoneNames.getInstance(locale).getExemplarLocationName(zone);
    }

    private void launch() {
        activity = runner.startActivitySync(new Intent().setClassName(APP, APP + ".expressive.ClockToolsActivity")
                .putExtra("tool", "world").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        check(activity != null, "Launch");
        locale = activity.getResources().getConfiguration().getLocales().get(0);
        runner.waitForIdleSync();
    }

    private void close() {
        if (activity != null) {
            runner.runOnMainSync(activity::finish);
            runner.waitForIdleSync();
            activity = null;
        }
    }

    private void add(String zone, String query) {
        click(label("world_add"));
        var input = find("Search field", AccessibilityNodeInfo::isEditable);
        var args = new Bundle();
        args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, query);
        check(input.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args), "Search " + zone);
        String country = new Locale.Builder().setRegion(TimeZone.getRegion(zone)).build().getDisplayCountry(locale);
        click(label("world_choose", name(zone), country));
        SystemClock.sleep(600);
    }

    private void order(String value) {
        check(value.equals(preferences.getString(CITIES, "")), "Expected " + value);
    }

    private void exercise() {
        launch();
        add(MOSCOW, name(MOSCOW));
        order(MOSCOW);
        add(TOKYO, "tokyo");
        order(MOSCOW + "," + TOKYO);
        click(label("world_up", name(TOKYO)));
        order(TOKYO + "," + MOSCOW);
        close();
        launch();
        order(TOKYO + "," + MOSCOW);
        click(label("world_down", name(TOKYO)));
        order(MOSCOW + "," + TOKYO);
        click(label("world_remove", name(MOSCOW)));
        click(label("delete"));
        order(TOKYO);
        click(label("world_remove", name(TOKYO)));
        click(label("delete"));
        order("");
    }

    private void compareTime() throws Exception {
        Class<?> api = Class.forName(APP + ".clock.WorldTime", true, app.getClassLoader());
        var at = api.getMethod("at", long.class, String.class);
        var diff = api.getMethod("difference", ZonedDateTime.class, ZonedDateTime.class, Locale.class);
        long march = Instant.parse("2026-03-08T07:00:00Z").toEpochMilli();
        var before = (ZonedDateTime) at.invoke(null, march - 1, "America/New_York");
        var after = (ZonedDateTime) at.invoke(null, march, "America/New_York");
        check(before.getHour() == 1 && after.getHour() == 3, "DST forward");
        long october = Instant.parse("2026-10-25T01:00:00Z").toEpochMilli();
        var early = (ZonedDateTime) at.invoke(null, october - 1, "Europe/London");
        var late = (ZonedDateTime) at.invoke(null, october, "Europe/London");
        check(early.getHour() == 1 && late.getHour() == 1 && !early.getOffset().equals(late.getOffset()), "DST back");
        var east = (ZonedDateTime) at.invoke(null, march, "Pacific/Kiritimati");
        var west = (ZonedDateTime) at.invoke(null, march, "Pacific/Honolulu");
        check(east.toLocalDate().equals(west.toLocalDate().plusDays(1)), "Date line");
        check("+24:00".equals(diff.invoke(null, west, east, Locale.US))
                && "+18:00".equals(diff.invoke(null, after, east, Locale.US)), "Changing comparison zone");
    }

    public static String run(ProbeRunner runner, Context app) throws Exception {
        var test = new WorldTimeProbe(runner, app);
        test.compareTime();
        String original = test.preferences.getString(CITIES, null);
        check(original == null || original.isEmpty(), "Empty test list required");
        try {
            test.exercise();
            return "PASS world time: DST, date line, reference zone, search, add, reorder, reopen and remove";
        } finally {
            test.close();
            String current = test.preferences.getString(CITIES, "");
            for (String id : current.split(",")) {
                check(id.isEmpty() || id.equals(TOKYO) || id.equals(MOSCOW), "Unexpected city, preserving changes");
            }
            check(test.preferences.edit().putString(CITIES, original).commit(), "Restore preferences");
        }
    }
}
