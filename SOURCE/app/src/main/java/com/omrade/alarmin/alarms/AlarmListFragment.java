package com.omrade.alarmin.alarms;

import android.app.Activity;
import android.app.ListFragment;
import android.app.LoaderManager;
import android.content.Context;
import android.content.CursorLoader;
import android.content.DialogInterface;
import android.content.Loader;
import android.database.Cursor;
import android.os.Bundle;
import android.text.format.DateUtils;
import android.view.ContextMenu;
import android.view.ContextMenu.ContextMenuInfo;
import android.view.LayoutInflater;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView.AdapterContextMenuInfo;
import android.widget.Button;
import android.widget.ListView;

import com.omrade.alarmin.CustomInfo.ActionKind;
import com.omrade.alarmin.Log;
import com.omrade.alarmin.UiSettings;
import com.omrade.alarmin.Misc;
import com.omrade.alarmin.PageFragment;
import com.omrade.alarmin.PlatformAlarm;
import com.omrade.alarmin.R;
import com.omrade.alarmin.tables.Tables;
import com.gmail.sikambr.alib.CustomDialogFragment;
import com.gmail.sikambr.alib.MessageDialogFragment;
import com.gmail.sikambr.alib.MessageDialogFragment.ButtonKind;

public class AlarmListFragment extends ListFragment implements PageFragment,
		CustomDialogFragment.OnDialogClickListener, LoaderManager.LoaderCallbacks<Cursor>,
		Tables.Alarms {
	
	private AlarmCursorAdapter mAdapter;
    private Button nearest;
    private long menuTime;
    private final Runnable tick = new Runnable() {
        public void run() {
            if (!isResumed()) return;
            mAdapter.notifyDataSetChanged();
            refreshNearest();
            nearest.postDelayed(this, 60000 - System.currentTimeMillis() % 60000);
        }
    };
    @Override public void onResume() {
        super.onResume();
        tick.run();
    }
    @Override public void onPause() {
        nearest.removeCallbacks(tick);
        super.onPause();
    }
    private void refreshNearest() {
        if (nearest == null || !isAdded()) return;
        if (!UiSettings.nearest(getActivity())) {
            nearest.setVisibility(View.GONE);
            return;
        }
        nearest.setVisibility(View.VISIBLE);
        long id = 0, time = Long.MAX_VALUE;
        String title = "";
        Cursor cursor = mAdapter.getCursor();
        if (cursor != null && !cursor.isClosed()) {
            int old = cursor.getPosition();
            cursor.moveToPosition(-1);
            while (cursor.moveToNext()) {
                long t = cursor.getLong(ColumnEnum.NEXT_MILLIS.columnIndex);
                long candidate = cursor.getLong(ColumnEnum.ID.columnIndex);
                if (t > time || (t == time && candidate >= id)
                        || !Constraints.StateParam.getParam(cursor.getInt(ColumnEnum.STATE_ID.columnIndex)).isActive()
                        || !PlatformAlarm.isPending(candidate, t)) continue;
                id = candidate;
                time = t;
                title = cursor.getString(ColumnEnum.NAME.columnIndex);
            }
            cursor.moveToPosition(old);
        }
        final long selected = id;
        nearest.setText(id == 0 ? getString(R.string.no_next) : DateUtils.formatDateTime(getActivity(), time,
            DateUtils.FORMAT_SHOW_TIME | DateUtils.FORMAT_SHOW_WEEKDAY | DateUtils.FORMAT_ABBREV_WEEKDAY)
            + (android.text.TextUtils.isEmpty(title) ? "" : "   ·   " + title));
        nearest.setOnClickListener(v -> AlarmInfoActivity.show(getActivity(), selected == 0 ? ActionKind.ADD : ActionKind.EDIT,
            selected == 0 ? Constraints.VALUE_INSERT_ID : selected));
    }

	@Override
	public View onCreateView(LayoutInflater inflater, ViewGroup container, Bundle savedInstanceState) {

		View rootView = inflater.inflate(R.layout.alarm_list, container, false);

		nearest = rootView.findViewById(R.id.nearest);
		// addAlarmButton
		Button bntAdd = (Button) rootView.findViewById(R.id.btn_add);
		bntAdd.setOnClickListener(new View.OnClickListener() {
			@Override
			public void onClick(View v) {
				AlarmInfoActivity.show(getActivity(), AlarmInfo.ActionKind.ADD, Constraints.VALUE_INSERT_ID);
			}
		});

		return rootView;
	}

	@Override
	public void onActivityCreated(Bundle savedInstanceState) {

		super.onActivityCreated(savedInstanceState);

		Activity activity = getActivity();

		setEmptyText(activity.getText(R.string.alarms_empty));

		// setHasOptionsMenu(true);

		// Adapter
		mAdapter = new AlarmCursorAdapter(activity);
		setListAdapter(mAdapter);

		// Start out with a progress indicator.
		setListShown(false);
		
		// ContextMenu
		registerForContextMenu(getListView());

		// Loader
		getLoaderManager().initLoader(TABLE_LOADER_ID, null, this);
	}

	@Override
	public boolean onOptionsItemSelected(MenuItem item) {
		switch (item.getItemId()) {
		case R.id.action_template:
			AlarmInfoActivity.show(getActivity(), ActionKind.TEMPLATE, Constraints.VALUE_TEMPLATE_ID);
			return true;
		}
		return super.onOptionsItemSelected(item);
	}

	@Override
	public void onCreateContextMenu(ContextMenu menu, View v, ContextMenuInfo menuInfo) {
		Context context = getActivity();
		switch (v.getId()) {
		case android.R.id.list:
			AlarmInfo info =
					AlarmInfo.createById(context, ((AdapterContextMenuInfo) menuInfo).id);
			if (info != null) {
				menu.setHeaderTitle(info.getDisplayName(context));
				getActivity().getMenuInflater().inflate(R.menu.alarm_list_context, menu);
				menuTime = info.getNextMillis();
				boolean pending = info.canReschedule(menuTime, false);
				menu.findItem(R.id.restart).setEnabled(pending);
				menu.findItem(R.id.skip_next).setEnabled(pending);
				{  // Shift
					boolean valid = pending && info.isSnoozeValid();
					MenuItem item = menu.findItem(R.id.shift);
					item.setEnabled(valid);
					if (valid) {
                        CharSequence title = item.getTitle();
                        title = title + ": " + Misc.distanceMillisToText(context, info.getSnoozeMinutes() * DateUtils.MINUTE_IN_MILLIS,
                                Misc.Period.MINUTE);
                        item.setTitle(title);
                    }
				}
				menu.findItem(R.id.delete).setEnabled(!info.getLockFlag());
				menu.findItem(R.id.lock).setVisible(!info.getLockFlag());
				menu.findItem(R.id.unlock).setVisible(info.getLockFlag());
			}
			return;
		}
		super.onCreateContextMenu(menu, v, menuInfo);
	}

	@Override
	public boolean onContextItemSelected(MenuItem item) {
		
		// Иначе в соседнем фрагменте может вызваться
		// http://stackoverflow.com/questions/9753213/wrong-fragment-in-viewpager-receives-oncontextitemselected-call
		if(!getUserVisibleHint())
			return false;
		
		final long recId = ((AdapterContextMenuInfo) item.getMenuInfo()).id;
		Context context = getActivity();

		switch (item.getItemId()) {
		case R.id.skip_next:
			if (!PlatformAlarm.skipSelected(context, recId, menuTime))
				android.widget.Toast.makeText(context, R.string.error, android.widget.Toast.LENGTH_SHORT).show();
			return true;
		case R.id.restart:
		case R.id.shift: {
			AlarmInfo info = AlarmInfo.createById(getActivity(), recId);
			boolean shift = item.getItemId() == R.id.shift;
			if (info == null || !info.canReschedule(menuTime, shift))
				return true;
			info.rescheduleFromCard(shift);
			info.saveFromUI(getActivity());
			return true;
		}
		case R.id.open:
			AlarmInfoActivity.show(context, AlarmInfo.ActionKind.EDIT, recId);
			return true;
		case R.id.clone:
			AlarmInfoActivity.show(context, AlarmInfo.ActionKind.CLONE, recId);
			return true;
		case R.id.delete: {
			MessageDialogFragment fragment = new MessageDialogFragment();
			fragment.setListener(this);
			fragment.setMessage(getText(R.string.alarm_delete_confirm));
			fragment.setTitle(AlarmInfo.getNameById(context, recId));
			fragment.setButton(ButtonKind.POSITIVE, android.R.string.yes);
			fragment.setButton(ButtonKind.NEGATIVE, android.R.string.no);
			fragment.action = R.id.delete;
			fragment.id = recId;
			fragment.show(getFragmentManager());
			return true;
		}
		case R.id.lock: {
			AlarmInfo info = AlarmInfo.createById(getActivity(), recId);
			if (info == null)
				return true;
			info.setLockFlag(true);
			info.save(getActivity());
			return true;
		}
		case R.id.unlock: {
			MessageDialogFragment fragment = new MessageDialogFragment();
			fragment.setListener(this);
			fragment.setMessage(getText(R.string.unlock_confirm));
			fragment.setTitle(AlarmInfo.getNameById(context, recId));
			fragment.setButton(ButtonKind.POSITIVE, android.R.string.yes);
			fragment.setButton(ButtonKind.NEGATIVE, android.R.string.no);
			fragment.action = R.id.unlock;
			fragment.id = recId;
			fragment.show(getFragmentManager());
			return true;
		}
		}

		return super.onContextItemSelected(item);
	}

	// CustomDialogFragment.OnClickListener
	@Override
	public boolean onDialogClick(CustomDialogFragment fragment, int which) {

		Context context = getActivity();

		if (which == DialogInterface.BUTTON_POSITIVE) {
			switch (fragment.action) {
			case R.id.delete: {
				long recId = fragment.id;
				AlarmInfo info = AlarmInfo.createById(context, recId);
				if (info != null)
					info.deleteFromUI(context);
				return true;
			}
			case R.id.unlock: {
				long recId = fragment.id;
				AlarmInfo info = AlarmInfo.createById(getActivity(), recId);
				if (info == null)
					return true;
				info.setLockFlag(false);
				info.save(getActivity());
				return true;
			}
			}
		}
		return false;
	}

	@Override
	public void onListItemClick(ListView l, View v, int position, long id) {
		AlarmInfoActivity.show(AlarmListFragment.this.getActivity(), AlarmInfo.ActionKind.EDIT, id);
	}

	// interface LoaderManager.LoaderCallbacks
	@Override
	public Loader<Cursor> onCreateLoader(int id, Bundle args) {
		if (Log.LOGD)
			Log.d(getClass(), "onCreateLoader");
		return new CursorLoader(AlarmListFragment.this.getActivity(),
				TABLE_CONTENT_URI, Structure.COLUMN_NAMES, 
				Constraints.WHERE_LIST_ALARMS, null, Constraints.ORDER_LIST_ALARMS);
	}

	// interface LoaderManager.LoaderCallbacks
	@Override
	public void onLoadFinished(Loader<Cursor> loader, Cursor data) {
		if (Log.LOGD)
			Log.d(getClass(), "onLoadFinished");
		mAdapter.swapCursor(data);
        refreshNearest();
		if (isResumed()) {
			setListShown(true);
		} else {
			setListShownNoAnimation(true);
		}
	}

	// interface LoaderManager.LoaderCallbacks
	@Override
	public void onLoaderReset(Loader<Cursor> loader) {
		mAdapter.swapCursor(null);
	}

	// interface PageFragment
	@Override
	public void onNewDay() {
		getLoaderManager().restartLoader(TABLE_LOADER_ID, null, this);
	}

}
