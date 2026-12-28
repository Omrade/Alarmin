package com.omrade.alarmin.qa;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.os.Build;
import android.os.SystemClock;
import android.view.ContextThemeWrapper;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.FrameLayout;

import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;

/** Real Alarmin pickers in a private app window. Do not edit the system theme or an alarm. */
final class FaceThemeProbe {
    private static final String APP = "com.omrade.alarmin";
    private static final String[] FACE = {"arabic", "roman", "drum"};
    private static final String[] OPTIONS = {"Автоматически", "Светлое", "Тёмное"};
    private static final String DIAL = "dial_theme", DRUM = "drum_theme", MODE = "appearance_mode";
    private final ProbeRunner runner;
    private final Context app;
    private final SharedPreferences prefs, theme;
    private final boolean modern;
    private final String shell;
    private final Class<?> analog, wheels;
    private final ModeProbe menu;
    private Activity activity;
    private FrameLayout stage;

    private FaceThemeProbe(ProbeRunner runner, Context app) throws Exception {
        this.app = app;
        this.runner = runner;
        var path = app.getSharedPreferences("qa_alpha_3_update_work", 0).getString("path", "");
        var db = app.getSharedPreferences("database", 0);
        check(APP.equals(app.getPackageName()) && db.getBoolean("custom_enabled", false)
                && path.startsWith(app.getFilesDir() + "/alarmin-qa3-")
                && path.equals(db.getString("custom_folder", null)), "Isolated face test required");
        prefs = app.createDeviceProtectedStorageContext().getSharedPreferences("appearance", 0);
        theme = app.getSharedPreferences("alarmin_expressive", 0);
        modern = prefs.getBoolean("expressive", false);
        shell = modern ? "expressive" : "classic";
        analog = Class.forName(APP + ".alarms.AnalogAlarmPicker", true, app.getClassLoader());
        wheels = Class.forName(APP + ".alarms.AlarmTimeWheels", true, app.getClassLoader());
        menu = new ModeProbe(runner, app);
    }

    private static void check(boolean ok, String why) { if (!ok) throw new AssertionError(why); }

    private <T> T main(Callable<T> code) throws Exception {
        FutureTask<T> task = new FutureTask<>(code);
        runner.runOnMainSync(task);
        return task.get();
    }

    private void open(String screen) {
        activity = runner.startActivitySync(new Intent().setClassName(APP, APP + screen)
                .putExtra("tab", 0).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
        runner.runOnMainSync(() -> activity.getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON));
        runner.waitForIdleSync();
        SystemClock.sleep(650);
    }

    private void close() {
        if (activity != null && !activity.isDestroyed()) {
            runner.runOnMainSync(activity::finish);
            runner.waitForIdleSync();
        }
        activity = null;
    }

    private void choose(boolean drum, int index, boolean up) {
        String title = drum ? "Оформление механического барабана" : "Оформление циферблатов";
        String key = drum ? DRUM : DIAL;
        String other = drum ? DIAL : DRUM;
        int previous = prefs.getInt(other, 0);
        var row = menu.await(title, up, true);
        check(row.performAction(AccessibilityNodeInfo.ACTION_CLICK), title);
        SystemClock.sleep(550);
        menu.press(OPTIONS[index]);
        check(prefs.getInt(key, 0) == index && prefs.getInt(other, 0) == previous,
                "Non-independent choice " + title + " " + index);
    }

    private void settings() {
        open(modern ? ".expressive.ExpressiveMainActivity" : ".settings.SettingsActivity");
        if (modern) {
            menu.press("Дополнительно");
            menu.press("Настройки");
        }
        menu.press("Оформление");
        choose(false, 1, false);
        choose(true, 2, false);
        menu.await("Оформление механического барабана", false, true);
        runner.announceHost(runner.getUiAutomation(android.app.UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES));
        Shots.show("alpha4-face-" + shell + "-settings");
        choose(false, 2, true);
        choose(true, 1, false);
        choose(false, 0, true);
        choose(true, 0, false);
        menu.back();
        menu.back();
        close();
    }

    private int id(String name) { return app.getResources().getIdentifier(name, "id", APP); }

