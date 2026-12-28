package com.omrade.alarmin.database;

import android.app.Activity;
import android.content.ContentProvider;
import android.content.ContentProviderClient;
import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.UriMatcher;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.net.Uri;

import com.omrade.alarmin.Log;
import com.omrade.alarmin.AlarmTimezone;
import com.omrade.alarmin.PlatformAlarm;
import com.omrade.alarmin.alarms.DirectBoot;
import com.omrade.alarmin.events.EventStore;
import com.omrade.alarmin.Setup;
import com.omrade.alarmin.settings.SettingsValues;
import com.omrade.alarmin.tables.Tables;

public class DatabaseProvider extends ContentProvider {

	private volatile DatabaseManager database;

	public static final String AUTHORITY = "com.omrade.alarmin.DatabaseProvider";

	private static final String TIMEZONE_CHANGED_TABLE = "timezone_changed";
	
	// @formatter:off
	public static final Uri CONTENT_URI_CUSTOM = Uri.parse("content://" + AUTHORITY + "/custom");
	public static final Uri CONTENT_URI_CUSTOM_ALARMS = Uri.withAppendedPath(CONTENT_URI_CUSTOM, Tables.Alarms.TABLE_NAME);
	public static final Uri CONTENT_URI_CUSTOM_TASKS = Uri.withAppendedPath(CONTENT_URI_CUSTOM, Tables.Tasks.TABLE_NAME);
	// Settings
	public static final Uri CONTENT_URI_TIMEZONE_CHANGED = Uri.parse("content://" + AUTHORITY + "/" + TIMEZONE_CHANGED_TABLE);
	public static final Uri CONTENT_URI_SETTINGS = Uri.parse("content://" + AUTHORITY + "/" + Tables.Settings.TABLE_NAME);
	public static final Uri CONTENT_URI_ALARMS = Uri.parse("content://" + AUTHORITY + "/" + Tables.Alarms.TABLE_NAME);
	public static final Uri CONTENT_URI_TASK_TRASH = Uri.parse("content://" + AUTHORITY + "/task_trash");
	public static final Uri CONTENT_URI_TASKS = Uri.parse("content://" + AUTHORITY + "/" + Tables.Tasks.TABLE_NAME);
	// @formatter:on

	public static final Uri[] CONTENT_URI_REFRESH_AFTER_REOPEN = { CONTENT_URI_ALARMS,
			CONTENT_URI_TASKS, CONTENT_URI_TASK_TRASH, CONTENT_URI_SETTINGS, EventStore.URI };

	private static final int MATCH_URI_CUSTOM = 10;
	private static final int MATCH_URI_TIMEZONE_CHANGED = 15;
	private static final int MATCH_URI_SETTINGS = 20;
	private static final int MATCH_URI_ALARMS = 30;
	private static final int MATCH_URI_TASKS = 40;
	private static final int MATCH_URI_TASK_TRASH = 41;

	public static final String MIME_TYPE_DIR = ContentResolver.CURSOR_DIR_BASE_TYPE
			+ "/vnd.omrade.alarmin";
	public static final String MIME_TYPE_ITEM = ContentResolver.CURSOR_ITEM_BASE_TYPE
			+ "/vnd.omrade.alarmin";

	private static final UriMatcher uriMatcher = buildUriMatcher();

	private static UriMatcher buildUriMatcher() {
		UriMatcher matcher = new UriMatcher(UriMatcher.NO_MATCH);

		matcher.addURI(AUTHORITY, "custom/*", MATCH_URI_CUSTOM);
		matcher.addURI(AUTHORITY, TIMEZONE_CHANGED_TABLE, MATCH_URI_TIMEZONE_CHANGED);
		matcher.addURI(AUTHORITY, Tables.Settings.TABLE_NAME, MATCH_URI_SETTINGS);
		matcher.addURI(AUTHORITY, Tables.Alarms.TABLE_NAME, MATCH_URI_ALARMS);
		matcher.addURI(AUTHORITY, Tables.Tasks.TABLE_NAME, MATCH_URI_TASKS);
		matcher.addURI(AUTHORITY, "task_trash", MATCH_URI_TASK_TRASH);

		return matcher;
	}

	@Override
	public boolean onCreate() {
		database = new DatabaseManager(getContext());
		return true;
	}

	private static DatabaseProvider getProvider(Activity activity) {
		DatabaseProvider provider;
		ContentProviderClient client =
				activity.getContentResolver().acquireContentProviderClient(
						DatabaseProvider.AUTHORITY);
		try {
			provider = (DatabaseProvider) client.getLocalContentProvider();
			if (provider == null)
				throw new NullPointerException("getLocalContentProvider() returns null");
		} finally {
			client.close();
		}
		return provider;
	}

	public static String getCurrentDatabaseName(Activity activity) {
		return getProvider(activity).database.helper.getDatabaseName();
	}

