package com.omrade.alarmin;

import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

public class AboutActivity extends CustomActivity {
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.about);
        displayHomeAsUp(R.drawable.action_about);
        ((TextView) findViewById(R.id.about_version_summary)).setText("Alarmin " + BuildConfig.VERSION_NAME);
        LinearLayout links = findViewById(R.id.about_fork_links);
        // Keep both site names together on the next line if the chosen font needs more room.
        links.measure(0, 0);
        int rowWidth = links.getMeasuredWidth();
        links.addOnLayoutChangeListener((v, left, top, right, bottom, l, t, r, b) ->
                links.setOrientation(right - left < rowWidth ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL));
        findViewById(R.id.about_fork).setOnClickListener(v -> openProfile(R.string.about_fork_url));
        findViewById(R.id.about_github).setOnClickListener(v -> openProfile(R.string.about_fork_url));
        findViewById(R.id.about_profile).setOnClickListener(v -> openProfile(R.string.about_profile_url));
        findViewById(R.id.about_original).setOnClickListener(v -> openProfile(R.string.about_original_url));
    }

    private void openProfile(int url) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(getString(url))));
        } catch (ActivityNotFoundException | SecurityException e) {
            Toast.makeText(this, R.string.about_no_handler, Toast.LENGTH_SHORT).show();
        }
    }
}
