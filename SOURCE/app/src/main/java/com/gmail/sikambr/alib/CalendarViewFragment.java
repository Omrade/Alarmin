package com.gmail.sikambr.alib;

import android.app.AlertDialog;
import android.app.Dialog;
import android.content.DialogInterface;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.Window;
import android.widget.Button;
import android.widget.CalendarView;
import android.widget.CheckBox;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.RelativeLayout;

import java.util.Calendar;
import java.util.TimeZone;

// http://www.mysamplecode.com/2011/10/android-datepickerdialog.html

public class CalendarViewFragment extends CustomDialogFragment {

    private static final String SAVED_DATE = "calendarDialog:date";

    private int todayTextId;
    private CalendarView calendarView;
    private boolean fullScreenFlag = false;

    public CalendarViewFragment() {
        setArguments(new Bundle());
    }

    @Override
    public Dialog onCreateDialog(Bundle savedInstanceState) {

        AlertDialog.Builder builder = new AlertDialog.Builder(getActivity());

        // Buttons
        builder.setPositiveButton(android.R.string.ok, this);
        builder.setNegativeButton(android.R.string.cancel, this);
        if (getTodayTextId() != 0)
            builder.setNeutralButton(getTodayTextId(), null);

        // http://sampleprogramz.com/android/calendarview.php#Dynamic CalendarView Creation in Android
        calendarView = new CalendarView(getActivity());

        ViewGroup.LayoutParams params = new RelativeLayout.LayoutParams
                (ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        calendarView.setLayoutParams(params);
        builder.setView(calendarView);

        calendarView.setDate(getDateMillis());
        calendarView.setFirstDayOfWeek(Calendar.getInstance().getFirstDayOfWeek());
        calendarView.setOnDateChangeListener(new CalendarView.OnDateChangeListener() {
            @Override
            public void onSelectedDayChange(CalendarView view, int year, int month,
                                            int dayOfMonth) {
			    Calendar calendar = Calendar.getInstance();
				calendar.set(Calendar.YEAR, year);
				calendar.set(Calendar.MONTH, month);
				calendar.set(Calendar.DAY_OF_MONTH, dayOfMonth);
                setDateMillis(calendar.getTimeInMillis());
            }
        });

        final AlertDialog alertDialog = builder.create();

        if (getTodayTextId() != 0) {
            alertDialog.setOnShowListener(new DialogInterface.OnShowListener() {

                @Override
                public void onShow(DialogInterface dialog) {
                    Button b = alertDialog.getButton(AlertDialog.BUTTON_NEUTRAL);
                    if (b == null)
                        return;
                    b.setOnClickListener(new View.OnClickListener() {
                        @Override
                        public void onClick(View view) {
                            calendarView.setDate(System.currentTimeMillis(), true, true);
                        }
                    });
                }
            });
        }

        return alertDialog;
    }

    @Override
    public void onStart() {
        super.onStart();
        setFullScreen(calendarView);
    }

    private void setFullScreen(View view) {
        if (view == null)
            return;
        if (fullScreenFlag)
            return;
        fullScreenFlag = true;
        ViewParent parent = view.getParent();
        while (parent instanceof ViewGroup) {
            view = (View) parent;
            // setLayoutParams
            ViewGroup.LayoutParams params = view.getLayoutParams();
            if (params != null) {
                params.height = ViewGroup.LayoutParams.MATCH_PARENT;
            } else {
                params =
                        new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT);
            }
            view.setLayoutParams(params);
            parent = view.getParent();
        }
        setDialogWindowFullScreen();
    }

    public long getDateMillis() {
        return getArguments().getLong(SAVED_DATE);
    }

    public void setDateMillis(long value) {
        getArguments().putLong(SAVED_DATE, value);
    }

    public int getTodayTextId() {
        return todayTextId;
    }

    public void setTodayTextId(int todayTextId) {
        this.todayTextId = todayTextId;
    }
}