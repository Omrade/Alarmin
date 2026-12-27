package com.gmail.sikambr.alarmius.alarms;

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
import com.gmail.sikambr.alarmius.CustomInfo.ActionKind;
import com.gmail.sikambr.alarmius.*;
import com.gmail.sikambr.alarmius.tables.Tables;
import com.gmail.sikambr.alib.*;
import com.gmail.sikambr.alib.MessageDialogFragment.ButtonKind;
import com.gmail.sikambr.alib.MessageDialogFragment.DialogType;

public class AlarmInfoActivity extends CustomPreferencesActivity implements View.OnClickListener,
        Tables.Alarms {

    private final static int ICON_ID = R.drawable.action_alarm;

    private ActionKind actionKind;
    private long alarmId;
    private boolean lockFlag;
    private TimePicker timePicker;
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

        SeekBarChangeListener seekbarChangeListener = new SeekBarChangeListener();

        nameEdit = (EditText) findViewById(R.id.alarm_name_edit);

        /********
         * Time *
         ********/
        timePicker = (TimePicker) findViewById(R.id.alarm_time_picker);
        {
            timePicker.setIs24HourView(Misc.is24Hour(this));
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
            actionKind =
                    ActionKind.convertFrom(savedInstanceState
                            .getSerializable(AlarmInfo.ACTION_KIND));
            alarmId = savedInstanceState.getLong(Columns.ID);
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
            lockFlag = info.getLockFlag();

            // Name
            nameEdit.setText(info.getName());

            // Time
            timePicker.setCurrentHour(info.getHour());
            timePicker.setCurrentMinute(info.getMinute());
            snoozeSeekBar.setProgress(Constraints.SNOOZE_PARAMS.convertValueToProgress(info
                    .getSnoozeMinutes()));
            autostopSeekBar.setProgress(Constraints.AUTOSTOP_PARAMS.convertValueToProgress(info
                    .getAutostopSeconds()));

            // Date
            startDateMillisUTC = info.getStartDateMillisUTC();

            // Repeat
            repeatController.readFromData(info.getRepeatData());

            // Voice
            voiceFlagCheckBox.setChecked(info.getVoiceFlag());
            voicePatternEdit.setText(info.getVoiceText(this));

            // Vibrate
            vibrateFlagCheckBox.setChecked(info.getVibrateFlag());
            vibrateDelaySeekBar.setProgress(Constraints.ALERT_DELAY_PARAMS
                    .convertValueToProgress(info.getVibrateDelaySeconds()));
            vibratePatternEdit.setText(info.getVibratePatternText());
            {
                vibratePatternEdit.setHint(Constraints.VIBRATE_PATTERN_TEXT_DEFAULT);
            }
            // Sound
            soundFlagCheckBox.setChecked(info.getSoundFlag());
            setSoundSourceId(info.getSoundSourceId());
            setSoundFileUriString(info.getSoundFileUriString());
            setSoundFolderString(info.getSoundFolder());
            soundDelaySeekBar.setProgress(Constraints.ALERT_DELAY_PARAMS
                    .convertValueToProgress(info.getSoundDelaySeconds()));
            fadeInSeekBar.setProgress(Constraints.FADE_IN_PARAMS.convertValueToProgress(info
                    .getFadeInSeconds()));
            volumeSeekBar.setProgress(Constraints.VOLUME_PARAMS.convertValueToProgress(info
                    .getVolumePercent()));

        }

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

    public static void show(Context context, ActionKind action, long id) {
        AlarmInfo info = AlarmInfo.createFor(context, action, id);
        if (info == null)
            return;
        Intent intent = new Intent(context, AlarmInfoActivity.class);
        intent.putExtra(AlarmInfo.INFO_KEY, info);
        intent.putExtra(AlarmInfo.ACTION_KIND, action);
        context.startActivity(intent);
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putSerializable(AlarmInfo.ACTION_KIND, actionKind);
        outState.putLong(Columns.ID, alarmId);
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
                AlarmAlertService.startAlertExternal(this, createInfoForTest());
                return true;
            }
            case ACTION_SAVE_AS_TEMPLATE: {
                MessageDialogFragment fragment =
                        new MessageDialogFragment(getText(R.string.save_as_template_confirm),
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
                    Constraints.SNOOZE_PARAMS.convertProgressToValue(snoozeSeekBar.getProgress());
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
                    Constraints.AUTOSTOP_PARAMS.convertProgressToValue(autostopSeekBar
                            .getProgress());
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
                    Constraints.ALERT_DELAY_PARAMS.convertProgressToValue(vibrateDelaySeekBar
                            .getProgress());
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
                    Constraints.ALERT_DELAY_PARAMS.convertProgressToValue(soundDelaySeekBar
                            .getProgress());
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
                    Constraints.FADE_IN_PARAMS.convertProgressToValue(fadeInSeekBar.getProgress());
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
                    Constraints.VOLUME_PARAMS.convertProgressToValue(volumeSeekBar.getProgress());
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
            case R.id.alarm_sound_file_layout: {
                final boolean SHOW_DEFAULT = true;
                final boolean SHOW_SILENT = false;
                final int RINGTONE_TYPE = RingtoneManager.TYPE_ALARM;

                Uri uri = FileUtils.adjustFileUri(this, getSoundFileUri());
                if (uri == null)
                    uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM);
                else {

                }

                Intent intent = new Intent(RingtoneManager.ACTION_RINGTONE_PICKER);
                // Params
                intent.putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, uri);
                intent.putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, SHOW_DEFAULT);
                if (SHOW_DEFAULT) {
                    intent.putExtra(RingtoneManager.EXTRA_RINGTONE_DEFAULT_URI,
                            RingtoneManager.getDefaultUri(RINGTONE_TYPE));
                }
                intent.putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, SHOW_SILENT);
                intent.putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RINGTONE_TYPE);
                // intent.putExtra(RingtoneManager.EXTRA_RINGTONE_TITLE,
                // getString(R.string.alarm_sound_file_label));
                // go!
                startActivityForResult(intent, R.id.alarm_sound_file_layout);
                break;
            }
            case R.id.alarm_sound_folder_layout: {
                FolderDialogFragment fragment = new FolderDialogFragment();
                fragment.setListener(this);
                fragment.setActiveFolder(FileUtils.adjustFilePath(this, getSoundFolderString()));
                fragment.action = v.getId();
                fragment.show(getFragmentManager());
                break;
            }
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
                    AlarmInfo info = createInfo();
                    info.setTemplating(true);
                    info.saveFromUI(this);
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
            case R.id.alarm_sound_file_layout: {
                Uri uri = resultData.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI);
                if (uri != null) {
                    if (uri.equals(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)))
                        uri = null;
                    else if (uri.toString().startsWith(
                            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI.toString())) {
                        final String[] COLUMNS = {MediaStore.MediaColumns.DATA};
                        try {
                            Cursor cursor =
                                    getContentResolver().query(uri, COLUMNS, null, null, null);
                            if (cursor != null) {
                                try {
                                    if (cursor.moveToFirst())
                                        uri = FileUtils.getValidFileUri(this, cursor.getString(0));
                                } finally {
                                    cursor.close();
                                }
                            }
                        } catch (Exception e) {
                        }
                    }
                } else if (Setup.isDebug()) {
                    QuickToast.show(this, "URI is null");
                }
                setSoundFileUri(uri);
                break;
            }
        }
    }

    private AlarmInfo createInfo() {

        AlarmInfo info = AlarmInfo.createByDefault(this);

        info.setTemplating(actionKind == ActionKind.TEMPLATE);

        info.setId(alarmId);
        info.setStateId(Constraints.STATE_ON);
        info.setName(nameEdit.getText());

        // Time
        info.setTime(timePicker.getCurrentHour(), timePicker.getCurrentMinute());
        info.setSnoozeMinutes(Constraints.SNOOZE_PARAMS.convertProgressToValue(snoozeSeekBar
                .getProgress()));
        info.setAutostopSeconds(Constraints.AUTOSTOP_PARAMS.convertProgressToValue(autostopSeekBar
                .getProgress()));

        // Date
        info.setStartDateMillisUTC(startDateMillisUTC);

        // Repeat
        repeatController.writeToData(info.getRepeatData());

        // Voice
        info.setVoiceFlag(voiceFlagCheckBox.isChecked());
        info.setVoiceText(this, voicePatternEdit.getText());

        // Vibrate
        info.setVibrateFlag(vibrateFlagCheckBox.isChecked());
        info.setVibrateDelaySeconds(Constraints.ALERT_DELAY_PARAMS
                .convertProgressToValue(vibrateDelaySeekBar.getProgress()));
        info.setVibratePatternText(vibratePatternEdit.getText());
        // Sound
        info.setSoundFlag(soundFlagCheckBox.isChecked());
        info.setSoundSourceId(getSoundSourceId());
        info.setSoundFileUriString(getSoundFileUriString());
        info.setSoundFolder(getSoundFolderString());
        info.setSoundDelaySeconds(Constraints.ALERT_DELAY_PARAMS
                .convertProgressToValue(soundDelaySeekBar.getProgress()));
        info.setFadeInSeconds(Constraints.FADE_IN_PARAMS.convertProgressToValue(fadeInSeekBar
                .getProgress()));
        info.setVolumePercent(Constraints.VOLUME_PARAMS.convertProgressToValue(volumeSeekBar
                .getProgress()));

        return info;

    }

    private AlarmInfo createInfoForTest() {
        AlarmInfo alarmInfo = createInfo();
        alarmInfo.setTesting(true);
        return alarmInfo;
    }

    @Override
    protected boolean save() {
        return createInfo().saveFromUI(this);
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
            Ringtone ringtone = RingtoneManager.getRingtone(this, uri);
            if (ringtone != null) {
                summary = ringtone.getTitle(this);
                if (Setup.isDebug() || !soundFileUriString.contains(summary))
                    summary += '\n' + soundFileUriString + '\n';
                else
                    summary = soundFileUriString;
            } else {
                summary = getString(R.string.file_not_found) + '\n' + soundFileUriString;
            }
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
