package com.omrade.alarmin.qa;

import android.app.Instrumentation;
import android.app.UiAutomation;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Rect;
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
            "Уведомления", "Задачи и события", "Виджеты", "Данные и журнал"};
    private static final String STYLE_DIAL = "Стиль циферблата", STYLE_WHEEL = "Стиль колеса";
    private static final String MODERN = "Современный", HANDS = "Классические часы", ROMAN = "Римские цифры";
    private static final String MECHANICAL = "Механический";
    private static final String[] STYLES = {"classic_dial_style", "classic_wheel_style",
            "expressive_dial_style", "expressive_wheel_style"};
    private static final String METHOD = "Способ выбора времени";
    private static final String WHEEL = "Колесо", DIAL = "Циферблат";
    private static final String SIMPLE = "Простой режим", ADVANCED = "Расширенный режим";
    private final Instrumentation runner;
    private final Context app;
    private final UiAutomation ui;
    private final SharedPreferences appearance, options;
    private Boolean voiceAvailable;

    ModeProbe(Instrumentation runner, Context app) throws Exception {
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
    List<AccessibilityNodeInfo> nodes() {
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
            if (line.trim().equalsIgnoreCase(label) || line.startsWith(label + ", ") || line.endsWith(", " + label)) return true;
        }
        return false;
    }
    static AccessibilityNodeInfo find(List<AccessibilityNodeInfo> nodes, String label) {
        for (var n : nodes)
            if (matches(n.getText(), label) || matches(n.getContentDescription(), label)) return n;
        return null;
    }
    AccessibilityNodeInfo await(String label, boolean up, boolean clickable) {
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
            // The pre-34 accessibility cache can outlive a rapid Compose transition (lap → pause).
            if (all.isEmpty() || (Build.VERSION.SDK_INT < 34 && attempts % 8 == 7))
                ((ProbeRunner)runner).announceHost(ui);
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
    void press(String label) { press(label,false); }
    private void press(String label, boolean up) {
        var n = await(label,up,true);
        check(ours(n) && n.performAction(AccessibilityNodeInfo.ACTION_CLICK), "Click " + label);
        SystemClock.sleep(650);
    }
    void back() {
        long end = SystemClock.elapsedRealtime() + 5000;
        while (!ours(ui.getRootInActiveWindow()) && SystemClock.elapsedRealtime() < end) {
            ((ProbeRunner)runner).announceHost(ui);
            SystemClock.sleep(160);
        }
        check(ours(ui.getRootInActiveWindow()), "Outside app");
        runner.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK);
        SystemClock.sleep(700);
    }
    private void openClassicOverflow() { openClassicOverflow("Настройки"); }
    void openClassicOverflow(String titleText) {
        // The framework, not the app locale, supplies this button's accessible name.
        Rect title = new Rect(), candidate = new Rect();
        long end = SystemClock.elapsedRealtime() + 5000;
        while (SystemClock.elapsedRealtime() < end) {
            var all = nodes();
            var heading = find(all, titleText);
            if (heading != null) {
                heading.getBoundsInScreen(title);
                AccessibilityNodeInfo overflow = null;
                int rightmost = title.centerX();
                for (var n : all) {
                    if (!n.isEnabled() || !n.isClickable() || n.getContentDescription() == null) continue;
                    n.getBoundsInScreen(candidate);
                    if (candidate.centerX() > rightmost && candidate.top <= title.centerY()
                            && candidate.bottom >= title.centerY()) {
                        rightmost = candidate.centerX();
                        overflow = n;
                    }
                }
                // Classic may expose a save/history action immediately before the overflow.
                if (overflow != null && overflow.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                    SystemClock.sleep(650);
                    return;
                }
            }
            if (all.isEmpty()) ((ProbeRunner)runner).announceHost(ui);
            SystemClock.sleep(150);
        }
        throw new AssertionError("Native overflow not available");
    }
    void switchLevel(boolean modern, boolean advanced, String shot) {
        await("Настройки",true,false);
        var all = nodes();
        for (String obsolete : new String[]{"Простой", "Расширенный", "Режим настроек", SIMPLE, ADVANCED}) {
            check(find(all, obsolete) == null, "Mode control outside menu " + obsolete);
        }
        if (modern) press("Дополнительно");
        else openClassicOverflow();
        String action = advanced ? ADVANCED : SIMPLE;
        await(action,false,true);
        check(find(nodes(), advanced ? SIMPLE : ADVANCED) == null, "Two menu entries");
        if (shot != null) Shots.show(shot);
        press(action);
        await(advanced ? "Оформление" : "Интерфейс",true,true);
        check(appearance.getBoolean("settings_advanced",false) == advanced, "Mode not persisted");
    }

    private void checkPicker(boolean wheel) {
        await(METHOD,true,true);
        await(wheel ? WHEEL : DIAL,true,false);
        check(appearance.getBoolean("wheel_time",false) == wheel, "Shared picker not persisted");
        if (!appearance.getBoolean("settings_advanced",false)) {
            var all = nodes();
            check(find(all,STYLE_DIAL) == null && find(all,STYLE_WHEEL) == null, "Extra styles in simple mode");
        }
    }

    private void styleValues(boolean modern, int dial, int wheel) {
        String prefix = modern ? "expressive_" : "classic_";
        check(appearance.getInt(prefix+"dial_style",0) == dial
                && appearance.getInt(prefix+"wheel_style",0) == wheel, "Unexpected " + prefix + "styles");
    }

    private void selectedStyles(boolean modern) {
        await("Выбор времени",true,false);
        await(STYLE_DIAL,false,true);
        await(modern ? HANDS : ROMAN,false,false);
        await(STYLE_WHEEL,false,true);
        await(modern ? MODERN : MECHANICAL,false,false);
        styleValues(modern, modern ? 1 : 2, modern ? 0 : 1);
    }

    private void chooseStyles(boolean modern) {
        String prefix = modern ? "expressive" : "classic";
        styleValues(modern,0,0);
        await("Выбор времени",true,false);
        press(STYLE_DIAL);
        await(MODERN,false,false);
        await(HANDS,false,true);
        await(ROMAN,false,true);
        Shots.show(prefix + "-dial-style");
        press(modern ? HANDS : ROMAN);
        styleValues(modern,modern ? 1 : 2,0);
        press(STYLE_WHEEL);
        await(MODERN,false,false);
        await(MECHANICAL,false,true);
        Shots.show(prefix + "-wheel-style");
        press(MECHANICAL);
        styleValues(modern,modern ? 1 : 2,1);
        await(MECHANICAL,false,false);
        Shots.show(prefix + "-time-styles");
        if (modern) {
            press(STYLE_WHEEL);
            press(MODERN);
            styleValues(false,2,1);
        } else styleValues(true,0,0);
        selectedStyles(modern);
        checkPicker(!modern);
    }

    private void open(boolean modern) {
        check(appearance.getBoolean("expressive",false) == modern, "Shell");
        if (!modern) {
            // CLEAR_TASK avoids reusing the existing home task when returning from Expressive.
            app.startActivity(new Intent().setClassName(APP,APP + ".settings.SettingsActivity")
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
        }
        if (modern) { press("Дополнительно"); press("Настройки"); }
        await("Интерфейс",true,true);
        checkPicker(modern);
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
                modern ? "Прозрачность виджета" : "Прозрачность", modern ? "Резервное копирование" : "Копии и хранилище"};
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
            if (i == 1) {
                checkPicker(modern);
                press(METHOD, true);
                await(WHEEL,false,false);
                await(DIAL,false,false);
                Shots.show((modern ? "expressive" : "classic") + "-time-method");
                press(modern ? DIAL : WHEEL);
                checkPicker(!modern);
                chooseStyles(modern);
                automatic(modern,modern,true);
            }
            if (i == 5) {
                check(find(nodes(),"Синтезатор речи") == null, "Unexpected speech engine in widgets");
                Shots.show((modern ? "expressive" : "classic") + "-widgets");
            }
            back();
            await("Настройки",true,false);
            if (i == 5) {
                await("Данные и журнал",false,true);
                boolean voice = find(nodes(),"Голосовые функции") != null;
                if (voiceAvailable != null) check(voiceAvailable == voice, "Different speech engine availability");
                voiceAvailable = voice;
                Log.i("AlarminProbe", "Optional speech engine category=" + voice + " modern=" + modern);
                if (voice) {
                    press("Голосовые функции");
                    await("Синтезатор речи",false,true);
                    back();
                    await("Настройки",true,false);
                }
            }
        }
    }
    private String exercise() {
        check(app.getSharedPreferences("database",0).getString("custom_folder","").contains("/alarmin-qa3-"),
                "Requires isolated QA profile");
        check(!appearance.getBoolean("expressive",false), "Start in Classic");
        var before = appearance.getAll();
        var clear = appearance.edit();
        for (String key : STYLES) clear.remove(key);
        check(clear.commit(), "Isolated style defaults");
        try {
            return roundTrip();
        } finally {
            var restore = appearance.edit();
            for (String key : STYLES) {
                if (before.containsKey(key)) restore.putInt(key,(Integer)before.get(key));
                else restore.remove(key);
            }
            check(restore.commit(), "Restore style options");
        }
    }

    private String roundTrip() {
        // Prepare the isolated test case, including a retry after an interrupted UI assertion.
        options.edit().putBoolean("alarm_auto_new",false).putBoolean("alarm_auto_edit",false).commit();
        appearance.edit().putBoolean("settings_advanced",false).putBoolean("add_icon_only",false).remove("wheel_time").commit();
        for (int pass = 0; pass <= 2; pass++) {
            boolean modern = pass == 1;
            String name = modern ? "expressive" : "classic";
            Log.i("AlarminProbe", "Settings pass " + pass);
            open(modern);
            if (pass < 2) Shots.show(name + "-simple");
            switchLevel(modern,true,pass < 2 ? name + "-mode-menu" : null);
            await("Будильники",false,true);
            if (pass < 2) {
                Shots.show(name + "-advanced");
                categories(modern);
            } else {
                press("Будильники");
                selectedStyles(false);
                styleValues(true,1,0);
                automatic(false,false,false);
                back();
            }
            switchLevel(modern,false,null);
            checkPicker(pass == 0);
            if (pass < 2) {
                press("Интерфейс");
                press(modern ? "Classic · Alarmius" : "Material 3 Expressive");
                SystemClock.sleep(1600);
            } else back();
        }
        return "PASS Classic -> Expressive -> Classic, 7+7 categories, voiceCategory=" + voiceAvailable
                + ", both mode menus, wheel and dial, independent shell styles, 2 shared switches, icon/label, Back";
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
        Shots.show(name);
    }

    // Legacy QA entry points now exercise primary navigation and the shared label selector.
    static String clocks(Instrumentation runner, Context app) throws Exception {
        return NavigationProbe.run((ProbeRunner) runner, app, "navQuick4");
    }

    static String labels(Instrumentation runner, Context app) throws Exception {
        return NavigationProbe.run((ProbeRunner) runner, app, "navQuick4");
    }

    static String persisted(Instrumentation runner, Context app, boolean capture) throws Exception {
        var test = new ModeProbe(runner,app);
        check(app.getSharedPreferences("database",0).getString("custom_folder","").contains("/alarmin-qa3-"),
                "Requires isolated QA profile");
        boolean modern = test.appearance.getBoolean("expressive",false);
        if (modern) {
            runner.startActivitySync(new Intent().setClassName(APP,APP+".expressive.ExpressiveMainActivity")
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
            test.press("Дополнительно");
            test.press("Настройки");
        } else app.startActivity(new Intent().setClassName(APP,APP+".settings.SettingsActivity")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
        test.await("Настройки",true,false);
        test.press("Будильники");
        test.checkPicker(true);
        test.selectedStyles(modern);
        test.automatic(modern,true,false);
        test.back();
        test.await("Настройки",true,false);
        if (capture) {
            String name = modern ? "expressive" : "classic";
            test.bottom("Данные и журнал",name + "-advanced-end");
            test.switchLevel(modern,false,null);
            test.checkPicker(true);
            test.bottom("Показывать раздел События", name + "-simple-end");
            test.switchLevel(modern,true,null);
            test.await("Будильники",false,true);
            check(test.appearance.getBoolean("settings_advanced",false),"Mode restored");
        }
        test.back();
        if (modern) test.await("Добавить будильник",false,true);
        return "PASS reopened advanced settings, wheel picker, both shell-specific styles, both activation flags, system Back, modern=" + modern;
    }

    static String run(Instrumentation runner, Context app) throws Exception {
        return new ModeProbe(runner,app).exercise();
    }
}
