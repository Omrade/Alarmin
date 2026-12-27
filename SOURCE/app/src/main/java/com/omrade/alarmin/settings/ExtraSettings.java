package com.omrade.alarmin.settings;

import android.Manifest;
import android.app.AlertDialog;
import android.app.NotificationManager;
import android.app.TimePickerDialog;
import android.content.Context;
import android.content.Intent;
import android.hardware.Sensor;
import android.hardware.SensorManager;
import android.os.Build;
import android.provider.Settings;
import android.widget.Toast;

import com.gmail.sikambr.alib.CustomDialogFragment;
import com.gmail.sikambr.alib.FolderDialogFragment;
import com.omrade.alarmin.CustomInfo.ActionKind;
import com.omrade.alarmin.Misc;
import com.omrade.alarmin.PlatformAlarm;
import com.omrade.alarmin.R;
import com.omrade.alarmin.UserLog;
import com.omrade.alarmin.alarms.AlarmInfoActivity;
import com.omrade.alarmin.birthdays.BirthdayReceiver;
import com.omrade.alarmin.birthdays.EventReminders;
import com.omrade.alarmin.birthdays.ReminderNotifications;
import com.omrade.alarmin.database.DatabaseActivity;
import com.omrade.alarmin.events.EventCalendar;
import com.omrade.alarmin.language.LanguageActivity;
import com.omrade.alarmin.language.LanguageUtils;
import com.omrade.alarmin.tables.Tables;
import com.omrade.alarmin.tasks.TaskInfoActivity;

import java.util.List;
import java.util.Locale;

import static com.omrade.alarmin.tables.SettingsTable.Columns.*;

/** Each advanced section has its own back-stack entry. The root owns the mode switch. */
public final class ExtraSettings extends SettingsActivity {
    private static final String PAGE = "settings_page";
    private static final int CONTACTS = 401, CALENDARS = 402;
    private static final int[][] PAGES = {
            {R.id.classic_appearance, R.string.cs_appearance, R.string.cs_appearance_detail},
            {R.id.classic_alarms, R.string.alarms, R.string.cs_alarms_detail},
            {R.id.classic_stop, R.string.cs_stop, R.string.cs_stop_detail},
            {R.id.classic_notifications, R.string.cs_notifications, R.string.cs_notifications_detail},
            {R.id.classic_events, R.string.cs_events, R.string.cs_events_detail},
            {R.id.classic_widgets, R.string.cs_widgets, R.string.cs_widgets_detail},
            {R.id.classic_data, R.string.cs_data, R.string.cs_data_detail}
    };

    static void index(SettingsActivity root) {
        for (int[] page : PAGES) {
            root.link(page[0], page[1], root.getString(page[2]), () ->
                    root.startActivity(new Intent(root, ExtraSettings.class).putExtra(PAGE, page[0])));
        }
    }

    @Override int pageId() {
        int id = getIntent().getIntExtra(PAGE, 0);
        for (int[] page : PAGES) if (page[0] == id) return page[1];
        return 0;
    }

    @Override void renderPage(int page) {
        if (page == R.string.cs_appearance) appearance();
        else if (page == R.string.alarms) alarms();
        else if (page == R.string.cs_stop) stopControls();
        else if (page == R.string.cs_notifications) notifications();
        else if (page == R.string.cs_events) events();
        else if (page == R.string.cs_widgets) widgets();
        else if (page == R.string.cs_data) data();
    }

    private void appearance() {
        shellAndTheme();
        String[] density = getResources().getStringArray(R.array.cs_densities);
        int level = values.getInt("interface_density");
        link(R.id.classic_density, R.string.cs_density, density[level], () ->
                choose(R.string.cs_density, density, level, index -> set("interface_density", index)));
        Locale locale = LanguageUtils.getCurrentLocale();
        link(R.id.classic_language, R.string.language,
                locale == null ? getString(R.string.by_default) : locale.getDisplayName(locale),
                () -> startActivity(new Intent(this, LanguageActivity.class)));
        heading(R.string.cs_navigation);
        flag(R.id.classic_nearest, R.string.cs_nearest, "nearestVisible", 0);
        flag(R.id.settings_show_tabs_panel_checkbox, R.string.show_tabs_panel, SHOW_TABS_PANEL, 0);
        flag(R.id.settings_show_tabs_menu_checkbox, R.string.show_tabs_menu, SHOW_TABS_MENU,
                enabled(SHOW_TABS_PANEL) ? 0 : R.string.cs_swipe_tabs);
        flag(R.id.settings_ignore_screen_rotation_checkbox, R.string.ignore_screen_rotation, IGNORE_SCREEN_ROTATION, 0);
    }

