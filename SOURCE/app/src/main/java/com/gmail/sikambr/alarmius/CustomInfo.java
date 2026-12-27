package com.gmail.sikambr.alarmius;

import java.io.Serializable;

import android.content.ContentResolver;
import android.content.Context;
import android.database.Cursor;
import android.database.DatabaseUtils;
import android.net.Uri;
import android.os.Parcel;
import android.os.Parcelable;
import android.text.TextUtils;

import com.gmail.sikambr.alarmius.tables.CustomTable;
import com.gmail.sikambr.alib.QuickToast;

abstract public class CustomInfo implements Parcelable {

    public static final String INFO_KEY = "info";
	public static final String ACTION_KIND = "actionKind";

	private long id;

	private boolean testing;
	private boolean templating;

	protected int changeFields = 0;

	public enum ActionKind {
		ADD, EDIT, CLONE, TEMPLATE;
		public static ActionKind convertFrom(Serializable serializable) {
			if (serializable instanceof ActionKind)
				return (ActionKind) serializable;
			else
				return ActionKind.ADD;
		}
	};

	@Override
    public int hashCode() {
        return Long.valueOf(id).hashCode();
    }

	@Override
    public boolean equals(Object o) {
        return (o instanceof CustomInfo) && (((CustomInfo) o).id == id);
    }

    abstract public void refreshReceiver(Context context, String stack);

	abstract public void readFromCursor(Cursor cursor);

	public void readFromParcel(Parcel source) {
		id = source.readLong();
		testing = source.readInt() == 1;
		templating = source.readInt() == 1;
		changeFields = source.readInt();
	}

	public void writeToParcel(Parcel dest, int flags) {
		dest.writeLong(id);
		dest.writeInt(testing ? 1 : 0);
		dest.writeInt(templating ? 1 : 0);
		dest.writeInt(changeFields);
	}

	public boolean readFromTemplate(Context context, Uri uri) {
		boolean exists = false;
		String where = CustomTable.Columns.ID + '=' + CustomTable.Constraints.VALUE_TEMPLATE_ID;
		Cursor cursor = context.getContentResolver().query(uri, null, where, null, null);
		if (cursor != null) {
			if (cursor.moveToFirst()) {
				exists = true;
				readFromCursor(cursor);
			}
			cursor.close();
		}
		return exists;
	}

	abstract public void setDefaultValues(Context context);

	protected static <T extends CustomInfo> T createByDefault(Context context, Class<T> clazz) {
		T info;
		try {
			info = clazz.newInstance();
		} catch (Exception e) {
			UserLog.showError(context, e);
			return null;
		}
		info.setDefaultValues(context);
		return info;
	}

	protected static <T extends CustomInfo> T createById(Context context, long id, Class<T> clazz,
			Uri uri) {
		if (id != CustomTable.Constraints.VALUE_INSERT_ID) {
			String where = CustomTable.Columns.ID + '=' + id;
			Cursor cursor = context.getContentResolver().query(uri, null, where, null, null);
			if (cursor != null) {
				if (cursor.moveToFirst()) {
					T info;
					try {
						info = clazz.newInstance();
					} catch (Exception e) {
						UserLog.showError(context, e);
						return null;
					}
					info.readFromCursor(cursor);
					return info;
				}
				cursor.close();
			}
		}
		if (id > 0)
			UserLog.showError(context, clazz.getSimpleName() + ": " + context.getString(R.string.record_not_found_fmt, id));
		return null;
	}

	protected static <T extends CustomInfo> T createFor(Context context, ActionKind action,
			long id, Class<T> clazz, Uri uri) {
		T info = null;
		switch (action) {
		case EDIT:
			return createById(context, id, clazz, uri);
		case TEMPLATE:
			info = createById(context, CustomTable.Constraints.VALUE_TEMPLATE_ID, clazz, uri);
			if (info == null)
				info = createByDefault(context, clazz);
			info.setTemplating(true);
			return info;
		case CLONE:
			info = createById(context, id, clazz, uri);
			if (info != null) {
				info.setId(CustomTable.Constraints.VALUE_INSERT_ID);
				info.setLockFlag(false);
				String name = info.getName();
				if (!TextUtils.isEmpty(name)) {
					final String delim = "#";
					int pos = name.lastIndexOf(delim);
					int lastIndex = 0;
					if (pos != -1
							&& (lastIndex = Misc.parseInt(name.substring(pos + delim.length()), 0)) > 0)
						name = name.substring(0, pos).trim();
					if (lastIndex <= 0)
						lastIndex = 0;
					for (int index = lastIndex + 1; index < 128000; index++) {
						String newName = name + " " + delim + index;
						Cursor cursor = null;
						try {
							cursor =
									context.getContentResolver().query(
											uri,
											new String[] { CustomTable.Columns.ID },
											CustomTable.Columns.NAME + "="
													+ DatabaseUtils.sqlEscapeString(newName), null,
											null);
							if (cursor != null && cursor.moveToFirst())
								continue;
						} catch (Exception e) {
							break;
						} finally {
							if (cursor != null)
								cursor.close();
						}
						name = newName;
						break;
					}
					info.setName(name);
				}
			}
			return info;
		}
		if (info == null) {
			info = createByDefault(context, clazz);
			info.setId(CustomTable.Constraints.VALUE_INSERT_ID);
		}
		return info;
	}

	protected static String getNameById(Context context, long id, Uri uri) {
		String name = null;
		String where = CustomTable.Columns.ID + '=' + id;
		Cursor cursor =
				context.getContentResolver().query(uri, new String[] { CustomTable.Columns.NAME },
						where, null, null);
		if (cursor != null) {
			if (cursor.moveToFirst())
				name = cursor.getString(0);
			cursor.close();
		}
		return name;
	}

	protected boolean deleteEx(Context context, boolean informUser, Uri uri) {

		assert context != null;
		ContentResolver resolver = context.getContentResolver();
		assert resolver != null;

		if (id < 1) {
			UserLog.showError(context, context.getString(R.string.invalid_record_id_fmt, id));
			return false;
		}

		try {
			String where = CustomTable.Columns.ID + "=" + id;
			if (resolver.delete(uri, where, null) == 0) {
				UserLog.showError(context,
						context.getString(R.string.cannot_delete_record_fmt, id));
				return false;
			}
		} catch (Exception e) {
			UserLog.showError(context, context.getString(R.string.cannot_delete_record_fmt, id), e);
			return false;
		} finally {
			refreshReceiver(context, getClass().getSimpleName() + ".deleteEx()");
		}

		if (informUser) {
			QuickToast.show(context, context.getString(R.string.task_deleted));
		}

		return true;
	}

	
	
	public long getId() {
		return id;
	}

	public void setId(long id) {
		this.id = id;
	}

	abstract public void setLockFlag(boolean value);

	abstract public String getName();

	abstract public void setName(CharSequence value);

	public boolean isTesting() {
		return testing;
	}

	@Override
	public int describeContents() {
		return 0;
	}

	public void setTesting(boolean testing) {
		this.testing = testing;
	}

	public boolean isTemplating() {
		return templating;
	}

	public void setTemplating(boolean templating) {
		this.templating = templating;
	}

}
