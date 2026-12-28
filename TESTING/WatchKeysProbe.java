package com.omrade.alarmin.qa;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.media.AudioManager;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityNodeInfo;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.FutureTask;

/** Run per shell on the actual home tab. Key events are injected, not physical button presses.
 * watchKeys5 → watchResume5, or watchBoot5 → reboot → watchAfter5. watchClean5 for interruptions. */
final class WatchKeysProbe {
    private static final String APP = "com.omrade.alarmin";
    private static final String KEY_MARKER = "qa_watch5_keys", HISTORY_MARKER = "qa_watch5_history";
    static final String HISTORY_FACE = "historyFace";
    static final int ROMAN = 2;
    private static final String EXPRESSIVE_FACE = "expressive_stopwatch_style";
    private static final String IDLE = "1:0:-1:-1";
    private static final String DIGITS = "stopwatch_digits", ENABLED = "stopwatch_volume_keys";
    private static final String SHOW = "Цифровое время под циферблатом";
    private static final String CONTROL = "Управление кнопками громкости";
    private static final String WATCH = "Секундомер", CLASSIC_STYLE = "Циферблат секундомера";
    private static final String[] KEYS = {"stopwatch_key_start", "stopwatch_key_lap", "stopwatch_key_pause",
            "stopwatch_key_resume", "stopwatch_key_reset"};
    private static final String[] COMMAND = {"Запуск секундомера", "Запись круга", "Пауза",
            "Продолжение после паузы", "Сброс секундомера"};
    private static final String[] CHOICE = {"Не назначено", "Volume Up", "Volume Down"};
    private static final int UP = KeyEvent.KEYCODE_VOLUME_UP, DOWN = KeyEvent.KEYCODE_VOLUME_DOWN;
    private static final int[] DEFAULTS = {1, 1, 2, 1, 2}, REVERSED = {2, 2, 1, 2, 1};
    final ProbeRunner runner;
    private final Context app;
    final SharedPreferences prefs, watch, marker;
    final String path, shell, styleKey;
    private final String[] labels;
    private final boolean modern, history;
    final ModeProbe menu;
    private final AudioManager audio;
    private final List<String> keys = new ArrayList<>();
    private Activity activity;
    private int normalChecks, dispatchChecks;
    private boolean mediaOnly;

    WatchKeysProbe(ProbeRunner runner, Context app, boolean history) throws Exception {
        this.runner = runner;
        this.app = app;
        var db = app.getSharedPreferences("database", 0);
        path = app.getSharedPreferences("qa_alpha_3_update_work", 0).getString("path", "");
        check(APP.equals(app.getPackageName()) && db.getBoolean("custom_enabled", false)
                && path.startsWith(app.getFilesDir() + "/alarmin-qa3-")
                && path.equals(db.getString("custom_folder", null)), "Isolated stopwatch session required");
        prefs = app.createDeviceProtectedStorageContext().getSharedPreferences("appearance", 0);
        watch = app.getSharedPreferences("alarmin_stopwatch", 0);
        this.history = history;
        marker = app.getSharedPreferences(history ? HISTORY_MARKER : KEY_MARKER, 0);
        if (history) {
            // The Classic key profile is nested inside the Expressive history test. Its
            // backup must be restored first, even if either probe was interrupted.
            check(app.getSharedPreferences(KEY_MARKER, 0).getAll().isEmpty(),
                    "Finish watchAfter5 or watchClean5 before entering history");
            keys.add("stopwatch_history_button");
        }
        modern = prefs.getBoolean("expressive", false);
        shell = modern ? "expressive" : "classic";
        styleKey = shell + "_stopwatch_style";
        labels = app.getResources().getStringArray(app.getResources().getIdentifier("chrono_styles", "array", APP));
        check(labels.length == 5, "Expected five faces");
        keys.addAll(Arrays.asList(KEYS));
        keys.addAll(Arrays.asList(DIGITS, ENABLED, styleKey, "settings_advanced", shell + "_order", shell + "_selected",
                modern ? "section_labels" : "classic_section_labels"));
        for (String id : new String[]{"alarms", "tasks", "events", "stopwatch", "timer", "world"})
            keys.add(shell + "_visible_" + id);
        audio = app.getSystemService(AudioManager.class);
        menu = new ModeProbe(runner, app);
    }

