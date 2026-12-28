package com.omrade.alarmin.alarms;

import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.omrade.alarmin.R;
import com.omrade.alarmin.UiSettings;
import java.text.DateFormatSymbols;
import java.text.NumberFormat;
import java.util.function.IntConsumer;

/** Common minute-of-day model for the two optional analog faces. */
public final class AnalogAlarmPicker extends LinearLayout {
    private final boolean full, modern;
    private boolean wide;
    private final LinearLayout header;
    private final TextView colon;
    private final int active, foreground, background, normal;
    private final Field hours, minutes;
    private final Button period;
    private final Face face;
    private final NumberFormat two, single;
    private final String[] periods;
    private int time;
    private boolean minuteMode;
    private IntConsumer listener;
    private java.util.function.Consumer<Boolean> selectionListener;

    public AnalogAlarmPicker(Context context) {
        this(context,android.text.format.DateFormat.is24HourFormat(context),UiSettings.dialStyle(context));
    }

    public AnalogAlarmPicker(Context context, boolean full, int style) {
        this(context,full,style,false,0,0,0,0,0,0,0);
    }

    public AnalogAlarmPicker(Context context, boolean full, int style, boolean modern, int paper,
                             int ink, int metal, int accent, int selected, int onSelected, int normal) {
        super(context);
        this.full=full;
        this.modern=modern;
        var locale=getResources().getConfiguration().getLocales().get(0);
        single=NumberFormat.getIntegerInstance(locale);
        two=NumberFormat.getIntegerInstance(locale);
        two.setMinimumIntegerDigits(2);
        periods=DateFormatSymbols.getInstance(locale).getAmPmStrings();
        if (!modern) {
            var colors=context.obtainStyledAttributes(new int[]{android.R.attr.textColorPrimary,
                    android.R.attr.colorAccent, android.R.attr.colorBackground});
            normal=colors.getColor(0,0xff202020);
            selected=colors.getColor(1,normal);
            paper=colors.getColor(2,0xffffffff);
            colors.recycle();
            onSelected=androidx.core.graphics.ColorUtils.calculateLuminance(selected)>.18 ? 0xff161616 : 0xffffffff;
        }
        active=selected;
        foreground=onSelected;
        background=androidx.core.graphics.ColorUtils.setAlphaComponent(normal,22);
        this.normal=normal;
        setOrientation(VERTICAL);
        setGravity(Gravity.CENTER);
        setLayoutDirection(LAYOUT_DIRECTION_LTR);
        setBaselineAligned(false);
        setPadding(0,dp(2),0,dp(4));
        header=new LinearLayout(context);
        header.setOrientation(HORIZONTAL);
        header.setGravity(Gravity.CENTER);
        header.setBaselineAligned(false);
        hours=new Field(true);
        minutes=new Field(false);
        period=new Button(context);
        period.setId(R.id.analog_period);
        format(period,14);
        period.setOnClickListener(v -> change((time+720)%1440));
        colon=new TextView(context);
        colon.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        colon.setText(R.string.analog_colon);
        colon.setGravity(Gravity.CENTER);
        colon.setTextSize(20);
        colon.setTextColor(normal);
        // Keep the entire cell touchable even when the digits use a compact type size.
        header.addView(hours,new LayoutParams(dp(50),dp(48)));
        header.addView(colon,new LayoutParams(dp(12),dp(48)));
        header.addView(minutes,new LayoutParams(dp(50),dp(48)));
        LayoutParams periodParams=new LayoutParams(dp(72),dp(48));
        periodParams.leftMargin=dp(10);
        header.addView(period,periodParams);
        face=new Face(context,ClockFaceArt.create(context,locale,style==2,modern,paper,ink,metal,accent));
        addView(face,new LayoutParams(LayoutParams.WRAP_CONTENT,LayoutParams.WRAP_CONTENT));
        LayoutParams controls=new LayoutParams(LayoutParams.WRAP_CONTENT,LayoutParams.WRAP_CONTENT);
        controls.topMargin=dp(8);
        addView(header,controls);
        selectMinutes(false);
    }