    private void alarms() {
        heading(R.string.cs_new_alarms);
        alarmDefaults();
        link(R.id.classic_alarm_template, R.string.cs_alarm_template, getString(R.string.cs_template_detail),
                () -> AlarmInfoActivity.show(this, ActionKind.TEMPLATE, Tables.Alarms.Constraints.VALUE_TEMPLATE_ID));
        heading(R.string.cs_save_group);
        flag(R.id.classic_auto_new, R.string.cs_auto_new, "alarm_auto_new", R.string.cs_auto_new_detail);
        flag(R.id.classic_auto_edit, R.string.cs_auto_edit, "alarm_auto_edit", R.string.cs_auto_edit_detail);
        heading(R.string.cs_ring);
        toggle(R.id.settings_ignore_silent_mode_checkbox, R.string.ignore_silent_mode, getString(R.string.cs_profiles),
                !enabled(USE_DEVICE_SOUND_PROFILES), on -> set(USE_DEVICE_SOUND_PROFILES, on ? 0 : 1));
        flag(R.id.classic_wake, R.string.cs_wake, "alarm_wake_screen", R.string.cs_wake_detail);
        if (Build.VERSION.SDK_INT >= 31 && (Build.VERSION.SDK_INT <= 32 || !PlatformAlarm.exactAllowed(this))) {
            link(R.id.classic_exact, R.string.cs_exact, access(PlatformAlarm.exactAllowed(this)),
                    () -> system(new Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, appUri())));
        }
        if (Build.VERSION.SDK_INT >= 34) {
            link(R.id.classic_fullscreen, R.string.cs_fullscreen,
                    access(getSystemService(NotificationManager.class).canUseFullScreenIntent()),
                    () -> system(new Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, appUri())));
        }
    }

    private void stopControls() {
        flag(R.id.settings_alarm_long_click_to_stop_checkbox, R.string.cs_hold,
                ALARM_LONG_CLICK_TO_STOP, R.string.cs_hold_detail);
        flag(R.id.classic_swipe_stop, R.string.ex_alarm_swipe, "alarm_swipe_to_stop", R.string.ex_alarm_swipe_summary);
        SensorManager sensors = getSystemService(SensorManager.class);
        if (sensors != null && sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) != null) {
            heading(R.string.cs_gestures);
            flag(R.id.settings_alarm_shake_to_stop_checkbox, R.string.settings_alarm_shake_to_stop_label,
                    ALARM_SHAKE_TO_STOP, R.string.cs_gesture_detail);
            flag(R.id.settings_alarm_flip_to_stop_checkbox, R.string.settings_alarm_flip_to_stop_label,
                    ALARM_FLIP_TO_STOP, R.string.cs_gesture_detail);
        }
    }

    private void notifications() {
        upcoming();
        if (enabled("alarm_time_message")) {
            SettingDialogs.interval(this, true);
            SettingDialogs.interval(this, false);
            flag(R.id.classic_skip_upcoming, R.string.cs_skip, "alarm_skip_upcoming", R.string.cs_skip_detail);
        }
        flag(R.id.classic_countdown, R.string.ex_alarm_countdown, "alarm_card_countdown",
                R.string.ex_alarm_countdown_summary);
        heading(R.string.cs_android);
        boolean granted = getSystemService(NotificationManager.class).areNotificationsEnabled();
        link(R.id.classic_channels, R.string.cs_channels, access(granted), this::notificationAccess);
    }

    private void events() {
        visibility();
        link(R.id.classic_task_template, R.string.cs_task_template, getString(R.string.cs_task_template_detail),
                () -> TaskInfoActivity.show(this, ActionKind.TEMPLATE, Tables.Tasks.Constraints.VALUE_TEMPLATE_ID));
        heading(R.string.cs_reminders);
        flag(R.id.settings_birthdays_notify_enabled_checkbox, R.string.cs_remind, BIRTHDAYS_NOTIFY_ENABLED,
                R.string.cs_remind_detail);
        if (enabled(BIRTHDAYS_NOTIFY_ENABLED)) {
            int time = Math.max(0, Math.min(1439, values.getInt(BIRTHDAYS_NOTIFY_TIME_MINUTES)));
            link(R.id.settings_birthdays_notify_time_layout, R.string.cs_time,
                    Misc.getMinutesText(this, time, Misc.MINUTES_TEXT_MASK_ALL), () ->
                        new TimePickerDialog(this, (picker, h, m) -> set(BIRTHDAYS_NOTIFY_TIME_MINUTES, h * 60 + m),
                                time / 60, time % 60, Misc.is24Hour(this)).show());
            flag(R.id.settings_birthdays_notify_sound_checkbox, R.string.sound, BIRTHDAYS_NOTIFY_SOUND, 0);
            if (hasVibrator()) flag(R.id.settings_birthdays_notify_vibrate_checkbox, R.string.vibration,
                    BIRTHDAYS_NOTIFY_VIBRATE, 0);
            int days = values.getInt(BIRTHDAYS_NOTIFY_BEFORE_DAYS);
            String[] options = getResources().getStringArray(R.array.cs_lead_days);
            link(R.id.settings_birthdays_notify_before_days_label, R.string.cs_lead_days,
                    days < options.length && days >= 0 ? options[days] : getString(R.string.cs_days, days),
                    () -> choose(R.string.cs_lead_days, options, days, selected -> set(BIRTHDAYS_NOTIFY_BEFORE_DAYS, selected)));
            if (days > 0) flag(R.id.settings_birthdays_notify_before_days_everyday_checkbox,
                    R.string.cs_everyday, BIRTHDAYS_NOTIFY_BEFORE_DAYS_EVERYDAY, 0);
            int status = EventReminders.statusLabel(this);
            if (status == R.string.event_reminder_on) {
                link(R.id.settings_birthdays_notify_example, R.string.cs_preview, null, () -> {
                    try {
                        BirthdayReceiver.example(this, enabled(BIRTHDAYS_NOTIFY_SOUND), enabled(BIRTHDAYS_NOTIFY_VIBRATE));
                    } catch (RuntimeException unavailable) {
                        Toast.makeText(this, R.string.cs_preview_failed, Toast.LENGTH_LONG).show();
                    }
                });
            } else {
                link(R.id.classic_event_permissions, R.string.cs_channels, getString(status), () -> {
                    if (!getSystemService(NotificationManager.class).areNotificationsEnabled()) notificationAccess();
                    else system(new Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                            .putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName())
                            .putExtra(Settings.EXTRA_CHANNEL_ID, ReminderNotifications.channelId(false,
                                    enabled(BIRTHDAYS_NOTIFY_SOUND), enabled(BIRTHDAYS_NOTIFY_VIBRATE))));
                });
            }
        }
        heading(R.string.cs_sources);
        link(R.id.classic_contacts, R.string.cs_contacts, access(granted(Manifest.permission.READ_CONTACTS)),
                () -> permission(Manifest.permission.READ_CONTACTS, CONTACTS));
        int label = !granted(Manifest.permission.READ_CALENDAR) ? R.string.cs_calendar_access :
                EventCalendar.selectedId(this) == 0 ? R.string.cs_calendar_hidden : R.string.cs_calendar_selected;
        link(R.id.classic_calendar, R.string.event_calendar_settings, getString(label),
                () -> permission(Manifest.permission.READ_CALENDAR, CALENDARS));
    }

    private void widgets() {
        int percent = values.getInt(WIDGET_TRANSP_PERCENT);
        link(R.id.settings_widget_transp_label, R.string.settings_widget_transparency, percent + "%",
                () -> SettingDialogs.transparency(this, percent));
        SettingDialogs.speech(this);
    }

    private void data() {
        link(R.id.classic_database, R.string.cs_backup, getString(R.string.cs_backup_detail),
                () -> startActivity(new Intent(this, DatabaseActivity.class)));
        heading(R.string.log_title);
        flag(R.id.settings_log_enabled_checkbox, R.string.cs_logging, LOG_ENABLED, R.string.cs_log_detail);
        String folder = values.getString(LOG_FOLDER, "");
        String name = values.getString(LOG_FILENAME, "");
        link(R.id.settings_log_folder_layout, R.string.folder,
                folder.isEmpty() || folder.equals(getFilesDir().getPath()) ? getString(R.string.cs_app_folder) : folder,
                () -> SettingDialogs.folder(this, folder));
        link(R.id.settings_log_filename_edit, R.string.file,
                name.isEmpty() ? Tables.Settings.Constraints.LOG_FILENAME_DFFAULT : name,
                () -> SettingDialogs.text(this, LOG_FILENAME, R.string.file, R.string.cs_filename_hint));
        if (SettingsValues.getValues(this).logEnabled) {
            link(R.id.log_open_action, R.string.log_open, null, () -> UserLog.openLog(this));
            link(R.id.log_clear_action, R.string.log_clear, null, () -> new AlertDialog.Builder(this)
                    .setMessage(R.string.log_clear_confirm)
                    .setPositiveButton(android.R.string.ok, (d, i) -> UserLog.deleteLogFromUI(this))
                    .setNegativeButton(android.R.string.cancel, null).show());
        }
    }

    @Override public boolean onDialogClick(CustomDialogFragment fragment, int which) {
        if (fragment instanceof FolderDialogFragment && which == AlertDialog.BUTTON_POSITIVE) {
            set(LOG_FOLDER, ((FolderDialogFragment) fragment).getActiveFolder());
            return true;
        }
        return super.onDialogClick(fragment, which);
    }

    private void permission(String name, int request) {
        if (!granted(name)) requestPermissions(new String[]{name}, request);
        else if (request == CALENDARS) calendar();
        else system(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, appUri()));
    }

    @Override public void onRequestPermissionsResult(int code, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(code, permissions, results);
        if (code != CONTACTS && code != CALENDARS) return;
        if (results.length == 0) return;
        if (results[0] != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            if (!shouldShowRequestPermissionRationale(permissions[0])) {
                system(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, appUri()));
            }
            return;
        }
        if (code == CALENDARS) calendar();
        else changedSource();
    }

    private void calendar() {
        Context app = getApplicationContext();
        EFFECTS.execute(() -> {
            try {
                List<EventCalendar.CalendarOption> available = EventCalendar.calendars(app);
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    long current = EventCalendar.selectedId(this);
                    if (available.isEmpty() && current == 0) {
                        Toast.makeText(this, R.string.cs_no_calendar, Toast.LENGTH_LONG).show();
                        return;
                    }
                    String[] labels = new String[available.size() + 1];
                    labels[0] = getString(R.string.event_calendar_disable);
                    int selected = current == 0 ? 0 : -1;
                    for (int i = 0; i < available.size(); i++) {
                        labels[i + 1] = available.get(i).title;
                        if (current == available.get(i).id) selected = i + 1;
                    }
                    choose(R.string.event_calendar_choose, labels, selected, i -> {
                        try {
                            EventCalendar.select(this, i == 0 ? 0 : available.get(i - 1).id);
                            changedSource();
                        } catch (RuntimeException unavailable) {
                            error();
                        }
                    });
                });
            } catch (RuntimeException unavailable) {
                runOnUiThread(this::error);
            }
        });
    }

    private void changedSource() {
        Context app = getApplicationContext();
        EFFECTS.execute(() -> {
            try {
                BirthdayReceiver.updateAll(app);
            } catch (RuntimeException unavailable) {
                runOnUiThread(this::error);
            }
        });
        refresh();
    }
}