    // Same inputs as AdaptiveTimeDialog with the Dawn and Dusk color schemes. Classic
    // obtains native colors from Holo wrappers, since the ROM can make both app themes dark.
    private View picker(int index, boolean dark) throws Exception {
        Context context = new ContextThemeWrapper(activity,
                dark ? android.R.style.Theme_Holo : android.R.style.Theme_Holo_Light);
        int selected = dark ? 0xff344c72 : 0xffd7e3ff;
        int onSelected = dark ? 0xffd7e3ff : 0xff10294f;
        int ink = dark ? 0xffe3e7f2 : 0xff171b25;
        if (index == 2) {
            if (!modern) return (View) wheels.getConstructor(Context.class, boolean.class)
                    .newInstance(context, true);
            return (View) wheels.getConstructor(Context.class, boolean.class, int.class, int.class, int.class)
                    .newInstance(context, true, onSelected, dark ? 0xffc1c9d8 : 0xff424958, selected);
        }
        if (!modern) return (View) analog.getConstructor(Context.class, boolean.class, int.class)
                .newInstance(context, true, index + 1);
        return (View) analog.getConstructor(Context.class, boolean.class, int.class, boolean.class,
                int.class, int.class, int.class, int.class, int.class, int.class, int.class)
                .newInstance(context, true, index + 1, true, dark ? 0xff272d39 : 0xffe5e9f3,
                        ink, dark ? 0xfff5c967 : 0xff785900, dark ? 0xffb3cafa : 0xff3b557c,
                        selected, onSelected, ink);
    }

    private static Bitmap draw(View view) {
        check(view != null && view.getWidth() > 0 && view.getHeight() > 0, "Picker not measured");
        Bitmap bitmap = Bitmap.createBitmap(view.getWidth(), view.getHeight(), Bitmap.Config.ARGB_8888);
        view.draw(new Canvas(bitmap));
        return bitmap;
    }

    private static int quantile(int[] bins, int rank) {
        for (int i = 0; i < bins.length; i++) if ((rank -= bins[i]) <= 0) return i;
        throw new AssertionError("Invalid distribution");
    }

    /** Sample the face itself, excluding transparent corners, controls and the parent window. */
    private static int median(Bitmap image) {
        int w = image.getWidth(), h = image.getHeight();
        var row = new int[w];
        int[] bins = new int[256];
        int count = 0;
        for (int y = 0; y < h; y += 2) {
            image.getPixels(row, 0, w, 0, y, w, 1);
            for (int x = 0; x < w; x += 2) {
                int p = row[x];
                if (Color.alpha(p) < 220) continue;
                int value = (54 * Color.red(p) + 183 * Color.green(p) + 19 * Color.blue(p)) >> 8;
                bins[value]++;
                count++;
            }
        }
        check(count > w * h / 12, "Unpainted clock face");
        int span = quantile(bins, count * 99 / 100) - quantile(bins, count / 100);
        check(span > 55, "Insufficient pixel range: " + span);
        return quantile(bins, count / 2);
    }

    private int measure(int index, boolean dark, boolean show, String shot) throws Exception {
        int time = index == 2 ? 13 * 60 + 7 : 10 * 60 + 8;
        View control = main(() -> {
            stage.removeAllViews();
            stage.setBackgroundColor(dark ? 0xff11141d : 0xfff9f9ff);
            View view = picker(index, dark);
            view.getClass().getMethod("setTimeMinutes", int.class).invoke(view, time);
            float density = view.getResources().getDisplayMetrics().density;
            int width = Math.min(stage.getWidth() - Math.round(24 * density), Math.round(312 * density));
            int height = Math.min(stage.getHeight() - Math.round(12 * density), Math.round(400 * density));
            stage.addView(view, new FrameLayout.LayoutParams(width, height, Gravity.CENTER));
            return view;
        });
        runner.waitForIdleSync();
        SystemClock.sleep(100);
        if (show) Shots.show(shot);
        Bitmap[] images = main(() -> {
            View content = index == 2 ? control.findViewById(id("alarm_wheel_minutes"))
                    : control.findViewById(id("analog_face"));
            var get = control.getClass().getMethod("getTimeMinutes");
            check((int) get.invoke(control) == time, "Initial picker value");
            Bitmap before = draw(content);
            control.getClass().getMethod("setTimeMinutes", int.class).invoke(control, time + 19);
            check((int) get.invoke(control) == time + 19, "Picker value lost after repaint");
            return new Bitmap[]{before, draw(content)};
        });
        try {
            check(!images[0].sameAs(images[1]), "Hands or digits not updated " + FACE[index]);
            return median(images[0]);
        } finally {
            for (Bitmap image : images) image.recycle();
        }
    }

