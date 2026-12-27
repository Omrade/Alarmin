package com.gmail.sikambr.alib;

import android.content.Context;
import android.util.AttributeSet;
import android.widget.TextView;

public class PreferenceCategoryView extends TextView {

	public PreferenceCategoryView(Context context) {
		super(context, null, android.R.attr.listSeparatorTextViewStyle);
	}

	public PreferenceCategoryView(Context context, AttributeSet attrs) {
		super(context, attrs, android.R.attr.listSeparatorTextViewStyle);
	}

	public PreferenceCategoryView(Context context, AttributeSet attrs, int defStyle) {
		super(context, attrs, defStyle);
	}

}
