package com.gmail.sikambr.alib;

import android.app.Dialog;
import android.app.DialogFragment;
import android.app.FragmentManager;
import android.content.DialogInterface;
import android.os.Bundle;
import android.view.ViewGroup;
import android.view.Window;

public class CustomDialogFragment extends DialogFragment implements DialogInterface.OnClickListener {

	public static final String DIALOG_FRAGMENT_TAG = "DialogFragment";

	private static final String SAVED_ACTION = "dialog:action";
	private static final String SAVED_ID = "dialog:id";

	public int action;
	public long id;

	private OnDialogClickListener listener;

	public interface OnDialogClickListener {
		public boolean onDialogClick(CustomDialogFragment fragment, int which);
	}

	@Override
	public void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		if (savedInstanceState != null) {
			action = savedInstanceState.getInt(SAVED_ACTION);
			id = savedInstanceState.getLong(SAVED_ID);
		}
	}

	@Override
	public void onSaveInstanceState(Bundle outState) {
		super.onSaveInstanceState(outState);
		outState.putInt(SAVED_ACTION, action);
		outState.putLong(SAVED_ID, id);
	}

	public OnDialogClickListener getListener() {
		return listener;
	}

	public void setListener(OnDialogClickListener listener) {
		this.listener = listener;
	}

	// @see DialogInterface.OnClickListener#onClick
	@Override
	public void onClick(DialogInterface dialog, int which) {
		if (listener != null)
			listener.onDialogClick(this, which);
	}

	public void show(FragmentManager manager) {
		show(manager, DIALOG_FRAGMENT_TAG);
	}

	protected void setDialogWindowFullScreen() {
		Dialog dialog = getDialog();
		if (dialog == null)
			return;
		// http://stackoverflow.com/questions/7189948/full-screen-dialogfragment-in-android
		Window window = dialog.getWindow();
		if (window != null) {
			int width = ViewGroup.LayoutParams.MATCH_PARENT;
			int height = ViewGroup.LayoutParams.MATCH_PARENT;
			dialog.getWindow().setLayout(width, height);
		}
	}

}
