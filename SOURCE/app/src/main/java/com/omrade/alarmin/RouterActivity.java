package com.omrade.alarmin;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import com.omrade.alarmin.expressive.ExpressiveMainActivity;

/** Only a known tab is routed. External flags, data and components are never forwarded. */
public final class RouterActivity extends Activity {
    public static Intent intent(Context context, int tab) {
        return new Intent(context, RouterActivity.class).putExtra("tab", tab);
    }
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        UiSettings.applyIcon(this);
        int page = 0;
        if (getComponentName().getClassName().equals(RouterActivity.class.getName())) {
            int requested = getIntent().getIntExtra("tab", 0);
            if ((requested == 1 && UiSettings.tasks(this)) || (requested == 2 && UiSettings.events(this))) page = requested;
        }
        Intent next = new Intent(this, UiSettings.expressive(this) ? ExpressiveMainActivity.class : MainActivity.class);
        startActivity(next.putExtra("tab", page).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP));
        finish();
    }
}
