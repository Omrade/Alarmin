package com.omrade.alarmin.alarms;

import android.content.Context;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.ViewParent;
import android.widget.TimePicker;

/** Keep the platform alarm picker in charge of gestures it accepted inside the editor's ScrollView. */
public final class AlarmTimePicker extends TimePicker {
    public AlarmTimePicker(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    private android.view.View face;
    private int portraitHeight, portraitMargin;

    private ClassicMinuteFace minuteFace;

    void fitDial(android.view.View dial, android.widget.TextView minutes) {
        minuteFace = new ClassicMinuteFace(this, dial, minutes);
        if (dial.getLayoutParams() instanceof MarginLayoutParams lp && lp.height > 0) {
            face = dial;
            portraitHeight = lp.height;
            portraitMargin = lp.topMargin;
        }
    }

    @Override protected void onMeasure(int width, int height) {
        if (face != null) {
            var lp = (MarginLayoutParams)face.getLayoutParams();
            var config = getResources().getConfiguration();
            boolean wide = config.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE;
            // The platform uses fixed text insets. Below 200dp the inner 24h ring crowds its labels.
            int room = Math.max(200, config.screenHeightDp - 130);
            int dialHeight = wide ? Math.min(portraitHeight,
                    com.omrade.alarmin.UiSettings.dp(getContext(), room)) : portraitHeight;
            int margin = wide ? 0 : portraitMargin;
            if (lp.height != dialHeight || lp.topMargin != margin) {
                lp.height = dialHeight;
                lp.topMargin = margin;
                face.forceLayout();
                ((android.view.View) face.getParent()).forceLayout();
            }
        }
        super.onMeasure(width, height);
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (minuteFace != null) getViewTreeObserver().addOnPreDrawListener(minuteFace);
    }

    @Override protected void onDetachedFromWindow() {
        if (minuteFace != null) getViewTreeObserver().removeOnPreDrawListener(minuteFace);
        super.onDetachedFromWindow();
    }

    @Override protected void dispatchDraw(android.graphics.Canvas canvas) {
        super.dispatchDraw(canvas);
        if (minuteFace != null) minuteFace.draw(canvas);
    }

    @Override public boolean dispatchTouchEvent(MotionEvent event) {
        // The radial face is a descendant. A listener on TimePicker itself misses
        // its DOWN. Let Android choose the target, then protect the very first MOVE.
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN && minuteFace != null && minuteFace.outsideCircle(event)) {
            return false;
        }
        boolean handled = (minuteFace != null && minuteFace.touch(event)) || super.dispatchTouchEvent(event);
        ViewParent parent = getParent();
        if (parent != null) {
            if (action == MotionEvent.ACTION_DOWN && handled && isEnabled()) {
                parent.requestDisallowInterceptTouchEvent(true);
                // Process actual samples as they arrive. Vsync resampling can extrapolate
                // past a minute mark when a quick rotation stops at that mark.
                requestUnbufferedDispatch(event);
            } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                parent.requestDisallowInterceptTouchEvent(false);
            }
        }
        return handled;
    }
}
