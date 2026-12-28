package com.omrade.alarmin.settings;

import android.content.Context;
import android.hardware.Sensor;
import android.hardware.SensorManager;
import android.os.Build;
import android.os.Bundle;

import com.omrade.alarmin.AlarmVibrationPattern;
import com.omrade.alarmin.PlatformAlarm;
import com.omrade.alarmin.R;
import com.omrade.alarmin.UiSettings;
import com.omrade.alarmin.birthdays.EventReminders;
import com.omrade.alarmin.clock.ClockTool;
import com.omrade.alarmin.clock.Stopwatch;
import com.omrade.alarmin.clock.StopwatchOptions;
import com.omrade.alarmin.expressive.SettingsSection;
import com.omrade.alarmin.expressive.SettingsStorageKt;
import com.omrade.alarmin.expressive.TimePickerOption;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/** Per-opening settings index shared by Classic and Expressive. Never stores queries or user data. */
public final class SettingsSearch {
    private SettingsSearch() {}

    private static final Pattern SEPARATORS = Pattern.compile("[^\\p{L}\\p{Nd}]+");

    private static String fold(String value) {
        String text = Normalizer.normalize(value, Normalizer.Form.NFKC).toLowerCase(Locale.ROOT).replace('ё', 'е');
        return SEPARATORS.matcher(text).replaceAll(" ").trim();
    }

    public static final class Result {
        /** SettingsSection.title is the shared route. Its localized text is never used as a key. */
        public final int section;
        public final String title, category, detail;
        private final String name, group, description, aliases;

        private Result(Context context, SettingsSection page, int titleId, int detailId, String terms) {
            section = page.getTitle();
            category = context.getString(section);
            title = context.getString(titleId);
            detail = detailId == 0 ? "" : context.getString(detailId);
            group = fold(category);
            name = fold(title);
            description = fold(detail);
            aliases = fold(terms);
        }

        private int rank(String phrase, String[] words) {
            if (name.equals(phrase)) return 8;
            if (name.contains(phrase)) return 7;
            if (description.equals(phrase) || aliases.contains(phrase)) return 6;
            if (description.contains(phrase)) return 5;
            // A query may combine a section and words from a description, in any order.
            int rank = 1;
            for (String word : words) {
                if (name.contains(word)) rank = 4;
                else if (aliases.contains(word)) rank = Math.max(rank, 3);
                else if (description.contains(word)) rank = Math.max(rank, 2);
                else if (!group.contains(word)) return 0;
            }
            return rank;
        }
    }

    public static final class Index {
        private final List<Result> entries;

        private Index(List<Result> entries) { this.entries = entries; }

        public List<Result> search(String query) {
            String phrase = query == null ? "" : fold(query);
            if (phrase.isEmpty()) return Collections.emptyList();
            String[] words = phrase.split(" ");
            var found = new ArrayList<Result>();
            for (Result row : entries) if (row.rank(phrase, words) != 0) found.add(row);
            // Stable ties retain the order of the actual pages and their controls.
            found.sort(Comparator.comparingInt((Result row) -> row.rank(phrase, words)).reversed());
            return found;
        }
    }

    public static List<Result> search(Context context, String query) {
        return index(context).search(query);
    }

    /** Build off the UI thread alongside readSettings. The resulting index holds no Context. */
    public static Index index(Context context) {
        if (!UiSettings.advanced(context)) return new Index(Collections.emptyList());
        var builder = new Builder(context);
        var voices = SettingsStorageKt.installedVoices(context);
        for (SettingsSection section : SettingsSection.values()) {
            if (section.available(builder.values, voices)) builder.include(section);
        }
        return new Index(builder.entries);
    }

    private static final class Builder {
        private final List<Result> entries = new ArrayList<>();
        private final Context context;
        private final Bundle values;
        private final boolean vibrator;
        private SettingsSection page;

        Builder(Context context) {
            this.context = context;
            values = SettingsStorageKt.readSettings(context);
            vibrator = AlarmVibrationPattern.hasVibrator(context);
        }

        private void add(int title, int detail, String keywords) {
            entries.add(new Result(context, page, title, detail, keywords));
        }

        private String choices(int array) {
            return String.join(" ", context.getResources().getStringArray(array));
        }

