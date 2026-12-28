package com.omrade.alarmin.events;

import com.omrade.alarmin.R;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.ListFragment;
import android.content.ActivityNotFoundException;
import android.content.BroadcastReceiver;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.database.ContentObserver;
import android.icu.text.DisplayContext;
import android.icu.text.MeasureFormat;
import android.icu.text.RelativeDateTimeFormatter;
import android.icu.util.Measure;
import android.icu.util.MeasureUnit;
import android.icu.util.ULocale;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.CalendarContract;
import android.provider.ContactsContract;
import android.text.TextUtils;
import android.util.Log;
import android.util.TypedValue;
import android.view.ContextMenu;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.MenuInflater;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.ListView;
import android.widget.RelativeLayout;
import android.widget.SearchView;
import android.widget.TextView;

import com.omrade.alarmin.PageFragment;
import com.omrade.alarmin.events.EventRows.Row;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Continues the original birthday pager tab, with local events and opted-in calendar rows. */
public final class EventsFragment extends ListFragment implements PageFragment {
    private static final String TAG = "AlarminEvents";
    private static final int REQUEST_CONTACTS = 0x532;
    private static final int REQUEST_CALENDAR_LIST = 0x533;
    private static final int MENU_CALENDAR = 0x541;
    private static final int MENU_CONTACTS = 0x542;
    private static final int CTX_OPEN = 0x543;
    private static final int CTX_REMINDER = 0x544;
    private static final int CTX_DELETE = 0x545;
    private static final int CTX_DETACH = 0x546;
    private static final int CTX_REMOVE_CALENDAR = 0x547;
    private static final String DATABASE_REOPENED = "com.omrade.alarmin.DATABASE_REOPENED";
    private static final int COUNTDOWN_ID = View.generateViewId();
    private static final int BELL_ID = View.generateViewId();

