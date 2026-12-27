package com.gmail.sikambr.alarmius.birthdays;

import android.Manifest;
import android.app.ListFragment;
import android.app.LoaderManager;
import android.content.Context;
import android.content.CursorLoader;
import android.content.Intent;
import android.content.Loader;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.provider.ContactsContract;
import android.text.TextUtils;
import android.view.Menu;
import android.view.MenuInflater;
import android.view.MenuItem;
import android.view.View;
import android.widget.ListView;
import android.widget.SearchView;
import android.widget.SearchView.OnQueryTextListener;
import android.widget.SimpleCursorAdapter;
import android.widget.TextView;

import com.gmail.sikambr.alarmius.Log;
import com.gmail.sikambr.alarmius.PageFragment;
import com.gmail.sikambr.alarmius.R;
import com.gmail.sikambr.alarmius.tables.Tables;
import com.gmail.sikambr.alib.AppUtils;

public class BirthdayListFragment extends ListFragment implements OnQueryTextListener,
		LoaderManager.LoaderCallbacks<Cursor>, PageFragment,
		Tables.Birthdays {

	int emptyTextResId = R.string.birthdays_empty;

	// This is the Adapter being used to display the list's data.
	SimpleCursorAdapter mAdapter;
	LocalViewBinder mViewBinder;

	// If non-null, this is the current filter the user has provided.
	String mCurFilter;

	@Override
	public void onActivityCreated(Bundle savedInstanceState) {
		super.onActivityCreated(savedInstanceState);

		// Give some text to display if there is no data. In a real
		// application this would come from a resource.
		updateEmptyText();
		setEmptyText(getActivity().getText(R.string.birthdays_empty));

		// We have a menu item to show in action bar.
		// setHasOptionsMenu(true);

		// Create an empty adapter we will use to display the loaded data.
		mAdapter =
				new SimpleCursorAdapter(getActivity(), android.R.layout.simple_list_item_2, null,
						new String[] { Data.Columns.DISPLAY_NAME,
					Data.Columns.START_DATE }, new int[] { android.R.id.text1,
								android.R.id.text2 }, 0);
		mAdapter.setViewBinder(mViewBinder = new LocalViewBinder(getActivity()));
		setListAdapter(mAdapter);

		// Start out with a progress indicator.
		setListShown(false);

		// Prepare the loader. Either re-connect with an existing one,
		// or start a new one.
		getLoaderManager().initLoader(TABLE_LOADER_ID, null, this);
	}

	@Override
	public void onStart() {
		if (Log.LOGD)
			Log.d(getClass(), "onStart");
		super.onStart();
	}

	@Override
	public void onResume() {
		if (Log.LOGD)
			Log.d(getClass(), "onResume");
		super.onResume();
	}

	@Override
	public void onCreateOptionsMenu(Menu menu, MenuInflater inflater) {
		// Place an action bar item for searching.
		MenuItem item = menu.add("Search");
		item.setIcon(android.R.drawable.ic_menu_search);
		item.setIcon(android.R.drawable.ic_menu_search);
		item.setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM
				| MenuItem.SHOW_AS_ACTION_COLLAPSE_ACTION_VIEW);
		SearchView sv = new SearchView(getActivity());
		sv.setOnQueryTextListener(this);
		item.setActionView(sv);
	}

	public boolean onQueryTextChange(String newText) {
		// Called when the action bar search text has changed. Update
		// the search filter, and restart the loader to do a new query
		// with this filter.
		mCurFilter = !TextUtils.isEmpty(newText) ? newText : null;
		getLoaderManager().restartLoader(TABLE_LOADER_ID, null, this);
		return true;
	}

	@Override
	public boolean onQueryTextSubmit(String query) {
		// Don't care about this.
		return true;
	}

	/*
	 * @see android.app.ListFragment#onListItemClick(android.widget.ListView, android.view.View,
	 * int, long)
	 */
	@Override
	public void onListItemClick(ListView l, View v, int position, long id) {
		Object object = mAdapter.getItem(position);
		if (object instanceof Cursor) {
			@SuppressWarnings("resource")
			Cursor cursor = (Cursor) object;
			Intent intent = new Intent(Intent.ACTION_VIEW);
			Uri uri =
					Uri.withAppendedPath(ContactsContract.Contacts.CONTENT_URI, String
							.valueOf(cursor.getLong(cursor
									.getColumnIndexOrThrow(Data.Columns.CONTACT_ID))));
			intent.setData(uri);
			startActivity(intent);
		}
	}

	private synchronized void setEmptyText(int resId) {
		if (emptyTextResId != resId) {
			emptyTextResId = resId;
			updateEmptyText();
		}
	}

	private void updateEmptyText() {
        if (getView() != null) // костыль
		    setEmptyText(getActivity().getText(emptyTextResId));
/* Костыль:
2016-01-19 08:49:28.847+0600 java.lang.IllegalStateException: Content view not yet created
	at android.app.ListFragment.ensureList(ListFragment.java:386)
	at android.app.ListFragment.setEmptyText(ListFragment.java:290)
	at com.gmail.sikambr.alarmius.birthdays.BirthdayListFragment.updateEmptyText(BirthdayListFragment.java:133)
	at com.gmail.sikambr.alarmius.birthdays.BirthdayListFragment.onCreateLoader(BirthdayListFragment.java:162)
	at android.app.LoaderManagerImpl.createLoader(LoaderManager.java:500)
	at android.app.LoaderManagerImpl.createAndInstallLoader(LoaderManager.java:509)
	at android.app.LoaderManagerImpl.restartLoader(LoaderManager.java:656)
	at com.gmail.sikambr.alarmius.birthdays.BirthdayListFragment.onNewDay(BirthdayListFragment.java:210)
	at com.gmail.sikambr.alarmius.MainActivity$LocalPagerAdapter.newDay(MainActivity.java:558)
	at com.gmail.sikambr.alarmius.MainActivity.onStart(MainActivity.java:212)
	at android.app.Instrumentation.callActivityOnStart(Instrumentation.java:1137)
	at android.app.Activity.performStart(Activity.java:4480)
	at android.app.Activity.performRestart(Activity.java:4531)
	at android.app.ActivityThread.handleSleeping(ActivityThread.java:2958)
	at android.app.ActivityThread.access$2600(ActivityThread.java:128)
	at android.app.ActivityThread$H.handleMessage(ActivityThread.java:1282)
	at android.os.Handler.dispatchMessage(Handler.java:99)
	at android.os.Looper.loop(Looper.java:137)
	at android.app.ActivityThread.main(ActivityThread.java:4517)
	at java.lang.reflect.Method.invokeNative(Native Method)
	at java.lang.reflect.Method.invoke(Method.java:511)
	at com.android.internal.os.ZygoteInit$MethodAndArgsCaller.run(ZygoteInit.java:993)
	at com.android.internal.os.ZygoteInit.main(ZygoteInit.java:760)
	at dalvik.system.NativeStart.main(Native Method)
 */
	}

	/*
	 * @see android.app.LoaderManager.LoaderCallbacks#onCreateLoader(int, android.os.Bundle)
	 */
	@Override
	public Loader<Cursor> onCreateLoader(int id, Bundle args) {
		// This is called when a new Loader needs to be created. This
		// sample only has one Loader, so we don't care about the ID.
		// First, pick the base URI to use depending on whether we are
		// currently filtering.

		if (Log.LOGD)
			Log.d(getClass(), "onCreateLoader");
		/*
		 * if (mCurFilter != null) { baseUri = Uri.withAppendedPath(
		 * ContactsContract.Data.CONTENT_FILTER_URI, Uri.encode(mCurFilter)); } else { baseUri =
		 * ContactsContract.Data.CONTENT_URI; }
		 */

		if (!AppUtils.hasSelfPermission(getActivity(), Manifest.permission.READ_CONTACTS)) {
			setListShown(true);
			setEmptyText(R.string.birthdays_no_permission_to_contacts);
			if (Log.LOGD)
				Log.d(getClass(), "Denied: " + Manifest.permission.READ_CONTACTS);
			return null;
		}
		setEmptyText(R.string.birthdays_empty);

		return new CursorLoader(getActivity(), TABLE_CONTENT_URI, new String[] {
			Data.Columns.ID, Data.Columns.CONTACT_ID,
			Data.Columns.DISPLAY_NAME, Data.Columns.START_DATE },
			Data.Constraints.DEFAULT_WHERE, null, Data.Constraints.DEFAULT_ORDER);
	}

	/*
	 * @see android.app.LoaderManager.LoaderCallbacks#onLoadFinished(android.content.Loader,
	 * java.lang.Object)
	 */
	@Override
	public void onLoadFinished(Loader<Cursor> loader, Cursor data) {

		if (Log.LOGD)
			Log.d(getClass(), "onLoadFinished");

		// Swap the new cursor in. (The framework will take care of closing the
		// old cursor once we return.)
		mAdapter.swapCursor(data);

		// The list should now be shown.
		if (isResumed()) {
			setListShown(true);
		} else {
			setListShownNoAnimation(true);
		}
	}

	/*
	 * @see android.app.LoaderManager.LoaderCallbacks#onLoaderReset(android.content.Loader)
	 */
	@Override
	public void onLoaderReset(Loader<Cursor> loader) {
		// This is called when the last Cursor provided to onLoadFinished()
		// above is about to be closed. We need to make sure we are no
		// longer using it.
		mAdapter.swapCursor(null);
	}

	/*
	 * @see com.gmail.sikambr.alarmius.PageFragment#onNewDay()
	 */
	@Override
	public void onNewDay() {
		if (mViewBinder != null)
			mViewBinder.builder.onNewDay();
		getLoaderManager().restartLoader(TABLE_LOADER_ID, null, this);
	}

	/*
	 * LocalViewBinder
	 */
	static class LocalViewBinder implements SimpleCursorAdapter.ViewBinder {

		final BirthdayBuilder builder;
		
		LocalViewBinder(Context context) {
			builder = new BirthdayBuilder(context);
		}

		@Override
		public boolean setViewValue(View view, Cursor cursor, int columnIndex) {

			if (view.getId() == android.R.id.text2 && view instanceof TextView) {
				if (builder.newBirthday(cursor.getString(columnIndex))) {
					((TextView) view).setText(builder.getListItemText());
					return true;
				}
			}

			return false;
		}

	}

}