package com.gmail.sikambr.alarmius.tables;

import android.net.Uri;
import android.provider.ContactsContract;

import com.gmail.sikambr.alarmius.Setup;

public interface BirthdaysTable {

	public static final Uri TABLE_CONTENT_URI = ContactsContract.Data.CONTENT_URI;
	public static final int TABLE_LOADER_ID = Setup.LOADER_BIRTHDAYS;
	
	interface Data {

		interface Columns {
			public static final String ID = ContactsContract.CommonDataKinds.Event._ID;
			public static final String CONTACT_ID =
					ContactsContract.CommonDataKinds.Event.CONTACT_ID;
			public static final String DISPLAY_NAME = ContactsContract.Contacts.DISPLAY_NAME;
			public static final String START_DATE =
					ContactsContract.CommonDataKinds.Event.START_DATE;
		}

		interface Constraints {
			// http://stackoverflow.com/questions/2482631/how-to-get-contacts-in-order-of-their-upcoming-birthdays
			public static final String DEFAULT_WHERE = String.format("%s='%s' and %s=%d",
					ContactsContract.Data.MIMETYPE,
					ContactsContract.CommonDataKinds.Event.CONTENT_ITEM_TYPE,
					ContactsContract.CommonDataKinds.Event.TYPE,
					ContactsContract.CommonDataKinds.Event.TYPE_BIRTHDAY);
			public static final String QUERY_NEXT_BIRTHDAY =
					"((substr(date('now', 'localtime'),1,4)+(case when date('now', 'localtime') <= ((substr(date('now', 'localtime'),1,4)) || substr("
							+ Columns.START_DATE
							+ ",5)) then 0 else 1 end)) || substr("
							+ Columns.START_DATE + ",5))";
			public static final String DEFAULT_ORDER = QUERY_NEXT_BIRTHDAY;
			// не нужно усложнять запрос этим: + ", " + Columns.DISPLAY_NAME;
		}

	}

}