    private static final ExecutorService READS = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable load = this::loadVisible;
    private final ContentObserver observer = new ContentObserver(main) {
        @Override public void onChange(boolean selfChange) { requestLoad(); }
    };
    private final BroadcastReceiver databaseSwitch = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) { requestLoad(); }
    };
    private boolean observing;
    private int generation;
    private String filter = "";
    private RowAdapter adapter;
    private List<Row> all = java.util.Collections.emptyList();

    @Override
    public View onCreateView(LayoutInflater inflater, ViewGroup container, Bundle state) {
        // The layout is the original task list, including its original Add button artwork and spacing.
        View root = inflater.inflate(R.layout.task_list, container, false);
        Button add = root.findViewById(R.id.btn_add);
        add.setText(EventUi.text(getActivity(), "events_add"));
        add.setOnClickListener(view -> EventEditor.show(getActivity(), null));
        return root;
    }

    @Override
    public void onActivityCreated(Bundle state) {
        super.onActivityCreated(state);
        setHasOptionsMenu(true);
        setEmptyText(getText(R.string.events_empty));
        adapter = new RowAdapter();
        setListAdapter(adapter);
        registerForContextMenu(getListView());
        requestLoad();
    }

    @Override
    public void onResume() {
        super.onResume();
        observe();
        requestLoad();
    }

    @Override
    public void onPause() {
        generation++;
        main.removeCallbacks(load);
        stopObserving();
        super.onPause();
    }

    @Override
    public void onDestroyView() {
        generation++;
        unregisterForContextMenu(getListView());
        adapter = null;
        super.onDestroyView();
    }

    @Override
    public void setUserVisibleHint(boolean visible) {
        super.setUserVisibleHint(visible);
        if (visible && adapter != null) requestLoad();
    }

    @Override
    public void onNewDay() {
        requestLoad();
    }

    @Override
    public void onCreateOptionsMenu(Menu menu, MenuInflater inflater) {
        Activity activity = getActivity();
        SearchView search = new SearchView(activity);
        search.setQueryHint(EventUi.text(activity, "event_search"));
        search.setOnQueryTextListener(new SearchView.OnQueryTextListener() {
            @Override public boolean onQueryTextSubmit(String query) { return updateSearch(query); }
            @Override public boolean onQueryTextChange(String query) { return updateSearch(query); }
        });
        MenuItem query = menu.add(EventUi.text(activity, "event_search")).setIcon(android.R.drawable.ic_menu_search)
                .setActionView(search);
        query.setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM | MenuItem.SHOW_AS_ACTION_COLLAPSE_ACTION_VIEW);
        query.setOnActionExpandListener(new MenuItem.OnActionExpandListener() {
            @Override public boolean onMenuItemActionExpand(MenuItem item) { return true; }
            @Override public boolean onMenuItemActionCollapse(MenuItem item) { return updateSearch(""); }
        });
        if (!EventUi.permitted(activity, Manifest.permission.READ_CONTACTS)) {
            menu.add(Menu.NONE, MENU_CONTACTS, Menu.NONE, EventUi.text(activity, "event_contacts_permission"));
        }
        menu.add(Menu.NONE, MENU_CALENDAR, Menu.NONE, EventUi.text(activity, "event_calendar_settings"));
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == MENU_CONTACTS) {
            requestPermissions(new String[]{Manifest.permission.READ_CONTACTS}, REQUEST_CONTACTS);
            return true;
        }
        if (item.getItemId() == MENU_CALENDAR) {
            if (EventUi.calendarReadable(getActivity())) chooseCalendar();
            else requestPermissions(new String[]{Manifest.permission.READ_CALENDAR}, REQUEST_CALENDAR_LIST);
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] permissions, int[] result) {
        super.onRequestPermissionsResult(code, permissions, result);
        Activity activity = getActivity();
        if (activity == null) return;
        stopObserving();
        observe();
        if (code == REQUEST_CALENDAR_LIST) {
            if (EventUi.calendarReadable(activity)) chooseCalendar();
            else EventUi.message(activity, "event_calendar_access");
        }
        if (code == REQUEST_CONTACTS) EventUi.changed(activity);
        activity.invalidateOptionsMenu();
        requestLoad();
    }

    @Override
    public void onListItemClick(ListView list, View view, int position, long id) {
        open(adapter.getItem(position));
    }

    @Override
    public void onCreateContextMenu(ContextMenu menu, View view, ContextMenu.ContextMenuInfo info) {
        super.onCreateContextMenu(menu, view, info);
        Row row = menuRow(info);
        if (row == null) return;
        Activity screen = getActivity();
        menu.setHeaderTitle(row.title);
        menu.add(Menu.NONE, CTX_OPEN, Menu.NONE,
                EventUi.text(screen, row.record == null ? "event_open_contact" : "open"));
        if (!row.editable) return;
        if (row.daysUntil >= 0 || row.record.reminder) {
            menu.add(Menu.NONE, CTX_REMINDER, Menu.NONE,
                    EventUi.text(screen, row.record.reminder ? "event_disable_reminder" : "event_enable_reminder"));
        }
        if (row.record.calendarId > 0) {
            menu.add(Menu.NONE, CTX_DETACH, Menu.NONE, EventUi.text(screen, "event_calendar_detach"));
            if (row.calendarLinked && row.record.calendarEventId > 0 && EventUi.calendarWritable(screen)) {
                menu.add(Menu.NONE, CTX_REMOVE_CALENDAR, Menu.NONE, EventUi.text(screen, "event_calendar_remove"));
            }
        }
        menu.add(Menu.NONE, CTX_DELETE, Menu.NONE,
                EventUi.text(screen, row.record.calendarId > 0 ? "event_delete_local" : "delete"));
    }

    @Override
    public boolean onContextItemSelected(MenuItem item) {
        Row row = menuRow(item.getMenuInfo());
        if (row == null) return super.onContextItemSelected(item);
        if (item.getItemId() == CTX_OPEN) {
            open(row);
            return true;
        }
        if (!row.editable) return super.onContextItemSelected(item);
        Activity screen = getActivity();
        switch (item.getItemId()) {
            case CTX_REMINDER:
                change(screen, row, (context, event) ->
                        EventStore.save(context, new EventStore.Event(event.id, event.key, event.title,
                                event.month, event.day, event.year, event.yearly, !event.reminder,
                                event.calendarId, event.calendarEventId, event.calendarDirty)));
                return true;
            case CTX_DELETE:
                confirm(screen, row, row.record.calendarId > 0 ? "event_delete_local_confirm" : "event_delete_confirm",
                        (context, event) -> {
                            if (!EventStore.delete(context, event)) throw new IllegalStateException("Event changed");
                        });
                return true;
            case CTX_DETACH:
                confirm(screen, row, "event_calendar_detach_confirm", (context, event) -> detach(context, event));
                return true;
            case CTX_REMOVE_CALENDAR:
                confirm(screen, row, "event_calendar_remove_confirm", (context, event) -> {
                    if (!EventCalendar.remove(context, event)) throw new IllegalStateException("Calendar event unavailable");
                    detach(context, event);
                });
                return true;
            default:
                return super.onContextItemSelected(item);
        }
    }

    private static void detach(Context context, EventStore.Event event) {
        if (!EventStore.updateCalendarLink(context, event, 0, 0)) throw new IllegalStateException("Event changed");
    }

    private interface Change {
        void run(Context context, EventStore.Event event);
    }

    private void confirm(Activity screen, Row row, String message, Change operation) {
        new AlertDialog.Builder(screen)
                .setMessage(EventUi.text(screen, message))
                .setPositiveButton(android.R.string.ok, (dialog, button) -> change(screen, row, operation))
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void change(Activity screen, Row row, Change operation) {
        try {
            EventStore.Event current = EventStore.get(screen, row.record.id);
            if (current == null || !current.key.equals(row.record.key)) throw new IllegalStateException("Event changed");
            operation.run(screen, current);
            EventUi.changed(screen);
        } catch (RuntimeException exception) {
            Log.w(TAG, "Could not change an event", exception);
            EventUi.message(screen, "event_storage_failed");
        }
        requestLoad();
    }

    private void open(Row row) {
        Activity screen = getActivity();
        if (row.editable) {
            EventEditor.show(screen, row.record);
            return;
        }
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, row.source));
        } catch (ActivityNotFoundException | SecurityException exception) {
            new AlertDialog.Builder(screen).setTitle(row.title)
                    .setMessage(describe(row, adapter.quantities) + "\n" + row.note)
                    .setPositiveButton(android.R.string.ok, null).show();
        }
    }

    private static Row menuRow(ContextMenu.ContextMenuInfo info) {
        if (!(info instanceof AdapterView.AdapterContextMenuInfo)) return null;
        Object tag = ((AdapterView.AdapterContextMenuInfo) info).targetView.getTag();
        return tag instanceof Row ? (Row) tag : null;
    }

    private void chooseCalendar() {
        Activity screen = getActivity();
        EventUi.chooseCalendar(screen, false, true, selected -> {
            try {
                EventCalendar.select(screen, selected);
                EventUi.changed(screen);
            } catch (IllegalStateException | SecurityException unavailable) {
                EventUi.message(screen, "event_calendar_unavailable");
            }
            requestLoad();
        });
    }

    private boolean updateSearch(String value) {
        filter = value == null ? "" : value.toLowerCase(Locale.getDefault());
        showRows();
        return true;
    }

    private void observe() {
        Activity screen = getActivity();
        if (screen == null || observing) return;
        ContentResolver resolver = screen.getContentResolver();
        resolver.registerContentObserver(EventStore.URI, false, observer);
        if (EventUi.permitted(screen, Manifest.permission.READ_CONTACTS)) {
            observeExternal(resolver, ContactsContract.Contacts.CONTENT_URI);
            observeExternal(resolver, ContactsContract.Data.CONTENT_URI);
        }
        if (EventUi.calendarReadable(screen)) {
            observeExternal(resolver, CalendarContract.Events.CONTENT_URI);
        }
        androidx.core.content.ContextCompat.registerReceiver(screen, databaseSwitch, new IntentFilter(DATABASE_REOPENED), androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED);
        observing = true;
    }

    private void observeExternal(ContentResolver resolver, Uri uri) {
        try {
            resolver.registerContentObserver(uri, true, observer);
        } catch (SecurityException unavailable) {
            Log.i(TAG, "Permission revoked while observing " + uri.getAuthority());
        }
    }

    private void stopObserving() {
        Activity screen = getActivity();
        if (!observing || screen == null) return;
        screen.getContentResolver().unregisterContentObserver(observer);
        screen.unregisterReceiver(databaseSwitch);
        observing = false;
    }

    private void requestLoad() {
        main.removeCallbacks(load);
        if (adapter != null && isResumed() && getUserVisibleHint()) main.postDelayed(load, 80);
    }

    private void loadVisible() {
        Activity screen = getActivity();
        if (screen == null || adapter == null || !isResumed() || !getUserVisibleHint()) return;
        Context context = screen.getApplicationContext();
        int request = ++generation;
        READS.execute(() -> {
            List<Row> updated;
            try {
                updated = EventRows.list(context);
            } catch (RuntimeException unavailable) {
                Log.w(TAG, "Could not read the working event database", unavailable);
                main.post(() -> {
                    if (adapter == null || request != generation || !isResumed()) return;
                    all = java.util.Collections.emptyList();
                    showRows();
                    setEmptyText(getText(R.string.events_read_failed));
                });
                return;
            }
            main.post(() -> {
                if (adapter == null || request != generation || !isResumed()) return;
                all = updated;
                showRows();
            });
        });
    }

    private void showRows() {
        if (adapter == null) return;
        if (filter.isEmpty()) {
            adapter.rows = all;
        } else {
            List<Row> matched = new ArrayList<>();
            for (Row row : all) {
                if (row.title.toLowerCase(Locale.getDefault()).contains(filter)) matched.add(row);
            }
            adapter.rows = matched;
        }
        setEmptyText(getText(filter.isEmpty() ? R.string.events_empty : R.string.events_search_empty));
        adapter.notifyDataSetChanged();
    }

    private static String describe(Row row, MeasureFormat quantities) {
        String date = EventUi.format(row.originalDate == null ? row.date : row.originalDate, row.originalDate != null);
        return row.age >= 0 ? date + " · " + quantities.formatMeasures(new Measure(row.age, MeasureUnit.YEAR)) : date;
    }

    private final class RowAdapter extends BaseAdapter {
        private final Locale locale = Locale.getDefault();
        private final MeasureFormat quantities = MeasureFormat.getInstance(locale, MeasureFormat.FormatWidth.WIDE);
        private final String today = RelativeDateTimeFormatter.getInstance(ULocale.forLocale(locale), null,
                RelativeDateTimeFormatter.Style.LONG, DisplayContext.CAPITALIZATION_FOR_BEGINNING_OF_SENTENCE)
                .format(RelativeDateTimeFormatter.Direction.THIS, RelativeDateTimeFormatter.AbsoluteUnit.DAY);
        private List<Row> rows = java.util.Collections.emptyList();
        @Override public int getCount() { return rows.size(); }
        @Override public Row getItem(int position) { return rows.get(position); }
        @Override public long getItemId(int position) { return position; }

        @Override
        public View getView(int position, View recycled, ViewGroup parent) {
            View view = recycled == null ? createRowView(parent) : recycled;
            com.omrade.alarmin.UiSettings.applySpacing(view);
            Row row = getItem(position);
            ((TextView) view.findViewById(android.R.id.text1)).setText(row.title);
            TextView detail = view.findViewById(android.R.id.text2);
            detail.setText(describe(row, quantities) + " · " + getString(row.originLabel));
            ImageView bell = view.findViewById(BELL_ID);
            boolean active = row.reminderLabel == R.string.event_reminder_on;
            boolean warning = row.reminderLabel == R.string.event_reminder_blocked
                    || row.reminderLabel == R.string.event_reminder_unknown;
            bell.setImageResource(active ? R.drawable.ex_bell_active : R.drawable.ex_bell_muted);
            bell.setContentDescription(getString(row.reminderLabel));
            bell.setColorFilter(active ? accent : warning ? error : detail.getCurrentTextColor());
            TextView remaining = view.findViewById(COUNTDOWN_ID);
            if (row.daysUntil < 0) {
                remaining.setText(null);
                remaining.setVisibility(View.GONE);
            } else {
                remaining.setText(row.daysUntil == 0 ? today : quantities.formatMeasures(new Measure(row.daysUntil, MeasureUnit.DAY)));
                remaining.setVisibility(View.VISIBLE);
            }
            view.setTag(row);
            return view;
        }

        private int accent, error;

        private View createRowView(ViewGroup parent) {
            RelativeLayout view = (RelativeLayout) getLayoutInflater().inflate(android.R.layout.simple_list_item_2,
                    parent, false);
            TextView title = view.findViewById(android.R.id.text1);
            TextView detail = view.findViewById(android.R.id.text2);
            title.setMaxLines(1);
            title.setEllipsize(TextUtils.TruncateAt.END);
            detail.setSingleLine(false);
            detail.setMaxLines(5);
            view.getLayoutParams().height = ViewGroup.LayoutParams.WRAP_CONTENT;
            detail.setEllipsize(TextUtils.TruncateAt.END);

            float density = view.getResources().getDisplayMetrics().density;
            int size = Math.round(20 * density);
            ImageView bell = new ImageView(view.getContext());
            bell.setId(BELL_ID);
            RelativeLayout.LayoutParams icon = new RelativeLayout.LayoutParams(size, size);
            icon.addRule(RelativeLayout.ALIGN_PARENT_END);
            icon.addRule(RelativeLayout.ALIGN_TOP, android.R.id.text2);
            view.addView(bell, icon);
            RelativeLayout.LayoutParams details = (RelativeLayout.LayoutParams) detail.getLayoutParams();
            details.setMarginEnd(size + Math.round(8 * density));
            detail.setLayoutParams(details);
            android.content.res.TypedArray colors = view.getContext().obtainStyledAttributes(
                    new int[]{android.R.attr.colorAccent, android.R.attr.colorError});
            accent = colors.getColor(0, title.getCurrentTextColor());
            error = colors.getColor(1, detail.getCurrentTextColor());
            colors.recycle();

            TextView remaining = new TextView(view.getContext());
            remaining.setId(COUNTDOWN_ID);
            TypedValue appearance = new TypedValue();
            if (view.getContext().getTheme().resolveAttribute(android.R.attr.textAppearanceListItemSecondary,
                    appearance, true)) {
                remaining.setTextAppearance(appearance.resourceId);
            }
            remaining.setMaxLines(1);
            RelativeLayout.LayoutParams right = new RelativeLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            right.addRule(RelativeLayout.ALIGN_PARENT_END);
            right.addRule(RelativeLayout.ALIGN_BASELINE, android.R.id.text1);
            right.setMarginStart(Math.round(8 * view.getResources().getDisplayMetrics().density));
            view.addView(remaining, right);
            RelativeLayout.LayoutParams titleLayout = (RelativeLayout.LayoutParams) title.getLayoutParams();
            titleLayout.addRule(RelativeLayout.START_OF, COUNTDOWN_ID);
            title.setLayoutParams(titleLayout);
            return view;
        }
    }

}