        void include(SettingsSection section) {
            page = section;
            switch (section) {
                case Appearance -> appearance();
                case Navigation -> {
                    // Both settings screens also link to labels from Appearance. Return one destination.
                    add(R.string.nav_order_title, R.string.nav_summary,
                            "панель вкладки сортировка скрыть переместить разделы меню порядок навигация tabs reorder visibility");
                    add(R.string.a4_section_labels, R.string.search_index_labels,
                            "оформление подписи вкладок иконки labels icons " + choices(R.array.a4_label_modes));
                }
                case Alarms -> alarms();
                case Stop -> stop();
                case Notifications -> notifications();
                case Events -> events();
                case Stopwatch -> stopwatch();
                case Widgets -> {
                    add(R.string.clock_widget_settings, R.string.clock_widget_settings_detail,
                            "секунды секундная стрелка циферблат барабаны виджеты widget seconds face "
                                    + choices(R.array.clock_widget_faces));
                    add(R.string.widget_opacity, R.string.widget_opacity_hint,
                            "прозрачность прозрачный фон виджета часы будильник таймер секундомер мировое время "
                                    + "background transparency opacity widget");
                }
                case Voice -> add(R.string.cs_tts, section.getDetail(),
                        "голос озвучивание синтез чтение движок текста tts text to speech voice engine");
                case Data -> {
                    add(R.string.cs_backup, R.string.cs_backup_detail,
                            "резервное копирование восстановление база данных хранилище sqlite backup restore import export");
                    add(R.string.cs_logging, R.string.cs_log_detail,
                            "включить диагностический журнал диагностика логи logging diagnostics");
                    add(R.string.folder, R.string.log_title, "путь журнал log folder");
                    add(R.string.file, R.string.log_title, "имя файла журнал log filename");
                    if (values.getInt("log_enabled") != 0) {
                        add(R.string.log_open, 0, "просмотр журнал log open");
                        add(R.string.log_clear, 0, "очистить журнал log clear");
                    }
                }
            }
        }

        private void appearance() {
            boolean modern = UiSettings.expressive(context);
            add(R.string.cs_interface, R.string.search_index_interface,
                    "смена оболочки иконка приложения логотип ярлык launcher app icon interface shell material 3 m3");
            add(R.string.cs_theme, 0, modern
                    ? "тема устройства светлая темная системная theme dark light system"
                    : choices(R.array.cs_themes) + " системная theme holo");
            if (modern) {
                if (Build.VERSION.SDK_INT >= 31) add(R.string.search_index_wallpaper, 0,
                        "динамическая палитра тема обои dynamic colors wallpaper");
                add(R.string.search_index_add, 0, "иконка плюс значок текст fab add button");
            }
            add(R.string.cs_density, 0, "компактный размер density compact " + choices(R.array.cs_densities));
            add(R.string.language, 0, "локализация язык locale language");
            add(R.string.cs_nearest, 0, "показывать карточку ближайшего будильника главный экран next alarm card");
            String modes = choices(R.array.a4_face_modes);
            add(R.string.a4_dial_theme, 0, "тема циферблат dial theme " + modes);
            add(R.string.a4_drum_theme, 0, "тема барабан ролики колеса drum theme " + modes);
            add(R.string.ignore_screen_rotation, 0, "автоповорот ориентация альбомная портретная rotation orientation");
        }

        private void alarms() {
            for (TimePickerOption option : TimePickerOption.values()) {
                String terms = switch (option) {
                    case Method -> "установка ввод времени time picker";
                    case DialStyle -> "циферблат стрелки dial style";
                    case WheelStyle -> "колеса механический барабан ролики wheel drum style";
                };
                add(option.getTitle(), R.string.settings_time_picker, terms + " " + choices(option.getChoices()));
            }
            add(R.string.cs_tone, R.string.cs_new_alarms, "звук звонок мелодия рингтон ringtone sound alarm");
            if (vibrator) add(R.string.vibration, R.string.cs_new_alarms, "вибрация вибро vibration");
            add(R.string.cs_snooze, R.string.cs_new_alarms,
                    "откладывание отложить отсрочка интервал минут snooze duration");
            add(R.string.cs_alarm_template, R.string.cs_template_detail,
                    "шаблон будильника рисунок вибрации повторы нарастание сигнал alarm template repeat volume");
            add(R.string.cs_auto_new, R.string.cs_auto_new_detail,
                    "автоматически включать новые будильники при сохранении enable new alarms");
            add(R.string.cs_auto_edit, R.string.cs_auto_edit_detail,
                    "автоматически включать будильники после редактирования при сохранении enable after editing");
            add(R.string.ignore_silent_mode, R.string.cs_profiles, "тихий режим silent mode profiles");
            add(R.string.cs_wake, R.string.cs_wake_detail, "пробуждение экран wake screen");
            if (Build.VERSION.SDK_INT >= 31 && (Build.VERSION.SDK_INT <= 32 || !PlatformAlarm.exactAllowed(context)))
                add(R.string.cs_exact, R.string.cs_android, "точные разрешения exact alarms");
            if (Build.VERSION.SDK_INT >= 34)
                add(R.string.cs_fullscreen, R.string.cs_android, "экран блокировки полный экран full screen");
        }

        private void stop() {
            add(R.string.cs_hold, R.string.cs_hold_detail,
                    "удерживать кнопку для остановки или откладывания long press hold snooze");
            add(R.string.ex_alarm_swipe, R.string.ex_alarm_swipe_summary,
                    "смахивание свайп уведомление dismiss swipe");
            SensorManager sensors = context.getSystemService(SensorManager.class);
            if (sensors != null && sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) != null) {
                add(R.string.settings_alarm_shake_to_stop_label, R.string.cs_gesture_detail, "жест встряска shake");
                add(R.string.settings_alarm_flip_to_stop_label, R.string.cs_gesture_detail, "жест переворот flip");
            }
        }

