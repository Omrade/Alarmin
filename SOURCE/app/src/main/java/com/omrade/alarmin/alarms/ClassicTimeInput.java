package com.omrade.alarmin.alarms;

import android.content.Context;
import android.content.res.ColorStateList;
import android.text.InputFilter;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.ToggleButton;

import com.omrade.alarmin.R;
import com.omrade.alarmin.UiSettings;
import java.text.DateFormatSymbols;
import java.text.NumberFormat;

/** Inline keyboard for the Classic controls without Android's own text mode. */
final class ClassicTimeInput extends LinearLayout {
    private final EditText hour, minute;
    private final ToggleButton period;
    private final View graphic;
    private final NumberFormat two;

    ClassicTimeInput(Context context, LinearLayout graphic, boolean full) {
        super(context);
        this.graphic = graphic;
        setGravity(Gravity.CENTER);
        setLayoutDirection(LAYOUT_DIRECTION_LTR);
        setVisibility(GONE);
        var locale = getResources().getConfiguration().getLocales().get(0);
        two = NumberFormat.getIntegerInstance(locale);
        two.setMinimumIntegerDigits(2);
        hour = field(R.id.manual_hour, R.string.hours, EditorInfo.IME_ACTION_NEXT);
        minute = field(R.id.manual_minute, R.string.minutes, EditorInfo.IME_ACTION_DONE);
        var open = icon(R.drawable.ex_symbol_keyboard, R.string.alarm_type_time);
        boolean dial = graphic instanceof AnalogAlarmPicker;
        LinearLayout fields = this, controls = this;
        if (graphic instanceof AnalogAlarmPicker analog) {
            analog.addKeyboardButton(open);
        } else {
            ((AlarmTimeWheels)graphic).addKeyboardButton(open);
            // Keep the numeric fields on the same axis when switching to and from wheels.
            setOrientation(VERTICAL);
            fields = centeredRow(context);
            controls = centeredRow(context);
        }
        open.setOnClickListener(v -> showInput(true));
        var back = icon(dial ? R.drawable.ex_symbol_alarm : R.drawable.ex_symbol_wheels,
                dial ? R.string.time_picker_dial : R.string.time_picker_wheel);
        back.setOnClickListener(v -> {
            if (!applyInput()) return;
            context.getSystemService(InputMethodManager.class).hideSoftInputFromWindow(getWindowToken(), 0);
            setVisibility(GONE);
            graphic.setVisibility(VISIBLE);
        });
        controls.addView(back);
        fields.addView(hour);
        TextView colon = new TextView(context);
        colon.setText(R.string.analog_colon);
        colon.setTextSize(26);
        fields.addView(colon);
        fields.addView(minute);
        if (full) period = null;
        else {
            period = new ToggleButton(context);
            period.setId(R.id.manual_period);
            var names = DateFormatSymbols.getInstance(locale).getAmPmStrings();
            period.setTextOff(names[0]);
            period.setTextOn(names[1]);
            period.setChecked(false);
            period.setMinWidth(dp(48));
            period.setMinimumWidth(dp(48));
            controls.addView(period, new LayoutParams(LayoutParams.WRAP_CONTENT, dp(52)));
        }
    }

    private LinearLayout centeredRow(Context context) {
        var row = new LinearLayout(context);
        row.setGravity(Gravity.CENTER);
        row.setBaselineAligned(false);
        addView(row, LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        return row;
    }

    private int dp(int value) { return UiSettings.dp(getContext(), value); }

    private EditText field(int id, int label, int action) {
        EditText text = new EditText(getContext());
        text.setId(id);
        text.setContentDescription(getResources().getString(label));
        text.setInputType(InputType.TYPE_CLASS_NUMBER);
        text.setImeOptions(action | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        text.setFilters(new InputFilter[]{new InputFilter.LengthFilter(2)});
        text.setSelectAllOnFocus(true);
        text.setGravity(Gravity.CENTER);
        text.setTextSize(26);
        text.setLayoutParams(new LayoutParams(dp(64), dp(64)));
        return text;
    }

    private ImageButton icon(int drawable, int label) {
        var button = new ImageButton(getContext(), null, android.R.attr.actionButtonStyle);
        button.setLayoutParams(new LayoutParams(dp(48), dp(48)));
        button.setContentDescription(getResources().getString(label));
        button.setImageResource(drawable);
        button.setImageTintList(ColorStateList.valueOf(hour.getCurrentTextColor()));
        return button;
    }

    void showInput(boolean focus) {
        int value = graphic instanceof AnalogAlarmPicker dial ? dial.getTimeMinutes()
                : ((AlarmTimeWheels)graphic).getTimeMinutes();
        if (period != null) period.setChecked(value >= 720);
        hour.setText(two.format(period == null ? value / 60 : (value / 60 + 11) % 12 + 1));
        minute.setText(two.format(value % 60));
        graphic.setVisibility(GONE);
        setVisibility(VISIBLE);
        if (focus) {
            hour.requestFocus();
            hour.selectAll();
            hour.post(() -> {
                if (hour.isShown() && hour.hasFocus())
                    getContext().getSystemService(InputMethodManager.class).showSoftInput(hour, 0);
            });
        }
    }

    private int number(EditText text, int min, int max) {
        String input = text.getText().toString();
        int n;
        try { n = Integer.parseInt(input); }
        catch (NumberFormatException ignored) { n = -1; }
        if (n >= min && n <= max) return n;
        text.setError(two.format(min) + "–" + two.format(max));
        text.requestFocus();
        return -1;
    }

    boolean applyInput() {
        if (getVisibility() != VISIBLE) return true;
        int h = period == null ? number(hour, 0, 23) : number(hour, 1, 12);
        if (h < 0) return false;
        int m = number(minute, 0, 59);
        if (m < 0) return false;
        if (period != null) h = h % 12 + (period.isChecked() ? 12 : 0);
        if (graphic instanceof AnalogAlarmPicker dial) dial.setTimeMinutes(h * 60 + m);
        else ((AlarmTimeWheels)graphic).setTimeMinutes(h * 60 + m);
        return true;
    }
}
