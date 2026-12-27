package com.omrade.alarmin.qa;

import android.app.Activity;
import android.app.Instrumentation;
import android.app.UiAutomation;
import android.content.Context;
import android.content.Intent;
import android.graphics.Rect;
import android.net.Uri;
import android.os.SystemClock;
import android.util.Log;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.TimePicker;

import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

/** On-device input test. Save only a marked record in the isolated QA work area. */
public final class DialProbe {
    private static final String APP = "com.omrade.alarmin";
    private static final String LOG = "AlarminProbe";
    private final Instrumentation runner;
    private final Context app;
    private UiAutomation ui;
    private Activity home, editor;
    private TimePicker clock;
    private View dial, hours, minutes;
    private ScrollView scroll;
    private int initialScroll, cx, cy, radius;
    private int cancels, downs, ups, moves;
    private long downTime;
    private float lastX, lastY;
    private double receivedDegrees;
    private String phase;

    private DialProbe(Instrumentation runner, Context app) {
        this.runner = runner;
        this.app = app;
    }

    private static void require(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }

    private <T> T main(Callable<T> code) throws Exception {
        FutureTask<T> call = new FutureTask<>(code);
        runner.runOnMainSync(call);
        return call.get(5, TimeUnit.SECONDS);
    }

    private int countAlarms() {
        Uri rows = Uri.parse("content://" + APP + ".DatabaseProvider/alarms");
        try (var c = app.getContentResolver().query(rows, new String[]{"_id"}, "_id>0", null, null)) {
            return c.getCount();
        }
    }