    private static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
    private void shot(String step) { Shots.show("alpha5-watch-" + shell + "-" + step); }
    int boot() { return Settings.Global.getInt(app.getContentResolver(), Settings.Global.BOOT_COUNT, -1); }
    String raw() { return watch.getString("state", IDLE); }

    private static void copy(SharedPreferences.Editor editor, String key, Object value) {
        if (value == null) editor.remove(key);
        else if (value instanceof Boolean b) editor.putBoolean(key, b);
        else if (value instanceof Integer n) editor.putInt(key, n);
        else editor.putString(key, (String) value);
    }

    private void outerHistory(int pid) {
        var outer = app.getSharedPreferences(HISTORY_MARKER, 0);
        check(!modern && !history && path.equals(outer.getString("path", null))
                && "expressive".equals(outer.getString("shell", null)) && outer.getBoolean("reboot", false)
                && pid > 0 && pid == outer.getInt("pid", -1) && outer.getInt(HISTORY_FACE, -1) == ROMAN,
                "Expected a prepared Expressive history session");
        check(prefs.contains(EXPRESSIVE_FACE) && prefs.getInt(EXPRESSIVE_FACE, -1) == ROMAN,
                "Expressive Roman face missing or changed by Classic");
    }

    private void verifyFaces() {
        if (!marker.contains("outerPid")) return;
        outerHistory(marker.getInt("outerPid", -1));
        check(prefs.contains(styleKey) && prefs.getInt(styleKey, -1) == 4, "Classic drum preference lost");
        Shots.report("PASS distinct stored faces, Classic drums and Expressive Roman");
    }

    void isolate(boolean reboot) {
        check(marker.getAll().isEmpty() && !watch.contains("qa_watch4_path") && IDLE.equals(raw()),
                "Expected an idle watch, no outstanding QA");
        var backup = marker.edit().putString("path", path).putString("shell", shell).putBoolean("reboot", reboot)
                .putInt("boot", boot()).putInt("pid", android.os.Process.myPid())
                .putString("state", watch.getString("state", null)).putString("run_id", watch.getString("run_id", null));
        var outer = app.getSharedPreferences(HISTORY_MARKER, 0);
        if (!history && !outer.getAll().isEmpty()) {
            check(reboot, "Only watchBoot5 may be nested inside watchHistoryBoot5");
            int pid = outer.getInt("pid", -1);
            outerHistory(pid);
            backup.putInt("outerPid", pid);
        }
        var old = prefs.getAll();
        for (String key : keys) copy(backup, key, old.get(key));
        check(backup.commit(), "Cannot back up stopwatch settings");
    }

    void prepare() {
        check(watch.edit().remove("run_id").commit(), "Isolate stopwatch run");
        var edit = prefs.edit();
        for (String key : keys) edit.remove(key);
        for (String id : new String[]{"alarms", "tasks", "events", "stopwatch", "timer", "world"})
            edit.putBoolean(shell + "_visible_" + id, "alarms".equals(id) || "stopwatch".equals(id));
        check(edit.putString(shell + "_selected", "stopwatch").putBoolean("settings_advanced", true)
                .commit(), "Prepare stopwatch tab");
    }

    void restore() {
        check(path.equals(marker.getString("path", null)) && shell.equals(marker.getString("shell", null)),
                "Wrong session or shell");
        var edit = prefs.edit();
        var old = marker.getAll();
        for (String key : keys) copy(edit, key, old.get(key));
        check(edit.commit() && watch.edit().putString("state", marker.getString("state", null))
                .putString("run_id", marker.getString("run_id", null)).commit()
                && marker.edit().clear().commit(), "Restore stopwatch settings");
    }

