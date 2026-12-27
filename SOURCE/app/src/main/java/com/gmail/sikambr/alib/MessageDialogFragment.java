package com.gmail.sikambr.alib;

import java.io.Serializable;

import android.app.AlertDialog;
import android.app.Dialog;
import android.content.DialogInterface;
import android.os.Bundle;
import android.os.Message;

public class MessageDialogFragment extends CustomDialogFragment {

	private static final String SAVED_PREFIX = "MessageDialog:";

	private static final String SAVED_TYPE = SAVED_PREFIX + "type";
	private static final String SAVED_TITLE = SAVED_PREFIX + "title";
	private static final String SAVED_ICON = SAVED_PREFIX + "icon";
	private static final String SAVED_MESSAGE = SAVED_PREFIX + "message";
	private static final String SAVED_BUTTON_TEXT_FMT = SAVED_PREFIX + "%s:text";
	private static final String SAVED_BUTTON_TEXT_ID_FMT = SAVED_PREFIX + "%s:textid";
	private static final String SAVED_BUTTON_MESSAGE_FMT = SAVED_PREFIX + "%s:message";

	public static int ATTENTION_TITLE_ID = android.R.string.dialog_alert_title;
	public static int ERROR_TITLE_ID = 0;
	public static int INFORMATION_TITLE_ID = 0;
	public static int CONFIRMATION_TITLE_ID = 0;

	public static int ATTENTION_ICON_ID = android.R.drawable.ic_dialog_alert;
	public static int ERROR_ICON_ID = android.R.drawable.ic_dialog_alert;
	public static int INFORMATION_ICON_ID = android.R.drawable.ic_dialog_info;
	public static int CONFIRMATION_ICON_ID = android.R.drawable.ic_dialog_alert;

	public enum ButtonKind {

		// @formatter:off
		POSITIVE(DialogInterface.BUTTON_POSITIVE), 
		NEGATIVE(DialogInterface.BUTTON_NEGATIVE), 
		NEUTRAL(DialogInterface.BUTTON_NEUTRAL); 
		// @formatter:on
		final int which;

		ButtonKind(int which) {
			this.which = which;
		}
	};

	public enum DialogType {

		// @formatter:off
		ATTENTION(ATTENTION_TITLE_ID, ATTENTION_ICON_ID), 
		ERROR(ERROR_TITLE_ID, ERROR_ICON_ID), 
		INFORMATION(INFORMATION_TITLE_ID, INFORMATION_ICON_ID), 
		CONFIRMATION(CONFIRMATION_TITLE_ID, CONFIRMATION_ICON_ID);
		// @formatter:on
		final int titleId;
		final int iconId;

		DialogType(int titleId, int iconId) {
			this.titleId = titleId;
			this.iconId = iconId;
		}
	};

	public MessageDialogFragment() {
		setArguments(new Bundle());
	}

	public static MessageDialogFragment newInstance(CharSequence message, DialogType type) {
		MessageDialogFragment fragment = new MessageDialogFragment();
		fragment.setMessage(message);
		fragment.setType(type);
		return fragment;
	}

	@Override
	public Dialog onCreateDialog(Bundle savedInstanceState) {

		AlertDialog.Builder builder = new AlertDialog.Builder(getActivity());

		Bundle args = getArguments();
		if (args == null)
			args = new Bundle();

		DialogType type = (DialogType) args.getSerializable(SAVED_TYPE);
		int icon = args.getInt(SAVED_ICON);
		CharSequence title = args.getCharSequence(SAVED_TITLE);
		CharSequence message = args.getCharSequence(SAVED_MESSAGE);

		// Message
		builder.setMessage(message);

		// Type
		if (type != null) {
			if (icon == 0) {
				icon = type.iconId;
			}
			if (title == null && type.titleId != 0) {
				title = getText(type.titleId);
			}
		}

		if (title != null)
			builder.setTitle(title);
		if (icon != 0)
			builder.setIcon(icon);

		AlertDialog dialog = builder.create();

		boolean haveButtons = false;
		for (ButtonKind kind : ButtonKind.values()) {
			CharSequence text =
					args.getCharSequence(String.format(SAVED_BUTTON_TEXT_FMT, kind.name()));
			int textId = args.getInt(String.format(SAVED_BUTTON_TEXT_ID_FMT, kind.name()));
			if (text == null && textId != 0) {
				text = getText(textId);
			}
			if (text != null) {
				haveButtons = true;
				Message msg =
						args.getParcelable(String.format(SAVED_BUTTON_MESSAGE_FMT, kind.name()));
				if (msg != null) {
					dialog.setButton(kind.which, text, msg);
				} else {
					dialog.setButton(kind.which, text, this);
				}
			}
		}
		if (!haveButtons)
			dialog.setButton(DialogInterface.BUTTON_POSITIVE, getText(android.R.string.ok), this);

		return dialog;
	}

	// Icon
	public int getIcon() {
		return getArguments().getInt(SAVED_ICON);
	}

	public void setIcon(int value) {
		getArguments().putInt(SAVED_ICON, value);
	}

	// Type
	public DialogType getType() {
		Serializable value = getArguments().getSerializable(SAVED_TYPE);
		return value instanceof DialogType ? (DialogType) value : null;
	}

	public void setType(DialogType value) {
		getArguments().putSerializable(SAVED_TYPE, value);
	}

	// Title
	public CharSequence getTitle() {
		return getArguments().getCharSequence(SAVED_TITLE);
	}

	public void setTitle(CharSequence value) {
		getArguments().putCharSequence(SAVED_TITLE, value);
	}

	// Message
	public CharSequence getMessage() {
		return getArguments().getCharSequence(SAVED_MESSAGE);
	}

	public void setMessage(CharSequence value) {
		getArguments().putCharSequence(SAVED_MESSAGE, value);
	}

	// Button
	public void setButton(ButtonKind kind, CharSequence text) {
		getArguments().putCharSequence(String.format(SAVED_BUTTON_TEXT_FMT, kind.name()), text);
	}

	public void setButton(ButtonKind kind, int textId) {
		getArguments().putInt(String.format(SAVED_BUTTON_TEXT_ID_FMT, kind.name()), textId);
	}

	public void setButtonMessage(ButtonKind kind, Message msg) {
		getArguments().putParcelable(String.format(SAVED_BUTTON_MESSAGE_FMT, kind.name()), msg);
	}

}