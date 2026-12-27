package com.omrade.alarmin.expressive;

import com.omrade.alarmin.R;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.content.Context;
import android.content.ContextWrapper;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.animation.LinearInterpolator;
import android.widget.ImageButton;
import android.widget.TextView;
import com.omrade.alarmin.alarms.DirectBoot;

/** Platform-only controls used by the Direct Boot alert Activity. */
public final class RingControls {
    private RingControls() {}

    private static boolean requiresHold(Context context) {
        Context current = context;
        while (current instanceof ContextWrapper) {
            if (current instanceof Activity) {
                return DirectBoot.longPressFor((Activity) current);
            }
            current = ((ContextWrapper) current).getBaseContext();
        }
        return false;
    }

    private static void setAction(AccessibilityNodeInfo info, View view, int label) {
        info.setClassName("android.widget.Button");
        if (requiresHold(view.getContext())) {
            info.setClickable(false);
            info.removeAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_CLICK);
            info.setLongClickable(true);
            info.addAction(new AccessibilityNodeInfo.AccessibilityAction(
                    AccessibilityNodeInfo.ACTION_LONG_CLICK,
                    view.getResources().getText(label)));
        }
    }

    public static final class Stop extends ImageButton {
        private final HoldProgress holdProgress = new HoldProgress(this, Color.rgb(23, 54, 75));

        public Stop(Context context, AttributeSet attrs) {
            super(context, attrs);
            setOnLongClickListener(view -> requiresHold(getContext()) && super.performClick());
        }

        @Override public boolean dispatchTouchEvent(MotionEvent event) {
            holdProgress.touch(event);
            return super.onTouchEvent(event);
        }

        @Override public boolean performClick() {
            return !requiresHold(getContext()) && super.performClick();
        }

        @Override public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
            super.onInitializeAccessibilityNodeInfo(info);
            setAction(info, this, R.string.ex_ring_hold_stop);
        }

        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            holdProgress.draw(canvas);
        }

        @Override protected void onDetachedFromWindow() {
            holdProgress.reset();
            super.onDetachedFromWindow();
        }
    }

    public static final class Snooze extends TextView {
        private final HoldProgress holdProgress = new HoldProgress(this, Color.rgb(237, 245, 255));

        public Snooze(Context context, AttributeSet attrs) {
            super(context, attrs);
            setOnLongClickListener(view -> requiresHold(getContext()) && super.performClick());
        }

        @Override public void setVisibility(int visibility) {
            super.setVisibility(visibility);
            // The alert Activity sets this button's visibility for every incoming alarm.
            // Hide its label and release its column as a unit, including on a reused screen.
            if (!(getParent() instanceof View)) return;
            ((View) getParent()).setVisibility(visibility);
            Instructions instructions = getRootView().findViewById(R.id.ex_ring_instructions);
            if (instructions != null) instructions.showSnooze(visibility == VISIBLE);
        }

        @Override public boolean dispatchTouchEvent(MotionEvent event) {
            holdProgress.touch(event);
            return super.onTouchEvent(event);
        }

        @Override public boolean performClick() {
            return !requiresHold(getContext()) && super.performClick();
        }

        @Override public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
            super.onInitializeAccessibilityNodeInfo(info);
            setAction(info, this, R.string.ex_ring_hold_snooze);
            if (android.os.Build.VERSION.SDK_INT >= 30) info.setStateDescription(getText());
            else info.setContentDescription(getContentDescription() + " " + getText());
        }

        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            holdProgress.draw(canvas);
        }

        @Override protected void onDetachedFromWindow() {
            holdProgress.reset();
            super.onDetachedFromWindow();
        }
    }

    public static final class Instructions extends TextView {
        private boolean snoozeAvailable = true;

        public Instructions(Context context, AttributeSet attrs) {
            super(context, attrs);
        }

        private void showSnooze(boolean available) {
            snoozeAvailable = available;
            if (getWindowVisibility() == VISIBLE) updateInstructions();
        }

        @Override protected void onWindowVisibilityChanged(int visibility) {
            super.onWindowVisibilityChanged(visibility);
            if (visibility == VISIBLE) updateInstructions();
        }

        private void updateInstructions() {
            boolean hold = requiresHold(getContext());
            setText(snoozeAvailable
                    ? (hold ? R.string.ex_ring_hold : R.string.ex_ring_tap)
                    : (hold ? R.string.ex_ring_hold_only_stop : R.string.ex_ring_tap_only_stop));
        }
    }

    private static final class HoldProgress {
        private final View view;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private ValueAnimator animator;
        private float fraction;

        HoldProgress(View view, int color) {
            this.view = view;
            paint.setColor(color);
        }

        void touch(MotionEvent event) {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    if (requiresHold(view.getContext())) {
                        reset();
                        animator = ValueAnimator.ofFloat(0f, 1f);
                        animator.setDuration(ViewConfiguration.getLongPressTimeout());
                        animator.setInterpolator(new LinearInterpolator());
                        animator.addUpdateListener(value -> {
                            fraction = (float) value.getAnimatedValue();
                            view.invalidate();
                        });
                        animator.start();
                    }
                    break;
                case MotionEvent.ACTION_MOVE:
                    float x = event.getX();
                    float y = event.getY();
                    if (x < 0 || y < 0 || x >= view.getWidth() || y >= view.getHeight()) reset();
                    break;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    reset();
                    break;
                default:
                    break;
            }
        }

        void draw(Canvas canvas) {
            if (fraction <= 0f) return;
            float inset = 14 * view.getResources().getDisplayMetrics().density;
            float right = inset + (view.getWidth() - 2 * inset) * fraction;
            float bottom = view.getHeight() - inset / 2;
            canvas.drawRoundRect(inset, bottom - inset / 4, right, bottom, inset / 8, inset / 8, paint);
        }

        void reset() {
            if (animator == null) return;
            animator.cancel();
            animator = null;
            fraction = 0f;
            view.invalidate();
        }
    }
}
