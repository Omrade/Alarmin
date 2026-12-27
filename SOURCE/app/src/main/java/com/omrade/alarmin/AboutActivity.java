package com.omrade.alarmin;

import android.os.Bundle;
import android.widget.TextView;

public class AboutActivity extends CustomActivity {
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.about);
        displayHomeAsUp(R.drawable.action_about);
        ((TextView) findViewById(R.id.about_version_summary)).setText("Alarmin " + BuildConfig.VERSION_NAME);
    }
}