    // Classic can resize the same Activity without reconstructing the picker.
    // Use the available content width, not the configuration at construction time.
    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        boolean next=getResources().getConfiguration().orientation==Configuration.ORIENTATION_LANDSCAPE
                && (MeasureSpec.getMode(widthSpec)==MeasureSpec.UNSPECIFIED || MeasureSpec.getSize(widthSpec)>=dp(264));
        if (wide!=next) {
            wide=next;
            setOrientation(wide?HORIZONTAL:VERTICAL);
            header.setOrientation(wide?VERTICAL:HORIZONTAL);
            LayoutParams controls=(LayoutParams)header.getLayoutParams();
            controls.topMargin=wide?0:dp(8);
            controls.leftMargin=wide?dp(16):0;
            colon.setVisibility(wide?GONE:VISIBLE);
            ((LayoutParams)minutes.getLayoutParams()).topMargin=wide?dp(6):0;
            LayoutParams params=(LayoutParams)period.getLayoutParams();
            params.leftMargin=wide?0:dp(10);
            params.topMargin=wide?dp(6):0;
        }
        super.onMeasure(widthSpec,heightSpec);
    }

    private int dp(int value) { return UiSettings.dp(getContext(),value); }

    private void format(Button field,int size) {
        field.setAllCaps(false);
        field.setGravity(Gravity.CENTER);
        field.setPadding(dp(4),0,dp(4),0);
        field.setSingleLine();
        field.setAutoSizeTextTypeUniformWithConfiguration(11,size,1,android.util.TypedValue.COMPLEX_UNIT_SP);
    }

    private void tint(Button field, boolean selected) {
        field.setSelected(selected);
        field.setTextColor(selected?foreground:normal);
        GradientDrawable shape=new GradientDrawable();
        shape.setCornerRadius(dp(modern?16:2));
        shape.setColor(selected?active:background);
        field.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33888888),shape,null));
    }

    void addKeyboardButton(View button) {
        header.addView(button,0);
    }

    public void setOnSelectionChangedListener(java.util.function.Consumer<Boolean> listener) {
        selectionListener=listener;
    }

    public void selectMinutes(boolean next) {
        minuteMode=next;
        if (selectionListener!=null) selectionListener.accept(next);
        tint(hours,!next);
        tint(minutes,next);
        tint(period,false);
        face.setContentDescription(getContext().getString(next ? R.string.analog_minutes : R.string.analog_hours));
        update();
    }

    public boolean selectingMinutes() { return minuteMode; }
    public void setOnTimeChangedListener(IntConsumer listener) { this.listener=listener; }
    public int getTimeMinutes() { return time; }
    public void setTimeMinutes(int value) {
        time=Math.floorMod(value,1440);
        update();
    }

    private void update() {
        hours.setText(full?two.format(time/60):single.format((time/60+11)%12+1));
        minutes.setText(two.format(time%60));
        period.setText(full?two.format(time<720?0:12)+"–"+two.format(time<720?11:23):periods[time/720]);
        period.setContentDescription(getContext().getString(R.string.alarm_wheel_period_label,period.getText()));
        hours.setContentDescription(getContext().getString(R.string.alarm_wheel_hour_label,hours.getText()));
        minutes.setContentDescription(getContext().getString(R.string.alarm_wheel_minute_label,minutes.getText()));
        face.invalidate();
    }

    private void change(int next) {
        if (time==next) return;
        setTimeMinutes(next);
        if (listener!=null) listener.accept(time);
    }

    private void step(boolean hour,int delta) {
        if (hour) change(Math.floorMod(time/60+delta,24)*60+time%60);
        else change(time/60*60+Math.floorMod(time%60+delta,60));
    }

    private final class Field extends android.widget.Button {
        private final boolean hour;
        Field(boolean hour) {
            super(AnalogAlarmPicker.this.getContext());
            this.hour=hour;
            setId(hour?R.id.analog_hour:R.id.analog_minute);
            format(this,22);
            setOnClickListener(v -> selectMinutes(!hour));
        }
        @Override public boolean onKeyDown(int keyCode,KeyEvent event) {
            if (!isEnabled()) return false;
            if (keyCode==KeyEvent.KEYCODE_DPAD_UP || keyCode==KeyEvent.KEYCODE_DPAD_DOWN) {
                step(hour,keyCode==KeyEvent.KEYCODE_DPAD_UP?1:-1);
                return true;
            }
            return super.onKeyDown(keyCode,event);
        }
        @Override public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
            super.onInitializeAccessibilityNodeInfo(info);
            info.setRangeInfo(AccessibilityNodeInfo.RangeInfo.obtain(AccessibilityNodeInfo.RangeInfo.RANGE_TYPE_INT,
                    hour&&!full?1:0,hour?(full?23:12):59,hour?(full?time/60:(time/60+11)%12+1):time%60));
            if (!isEnabled()) return;
            info.setScrollable(true);
            info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD);
            info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD);
            info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS);
        }
        @Override public boolean performAccessibilityAction(int action,Bundle args) {
            if (!isEnabled()) return false;
            String key=AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE;
            if (action==AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.getId()
                    && args!=null && args.containsKey(key)) {
                int next=Math.round(args.getFloat(key));
                if (hour && !full) {
                    if (next<1 || next>12) return false;
                    next=time/720*12+next%12;
                }
                if (next<0 || next>=(hour?24:60)) return false;
                change(hour?next*60+time%60:time/60*60+next);
            } else if (action==AccessibilityNodeInfo.ACTION_SCROLL_FORWARD ||
                    action==AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD) {
                step(hour,action==AccessibilityNodeInfo.ACTION_SCROLL_FORWARD?1:-1);
            } else return super.performAccessibilityAction(action,args);
            sendAccessibilityEvent(AccessibilityEvent.TYPE_VIEW_SELECTED);
            return true;
        }
    }

    private final class Face extends View {
        private final ClockFaceArt art;
        private int last=-1, pointer=-1;
        private final MinuteRotation rotation = new MinuteRotation(
                android.view.ViewConfiguration.get(getContext()).getScaledTouchSlop());
        Face(Context context,ClockFaceArt art) {
            super(context);
            this.art=art;
            setId(R.id.analog_face);
            setFocusable(true);
            setClickable(true);
        }
        @Override protected void onMeasure(int widthSpec,int heightSpec) {
            // The face is measured first. Reserve the full touch targets for the trailing controls.
            int side=dp(wide?244:312);
            if (MeasureSpec.getMode(widthSpec)!=MeasureSpec.UNSPECIFIED)
                side=Math.min(side,MeasureSpec.getSize(widthSpec)-(wide?dp(72)+dp(16):0));
            if (MeasureSpec.getMode(heightSpec)!=MeasureSpec.UNSPECIFIED)
                side=Math.min(side,MeasureSpec.getSize(heightSpec)-(wide?0:dp(48)+dp(8)));
            side=Math.max(0,side);
            setMeasuredDimension(side,side);
        }
        @Override protected void onDraw(Canvas canvas) { art.draw(canvas,getWidth(),time,minuteMode,rotation.fraction()); }
        private void point(float x,float y) {
            double dx=x-getWidth()*.5, dy=getHeight()*.5-y;
            // Do not jump to the opposite side when the finger crosses the spindle.
            if (Math.hypot(dx,dy)<getWidth()*.11) {
                rotation.reset();
                invalidate();
                return;
            }
            if (minuteMode) {
                change(rotation.sample(time, dx, -dy));
                invalidate();
                return;
            }
            int units=12;
            int tick=Math.floorMod((int)Math.round(Math.atan2(dx,dy)*units/(2*Math.PI)),units);
            if (tick==last) return;
            if (last<0) {
                change((time/720*12+tick)*60+time%60);
            } else {
                int delta=Math.floorMod(tick-last+units/2,units)-units/2;
                step(true,delta);
            }
            last=tick;
        }
        @Override public boolean onTouchEvent(MotionEvent event) {
            if (!isEnabled()) return false;
            int action=event.getActionMasked();
            if (action==MotionEvent.ACTION_DOWN) {
                double radius = getWidth() * .5;
                if (Math.hypot(event.getX()-radius, event.getY()-radius) > radius) return false;
                getParent().requestDisallowInterceptTouchEvent(true);
                last=-1;
                rotation.reset();
                requestUnbufferedDispatch(event);
                pointer=event.getPointerId(0);
            }
            int index=event.findPointerIndex(pointer);
            if (action==MotionEvent.ACTION_CANCEL || index<0 || action==MotionEvent.ACTION_POINTER_DOWN) {
                pointer=-1;
                rotation.reset();
                invalidate();
                getParent().requestDisallowInterceptTouchEvent(false);
                return true;
            }
            for(int i=0;i<event.getHistorySize();i++)
                point(event.getHistoricalX(index,i),event.getHistoricalY(index,i));
            point(event.getX(index),event.getY(index));
            if (action==MotionEvent.ACTION_UP) {
                pointer=-1;
                rotation.reset();
                invalidate();
                getParent().requestDisallowInterceptTouchEvent(false);
                if(minuteMode || last>=0) {
                    performClick();
                }
            }
            return true;
        }
        @Override public boolean performClick() {
            if (!isEnabled()) return false;
            super.performClick();
            (minuteMode?minutes:hours).sendAccessibilityEvent(AccessibilityEvent.TYPE_VIEW_SELECTED);
            if (!minuteMode) selectMinutes(true);
            return true;
        }
    }
}
