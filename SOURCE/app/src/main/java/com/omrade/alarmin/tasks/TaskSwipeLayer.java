package com.omrade.alarmin.tasks;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.widget.FrameLayout;
import android.widget.ListView;

import com.omrade.alarmin.R;
import com.omrade.alarmin.UiSettings;

/** Locks a swipe only after a horizontal start. Vertical movement remains with ListView. */
public final class TaskSwipeLayer extends FrameLayout {
    interface Listener { void perform(long id, int action); }
    Listener listener;
    private ListView list;
    private View card;
    private long id;
    private int index, action, left, right;
    private float startX, startY, threshold;
    private final Rect rect = new Rect();
    private final Drawable trash, today;
    private final int slop, edge;
    private boolean held;

    public TaskSwipeLayer(Context context, AttributeSet attrs) {
        super(context, attrs);
        slop = ViewConfiguration.get(context).getScaledTouchSlop();
        edge = UiSettings.dp(context, 32);
        trash = context.getDrawable(R.drawable.ex_symbol_trash).mutate();
        today = context.getDrawable(android.R.drawable.ic_menu_today).mutate();
        trash.setTint(Color.WHITE);
        today.setTint(Color.WHITE);
    }

    private void begin(MotionEvent event) {
        startX = event.getX();
        startY = event.getY();
        if (!UiSettings.taskSwipes(getContext()) || startX < edge || startX > getWidth() - edge) return;
        left = UiSettings.taskSwipe(getContext(), true);
        right = UiSettings.taskSwipe(getContext(), false);
        if (left == 0 && right == 0) return;
        list = findViewById(android.R.id.list);
        list.getDrawingRect(rect);
        offsetDescendantRectToMyCoords(list, rect);
        index = list.pointToPosition((int) startX - rect.left, (int) startY - rect.top);
        if (index < 0) return;
        View row = list.getChildAt(index - list.getFirstVisiblePosition());
        if (row == null || !Boolean.TRUE.equals(row.getTag(R.id.task_swipes))) return;
        id = list.getItemIdAtPosition(index);
        card = row;
        card.getDrawingRect(rect);
        offsetDescendantRectToMyCoords(card, rect);
        threshold = Math.min(getWidth() * .36f, UiSettings.dp(getContext(), 156));
        // Freeze only the enclosing tab pager. ListView may still scroll vertically.
        getParent().requestDisallowInterceptTouchEvent(true);
    }

    private void release() {
        if (card != null) {
            card.setTranslationX(0);
            card = null;
            getParent().requestDisallowInterceptTouchEvent(false);
            invalidate();
        }
        action = 0;
        held = false;
    }

    @Override public boolean dispatchTouchEvent(MotionEvent event) {
        int phase = event.getActionMasked();
        if (phase == MotionEvent.ACTION_DOWN) {
            release();
            begin(event);
        }
        if (event.getPointerCount() > 1 || phase == MotionEvent.ACTION_CANCEL) release();
        boolean handled = super.dispatchTouchEvent(event);
        if (phase == MotionEvent.ACTION_UP || phase == MotionEvent.ACTION_CANCEL) release();
        return handled;
    }

    @Override public boolean onInterceptTouchEvent(MotionEvent event) {
        if (card == null || event.getActionMasked() != MotionEvent.ACTION_MOVE) return false;
        float dx = event.getX() - startX;
        float dy = event.getY() - startY;
        if (Math.max(Math.abs(dx), Math.abs(dy)) <= slop) return false;
        if (Math.abs(dx) <= Math.abs(dy) * 1.5f || !current()
                || event.getEventTime() - event.getDownTime() >= ViewConfiguration.getLongPressTimeout()
                || (dx < 0 ? left : right) == 0) {
            release();
            return false;
        }
        held = true;
        move(dx);
        return true;
    }

    private boolean current() {
        return index < list.getCount() && list.getChildAt(index - list.getFirstVisiblePosition()) == card
                && list.getItemIdAtPosition(index) == id;
    }

    private void move(float dx) {
        action = dx < 0 ? left : right;
        float stop = threshold + edge;
        card.setTranslationX(action == 0 ? 0 : Math.max(-stop, Math.min(dx, stop)));
        invalidate();
    }

    @Override public boolean onTouchEvent(MotionEvent event) {
        if (!held || card == null) return super.onTouchEvent(event);
        if (!current()) { release(); return true; }
        float dx = event.getX() - startX;
        move(dx);
        if (event.getActionMasked() == MotionEvent.ACTION_UP) {
            int chosen = action;
            release();
            if (chosen != 0 && Math.abs(dx) >= threshold && Math.abs(dx) > Math.abs(event.getY() - startY)
                    && listener != null) listener.perform(id, chosen);
        }
        return true;
    }

    @Override protected void dispatchDraw(Canvas canvas) {
        super.dispatchDraw(canvas);
        if (!held || card == null || action == 0) return;
        float dx = card.getTranslationX();
        canvas.save();
        canvas.clipRect(rect);
        canvas.clipRect(dx > 0 ? rect.left : rect.right + dx, rect.top,
                dx > 0 ? rect.left + dx : rect.right, rect.bottom);
        boolean commit = Math.abs(dx) >= threshold;
        canvas.drawColor(action == 1 ? (commit ? 0xffaf2535 : 0xff80555b) : (commit ? 0xff116b56 : 0xff49736b));
        int x = dx > 0 ? rect.left + edge : rect.right - edge;
        int y = rect.centerY(), size = UiSettings.dp(getContext(), 14);
        Drawable icon = action == 1 ? trash : today;
        icon.setBounds(x - size, y - size, x + size, y + size);
        icon.draw(canvas);
        canvas.restore();
    }
}