	public static void reopenDatabase(Activity activity) {
		DatabaseProvider provider = getProvider(activity);
		DatabaseManager newDatabase = new DatabaseManager(provider.getContext());
		// Do not discard the old connection until the new database and settings are readable.
		try {
			newDatabase.getWritable();
		} catch (RuntimeException error) {
			newDatabase.close();
			throw error;
		}
		DatabaseManager previous = provider.database;
		provider.database = newDatabase;
		if (previous != null) previous.close();
		PlatformAlarm.databaseReopened(activity);
		// send to Receivers
		activity.sendBroadcast(new Intent(Setup.INTENT_ACTION_DATABASE_REOPENED).setPackage(activity.getPackageName()));
		// update data
		ContentResolver resolver = provider.getContext().getContentResolver();
		for (Uri uri : CONTENT_URI_REFRESH_AFTER_REOPEN) {
			resolver.notifyChange(uri, null, false);
		}
	}

	@Override
	public String getType(Uri uri) {
		switch (uriMatcher.match(uri)) {
		case MATCH_URI_CUSTOM:
		case MATCH_URI_SETTINGS:
		case MATCH_URI_ALARMS:
		case MATCH_URI_TASKS:
		case MATCH_URI_TASK_TRASH:
			return MIME_TYPE_DIR;

		default:
			throw new IllegalArgumentException("Unknown Uri: " + uri);
		}
	}

	@Override
	public Cursor query(Uri uri, String[] columns, String where, String[] whereArgs,
			String sortOrder) {

		if (Log.LOGD)
			Log.d(getClass(), "query", uri.getLastPathSegment());

		SQLiteDatabase db = database.getReadable();
		assert db != null;

		// Also filter the silent URI used by TaskReminders. Old pending intents must
		// never see rows in the trash, even between deleting and rescheduling.
		if (Tables.Tasks.TABLE_NAME.equals(uri.getLastPathSegment()))
			where = and("trashed_at=0", where);

		switch (uriMatcher.match(uri)) {
		case MATCH_URI_CUSTOM: {
			return db.query(uri.getLastPathSegment(), columns, where, whereArgs, null, null,
					sortOrder);
		}
		case MATCH_URI_SETTINGS: {
			return db.query(Tables.Settings.TABLE_NAME, columns, where, whereArgs, null, null,
					sortOrder);
		}
		case MATCH_URI_ALARMS:
		case MATCH_URI_TASKS:
		case MATCH_URI_TASK_TRASH: {
			String table = uri.getLastPathSegment();
			if (uriMatcher.match(uri) == MATCH_URI_TASK_TRASH) {
				table = Tables.Tasks.TABLE_NAME;
				where = and("trashed_at>0", where);
			}
			Cursor cursor = db.query(table, columns, where, whereArgs, null, null, sortOrder);
			Context context = getContext();
			assert context != null;
			cursor.setNotificationUri(context.getContentResolver(), uri);
			return cursor;
		}
		default:
			throw new IllegalArgumentException("Unknown Uri: " + uri);
		}
	}

	private static String and(String guard, String where) {
		return where == null || where.isEmpty() ? guard : guard + " AND (" + where + ")";
	}

	private static void checkParent(SQLiteDatabase db, ContentValues values) {
		if (values == null || !values.containsKey("parent_id")) return;
		long parent = values.getAsLong("parent_id");
		if (parent == 0) return;
		try (Cursor row = db.rawQuery("SELECT 1 FROM tasks WHERE _id=? AND _id>0 "
				+ "AND parent_id=0 AND trashed_at=0 AND lock_flag=0", new String[]{Long.toString(parent)})) {
			if (!row.moveToFirst()) throw new IllegalStateException("Parent task is unavailable");
		}
	}

	/** Process-local contract used by the scheduler and by the snapshot reader. */
	public SQLiteDatabase getSchedulingDatabase() {
		return database.getWritable();
	}

	@Override
	public Uri insert(Uri uri, ContentValues initialValues) {
		boolean guarded = DirectBoot.beginWrite(this, uri);
		try {
			return insertInternal(uri, initialValues);
		} finally {
			DirectBoot.endWrite(this, guarded);
		}
	}

	private Uri insertInternal(Uri uri, ContentValues initialValues) {

		if (Log.LOGD)
			Log.d(getClass(), "insert", "[1] " + uri.getLastPathSegment());

		SQLiteDatabase db = database.getWritable();
		assert db != null;

		boolean notifyUri = true;

		db.beginTransaction();
		try {

			if (Tables.Tasks.TABLE_NAME.equals(uri.getLastPathSegment()))
				checkParent(db, initialValues);
			switch (uriMatcher.match(uri)) {
			case MATCH_URI_CUSTOM: {
				uri = ContentUris.withAppendedId(uri, db.insertOrThrow(uri.getLastPathSegment(), null, initialValues));
				notifyUri = false;
				break;
			}
			case MATCH_URI_ALARMS:
			case MATCH_URI_TASKS: {
				String table = uri.getLastPathSegment();
				ContentValues values =
						(initialValues != null) ? new ContentValues(initialValues)
								: new ContentValues();
				long rowId = db.insertOrThrow(table, null, values);
				uri = ContentUris.withAppendedId(uri, rowId);
				break;
			}
			default:
				throw new IllegalArgumentException("Unknown URI " + uri);
			}
			DirectBoot.beforeCommit(this, db);
			db.setTransactionSuccessful();
		} finally {
			db.endTransaction();
		}

		if (Log.LOGD)
			Log.d(getClass(), "insert", "[2]");

		if (notifyUri) {
			ContentResolver resolver = getContext().getContentResolver();
			assert resolver != null;
			resolver.notifyChange(uri, null, false);
		}

		return uri;
	}

