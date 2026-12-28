package com.omrade.alarmin.tasks;

import android.app.AlertDialog;
import android.app.Dialog;
import android.app.DialogFragment;
import android.app.LoaderManager;
import android.content.CursorLoader;
import android.content.Loader;
import android.database.Cursor;
import android.os.Bundle;
import android.widget.ListView;
import android.widget.SimpleCursorAdapter;
import android.widget.Toast;

import com.omrade.alarmin.R;
import com.omrade.alarmin.database.DatabaseProvider;

/** The trash uses its own URI and loader so hidden rows cannot leak into the normal list. */
public final class TaskTrashDialog extends DialogFragment implements LoaderManager.LoaderCallbacks<Cursor> {
    private SimpleCursorAdapter adapter;
    private AlertDialog choice;

    @Override public Dialog onCreateDialog(Bundle state) {
        ListView list = new ListView(getActivity());
        adapter = new SimpleCursorAdapter(getActivity(), android.R.layout.simple_list_item_1, null,
                new String[]{"name"}, new int[]{android.R.id.text1}, 0);
        adapter.setViewBinder((view, cursor, col) -> {
            ((android.widget.TextView) view).setText(label(cursor));
            return true;
        });
        list.setAdapter(adapter);
        list.setOnItemClickListener((parent, row, pos, id) -> {
            String title = label((Cursor) adapter.getItem(pos));
            choice = new AlertDialog.Builder(getActivity()).setTitle(title)
                    .setItems(new String[]{getString(R.string.task_restore_bin), getString(R.string.task_purge_bin)},
                            (dialog, item) -> {
                                if (item == 0) result(TaskActions.restore(getActivity(), id));
                                else confirm(id, title);
                            })
                    .setNegativeButton(android.R.string.cancel, null).show();
        });
        return new AlertDialog.Builder(getActivity()).setTitle(R.string.a4_trash).setView(list)
                .setPositiveButton(android.R.string.ok, null).setNegativeButton(R.string.task_empty_bin, null).create();
    }

    private String label(Cursor cursor) {
        String name = cursor.getString(1);
        if (name == null || name.isEmpty()) name = TaskInfo.getDefaultName(getActivity(), cursor.getLong(0));
        return cursor.getLong(2) == 0 ? name : getString(R.string.task_child_fmt, name);
    }

    private void confirm(long id, String title) {
        choice = new AlertDialog.Builder(getActivity()).setTitle(title)
                .setMessage(id == 0 ? R.string.task_empty_bin_confirm : R.string.task_purge_confirm)
                .setPositiveButton(R.string.task_purge_bin, (dialog, which) -> result(id == 0
                        ? TaskActions.emptyTrash(getActivity()) : TaskActions.purge(getActivity(), id)))
                .setNegativeButton(android.R.string.cancel, null).show();
    }

    private void result(boolean success) {
        if (!success) Toast.makeText(getActivity(), R.string.error, Toast.LENGTH_SHORT).show();
    }

    @Override public void onStart() {
        super.onStart();
        AlertDialog dialog = (AlertDialog) getDialog();
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setEnabled(false);
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setOnClickListener(v -> confirm(0, getString(R.string.task_empty_bin)));
        getLoaderManager().initLoader(1, null, this);
    }

    @Override public Loader<Cursor> onCreateLoader(int id, Bundle args) {
        return new CursorLoader(getActivity(), DatabaseProvider.CONTENT_URI_TASK_TRASH,
                new String[]{"_id", "name", "parent_id"}, "_id>0", null, "trashed_at DESC, _id");
    }

    @Override public void onLoadFinished(Loader<Cursor> loader, Cursor rows) {
        if (adapter == null) return;
        adapter.swapCursor(rows);
        AlertDialog dialog = (AlertDialog) getDialog();
        if (dialog == null || dialog.getButton(AlertDialog.BUTTON_NEGATIVE) == null) return;
        boolean empty = rows == null || rows.getCount() == 0;
        dialog.setTitle(empty ? R.string.task_bin_empty : R.string.a4_trash);
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setEnabled(!empty);
    }

    @Override public void onLoaderReset(Loader<Cursor> loader) {
        if (adapter != null) adapter.swapCursor(null);
    }

    @Override public void onDestroyView() {
        if (choice != null) choice.dismiss();
        choice = null;
        adapter = null;
        super.onDestroyView();
    }
}