    private void matrix() throws Exception {
        open(".AboutActivity");
        main(() -> {
            if (activity.getActionBar() != null) activity.getActionBar().hide();
            stage = new FrameLayout(activity);
            activity.setContentView(stage);
            return null;
        });
        runner.waitForIdleSync();
        SystemClock.sleep(400);
        for (boolean dark : new boolean[]{false, true}) {
            if (modern) check(theme.edit().putString(MODE, dark ? "dark" : "light").commit(), "App mode");
            for (int index = 0; index < FACE.length; index++) {
                int[] median = new int[3];
                String name = "alpha4-face-" + shell + "-" + FACE[index] + (dark ? "-dark" : "-light");
                for (int mode = 0; mode <= 2; mode++) {
                    int other = mode == 0 ? 0 : 3 - mode;
                    check(prefs.edit().putInt(DIAL, index == 2 ? other : mode)
                            .putInt(DRUM, index == 2 ? mode : other).commit(), "Palette mode");
                    boolean opposite = mode == (dark ? 1 : 2);
                    median[mode] = measure(index, dark, mode == 0 || opposite,
                            name + (opposite ? "-opposite" : "-auto"));
                }
                String summary = name + " luma auto/light/dark=" + java.util.Arrays.toString(median);
                Shots.report(summary);
                check(median[1] > median[2] + 45, "Missing light/dark difference: " + summary);
                check(Math.abs(median[0] - median[dark ? 2 : 1]) <= 18, "Automatic theme mismatch: " + summary);
            }
        }
        close();
    }

    /** Verify that the real Expressive activity follows the overall theme while both overrides are auto. */
    private void overallTheme() throws Exception {
        if (!modern) return;
        check(prefs.edit().remove(DIAL).remove(DRUM).commit(), "Clear overrides");
        open(".expressive.ExpressiveMainActivity");
        for (boolean dark : new boolean[]{false, true}) {
            check(theme.edit().putString(MODE, dark ? "dark" : "light").commit(), "Change theme");
            SystemClock.sleep(800);
            boolean light = main(() -> Build.VERSION.SDK_INT >= 30
                    ? (activity.getWindow().getInsetsController().getSystemBarsAppearance()
                        & WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS) != 0
                    : (activity.getWindow().getDecorView().getSystemUiVisibility()
                        & View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR) != 0);
            check(light != dark, "Activity theme did not change");
        }
        close();
    }

    private void restore(Map<String, ?> before, String prior) throws Exception {
        var edit = prefs.edit();
        for (String key : new String[]{DIAL, DRUM, shell + "_wheel_style", shell + "_tab", "settings_advanced"}) {
            Object value = before.get(key);
            if (value instanceof Integer i) edit.putInt(key, i);
            else if (value instanceof Boolean b) edit.putBoolean(key, b);
            else edit.remove(key);
        }
        check(edit.commit(), "Restore face settings");
        if (modern) check(theme.edit().putString(MODE, prior).commit(), "Restore theme");
        Class.forName(APP + ".clock.ClockWidgetProvider", true, app.getClassLoader())
                .getMethod("refresh", Context.class).invoke(null, app);
    }

    static String run(ProbeRunner runner, Context app) throws Exception {
        var probe = new FaceThemeProbe(runner, app);
        Map<String, ?> before = probe.prefs.getAll();
        String prior = probe.theme.getString(MODE, null);
        runner.setQaOrientation(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);
        try {
            check(probe.prefs.edit().remove(DIAL).remove(DRUM).putBoolean("settings_advanced", true)
                    .putInt(probe.shell + "_wheel_style", 1).commit(), "QA appearance");
            probe.settings();
            probe.overallTheme();
            probe.matrix();
            return "PASS " + probe.shell + ": real Android pickers, Arabic/Roman/drum, 18 pixel checks, "
                    + (probe.modern ? "Dawn/Dusk and live app theme" : "Holo Light/Dark host contexts")
                    + ", settings UI and independent overrides";
        } finally {
            try { probe.close(); } finally {
                runner.setQaOrientation(-1);
                probe.restore(before, prior);
            }
        }
    }
}
