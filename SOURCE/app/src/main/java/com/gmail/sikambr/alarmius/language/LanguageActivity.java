package com.gmail.sikambr.alarmius.language;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

import android.app.ListFragment;
import android.app.LoaderManager;
import android.content.AsyncTaskLoader;
import android.content.Context;
import android.content.Loader;
import android.content.res.AssetManager;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.os.Bundle;
import android.text.TextUtils;
import android.util.DisplayMetrics;
import android.view.Menu;
import android.view.MenuInflater;
import android.view.MenuItem;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.ListView;
import android.widget.SearchView;
import android.widget.SearchView.OnCloseListener;
import android.widget.SearchView.OnQueryTextListener;

import com.gmail.sikambr.alarmius.Setup;
import com.gmail.sikambr.alarmius.CustomActivity;
import com.gmail.sikambr.alarmius.R;

public class LanguageActivity extends CustomActivity {

	public static final int LOCALE_LOADER_ID = Setup.LOADER_LANGUAGES;
	private Locale currentLocale;

	static final Locale RUSSIAN = new Locale("ru");

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);

		displayHomeAsUp(R.drawable.action_language);

		currentLocale = LanguageUtils.getCurrentLocale();
		if (currentLocale == null)
			setTitle(getTitle() + " - " + getString(R.string.by_default));
		else
			setTitle(getTitle() + " - " + getLocaleName(currentLocale, new StringBuilder()));
		if (getFragmentManager().findFragmentById(android.R.id.content) == null) {
			LocalFragment list = new LocalFragment();
			getFragmentManager().beginTransaction().add(android.R.id.content, list).commit();
		}
	}

	// getLocaleName
	public static String getLocaleName(Locale locale, StringBuilder sb) {
		sb.setLength(0);
		if (Setup.isDebug() || Setup.isDemo()) {
			sb.append(locale.toString());
			sb.append(" - ");
			sb.append(LanguageUtils.getMaxHours(locale));
			sb.append(" - ");
			sb.append(locale.getDisplayName(RUSSIAN));
			sb.append(" - ");
			sb.append(locale.getDisplayName(locale));
		} else {
			sb.append(locale.getDisplayName(locale));
		}
		return sb.toString();
	}

	/*
	 * LocaleWrapper
	 */
	static class LocaleWrapper implements Comparable<LocaleWrapper> {
		final Locale mLocale;
		final String mDisplayText;

		LocaleWrapper(Locale locale, String displayText) {
			this.mLocale = locale;
			this.mDisplayText = displayText;
		}

		@Override
		public final String toString() {
			return mDisplayText;
		}

		@Override
		public int compareTo(LocaleWrapper another) {
			if (mLocale == null)
				return -1;
			else if (another.mLocale == null)
				return 1;
			else if (Setup.isDebug() || Setup.isDemo())
				return mLocale.toString().compareTo(another.mLocale.toString());
			else
				return mDisplayText.compareTo(another.mDisplayText);
		}
	}

	/*
	 * LocalLoader
	 */
	static class LocalLoader extends AsyncTaskLoader<List<LocaleWrapper>> {

		List<LocaleWrapper> mList;

		public LocalLoader(Context context) {
			super(context);
		}

		@Override
		public List<LocaleWrapper> loadInBackground() {

			Locale[] localeList;

			if (Setup.isDemo())
				localeList = LanguageUtils.getDemoLocales();
			else localeList = Locale.getAvailableLocales();
			
			if (localeList == null)
				localeList = new Locale[0];

			Context context = getContext();
			StringBuilder sb = new StringBuilder();
			Configuration conf = new Configuration();
			DisplayMetrics metrics = new DisplayMetrics();
			AssetManager assetManager = context.getAssets();

			List<LocaleWrapper> list = new ArrayList<LocaleWrapper>(localeList.length);
			list.add(new LocaleWrapper(null, context.getString(R.string.by_default)));

			for (Locale locale : localeList) {
				conf.locale = locale;
				Resources resources = new Resources(assetManager, metrics, conf);
				if ((locale.toString().equals(resources.getString(R.string.locale_code)))) {
					list.add(new LocaleWrapper(locale, getLocaleName(locale, sb)));
				}
			}

			Collections.sort(list);

			return list;
		}

		/**
		 * Called when there is new data to deliver to the client. The super class will take care of
		 * delivering it; the implementation here just adds a little more logic.
		 */
		@Override
		public void deliverResult(List<LocaleWrapper> list) {
			if (isReset()) {
				// An async query came in while the loader is stopped. We
				// don't need the result.
				if (list != null)
					onReleaseResources(list);
			}

			List<LocaleWrapper> oldList = mList;
			mList = list;

			if (isStarted()) {
				// If the Loader is currently started, we can immediately
				// deliver its results.
				super.deliverResult(list);
			}

			// At this point we can release the resources associated with
			// 'oldApps' if needed; now that the new result is delivered we
			// know that it is no longer in use.
			if (oldList != null)
				onReleaseResources(oldList);
		}

		/**
		 * Handles a request to start the Loader.
		 */
		@Override
		protected void onStartLoading() {
			if (mList != null) {
				// If we currently have a result available, deliver it
				// immediately.
				deliverResult(mList);
			}
			if (mList == null) {
				// If the data has changed since the last time it was loaded
				// or is not currently available, start a load.
				forceLoad();
			}
		}

		// Handles a request to stop the Loader.
		@Override
		protected void onStopLoading() {
			// Attempt to cancel the current load task if possible.
			cancelLoad();
		}

		// Handles a request to cancel a load.
		@Override
		public void onCanceled(List<LocaleWrapper> list) {
			super.onCanceled(list);

			// At this point we can release the resources associated with 'apps'
			// if needed.
			onReleaseResources(list);
		}

		// Handles a request to completely reset the Loader.
		@Override
		protected void onReset() {
			super.onReset();

			// Ensure the loader is stopped
			onStopLoading();

			// At this point we can release the resources associated with 'apps'
			// if needed.
			if (mList != null) {
				onReleaseResources(mList);
				mList = null;
			}
		}

		protected void onReleaseResources(List<LocaleWrapper> list) {}
	}

	/*
	 * LocalAdapter
	 */
	static class LocalAdapter extends ArrayAdapter<LocaleWrapper> {
		// private final LayoutInflater mInflater;

		public LocalAdapter(Context context) {
			super(context, android.R.layout.simple_list_item_1, android.R.id.text1);
			// mInflater =
			// (LayoutInflater)context.getSystemService(Context.LAYOUT_INFLATER_SERVICE);
		}

		public void setData(List<LocaleWrapper> data) {
			clear();
			if (data != null) {
				addAll(data);
			}
		}

		/*
		 * // Populate new items in the list.
		 * 
		 * @Override public View getView(int position, View convertView, ViewGroup parent) { View
		 * view;
		 * 
		 * if (convertView == null) { view = mInflater.inflate(R.layout.list_item_icon_text, parent,
		 * false); } else { view = convertView; }
		 * 
		 * AppEntry item = getItem(position);
		 * ((ImageView)view.findViewById(R.id.icon)).setImageDrawable(item.getIcon());
		 * ((TextView)view.findViewById(R.id.text)).setText(item.getLabel());
		 * 
		 * return view; }
		 */
	}

	/*
	 * LocalFragment
	 */
	public static class LocalFragment extends ListFragment implements OnQueryTextListener,
			OnCloseListener, LoaderManager.LoaderCallbacks<List<LocaleWrapper>> {

		LocalAdapter mAdapter;
		SearchView mSearchView;
		String mCurFilter;

		@Override
		public void onActivityCreated(Bundle savedInstanceState) {
			super.onActivityCreated(savedInstanceState);
			setEmptyText("No languages");

			// We have a menu item to show in action bar.
			setHasOptionsMenu(true);

			// Create an empty adapter we will use to display the loaded data.
			mAdapter = new LocalAdapter(getActivity());
			setListAdapter(mAdapter);

			// Start out with a progress indicator.
			setListShown(false);

			// Prepare the loader. Either re-connect with an existing one,
			// or start a new one.
			getLoaderManager().initLoader(0, null, this);
		}

		public static class MySearchView extends SearchView {
			public MySearchView(Context context) {
				super(context);
			}

			// The normal SearchView doesn't clear its search text when
			// collapsed, so we will do this for it.
			@Override
			public void onActionViewCollapsed() {
				setQuery("", false);
				super.onActionViewCollapsed();
			}
		}

		@Override
		public void onCreateOptionsMenu(Menu menu, MenuInflater inflater) {
			// Place an action bar item for searching.
			MenuItem item = menu.add("Search");
			item.setIcon(android.R.drawable.ic_menu_search);
			item.setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM
					| MenuItem.SHOW_AS_ACTION_COLLAPSE_ACTION_VIEW);
			mSearchView = new MySearchView(getActivity());
			mSearchView.setOnQueryTextListener(this);
			mSearchView.setOnCloseListener(this);
			mSearchView.setIconifiedByDefault(true);
			item.setActionView(mSearchView);
		}

		@Override
		public boolean onQueryTextChange(String newText) {
			// Called when the action bar search text has changed. Since this
			// is a simple array adapter, we can just have it do the filtering.
			mCurFilter = !TextUtils.isEmpty(newText) ? newText : null;
			mAdapter.getFilter().filter(mCurFilter);
			return true;
		}

		@Override
		public boolean onQueryTextSubmit(String query) {
			// Don't care about this.
			return true;
		}

		@Override
		public boolean onClose() {
			if (!TextUtils.isEmpty(mSearchView.getQuery())) {
				mSearchView.setQuery(null, true);
			}
			return true;
		}

		@Override
		public void onListItemClick(ListView l, View v, int position, long id) {
			// QuickToast.show(getActivity(), "Item clicked: " + id);
			LocaleWrapper wrapper = mAdapter.getItem(position);
			LanguageUtils.setCurrentLocaleCode(getActivity(), wrapper.mLocale);
		}

		@Override
		public Loader<List<LocaleWrapper>> onCreateLoader(int id, Bundle args) {
			// This is called when a new Loader needs to be created. This
			// sample only has one Loader with no arguments, so it is simple.
			return new LocalLoader(getActivity());
		}

		@Override
		public void onLoadFinished(Loader<List<LocaleWrapper>> loader, List<LocaleWrapper> data) {
			mAdapter.setData(data);
			if (isResumed()) {
				setListShown(true);
			} else {
				setListShownNoAnimation(true);
			}
		}

		@Override
		public void onLoaderReset(Loader<List<LocaleWrapper>> loader) {
			mAdapter.setData(null);
		}

	}
}
