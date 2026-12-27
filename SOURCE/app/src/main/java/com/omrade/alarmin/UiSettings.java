package com.omrade.alarmin;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.util.Arrays;

public final class UiSettings {
    private UiSettings() {}
    public static SharedPreferences prefs(Context c) {
        return c.createDeviceProtectedStorageContext().getSharedPreferences("appearance", Context.MODE_PRIVATE);
    }
    public static boolean expressive(Context c) { return prefs(c).getBoolean("expressive", false); }
    // Device preferences deliberately independent of the working database and launcher alias.
    public static boolean advanced(Context c) { return prefs(c).getBoolean("settings_advanced", false); }
    public static boolean isWheelTime(Context c) { return prefs(c).getBoolean("wheel_time", false); }
    public static void setWheelTime(Context c, boolean on) { prefs(c).edit().putBoolean("wheel_time", on).apply(); }
    // The input method is global, but the two faces belong to the selected shell.
    private static String styleKey(Context c, String suffix) {
        return (expressive(c) ? "expressive_" : "classic_") + suffix;
    }
    private static int style(Context c, String suffix, int last) {
        int value = prefs(c).getInt(styleKey(c, suffix), 0);
        return value >= 0 && value <= last ? value : 0;
    }
    public static int dialStyle(Context c) { return style(c, "dial_style", 2); }
    public static int wheelStyle(Context c) { return style(c, "wheel_style", 1); }
    public static void setDialStyle(Context c, int value) {
        if (value < 0 || value > 2) throw new IllegalArgumentException("Invalid dial style");
        prefs(c).edit().putInt(styleKey(c, "dial_style"), value).apply();
    }
    public static void setWheelStyle(Context c, int value) {
        if (value < 0 || value > 1) throw new IllegalArgumentException("Invalid wheel style");
        prefs(c).edit().putInt(styleKey(c, "wheel_style"), value).apply();
    }

    public static boolean iconOnly(Context c) { return prefs(c).getBoolean("add_icon_only", false); }
    public static void setAdvanced(Context c, boolean on) { prefs(c).edit().putBoolean("settings_advanced", on).apply(); }
    public static void setIconOnly(Context c, boolean on) { prefs(c).edit().putBoolean("add_icon_only", on).apply(); }
    public static boolean tasks(Context c) { return prefs(c).getBoolean("tasks", false); }
    public static boolean events(Context c) { return prefs(c).getBoolean("events", false); }
    public static boolean nearest(Context c) { return prefs(c).getBoolean("nearest", false); }
    public static void setTasks(Context c, boolean on) { prefs(c).edit().putBoolean("tasks", on).apply(); }
    public static void setEvents(Context c, boolean on) { prefs(c).edit().putBoolean("events", on).apply(); }
    public static void setNearest(Context c, boolean on) { prefs(c).edit().putBoolean("nearest", on).apply(); }
    public static int smallIcon(Context c) {
        return expressive(c) ? R.drawable.status_expressive : R.drawable.status_classic;
    }
    public static int launcherIcon(Context c) {
        return expressive(c) ? R.mipmap.ex_launcher : R.mipmap.classic_launcher;
    }
    public static int dp(Context c, int dp) { return Math.round(c.getResources().getDisplayMetrics().density * dp); }