    // Locate framework views using public APIs.
    private static View part(View v, String name) {
        if ((v.getId() >>> 24) == 1 && name.equals(v.getResources().getResourceEntryName(v.getId()))) return v;
        if (v instanceof ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); ++i) {
                View found = part(group.getChildAt(i), name);
                if (found != null) return found;
            }
        }
        return null;
    }

    private void open() throws Exception {
        home = runner.startActivitySync(new Intent().setClassName(APP, APP + ".MainActivity")
                .putExtra("tab", 0).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        var monitor = runner.addMonitor(APP + ".alarms.AlarmInfoActivity", null, false);
        try {
            runner.waitForIdleSync();
            SystemClock.sleep(650);
            main(() -> {
                var page = home.getFragmentManager().findFragmentByTag("classic:ALARMS");
                require(home.hasWindowFocus() && page != null && page.isVisible(), "Alarm list missing");
                View add = page.getView().findViewById(app.getResources().getIdentifier("btn_add", "id", APP));
                require(add.isShown() && add.isEnabled() && add.performClick(), "Cannot open alarm editor");
                return null;
            });
            editor = runner.waitForMonitorWithTimeout(monitor, 9000);
            require(editor != null && APP.equals(editor.getPackageName()), "Alarm editor missing");
        } finally {
            runner.removeMonitor(monitor);
        }
        runner.waitForIdleSync();
        SystemClock.sleep(650);
        main(() -> {
            clock = editor.findViewById(app.getResources().getIdentifier("alarm_time_picker", "id", APP));
            require(editor.hasWindowFocus() && clock.isShown(), "Expected a visible alarm time picker");
            dial = part(clock, "radial_picker");
            hours = part(clock, "hours");
            minutes = part(clock, "minutes");
            require(dial != null && dial.isShown() && hours != null && minutes != null,
                    "Expected the standard Android clock face and hour/minute header");
            require(hours.isActivated() || hours.isSelected(), "Expected hour selection on open");
            for (var p = clock.getParent(); p != null; p = p.getParent()) {
                if (p instanceof ScrollView) {
                    scroll = (ScrollView) p;
                    break;
                }
            }
            require(scroll != null && scroll.canScrollVertically(1), "Expected a scrollable editor");
            initialScroll = scroll.getScrollY();
            // Count events at the actual target without consuming them. A parent intercept
            // produces CANCEL even if the editor is already at its upper scroll limit.
            dial.setOnTouchListener((v, event) -> {
                receivedDegrees = Math.toDegrees(Math.atan2(event.getX() - v.getWidth() / 2f,
                        v.getHeight() / 2f - event.getY()));
                switch (event.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN: ++downs; break;
                    case MotionEvent.ACTION_MOVE: ++moves; break;
                    case MotionEvent.ACTION_UP: ++ups; break;
                    case MotionEvent.ACTION_CANCEL: ++cancels; break;
                }
                return false;
            });
            return null;
        });
    }

    private void format(boolean full, int hour) throws Exception {
        main(() -> {
            clock.setIs24HourView(full);
            clock.setHour(hour);
            clock.setMinute(37);
            return null;
        });
        runner.waitForIdleSync();
        main(() -> {
            int[] p = new int[2];
            dial.getLocationOnScreen(p);
            cx = p[0] + dial.getWidth() / 2;
            cy = p[1] + dial.getHeight() / 2;
            radius = Math.min(dial.getWidth(), dial.getHeight()) / 2;
            Rect visible = new Rect();
            int edge = Math.round(radius * 0.88f);
            int[] digits = new int[2];
            hours.getLocationOnScreen(digits);
            require(digits[1] >= p[1] + dial.getHeight()
                    && ((TextView) hours).getTextSize() <= 34 * app.getResources().getDisplayMetrics().scaledDensity,
                    "Expected compact time labels below dial");
            require(radius > 0 && dial.getGlobalVisibleRect(visible)
                    && visible.width() >= 2 * edge && visible.height() >= 2 * edge,
                    "Use portrait with the entire dial visible");
            return null;
        });
        header(hours);
        expect(hour, 37);
    }

    private void send(int action, float x, float y) throws Exception {
        if (action != MotionEvent.ACTION_CANCEL) {
            require(main(() -> editor.hasWindowFocus() && dial.isShown() && !editor.isFinishing()),
                    "Editor lost focus");
        }
        long now = SystemClock.uptimeMillis();
        if (action == MotionEvent.ACTION_DOWN) downTime = now;
        MotionEvent event = MotionEvent.obtain(downTime, now, action, x, y, 0);
        event.setSource(InputDevice.SOURCE_TOUCHSCREEN);
        try {
            require(ui.injectInputEvent(event, true), "Cannot inject touch " + action);
            lastX = x;
            lastY = y;
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) downTime = 0;
        } finally {
            event.recycle();
        }
    }

    private void header(View v) throws Exception {
        int[] p = main(() -> {
            int[] xy = new int[2];
            v.getLocationOnScreen(xy);
            xy[0] += v.getWidth() / 2;
            xy[1] += v.getHeight() / 2;
            require(v.isShown() && v.getWidth() > 0, "Hidden clock header");
            return xy;
        });
        send(MotionEvent.ACTION_DOWN, p[0], p[1]);
        SystemClock.sleep(45);
        send(MotionEvent.ACTION_UP, p[0], p[1]);
        runner.waitForIdleSync();
    }

    private void point(int action, double degrees, boolean inner) throws Exception {
        double a = Math.toRadians(degrees);
        double r = radius * (inner ? 0.61 : 0.85);
        send(action, (float) (cx + r * Math.sin(a)), (float) (cy - r * Math.cos(a)));
    }

    private void expect(int hour, int minute) throws Exception {
        long end = SystemClock.uptimeMillis() + 700;
        do {
            if (main(() -> {
                require(cancels == 0 && scroll.getScrollY() == initialScroll, phase
                        + " interrupted: CANCEL=" + cancels + ", MOVE=" + moves + ", scrollDelta="
                        + (scroll.getScrollY() - initialScroll));
                return clock.getHour() == hour && clock.getMinute() == minute;
            })) return;
            SystemClock.sleep(10);
        } while (SystemClock.uptimeMillis() < end);
        throw new AssertionError(phase + " expected " + hour + ":" + minute + ", got "
                + main(() -> clock.getHour() + ":" + clock.getMinute() + " requested="
                        + Math.toDegrees(Math.atan2(lastX-cx,cy-lastY)) + " received=" + receivedDegrees));
    }

    private void touch(int degrees, int h, int m, boolean hold) throws Exception {
        phase = hold ? "long press" : "short tap";
        point(MotionEvent.ACTION_DOWN, degrees, false);
        SystemClock.sleep(hold ? ViewConfiguration.getLongPressTimeout() + 250L : 45);
        expect(h, m);
        point(MotionEvent.ACTION_UP, degrees, false);
        expect(h, m);
    }

    // Two full turns, then cross twelve once more. Every labelled position is
    // checked while the finger is down, including 11/12/1 and 23/00/13.
    private void turns(boolean hourMode, boolean inner, int direction, boolean slow, int fixed) throws Exception {
        phase = (hourMode ? (inner ? "inner hour" : "outer hour") : "minute")
                + (slow ? " slow" : " fast") + (direction == 1 ? " clockwise" : " counterclockwise");
        long start = SystemClock.uptimeMillis();
        int oldMoves = moves;
        int granularity = slow ? 3 : 1;
        int h = 0, m = 0, angle = 0;
        for (int n = 0; n <= 26 * granularity; ++n) {
            angle = direction * (n * 30 / granularity - 30);
            if (n != 0 && slow) SystemClock.sleep(48);
            point(n == 0 ? MotionEvent.ACTION_DOWN : MotionEvent.ACTION_MOVE, angle, inner);
            if (n % granularity != 0) continue;
            // Real input is resampled at vsync. Keep the pointer down at the checkpoint
            // for a second sample, so the assertion isn't about a predicted position.
            if (n > 0) point(MotionEvent.ACTION_MOVE, angle, inner);
            int index = Math.floorMod(angle / 30, 12);
            int carry = Math.floorDiv(angle,360) - Math.floorDiv(direction * -30,360);
            h = !hourMode ? Math.floorMod(fixed + carry,24) : inner ? (index == 0 ? 0 : index + 12) : (index == 0 ? 12 : index);
            m = hourMode ? fixed : index * 5;
            expect(h, m);
        }
        point(MotionEvent.ACTION_UP, angle, inner);
        expect(h, m);
        // Minute input is handled by the enclosing AlarmTimePicker. The platform listener
        // above observes only the native hour rings on supported layouts.
        require((!hourMode || moves - oldMoves >= 26) && downs == ups, "Missing movement or release");
        Log.i(LOG, "PASS dial " + phase + ", moves=" + (moves - oldMoves)
                + ", durationMs=" + (SystemClock.uptimeMillis() - start));
    }

    private int id(String name) { return app.getResources().getIdentifier(name, "id", APP); }

    private long save(Uri table, String label, int expected) {
        require(runner.invokeMenuActionSync(editor, id("action_positive"), 0), "Classic check mark");
        runner.waitForIdleSync();
        SystemClock.sleep(900);
        try (var c = app.getContentResolver().query(table, new String[]{"_id","time_minutes","state_id"},
                "_id>0 AND name=?", new String[]{label}, null)) {
            require(c != null && c.moveToFirst() && c.getCount() == 1, "Saved QA alarm missing");
            require(c.getInt(1) == expected && c.getInt(2) == 0, "Incorrect saved time/state " + c.getInt(1));
            return c.getLong(0);
        }
    }

    private void saveAndEdit() throws Exception {
        var config = app.getSharedPreferences("database", 0);
        String work = app.getSharedPreferences("qa_alpha_3_update_work", 0).getString("path", "");
        require(config.getBoolean("custom_enabled", false) && work.equals(config.getString("custom_folder", ""))
                && work.startsWith(app.getFilesDir().getAbsolutePath() + "/alarmin-qa3-"), "Expected QA area");
        var options = (android.content.SharedPreferences)Class.forName(
                APP + ".database.DatabaseSnapshots", true, app.getClassLoader())
                .getMethod("notificationPreferences", Context.class).invoke(null, app);
        require(!options.getBoolean("alarm_auto_new",false) && !options.getBoolean("alarm_auto_edit",false)
                && countAlarms() == 0, "Requires empty QA list and automatic activation off");
        Uri table = Uri.parse("content://" + APP + ".DatabaseProvider/alarms");
        String label = "QA-dial-" + java.util.UUID.randomUUID();
        var monitor = runner.addMonitor(APP + ".alarms.AlarmInfoActivity", null, false);
        try {
            main(() -> {
                EditText name = editor.findViewById(id("alarm_name_edit"));
                name.setText(label);
                return null;
            });
            long original = save(table, label, 8 * 60 + 20);
            main(() -> {
                var page = home.getFragmentManager().findFragmentByTag("classic:ALARMS");
                ListView list = page.getView().findViewById(android.R.id.list);
                require(list != null && list.getCount() == 1 && list.getChildCount() == 1, "QA list missing");
                require(list.performItemClick(list.getChildAt(0), 0, list.getItemIdAtPosition(0)), "Classic edit");
                return null;
            });
            editor = runner.waitForMonitorWithTimeout(monitor, 9000);
            require(editor != null, "Reopen QA alarm");
            runner.waitForIdleSync();
            SystemClock.sleep(460);
            main(() -> {
                clock = editor.findViewById(id("alarm_time_picker"));
                require(clock.getHour() == 8 && clock.getMinute() == 20, "Reopened alarm time");
                clock.setIs24HourView(true);
                View toggle = part(clock, "toggle_mode");
                require(toggle != null && toggle.isShown() && toggle.performClick(), "Open manual entry");
                EditText h = (EditText) part(clock, "input_hour");
                EditText m = (EditText) part(clock, "input_minute");
                require(h.isShown() && m.isShown(), "Manual fields");
                h.setText("09");
                m.setText("41");
                require(clock.validateInput(), "Valid time");
                return null;
            });
            Shots.show("classic-manual");
            main(() -> {
                require(part(clock, "toggle_mode").performClick() && part(clock, "radial_picker").isShown()
                        && clock.getHour() == 9 && clock.getMinute() == 41, "Keep manual time on return");
                return null;
            });
            for (int direction : new int[]{0, 1}) {
                ((ProbeRunner)runner).setQaOrientation(direction);
                runner.runOnMainSync(() -> editor.setRequestedOrientation(direction));
                int layout = direction == 0 ? 2 : 1;
                long end = SystemClock.elapsedRealtime() + 7500L;
                while (editor.getResources().getConfiguration().orientation != layout
                        && SystemClock.elapsedRealtime() < end) SystemClock.sleep(120);
                runner.waitForIdleSync();
                SystemClock.sleep(850);
                require(editor.getResources().getConfiguration().orientation == layout, "Classic orientation");
                Activity current = monitor.getLastActivity();
                if (current != null) editor = current;
                main(() -> {
                    clock = editor.findViewById(id("alarm_time_picker"));
                    require(clock.isShown() && clock.getHour() == 9 && clock.getMinute() == 41,
                        "Manual time lost on rotation");
                    return null;
                });
                if (direction == 0) Shots.show("classic-dial-landscape");
            }
            require(save(table, label, 9 * 60 + 41) == original, "Wrong edited row");
        } finally {
            ((ProbeRunner)runner).setQaOrientation(-1);
            runner.removeMonitor(monitor);
            app.getContentResolver().delete(table, "_id>0 AND name=?", new String[]{label});
        }
    }

    private String exercise() throws Exception {
        phase = "24 h";
        format(true, 7);
        turns(true, false, 1, true, 37);
        turns(false, false, 1, false, 1); // UP on the hour must automatically select minutes.
        header(hours);
        turns(true, true, -1, false, 5);
        turns(false, false, -1, true, 23);

        format(true,23);
        header(minutes);
        phase = "59/00/01";
        touch(0,23,0,false);
        touch(-6,23,59,false);
        Shots.show("classic-dial-2359");
        phase = "minute outside circle";
        float cornerX = cx + radius * .78f, cornerY = cy - radius * .78f;
        send(MotionEvent.ACTION_DOWN,cornerX,cornerY);
        send(MotionEvent.ACTION_UP,cornerX,cornerY);
        runner.waitForIdleSync();
        expect(23,59);
        phase = "minute jitter";
        float near = radius * .28f;
        send(MotionEvent.ACTION_DOWN,cx - near * .075f,cy - near);
        expect(23,59);
        send(MotionEvent.ACTION_MOVE,cx - near * .012f,cy - near);
        send(MotionEvent.ACTION_UP,cx - near * .012f,cy - near);
        runner.waitForIdleSync();
        expect(23,59);
        Shots.report("PASS Classic minute corners and near-centre tap drift");
        phase = "midnight carry";
        point(MotionEvent.ACTION_DOWN, -6, false);
        expect(23,59);
        point(MotionEvent.ACTION_MOVE, 0, false);
        point(MotionEvent.ACTION_MOVE, 0, false);
        expect(0,0);
        point(MotionEvent.ACTION_UP, 0, false);
        expect(0,0);
        Shots.show("classic-dial-0000");
        point(MotionEvent.ACTION_DOWN, 6, false);
        expect(0,1);
        point(MotionEvent.ACTION_MOVE, 0, false);
        expect(0,0);
        point(MotionEvent.ACTION_MOVE, -6, false);
        expect(23,59);
        point(MotionEvent.ACTION_UP, -6, false);
        expect(23,59);
        Shots.report("PASS Classic minute tap, forward and reverse midnight, duplicate samples");

        phase = "12 h PM";
        format(false, 15);
        touch(0, 12, 37, true);
        touch(90, 12, 15, false);
        header(hours);
        touch(30, 13, 15, false);
        touch(180, 13, 30, true);

        phase = "final 24 h";
        format(true, 7);
        touch(210, 7, 37, false);
        point(MotionEvent.ACTION_DOWN, -6, false);
        for (int i=0; i<=20; i++) point(MotionEvent.ACTION_MOVE,i*6,false);
        point(MotionEvent.ACTION_UP,120,false);
        require(downs == ups && cancels == 0, "Unbalanced dial gestures");
        Shots.show("classic-dial");
        expect(8, 20);
        saveAndEdit();
        return "PASS dial 8+ turns, both directions/speeds, hours, minutes, 59/00/01, 12/24 h, "
                + "tap, hold, down/up=" + downs + ", move=" + moves + ", cancel=" + cancels + ", compact footer, save 08:20, reopen, type 09:41, return to dial, edit, cleanup";
    }

    private String fire() throws Exception {
        var config = app.getSharedPreferences("database", 0);
        String work = app.getSharedPreferences("qa_alpha_3_update_work", 0).getString("path", "");
        require(config.getBoolean("custom_enabled", false) && work.equals(config.getString("custom_folder", ""))
                && work.startsWith(app.getFilesDir().getAbsolutePath() + "/alarmin-qa3-")
                && countAlarms()==0, "Isolated empty QA area required");
        long due = (System.currentTimeMillis() + 80000L) / 60000L * 60000L;
        var local = java.util.Calendar.getInstance();
        local.setTimeInMillis(due);
        int target = local.get(java.util.Calendar.HOUR_OF_DAY)*60 + local.get(java.util.Calendar.MINUTE);
        format(true,(target/60+23)%24);
        header(minutes);
        point(MotionEvent.ACTION_DOWN,-6,false);
        for (int i=0;i<=target%60;++i) point(MotionEvent.ACTION_MOVE,6*i,false);
        point(MotionEvent.ACTION_UP,(target%60)*6,false);
        expect(target/60,target%60);
        com.omrade.alarmin.AlarmProbe.fromDial(app,due,target,label -> {
            runner.runOnMainSync(() -> {
                ((EditText) editor.findViewById(id("alarm_name_edit"))).setText(label);
                for (String part : new String[]{"sound","voice_flag","vibrate"})
                    ((android.widget.CheckBox)editor.findViewById(id("alarm_"+part+"_checkbox"))).setChecked(false);
            });
            require(runner.invokeMenuActionSync(editor,id("action_positive"),0),"Save and arm");
            runner.waitForIdleSync();
            SystemClock.sleep(800);
        });
        return "PASS real alarm selected across the hour, saved, fired and cleaned";
    }

    public static String run(Instrumentation runner, Context app, boolean fire) throws Exception {
        require(APP.equals(app.getPackageName()) && !app.createDeviceProtectedStorageContext()
                .getSharedPreferences("appearance", Context.MODE_PRIVATE).getBoolean("expressive", false),
                "Select Classic on the test device");
        var test = new DialProbe(runner, app);
        int before = test.countAlarms();
        test.ui = runner.getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES);
        try {
            test.open();
            return fire ? test.fire() : test.exercise();
        } finally {
            try {
                if (test.downTime != 0) test.send(MotionEvent.ACTION_CANCEL, test.lastX, test.lastY);
            } finally {
                runner.runOnMainSync(() -> {
                    if (test.editor != null) test.editor.finish();
                    if (test.home != null) test.home.finish();
                });
                runner.waitForIdleSync();
                require(test.countAlarms() == before, "Unexpected change to alarm count");
            }
        }
    }
}
