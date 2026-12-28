package com.omrade.alarmin.alarms;

import android.app.Activity;
import android.app.Dialog;
import android.app.ProgressDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.database.Cursor;
import android.media.Ringtone;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Bundle;
import android.provider.MediaStore;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.text.format.DateUtils;
import android.text.method.LinkMovementMethod;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.widget.*;
import com.omrade.alarmin.CustomInfo.ActionKind;
import com.omrade.alarmin.*;
import com.omrade.alarmin.tables.Tables;
import com.gmail.sikambr.alib.*;
import com.gmail.sikambr.alib.MessageDialogFragment.ButtonKind;
import com.gmail.sikambr.alib.MessageDialogFragment.DialogType;

public class AlarmInfoActivity extends CustomPreferencesActivity implements View.OnClickListener,
        Tables.Alarms {

    private final static int ICON_ID = R.drawable.action_alarm;

    private ActionKind actionKind;
    private long alarmId;
    private static final int RHYTHM = 0x324;
    private int strength, ramp;
    private String originalPattern;
    private int originalStrength, originalRamp;
    private boolean lockFlag;
    private TimePicker timePicker;
    private AlarmTimeWheels wheels;
    private AnalogAlarmPicker analog;
    private ClassicTimeInput manual;
    private long startDateMillisUTC;
    private LinearLayout startDateLayout;
    private TextView startDateTextView;
    private EditText nameEdit;
    private SeekBar snoozeSeekBar;
    private TextView snoozeTextView;
    private SeekBar autostopSeekBar;
    private TextView autostopTextView;
    // Repeat
    private RepeatController repeatController;
    // Voice
    private CheckBox voiceFlagCheckBox;
    private LinearLayout voiceDetailLayout;
    private EditText voicePatternEdit;
    private EditText voiceResultEdit;
    // Vibrate
    private CheckBox vibrateFlagCheckBox;
    private LinearLayout vibrateDetailLayout;
    private SeekBar vibrateDelaySeekBar;
    private TextView vibrateDelayTextView;
    private EditText vibratePatternEdit;
    // Sound
    private CheckBox soundFlagCheckBox;
    private RadioButton soundSourceFileRadioButton;
    private RadioButton soundSourceFolderRadioButton;
    private LinearLayout soundFileLayout;
    private TextView soundFileText;
    private String soundFileUriString;
    private LinearLayout soundFolderLayout;
    private TextView soundFolderText;
    private String soundFolderString;
    private LinearLayout soundDetailLayout;
    private SeekBar soundDelaySeekBar;
    private TextView soundDelayTextView;
    private SeekBar fadeInSeekBar;
    private TextView fadeInTextView;
    private SeekBar volumeSeekBar;
    private TextView volumeTextView;

    @Override
    protected void onCreate(Bundle savedInstanceState) {

        super.onCreate(savedInstanceState);
        setAutoHideKeyboard();
        setContentView(R.layout.alarm_info);

        SeekBarChangeListener seekbarChangeListener = new SeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                if (fromUser) exactValues.delete(bar.getId());
                super.onProgressChanged(bar, progress, fromUser);
            }
        };

        nameEdit = (EditText) findViewById(R.id.alarm_name_edit);

        /********
         * Time *
         ********/
        timePicker = findViewById(R.id.alarm_time_picker);
        boolean useWheels = UiSettings.isWheelTime(this);
        int dialStyle = UiSettings.dialStyle(this);
        if (useWheels || dialStyle != 0) {
            LinearLayout parent = findViewById(R.id.key_layout);
            if (useWheels) wheels = new AlarmTimeWheels(this);
            else analog = new AnalogAlarmPicker(this);
            int position = parent.indexOfChild(timePicker);
            parent.removeView(timePicker);
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            params.gravity = android.view.Gravity.CENTER_HORIZONTAL;
            LinearLayout graphic = useWheels ? wheels : analog;
            manual = new ClassicTimeInput(this, graphic, Misc.is24Hour(this));
            parent.addView(graphic, position, params);
            parent.addView(manual, position + 1);
            timePicker = null;
        } else {
            timePicker.setIs24HourView(Misc.is24Hour(this));
            CompactTimeHeader.attach(timePicker);
        }

        // startdate
        startDateTextView = (TextView) findViewById(R.id.alarm_startdate_textview);
        startDateLayout = (LinearLayout) findViewById(R.id.alarm_startdate_layout);
        startDateLayout.setOnClickListener(this);

        // nameEdit
        nameEdit.addTextChangedListener(new LocalTextWatcher(nameEdit));

        // Snooze
        snoozeTextView = (TextView) findViewById(R.id.alarm_snooze_label);
        snoozeSeekBar = (SeekBar) findViewById(R.id.alarm_snooze_seekbar);
        {
            snoozeSeekBar.setMax(Constraints.SNOOZE_PARAMS.getProgressMax());
            snoozeSeekBar.setOnSeekBarChangeListener(seekbarChangeListener);
        }

        // Autostop
        autostopTextView = (TextView) findViewById(R.id.alarm_autostop_label);
        autostopSeekBar = (SeekBar) findViewById(R.id.alarm_autostop_seekbar);
        {
            autostopSeekBar.setMax(Constraints.AUTOSTOP_PARAMS.getProgressMax());
            autostopSeekBar.setOnSeekBarChangeListener(seekbarChangeListener);
        }

        /**********
         * Repeat *
         **********/

        repeatController = new RepeatController(this, savedInstanceState);
        repeatController.repeatNameCategory.setVisibility(View.VISIBLE);

        /*********
         * Voice *
         ********/

        voiceFlagCheckBox = (CheckBox) findViewById(R.id.alarm_voice_flag_checkbox);
        {
            voiceFlagCheckBox.setOnCheckedChangeListener(new CheckedChangeListener());
        }
        voiceDetailLayout = (LinearLayout) findViewById(R.id.alarm_voice_detail_layout);
        voicePatternEdit = (EditText) findViewById(R.id.alarm_voice_pattern_edit);
        {
            voicePatternEdit.addTextChangedListener(new LocalTextWatcher(voicePatternEdit));
        }
        voiceResultEdit = (EditText) findViewById(R.id.alarm_voice_result_edit);

        ((TextView) findViewById(R.id.alarm_voice_tag_help)).setMovementMethod(LinkMovementMethod.getInstance());

        /***********
         * Vibrate *
         **********/

        vibrateFlagCheckBox = (CheckBox) findViewById(R.id.alarm_vibrate_checkbox);
        {
            vibrateFlagCheckBox.setOnCheckedChangeListener(new CheckedChangeListener());
        }

        vibrateDetailLayout = (LinearLayout) findViewById(R.id.alarm_vibrate_layout);

        // delay
        vibrateDelayTextView = (TextView) findViewById(R.id.alarm_vibrate_delay_label);
        vibrateDelaySeekBar = (SeekBar) findViewById(R.id.alarm_vibrate_delay_seekbar);
        {
            vibrateDelaySeekBar.setMax(Constraints.ALERT_DELAY_PARAMS.getProgressMax());
            vibrateDelaySeekBar.setOnSeekBarChangeListener(seekbarChangeListener);
        }

        // parrent
        vibratePatternEdit = (EditText) findViewById(R.id.alarm_vibrate_pattern_edit);
        android.widget.Button rhythm = new android.widget.Button(this);
        rhythm.setText(R.string.rhythm_editor);
        rhythm.setOnClickListener(v -> startActivityForResult(
            com.omrade.alarmin.expressive.ClassicRhythmActivity.intent(this,
                vibratePatternEdit.getText().toString(), strength, ramp), RHYTHM));
        vibrateDetailLayout.addView(rhythm);

        /*********
         * Sound *
         ********/

        soundFlagCheckBox = (CheckBox) findViewById(R.id.alarm_sound_checkbox);
        {
            soundFlagCheckBox.setOnCheckedChangeListener(new CheckedChangeListener());
        }

        soundDetailLayout = (LinearLayout) findViewById(R.id.alarm_sound_layout);

        // soundSource
        soundSourceFileRadioButton =
                (RadioButton) findViewById(R.id.alarm_sound_source_file_radiobutton);
        {
            soundSourceFileRadioButton.setTag(Constraints.SOUND_SOURCE_FILE);
            soundSourceFileRadioButton.setOnCheckedChangeListener(new CheckedChangeListener());
        }
        soundSourceFolderRadioButton =
                (RadioButton) findViewById(R.id.alarm_sound_source_folder_radiobutton);
        {
            soundSourceFolderRadioButton.setTag(Constraints.SOUND_SOURCE_FOLDER);
            soundSourceFolderRadioButton.setOnCheckedChangeListener(new CheckedChangeListener());
        }

        // soundFile
        soundFileLayout = (LinearLayout) findViewById(R.id.alarm_sound_file_layout);
        {
            soundFileLayout.setOnClickListener(this);
        }
        soundFileText = (TextView) findViewById(R.id.alarm_sound_file);

        // soundFolder
        soundFolderLayout = (LinearLayout) findViewById(R.id.alarm_sound_folder_layout);
        {
            soundFolderLayout.setOnClickListener(this);
        }
        soundFolderText = (TextView) findViewById(R.id.alarm_sound_folder);

        // delay
        soundDelayTextView = (TextView) findViewById(R.id.alarm_sound_delay_label);
        soundDelaySeekBar = (SeekBar) findViewById(R.id.alarm_sound_delay_seekbar);
        {
            soundDelaySeekBar.setMax(Constraints.ALERT_DELAY_PARAMS.getProgressMax());
            soundDelaySeekBar.setOnSeekBarChangeListener(seekbarChangeListener);
        }

        // fade
        fadeInTextView = (TextView) findViewById(R.id.alarm_fade_label);
        fadeInSeekBar = (SeekBar) findViewById(R.id.alarm_fade_seekbar);
        {
            fadeInSeekBar.setMax(Constraints.FADE_IN_PARAMS.getProgressMax());
            fadeInSeekBar.setOnSeekBarChangeListener(seekbarChangeListener);

        }

        // volume
        volumeTextView = (TextView) findViewById(R.id.alarm_volume_label);
        volumeSeekBar = (SeekBar) findViewById(R.id.alarm_volume_seekbar);
        {
            volumeSeekBar.setMax(Constraints.VOLUME_PARAMS.getProgressMax());
            volumeSeekBar.setOnSeekBarChangeListener(seekbarChangeListener);
        }

        /********
         * Test *
         *******/
        ((Button) findViewById(R.id.alarm_test_with_sleep_button)).setOnClickListener(this);

        /***********
         * restore *
         ***********/
        if (savedInstanceState != null) {
            if (savedInstanceState.containsKey("pickerMinutes"))
                setPickerMinutes(savedInstanceState.getInt("pickerMinutes"));
            if (analog != null) analog.selectMinutes(savedInstanceState.getBoolean("selectingMinutes"));
            if (manual != null && savedInstanceState.getBoolean("manual")) manual.showInput(false);
            Bundle exact = savedInstanceState.getBundle("exact");
            if (exact != null) for (String id : exact.keySet()) exactValues.put(Integer.parseInt(id), exact.getInt(id));
            actionKind =
                    ActionKind.convertFrom(savedInstanceState
                            .getSerializable(AlarmInfo.ACTION_KIND));
            alarmId = savedInstanceState.getLong(Columns.ID);
            strength = savedInstanceState.getInt("strength");
            ramp = savedInstanceState.getInt("ramp");
            originalPattern = savedInstanceState.getString("originalPattern", "");
            originalStrength = savedInstanceState.getInt("originalStrength");
            originalRamp = savedInstanceState.getInt("originalRamp");
            lockFlag = savedInstanceState.getBoolean(Columns.LOCK_FLAG);
            startDateMillisUTC = savedInstanceState.getLong(Columns.STARTDATE_MILLIS_UTC);
            repeatController.readFromBundle(savedInstanceState);
            soundFileUriString = savedInstanceState.getString(Columns.SOUND_FILE_URI);
            soundFolderString = savedInstanceState.getString(Columns.SOUND_FOLDER);
        } else {

            Intent intent = getIntent();

            actionKind = ActionKind.convertFrom(intent.getSerializableExtra(AlarmInfo.ACTION_KIND));

            AlarmInfo info = (AlarmInfo) (intent.getParcelableExtra(AlarmInfo.INFO_KEY));
            if (info == null)
                info =
                        AlarmInfo.createFor(this, actionKind,
                                intent.getLongExtra(Columns.ID, Constraints.VALUE_INSERT_ID));
            if (info == null)
                throw new NullPointerException("Info is null");

            alarmId = info.getId();
            long patternId = intent.getLongExtra("patternId", alarmId);
            int[] options = com.omrade.alarmin.database.DatabaseSnapshots.vibration(this, patternId);
            strength = options[0];
            ramp = options[1];
            lockFlag = info.getLockFlag();

            // Name
            nameEdit.setText(info.getName());

            // Time
            setPickerMinutes(info.getTimeMinutes());
            setExact(snoozeSeekBar, info.getSnoozeMinutes());
            setExact(autostopSeekBar, info.getAutostopSeconds());

            // Date
            startDateMillisUTC = info.getStartDateMillisUTC();

            // Repeat
            repeatController.readFromData(info.getRepeatData());

            // Voice
            voiceFlagCheckBox.setChecked(info.getVoiceFlag());
            voicePatternEdit.setText(info.getVoiceText(this));

            // Vibrate
            vibrateFlagCheckBox.setChecked(info.getVibrateFlag());
            setExact(vibrateDelaySeekBar, info.getVibrateDelaySeconds());
            vibratePatternEdit.setText(info.getVibratePatternText());
            originalPattern = vibratePatternEdit.getText().toString();
            originalStrength = strength;
            originalRamp = ramp;
            {
                vibratePatternEdit.setHint(Constraints.VIBRATE_PATTERN_TEXT_DEFAULT);
            }
            // Sound
            soundFlagCheckBox.setChecked(info.getSoundFlag());
            setSoundSourceId(info.getSoundSourceId());
            setSoundFileUriString(info.getSoundFileUriString());
            setSoundFolderString(info.getSoundFolder());
            setExact(soundDelaySeekBar, info.getSoundDelaySeconds());
            setExact(fadeInSeekBar, info.getFadeInSeconds());
            setExact(volumeSeekBar, info.getVolumePercent());

        }

        addInput(snoozeSeekBar, snoozeTextView, AlarmInfo.MAX_SNOOZE_MINUTES, Constraints.SNOOZE_PARAMS::convertValueToProgress, Constraints.SNOOZE_PARAMS::convertProgressToValue);
        addInput(autostopSeekBar, autostopTextView, AlarmInfo.MAX_DURATION_SECONDS, Constraints.AUTOSTOP_PARAMS::convertValueToProgress, Constraints.AUTOSTOP_PARAMS::convertProgressToValue);
        addInput(vibrateDelaySeekBar, vibrateDelayTextView, AlarmInfo.MAX_DURATION_SECONDS, Constraints.ALERT_DELAY_PARAMS::convertValueToProgress, Constraints.ALERT_DELAY_PARAMS::convertProgressToValue);
        addInput(soundDelaySeekBar, soundDelayTextView, AlarmInfo.MAX_DURATION_SECONDS, Constraints.ALERT_DELAY_PARAMS::convertValueToProgress, Constraints.ALERT_DELAY_PARAMS::convertProgressToValue);
        addInput(fadeInSeekBar, fadeInTextView, AlarmInfo.MAX_DURATION_SECONDS, Constraints.FADE_IN_PARAMS::convertValueToProgress, Constraints.FADE_IN_PARAMS::convertProgressToValue);
        addInput(volumeSeekBar, volumeTextView, 100, Constraints.VOLUME_PARAMS::convertValueToProgress, Constraints.VOLUME_PARAMS::convertProgressToValue);
        int iconId = ICON_ID;
        if (actionKind == ActionKind.TEMPLATE) {
            iconId = R.drawable.action_template;
            nameEdit.setText(getString(R.string.template));
            ((LinearLayout) findViewById(R.id.key_layout)).setVisibility(View.GONE);
        } else if (lockFlag) {
            iconId = R.drawable.action_lock;
            AppUtils.setEnabledView(findViewById(R.id.main_layout), false);
        }
        displayHomeAsUp(iconId);

        if (Setup.isDebug())
            setTitle(getTitle() + " #" + alarmId);

    }

    // Keep the familiar slider stops, while retaining intermediate values from either editor.
    private final android.util.SparseIntArray exactValues = new android.util.SparseIntArray();
    private final android.util.SparseArray<java.util.function.IntUnaryOperator> presets = new android.util.SparseArray<>();

    private int exact(SeekBar bar) {
        return exactValues.get(bar.getId(), presets.get(bar.getId()).applyAsInt(bar.getProgress()));
    }

    private void setExact(SeekBar bar, int value) {
        exactValues.put(bar.getId(), value);
    }

    private void addInput(SeekBar bar, TextView label, int limit,
                          java.util.function.IntUnaryOperator toSlider,
                          java.util.function.IntUnaryOperator fromSlider) {
        presets.put(bar.getId(), fromSlider);
        int start = exactValues.get(bar.getId(), -1);
        if (start >= 0) bar.setProgress(toSlider.applyAsInt(start));
        label.setCompoundDrawablesRelativeWithIntrinsicBounds(0, 0, android.R.drawable.ic_menu_edit, 0);
        label.setMinHeight(UiSettings.dp(this, 44));
        label.setOnClickListener(v -> {
            EditText input = new EditText(this);
            input.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
            input.setText(Integer.toString(exact(bar)));
            input.selectAll();
            if (bar != volumeSeekBar) {
                input.setSelectAllOnFocus(true);
                input.setOnClickListener(ignored -> input.selectAll());
            }
            boolean ru = "ru".equals(getResources().getConfiguration().getLocales().get(0).getLanguage());
            String unit = bar == volumeSeekBar ? "%" : bar == snoozeSeekBar ? (ru ? "мин" : "min") : (ru ? "с" : "s");
            String range = "0–" + limit + " " + unit;
            android.app.AlertDialog dialog = new android.app.AlertDialog.Builder(this).setTitle(label.getText())
                    .setMessage(range).setView(input).setPositiveButton(android.R.string.ok, null)
                    .setNegativeButton(android.R.string.cancel, null).show();
            dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener(ok -> {
                int value = Misc.parseInt(input.getText().toString(), -1);
                if (value < 0 || value > limit) { input.setError(range); return; }
                setExact(bar, value);
                bar.setProgress(toSlider.applyAsInt(value));
                viewChanged(bar);
                dialog.dismiss();
            });
        });
    }

    public static void show(Context context, ActionKind action, long id) {
        AlarmInfo info = AlarmInfo.createFor(context, action, id);
        if (info == null)
            return;
        Intent intent = new Intent(context, AlarmInfoActivity.class);
        intent.putExtra(AlarmInfo.INFO_KEY, info);
        intent.putExtra(AlarmInfo.ACTION_KIND, action);
        intent.putExtra("patternId", action == ActionKind.ADD ? Constraints.VALUE_TEMPLATE_ID : id);
        context.startActivity(intent);
    }

    private void setPickerMinutes(int minutes) {
        if (analog != null) {
            analog.setTimeMinutes(minutes);
        } else if (wheels != null) {
            wheels.setTimeMinutes(minutes);
        } else {
            timePicker.setHour(minutes / 60);
            timePicker.setMinute(minutes % 60);
        }
    }

    private int pickerMinutes() {
        if (analog != null) return analog.getTimeMinutes();
        return wheels != null ? wheels.getTimeMinutes() : timePicker.getHour() * 60 + timePicker.getMinute();
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        Bundle exact = new Bundle();
        for (int i = 0; i < exactValues.size(); i++) exact.putInt(String.valueOf(exactValues.keyAt(i)), exactValues.valueAt(i));
        outState.putBundle("exact", exact);
        outState.putInt("pickerMinutes", pickerMinutes());
        if (manual != null) outState.putBoolean("manual", manual.getVisibility() == View.VISIBLE);
        if (analog != null) outState.putBoolean("selectingMinutes", analog.selectingMinutes());
        outState.putSerializable(AlarmInfo.ACTION_KIND, actionKind);
        outState.putLong(Columns.ID, alarmId);
        outState.putInt("strength", strength);
        outState.putInt("ramp", ramp);
        outState.putString("originalPattern", originalPattern);
        outState.putInt("originalStrength", originalStrength);
        outState.putInt("originalRamp", originalRamp);
        outState.putBoolean(Columns.LOCK_FLAG, lockFlag);
        outState.putLong(Columns.STARTDATE_MILLIS_UTC, startDateMillisUTC);
        repeatController.writeToBundle(outState);
        outState.putString(Columns.SOUND_FILE_URI, soundFileUriString);
        outState.putString(Columns.SOUND_FOLDER, soundFolderString);
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        getMenuInflater().inflate(R.menu.modal_action_bar, menu);

        menu.findItem(ACTION_PREVIEW).setVisible(true);
        menu.findItem(ACTION_SAVE_AS_TEMPLATE).setVisible(actionKind != ActionKind.TEMPLATE);
        menu.findItem(ACTION_NEGATIVE).setVisible(!lockFlag);
        menu.findItem(ACTION_POSITIVE).setVisible(!lockFlag);
        menu.findItem(ACTION_CLOSE).setVisible(lockFlag);

        return true;
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        switch (item.getItemId()) {
            case ACTION_PREVIEW: {
                if (validRhythm()) AlarmAlertService.startAlertExternal(this, createInfoForTest());
                return true;
            }
            case ACTION_SAVE_AS_TEMPLATE: {
                MessageDialogFragment fragment =
                        MessageDialogFragment.newInstance(getText(R.string.save_as_template_confirm),
                                DialogType.CONFIRMATION);
                fragment.setListener(this);
                fragment.setButton(ButtonKind.POSITIVE, android.R.string.yes);
                fragment.setButton(ButtonKind.NEGATIVE, android.R.string.no);
                fragment.action = ACTION_SAVE_AS_TEMPLATE;
                fragment.show(getFragmentManager());
                return true;
            }
        }
        return super.onOptionsItemSelected(item);
    }

    private void updateDetailLayout(CheckBox flagCheckBox, LinearLayout detailLayout) {
        detailLayout.setVisibility(flagCheckBox.isChecked() ? View.VISIBLE : View.GONE);
        // AppUtils.setEnabledView(detailLayout, !lockFlag && flagCheckBox.isChecked());
    }

    @Override
    protected void viewChanged(View view) {

        if (!canViewChanged)
            return;

        // schedule
        if (view == null || view == startDateLayout) {
            startDateTextView.setText(Misc.getDateText(this,
                    Misc.convertDateMillisUtcToLocal(startDateMillisUTC)));
        }

        // snoozeSeekBar
        if (view == null || view == snoozeSeekBar) {
            int value =
                    exact(snoozeSeekBar);
            String text;
            if (value == Constraints.SNOOZE_OFF)
                text = getString(R.string.alarm_snooze_off);
            else
                text =
                        Misc.distanceMillisToText(this, value * DateUtils.MINUTE_IN_MILLIS,
                                Misc.Period.MINUTE);
            snoozeTextView.setText(getText(R.string.alarm_snooze_label) + ": " + text);
        }

        // autostopSeekBar
        if (view == null || view == autostopSeekBar) {
            int value =
                    exact(autostopSeekBar);
            String text;
            if (value == Constraints.AUTOSTOP_OFF)
                text = getString(R.string.alarm_autostop_off);
            else
                text =
                        Misc.distanceMillisToText(this, value * DateUtils.SECOND_IN_MILLIS,
                                Misc.Period.SECOND);
            autostopTextView.setText(getText(R.string.alarm_autostop_label) + ": " + text);
        }

        repeatController.viewChanged(view);

        if (view == null || view == voiceFlagCheckBox) {
            updateDetailLayout(voiceFlagCheckBox, voiceDetailLayout);
        }

        if (view == null || view == nameEdit || view == voicePatternEdit) {
            voiceResultEdit.setText(AlarmInfo.decodeVoiceText(this, voicePatternEdit.getText(), nameEdit.getText()));
        }

        if (view == null || view == vibrateFlagCheckBox) {
            updateDetailLayout(vibrateFlagCheckBox, vibrateDetailLayout);
        }

        // vibrateDelaySeekBar
        if (view == null || view == vibrateDelaySeekBar) {
            int value =
                    exact(vibrateDelaySeekBar);
            String text;
            if (value == Constraints.ALERT_DELAY_OFF)
                text = getString(R.string.alarm_alert_delay_off);
            else
                text =
                        Misc.distanceMillisToText(this, value * DateUtils.SECOND_IN_MILLIS,
                                Misc.Period.SECOND);
            vibrateDelayTextView.setText(getText(R.string.alarm_alert_delay_label) + ": " + text);
        }

        if (view == null || view == soundFlagCheckBox) {
            updateDetailLayout(soundFlagCheckBox, soundDetailLayout);
        }

        // soundSourceSpinner
        if (view == null || view == soundSourceFileRadioButton
                || view == soundSourceFolderRadioButton) {
            int sourceId = view == null ? getSoundSourceId() : (Integer) view.getTag();
            soundFileLayout.setVisibility(sourceId == Constraints.SOUND_SOURCE_FILE ? View.VISIBLE
                    : View.GONE);
            soundFolderLayout.setVisibility(sourceId == Constraints.SOUND_SOURCE_FOLDER
                    ? View.VISIBLE : View.GONE);
        }

        // soundDelaySeekBar
        if (view == null || view == soundDelaySeekBar) {
            int value =
                    exact(soundDelaySeekBar);
            String text;
            if (value == Constraints.ALERT_DELAY_OFF)
                text = getString(R.string.alarm_alert_delay_off);
            else
                text =
                        Misc.distanceMillisToText(this, value * DateUtils.SECOND_IN_MILLIS,
                                Misc.Period.SECOND);
            soundDelayTextView.setText(getText(R.string.alarm_alert_delay_label) + ": " + text);
        }

        // fadeSeekBar
        if (view == null || view == fadeInSeekBar) {
            int value =
                    exact(fadeInSeekBar);
            String text;
            if (value == Constraints.FADE_IN_OFF)
                text = getString(R.string.alarm_fade_in_no);
            else
                text =
                        Misc.distanceMillisToText(this, value * DateUtils.SECOND_IN_MILLIS,
                                Misc.Period.SECOND);
            fadeInTextView.setText(getText(R.string.alarm_fade_in_label) + ": " + text);
        }

        // volumeSeekBar
        if (view == null || view == volumeSeekBar) {
            int value =
                    exact(volumeSeekBar);
            String text;
            if (value == Constraints.VOLUME_OFF)
                text = getString(R.string.alarm_volume_off);
            else
                text = "" + value + '%';
            volumeTextView.setText(getText(R.string.alarm_volume_label) + ": " + text);
        }

    }

    @Override
    public void onClick(View v) {
        switch (v.getId()) {
            case R.id.alarm_startdate_layout: {
//			showDialog(v.getId());
                CalendarViewFragment fragment = new CalendarViewFragment();
                fragment.setListener(this);
                fragment.setTodayTextId(R.string.today);
                fragment.setDateMillis(Misc.convertDateMillisUtcToLocal(startDateMillisUTC));
                fragment.action = v.getId();
                fragment.show(getFragmentManager());
                break;
            }
            case R.id.alarm_sound_file_layout:
                AlarmSoundDocuments.pickFile(this, getSoundFileUri(), R.string.alarm_sound_file_default_text,
                    R.string.system_sound, R.string.audio_file, R.string.cannot_load_sound_file);
                break;
            case R.id.alarm_sound_folder_layout:
                AlarmSoundDocuments.pickFolder(this, R.string.cannot_load_sound_file);
                break;
            case R.id.alarm_test_with_sleep_button: {
                TestProgressFragment fragment = new TestProgressFragment();
                fragment.show(getFragmentManager());
                break;
            }
        }
    }

    @Override
    public boolean onDialogClick(CustomDialogFragment fragment, int which) {
        if (which == DialogInterface.BUTTON_POSITIVE) {
            switch (fragment.action) {
                case ACTION_SAVE_AS_TEMPLATE: {
                    if (!validRhythm()) return true;
                    AlarmInfo info = createInfo();
                    info.setTemplating(true);
                    info.saveEditor(this, ActionKind.TEMPLATE, strength, ramp);
                    break;
                }
                case R.id.alarm_startdate_layout: {
                    if (!(fragment instanceof CalendarViewFragment))
                        break;
                    startDateMillisUTC = Misc.convertDateMillisLocalToUtc(((CalendarViewFragment) fragment).getDateMillis());
                    viewChanged(startDateLayout);
                    return true;
                }
                case R.id.alarm_sound_folder_layout: {
                    if (!(fragment instanceof FolderDialogFragment))
                        break;
                    setSoundFolderString(((FolderDialogFragment) fragment).getActiveFolder());
                    return true;
                }
            }
        }
        return super.onDialogClick(fragment, which);
    }

    public void onActivityResult(int requestCode, int resultCode, Intent resultData) {

        if (resultCode != Activity.RESULT_OK || resultData == null) {
            return;
        }

        switch (requestCode) {
            case RHYTHM:
                vibratePatternEdit.setText(resultData.getStringExtra("pattern"));
                strength = resultData.getIntExtra("strength", strength);
                ramp = resultData.getIntExtra("ramp", ramp);
                break;
            case AlarmSoundDocuments.PICK_AUDIO_FILE:
            case AlarmSoundDocuments.PICK_AUDIO_TREE:
                Uri grant = AlarmSoundDocuments.persistReadGrant(this, resultData, R.string.cannot_load_sound_file);
                if (grant != null) {
                    if (requestCode == AlarmSoundDocuments.PICK_AUDIO_TREE) setSoundFolderString(grant.toString());
                    else setSoundFileUri(grant);
                }
                break;
            case AlarmSoundDocuments.PICK_SYSTEM_SOUND:
                Uri uri = resultData.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI);
                if (uri != null) setSoundFileUri(uri);
                break;
        }
    }

    private AlarmInfo createInfo() {

        AlarmInfo info = AlarmInfo.createByDefault(this);

        info.setTemplating(actionKind == ActionKind.TEMPLATE);

        info.setId(alarmId);
        info.setStateId(Constraints.STATE_ON);
        info.setName(nameEdit.getText());

        // Time
        info.setTimeMinutes(pickerMinutes());
        info.setSnoozeMinutes(exact(snoozeSeekBar));
        info.setAutostopSeconds(exact(autostopSeekBar));

        // Date
        info.setStartDateMillisUTC(startDateMillisUTC);

        // Repeat
        repeatController.writeToData(info.getRepeatData());

        // Voice
        info.setVoiceFlag(voiceFlagCheckBox.isChecked());
        info.setVoiceText(this, voicePatternEdit.getText());

        // Vibrate
        info.setVibrateFlag(vibrateFlagCheckBox.isChecked());
        info.setVibrateDelaySeconds(exact(vibrateDelaySeekBar));
        info.setVibratePatternText(vibratePatternEdit.getText());
        // Sound
        info.setSoundFlag(soundFlagCheckBox.isChecked());
        info.setSoundSourceId(getSoundSourceId());
        info.setSoundFileUriString(getSoundFileUriString());
        info.setSoundFolder(getSoundFolderString());
        info.setSoundDelaySeconds(exact(soundDelaySeekBar));
        info.setFadeInSeconds(exact(fadeInSeekBar));
        info.setVolumePercent(exact(volumeSeekBar));

        return info;

    }

    private AlarmInfo createInfoForTest() {
        AlarmInfo alarmInfo = createInfo();
        alarmInfo.setTesting(true);
        com.omrade.alarmin.AlarmVibrationPattern.testOptions(strength, ramp);
        return alarmInfo;
    }

    private boolean validRhythm() {
        String text = vibratePatternEdit.getText().toString();
        // Leave unchanged legacy patterns playable when editing unrelated options.
        if (text.equals(originalPattern) && strength == originalStrength && ramp == originalRamp) return true;
        int problem;
        if (AlarmVibrationPattern.validate(text) == null) problem = R.string.invalid_rhythm;
        else if (ramp > 0 && !AlarmVibrationPattern.canRamp(text, ramp)) problem = R.string.invalid_ramp;
        else return true;
        if (vibratePatternEdit.isShown()) {
            vibratePatternEdit.requestFocus();
            vibratePatternEdit.setError(getText(problem));
        } else {
            Toast.makeText(this, problem, Toast.LENGTH_LONG).show();
        }
        return false;
    }

    @Override
    protected boolean save() {
        if (manual != null && !manual.applyInput()) return false;
        if (timePicker != null && !timePicker.validateInput()) return false;
        return validRhythm() && createInfo().saveEditor(this, actionKind, strength, ramp);
    }

    public int getSoundSourceId() {
        if (soundSourceFileRadioButton.isChecked())
            return Constraints.SOUND_SOURCE_FILE;
        else if (soundSourceFolderRadioButton.isChecked())
            return Constraints.SOUND_SOURCE_FOLDER;
        else
            return Constraints.SOUND_SOURCE_DEFAULT;
    }

    public void setSoundSourceId(int id) {
        switch (Constraints.SoundSourceParam.adjustValue(id)) {
            case Constraints.SOUND_SOURCE_FILE:
                soundSourceFileRadioButton.setChecked(true);
                break;
            case Constraints.SOUND_SOURCE_FOLDER:
                soundSourceFolderRadioButton.setChecked(true);
                break;
            default:
                throw new IllegalArgumentException("Unknown soundSourceId: " + id);
        }
    }

    public String getSoundFileUriString() {
        return soundFileUriString;
    }

    public void setSoundFileUriString(String value) {
        setSoundFileUri(value == null ? null : Uri.parse(value));
    }

    public Uri getSoundFileUri() {
        return TextUtils.isEmpty(soundFileUriString) ? null : Uri.parse(soundFileUriString);
    }

    public void setSoundFileUri(Uri uri) {
        String summary;
        if (uri == null) {
            soundFileUriString = null;
            summary = getString(R.string.alarm_sound_file_default_text);
        } else {
            soundFileUriString = uri.toString();
            summary = AlarmSoundDocuments.displayName(this, uri);
            if (TextUtils.isEmpty(summary)) summary = uri.getLastPathSegment();
        }
        soundFileText.setText(summary);
    }

    public String getSoundFolderString() {
        return soundFolderString;
    }

    public void setSoundFolderString(String value) {
        soundFolderString = value;
        if (value == null) {
            soundFolderText.setText(getString(R.string.alarm_sound_folder_default_text));
        } else {
            soundFolderText.setText(value);
        }
    }

    /*
     * LocalTextWatcher
     */
    class LocalTextWatcher implements TextWatcher {

        private final EditText editText;

        LocalTextWatcher(EditText editText) {
            this.editText = editText;
        }

        @Override
        public void beforeTextChanged(CharSequence s, int start, int count, int after) {
        }

        @Override
        public void onTextChanged(CharSequence s, int start, int before, int count) {
        }

        @Override
        public void afterTextChanged(Editable s) {
            viewChanged(editText);
        }
    }

    /*
     * CheckedChangeListener
     */
    class CheckedChangeListener implements CompoundButton.OnCheckedChangeListener {
        @Override
        public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
            if (Log.LOGD)
                Log.d(getClass(), "CheckedChangeListener", "isChecked=" + isChecked
                        + ", button.isChecked()=" + buttonView.isChecked());
            switch (buttonView.getId()) {
                case R.id.alarm_voice_flag_checkbox:
                case R.id.alarm_sound_checkbox:
                case R.id.alarm_vibrate_checkbox:
                    viewChanged(buttonView);
                    break;
                case R.id.alarm_sound_source_file_radiobutton:
                case R.id.alarm_sound_source_folder_radiobutton:
                    if (isChecked)
                        viewChanged(buttonView);
                    break;
            }
        }
    }

    /*
     * TestProgressFragment
     */
    public static class TestProgressFragment extends CustomDialogFragment {

        static final int TEST_DIALOG_START = 1;
        static final int TEST_DIALOG_STOP = 2;
        static final int TEST_DIALOG_CHECK = 3;

        static final int ALERT_IB_SECONDS = 20;

        @Override
        public Dialog onCreateDialog(Bundle savedInstanceState) {
            ProgressDialog dialog = new ProgressDialog(getActivity());
            dialog.setProgressStyle(ProgressDialog.STYLE_SPINNER);
            dialog.setMessage(getString(R.string.alarm_press_lock_key_after_fmt, ALERT_IB_SECONDS));
            dialog.setIndeterminate(true);
            dialog.setCancelable(false);
            dialog.setCanceledOnTouchOutside(false);
            dialog.setButton(DialogInterface.BUTTON_NEGATIVE, getText(android.R.string.cancel),
                    new DialogInterface.OnClickListener() {
                        public void onClick(DialogInterface dialog, int whichButton) {
                            dialog.dismiss();
                        }
                    });
            return dialog;
        }

        @Override
        public void onResume() {
            super.onResume();
            if (Log.LOGD)
                Log.d(getClass(), "onResume");
        }

        @Override
        public void onPause() {
            super.onPause();
            if (Log.LOGD)
                Log.d(getClass(), "onPause");
        }

    }

}