    private static boolean enabled(PackageManager pm, ComponentName alias, boolean defaultValue) {
        int state = pm.getComponentEnabledSetting(alias);
        return state == PackageManager.COMPONENT_ENABLED_STATE_DEFAULT ? defaultValue :
                state == PackageManager.COMPONENT_ENABLED_STATE_ENABLED;
    }
    public static synchronized void applyIcon(Context c) {
        PackageManager pm = c.getPackageManager();
        boolean modern = expressive(c);
        ComponentName classic = new ComponentName(c, c.getPackageName() + ".ClassicLauncher");
        ComponentName expressive = new ComponentName(c, c.getPackageName() + ".ExpressiveLauncher");
        if (enabled(pm, classic, true) == !modern && enabled(pm, expressive, false) == modern) return;
        ComponentName on = modern ? expressive : classic, off = modern ? classic : expressive;
        int yes = PackageManager.COMPONENT_ENABLED_STATE_ENABLED;
        int no = PackageManager.COMPONENT_ENABLED_STATE_DISABLED;
        int flags = PackageManager.DONT_KILL_APP;
        if (Build.VERSION.SDK_INT >= 33) {
            pm.setComponentEnabledSettings(Arrays.asList(
                    new PackageManager.ComponentEnabledSetting(off, no, flags),
                    new PackageManager.ComponentEnabledSetting(on, yes, flags)));
        } else {
            pm.setComponentEnabledSetting(off, no, flags);
            try {
                pm.setComponentEnabledSetting(on, yes, flags);
            } catch (RuntimeException failed) {
                pm.setComponentEnabledSetting(off, yes, flags);
                throw failed;
            }
        }
    }

    public static void switchTo(Activity activity, boolean modern) {
        if (expressive(activity) == modern) return;
        if (!prefs(activity).edit().putBoolean("expressive", modern).commit()) return;
        try {
            applyIcon(activity);
        } catch (RuntimeException failed) {
            prefs(activity).edit().putBoolean("expressive", !modern).commit();
            Toast.makeText(activity, R.string.error, Toast.LENGTH_LONG).show();
            return;
        }
        com.omrade.alarmin.alarms.AlarmReceiver.refreshPresentation(activity);
        NotificationAppearance.refreshPosted(activity);
        activity.startActivity(RouterActivity.intent(activity, 0)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
    }

    public static void applySpacing(View row) {
        Context c = row.getContext();
        int density = com.omrade.alarmin.database.DatabaseSnapshots.notificationPreferences(c).getInt("interface_density", 0);
        int vertical = dp(c, density == 2 ? 0 : density == 1 ? 3 : 6);
        row.setPadding(row.getPaddingLeft(), vertical, row.getPaddingRight(), vertical);
        row.setMinimumHeight(dp(c, 48));
    }

    public static void choose(Activity activity) {
        ScrollView scroll = new ScrollView(activity);
        LinearLayout list = new LinearLayout(activity);
        list.setOrientation(LinearLayout.VERTICAL);
        int gap = dp(activity, 16);
        list.setPadding(gap, 0, gap, gap);
        scroll.addView(list);
        AlertDialog dialog = new AlertDialog.Builder(activity).setTitle(R.string.shell_title)
                .setView(scroll).setNegativeButton(android.R.string.cancel, null).create();
        for (boolean modern : new boolean[]{false, true}) {
            LinearLayout preview = new LinearLayout(activity);
            preview.setOrientation(LinearLayout.VERTICAL);
            preview.setPadding(gap, gap, gap, gap);
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(modern ? 0xffe6e1fa : 0xff202124);
            bg.setCornerRadius(dp(activity, modern ? 26 : 2));
            if (modern == expressive(activity)) bg.setStroke(dp(activity, 3), 0xff42a5d6);
            preview.setBackground(bg);
            TextView label = new TextView(activity);
            label.setText((modern == expressive(activity) ? "✓  " : "") + (modern ? "Material 3 Expressive" : "Classic · Alarmius"));
            label.setTextColor(modern ? 0xff48377b : 0xff94dffa);
            label.setTextSize(16);
            preview.addView(label);
            TextView sample = new TextView(activity);
            sample.setText("07:30");
            sample.setTextSize(modern ? 35 : 29);
            sample.setTextColor(modern ? 0xff2e2351 : 0xffffffff);
            sample.setGravity(Gravity.CENTER_VERTICAL);
            sample.setCompoundDrawablesRelativeWithIntrinsicBounds(0, 0, modern ? R.drawable.ex_symbol_alarm : R.drawable.list_alarm_state_on, 0);
            preview.addView(sample);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.topMargin = gap;
            list.addView(preview, lp);
            preview.setOnClickListener(v -> { dialog.dismiss(); switchTo(activity, modern); });
        }
        dialog.show();
    }
}
