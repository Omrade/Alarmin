package com.omrade.alarmin.alarms;

import java.io.File;

import android.content.Context;
import android.database.Cursor;
import android.graphics.PorterDuff;
import android.media.Ringtone;
import android.media.RingtoneManager;
import android.net.Uri;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.View.OnClickListener;
import android.widget.ImageView;
import android.widget.ResourceCursorAdapter;
import android.widget.TextView;

import com.omrade.alarmin.Log;
import com.omrade.alarmin.Misc;
import com.omrade.alarmin.R;
import com.omrade.alarmin.RepeatData;
import com.omrade.alarmin.Setup;
import com.omrade.alarmin.UserLog;
import com.omrade.alarmin.tables.Tables;

public class AlarmCursorAdapter extends ResourceCursorAdapter implements OnClickListener,
        Tables.Alarms {

    private final static int LIST_ITEM_RESOURCE = R.layout.alarm_list_item;

    private long currentDateMillis;

    private final int textColorPrimary;
    private final int textColorSecondary;

    private final StringBuilder extraInfoBuffer = new StringBuilder();
    private final RepeatData.ExtraInfoColumns extraInfoRepeatColumns =
            new RepeatData.ExtraInfoColumns(ColumnEnum.REPEAT_ID.columnIndex,
                    ColumnEnum.EVERYWEEK_EXCLUDE_MASK.columnIndex,
                    ColumnEnum.EVERYMONTH_INCLUDE_MASK.columnIndex,
                    ColumnEnum.SCHEDULE_WORKDAYS.columnIndex,
                    ColumnEnum.SCHEDULE_HOLIDAYS.columnIndex);

    public AlarmCursorAdapter(Context context) {
        super(context, LIST_ITEM_RESOURCE, null, true);

        TypedValue typedValue = new TypedValue();
        // get textColorPrimary
        context.getTheme().resolveAttribute(android.R.attr.textColorPrimary, typedValue, true);
        textColorPrimary = context.getResources().getColor(typedValue.resourceId);
        // get textColorSecondary
        context.getTheme().resolveAttribute(android.R.attr.textColorSecondary, typedValue, true);
        textColorSecondary = context.getResources().getColor(typedValue.resourceId);

    }

    @Override
    public Cursor swapCursor(Cursor newCursor) {
        currentDateMillis = Misc.currentDateMillis();
        if (Log.LOGD)
            Log.d(getClass(), "swapCursor");
        return super.swapCursor(newCursor);
    }

    @Override
    public void bindView(View parent, Context context, Cursor cursor) {

        android.content.SharedPreferences prefs = com.omrade.alarmin.database.DatabaseSnapshots.notificationPreferences(context);
        int density = prefs.getInt("interface_density", 0);
        int inset = com.omrade.alarmin.UiSettings.dp(context, density == 2 ? 0 : density == 1 ? 3 : 6);
        parent.setPadding(parent.getPaddingLeft(), inset, parent.getPaddingRight(), inset);
        int stateId = cursor.getInt(ColumnEnum.STATE_ID.columnIndex);
        boolean lockFlag = Misc.intToBool(cursor.getInt(ColumnEnum.LOCK_FLAG.columnIndex));
        int repeatId = cursor.getInt(ColumnEnum.REPEAT_ID.columnIndex);
        long alertMillis = cursor.getLong(ColumnEnum.NEXT_MILLIS.columnIndex);
        boolean vibrateFlag = Misc.intToBool(cursor.getInt(ColumnEnum.VIBRATE_FLAG.columnIndex));
        boolean soundFlag = Misc.intToBool(cursor.getInt(ColumnEnum.SOUND_FLAG.columnIndex));
        int timeMinutes = cursor.getInt(ColumnEnum.TIME_MINUTES.columnIndex);
        int volumePercent = cursor.getInt(ColumnEnum.VOLUME_PERCENT.columnIndex);

        Constraints.StateParam stateParam = Constraints.StateParam.getParam(stateId);

        int timeColor = textColorSecondary;
        if (stateParam.isActive()) {
            switch (Misc.getBetweenDays(currentDateMillis, alertMillis)) {
                case Misc.DAYS_TODAY:
                    timeColor = stateParam.color;
                    break;
                case Misc.DAYS_TOMORROW:
                    timeColor = textColorPrimary;
                    break;
            }
        }

        final int[] LIST_ITEM_IDENTS =
                {R.id.id_textview, R.id.state_layout, R.id.state_image, R.id.lock_image, R.id.disposable_image,
                        R.id.sound_off_image, R.id.vibrate_off_image, R.id.name_textview,
                        R.id.time_textview, R.id.ampm_textview, R.id.date_textview,
                        R.id.extra_textview};

        for (int resId : LIST_ITEM_IDENTS) {

            View view = parent.findViewById(resId);

            switch (resId) {
                case R.id.id_textview: {
                    if (Setup.isDebug() || UserLog.isEnabled()) {
                        ((TextView) view).setText('#' + cursor.getString(ColumnEnum.ID.columnIndex));
                        view.setVisibility(View.VISIBLE);
                    } else
                        view.setVisibility(View.GONE);
                    break;
                }
                case R.id.name_textview: {
                    String name = cursor.getString(ColumnEnum.NAME.columnIndex);
                    ((TextView) view).setText(name);
                    // view.setVisibility(!TextUtils.isEmpty(name)
                    // ? View.VISIBLE
                    // : View.INVISIBLE);
                    break;
                }
                case R.id.state_layout: {
                    view.setTag(!lockFlag ? cursor.getPosition() : -1);
                    view.setOnClickListener(this);
                    break;
                }
                case R.id.state_image: {
                    ImageView image = (ImageView) view;
                    image.setImageDrawable(context.getResources().getDrawable(stateParam.drawableId));

                    if (stateParam.color == 0)
                        image.clearColorFilter();
                    else
                        image.setColorFilter(stateParam.color, PorterDuff.Mode.MULTIPLY);
                    break;
                }
                case R.id.lock_image: {
                    view.setVisibility(lockFlag ? View.VISIBLE : View.GONE);
                    break;
                }
                case R.id.disposable_image: {
                    view.setVisibility(repeatId == RepeatData.Constraints.REPEAT_DISPOSABLE ? View.VISIBLE : View.GONE);
                    break;
                }
                case R.id.sound_off_image: {
                    if (soundFlag && volumePercent != Constraints.VOLUME_OFF)
                        view.setVisibility(View.GONE);
                    else
                        view.setVisibility(View.VISIBLE);
                    break;
                }
                case R.id.vibrate_off_image: {
                    if (vibrateFlag)
                        view.setVisibility(View.GONE);
                    else
                        view.setVisibility(View.VISIBLE);
                    break;
                }
                case R.id.time_textview: {
                    TextView textView = (TextView) view;
                    String text =
                            stateParam.getMinutesText(context, timeMinutes, alertMillis,
                                    Misc.MINUTES_TEXT_MASK_TIME);
                    textView.setText(text);
                    break;
                }
                case R.id.ampm_textview: {
                    TextView textView = (TextView) view;
                    String text =
                            stateParam.getMinutesText(context, timeMinutes, alertMillis,
                                    Misc.MINUTES_TEXT_MASK_AMPM);
                    textView.setText(text);
                    break;
                }
                case R.id.date_textview: {
                    TextView textView = (TextView) view;
                    if (!stateParam.isActive())
                        textView.setVisibility(View.GONE);
                    else {
                        String label = Misc.getFriendlyDateText(context, alertMillis, currentDateMillis);
                        if (prefs.getBoolean("alarm_card_countdown", false)) {
                            String remaining = com.omrade.alarmin.expressive.AlarmCountdownKt.alarmCountdown(
                                    context, alertMillis, System.currentTimeMillis(), true);
                            if (remaining != null) label += "  ·  " + remaining;
                        }
                        textView.setText(label);
                        textView.setTextColor(timeColor);
                        textView.setVisibility(View.VISIBLE);
                    }
                    break;
                }
                case R.id.extra_textview: {

                    TextView textView = (TextView) view;
                    extraInfoBuffer.setLength(0);

                    RepeatData.addExtraInfo(context, extraInfoBuffer, cursor, extraInfoRepeatColumns);

                    // AlertMask
                /*if (soundFlag && volumePercent != Constraints.VOLUME_OFF) {

					if (volumePercent <= 50)
						extraInfoBuffer.append(context.getText(R.string.alarm_volume_label) + ": "
								+ volumePercent + '%' + Misc.EXTRA_TEXT_DELIM);

					switch (cursor.getInt(ColumnEnum.SOUND_SOURCE_ID.columnIndex)) {
					case Constraints.SOUND_SOURCE_FILE: {
						String text = cursor.getString(ColumnEnum.SOUND_FILE_URI.columnIndex);
						if (TextUtils.isEmpty(text))
							break;
						Uri uri = Uri.parse(text);
						if (uri == null) {
							extraInfoBuffer.append(context.getText(R.string.file_not_found));
							extraInfoBuffer.append(Misc.EXTRA_TEXT_DELIM);
							break;
						}
						Ringtone ringtone = RingtoneManager.getRingtone(context, uri);
						if (ringtone != null) {
							extraInfoBuffer.append(ringtone.getTitle(context));
							extraInfoBuffer.append(Misc.EXTRA_TEXT_DELIM);
						} else {
							extraInfoBuffer.append(context.getText(R.string.file_not_found));
							extraInfoBuffer.append(Misc.EXTRA_TEXT_DELIM);
						}
						break;
					}
					case Constraints.SOUND_SOURCE_FOLDER: {
						String text = cursor.getString(ColumnEnum.SOUND_FOLDER.columnIndex);
						if (TextUtils.isEmpty(text))
							break;
						int separatorIndex = text.lastIndexOf(File.separator);
						extraInfoBuffer.append((separatorIndex < 0) ? text : text.substring(
								separatorIndex, text.length()));
						extraInfoBuffer.append(Misc.EXTRA_TEXT_DELIM);
						break;
					}
					}
				}*/

                    if (extraInfoBuffer.length() >= Misc.EXTRA_TEXT_DELIM.length())
                        extraInfoBuffer.setLength(extraInfoBuffer.length()
                                - Misc.EXTRA_TEXT_DELIM.length());

                    if (extraInfoBuffer.length() > 0) {
                        textView.setText(extraInfoBuffer.toString());
                        textView.setVisibility(View.VISIBLE);
                    } else {
                        textView.setVisibility(View.GONE);
                    }

                    break;
                }
            }
        }
    }

    @Override
    public void onClick(View v) {

        if (v.getId() != R.id.state_layout)
            return;

        Context context = v.getContext();
        if (context == null)
            return;

        int position = (Integer) v.getTag();
        if (position < 0) {
            Misc.shakeView(v);
            return;
        }

        AlarmInfo info = AlarmInfo.createById(context, getItemId(position));
        if (info == null || info.getLockFlag())
            return;
        v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
        info.toggleState();
        info.saveFromUI(context);

    }
}
