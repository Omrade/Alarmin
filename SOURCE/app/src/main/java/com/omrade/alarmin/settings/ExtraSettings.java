package com.omrade.alarmin.settings;

import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.text.InputFilter;
import android.text.InputType;
import android.view.View;
import android.widget.*;
import com.omrade.alarmin.*;
import com.omrade.alarmin.database.DatabaseSnapshots;
import java.util.function.Consumer;

/** Classic controls for the same per-database options as the Compose settings page. */
public final class ExtraSettings extends CustomActivity {
    private SharedPreferences options;
    private LinearLayout list;
    private boolean russian;
    private int gap;

    private String tr(String ru, String en) { return russian ? ru : en; }
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        displayHomeAsUp(0);
        russian = "ru".equals(getResources().getConfiguration().getLocales().get(0).getLanguage());
        options = DatabaseSnapshots.notificationPreferences(this);
        ScrollView scroll = new ScrollView(this);
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        gap = UiSettings.dp(this, 12);
        list.setPadding(gap, 0, gap, gap);
        scroll.addView(list);
        setContentView(scroll);
        heading(tr("Разделы", "Navigation"));
        check(tr("Показывать раздел Задачи", "Show Tasks"), UiSettings.tasks(this), v -> UiSettings.setTasks(this, v));
        check(tr("Показывать раздел События", "Show Events"), UiSettings.events(this), v -> UiSettings.setEvents(this, v));
        check(tr("Показывать карточку ближайшего будильника", "Show next alarm card"), UiSettings.nearest(this), v -> UiSettings.setNearest(this, v));
        String[] labels = {tr("Стандартный", "Standard"), tr("Умеренный", "Moderate"), tr("Компактный", "Compact")};
        Button density = button();
        String title = tr("Плотность", "Density");
        density.setText(title + " · " + labels[Math.max(0, Math.min(2, options.getInt("interface_density", 0)))]);
        density.setOnClickListener(v -> new AlertDialog.Builder(this).setTitle(title).setItems(labels, (dialog, i) -> {
            options.edit().putInt("interface_density", i).apply();
            density.setText(title + " · " + labels[i]);
        }).show());

        heading(tr("Будильники", "Alarms"));
        option("alarm_auto_new", tr("Включать новые будильники", "Enable new alarms"));
        option("alarm_auto_edit", tr("Включать после редактирования", "Enable after editing"));
        option("alarm_card_countdown", tr("Обратный отсчёт на карточках", "Countdown on alarm cards"));
        option("alarm_wake_screen", tr("Включать экран при срабатывании", "Wake screen on alarm"));
        heading(tr("Уведомления", "Notifications"));
        option("alarm_time_message", tr("Уведомление с обратным отсчётом", "Upcoming alarm countdown"));
        interval(true);
        interval(false);
        option("alarm_skip_upcoming", tr("Пропускать ближайший сигнал при смахивании или «Очистить все»",
                "Skip the next alarm on swipe or Clear all"));
        option("alarm_swipe_to_stop", tr("Останавливать звонок смахиванием", "Stop a ringing alarm by swiping"));
    }
    private void heading(String text) {
        TextView header = new TextView(this);
        header.setText(text);
        header.setTextSize(19);
        header.setPadding(0, gap, 0, gap / 2);
        list.addView(header);
    }
    private Button button() {
        Button b = new Button(this);
        b.setAllCaps(false);
        list.addView(b, -1, -2);
        return b;
    }
    private void check(String label, boolean value, Consumer<Boolean> change) {
        CheckBox box = new CheckBox(this);
        box.setMinHeight(UiSettings.dp(this, 48));
        box.setText(label);
        box.setChecked(value);
        box.setOnCheckedChangeListener((b, on) -> change.accept(on));
        list.addView(box, -1, -2);
    }
    private void option(String key, String title) {
        check(title, options.getBoolean(key, key.equals("alarm_wake_screen")), on -> {
            options.edit().putBoolean(key, on).apply();
            if (key.equals("alarm_wake_screen")) DatabaseSnapshots.syncWakePreference(this);
            if (key.equals("alarm_time_message") || key.equals("alarm_skip_upcoming")) PlatformAlarm.refreshUpcoming(this);
        });
    }
    private String duration(int minutes) {
        return minutes / 60 + tr(" ч ", " h ") + minutes % 60 + tr(" мин", " min");
    }
    private void interval(boolean lead) {
        String key = lead ? "alarm_notice_lead" : "alarm_notice_after";
        int initial = lead ? 0 : -1;
        String title = lead ? tr("До сигнала", "Before alarm") : tr("Следующее уведомление", "Next notification");
        String zero = lead ? tr("Всегда", "Always") : tr("После остановки", "After ringing");
        String now = tr("Сразу", "Immediately");
        Button button = button();
        Runnable show = () -> {
            int value = options.getInt(key, initial);
            button.setText(title + " · " + (value < 0 ? now : value == 0 ? zero : duration(value)));
        };
        show.run();
        Consumer<Integer> save = n -> {
            options.edit().putInt(key, n).apply();
            PlatformAlarm.refreshUpcoming(this);
            show.run();
        };
        String custom = tr("Свой интервал", "Custom interval");
        String[] items = lead ? new String[]{zero, custom} : new String[]{now, zero, custom};
        button.setOnClickListener(v -> new AlertDialog.Builder(this).setTitle(title).setItems(items, (d, i) -> {
            if (i < items.length - 1) save.accept(i + initial);
            else editInterval(title, Math.max(0, options.getInt(key, initial)), save);
        }).show());
    }
    private void editInterval(String label, int value, Consumer<Integer> save) {
        LinearLayout row = new LinearLayout(this);
        row.setPadding(gap, gap, gap, gap);
        EditText hours = input(row, value / 60, 3, tr("ч", "h"));
        EditText minutes = input(row, value % 60, 2, tr("мин", "min"));
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle(label).setView(row)
                .setPositiveButton(android.R.string.ok, null).setNegativeButton(android.R.string.cancel, null).show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            int h = Misc.parseInt(hours.getText().toString(), 0), m = Misc.parseInt(minutes.getText().toString(), 0);
            if (m > 59 || h + m == 0) { minutes.setError(tr("От 1 мин до 999 ч 59 мин", "1 min to 999 h 59 min")); return; }
            save.accept(h * 60 + m);
            dialog.dismiss();
        });
    }
    private EditText input(LinearLayout row, int n, int digits, String unit) {
        EditText field = new EditText(this);
        field.setInputType(InputType.TYPE_CLASS_NUMBER);
        field.setSelectAllOnFocus(true);
        field.setFilters(new InputFilter[]{new InputFilter.LengthFilter(digits)});
        field.setText(Integer.toString(n));
        field.setContentDescription(unit);
        row.addView(field, new LinearLayout.LayoutParams(0, -2, 1));
        TextView text = new TextView(this);
        text.setText(unit);
        row.addView(text);
        return field;
    }
}
