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

    @Override public boolean dispatchTouchEvent(MotionEvent event) {
        // The radial face is a descendant. A listener on TimePicker itself misses
        // its DOWN. Let Android choose the target, then protect the very first MOVE.
        int action = event.getActionMasked();
        boolean handled = super.dispatchTouchEvent(event);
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
