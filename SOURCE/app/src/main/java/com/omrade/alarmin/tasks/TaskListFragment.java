package com.omrade.alarmin.tasks;

import android.app.Activity;
import android.app.ListFragment;
import android.app.LoaderManager;
import android.content.Context;
import android.content.CursorLoader;
import android.content.DialogInterface;
import android.content.Loader;
import android.database.Cursor;
import android.os.Bundle;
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
import com.omrade.alarmin.PageFragment;
import com.omrade.alarmin.R;
import com.omrade.alarmin.tables.Tables;
import com.gmail.sikambr.alib.CustomDialogFragment;
import com.gmail.sikambr.alib.MessageDialogFragment;
import com.gmail.sikambr.alib.MessageDialogFragment.ButtonKind;

public class TaskListFragment extends ListFragment implements PageFragment,
		CustomDialogFragment.OnDialogClickListener, LoaderManager.LoaderCallbacks<Cursor>, Tables.Tasks {

	private TaskCursorAdapter mAdapter;

	@Override
	public void onResume() {
		super.onResume();
		if (mAdapter != null) mAdapter.refreshChannels();
	}

	@Override
	public View onCreateView(LayoutInflater inflater, ViewGroup container, Bundle savedInstanceState) {

		View rootView = inflater.inflate(R.layout.task_list, container, false);

		// addButton
		Button addButton = (Button) rootView.findViewById(R.id.btn_add);
		addButton.setOnClickListener(new View.OnClickListener() {
			@Override
			public void onClick(View v) {
				TaskInfoActivity.show(getActivity(), TaskInfo.ActionKind.ADD,
						Constraints.VALUE_INSERT_ID);
			}

		});

		return rootView;
	}

	@Override
	public void onActivityCreated(Bundle savedInstanceState) {

		super.onActivityCreated(savedInstanceState);

		Activity activity = getActivity();

		setEmptyText(activity.getText(R.string.tasks_empty));

		// setHasOptionsMenu(true);

		// Adapter
		mAdapter = new TaskCursorAdapter(activity, this);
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
			TaskInfoActivity
					.show(getActivity(), ActionKind.TEMPLATE, Constraints.VALUE_TEMPLATE_ID);
			return true;
		}
		return super.onOptionsItemSelected(item);
	}

	@Override
	public void onCreateContextMenu(ContextMenu menu, View v, ContextMenuInfo menuInfo) {
		Context context = getActivity();
		switch (v.getId()) {
		case android.R.id.list:
			TaskInfo info = TaskInfo.createById(context, ((AdapterContextMenuInfo) menuInfo).id);
			if (info != null) {
				menu.setHeaderTitle(info.getDisplayName(context));
				getActivity().getMenuInflater().inflate(R.menu.task_list_context, menu);
				// 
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
		case R.id.open:
			TaskInfoActivity.show(context, TaskInfo.ActionKind.EDIT, recId);
			return true;
		case R.id.clone:
			TaskInfoActivity.show(context, TaskInfo.ActionKind.CLONE, recId);
			return true;
		case R.id.delete: {
			MessageDialogFragment fragment = new MessageDialogFragment();
			fragment.setListener(this);
			fragment.setMessage(getText(R.string.task_delete_confirm));
			fragment.setTitle(TaskInfo.getNameById(context, recId));
			fragment.setButton(ButtonKind.POSITIVE, android.R.string.yes);
			fragment.setButton(ButtonKind.NEGATIVE, android.R.string.no);
			fragment.action = R.id.delete;
			fragment.id = recId;
			fragment.show(getFragmentManager());
			return true;
		}
		case R.id.lock: {
			TaskInfo info = TaskInfo.createById(getActivity(), recId);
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
			fragment.setTitle(TaskInfo.getNameById(context, recId));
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
				TaskInfo info = TaskInfo.createById(context, recId);
				if (info != null)
					info.deleteFromUI(context);
				return true;
			}
			case R.id.unlock: {
				long recId = fragment.id;
				TaskInfo info = TaskInfo.createById(getActivity(), recId);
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

	// interface AdapterView.OnItemClickListener
	@Override
	public void onListItemClick(ListView l, View v, int position, long id) {
		TaskInfoActivity.show(TaskListFragment.this.getActivity(), TaskInfo.ActionKind.EDIT, id);
	}

	// interface LoaderManager.LoaderCallbacks
	@Override
	public Loader<Cursor> onCreateLoader(int id, Bundle args) {
		if (Log.LOGD)
			Log.d(getClass(), "onCreateLoader");
		return new CursorLoader(TaskListFragment.this.getActivity(), TABLE_CONTENT_URI,
				Structure.COLUMN_NAMES, Constraints.WHERE_LIST_TASKS, null,
				Constraints.ORDER_LIST_TASKS);
	}

	// interface LoaderManager.LoaderCallbacks
	@Override
	public void onLoadFinished(Loader<Cursor> loader, Cursor data) {
		if (Log.LOGD)
			Log.d(getClass(), "onLoadFinished");
		mAdapter.swapCursor(data);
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
