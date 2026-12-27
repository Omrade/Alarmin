package com.omrade.alarmin.alarms;

import android.content.res.Resources;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.RelativeLayout;
import android.widget.TextView;
import android.widget.TimePicker;

import com.omrade.alarmin.UiSettings;

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;

/** Keep all of Android's actual time controls, listeners, keyboard mode and state. */
final class CompactTimeHeader {
    private CompactTimeHeader() {}

    // OEM layouts and spinner-mode pickers can differ. Identify a compatible tree
    // using only public View APIs, and leave anything else exactly as supplied.
    private static View find(View view, String name) {
        if (view.getId() != View.NO_ID) {
            try {
                if ("android".equals(view.getResources().getResourcePackageName(view.getId()))
                        && name.equals(view.getResources().getResourceEntryName(view.getId()))) return view;
            } catch (Resources.NotFoundException ignored) {
                // A dynamically assigned ID is not a framework resource.
            }
        }
        if (view instanceof ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); ++i) {
                View result = find(group.getChildAt(i), name);
                if (result != null) return result;
            }
        }
        return null;
    }

    static void attach(TimePicker picker) {
        View face = find(picker, "radial_picker");
        View toggle = find(picker, "toggle_mode");
        if (face == null || toggle == null
                || !(face.getParent() instanceof LinearLayout column) || column.getOrientation() != LinearLayout.VERTICAL
                || !(toggle.getParent() instanceof LinearLayout actions) || actions.getParent() != column
                || !(find(picker, "time_header") instanceof RelativeLayout header)
                || !(header.getParent() instanceof LinearLayout owner)
                || !(find(header, "hours") instanceof TextView hours)
                || !(find(header, "minutes") instanceof TextView minutes)
                || !(find(header, "separator") instanceof TextView colon)
                || column.indexOfChild(actions) <= column.indexOfChild(face)) return;

        // Portrait puts the header above the face. Landscape has a separate
        // horizontal container for the header, text prompt and clock column.
        boolean side = owner != column;
        if (side && (column.getParent() != owner || owner.getOrientation() != LinearLayout.HORIZONTAL
                || !(find(header, "time_layout") instanceof LinearLayout))) return;
        int target = UiSettings.dp(picker.getContext(), 48);
        int height = UiSettings.dp(picker.getContext(), 56);
        if (picker instanceof AlarmTimePicker alarm) alarm.fitDial(face, minutes);
        owner.removeView(header);
        if (side) {
            owner.setGravity(Gravity.CENTER_HORIZONTAL);
            View time = find(header, "time_layout");
            time.setPadding(0, 0, 0, 0);
        }
        for (TextView part : new TextView[]{hours, colon, minutes}) {
            part.setTextSize(TypedValue.COMPLEX_UNIT_SP, 30);
            part.setMinHeight(target);
            part.setGravity(Gravity.CENTER);
            part.setPadding(0, 0, 0, 0);
            if (part.getLayoutParams() instanceof RelativeLayout.LayoutParams lp) {
                lp.removeRule(RelativeLayout.ALIGN_BASELINE);
                lp.addRule(RelativeLayout.CENTER_VERTICAL);
            }
            if (part != colon) part.setMinWidth(target);
        }
        header.setMinimumHeight(height);
        // Keep the keyboard toggle available in both modes. The framework hides
        // only the time header when switching to the text input controls.
        int index = column.indexOfChild(actions);
        if (picker.getResources().getConfiguration().screenWidthDp < 320
                || picker.getResources().getConfiguration().fontScale > 1.4f
                || !picker.is24HourView()) {
            column.addView(header, index, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
            return;
        }
        column.removeView(actions);
        FrameLayout footer = new FrameLayout(picker.getContext());
        footer.addView(header, new FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.CENTER));
        footer.addView(actions, new FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.CENTER_VERTICAL));
        column.addView(footer, index, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
    }
}
