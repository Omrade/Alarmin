package com.omrade.alarmin.alarms;

import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.TypedArray;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.NumberPicker;
import android.widget.Scroller;
import android.widget.TextView;

import com.omrade.alarmin.R;
import com.omrade.alarmin.UiSettings;

import java.text.DateFormatSymbols;
import java.text.NumberFormat;
import java.util.Locale;
import java.util.function.IntConsumer;

/** Independent cyclic columns. Both editors read the nearest visible row, never a future fling target. */
public final class AlarmTimeWheels extends LinearLayout {
    private final boolean full, modern, mechanical;
    private final int selected, secondary, highlight, row;
    private final DrumFace.Palette drumPalette;
    private final Column hours, minutes;
    private final Button period;
    private final String[] periods;
    private IntConsumer listener;
    private final LinearLayout controls;

    public AlarmTimeWheels(Context context) {
        this(context, android.text.format.DateFormat.is24HourFormat(context));
    }

    public AlarmTimeWheels(Context context, boolean full) {
        this(context, full, false, 0, 0, 0);
    }

    /** The Compose dialog supplies colors from its active (possibly dynamic) scheme. */
    public AlarmTimeWheels(Context context, boolean full, int selected, int secondary, int highlight) {
        this(context, full, true, selected, secondary, highlight);
    }

