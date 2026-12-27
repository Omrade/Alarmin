package com.omrade.alarmin.qa;

import android.app.Instrumentation;
import android.app.UiAutomation;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.SystemClock;
import android.util.Log;
import android.view.KeyEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import java.util.ArrayList;
import java.util.List;

final class ModeProbe {
    private static final String APP = "com.omrade.alarmin";
    private static final String[] CATEGORIES = {"Оформление", "Будильники", "Остановка и откладывание",
            "Уведомления", "Задачи и события", "Виджеты и голос", "Данные и журнал"};
    private final Instrumentation runner;
    private final Context app;
    private final UiAutomation ui;
    private final SharedPreferences appearance, options;

    private ModeProbe(Instrumentation runner, Context app) throws Exception {
        this.app = app;
        this.runner = runner;
        ui = runner.getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES);
        appearance = app.createDeviceProtectedStorageContext().getSharedPreferences("appearance",0);
        options = (SharedPreferences)Class.forName(APP + ".database.DatabaseSnapshots", true, app.getClassLoader())
                .getMethod("notificationPreferences", Context.class).invoke(null, app);
    }

    private static void check(boolean ok, String why) { if (!ok) throw new AssertionError(why); }
    private static boolean ours(AccessibilityNodeInfo n) { return n != null && APP.contentEquals(n.getPackageName()); }
    private static void collect(AccessibilityNodeInfo n, List<AccessibilityNodeInfo> all, int depth) {
        if (!ours(n) || depth > 40 || all.size() > 350) return;
        if (n.isVisibleToUser()) all.add(n);
        for (int i=0; i<n.getChildCount(); i++) collect(n.getChild(i), all, depth+1);
    }
    private List<AccessibilityNodeInfo> nodes() {
        if (Build.VERSION.SDK_INT >= 34) ui.clearCache();
        var result = new ArrayList<AccessibilityNodeInfo>();
        var root = ui.getRootInActiveWindow();
        if (Build.VERSION.SDK_INT < 34 && ours(root)) root.refresh();
        collect(root, result, 0);
        return result;
    }
    private static boolean matches(CharSequence actual, String label) {
        if (actual == null) return false;
        for (String line : actual.toString().split("[\\r\\n]+")) {
            if (line.trim().equals(label) || line.startsWith(label + ", ")) return true;
        }
        return false;
    }
    private static AccessibilityNodeInfo find(List<AccessibilityNodeInfo> nodes, String label) {
        for (var n : nodes)
            if (matches(n.getText(), label) || matches(n.getContentDescription(), label)) return n;
        return null;
    }
    private AccessibilityNodeInfo await(String label, boolean up, boolean clickable) {
        long end = SystemClock.elapsedRealtime() + 7800;
        int attempts = 0;
        while (SystemClock.elapsedRealtime() < end) {
            var all = nodes();
            var n = find(all,label);
            if (n != null && !clickable) return n;
            while (ours(n)) {
                if (n.isVisibleToUser() && n.isEnabled() && (n.isClickable() || n.getActionList()
                        .contains(AccessibilityNodeInfo.AccessibilityAction.ACTION_CLICK))) return n;
                n = n.getParent();
            }
            if (all.isEmpty()) ((ProbeRunner)runner).announceHost(ui);
            if (++attempts % 4 == 0) {
                for (var item : all) if (item.isScrollable() && item.performAction(up ?
                        AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD : AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)) {
                    SystemClock.sleep(400);
                    break;
                }
            }
            SystemClock.sleep(150);
        }
        StringBuilder state = new StringBuilder();
        for (var n : nodes()) if (n.getText() != null) state.append(" [").append(n.getText()).append("]");
        throw new AssertionError("Missing " + label + state);
    }
    private void press(String label) { press(label,false); }
    private void press(String label, boolean up) {
        var n = await(label,up,true);
        check(ours(n) && n.performAction(AccessibilityNodeInfo.ACTION_CLICK), "Click " + label);
        SystemClock.sleep(650);
    }
    private void back() {
        long end = SystemClock.elapsedRealtime() + 5000;
        while (!ours(ui.getRootInActiveWindow()) && SystemClock.elapsedRealtime() < end) {
            ((ProbeRunner)runner).announceHost(ui);
            SystemClock.sleep(160);
        }
        check(ours(ui.getRootInActiveWindow()), "Outside app");
        runner.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK);
        SystemClock.sleep(700);
    }
    private void snap(String name) {
        Log.i("AlarminProbe", "SHOW " + name);
        SystemClock.sleep(4500);
    }
    private void open(boolean modern) {
        check(appearance.getBoolean("expressive",false) == modern, "Shell");
        if (!modern) {
            // CLEAR_TASK avoids reusing the existing home task when returning from Expressive.
            app.startActivity(new Intent().setClassName(APP,APP + ".settings.SettingsActivity")
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
        }
        if (modern) { press("Дополнительно"); press("Настройки"); }
        await("Простой",true,false);
        await("Мелодия",false,true);
        check(!appearance.getBoolean("settings_advanced",false) && find(nodes(),"На уровень выше") == null,
                "Simple settings or root navigation");
    }
    private void automatic(boolean modern, boolean selected, boolean toggle) {
        String[] flags = modern ? new String[]{"Автоматически включать новые будильники",
                "Автоматически включать будильники после редактирования"} :
                new String[]{"Включать новые будильники", "Включать после редактирования"};
        for (int i = 0; i < flags.length; ++i) {
            var n = await(flags[i], false, true);
            check(n.isCheckable() && n.isChecked() == selected, "UI switch " + flags[i] + " checked=" + n.isChecked());
            if (toggle) press(flags[i]);
            check(options.getBoolean(i==0 ? "alarm_auto_new" : "alarm_auto_edit",false) == (selected != toggle),
                    "Persistence " + flags[i]);
        }
    }
    private void categories(boolean modern) {
        String[] anchors = {"Интерфейс","Мелодия","Остановка звонящего будильника смахиванием",
                "Уведомление о ближайшем будильнике", "Показывать раздел Задачи",
                modern ? "Виджеты" : "Прозрачность", modern ? "Резервное копирование" : "Копии и хранилище"};
        for (int i = 0; i < CATEGORIES.length; ++i) {
            Log.i("AlarminProbe", "Checking " + CATEGORIES[i] + " modern=" + modern);
            press(CATEGORIES[i]);
            await(anchors[i],false,false);
            if (i == 0 && modern) {
                press("Кнопка добавления"); press("Только значок «+»");
                check(appearance.getBoolean("add_icon_only",false), "Compact setting");
                press("Кнопка добавления"); press("С подписью");
                check(!appearance.getBoolean("add_icon_only",false), "Label setting");
                await("Кнопка добавления",true,true);
            }
            if (i == 1) automatic(modern,modern,true);
            back();
            await("Расширенный",true,false);
        }
    }
    private String exercise() {
        check(app.getSharedPreferences("database",0).getString("custom_folder","").contains("/alarmin-qa2-"),
                "Requires isolated QA profile");
        check(!appearance.getBoolean("expressive",false), "Start in Classic");
        // Prepare the isolated test case, including a retry after an interrupted UI assertion.
        options.edit().putBoolean("alarm_auto_new",false).putBoolean("alarm_auto_edit",false).commit();
        appearance.edit().putBoolean("settings_advanced",false).putBoolean("add_icon_only",false).commit();
        for (int pass = 0; pass <= 2; pass++) {
            boolean modern = pass == 1;
            String name = modern ? "expressive" : "classic";
            Log.i("AlarminProbe", "Settings pass " + pass);
            open(modern);
            if (pass < 2) snap(name + "-simple");
            press("Расширенный",true);
            await("Будильники",false,true);
            check(appearance.getBoolean("settings_advanced",false), "Advanced");
            if (pass < 2) {
                snap(name + "-advanced");
                categories(modern);
            } else {
                press("Будильники");
                automatic(false,false,false);
                back();
            }
            press("Простой",true);
            await("Интерфейс",true,true);
            check(!appearance.getBoolean("settings_advanced",false), "Simple");
            if (pass < 2) {
                press("Интерфейс");
                press(modern ? "Classic · Alarmius" : "Material 3 Expressive");
                SystemClock.sleep(1600);
            } else back();
        }
        return "PASS Classic -> Expressive -> Classic, 7+7 categories, 2 shared switches, icon/label, Back";
    }
    private void bottom(String label, String name) {
        await(label,false,true);
        for (var n : nodes()) {
            if (n.isScrollable() && n.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)) {
                SystemClock.sleep(600);
                break;
            }
        }
        check(find(nodes(),label) != null,"End of " + name);
        snap(name);
    }

    static String persisted(Instrumentation runner, Context app, boolean capture) throws Exception {
        var test = new ModeProbe(runner,app);
        check(app.getSharedPreferences("database",0).getString("custom_folder","").contains("/alarmin-qa2-"),
                "Requires isolated QA profile");
        boolean modern = test.appearance.getBoolean("expressive",false);
        if (modern) {
            runner.startActivitySync(new Intent().setClassName(APP,APP+".expressive.ExpressiveMainActivity")
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
            test.press("Дополнительно");
            test.press("Настройки");
        } else app.startActivity(new Intent().setClassName(APP,APP+".settings.SettingsActivity")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
        test.await("Расширенный",true,false);
        test.press("Будильники");
        test.automatic(modern,true,false);
        test.back();
        test.await("Расширенный",true,false);
        if (capture) {
            String name = modern ? "expressive" : "classic";
            test.bottom("Данные и журнал",name + "-advanced-end");
            test.press("Простой",true);
            test.bottom("Показывать раздел События", name + "-simple-end");
            test.press("Расширенный",true);
            test.await("Будильники",false,true);
            check(test.appearance.getBoolean("settings_advanced",false),"Mode restored");
        }
        test.back();
        if (modern) test.await("Добавить будильник",false,true);
        return "PASS reopened advanced settings, both activation flags, system Back, modern=" + modern;
    }

    static String run(Instrumentation runner, Context app) throws Exception {
        return new ModeProbe(runner,app).exercise();
    }
}
