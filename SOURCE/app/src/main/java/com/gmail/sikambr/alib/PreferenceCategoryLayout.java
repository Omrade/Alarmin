package com.gmail.sikambr.alib;

import android.content.Context;
import android.util.AttributeSet;
import android.widget.LinearLayout;

public class PreferenceCategoryLayout extends LinearLayout {

	public PreferenceCategoryLayout(Context context) {
		super(context, null, android.R.attr.listSeparatorTextViewStyle);
	}

	public PreferenceCategoryLayout(Context context, AttributeSet attrs) {
		super(context, attrs, android.R.attr.listSeparatorTextViewStyle);
	}

	public PreferenceCategoryLayout(Context context, AttributeSet attrs, int defStyle) {
		super(context, attrs, defStyle);
	}

}
