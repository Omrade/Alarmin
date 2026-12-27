package com.gmail.sikambr.alarmius;

import android.view.View;
import android.widget.AdapterView;
import android.widget.SeekBar;
import android.widget.AdapterView.OnItemSelectedListener;

public class CustomPreferencesActivity extends CustomActivity {

	protected boolean canViewChanged = false;
	
	@Override
	protected void onResume() {
		super.onResume();
		canViewChanged = true;
		viewChanged(null);
	}

	protected void viewChanged(View view) {}

	// SpinnerItemSelectedListener
	public class SpinnerItemSelectedListener implements OnItemSelectedListener {
		@Override
		public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
			viewChanged(parent);
		}

		@Override
		public void onNothingSelected(AdapterView<?> parent) {}
	}

	// SeekBarChangeListener
	public class SeekBarChangeListener implements SeekBar.OnSeekBarChangeListener {

		@Override
		public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
			if (fromUser)
				viewChanged(seekBar);
		}

		@Override
		public void onStartTrackingTouch(SeekBar seekBar) {}

		@Override
		public void onStopTrackingTouch(SeekBar seekBar) {}

	}

}
