package com.omrade.alarmin.events;

import com.omrade.alarmin.R;

import android.Manifest;
import android.app.AlertDialog;
import android.app.DatePickerDialog;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.util.Log;
import android.view.Gravity;
import android.view.Menu;
import android.view.View;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.NumberPicker;
import android.widget.TextView;

import com.omrade.alarmin.CustomActivity;
import com.omrade.alarmin.birthdays.EventReminders;

import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.Month;
import java.time.MonthDay;
import java.time.format.TextStyle;
import java.util.Locale;

/** Uses the same platform theme, panel and modal action menu as existing Alarmius editors. */
public final class EventEditor extends CustomActivity {
    private static final String TAG = "AlarmiusEvents";
    private static final String ID = "event_id";
    private static final String KEY = "event_key";
    private static final int REQUEST_CALENDAR = 0x531;

    private EventStore.Event original;
    private LocalDate date;
    private long targetCalendar;
    private String calendarTitle;
    private boolean calendarChosen;
    private EditText name;
    private CheckBox includeYear;
    private CheckBox yearly;
    private CheckBox reminder;
    private int preferredYear;
    private int reminderStatus;
    private TextView dateText;
    private TextView storageText;

    public static void show(Context context, EventStore.Event event) {
        Intent intent = new Intent(context, EventEditor.class);
        if (event != null) intent.putExtra(ID, event.id).putExtra(KEY, event.key);
        context.startActivity(intent);
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        long id = getIntent().getLongExtra(ID, 0);
        if (id > 0) {
            original = EventStore.get(this, id);
            if (original == null || !original.key.equals(getIntent().getStringExtra(KEY))) {
                EventUi.message(this, "event_storage_failed");
                finish();
                return;
            }
        }
        setContentView(resource("layout", "event_editor"));
        setTitle(EventUi.text(this, original == null ? "events_add" : "event"));
        displayHomeAsUp(R.drawable.action_birthday);
        setAutoHideKeyboard();

        name = findViewById(id("name_edit"));
        includeYear = findViewById(id("event_year_known"));
        yearly = findViewById(id("event_yearly"));
        reminder = findViewById(id("event_reminder"));
        dateText = findViewById(id("event_date_text"));
        storageText = findViewById(id("event_storage_text"));
        preferredYear = original == null ? 0 : original.year;
        date = original == null ? LocalDate.now()
                : EventDates.editorDate(MonthDay.of(original.month, original.day), preferredYear, LocalDate.now());
        targetCalendar = original == null ? 0 : original.calendarId;
        if (original != null) name.setText(original.title);
        yearly.setChecked(original == null || original.yearly);
        includeYear.setChecked(original != null && original.year > 0);
        includeYear.setEnabled(yearly.isChecked());
        reminder.setChecked(original == null || original.reminder);
        if (state != null) {
            preferredYear = state.getInt("preferred_year", preferredYear);
            date = LocalDate.ofEpochDay(state.getLong("date", date.toEpochDay()));
            targetCalendar = state.getLong("calendar", targetCalendar);
            calendarTitle = state.getString("calendar_title");
            calendarChosen = state.getBoolean("calendar_chosen", false);
        }

        findViewById(id("event_date_row")).setOnClickListener(this::chooseDate);
        findViewById(id("event_storage_row")).setOnClickListener(view -> chooseStorage());
        yearly.setOnCheckedChangeListener((button, checked) -> {
            if (!checked) includeYear.setChecked(true);
            includeYear.setEnabled(checked);
            showDate();
        });
        includeYear.setOnCheckedChangeListener((button, present) -> {
            if (present) date = EventDates.editorDate(MonthDay.from(date), preferredYear, LocalDate.now());
            showDate();
        });
        reminder.setOnCheckedChangeListener((button, checked) -> showDate());
        showDate();
        showStorage();
    }