    void open() {
        activity = runner.startActivitySync(new Intent().setClassName(APP, APP
                + (modern ? ".expressive.ExpressiveMainActivity" : ".MainActivity"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
        runner.runOnMainSync(() -> {
            activity.getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            // Keep normal volume probes on the media stream, away from call and alarm levels.
            activity.setVolumeControlStream(AudioManager.STREAM_MUSIC);
        });
        runner.waitForIdleSync();
        menu.await(IDLE.equals(raw()) ? "Старт" : "Продолжить", true, true);
        SystemClock.sleep(350);
        check(activity.hasWindowFocus(), "Watch not focused");
    }

    void close() {
        if (activity == null || activity.isDestroyed()) return;
        runner.runOnMainSync(activity::finish);
        runner.waitForIdleSync();
        for (int i = 0; i < 50 && !activity.isDestroyed(); ++i) SystemClock.sleep(100);
        check(activity.isDestroyed(), "Watch window did not close");
        activity = null;
    }

    void overflow() {
        if (modern) menu.press("Дополнительно");
        else menu.openClassicOverflow("Alarmin");
    }

    void settings() {
        overflow();
        menu.press("Настройки");
        menu.press(WATCH);
        menu.await(SHOW, true, true);
    }

    void leave() {
        menu.back();
        menu.back();
        menu.await(IDLE.equals(raw()) ? "Старт" : "Продолжить", true, true);
        SystemClock.sleep(350);
    }

    private void toggle(String title, String key, boolean expected) {
        menu.press(title);
        check(prefs.getBoolean(key, true) == expected, "Preference " + key + " should be " + expected);
    }

    void styleMenu(int current) {
        check(prefs.getInt(styleKey, 0) == current, "Persisted face index");
        if (modern) menu.press("Стиль часов");
        else {
            check(ModeProbe.find(menu.nodes(), "Стиль часов") == null, "Duplicate Classic style action");
            overflow();
            menu.press(CLASSIC_STYLE);
        }
        menu.await(labels[current], false, false);
        var all = menu.nodes();
        for (int i = 0; i < labels.length; ++i) {
            var row = ModeProbe.find(all, labels[i]);
            check(row != null, "Missing style " + labels[i]);
            boolean checked = false;
            for (int depth = 0; row != null && depth < 4; ++depth, row = row.getParent())
                checked |= row.isChecked() || (modern && row.isSelected());
            check(checked == (i == current), "Incorrect style mark " + i + " expected " + current);
        }
    }

    private int displayed() throws Exception {
        FutureTask<Integer> result = new FutureTask<>(() -> {
            var face = ChronoProbe.findFace(activity.getWindow().getDecorView());
            if (face == null) return 0;
            check(face.isShown(), "Invisible face");
            var field = face.getClass().getDeclaredField("style");
            field.setAccessible(true);
            return field.getInt(face);
        });
        runner.runOnMainSync(result);
        return result.get();
    }

    private void face(int style, boolean digits) throws Exception {
        menu.await(IDLE.equals(raw()) ? "Старт" : "Продолжить", true, true);
        long total = Long.parseLong(raw().split(":")[1]);
        String reading = String.format(java.util.Locale.ROOT, "%02d:%02d.%03d", total / 60000, total / 1000 % 60, total % 1000);
        long end = SystemClock.elapsedRealtime() + 4500;
        do {
            var all = menu.nodes();
            boolean text = all.stream().anyMatch(n -> reading.contentEquals(String.valueOf(n.getText())));
            boolean accessible = digits || style == 0 || all.stream().anyMatch(n ->
                    ("Общее время " + reading).equals(String.valueOf(n.getContentDescription())));
            if (accessible && prefs.getInt(styleKey, 0) == style && displayed() == style
                    && text == (digits || style == 0)) return;
            SystemClock.sleep(170);
        } while (SystemClock.elapsedRealtime() < end);
        throw new AssertionError("Wrong rendered face or digital line " + style + "/" + digits);
    }

    void historyFace(boolean select) throws Exception {
        if (select) {
            styleMenu(0);
            menu.press(labels[ROMAN]);
        }
        face(ROMAN, true);
        styleMenu(ROMAN);
        menu.back();
        menu.await("Старт", true, true);
    }

    private void styles() throws Exception {
        face(0, true);
        for (int i = 0; i < 5; i++) {
            styleMenu(i);
            shot("mark-" + i);
            if (i == 4) menu.back();
            else {
                menu.press(labels[i+1]);
                face(i+1, true);
            }
        }
        shot("digits");
        settings();
        shot("settings");
        toggle(SHOW, DIGITS, false);
        leave();
        face(4, false);
        shot("hidden");
        for (int i = 0; i < 5; i++) {
            styleMenu(i == 0 ? 4 : i - 1);
            menu.press(labels[i]);
            face(i, false);
        }
        settings();
        toggle(SHOW, DIGITS, true);
        leave();
        face(4, true);
    }

    private static final int MUSIC = AudioManager.STREAM_MUSIC;
    private static final int[] STREAMS = {MUSIC, AudioManager.STREAM_RING, AudioManager.STREAM_NOTIFICATION,
            AudioManager.STREAM_ALARM};

    private int[] levels() {
        int[] values = new int[STREAMS.length];
        for (int i = 0; i < STREAMS.length; i++) values[i] = audio.getStreamVolume(STREAMS[i]);
        return values;
    }

    private void restoreLevels(int[] original) {
        for (int i = 0; i < STREAMS.length; i++) {
            if (audio.getStreamVolume(STREAMS[i]) != original[i])
                audio.setStreamVolume(STREAMS[i], original[i], 0);
        }
        check(Arrays.equals(levels(), original), "Volume restoration failed");
    }

    private void event(int code, long down, int action, int repeat) {
        runner.sendKeySync(new KeyEvent(down, SystemClock.uptimeMillis(), action, code, repeat, 0,
                -1, 0, repeat == 1 ? KeyEvent.FLAG_LONG_PRESS : 0, InputDevice.SOURCE_KEYBOARD));
    }

    private void key(int code, boolean hold) {
        check(activity.hasWindowFocus() && !activity.isFinishing(), "Only send keys to focused Alarmin");
        long start = SystemClock.uptimeMillis();
        event(code, start, KeyEvent.ACTION_DOWN, 0);
        try {
            if (hold) {
                SystemClock.sleep(650);
                for (int i = 1; i <= 5; i++) {
                    check(activity.hasWindowFocus(), "Lost key focus");
                    event(code, start, KeyEvent.ACTION_DOWN, i);
                    SystemClock.sleep(40);
                }
            }
        } finally { event(code, start, KeyEvent.ACTION_UP, 0); }
    }

    private int normalKey() { return audio.getStreamVolume(MUSIC) < audio.getStreamMaxVolume(MUSIC) ? UP : DOWN; }

    private void dispatchOnly(int code, String location, int[] before) throws Exception {
        // Skip the system volume handler on silent routes. Verify the app declines both events.
        var dispatch = Class.forName(APP + ".expressive.StopwatchKeys", true, app.getClassLoader())
                .getMethod("dispatch", Activity.class, KeyEvent.class);
        String idle = raw();
        FutureTask<Boolean> pass = new FutureTask<>(() -> {
            check(activity.hasWindowFocus() && !activity.isFinishing(), "Unfocused volume dispatch");
            long down = SystemClock.uptimeMillis();
            boolean handled = false;
            for (int action : new int[]{KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP}) {
                KeyEvent event = new KeyEvent(down, SystemClock.uptimeMillis(), action, code, 0,
                        0, -1, 0, 0, InputDevice.SOURCE_KEYBOARD);
                handled |= (boolean) dispatch.invoke(null, activity, event);
            }
            return !handled;
        });
        runner.runOnMainSync(pass);
        check(pass.get() && raw().equals(idle) && Arrays.equals(before, levels()), "Unexpected handling at " + location);
        dispatchChecks++;
        Shots.report("PASS stopwatch declined DOWN/UP at " + location + ", system volume not exercised");
    }

    private void normal(int code, String location) throws Exception {
        int[] before = levels();
        if (audio.isVolumeFixed() || audio.isMusicActive() || audio.getMode() != AudioManager.MODE_NORMAL
                || (!mediaOnly && audio.getRingerMode() != AudioManager.RINGER_MODE_NORMAL)
                || (code == DOWN && before[0] <= audio.getStreamMinVolume(MUSIC))
                || (code == UP && before[0] >= audio.getStreamMaxVolume(MUSIC))) {
            dispatchOnly(code, location, before);
            return;
        }
        String idle = raw();
        try {
            // The first press may only reveal SystemUI. Sample the routed stream until
            // it changes, then check the direction, other streams and the stopwatch.
            int[] after = before;
            for (int attempt = 0; attempt < 2 && Arrays.equals(before, after); attempt++) {
                key(code, false);
                for (int i = 0; i < 10 && Arrays.equals(before, after); i++) {
                    SystemClock.sleep(120);
                    after = levels();
                }
            }
            check(idle.equals(raw()), "Unassigned key affected stopwatch at " + location);
            check((code == UP ? after[0] > before[0] : after[0] < before[0]),
                    "Normal media volume " + location + " " + Arrays.toString(before) + " -> " + Arrays.toString(after));
            for (int i = 1; i < STREAMS.length; ++i) check(before[i] == after[i], "Unexpected volume stream");
            normalChecks++;
        } finally { restoreLevels(before); }
        Shots.report("PASS normal media volume at " + location + ", level restored");
        SystemClock.sleep(900);
    }

    long[] state(boolean running, int laps) {
        String[] parts = raw().split(":");
        check(parts.length == 4 + laps && "1".equals(parts[0]), "Expected " + laps + " laps, got " + raw());
        long[] v = new long[parts.length];
        for (int i = 1; i < parts.length; ++i) v[i] = Long.parseLong(parts[i]);
        check((v[2] >= 0) == running, "Wrong phase " + raw());
        long previous = 0;
        for (int i = 4; i < v.length; ++i) {
            check(v[i] > previous && v[i] <= v[1], "Invalid lap " + i);
            previous = v[i];
        }
        return v;
    }

    private void press(int code, boolean running, int laps) {
        key(code, false);
        SystemClock.sleep(75);
        state(running, laps);
    }

    void assigned(int code, boolean running, int laps) {
        int[] before = levels();
        try {
            press(code, running, laps);
            check(Arrays.equals(before, levels()), "Assigned key changed audio level");
        } finally { restoreLevels(before); }
    }

    private void sequence() {
        int[] volume = levels();
        try {
            press(DOWN, false, 0);
            check(IDLE.equals(raw()), "Down started empty stopwatch");
            press(UP, true, 0);
            var first = state(true, 0);
            press(UP, true, 1);
            press(UP, true, 2);
            key(UP, true);
            state(true, 3);
            for (int i = 0; i < 5; ++i) {
                SystemClock.sleep(30);
                key(UP, false);
            }
            var lap = state(true, 8);
            check(lap[2] - lap[1] == first[2], "Recording laps moved origin");
            press(DOWN, false, 8);
            long paused = state(false, 8)[1];
            shot("laps");
            press(UP, true, 8);
            check(state(true, 8)[1] == paused, "Pause duration added");
            press(DOWN, false, 8);
            check(state(false, 8)[1] > paused, "Resume did not run");
            press(DOWN, false, 0);
            check(IDLE.equals(raw()), "Reset left time");
            menu.await("Старт", true, true);
            press(UP, true, 0);
            menu.await("Пауза", true, true);
            menu.await("Круг", true, true);
            menu.press("Круг");
            state(true, 1);
            menu.press("Пауза");
            state(false, 1);
            runner.announceHost(runner.getUiAutomation(android.app.UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES));
            menu.await("Продолжить", true, true);
            menu.press("Сброс");
            check(IDLE.equals(raw()), "Reset by onscreen button");
            check(Arrays.equals(volume, levels()), "Assigned keys changed volume");
        } finally { restoreLevels(volume); }
    }

    private void mappings(int[] expected) {
        for (int i = 0; i < KEYS.length; i++)
            check(prefs.getInt(KEYS[i], DEFAULTS[i]) == expected[i], "Unexpected key " + COMMAND[i]);
    }

    private void assign(int command, int button, String conflict) {
        menu.press(COMMAND[command]);
        menu.press(CHOICE[button]);
        if (conflict != null) {
            menu.await("Кнопка уже назначена", false, false);
            if ("Отмена".equals(conflict)) shot("conflict");
            menu.press(conflict);
        }
    }

    private void remap() throws Exception {
        menu.press("Будильники");
        menu.await("Добавить будильник", false, true);
        if (!modern) {
            overflow();
            menu.await("Настройки", false, true);
            check(ModeProbe.find(menu.nodes(), CLASSIC_STYLE) == null, "Classic style action outside stopwatch");
            menu.back();
        }
        normal(normalKey(), "alarms");
        menu.press(WATCH);
        face(4, true);
        settings();
        toggle(CONTROL, ENABLED, false);
        leave();
        normal(normalKey(), "disabled");
        settings();
        toggle(CONTROL, ENABLED, true);
        mappings(DEFAULTS);
        assign(1, 2, "Отмена");
        mappings(DEFAULTS);
        assign(1, 2, "Заменить");
        mappings(new int[]{1, 2, 0, 1, 2});
        assign(2, 1, null);
        assign(3, 2, "Заменить");
        assign(4, 1, null);
        leave();
        settings();
        assign(0, 2, null);
        mappings(REVERSED);
        menu.await(COMMAND[4], false, true);
        shot("assignments");
        leave();

        // Remove one key from all phases. Even on this tab it must fall through to Android.
        int code = normalKey();
        int button = code == UP ? 1 : 2;
        settings();
        for (int i = 0; i < KEYS.length; ++i) {
            if (REVERSED[i] == button) {
                assign(i, 0, null);
                check(prefs.getInt(KEYS[i], -1) == 0, "Failed to unassign " + i);
            }
        }
        leave();
        normal(code, "unassigned");
        settings();
        toggle(SHOW, DIGITS, false);
        for (int i = 0; i < KEYS.length; ++i) if (REVERSED[i] == button) assign(i, button, null);
        mappings(REVERSED);
        leave();
        face(4, false);
    }

    /** The isolated window explicitly targets STREAM_MUSIC. Never switch silent/vibrate profiles. */
    private String mediaTest() throws Exception {
        prepare();
        open();
        check(activity.getVolumeControlStream() == MUSIC, "No media-only window");
        int mode = audio.getRingerMode();
        int[] start = levels();
        mediaOnly = true;
        try {
            styleMenu(0);
            menu.press(labels[4]);
            face(4, true);
            menu.await("Старт", true, true);
            SystemClock.sleep(850);
            shot("digits");
            menu.press("Будильники");
            menu.await("Добавить будильник", false, true);
            normal(normalKey(), "alarms");
            menu.press(WATCH);
            face(4, true);
            settings();
            toggle(CONTROL, ENABLED, false);
            leave();
            normal(normalKey(), "disabled");
            int code = normalKey();
            int key = code == UP ? 1 : 2;
            var edit = prefs.edit().putBoolean(ENABLED, true);
            for (int i = 0; i < KEYS.length; ++i) if (DEFAULTS[i] == key) edit.putInt(KEYS[i], 0);
            check(edit.commit(), "Unassign media key");
            normal(code, "unassigned");
            check(Arrays.equals(start, levels()) && mode == audio.getRingerMode(), "Profile or volume changed");
            return "PASS " + shell + " media stream adjustments=" + normalChecks + "/3, handler only="
                    + dispatchChecks + "/3, all levels and ringer profile unchanged";
        } finally { restoreLevels(start); }
    }

    private void savePause() {
        int[] before = levels();
        try {
            press(DOWN, true, 0);
            press(DOWN, true, 1);
            press(UP, false, 1);
            press(DOWN, true, 1);
            press(DOWN, true, 2);
            press(UP, false, 2);
            menu.await("Продолжить", false, true);
            check(Arrays.equals(before, levels()), "Reassigned control changed volume");
        } finally { restoreLevels(before); }
        check(marker.edit().putString("paused", raw()).commit(), "Cannot mark test pause");
    }

    private String exercise(boolean bootTest) throws Exception {
        prepare();
        if (bootTest) {
            var seed = prefs.edit().putBoolean(DIGITS, false).putBoolean(ENABLED, true);
            for (int i = 0; i < KEYS.length; i++) seed.putInt(KEYS[i], REVERSED[i]);
            check(seed.commit(), "Boot settings profile");
        }
        open();
        if (bootTest) {
            styleMenu(0);
            menu.press(labels[4]);
            face(4, false);
        } else {
            styles();
            sequence();
            remap();
        }
        savePause();
        verifyFaces();
        close();
        return "PASS " + shell + (bootTest ? " saved face and custom key profile, reboot then watchAfter5"
                : " five faces with marks, digits, keys, hold and rapid taps, conflict, remap. Normal volume checks "
                + normalChecks + "/3, handler only " + dispatchChecks + "/3. Run watchResume5");
    }

    private String resume(boolean reboot) throws Exception {
        check(marker.getBoolean("reboot", false) == reboot
                && (reboot || marker.getInt("pid", -1) != android.os.Process.myPid()),
                "Expected a new instrumentation process");
        int previous = marker.getInt("boot", -1);
        check(previous >= 0 && (reboot ? boot() > previous : boot() == previous), "Wrong reboot condition");
        verifyFaces();
        check(raw().equals(marker.getString("paused", null)), "Lost paused reading or laps");
        check(prefs.getBoolean(ENABLED, true) && !prefs.getBoolean(DIGITS, true), "Lost display or key settings");
        mappings(REVERSED);
        open();
        face(4, false);
        styleMenu(4);
        shot(reboot ? "boot" : "restored");
        menu.back();
        check(raw().equals(marker.getString("paused", null)), "Opening the tab changed the watch");
        int[] before = levels();
        try {
            press(DOWN, true, 2);
            press(UP, false, 2);
            press(UP, false, 0);
            check(IDLE.equals(raw()) && Arrays.equals(before, levels()), "Reset or audio after restart");
        } finally { restoreLevels(before); }
        verifyFaces();
        return "PASS " + shell + " saved face, selected mark, hidden digits, key profile and two laps after "
                + (reboot ? "reboot" : "process restart");
    }

    static String run(ProbeRunner runner, Context app, String test) throws Exception {
        var probe = new WatchKeysProbe(runner, app, false);
        boolean begin = test.equals("watchKeys5") || test.equals("watchBoot5") || test.equals("volume5");
        if (begin) probe.isolate(test.equals("watchBoot5"));
        else check(probe.path.equals(probe.marker.getString("path", null))
                && probe.shell.equals(probe.marker.getString("shell", null)), "Missing QA run for this shell");
        boolean keep = false;
        runner.setQaOrientation(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);
        try {
            if (test.equals("volume5")) return probe.mediaTest();
            if (test.equals("watchClean5")) return "PASS restored stopwatch preferences";
            if (!begin) return probe.resume(test.equals("watchAfter5"));
            String message = probe.exercise(test.equals("watchBoot5"));
            keep = true;
            return message;
        } finally {
            try { probe.close(); }
            finally {
                runner.setQaOrientation(-1);
                if (!keep) probe.restore();
            }
        }
    }
}