        private void notifications() {
            boolean upcoming = values.getInt("alarm_time_message") != 0;
            add(R.string.cs_upcoming, upcoming ? R.string.ex_alarm_message_summary : R.string.search_index_upcoming,
                    "предварительное уведомление ближайший будильник шторка upcoming alarm notification"
                            + (upcoming ? "" : " пропуск до сигнала интервал skip"));
            if (upcoming) {
                add(R.string.cs_lead, 0, "показывать уведомление до срабатывания заранее интервал lead before alarm");
                add(R.string.cs_after, values.getInt("alarm_notice_after") > 0 ? R.string.cs_after_hint : 0,
                        "после остановки интервал задержка next alarm after");
                add(R.string.cs_skip, R.string.cs_skip_detail,
                        "пропуск будильника смахиванием уведомления свайп пропустить skip swipe");
            }
            add(R.string.alarm_wear, R.string.alarm_wear_summary, "часы уведомления будильник watch wear os");
            add(R.string.ex_alarm_countdown, R.string.ex_alarm_countdown_summary, "обратный отсчет countdown");
            add(R.string.cs_channels, 0, "каналы уведомлений разрешения android notification channels");
        }

        private void events() {
            add(R.string.cs_tasks_visible, 0, "задачи видимость раздел вкладка show tasks");
            add(R.string.cs_events_visible, 0, "события видимость раздел вкладка show events");
            for (ClockTool tool : ClockTool.values()) {
                boolean timer = tool == ClockTool.TIMER;
                boolean showStyle = timer && tool.visible(context);
                add(tool.title, timer && !showStyle ? R.string.search_index_timer : R.string.search_index_tools,
                        "разделы часов вкладка видимость " + tool.key
                                + (timer && !showStyle ? " стиль таймера циферблат timer style" : ""));
                // The stopwatch page always exposes its style, including when its tab is hidden.
                if (showStyle) add(R.string.chrono_timer_style, 0,
                        "циферблат таймера timer face " + choices(R.array.chrono_styles));
            }
            add(R.string.cs_task_template, R.string.cs_task_template_detail,
                    "шаблон задачи напоминания и повторы для новых задач task template");
            add(R.string.a4_subtasks, 0, "подзадачи вложенные дочерние задачи subtasks");
            boolean swipes = UiSettings.taskSwipes(context);
            add(R.string.a4_task_swipes, swipes ? 0 : R.string.search_index_actions,
                    "смахивание жесты действия swipe" + (swipes ? "" : " вправо влево left right"));
            if (swipes) {
                String actions = "задачи жест смахивание swipe " + choices(R.array.a4_swipe_actions);
                add(R.string.a4_task_swipe_left, 0, actions + " left");
                add(R.string.a4_task_swipe_right, 0, actions + " right");
            }
            add(R.string.cs_remind, R.string.cs_remind_detail,
                    "уведомления напоминания события дни рождения birthdays reminders");
            if (values.getInt("birthdays_notify_enabled") != 0) {
                add(R.string.cs_time, R.string.cs_reminders, "время напоминания дни рождения reminder time");
                add(R.string.sound, R.string.cs_reminders, "мелодия звук дни рождения sound");
                if (vibrator) add(R.string.vibration, R.string.cs_reminders, "вибрация дни рождения vibration");
                add(R.string.cs_lead_days, R.string.cs_reminders, "за сколько дней напоминать days in advance");
                if (values.getInt("birthdays_notify_before_days") > 0)
                    add(R.string.cs_everyday, R.string.cs_reminders, "напоминать каждый день daily");
                int status = EventReminders.statusLabel(context);
                if (status == R.string.event_reminder_on)
                    add(R.string.cs_preview, R.string.cs_reminders, "пример предпросмотр preview");
                else add(R.string.cs_channels, status, "каналы уведомлений события дни рождения channels");
            }
            add(R.string.cs_contacts, 0, "контакты дни рождения из контактов доступ разрешение contacts birthdays");
            add(R.string.event_calendar_settings, R.string.search_index_calendar, "календарь доступ источник calendar");
        }

        private void stopwatch() {
            add(R.string.chrono_stopwatch_style, 0,
                    "циферблат секундомера stopwatch face " + choices(R.array.chrono_styles));
            add(R.string.stopwatch_digits, R.string.stopwatch_digits_detail, "цифры цифровые часы digits");
            add(R.string.watch_history_button, R.string.watch_history_open,
                    "история секундомера сохранение результатов круги history save laps");
            var options = new StopwatchOptions(context);
            add(R.string.stopwatch_volume, R.string.search_index_controls,
                    "кнопки громкости аппаратные клавиши volume buttons keys");
            if (options.enabled()) {
                String[] buttons = context.getResources().getStringArray(R.array.stopwatch_buttons);
                for (Stopwatch.Command command : Stopwatch.Command.values()) {
                    add(StopwatchOptions.title(command), R.string.stopwatch_volume,
                            command.name() + " " + buttons[options.button(command)]);
                }
            }
        }
    }
}
