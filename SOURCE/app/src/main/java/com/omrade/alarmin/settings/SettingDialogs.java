package com.omrade.alarmin.settings;

import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.speech.tts.TextToSpeech;
import android.text.InputFilter;
import android.text.InputType;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

import com.gmail.sikambr.alib.FolderDialogFragment;
import com.omrade.alarmin.Misc;
import com.omrade.alarmin.R;
import com.omrade.alarmin.UiSettings;
import com.omrade.alarmin.expressive.SettingsStorageKt;

import java.util.ArrayList;
import java.util.List;

import static com.omrade.alarmin.tables.SettingsTable.Columns.*;

final class SettingDialogs {
    private SettingDialogs() {}

    static void interval(SettingsActivity screen, boolean lead) {
        String key = lead ? "alarm_notice_lead" : "alarm_notice_after";
        int title = lead ? R.string.cs_lead : R.string.cs_after;
        int value = screen.values.getInt(key, lead ? 0 : -1);
        String[] options = screen.getResources().getStringArray(lead ? R.array.cs_lead_times : R.array.cs_after_times);
        int index = value > 0 ? options.length - 1 : lead ? 0 : value + 1;
        String summary = value > 0 ? screen.getString(R.string.cs_duration, value / 60, value % 60) : options[index];
        if (!lead && value > 0) summary += "\n" + screen.getString(R.string.cs_after_hint);
        screen.link(lead ? R.id.classic_lead : R.id.classic_after, title, summary,
                () -> screen.choose(title, options, index, item -> {
                    if (item == options.length - 1) duration(screen, key, title, Math.max(0, value));
                    else screen.set(key, lead ? 0 : item - 1);
                }));
    }

    private static LinearLayout fields(SettingsActivity screen) {
        LinearLayout row = new LinearLayout(screen);
        int gap = UiSettings.dp(screen, 20);
        row.setPadding(gap, gap / 2, gap, gap / 2);
        return row;
    }

    private static EditText number(LinearLayout row, int value, int digits, int unit) {
        EditText field = new EditText(row.getContext());
        field.setInputType(InputType.TYPE_CLASS_NUMBER);
        field.setSelectAllOnFocus(true);
        field.setFilters(new InputFilter[]{new InputFilter.LengthFilter(digits)});
        field.setText(Integer.toString(value));
        field.setContentDescription(row.getContext().getString(unit));
        row.addView(field, new LinearLayout.LayoutParams(0, -2, 1));
        TextView label = new TextView(row.getContext());
        label.setText(unit);
        row.addView(label);
        return field;
    }

    private static void duration(SettingsActivity screen, String key, int title, int value) {
        LinearLayout row = fields(screen);
        EditText hours = number(row, value / 60, 3, R.string.cs_hour);
        EditText minutes = number(row, value % 60, 2, R.string.cs_minute);
        AlertDialog dialog = new AlertDialog.Builder(screen).setTitle(title).setView(row)
                .setPositiveButton(android.R.string.ok, null).setNegativeButton(android.R.string.cancel, null).show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            int h = Misc.parseInt(hours.getText().toString(), 0);
            int m = Misc.parseInt(minutes.getText().toString(), 0);
            if (h < 0 || h > 999 || m < 0 || m > 59 || h + m == 0) {
                minutes.setError(screen.getString(R.string.cs_duration_error));
                return;
            }
            screen.set(key, h * 60 + m);
            dialog.dismiss();
        });
    }

    static void transparency(SettingsActivity screen, int current) {
        LinearLayout row = fields(screen);
        row.setOrientation(LinearLayout.VERTICAL);
        TextView label = new TextView(screen);
        row.addView(label, -1, -2);
        SeekBar slider = new SeekBar(screen);
        slider.setId(R.id.settings_widget_transp_seekbar);
        slider.setMax(10);
        slider.setContentDescription(screen.getString(R.string.settings_widget_transparency));
        slider.setProgress(current / 10);
        label.setText(slider.getProgress() * 10 + "%");
        slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int n, boolean fromUser) {
                label.setText(n * 10 + "%");
            }
            @Override public void onStartTrackingTouch(SeekBar bar) {}
            @Override public void onStopTrackingTouch(SeekBar bar) {}
        });
        row.addView(slider, -1, -2);
        new AlertDialog.Builder(screen).setTitle(R.string.settings_widget_transparency).setView(row)
                .setPositiveButton(android.R.string.ok, (d, i) -> screen.set(WIDGET_TRANSP_PERCENT, slider.getProgress() * 10))
                .setNegativeButton(android.R.string.cancel, null).show();
    }

    static void text(SettingsActivity screen, String key, int title, int hint) {
        LinearLayout row = fields(screen);
        EditText editor = new EditText(screen);
        editor.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        editor.setSingleLine(true);
        editor.setText(screen.values.getString(key, ""));
        editor.setSelectAllOnFocus(true);
        editor.setHint(hint);
        row.addView(editor, -1, -2);
        AlertDialog dialog = new AlertDialog.Builder(screen).setTitle(title).setView(row)
                .setPositiveButton(android.R.string.ok, null).setNegativeButton(android.R.string.cancel, null).show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String input = editor.getText().toString().trim();
            if (!SettingsStorageKt.validTextSetting(key, input)) {
                editor.setError(screen.getString(hint));
                return;
            }
            screen.set(key, input);
            dialog.dismiss();
        });
    }

    static void folder(SettingsActivity screen, String current) {
        String[] choices = {screen.getString(R.string.cs_app_folder), screen.getString(R.string.select_folder)};
        new AlertDialog.Builder(screen).setTitle(R.string.folder).setItems(choices, (dialog, choice) -> {
            if (choice == 0) {
                screen.set(LOG_FOLDER, screen.getFilesDir().getPath());
            } else {
                FolderDialogFragment folder = new FolderDialogFragment();
                folder.setListener(screen);
                folder.setActiveFolder(current.isEmpty() ? screen.getFilesDir().getPath() : current);
                folder.show(screen.getFragmentManager());
            }
        }).setNegativeButton(android.R.string.cancel, null).show();
    }

    static void speech(SettingsActivity screen) {
        String current = screen.values.getString(VOICE_TTS_ENGINE, "");
        PackageManager manager = screen.getPackageManager();
        List<String> packages = new ArrayList<>();
        List<CharSequence> labels = new ArrayList<>();
        packages.add("");
        labels.add(screen.getString(R.string.cs_system_engine));
        Intent speech = new Intent(TextToSpeech.Engine.INTENT_ACTION_TTS_SERVICE);
        for (ResolveInfo service : manager.queryIntentServices(speech, 0)) {
            if (service.serviceInfo == null || !service.serviceInfo.exported) continue;
            String name = service.serviceInfo.packageName;
            if (packages.contains(name)) continue;
            packages.add(name);
            labels.add(service.loadLabel(manager));
        }
        if (packages.size() == 1 && current.isEmpty()) return;
        int selected = packages.indexOf(current);
        CharSequence summary = selected < 0 ? current : labels.get(selected);
        labels.add(screen.getString(R.string.cs_tts_custom));
        screen.link(R.id.settings_voice_tts_engine_edit, R.string.cs_tts, summary,
                () -> screen.choose(R.string.cs_tts, labels.toArray(new CharSequence[0]), selected, index -> {
                    if (index == packages.size()) text(screen, VOICE_TTS_ENGINE, R.string.cs_tts, R.string.cs_tts_hint);
                    else screen.set(VOICE_TTS_ENGINE, packages.get(index));
                }));
    }
}
