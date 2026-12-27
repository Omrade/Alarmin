package com.gmail.sikambr.alib.db;

public class ColumnInfo {

	private String columnName;
	private String typeName;
	private String columnConstraint;

	public ColumnInfo(String columnName, String typeName) {
		this(columnName, typeName, null);
	}

	public ColumnInfo(String columnName, String typeName, String columnConstraint) {
		setColumnName(columnName);
		setTypeName(typeName);
		setColumnConstraint(columnConstraint);
	}

	public String getColumnName() {
		return columnName;
	}

	public void setColumnName(String value) {
		if (value == null)
			throw new NullPointerException("ColumnInfo.setColumnName(null)");
		this.columnName = value;
	}

	public String getTypeName() {
		return typeName;
	}

	public void setTypeName(String value) {
		if (value == null)
			throw new NullPointerException("ColumnInfo.setTypeName(null)");
		this.typeName = value;
	}

	public String getColumnConstraint() {
		return columnConstraint;
	}

	public void setColumnConstraint(String value) {
		this.columnConstraint = value;
	}

}
