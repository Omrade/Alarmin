package com.omrade.alarmin.alarms;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewTreeObserver;
import android.view.accessibility.AccessibilityEvent;
import android.widget.TextView;
import android.widget.TimePicker;

import java.text.NumberFormat;

/** Keep the platform hour rings, text mode and accessibility nodes. During minute
 * selection the hand follows the finger without Android's five-minute magnets. */
final class ClassicMinuteFace implements ViewTreeObserver.OnPreDrawListener {
    private final TimePicker clock;
    private final View dial;
    private final TextView minutes;
    private final MinuteRotation rotation;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Rect bounds = new Rect();
    private final String[] labels = new String[60];
    private final int plate, ink, accent, contrast;
    private final float density;
    private boolean visible;
    private int pointer = -1;
    private int lastTime = -1;

    ClassicMinuteFace(TimePicker clock, View dial, TextView minutes) {
        this.clock = clock;
        rotation = new MinuteRotation(android.view.ViewConfiguration.get(clock.getContext()).getScaledTouchSlop());
        this.dial = dial;
        this.minutes = minutes;
        var res = clock.getResources();
        density = res.getDisplayMetrics().density;
        var colors = clock.getContext().obtainStyledAttributes(new int[]{
                android.R.attr.textColorPrimary, android.R.attr.colorAccent});
        ink = colors.getColor(0, Color.WHITE);
        accent = colors.getColor(1, minutes.getCurrentTextColor());
        colors.recycle();
        plate = Color.luminance(ink) > .5 ? 0xff505050 : 0xffeeeeee;
        contrast = Color.luminance(accent) > .4 ? Color.BLACK : Color.WHITE;
        var digits = NumberFormat.getIntegerInstance(res.getConfiguration().getLocales().get(0));
        digits.setMinimumIntegerDigits(2);
        for (int i=0; i<60; ++i) labels[i] = digits.format(i);
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setStrokeCap(Paint.Cap.ROUND);
    }

    private int time() { return clock.getHour()*60 + clock.getMinute(); }

    @Override public boolean onPreDraw() {
        boolean next = (minutes.isActivated() || minutes.isSelected()) && minutes.isShown() && dial.isShown();
        int now = time();
        if (next != visible || (next && now != lastTime)) {
            visible = next;
            lastTime = now;
            if (!next) finish();
            clock.invalidate();
        }
        return true;
    }

    private void locate() {
        dial.getDrawingRect(bounds);
        clock.offsetDescendantRectToMyCoords(dial, bounds);
    }

    private void finish() {
        pointer = -1;
        rotation.reset();
        clock.invalidate();
    }

    /** Return the empty corners of the platform dial to the editor's scrolling parent. */
    boolean outsideCircle(MotionEvent down) {
        if (!visible) return false;
        locate();
        return bounds.contains((int)down.getX(), (int)down.getY())
                && Math.hypot(down.getX() - bounds.exactCenterX(), down.getY() - bounds.exactCenterY())
                > Math.min(bounds.width(), bounds.height()) * .5;
    }

    boolean touch(MotionEvent event) {
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            if (!clock.isEnabled() || !visible) return false;
            locate();
            if (!bounds.contains((int)event.getX(), (int)event.getY())) return false;
            rotation.reset();
            pointer = event.getPointerId(0);
        }
        if (pointer == -1) return false;
        int index = event.findPointerIndex(pointer);
        if (index < 0 || action == MotionEvent.ACTION_CANCEL || action == MotionEvent.ACTION_POINTER_DOWN) {
            finish();
            return true;
        }
        int old = time(), value = old;
        double deadZone = Math.min(bounds.width(), bounds.height()) * .11;
        for (int i=0; i<=event.getHistorySize(); i++) {
            boolean current = i == event.getHistorySize();
            double dx = (current ? event.getX(index) : event.getHistoricalX(index,i)) - bounds.exactCenterX();
            double dy = (current ? event.getY(index) : event.getHistoricalY(index,i)) - bounds.exactCenterY();
            if (Math.hypot(dx,dy) < deadZone) rotation.reset();
            else value = rotation.sample(value, dx, dy);
        }
        if (old/60 != value/60) clock.setHour(value/60);
        if (old%60 != value%60) clock.setMinute(value%60);
        if (old != value) dial.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK);
        if (action == MotionEvent.ACTION_UP) {
            finish();
            dial.sendAccessibilityEvent(AccessibilityEvent.TYPE_VIEW_SELECTED);
        }
        clock.invalidate();
        return true;
    }

    void draw(Canvas canvas) {
        if (!visible) return;
        locate();
        float radius = Math.min(bounds.width(), bounds.height()) * .5f;
        if (radius <= 0) return;
        float unit = Math.min(density, radius/110f);
        int now = time();
        float offset = rotation.fraction();
        float reach = radius - 29*unit;
        float marker = 19*unit;
        canvas.save();
        canvas.translate(bounds.exactCenterX(), bounds.exactCenterY());
        paint.setColor(plate);
        canvas.drawCircle(0, 0, radius, paint);
        canvas.save();
        canvas.rotate((now%720 + offset)*.5f);
        paint.setColor(ink);
        paint.setAlpha(180);
        paint.setStrokeWidth(4*unit);
        canvas.drawLine(0, 0, 0, -radius*.46f, paint);
        canvas.restore();
        canvas.save();
        canvas.rotate((now%60 + offset)*6);
        paint.setColor(accent);
        paint.setStrokeWidth(2*unit);
        canvas.drawLine(0, 0, 0, -reach, paint);
        canvas.drawCircle(0, 0, 3*unit, paint);
        canvas.drawCircle(0, -reach, marker, paint);
        canvas.restore();
        paint.setTextSize(16*unit);
        float baseline = -(paint.ascent()+paint.descent())*.5f;
        // The moving marker carries the exact minute. Avoid two overlapping labels at 59/00.
        float selected = now%60 + offset;
        paint.setColor(ink);
        for (int i=0; i<60; i+=5) {
            double delta = Math.IEEEremainder(i-selected,60);
            if (Math.abs(delta) < 2.8) continue;
            double angle = i*Math.PI/30;
            canvas.drawText(labels[i], reach*(float)Math.sin(angle),
                    baseline-reach*(float)Math.cos(angle), paint);
        }
        paint.setColor(contrast);
        double angle = selected*Math.PI/30;
        canvas.drawText(labels[now%60],reach*(float)Math.sin(angle),
                baseline-reach*(float)Math.cos(angle),paint);
        canvas.restore();
    }
}