    private AlarmTimeWheels(Context context, boolean full, boolean modern, int selected, int secondary, int highlight) {
        super(context);
        this.full = full;
        this.modern = modern;
        int surfaceColor = highlight;
        if (!modern) {
            TypedArray colors = context.obtainStyledAttributes(new int[] {
                    android.R.attr.textColorPrimary, android.R.attr.textColorSecondary, android.R.attr.colorAccent,
                    android.R.attr.colorBackground
            });
            selected = colors.getColor(0, 0xff202124);
            secondary = colors.getColor(1, selected);
            highlight = colors.getColor(2, selected);
            surfaceColor = colors.getColor(3, Color.WHITE);
            colors.recycle();
        }
        this.selected = selected;
        this.secondary = secondary;
        this.highlight = highlight;
        mechanical = UiSettings.wheelStyle(context) == 1;
        drumPalette = mechanical ? new DrumFace.Palette(modern,
                UiSettings.darkComponent(context, true, Color.luminance(surfaceColor) < .3f),
                highlight, selected) : null;
        row = dp(mechanical ? 40 : modern ? 58 : 54);
        setOrientation(modern ? HORIZONTAL : VERTICAL);
        setGravity(Gravity.CENTER);
        setBaselineAligned(false);
        setLayoutDirection(LAYOUT_DIRECTION_LTR);
        Locale locale = getResources().getConfiguration().getLocales().get(0);
        periods = DateFormatSymbols.getInstance(locale).getAmPmStrings();
        hours = new Column(context, true, locale);
        minutes = new Column(context, false, locale);
        // Classic centers the pair as a unit. Neither the keyboard nor a localized
        // AM/PM label participates in the horizontal measurement of the columns.
        LinearLayout pair = this;
        if (modern) {
            controls = this;
        } else {
            pair = new LinearLayout(context);
            pair.setBaselineAligned(false);
            pair.setGravity(Gravity.CENTER);
            addView(pair, LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
            controls = new LinearLayout(context);
            controls.setGravity(Gravity.CENTER);
            controls.setBaselineAligned(false);
            addView(controls, LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        }
        if (mechanical) {
            LinearLayout frame = new LinearLayout(context);
            int inset = dp(modern ? 5 : 3);
            frame.setBackground(drumPalette.housing(dp(modern ? 22 : 3), dp(1)));
            frame.setPadding(inset, inset, inset, inset);
            frame.setClipToOutline(true);
            frame.setBaselineAligned(false);
            int height = Math.round(4.25f * row);
            frame.addView(hours, new LayoutParams(0, height, 1));
            LayoutParams right = new LayoutParams(0, height, 1);
            right.leftMargin = dp(modern ? 5 : 4);
            frame.addView(minutes, right);
            pair.addView(frame, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1));
        } else {
            pair.addView(hours, new LayoutParams(0, 3 * row, 1));
            TextView colon = new TextView(context);
            colon.setId(R.id.alarm_wheel_colon);
            colon.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            colon.setText(":");
            colon.setGravity(Gravity.CENTER);
            colon.setTextSize(modern ? 32 : 28);
            colon.setTextColor(secondary);
            pair.addView(colon, new LayoutParams(dp(24), row));
            pair.addView(minutes, new LayoutParams(0, 3 * row, 1));
        }
        if (full) {
            period = null;
        } else {
            period = new Button(context);
            period.setId(R.id.alarm_wheel_period);
            period.setMinWidth(dp(48));
            period.setMinimumWidth(dp(48));
            period.setPadding(dp(6), 0, dp(6), 0);
            if (modern) {
                GradientDrawable background = new GradientDrawable();
                background.setColor(highlight);
                background.setCornerRadius(dp(24));
                period.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33777777), background, null));
                period.setTextColor(selected);
            }
            period.setOnClickListener(v -> hours.select((hours.value + 12) % 24));
            LayoutParams params = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
            params.leftMargin = dp(8);
            controls.addView(period, params);
            updatePeriod();
        }
    }

    private int dp(int size) { return UiSettings.dp(getContext(), size); }

    void addKeyboardButton(View button) {
        button.setId(R.id.alarm_wheel_keyboard);
        controls.addView(button, 0);
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        int wanted = dp((mechanical ? 292 : 244) + (modern && !full ? 66 : 0));
        super.onMeasure(MeasureSpec.makeMeasureSpec(resolveSize(wanted, widthSpec),
                MeasureSpec.EXACTLY), heightSpec);
    }

    public void setOnTimeChangedListener(IntConsumer listener) { this.listener = listener; }

    public void setTimeMinutes(int total) {
        int time = Math.min(1439, Math.max(0, total));
        hours.select(time / 60);
        minutes.select(time % 60);
    }

    public int getTimeMinutes() { return hours.value * 60 + minutes.value; }

    private void updatePeriod() {
        if (period != null) {
            String label = periods[hours.value / 12];
            period.setText(label);
            period.setContentDescription(getContext().getString(R.string.alarm_wheel_period_label, label));
        }
    }

    private final class Column extends View {
        private final boolean hour;
        private final String[] labels;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Scroller scroller;
        private final int slop, minimumVelocity;
        private VelocityTracker tracker;
        private DrumFace drum;
        private float startY, startPosition, position;
        private boolean dragging, stoppedFling;
        private int value;

        Column(Context context, boolean hour, Locale locale) {
            super(context);
            this.hour = hour;
            setId(hour ? R.id.alarm_wheel_hours : R.id.alarm_wheel_minutes);
            setFocusable(true);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
            setDefaultFocusHighlightEnabled(true);
            ViewConfiguration config = ViewConfiguration.get(context);
            slop = config.getScaledTouchSlop();
            minimumVelocity = config.getScaledMinimumFlingVelocity();
            scroller = new Scroller(context, null, false);
            labels = new String[hour ? 24 : 60];
            NumberFormat format = NumberFormat.getIntegerInstance(locale);
            format.setMinimumIntegerDigits(hour && !full ? 1 : 2);
            for (int i = 0; i < labels.length; i++) labels[i] = format.format(display(i));
            paint.setTextAlign(Paint.Align.CENTER);
            paint.setTypeface(Typeface.create(modern ? "sans-serif-medium" : "sans-serif", Typeface.NORMAL));
        }

        private int display(int index) {
            return hour && !full ? (index + 11) % 12 + 1 : index;
        }

        @Override protected void onSizeChanged(int w, int h, int oldW, int oldH) {
            if (mechanical && w > 0 && h > 0) drum = new DrumFace(w, h, row, drumPalette,
                    getResources().getConfiguration().fontScale);
        }

        @Override protected void onDraw(Canvas canvas) {
            if (drum != null) {
                drum.draw(canvas, position / row, labels);
                return;
            }
            int w = getWidth(), mid = getHeight() / 2;
            paint.setColor(highlight);
            if (modern) {
                canvas.drawRoundRect(0, mid - row / 2f, w, mid + row / 2f, dp(17), dp(17), paint);
            } else {
                paint.setStrokeWidth(dp(2));
                canvas.drawLine(0, mid - row / 2f, w, mid - row / 2f, paint);
                canvas.drawLine(0, mid + row / 2f, w, mid + row / 2f, paint);
            }
            // Draw only the visible rows. Shrink the digits continuously as they roll away.
            float center = position / row;
            int first = Math.round(center) - 2;
            float size = Math.min(dp(modern ? 40 : 35) *
                    Math.min(1.25f, getResources().getConfiguration().fontScale), w * .65f);
            for (int i = first; i <= first + 4; i++) {
                float distance = i - center;
                float abs = Math.abs(distance);
                if (abs >= 1.65f) continue;
                String digits = labels[Math.floorMod(i, labels.length)];
                paint.setTextSize(size * (1f - .37f * Math.min(1, abs)));
                paint.setColor(abs < .5f ? selected : secondary);
                paint.setAlpha(Math.round(paint.getAlpha() * Math.min(1f, (1.65f - abs) * 1.5f)));
                float baseline = mid + distance * row - (paint.ascent() + paint.descent()) / 2f;
                canvas.drawText(digits, w / 2f, baseline, paint);
            }
        }

        private void move(float pixels) {
            position = pixels;
            int next = Math.floorMod(Math.round(position / row), labels.length);
            if (value != next) {
                int previous = value;
                value = next;
                if (hour && previous / 12 != value / 12) updatePeriod();
                if (listener != null) listener.accept(getTimeMinutes());
            }
            invalidate();
        }

        private void select(int next) {
            scroller.forceFinished(true);
            move(next * row);
            if (isAttachedToWindow()) sendAccessibilityEvent(AccessibilityEvent.TYPE_VIEW_SELECTED);
        }

        private void settle(int velocity) {
            int start = Math.round(position);
            if (Math.abs(velocity) > minimumVelocity) {
                scroller.fling(0, start, 0, velocity, 0, 0, Integer.MIN_VALUE, Integer.MAX_VALUE);
                int nearest = Math.round((float) scroller.getFinalY() / row) * row;
                if (nearest != start) {
                    scroller.setFinalY(nearest);
                    postInvalidateOnAnimation();
                    return;
                }
            }
            int target = Math.round(position / row) * row;
            scroller.startScroll(0, start, 0, target - start, 140);
            postInvalidateOnAnimation();
        }

        @Override public void computeScroll() {
            if (scroller.computeScrollOffset()) {
                move(scroller.getCurrY());
                if (scroller.isFinished()) select(value);
                else postInvalidateOnAnimation();
            }
        }

        @Override public boolean onTouchEvent(MotionEvent event) {
            if (!isEnabled()) return false;
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                getParent().requestDisallowInterceptTouchEvent(true);
                stoppedFling = !scroller.isFinished();
                scroller.forceFinished(true);
                startY = event.getY();
                startPosition = position;
                dragging = false;
                if (tracker != null) tracker.recycle();
                tracker = VelocityTracker.obtain();
            }
            if (tracker == null) return false;
            tracker.addMovement(event);
            float dy = startY - event.getY();
            switch (action) {
                case MotionEvent.ACTION_MOVE:
                    if (Math.abs(dy) > slop) dragging = true;
                    if (dragging) move(startPosition + dy);
                    break;
                case MotionEvent.ACTION_UP:
                    if (dragging || Math.abs(dy) > slop) {
                        move(startPosition + dy);
                        tracker.computeCurrentVelocity(1000, row * 17);
                        settle(-Math.round(tracker.getYVelocity()));
                    } else if (stoppedFling) {
                        settle(0);
                    } else {
                        int delta = Math.round((event.getY() - getHeight() / 2f) / row);
                        select(Math.floorMod(value + delta, labels.length));
                        performClick();
                    }
                    release();
                    break;
                case MotionEvent.ACTION_CANCEL:
                case MotionEvent.ACTION_POINTER_DOWN:
                    settle(0);
                    release();
                    break;
            }
            return true;
        }

        @Override public boolean performClick() {
            super.performClick();
            return true;
        }

        private void release() {
            if (tracker != null) {
                tracker.recycle();
                tracker = null;
                if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(false);
            }
        }

        @Override protected void onDetachedFromWindow() {
            release();
            scroller.forceFinished(true);
            super.onDetachedFromWindow();
        }

        @Override public boolean onKeyDown(int keyCode, KeyEvent event) {
            if (isEnabled() && (keyCode == KeyEvent.KEYCODE_DPAD_UP || keyCode == KeyEvent.KEYCODE_DPAD_DOWN)) {
                select(Math.floorMod(value + (keyCode == KeyEvent.KEYCODE_DPAD_DOWN ? 1 : -1), labels.length));
                return true;
            }
            return super.onKeyDown(keyCode, event);
        }

        @Override public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
            super.onInitializeAccessibilityNodeInfo(info);
            info.setClassName(NumberPicker.class.getName());
            int label = hour ? R.string.alarm_wheel_hour_label : R.string.alarm_wheel_minute_label;
            info.setContentDescription(getContext().getString(label, labels[value]));
            info.setRangeInfo(AccessibilityNodeInfo.RangeInfo.obtain(AccessibilityNodeInfo.RangeInfo.RANGE_TYPE_INT,
                    hour && !full ? 1 : 0, hour && !full ? 12 : labels.length - 1, display(value)));
            if (!isEnabled()) return;
            info.setScrollable(true);
            info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD);
            info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD);
            info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS);
        }

        @Override public boolean performAccessibilityAction(int action, Bundle args) {
            if (!isEnabled()) return super.performAccessibilityAction(action, args);
            if (action == AccessibilityNodeInfo.ACTION_SCROLL_FORWARD ||
                    action == AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD) {
                select(Math.floorMod(value + (action == AccessibilityNodeInfo.ACTION_SCROLL_FORWARD ? 1 : -1),
                        labels.length));
                return true;
            }
            String key = AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE;
            if (action == AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.getId()
                    && args != null && args.containsKey(key)) {
                int next = Math.round(args.getFloat(key));
                if (hour && !full) {
                    if (next < 1 || next > 12) return false;
                    next = value / 12 * 12 + next % 12;
                }
                if (next < 0 || next >= labels.length) return false;
                select(next);
                return true;
            }
            return super.performAccessibilityAction(action, args);
        }
    }
}