    @Override
    protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        if (date != null) state.putLong("date", date.toEpochDay());
        state.putInt("preferred_year", preferredYear);
        state.putLong("calendar", targetCalendar);
        state.putString("calendar_title", calendarTitle);
        state.putBoolean("calendar_chosen", calendarChosen);
    }

    @Override
    protected void onRestoreInstanceState(Bundle state) {
        LocalDate restoredDate = date;
        super.onRestoreInstanceState(state);
        date = restoredDate;
        if (dateText != null) {
            includeYear.setEnabled(yearly.isChecked());
            showDate();
        }
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        getMenuInflater().inflate(R.menu.modal_action_bar, menu);
        menu.findItem(R.id.action_preview).setVisible(false);
        menu.findItem(R.id.action_save_as_template).setVisible(false);
        menu.findItem(R.id.action_close).setVisible(false);
        return true;
    }

    @Override
    protected boolean save() {
        if (name == null || name.getText().toString().trim().isEmpty()) {
            if (name != null) name.setError(EventUi.text(this, "event_name_required"));
            return false;
        }
        String title = name.getText().toString().trim();
        int year = includeYear.isChecked() ? date.getYear() : 0;
        int month = date.getMonthValue();
        int day = date.getDayOfMonth();
        boolean repeat = yearly.isChecked();
        long rowId = original == null ? 0 : original.id;
        String key = original == null ? null : original.key;
        long providerId = original != null && original.calendarId == targetCalendar
                ? original.calendarEventId : 0;
        boolean changed = original == null || !title.equals(original.title) || original.year != year
                || original.month != month || original.day != day || original.yearly != repeat;
        boolean pending = targetCalendar > 0
                && (changed || providerId == 0 || (original != null && original.calendarDirty));
        EventStore.Event draft = new EventStore.Event(rowId, key, title, month, day, year, repeat,
                reminder.isChecked(), targetCalendar, providerId, pending);
        final EventStore.Event saved;
        try {
            saved = EventStore.save(this, draft);
        } catch (RuntimeException exception) {
            Log.w(TAG, "Could not save an event", exception);
            EventUi.message(this, "event_storage_failed");
            return false;
        }
        if (pending) {
            try {
                if (!EventUi.calendarWritable(this)) throw new SecurityException("No calendar permission");
                EventCalendar.saveLink(this, saved, calendarChosen);
            } catch (RuntimeException exception) {
                Log.w(TAG, "Could not update the calendar", exception);
                EventUi.message(this, "event_calendar_update_failed");
            }
        }
        EventUi.changed(this);
        return true;
    }

    private void chooseDate(View ignored) {
        if (!includeYear.isChecked()) {
            chooseMonthAndDay();
            return;
        }
        DatePickerDialog dialog = new DatePickerDialog(this, (picker, year, month, day) -> {
            preferredYear = year;
            date = LocalDate.of(year, month + 1, day);
            showDate();
        }, date.getYear(), date.getMonthValue() - 1, date.getDayOfMonth());
        dialog.show();
    }

    private void chooseMonthAndDay() {
        String[] months = new String[12];
        for (int i = 0; i < months.length; i++) {
            months[i] = Month.of(i + 1).getDisplayName(TextStyle.SHORT_STANDALONE, Locale.getDefault());
        }
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_HORIZONTAL);
        NumberPicker day = new NumberPicker(this);
        day.setContentDescription(EventUi.text(this, "event_day_label"));
        day.setMinValue(1);
        day.setMaxValue(Month.of(date.getMonthValue()).maxLength());
        day.setValue(date.getDayOfMonth());
        NumberPicker month = new NumberPicker(this);
        month.setContentDescription(EventUi.text(this, "event_month_label"));
        month.setMinValue(1);
        month.setMaxValue(12);
        month.setDisplayedValues(months);
        month.setValue(date.getMonthValue());
        month.setOnValueChangedListener((picker, previous, current) -> {
            int maximum = Month.of(current).maxLength();
            int preservedDay = Math.min(maximum, day.getValue());
            day.setMaxValue(maximum);
            day.setValue(preservedDay);
        });
        row.addView(day);
        row.addView(month);
        new AlertDialog.Builder(this)
                .setTitle(EventUi.text(this, "event_date"))
                .setView(row)
                .setPositiveButton(android.R.string.ok, (dialog, button) -> {
                    day.clearFocus();
                    month.clearFocus();
                    try {
                        date = EventDates.editorDate(MonthDay.of(month.getValue(), day.getValue()),
                                preferredYear, LocalDate.now());
                        showDate();
                    } catch (DateTimeException exception) {
                        EventUi.message(this, "event_date_invalid");
                    }
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void chooseStorage() {
        if (original != null && original.calendarId > 0 && targetCalendar > 0) {
            new AlertDialog.Builder(this)
                    .setTitle(EventUi.text(this, "event_storage"))
                    .setItems(new String[]{EventUi.text(this, "event_calendar_detach")}, (dialog, position) ->
                            new AlertDialog.Builder(this)
                                    .setMessage(EventUi.text(this, "event_calendar_detach_confirm"))
                                    .setPositiveButton(android.R.string.ok, (confirmation, button) -> {
                                        targetCalendar = 0;
                                        calendarChosen = false;
                                        calendarTitle = null;
                                        showStorage();
                                    })
                                    .setNegativeButton(android.R.string.cancel, null)
                                    .show())
                    .setNegativeButton(android.R.string.cancel, null)
                    .show();
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle(EventUi.text(this, "event_storage"))
                .setItems(new String[]{EventUi.text(this, "event_storage_local"), EventUi.text(this, "event_storage_calendar")},
                        (dialog, position) -> {
                            if (position == 0) {
                                targetCalendar = 0;
                                calendarChosen = false;
                                calendarTitle = null;
                                showStorage();
                            } else if (EventUi.calendarWritable(this)) {
                                chooseCalendar();
                            } else {
                                requestPermissions(new String[]{Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR}, REQUEST_CALENDAR);
                            }
                        })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void chooseCalendar() {
        EventUi.chooseCalendar(this, true, false, selected -> {
            targetCalendar = selected;
            calendarChosen = true;
            calendarTitle = null;
            for (EventCalendar.CalendarOption option : EventCalendar.calendars(this)) {
                if (option.id == selected) {
                    calendarTitle = option.title.toString();
                    break;
                }
            }
            showStorage();
        });
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] permissions, int[] result) {
        super.onRequestPermissionsResult(code, permissions, result);
        if (code != REQUEST_CALENDAR) return;
        if (EventUi.calendarWritable(this)) chooseCalendar();
        else EventUi.message(this, "event_calendar_access");
    }

    @Override
    public void onResume() {
        super.onResume();
        if (dateText == null) return;
        reminderStatus = EventReminders.statusLabel(this);
        showDate();
    }

    private void showDate() {
        dateText.setText(EventUi.format(date, includeYear.isChecked()));
        boolean past = !yearly.isChecked() && date.isBefore(LocalDate.now());
        reminder.setEnabled(!past);
        int status = past ? R.string.event_reminder_expired : reminderStatus;
        TextView hint = findViewById(R.id.event_reminder_hint);
        boolean show = past || (reminder.isChecked() && status != 0 && status != R.string.event_reminder_on);
        hint.setVisibility(show ? View.VISIBLE : View.GONE);
        if (show) hint.setText(status);
    }

    private void showStorage() {
        storageText.setText(targetCalendar == 0 ? EventUi.text(this, "event_storage_local")
                : calendarTitle == null ? EventUi.text(this, "event_calendar_linked") : calendarTitle);
    }

    private int id(String name) {
        return resource("id", name);
    }

    private int resource(String type, String key) {
        return EventUi.resource(this, type, key);
    }
}
