package com.omrade.alarmin.qa;

import android.app.Activity;
import android.app.Instrumentation;
import android.app.UiAutomation;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Rect;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.text.format.DateFormat;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;

import java.util.ArrayList;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.function.IntConsumer;
import java.util.function.Predicate;

/** Exercise the two real editors. Only runs in the isolated QA work area, with automatic activation off. */
final class WheelProbe {
    private static final String APP = "com.omrade.alarmin";
    private static final String KEY = "wheel_time";
    private static final Uri ROWS = Uri.parse("content://" + APP + ".DatabaseProvider/alarms");
    private static final int SET = AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.getId();
    private static final int FORWARD = AccessibilityNodeInfo.ACTION_SCROLL_FORWARD;
    private static final int BACK = AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD;
    private final String label = "QA-" + UUID.randomUUID().toString().substring(0, 9);
    private final Instrumentation runner;
    private final Context app;
    private final boolean modern;
    private boolean drum;
    private int dial;
    private final IntConsumer orientation;
    private final UiAutomation ui;
    private final SharedPreferences prefs;
    private Instrumentation.ActivityMonitor monitor, homeMonitor;
    private Activity home;

    private WheelProbe(Instrumentation runner, Context app, boolean modern, IntConsumer orientation) {
        this.runner = runner;
        this.app = app;
        this.modern = modern;
        this.orientation = orientation;
        ui = runner.getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES);
        prefs = app.createDeviceProtectedStorageContext().getSharedPreferences("appearance", 0);
    }

    private static void require(boolean ok, String why) { if (!ok) throw new AssertionError(why); }
    private int id(String name) { return app.getResources().getIdentifier(name, "id", APP); }

    private <T> T main(Callable<T> code) throws Exception {
        var task = new FutureTask<>(code);
        runner.runOnMainSync(task);
        return task.get();
    }

    private void guard() throws Exception {
        var config = app.getSharedPreferences("database", 0);
        String work = app.getSharedPreferences("qa_alpha_3_update_work", 0).getString("path", "");
        require(APP.equals(app.getPackageName()) && config.getBoolean("custom_enabled", false)
                && work.equals(config.getString("custom_folder", ""))
                && work.startsWith(app.getFilesDir().getAbsolutePath() + "/alarmin-qa3-"), "Expected QA area");
        require(prefs.getBoolean("expressive", false) == modern, "Select expected shell");
        var options = (SharedPreferences)Class.forName(APP + ".database.DatabaseSnapshots", true, app.getClassLoader())
                .getMethod("notificationPreferences", Context.class).invoke(null, app);
        require(!options.getBoolean("alarm_auto_new",false) && !options.getBoolean("alarm_auto_edit",false),
                "Disable automatic activation in QA");
        try (var c = app.getContentResolver().query(ROWS, new String[]{"_id"}, "_id>0", null,null)) {
            require(c != null && !c.moveToFirst(), "Expected an empty QA list");
        }
    }

    // Exercise both formats on the phone without rewriting the system clock preference.
    private void formats() throws Exception {
        main(() -> {
            Class<?> type = Class.forName(APP + ".alarms.AlarmTimeWheels", true, app.getClassLoader());
            var get = type.getMethod("getTimeMinutes");
            var set = type.getMethod("setTimeMinutes", int.class);
            for (boolean full : new boolean[]{true, false}) {
                if (!modern) measureClassic(type, full);
                View picker = (View)(modern
                        ? type.getConstructor(Context.class, boolean.class, int.class, int.class, int.class)
                            .newInstance(home, full, 0xff000000, 0xff303030, 0xffcccccc)
                        : type.getConstructor(Context.class, boolean.class).newInstance(home, full));
                View h = picker.findViewById(id("alarm_wheel_hours"));
                View m = picker.findViewById(id("alarm_wheel_minutes"));
                View period = picker.findViewById(id("alarm_wheel_period"));
                require((period == null) == full, "12/24 period visibility");
                for (int i = 0; i < 1440; i++) {
                    set.invoke(picker, i);
                    require(get.invoke(picker).equals(i), "Minute round-trip " + i);
                }
                require(m.performAccessibilityAction(FORWARD, null) && get.invoke(picker).equals(1380), "59 to 00");
                require(h.performAccessibilityAction(FORWARD, null) && get.invoke(picker).equals(0), "23 to 00");
                if (!full) {
                    var n = h.createAccessibilityNodeInfo();
                    require(n.getRangeInfo().getCurrent() == 12 && n.getRangeInfo().getMin() == 1, "Midnight");
                    require(period.performClick() && get.invoke(picker).equals(720), "Noon");
                    require(h.performAccessibilityAction(BACK,null) && get.invoke(picker).equals(660), "11 AM");
                    require(period.performClick() && get.invoke(picker).equals(1380), "11 PM");
                }
            }
            return null;
        });
        if (!modern) Shots.report("PASS Classic wheel alignment, component widths 320/411/640dp at "
                + "160/420/240dpi, 12h and 24h, keyboard and AM/PM controls");
    }

    // Measure real Android views with local resources only. Do not change the phone's settings.
    private void measureClassic(Class<?> type, boolean full) throws Exception {
        var keyboard = Class.forName(APP + ".alarms.ClassicTimeInput", true, app.getClassLoader())
                .getDeclaredConstructor(Context.class, LinearLayout.class, boolean.class);
        keyboard.setAccessible(true);
        for (int[] size : new int[][]{{320, 480, 160}, {411, 820, 420}, {640, 360, 240}}) {
            var config = new Configuration(home.getResources().getConfiguration());
            config.screenWidthDp = size[0];
            config.screenHeightDp = size[1];
            config.densityDpi = size[2];
            config.orientation = size[0] > size[1] ? Configuration.ORIENTATION_LANDSCAPE : Configuration.ORIENTATION_PORTRAIT;
            Context context = home.createConfigurationContext(config);
            require(context.getResources().getDisplayMetrics().densityDpi == size[2], "Configuration density");
            var picker = (LinearLayout)type.getConstructor(Context.class, boolean.class).newInstance(context, full);
            keyboard.newInstance(context, picker, full);
            int width = Math.round(size[0] * context.getResources().getDisplayMetrics().density);
            picker.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.AT_MOST),
                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
            picker.layout(0, 0, picker.getMeasuredWidth(), picker.getMeasuredHeight());
            Rect h = localBounds(picker, "alarm_wheel_hours"), m = localBounds(picker, "alarm_wheel_minutes");
            float axis = picker.getWidth() * .5f;
            require(picker.getWidth() <= width && Math.abs((h.exactCenterX() + m.exactCenterX()) * .5f - axis) <= 1
                    && Math.abs(h.width() - m.width()) <= 1 && h.right <= m.left, "Wheel symmetry at " + width);
            if (!drum) require(Math.abs(localBounds(picker, "alarm_wheel_colon").exactCenterX() - axis) <= 1,
                    "Colon at " + width);
            int bottom = Math.max(h.bottom, m.bottom);
            require(localBounds(picker, "alarm_wheel_keyboard").top >= bottom, "Keyboard at " + width);
            if (!full) require(localBounds(picker, "alarm_wheel_period").top >= bottom, "Period at " + width);
        }
    }

    private Rect localBounds(LinearLayout picker, String name) {
        View part = picker.findViewById(id(name));
        require(part != null && part.getWidth() > 0 && part.getHeight() > 0, "Missing " + name);
        Rect bounds = new Rect();
        part.getDrawingRect(bounds);
        picker.offsetDescendantRectToMyCoords(part, bounds);
        return bounds;
    }

    private static boolean ours(AccessibilityNodeInfo n) {
        return n != null && APP.equals(String.valueOf(n.getPackageName()));
    }

    private static void collect(AccessibilityNodeInfo n, ArrayList<AccessibilityNodeInfo> result, int depth) {
        if (!ours(n) || depth > 45 || result.size() > 350) return;
        if (n.isVisibleToUser() && n.isEnabled()) result.add(n);
        for (int i = 0; i < n.getChildCount(); i++) collect(n.getChild(i), result, depth + 1);
    }

    private AccessibilityNodeInfo await(String what, Predicate<AccessibilityNodeInfo> match) {
        long end = SystemClock.elapsedRealtime() + 7800;
        var all = new ArrayList<AccessibilityNodeInfo>();
        do {
            if (Build.VERSION.SDK_INT >= 34) ui.clearCache();
            var root = ui.getRootInActiveWindow();
            if (ours(root) && Build.VERSION.SDK_INT < 34) root.refresh();
            all.clear();
            collect(root, all, 0);
            for (var n : all) if (match.test(n)) return n;
            if (all.isEmpty()) ((ProbeRunner)runner).announceHost(ui);
            SystemClock.sleep(120);
        } while (SystemClock.elapsedRealtime() < end);
        throw new AssertionError("Missing " + what + ", nodes=" + all.size());
    }

    private static boolean matches(AccessibilityNodeInfo n, String label) {
        return String.valueOf(n.getText()).contains(label) || String.valueOf(n.getContentDescription()).equals(label);
    }

    private void act(AccessibilityNodeInfo n, int action, Bundle args) {
        var root = ui.getRootInActiveWindow();
        require(ours(n) && ours(root) && n.getWindowId() == root.getWindowId()
                && n.performAction(action, args), "Action failed " + action);
    }

    private void click(AccessibilityNodeInfo n) {
        for (int i = 0; i < 10 && ours(n); i++, n = n.getParent()) {
            if (!n.isEditable() && !n.isCheckable() && (n.isClickable() ||
                    n.getActionList().contains(AccessibilityNodeInfo.AccessibilityAction.ACTION_CLICK))) {
                act(n, AccessibilityNodeInfo.ACTION_CLICK, null);
                SystemClock.sleep(450);
                return;
            }
        }
        throw new AssertionError("Clickable parent not found");
    }

    private void click(String text) {
        click(await(text, n -> !n.isEditable() && matches(n,text)));
    }

    private void materialTick(int value) {
        // The minute marks are already in the tree during the Material crossfade.
        runner.waitForIdleSync();
        SystemClock.sleep(1200);
        var tick = await("dial mark " + value, node -> {
            String title = String.valueOf(node.getContentDescription());
            String text = String.valueOf(node.getText());
            return !node.isEditable() && !title.startsWith("Часы, ") && !title.startsWith("Минуты, ")
                    && (title.matches("0?" + value + "([^0-9].*)?") || text.matches("0?" + value));
        });
        tapNode(tick,"mark "+value);
    }

    private void tapNode(AccessibilityNodeInfo tick, String item) {
        var r = new Rect();
        tick.getBoundsInScreen(r);
        var root = ui.getRootInActiveWindow();
        require(!r.isEmpty() && ours(root) && tick.getWindowId() == root.getWindowId(), "Missing dial mark bounds");
        Shots.report("Dial "+item+" "+r.toShortString());
        long start = SystemClock.uptimeMillis();
        for (int action : new int[]{MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP}) {
            var event = MotionEvent.obtain(start, SystemClock.uptimeMillis(), action, r.centerX(), r.centerY(), 0);
            event.setSource(android.view.InputDevice.SOURCE_TOUCHSCREEN);
            try { require(ui.injectInputEvent(event,true), "Dial tap"); }
            finally { event.recycle(); }
            SystemClock.sleep(action==MotionEvent.ACTION_DOWN ? 90 : 550);
        }
    }

    private AccessibilityNodeInfo draftTime() {
        return await("time", n -> String.valueOf(n.getText()).matches(".*[0-9]{1,2}:[0-9]{2}.*") && !n.isEditable());
    }

    private void openTime() { click(draftTime()); }

    private Rect control(String name, boolean icon) {
        var node = await(name, n -> icon ? name.equals(String.valueOf(n.getContentDescription()))
                : name.equals(String.valueOf(n.getText())));
        if (icon) require(node.getText() == null || node.getText().length() == 0, "Text on icon " + name);
        var bounds = new Rect();
        node.getBoundsInScreen(bounds);
        require(!bounds.isEmpty(), "Empty control " + name);
        return bounds;
    }

    private void layout(String toggle) {
        runner.waitForIdleSync();
        Rect title = control("Время будильника", false);
        Rect input = control(toggle, true);
        Rect cancel = control("Отмена", false);
        Rect ok = control("Выбрать время", true);
        require(input.centerX() > title.right && title.centerY() >= input.top && title.centerY() <= input.bottom
                && cancel.top > input.bottom && cancel.centerY() >= ok.top && cancel.centerY() <= ok.bottom
                && ok.centerX() - cancel.centerX() > (input.right - title.left) / 2,
                "Time dialog layout " + toggle + " " + title + " " + input + " " + cancel + " " + ok);
    }

    // The test starts from distinct known values. Locate the field by value, even if
    // TimeInput currently exposes the other field as a button until it gets focus.
    private void typePart(int previous, String digits) {
        Predicate<AccessibilityNodeInfo> old = n -> String.valueOf(n.getText()).matches("0?" + previous);
        var field = await("manual value " + previous, old);
        if (!field.isEditable()) click(field);
        else if (!field.isFocused()) act(field, AccessibilityNodeInfo.ACTION_CLICK, null);
        field = await("editable " + previous, n -> old.test(n) && n.isEditable() && n.isFocused());
        var args = new Bundle();
        args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, digits);
        // act also verifies the active Alarmin window. No global keyboard injection.
        act(field, AccessibilityNodeInfo.ACTION_SET_TEXT, args);
        runner.waitForIdleSync();
        await("typed " + digits, n -> String.valueOf(n.getText()).matches("0?" + Integer.parseInt(digits)));
    }

    private void typeTime(String back, int previousMinute) {
        click("Ввести время");
        await("manual time input", AccessibilityNodeInfo::isEditable);
        // Wait for the IME inset animation before sampling four separate accessibility nodes.
        SystemClock.sleep(1050);
        layout(back);
        typePart(7, "08");
        typePart(previousMinute, "37");
    }

    private void keyboardAndCancel(String before) {
        layout("Ввести время");
        int oldHour = value(true), oldMinute = value(false);
        int changed = oldMinute == 25 ? 26 : 25;
        chooseHour(7);
        set(false, changed);
        String back = dial == 0 ? "Колесо" : "Циферблат";
        typeTime(back, changed);
        if (!drum && dial == 0) Shots.show("expressive-keyboard");
        click(back);
        SystemClock.sleep(650);
        require(value(true) == 8 && value(false) == 37, "Typed 08:37 lost on return to " + back);
        click("Отмена");
        await("draft after cancel", n -> "Сохранить".equals(String.valueOf(n.getContentDescription())));
        require(before.equals(String.valueOf(draftTime().getText())), "Time changed by cancellation");
        openTime();
        require(value(true) == oldHour && value(false) == oldMinute, "Cancelled value persisted on reopen");
    }

    private AccessibilityNodeInfo column(boolean hour) {
        return await(hour ? "hours" : "minutes", n -> (dial != 0 || n.isScrollable())
                && n.getContentDescription() != null && n.getContentDescription().toString().startsWith(
                        hour ? "Часы, " : "Минуты, "));
    }

    private int value(boolean hour) {
        var n = column(hour);
        require(n.refresh(), "Cannot refresh picker value");
        if (n.getRangeInfo() != null) return (int)n.getRangeInfo().getCurrent();
        return Integer.parseInt(n.getContentDescription().toString().split(", ")[1].trim());
    }

    private void set(boolean hour, int value) {
        Bundle args = new Bundle();
        args.putFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE, value);
        act(column(hour), SET, args);
        runner.waitForIdleSync();
        require(value(hour) == value, "Incorrect selection " + value);
    }

    private static Rect bounds(View view) {
        require(view != null && view.isShown() && view.getWidth() > 0 && view.getHeight() > 0, "Hidden time control");
        int[] point = new int[2];
        view.getLocationOnScreen(point);
        return new Rect(point[0], point[1], point[0] + view.getWidth(), point[1] + view.getHeight());
    }

    private void centered(boolean typing) throws Exception {
        if (modern || dial != 0) return;
        Activity activity = editor();
        String report = main(() -> {
            // Exclude the area reserved by Android for side navigation.
            Rect form = bounds(activity.findViewById(id("key_layout")));
            Rect left = bounds(activity.findViewById(id(typing ? "manual_hour" : "alarm_wheel_hours")));
            Rect right = bounds(activity.findViewById(id(typing ? "manual_minute" : "alarm_wheel_minutes")));
            float axis = form.exactCenterX();
            float middle = (left.exactCenterX() + right.exactCenterX()) / 2f;
            require(Math.abs(middle - axis) <= 1 && Math.abs(left.width() - right.width()) <= 1
                    && left.right <= right.left && Math.abs(left.centerY() - right.centerY()) <= 1,
                    "Unbalanced picker " + left + " " + right + " in " + form);
            if (!typing) {
                Rect button = bounds(activity.findViewById(id("alarm_wheel_keyboard")));
                require(button.top >= Math.max(left.bottom, right.bottom), "Keyboard overlaps wheels " + button);
                if (!drum) {
                    Rect colon = bounds(activity.findViewById(id("alarm_wheel_colon")));
                    require(Math.abs(colon.exactCenterX() - axis) <= 1, "Colon off axis " + colon);
                }
            }
            return "PASS centered " + (drum ? "drum" : "wheel") + (typing ? " keyboard" : "")
                    + " form=" + form.width() + "px density=" + activity.getResources().getDisplayMetrics().densityDpi
                    + " axis=" + axis + " columns=" + left.exactCenterX() + "," + right.exactCenterX();
        });
        Shots.report(report);
    }

    private void drag(boolean fast) {
        var minutes = column(false);
        var bounds = new Rect();
        minutes.getBoundsInScreen(bounds);
        require(bounds.width() > 0 && bounds.height() > 0 && ours(ui.getRootInActiveWindow()), "Missing minute bounds");
        long start = SystemClock.uptimeMillis();
        int steps = fast ? 5 : 16;
        for (int i = 0; i <= steps; i++) {
            int type = i == 0 ? MotionEvent.ACTION_DOWN : i == steps ? MotionEvent.ACTION_UP : MotionEvent.ACTION_MOVE;
            if (i == steps && !fast) SystemClock.sleep(150);
            float y = bounds.centerY() + bounds.height() / (drum ? 4.25f : 3f) * (.5f - (float)i / steps);
            MotionEvent event = MotionEvent.obtain(start, SystemClock.uptimeMillis(), type, bounds.centerX(), y, 0);
            event.setSource(InputDevice.SOURCE_TOUCHSCREEN);
            try { require(ui.injectInputEvent(event, !fast), "Wheel input failed"); } finally { event.recycle(); }
            SystemClock.sleep(fast ? 8 : 24);
        }
    }

    private Activity editor() {
        long end = SystemClock.elapsedRealtime() + 8500;
        do {
            Activity a = monitor.getLastActivity();
            if (a != null && !a.isFinishing() && !a.isDestroyed()) return a;
            SystemClock.sleep(130);
        } while (SystemClock.elapsedRealtime() < end);
        throw new AssertionError("Editor activity missing");
    }

    private void rotate(int direction, int expected) {
        Activity before = editor();
        orientation.accept(direction);
        runner.runOnMainSync(() -> before.setRequestedOrientation(direction));
        long end = SystemClock.elapsedRealtime() + 9000;
        while (editor().getResources().getConfiguration().orientation != expected && SystemClock.elapsedRealtime() < end)
            SystemClock.sleep(150);
        require(editor().getResources().getConfiguration().orientation == expected, "Rotation " + expected);
        SystemClock.sleep(850);
        require(value(true) == (dial == 0 ? 7 : 10) && value(false) == (dial == 0 ? 25 : 8),
                "Draft lost on rotation");
        if (modern) layout("Ввести время");
    }

    private void open(boolean existing) throws Exception {
        if (modern) {
            click(existing ? label : "Добавить будильник");
            await("alarm editor", n -> "Сохранить".equals(String.valueOf(n.getContentDescription())));
            if (existing && dial == 0 && !drum) {
                require(prefs.edit().putBoolean(KEY, false).commit(), "Dial selection");
                openTime();
                layout("Ввести время");
                Shots.show("expressive-dial");
                click("Отмена");
                require(prefs.edit().putBoolean(KEY, true).commit(), "Wheel selection");
            }
            String before = String.valueOf(draftTime().getText());
            openTime();
            if (!existing) keyboardAndCancel(before);
        } else {
            main(() -> {
                home = homeMonitor.getLastActivity();
                var page = home.getFragmentManager().findFragmentByTag("classic:ALARMS");
                require(home.hasWindowFocus() && page != null && page.isVisible(), "Classic list visibility");
                if (existing) {
                    ListView list = page.getView().findViewById(android.R.id.list);
                    require(list != null && list.getCount() == 1 && list.getChildCount() == 1, "Classic alarm list");
                    require(list.performItemClick(list.getChildAt(0), 0, list.getItemIdAtPosition(0)), "Classic edit");
                } else {
                    require(page.getView().findViewById(id("btn_add")).performClick(), "Classic add");
                }
                return null;
            });
            editor();
            SystemClock.sleep(600);
        }
        column(true);
        column(false);
    }

    private long save(boolean create, int expected) throws Exception {
        if (modern) {
            click("Выбрать время");
            if (create) {
                var field = await("name", AccessibilityNodeInfo::isEditable);
                Bundle args = new Bundle();
                args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, label);
                act(field, AccessibilityNodeInfo.ACTION_SET_TEXT, args);
                await("typed name", n -> n.isEditable() && matches(n,label));
            }
            click(await("editor save icon", n -> "Сохранить".equals(String.valueOf(n.getContentDescription()))));
            await("list", n -> !n.isEditable() && matches(n,label));
        } else {
            Activity a = editor();
            if (create) main(() -> {
                EditText name = a.findViewById(id("alarm_name_edit"));
                name.setText(label);
                return null;
            });
            require(runner.invokeMenuActionSync(a, id("action_positive"), 0), "Save action");
        }
        runner.waitForIdleSync();
        SystemClock.sleep(750);
        try (var c = app.getContentResolver().query(ROWS, new String[]{"_id","time_minutes","state_id"},
                "_id>0 AND name=?", new String[]{label}, null)) {
            require(c != null && c.moveToFirst() && c.getCount() == 1, "Saved QA row");
            require(c.getInt(1) == expected && c.getInt(2) == 0, "Incorrect saved time/state " + c.getInt(1));
            return c.getLong(0);
        }
    }

    private Rect minuteMark(String description) {
        var node = await(description, n -> description.equals(String.valueOf(n.getContentDescription())));
        Rect r = new Rect();
        node.getBoundsInScreen(r);
        require(!r.isEmpty(), "Empty mark " + description);
        return r;
    }

    private void faceDrag(boolean hours, int from, int to, int steps, int delay) {
        // Use the visible marks of the actual Compose dial, not a fixed dialog size.
        float cx, cy, radius;
        if (dial == 0) {
            Rect left = minuteMark("45, Минуты");
            Rect right = minuteMark("15, Минуты");
            cx = (left.exactCenterX() + right.exactCenterX()) / 2f;
            cy = (left.exactCenterY() + right.exactCenterY()) / 2f;
            radius = right.exactCenterX() - cx;
            require(radius > 0 && Math.abs(left.centerY() - right.centerY()) <= 2, "Minute mark geometry");
        } else {
            String title = hours ? "Циферблат, часы" : "Циферблат, минуты";
            var face = await(title, n -> title.contentEquals(String.valueOf(n.getContentDescription())));
            var rect = new Rect();
            face.getBoundsInScreen(rect);
            require(rect.width() > 0 && Math.abs(rect.width() - rect.height()) <= 2, "Face geometry " + rect);
            cx = rect.exactCenterX();
            cy = rect.exactCenterY();
            radius = rect.width() * .37f;
        }
        require(ours(ui.getRootInActiveWindow()), "Dial window lost focus");
        long start = SystemClock.uptimeMillis();
        for (int i = 0; i <= steps; i++) {
            double index = from + (to - from) * (double)i / steps;
            double radians = Math.PI * 2 * index / (hours ? 12 : 60);
            int kind = i == 0 ? MotionEvent.ACTION_DOWN : i == steps ? MotionEvent.ACTION_UP : MotionEvent.ACTION_MOVE;
            float x = cx + (float)(Math.sin(radians) * radius);
            float y = cy - (float)(Math.cos(radians) * radius);
            var e = MotionEvent.obtain(start, SystemClock.uptimeMillis(), kind, x, y, 0);
            e.setSource(InputDevice.SOURCE_TOUCHSCREEN);
            try { require(ui.injectInputEvent(e, true), "Face gesture"); } finally { e.recycle(); }
            SystemClock.sleep(delay);
            if (!hours && dial==2 && from==55 && to==65 && i%5==0) {
                Shots.show((modern ? "expressive" : "classic")+"-roman-motion-"+(i/5));
            }
        }
        runner.waitForIdleSync();
        SystemClock.sleep(130);
    }

    private AccessibilityNodeInfo dialField(String field, int value) {
        return await(field + value, node -> String.valueOf(node.getContentDescription()).startsWith(field)
                && (Build.VERSION.SDK_INT >= 34 || node.refresh())
                && String.valueOf(node.getContentDescription()).matches(field + "0?" + value));
    }

    private void expectDial(int h, int m) {
        boolean full = DateFormat.is24HourFormat(app);
        int display = full ? h : (h + 11) % 12 + 1;
        dialField("Часы, ", display);
        dialField("Минуты, ", m);
        if (!full) {
            String period = java.text.DateFormatSymbols.getInstance(app.getResources().getConfiguration()
                    .getLocales().get(0)).getAmPmStrings()[h / 12];
            await("dial period " + period, n -> period.equalsIgnoreCase(String.valueOf(n.getText())));
        }
    }

    private void minuteTurns(String name) {
        expectDial(0, 0);
        // Independent taps at opposite sides of the boundary must not carry an hour.
        faceDrag(false, 59, 59, 1, 45);
        expectDial(0, 59);
        faceDrag(false, 0, 0, 1, 45);
        expectDial(0, 0);
        // A single DOWN/UP pair per two complete turns. The end angle alone is insufficient.
        faceDrag(false, 0, 120, 40, 9);
        expectDial(2, 0);
        faceDrag(false, 0, -120, 40, 9);
        expectDial(0, 0);
        faceDrag(false, 0, -1, 4, 24);
        expectDial(23, 59);
        Shots.show(name + "-2359");
        faceDrag(false, 59, 60, 4, 24);
        expectDial(0, 0);
        Shots.show(name + "-0000");
        Shots.report("PASS " + name + " minute taps keep hour, two turns both ways, 00:00 -> 23:59 -> 00:00");
    }

    private void classicKeyboard(String h, String m, boolean back) throws Exception {
        click("Ввести время");
        SystemClock.sleep(620);
        main(() -> {
            EditText hours = editor().findViewById(id("manual_hour"));
            EditText minutes = editor().findViewById(id("manual_minute"));
            require(hours.isShown() && minutes.isShown(), "Expected Classic numeric fields");
            hours.setText(h);
            minutes.setText(m);
            return null;
        });
        runner.waitForIdleSync();
        centered(true);
        if (!back) return;
        if (dial == 1) Shots.show("classic-manual-analog");
        if (dial == 0 && !drum) Shots.show("classic-manual-wheel");
        click(dial == 0 ? "Колесо" : "Циферблат");
        SystemClock.sleep(550);
        require(value(true) == 8 && value(false) == 37, "Classic keyboard return");
        Shots.report("PASS Classic manual 08:37 and return, dial=" + dial + ", drum=" + drum);
    }

    private void chooseHour(int hour) {
        if (DateFormat.is24HourFormat(app)) {
            set(true, hour);
        } else {
            set(true, (hour + 11) % 12 + 1);
            var period = await("period", n -> String.valueOf(n.getContentDescription()).startsWith("Время суток, "));
            String selected = java.text.DateFormatSymbols.getInstance(app.getResources().getConfiguration()
                    .getLocales().get(0)).getAmPmStrings()[hour / 12];
            if (!String.valueOf(period.getText()).equalsIgnoreCase(selected)) click(period);
        }
    }

    private String analog(String shell) throws Exception {
        String name = shell + (dial == 1 ? "-analog" : "-roman");
        boolean full = DateFormat.is24HourFormat(app);
        await("initial hour selection", n -> "Циферблат, часы".equals(String.valueOf(n.getContentDescription())));
        chooseHour(10);
        set(false, 8);
        Shots.show(name);
        faceDrag(true, 10, 10, 2, 30);
        String minutes = "Циферблат, минуты";
        await("tap hour", n -> minutes.equals(String.valueOf(n.getContentDescription())));
        rotate(0, 2);
        await("landscape minute field", n -> minutes.equals(String.valueOf(n.getContentDescription())));
        Shots.show(name + "-landscape");
        rotate(1, 1);
        await("portrait minute field", n -> minutes.equals(String.valueOf(n.getContentDescription())));
        click(column(true));
        faceDrag(true, 10, 12, 14, 28);
        require(value(true) == 12 && value(false) == 8, "Hour crossing");
        await("automatic minute selection", n -> "Циферблат, минуты".contentEquals(String.valueOf(n.getContentDescription())));
        faceDrag(false, 59, 61, 6, 8);
        expectDial(13, 1);
        if (dial==2) {
            faceDrag(false,55,65,20,20);
            expectDial(14,5);
            Shots.report("PASS continuous minute arc 13:55 through 14:05, fractional positions captured");
        }
        Shots.report("PASS " + name + " hour gesture auto-advanced to minutes without a click");
        click(column(true));
        await("return to hours", n -> "Циферблат, часы".equals(String.valueOf(n.getContentDescription())));
        chooseHour(0);
        set(false, 0);
        click(column(false));
        minuteTurns(name);
        faceDrag(false, 0, -1, 4, 24);
        expectDial(23, 59);
        long id = save(true,1439);
        open(true);
        require(value(true) == (full ? 23 : 11) && value(false) == 59, "Dial reopen 23:59");
        chooseHour(0);
        set(false, 0);
        if (!modern) {
            classicKeyboard("08", "37", true);
            classicKeyboard(full ? "00" : "12", "00", false);
        }
        require(save(false, 0) == id, "Dial ID after edit");
        return "PASS " + name + " hour to minute auto-advance, return to hours, wrap, rotation, 23:59 save and reopen, 00:00 edit"
                + (modern ? ", dialog layout, typed 08:37, return and cancel" : "");
    }

    private String exercise() throws Exception {
        guard();
        boolean had = prefs.contains(KEY), previous = prefs.getBoolean(KEY, false);
        String shell = modern ? "expressive" : "classic";
        String cls = APP + (modern ? ".expressive.ExpressiveMainActivity" : ".MainActivity");
        String dialKey = shell + "_dial_style", wheelKey = shell + "_wheel_style";
        int oldDial = prefs.getInt(dialKey, -1), oldWheel = prefs.getInt(wheelKey, -1);
        String style = drum ? "-drum" : "-wheel";
        var theme = app.getSharedPreferences("alarmin_expressive", Context.MODE_PRIVATE);
        String previousTheme = theme.getString("appearance_mode", null);
        String mode = drum || dial == 1 ? "dark" : "light";
        homeMonitor = runner.addMonitor(cls, null, false);
        monitor = modern ? homeMonitor : runner.addMonitor(APP + ".alarms.AlarmInfoActivity", null, false);
        try {
            require(prefs.edit().putBoolean(KEY,dial == 0).putInt(dialKey,dial)
                    .putInt(wheelKey,drum ? 1 : 0).commit(), "Picker selection");
            if (modern) require(theme.edit().putString("appearance_mode", mode).commit(), "Expressive theme");
            orientation.accept(1);
            home = runner.startActivitySync(new Intent().setClassName(APP, cls)
                    .putExtra("tab", 0).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
            runner.waitForIdleSync();
            SystemClock.sleep(650);
            if (modern) {
                boolean light = main(() -> Build.VERSION.SDK_INT >= 30
                        ? (home.getWindow().getInsetsController().getSystemBarsAppearance()
                            & android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS) != 0
                        : (home.getWindow().getDecorView().getSystemUiVisibility() & View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR) != 0);
                require(light == mode.equals("light"), "Expressive status bar theme");
            }
            if (dial == 0) formats();
            open(false);
            if (dial != 0) return analog(shell);
            boolean full = DateFormat.is24HourFormat(app);
            require(column(true).getRangeInfo().getMax() == (full ? 23 : 12), "Clock format");
            if (!modern) classicKeyboard("08", "37", true);
            set(true, 7);
            set(false, 25);
            drag(false);
            SystemClock.sleep(430);
            require(value(true) == 7 && value(false) == 26, "Slow drag");
            drag(true);
            SystemClock.sleep(1250);
            int after = value(false);
            require(value(true) == 7 && after > 27, "Fling " + after);
            set(false, 25);
            centered(false);
            Shots.show(shell + style + "-portrait");
            rotate(0, 2);
            centered(false);
            Shots.show(shell + style + "-landscape");
            rotate(1, 1);
            chooseHour(23);
            set(false, 59);
            long id = save(true,1439);
            open(true);
            require(value(true) == (full ? 23 : 11) && value(false) == 59, "Reopen 23:59");
            act(column(true), FORWARD, null);
            require(value(true) == (full ? 0 : 12) && value(false) == 59, "Hour boundary");
            act(column(true), BACK, null);
            require(value(true) == (full ? 23 : 11), "Reverse hour");
            act(column(true), FORWARD, null);
            drag(false);
            require(save(false, 0) == id, "Original ID after edit");
            if (modern && !drum) {
                require(prefs.edit().putBoolean(KEY,false).commit(),"Switch to Material dial");
                click(label);
                await("alarm editor", n -> "Сохранить".equals(String.valueOf(n.getContentDescription())));
                openTime();
                await("dial keyboard toggle", n -> matches(n, "Ввести время"));
                tapNode(dialField("Минуты, ", 0),"minute field");
                minuteTurns("expressive-dial");
                tapNode(dialField("Часы, ", full ? 0 : 12),"hour field");
                materialTick(7);
                // 25 cannot be an hour mark. No click on the minute selector in between.
                materialTick(25);
                expectDial(7, 25);
                faceDrag(false, 25, -35, 24, 10);
                expectDial(6, 25);
                faceDrag(false, 25, 85, 24, 10);
                expectDial(7, 25);
                Shots.show("expressive-dial-edit");
                require(save(false, 445) == id, "Same record after Material dial edit");
                Shots.report("PASS standard dial auto-advance 07:25");
                click(label);
                await("alarm editor", n -> "Сохранить".equals(String.valueOf(n.getContentDescription())));
                openTime();
                typeTime("Циферблат", 25);
                click("Циферблат");
                layout("Ввести время");
                await("returned hour 08", n -> String.valueOf(n.getContentDescription()).matches("Часы, 0?8"));
                await("returned minute 37", n -> "Минуты, 37".equals(String.valueOf(n.getContentDescription())));
                Shots.show("expressive-dial-typed");
                for (int direction : new int[]{0, 1}) {
                    orientation.accept(direction);
                    var current = editor();
                    runner.runOnMainSync(() -> current.setRequestedOrientation(direction));
                    int layoutId = direction == 0 ? 2 : 1;
                    long until = SystemClock.elapsedRealtime() + 7500;
                    while (editor().getResources().getConfiguration().orientation != layoutId
                            && SystemClock.elapsedRealtime() < until) SystemClock.sleep(100);
                    require(editor().getResources().getConfiguration().orientation == layoutId, "Material orientation");
                    SystemClock.sleep(950);
                    layout("Ввести время");
                    await("rotated hour", n -> String.valueOf(n.getContentDescription()).matches("Часы, 0?8"));
                    await("rotated minute", n -> "Минуты, 37".equals(String.valueOf(n.getContentDescription())));
                    if (direction == 0) Shots.show("expressive-dial-landscape");
                }
                click("Выбрать время");
                await("draft 08:37", n -> !n.isEditable() && String.valueOf(n.getText()).matches("0?8:37.*"));
                try (var c = app.getContentResolver().query(ROWS, new String[]{"time_minutes"},
                        "_id=? AND name=?", new String[]{Long.toString(id),label}, null)) {
                    require(c != null && c.moveToFirst() && c.getInt(0) == 445, "Checkmark saved the record early");
                }
                openTime();
                click("Ввести время");
                await("manual time input", AccessibilityNodeInfo::isEditable);
                typePart(8, "09");
                typePart(37, "42");
                require(save(false, 582) == id, "Manual confirmation 09:42");
            }
            return "PASS " + shell + style + ", both formats x1440, AM/PM, 23:59, 00:00, wrap, slow drag, fling "
                    + (after - 26) + " rows, rotation, accessibility, save, reopen, edit"
                    + (modern ? ", " + mode + " dialog layout, typed 08:37, return and cancel" : "")
                    + (modern && !drum ? ", standard dial auto-advance 07:25, typed 08:37 to dial and draft only, manual confirm 09:42" : "");
        } finally {
            boolean themeRestored = !modern || theme.edit().putString("appearance_mode", previousTheme).commit();
            orientation.accept(-1);
            Activity active = monitor.getLastActivity();
            if (active != null && !active.isFinishing() && !active.isDestroyed()) runner.runOnMainSync(active::finish);
            runner.removeMonitor(monitor);
            if (!modern) runner.removeMonitor(homeMonitor);
            app.getContentResolver().delete(ROWS, "_id>0 AND name=?", new String[]{label});
            var edit = prefs.edit();
            if (oldDial < 0) edit.remove(dialKey); else edit.putInt(dialKey,oldDial);
            if (oldWheel < 0) edit.remove(wheelKey); else edit.putInt(wheelKey,oldWheel);
            require((had ? edit.putBoolean(KEY, previous) : edit.remove(KEY)).commit(), "Restore picker mode");
            require(themeRestored, "Restore theme");
        }
    }

    static String run(Instrumentation runner, Context app, boolean modern, boolean drum, IntConsumer orientation)
            throws Exception {
        var probe = new WheelProbe(runner, app, modern, orientation);
        probe.drum = drum;
        return probe.exercise();
    }

    static String dials(Instrumentation runner, Context app, boolean modern, IntConsumer orientation) throws Exception {
        var probe = new WheelProbe(runner, app, modern, orientation);
        probe.dial = 1;
        String analog = probe.exercise();
        probe.dial = 2;
        return analog + ", " + probe.exercise();
    }
}
