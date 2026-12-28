package com.omrade.alarmin.settings;

import com.omrade.alarmin.clock.ClockTool;
import com.omrade.alarmin.clock.Stopwatch.Command;
import com.omrade.alarmin.clock.StopwatchOptions;
import android.Manifest;
import android.app.AlertDialog;
import android.app.NotificationManager;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.omrade.alarmin.AlarmDefaults;
import com.omrade.alarmin.AlarmVibrationPattern;
import com.omrade.alarmin.PlatformAlarm;
import com.omrade.alarmin.CustomActivity;
import com.omrade.alarmin.R;
import com.omrade.alarmin.UiSettings;
import com.omrade.alarmin.expressive.SettingsStorageKt;
import com.omrade.alarmin.expressive.SettingsSearchActivity;
import com.omrade.alarmin.expressive.TimePickerOption;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import java.util.function.IntConsumer;

/** Native Classic controls. Only accepted edits reach the shared storage API. */
public class SettingsActivity extends CustomActivity {
    private static final int PICK_TONE = 361, NOTIFICATIONS = 403, SEARCH = 404;
    private boolean requestedNotifications;
    static final ExecutorService EFFECTS = Executors.newSingleThreadExecutor();
    private LinearLayout rows;
    private ScrollView scroll;
    private int createdTheme;
    private boolean divider;
    Bundle values;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        createdTheme = SettingsValues.getValues(this).themeId;
        setContentView(R.layout.settings);
        displayHomeAsUp(0);
        rows = findViewById(R.id.classic_settings_rows);
        scroll = findViewById(R.id.classic_settings_scroll);
        rows.setSaveFromParentEnabled(false);
    }

    @Override protected void onResume() {
        super.onResume();
        if (createdTheme != SettingsValues.getValues(this).themeId) {
            recreate();
            return;
        }
        refresh();
    }

    @Override public boolean onCreateOptionsMenu(Menu menu) {
        if (pageId() != 0) return super.onCreateOptionsMenu(menu);
        if (UiSettings.advanced(this)) {
            var search = menu.add(Menu.NONE, R.id.classic_settings_search, Menu.NONE, R.string.search_settings_title);
            search.setIcon(R.drawable.ex_symbol_search);
            search.setIconTintList(android.content.res.ColorStateList.valueOf(android.graphics.Color.WHITE));
            search.setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS);
        }
        int action = UiSettings.advanced(this) ? R.string.settings_simple_mode : R.string.settings_advanced_mode;
        menu.add(Menu.NONE, R.id.classic_mode, Menu.NONE, action)
                .setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER);
        return true;
    }

    @Override public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == R.id.classic_settings_search && UiSettings.advanced(this)) {
            startActivityForResult(SettingsSearchActivity.intent(this), SEARCH);
            return true;
        }
        if (item.getItemId() != R.id.classic_mode) return super.onOptionsItemSelected(item);
        UiSettings.setAdvanced(this, !UiSettings.advanced(this));
        scroll.scrollTo(0, 0);
        refresh();
        invalidateOptionsMenu();
        return true;
    }

    /** Re-read on return from a picker, template, language screen or database switch. */
    final void refresh() {
        boolean advanced = UiSettings.advanced(this);
        int page = advanced ? pageId() : 0;
        setTitle(page == 0 ? R.string.settings : page);
        rows.removeAllViews();
        divider = false;
        try {
            values = SettingsStorageKt.readSettings(this);
        } catch (RuntimeException unavailable) {
            link(View.NO_ID, R.string.cs_retry, getString(R.string.cs_load_failed), this::refresh);
            return;
        }
        if (page != 0) {
            renderPage(page);
        } else if (advanced) {
            ExtraSettings.index(this);
        } else {
            heading(R.string.cs_appearance);
            shellAndTheme();
            heading(R.string.nav_category);
            navigation();
            heading(R.string.alarms);
            pickerOption(TimePickerOption.Method);
            alarmDefaults();
            heading(R.string.cs_notifications);
            upcoming();
            heading(R.string.cs_events);
            visibility();
            heading(R.string.a4_stopwatch);
            stopwatch(false);
        }
    }

    int pageId() { return 0; }
    void renderPage(int page) {}

    final void heading(int title) {
        TextView header = (TextView) getLayoutInflater().inflate(R.layout.classic_setting_heading, rows, false);
        header.setText(title);
        androidx.core.view.ViewCompat.setAccessibilityHeading(header, true);
        rows.addView(header);
        divider = false;
    }

    private View row(CharSequence summary) {
        if (divider) getLayoutInflater().inflate(R.layout.classic_setting_separator, rows, true);
        divider = true;
        View item = getLayoutInflater().inflate(R.layout.classic_setting_row, rows, false);
        if (summary != null && summary.length() > 0) {
            TextView detail = item.findViewById(R.id.classic_summary);
            detail.setText(summary);
            detail.setVisibility(View.VISIBLE);
        }
        rows.addView(item);
        return item;
    }

    final void link(int id, int label, CharSequence summary, Runnable click) {
        View item = row(summary);
        TextView text = item.findViewById(R.id.classic_title);
        text.setText(label);
        item.setId(id);
        item.setFocusable(true);
        item.setOnClickListener(v -> click.run());
    }

    final void toggle(int id, int label, CharSequence summary, boolean initial, Consumer<Boolean> change) {
        View item = row(summary);
        item.findViewById(R.id.classic_title).setVisibility(View.GONE);
        CheckBox check = item.findViewById(R.id.classic_check);
        check.setId(id);
        check.setVisibility(View.VISIBLE);
        check.setText(label);
        check.setChecked(initial);
        check.setOnClickListener(v -> change.accept(check.isChecked()));
        item.setOnClickListener(v -> check.performClick());
        item.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    final void flag(int id, int label, String key, int summary) {
        toggle(id, label, summary == 0 ? null : getString(summary), enabled(key),
                checked -> set(key, checked ? 1 : 0));
    }

    final boolean enabled(String key) { return values.getInt(key) != 0; }

    final void set(String key, Object value) {
        try {
            Bundle previous = values;
            values = SettingsStorageKt.storeSetting(this, previous, key, value);
            if ((key.equals("tasksVisible") || key.equals("eventsVisible")) && !value.equals(values.getInt(key)))
                Toast.makeText(this, R.string.nav_order_last, Toast.LENGTH_SHORT).show();
            if (previous != values) {
                Context app = getApplicationContext();
                EFFECTS.execute(() -> {
                    try {
                        SettingsStorageKt.applySetting(app, key);
                    } catch (RuntimeException unavailable) {
                        runOnUiThread(() -> Toast.makeText(app, R.string.cs_apply_failed, Toast.LENGTH_LONG).show());
                    }
                });
            }
        } catch (Exception failed) {
            // Kotlin file validation may also fail with an IOException.
            error();
        }
        if (createdTheme != SettingsValues.getValues(this).themeId) {
            com.omrade.alarmin.clock.ClockWidgetProvider.refresh(this);
            recreate();
        }
        else refresh();
    }

    final void choose(int title, CharSequence[] labels, int selected, IntConsumer commit) {
        new AlertDialog.Builder(this).setTitle(title).setSingleChoiceItems(labels, selected, (dialog, index) -> {
            dialog.dismiss();
            commit.accept(index);
        }).setNegativeButton(android.R.string.cancel, null).show();
    }

    final void shellAndTheme() {
        link(R.id.choose_shell, R.string.cs_interface, "Classic", () -> UiSettings.choose(this));
        String[] themes = getResources().getStringArray(R.array.cs_themes);
        int selected = values.getInt("theme_id") == 1 ? 1 : 0;
        link(R.id.settings_theme_checkbox, R.string.cs_theme, themes[selected],
                () -> choose(R.string.cs_theme, themes, selected, index -> set("theme_id", index)));
    }

    final boolean hasVibrator() {
        return AlarmVibrationPattern.hasVibrator(this);
    }

    final void navigation() {
        link(R.id.navigation_order, R.string.nav_order_title, null, () ->
                startActivity(new Intent(this, com.omrade.alarmin.expressive.NavigationOrderActivity.class)));
        navigationLabels();
    }

    final void navigationLabels() {
        String[] labels = getResources().getStringArray(R.array.a4_label_modes);
        int current = UiSettings.sectionLabels(this) ? 0 : 1;
        link(R.id.a4_section_labels, R.string.a4_section_labels, labels[current], () ->
                choose(R.string.a4_section_labels, labels, current, index -> {
                    UiSettings.setSectionLabels(this, index == 0);
                    refresh();
                }));
    }

    final void visibility() {
        flag(R.id.classic_tasks_visible, R.string.cs_tasks_visible, "tasksVisible", 0);
        flag(R.id.classic_events_visible, R.string.cs_events_visible, "eventsVisible", 0);
        boolean advanced = UiSettings.advanced(this);
        for (ClockTool tool : ClockTool.values()) {
            boolean customizable = advanced && tool != ClockTool.WORLD;
            boolean visible = tool.visible(this);
            toggle(tool.id, tool.title, null, visible, on -> {
                tool.setVisible(this, on);
                if (tool.visible(this) != on) Toast.makeText(this, R.string.nav_order_last, Toast.LENGTH_SHORT).show();
                if (customizable || tool.visible(this) != on) refresh();
            });
            if (customizable && visible) styleChoice(tool);
        }
    }

    private void styleChoice(ClockTool tool) {
        boolean timer = tool == ClockTool.TIMER;
        int label = timer ? R.string.chrono_timer_style : R.string.chrono_stopwatch_style;
        String[] styles = getResources().getStringArray(R.array.chrono_styles);
        link(timer ? R.id.chrono_timer_style : R.id.chrono_stopwatch_style, label, styles[tool.style(this)],
                () -> tool.chooseStyle(this, label, this::refresh));
    }

    final void stopwatch(boolean advanced) {
        var options = new StopwatchOptions(this);
        if (advanced) {
            heading(R.string.stopwatch_display);
            styleChoice(ClockTool.STOPWATCH);
        }
        toggle(R.id.stopwatch_digits, R.string.stopwatch_digits, getString(R.string.stopwatch_digits_detail),
                options.digits(), options::setDigits);
        heading(R.string.watch_history_open);
        toggle(R.id.watch_history_button, R.string.watch_history_button, null, options.historyButton(),
                options::setHistoryButton);
        heading(R.string.watch_controls);
        toggle(R.id.stopwatch_volume, R.string.stopwatch_volume, null, options.enabled(), on -> {
            options.setEnabled(on);
            if (advanced) refresh();
        });
        if (!advanced || !options.enabled()) return;
        String[] buttons = getResources().getStringArray(R.array.stopwatch_buttons);
        for (Command command : Command.values()) {
            int id = switch (command) {
                case START -> R.id.stopwatch_key_start;
                case LAP -> R.id.stopwatch_key_lap;
                case PAUSE -> R.id.stopwatch_key_pause;
                case RESUME -> R.id.stopwatch_key_resume;
                case RESET -> R.id.stopwatch_key_reset;
            };
            int title = StopwatchOptions.title(command);
            int current = options.button(command);
            link(id, title, buttons[current], () -> choose(title, buttons, current, button -> {
                Command conflict = options.conflict(command, button);
                if (conflict == null) {
                    options.assign(command, button, null);
                    refresh();
                    return;
                }
                new AlertDialog.Builder(this).setTitle(R.string.stopwatch_conflict)
                        .setMessage(getString(R.string.stopwatch_conflict_detail, buttons[button],
                                getString(StopwatchOptions.title(conflict)), getString(title)))
                        .setPositiveButton(R.string.stopwatch_replace, (d, i) -> {
                            options.assign(command, button, conflict);
                            refresh();
                        })
                        .setNegativeButton(android.R.string.cancel, null).show();
            }));
        }
    }

    final void upcoming() {
        boolean allowed = getSystemService(NotificationManager.class).areNotificationsEnabled();
        toggle(R.id.classic_upcoming, R.string.cs_upcoming,
                allowed ? null : getString(R.string.event_reminder_blocked), enabled("alarm_time_message"), on -> {
                    set("alarm_time_message", on ? 1 : 0);
                    if (on && !allowed && enabled("alarm_time_message")) notificationAccess();
                });
        toggle(R.id.classic_alarm_wear, R.string.alarm_wear,
                getString(R.string.alarm_wear_summary), enabled(PlatformAlarm.WEAR), on -> {
                    set(PlatformAlarm.WEAR, on ? 1 : 0);
                    if (on && !allowed && enabled(PlatformAlarm.WEAR)) notificationAccess();
                });
    }

    final Uri appUri() { return Uri.fromParts("package", getPackageName(), null); }
    final boolean granted(String permission) { return checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED; }
    final String access(boolean granted) { return getString(granted ? R.string.cs_allowed : R.string.cs_access_required); }

    final void system(Intent intent) {
        try {
            startActivity(intent);
        } catch (RuntimeException missing) {
            try {
                startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, appUri()));
            } catch (RuntimeException unavailable) {
                Toast.makeText(this, R.string.about_no_handler, Toast.LENGTH_LONG).show();
            }
        }
    }

    final void notificationAccess() {
        if (Build.VERSION.SDK_INT >= 33 && !granted(Manifest.permission.POST_NOTIFICATIONS)
                && (!requestedNotifications || shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS))) {
            requestedNotifications = true;
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, NOTIFICATIONS);
        } else {
            system(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName()));
        }
    }

    @Override public void onRequestPermissionsResult(int code, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(code, permissions, results);
        if (code != NOTIFICATIONS || results.length == 0) return;
        if (results[0] == PackageManager.PERMISSION_GRANTED) {
            Context app = getApplicationContext();
            EFFECTS.execute(() -> PlatformAlarm.refreshUpcoming(app));
        }
        refresh();
    }

    final void pickerOption(TimePickerOption option) {
        String[] choices = getResources().getStringArray(option.getChoices());
        int selected = option.read(this);
        link(option.getId(), option.getTitle(), choices[selected],
                () -> choose(option.getTitle(), choices, selected, index -> {
                    option.save(this, index);
                    refresh();
                }));
    }

    final void alarmDefaults() {
        AlarmDefaults current;
        try {
            current = AlarmDefaults.read(this);
            if (current == null) throw new IllegalStateException("Missing alarm defaults");
        } catch (RuntimeException unavailable) {
            link(View.NO_ID, R.string.cs_retry, getString(R.string.cs_load_failed), this::refresh);
            return;
        }
        link(R.id.classic_tone, R.string.cs_tone, current.soundLabel, () -> {
            try {
                if (AlarmDefaults.hasPicker(this)) {
                    startActivityForResult(AlarmDefaults.ringtoneIntent(this), PICK_TONE);
                    return;
                }
            } catch (RuntimeException unavailable) {
                // A custom picker may disappear between resolution and launch.
            }
            String[] options = {getString(R.string.by_default), getString(R.string.default_alarm_silent)};
            new AlertDialog.Builder(this).setTitle(R.string.cs_tone)
                    .setItems(options, (d, i) -> saveDefault(() -> AlarmDefaults.setSound(this, i == 0)))
                    .setNegativeButton(android.R.string.cancel, null).show();
        });
        if (hasVibrator()) {
            toggle(R.id.classic_vibration, R.string.vibration, null, current.vibration,
                    on -> saveDefault(() -> AlarmDefaults.setVibration(this, on)));
        }
        link(R.id.classic_snooze, R.string.cs_snooze, snoozeLabel(current.snooze), () -> {
            int[] minutes = AlarmDefaults.snoozeChoices();
            String[] labels = new String[minutes.length];
            int selected = -1;
            for (int i = 0; i < minutes.length; i++) {
                labels[i] = snoozeLabel(minutes[i]);
                if (minutes[i] == current.snooze) selected = i;
            }
            choose(R.string.cs_snooze, labels, selected,
                    index -> saveDefault(() -> AlarmDefaults.setSnooze(this, minutes[index])));
        });
    }

    private String snoozeLabel(int minutes) {
        return minutes == 0 ? getString(R.string.cs_snooze_off) : getString(R.string.cs_minutes, minutes);
    }

    private void saveDefault(java.util.function.BooleanSupplier change) {
        try {
            if (!change.getAsBoolean()) error();
        } catch (RuntimeException unavailable) {
            error();
        }
        refresh();
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == SEARCH && resultCode == RESULT_OK && UiSettings.advanced(this)) {
            int section = SettingsSearchActivity.selection(data);
            if (section != 0) ExtraSettings.open(this, section);
        } else if (requestCode == PICK_TONE && resultCode == RESULT_OK) {
            if (data == null) error();
            else saveDefault(() -> AlarmDefaults.saveTone(this, data));
        }
    }

    final void error() {
        Toast.makeText(this, R.string.cs_save_failed, Toast.LENGTH_LONG).show();
    }
}