	/*
	 * update
	 */
	@Override
	public int update(Uri uri, ContentValues values, String where, String[] whereArgs) {
		boolean guarded = DirectBoot.beginWrite(this, uri);
		try {
			return updateInternal(uri, values, where, whereArgs);
		} finally {
			DirectBoot.endWrite(this, guarded);
		}
	}

	private int updateInternal(Uri uri, ContentValues values, String where, String[] whereArgs) {

		if (Log.LOGD)
			Log.d(getClass(), "update", "[1] " + uri.getLastPathSegment());

		SQLiteDatabase db = database.getWritable();
		assert db != null;

		ContentResolver resolver = getContext().getContentResolver();
		assert resolver != null;

		boolean notifyUri = true;
		int count;

		db.beginTransaction();
		try {

			if (Tables.Tasks.TABLE_NAME.equals(uri.getLastPathSegment()))
				where = and("trashed_at=0", where);
			switch (uriMatcher.match(uri)) {
			case MATCH_URI_CUSTOM: {
				count = db.update(uri.getLastPathSegment(), values, where, whereArgs);
				notifyUri = false;
				break;
			}
			case MATCH_URI_TIMEZONE_CHANGED: {
				
				AlarmTimezone.rebase(getContext(), java.time.ZoneId.systemDefault());
				resolver.notifyChange(CONTENT_URI_ALARMS, null, false);
				count = 0;
				break;
			}
			case MATCH_URI_SETTINGS: {
				Cursor cursor =
						db.query(Tables.Settings.TABLE_NAME,
								new String[] { Tables.Settings.Columns.ID }, where, whereArgs,
								null, null, null);
				boolean exists = false;
				if (cursor != null) {
					exists = cursor.moveToFirst();
					cursor.close();
				}
				if (!exists) {
					count = 1;
					values.put(Tables.Settings.Columns.ID, Tables.Settings.Constraints.VALID_ID);
					db.insertOrThrow(Tables.Settings.TABLE_NAME, null, values);
				} else {
					count = db.update(Tables.Settings.TABLE_NAME, values, where, whereArgs);
				}
				SettingsValues.update(db);
				// log.isEnanabled ? #id : ""
				resolver.notifyChange(CONTENT_URI_ALARMS, null, false);
				resolver.notifyChange(CONTENT_URI_TASKS, null, false);
				break;
			}
			case MATCH_URI_ALARMS:
			case MATCH_URI_TASKS: {
				count = db.update(uri.getLastPathSegment(), values, where, whereArgs);
				break;
			}
			default:
				throw new IllegalArgumentException("Unknown URI " + uri);
			}
			DirectBoot.beforeCommit(this, db);
			db.setTransactionSuccessful();
		} finally {
			db.endTransaction();
		}

		if (Log.LOGD)
			Log.d(getClass(), "update", "[2]");

		if (notifyUri)
			resolver.notifyChange(uri, null, false);

		return count;
	}

	/*
	 * delete
	 */
	@Override
	public int delete(Uri uri, String where, String[] whereArgs) {
		boolean guarded = DirectBoot.beginWrite(this, uri);
		try {
			return deleteInternal(uri, where, whereArgs);
		} finally {
			DirectBoot.endWrite(this, guarded);
		}
	}

	private int deleteInternal(Uri uri, String where, String[] whereArgs) {

		if (Log.LOGD)
			Log.d(getClass(), "delete", "[1] " + uri.getLastPathSegment());

		SQLiteDatabase db = database.getWritable();
		assert db != null;

		int count;
		boolean notifyUri = true;

		db.beginTransaction();
		try {
			// Only internal cleanup uses SQL DELETE. User actions go through TaskActions.
			if (Tables.Tasks.TABLE_NAME.equals(uri.getLastPathSegment()))
				where = and("(_id=0 OR NOT EXISTS (SELECT 1 FROM tasks child WHERE child.parent_id=tasks._id))", where);
			switch (uriMatcher.match(uri)) {
			case MATCH_URI_CUSTOM: {
				count = db.delete(uri.getLastPathSegment(), where, whereArgs);
				notifyUri = false;
				break;
			}
			case MATCH_URI_ALARMS:
			case MATCH_URI_TASKS: {
				count = db.delete(uri.getLastPathSegment(), where, whereArgs);
				break;
			}
			default:
				throw new IllegalArgumentException("Unknown URI " + uri);
			}
			DirectBoot.beforeCommit(this, db);
			db.setTransactionSuccessful();
		} finally {
			db.endTransaction();
		}

		if (Log.LOGD)
			Log.d(getClass(), "delete", "[2]");

		if (notifyUri) {
			ContentResolver resolver = getContext().getContentResolver();
			assert resolver != null;
			resolver.notifyChange(uri, null, false);
		}

		return count;
	}

}
