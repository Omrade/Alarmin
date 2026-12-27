package com.gmail.sikambr.alib.db;

import java.util.ArrayList;

import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.text.TextUtils;

import com.gmail.sikambr.alarmius.Log;

public class TableInfo {

	private String tableName;
	private ColumnInfo[] columns;
	private Corrector corrector;

	public interface Corrector {
		void onBeforeUpgrade(SQLiteDatabase db, int oldVersion, int newVersion, TableInfo tableInfo);
	}

	public TableInfo(String tableName, ColumnInfo[] columns) {
		this(tableName, columns, null);
	}

	public TableInfo(String tableName, ColumnInfo[] columns, Corrector corrector) {
		setTableName(tableName);
		setColumns(columns);
		this.corrector = corrector;
	}

	public void createTable(SQLiteDatabase db) {

		StringBuilder columnsText = new StringBuilder();
		for (ColumnInfo columnInfo : getColumns()) {
			if (columnsText.length() > 0)
				columnsText.append(",\n");
			columnsText.append(columnInfo.getColumnName());
			columnsText.append(' ');
			columnsText.append(columnInfo.getTypeName());
			if (!TextUtils.isEmpty(columnInfo.getColumnConstraint())) {
				columnsText.append(' ');
				columnsText.append(columnInfo.getColumnConstraint());
			}
		}

		if (Log.LOGD)
			Log.d(TableInfo.class, "createTable", getTableName());

		db.execSQL("DROP TABLE IF EXISTS " + getTableName());
		db.execSQL("CREATE TABLE " + getTableName() + " (" + columnsText.toString() + ");");
	}

	private boolean columnExists(SQLiteDatabase db, String columnName) {
		if (columnName == null)
			return false;
		boolean exists = false;
		Cursor cursor = db.rawQuery("pragma table_info(" + getTableName() + ");", null);
		if (cursor != null) {
			if (cursor.moveToFirst()) {
				int nameIndex = cursor.getColumnIndexOrThrow("name");
				do {
					if (columnName.equalsIgnoreCase(cursor.getString(nameIndex))) {
						exists = true;
						break;
					}
				} while (cursor.moveToNext());
			}
			cursor.close();
		}
		return exists;
	}

	public void addColumnBeforeUpgrade(SQLiteDatabase db, ColumnInfo columnInfo, String prevName) {
		addColumnBeforeUpgrade(db, columnInfo, prevName, null);
	}

	public void addColumnBeforeUpgrade(SQLiteDatabase db, ColumnInfo columnInfo, String prevName,
			String newValue) {
		if (columnInfo == null || prevName == null)
			return;
		if (!(columnExists(db, prevName) && !columnExists(db, columnInfo.getColumnName())))
			return;
		// Add column
		String s =
				String.format("ALTER TABLE %s ADD %s %s;", getTableName(),
						columnInfo.getColumnName(), columnInfo.getTypeName());
		if (Log.LOGD)
			Log.d(s);
		db.execSQL(s);
		// Update new column
		s =
				String.format("UPDATE %s SET %s = %s;", getTableName(), columnInfo.getColumnName(),
						TextUtils.isEmpty(newValue) ? prevName : newValue);
		if (Log.LOGD)
			Log.d(s);
		db.execSQL(s);
	}

	public void upgradeTable(SQLiteDatabase db, int oldVersion, int newVersion) {

		if (Log.LOGD)
			Log.d(TableInfo.class, "upgradeTable", "[1] " + getTableName());

		// Нужно запустить до создания массива prevColumns
		if (corrector != null)
			corrector.onBeforeUpgrade(db, oldVersion, newVersion, this);

		ArrayList<String> prevColumns = new ArrayList<String>();

		Cursor cursor = db.rawQuery("pragma table_info(" + getTableName() + ");", null);
		if (cursor != null) {
			if (cursor.moveToFirst()) {
				int nameIndex = cursor.getColumnIndexOrThrow("name");
				do {
					prevColumns.add(cursor.getString(nameIndex));
				} while (cursor.moveToNext());
			}
			cursor.close();
		}

		if (prevColumns.size() == 0) {
			if (Log.LOGD)
				Log.d("Upgrade table - " + getTableName() + " - table not exists");
			createTable(db);
			return;
		}

		String equalColumnsText;
		{
			StringBuilder equalColumnsBuilder = new StringBuilder();
			for (String columnName : prevColumns) {
				if (getColumnIndex(columnName) >= 0) {
					if (equalColumnsBuilder.length() > 0)
						equalColumnsBuilder.append(',');
					equalColumnsBuilder.append(columnName);
				}
			}
			equalColumnsText = equalColumnsBuilder.toString();
		}

		if (TextUtils.isEmpty(equalColumnsText)) {
			if (Log.LOGD)
				Log.d("Upgrade table - " + getTableName() + " - equal columns not found");
			createTable(db);
			return;
		}

		String tempTableName = getTableName() + "_delme";

		/*
		 * CREATE TEMPORARY TABLE t1_backup(a,b); INSERT INTO t1_backup SELECT a,b FROM t1; DROP
		 * TABLE t1; CREATE TABLE t1(a,b); INSERT INTO t1 SELECT a,b FROM t1_backup; DROP TABLE
		 * t1_backup;
		 */

		db.execSQL("DROP TABLE IF EXISTS " + tempTableName);
		db.execSQL(String.format("CREATE TEMPORARY TABLE %s(%s);", tempTableName, equalColumnsText));
		db.execSQL(String.format("INSERT INTO %s SELECT %s FROM %s;", tempTableName,
				equalColumnsText, getTableName()));
		db.execSQL(String.format("DROP TABLE %s;", getTableName()));
		createTable(db); // CREATE TABLE
		db.execSQL(String.format("INSERT INTO %1$s(%2$s) SELECT %2$s FROM %3$s;", getTableName(),
				equalColumnsText, tempTableName));
		db.execSQL(String.format("DROP TABLE %s;", tempTableName));

		if (Log.LOGD)
			Log.d(TableInfo.class, "upgradeTable", "[2] " + getTableName());

	}

	public String[] getColumnNames() {
		String[] names = new String[columns.length];
		for (int i = 0; i < columns.length; i++)
			names[i] = columns[i].getColumnName();
		return names;
	}

	public int getColumnIndex(String columnName) {
		for (int i = 0; i < columns.length; i++)
			if (columns[i].getColumnName().equalsIgnoreCase(columnName))
				return i;
		return -1;
	}

	public int getColumnIndexOrThrow(String columnName) {
		final int index = getColumnIndex(columnName);
		if (index < 0) {
			throw new IllegalArgumentException("column '" + columnName + "' does not exist");
		}
		return index;
	}

	public String getTableName() {
		return tableName;
	}

	public void setTableName(String value) {
		if (value == null)
			throw new NullPointerException("TableInfo.setTableName(null)");
		this.tableName = value;
	}

	public ColumnInfo[] getColumns() {
		return columns;
	}

	public void setColumns(ColumnInfo[] value) {
		if (value == null)
			throw new NullPointerException("TableInfo.setColumns(null)");
		this.columns = value;
	}

}
