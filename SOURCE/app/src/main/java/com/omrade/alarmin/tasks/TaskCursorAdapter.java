package com.omrade.alarmin.tasks;

import java.lang.ref.WeakReference;
import java.util.HashMap;
import java.util.HashSet;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import android.view.ViewGroup;
import android.widget.ImageButton;
import com.omrade.alarmin.UiSettings;

import android.app.ListFragment;
import android.content.Context;
import android.database.Cursor;
import android.graphics.PorterDuff;
import android.text.TextUtils;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.View.OnClickListener;
import android.widget.ImageView;
import android.widget.ListView;
import android.widget.ResourceCursorAdapter;
import android.widget.TextView;

import com.omrade.alarmin.Log;
import com.omrade.alarmin.Misc;
import com.omrade.alarmin.R;
import com.omrade.alarmin.RepeatData;
import com.omrade.alarmin.Setup;
import com.omrade.alarmin.UserLog;
import com.omrade.alarmin.tables.Tables;

public class TaskCursorAdapter extends ResourceCursorAdapter implements OnClickListener,
        Tables.Tasks {

    private final static int LIST_ITEM_RESOURCE = R.layout.task_list_item;

    private long currentDateMillis;
    private final Set<Long> folded = new HashSet<>();
    private final List<Integer> positions = new ArrayList<>();
    private final java.util.LinkedHashMap<Long, Integer> roots = new java.util.LinkedHashMap<>();
    private final HashMap<Long, List<Integer>> children = new HashMap<>();
    private boolean nested;

    private final StringBuilder extraInfoBuffer = new StringBuilder();
    private final RepeatData.ExtraInfoColumns extraInfoRepeatColumns =
            new RepeatData.ExtraInfoColumns(ColumnEnum.REPEAT_ID.columnIndex,
                    ColumnEnum.EVERYWEEK_EXCLUDE_MASK.columnIndex,
                    ColumnEnum.EVERYMONTH_INCLUDE_MASK.columnIndex,
                    ColumnEnum.SCHEDULE_WORKDAYS.columnIndex,
                    ColumnEnum.SCHEDULE_HOLIDAYS.columnIndex);

    WeakReference<ListFragment> fragmentRef;

    private final HashMap<Long, CacheInfo> cacheList = new HashMap<Long, CacheInfo>();
    private final Boolean[] channelAccess = new Boolean[4];

    void refreshChannels() {
        if (nested != showSubtasks()) index(getCursor());
        java.util.Arrays.fill(channelAccess, null);
        notifyDataSetChanged();
    }

    private boolean channelEnabled(Context context, Cursor cursor) {
        boolean sound = cursor.getInt(ColumnEnum.NOTIFY_SOUND_FLAG.columnIndex) != 0;
        boolean vibrate = cursor.getInt(ColumnEnum.NOTIFY_VIBRATE_FLAG.columnIndex) != 0;
        int key = (sound ? 2 : 0) + (vibrate ? 1 : 0);
        if (channelAccess[key] == null) channelAccess[key] = TaskReceiver.canPost(context, sound, vibrate);
        return channelAccess[key];
    }

    static class CacheInfo {
        final int stateId;
        final boolean lockFlag;
        final int repeatId;
        final boolean notifyFlag;
        final long notifyNextMillis;

        CacheInfo(TaskInfo info) {
            this.stateId = info.getStateId();
            this.lockFlag = info.getLockFlag();
            this.repeatId = info.getRepeatData().getRepeatId();
            this.notifyFlag = info.getNotifyFlag();
            this.notifyNextMillis = info.getNotifyNextMillis();
        }
    }

    public TaskCursorAdapter(Context context, ListFragment fragment) {
        super(context, LIST_ITEM_RESOURCE, null, 0);
        fragmentRef = new WeakReference<ListFragment>(fragment);
    }

    @Override
    public Cursor swapCursor(Cursor newCursor) {
        if (Log.LOGD)
            Log.d(getClass(), "swapCursor");
        currentDateMillis = Misc.currentDateMillis();
        cacheList.clear();
        index(newCursor);
        return super.swapCursor(newCursor);
    }

    private boolean showSubtasks() {
        ListFragment fragment = fragmentRef == null ? null : fragmentRef.get();
        return fragment != null && fragment.getActivity() != null && UiSettings.subtasks(fragment.getActivity());
    }

    private void index(Cursor data) {
        roots.clear();
        children.clear();
        positions.clear();
        nested = showSubtasks();
        if (!nested || data == null) return;
        int parentIndex = data.getColumnIndexOrThrow(Columns.PARENT_ID);
        data.moveToPosition(-1);
        while (data.moveToNext()) {
            long parentId = data.getLong(parentIndex);
            if (parentId > 0) children.computeIfAbsent(parentId, key -> new ArrayList<>()).add(data.getPosition());
            else roots.put(data.getLong(ColumnEnum.ID.columnIndex), data.getPosition());
        }
        data.moveToPosition(-1);
        rebuild();
    }

    // Folding must not re-read long cursor windows on the main thread.
    private void rebuild() {
        positions.clear();
        roots.forEach((id, row) -> {
            positions.add(row);
            List<Integer> branch = children.get(id);
            if (branch != null && !folded.contains(id)) positions.addAll(branch);
        });
    }

    void expand(long id) {
        if (folded.remove(id)) { rebuild(); notifyDataSetChanged(); }
    }

    long[] foldedIds() { return folded.stream().mapToLong(Long::longValue).toArray(); }

    void restoreFolded(long[] ids) {
        if (ids != null) for (long id : ids) folded.add(id);
    }

    @Override public int getCount() { return nested ? positions.size() : super.getCount(); }
    private int row(int index) { return nested ? positions.get(index) : index; }
    @Override public Object getItem(int position) {
        return position < 0 || position >= getCount() ? null : super.getItem(row(position));
    }
    @Override public long getItemId(int position) {
        return position < 0 || position >= getCount()
                ? android.widget.AdapterView.INVALID_ROW_ID : super.getItemId(row(position));
    }
    @Override public View getView(int position, View view, ViewGroup parent) {
        return super.getView(row(position), view, parent);
    }

    @Override
    public void bindView(View parent, Context context, Cursor cursor) {
        com.omrade.alarmin.UiSettings.applySpacing(parent);

        long taskId = cursor.getLong(ColumnEnum.ID.columnIndex);

        int stateId;
        boolean lockFlag;
        int repeatId;
        boolean notifyFlag;
        long notifyNextMillis;

        CacheInfo info = cacheList.get(taskId);
        if (info == null) {
            stateId = cursor.getInt(ColumnEnum.STATE_ID.columnIndex);
            lockFlag = Misc.intToBool(cursor.getInt(ColumnEnum.LOCK_FLAG.columnIndex));
            repeatId = cursor.getInt(ColumnEnum.REPEAT_ID.columnIndex);
            notifyFlag = cursor.getInt(ColumnEnum.NOTIFY_FLAG.columnIndex) == 1;
            notifyNextMillis = cursor.getLong(ColumnEnum.NOTIFY_NEXT_MILLIS.columnIndex);
        } else {
            stateId = info.stateId;
            lockFlag = info.lockFlag;
            repeatId = info.repeatId;
            notifyFlag = info.notifyFlag;
            notifyNextMillis = info.notifyNextMillis;
        }

        boolean child = nested && cursor.getLong(cursor.getColumnIndexOrThrow(Columns.PARENT_ID)) > 0;
        parent.setPaddingRelative(child ? UiSettings.dp(context, 28) : 0, parent.getPaddingTop(), 0, parent.getPaddingBottom());
        parent.setTag(R.id.task_swipes, !lockFlag);
        long day = cursor.getLong(cursor.getColumnIndexOrThrow(Columns.DUE_DAY));
        TextView due = parent.findViewById(R.id.task_due_label);
        due.setVisibility(day == 0 ? View.GONE : View.VISIBLE);
        if (day != 0) {
            LocalDate date = LocalDate.ofEpochDay(day);
            due.setText(context.getString(R.string.task_due_fmt, date.equals(LocalDate.now())
                    ? context.getString(R.string.today)
                    : date.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))));
        }
        ImageButton action = parent.findViewById(R.id.task_child_action);
        boolean branch = children.containsKey(taskId);
        action.setVisibility(nested && !child && (branch || !lockFlag) ? View.VISIBLE : View.GONE);
        if (action.getVisibility() == View.VISIBLE) {
            boolean closed = folded.contains(taskId);
            action.setImageResource(branch ? R.drawable.ex_symbol_expand : R.drawable.ex_symbol_add);
            action.setRotation(branch && !closed ? 180 : 0);
            action.setContentDescription(context.getString(!branch ? R.string.task_add_child
                    : closed ? R.string.task_expand : R.string.task_collapse));
            action.setOnClickListener(v -> {
                if (!branch) {
                    TaskInfoActivity.show(context, TaskInfo.ActionKind.ADD, taskId);
                } else {
                    if (!folded.add(taskId)) folded.remove(taskId);
                    rebuild();
                    notifyDataSetChanged();
                }
            });
        }
        Constraints.StateParam stateParam = Constraints.StateParam.getParam(stateId);

        int color = stateParam.getColor(notifyFlag);

        final int[] LIST_ITEM_IDENTS =
                {R.id.id_textview, R.id.state_layout, R.id.state_image, R.id.lock_image, R.id.disposable_image,
                        R.id.name_textview, R.id.start_millis_textview, R.id.extra_textview};

        for (int resId : LIST_ITEM_IDENTS) {

            View view = parent.findViewById(resId);

            switch (resId) {
                case R.id.id_textview: {
                    if (Setup.isDebug() || UserLog.isEnabled()) {
                        ((TextView) view).setText("#" + taskId);
                        view.setVisibility(View.VISIBLE);
                    } else
                        view.setVisibility(View.GONE);
                    break;
                }
                case R.id.name_textview: {
                    String name = cursor.getString(ColumnEnum.NAME.columnIndex);
                    if (TextUtils.isEmpty(name))
                        name = TaskInfo.getDefaultName(context, taskId);
                    ((TextView) view).setText(name);
                    view.setContentDescription(child ? context.getString(R.string.task_child_fmt, name) : null);
                    view.setVisibility(!TextUtils.isEmpty(name) ? View.VISIBLE : View.GONE);
                    break;
                }

                case R.id.state_layout: {
                    view.setTag(taskId);
                    view.setContentDescription(context.getString(stateId == Constraints.STATE_ACTIVE ?
                            R.string.task_complete : R.string.task_reopen));
                    view.setOnClickListener(this);
                    break;
                }
                case R.id.state_image: {
                    ImageView image = (ImageView) view;
                    image.setImageDrawable(context.getResources().getDrawable(stateParam.drawableId));

                    if (color == 0)
                        image.clearColorFilter();
                    else
                        image.setColorFilter(color, PorterDuff.Mode.MULTIPLY);
                    break;
                }

                case R.id.lock_image: {
                    view.setVisibility(lockFlag ? View.VISIBLE : View.GONE);
                    break;
                }

                case R.id.disposable_image: {
                    view.setVisibility(repeatId == RepeatData.Constraints.REPEAT_DISPOSABLE ? View.VISIBLE : View.GONE);
                    break;
                }

                case R.id.start_millis_textview: {
                    TextView textView = (TextView) view;
                    if (!stateParam.isActive() || !notifyFlag)
                        textView.setVisibility(View.GONE);
                    else {
                        if (channelEnabled(context, cursor)) {
                            textView.setText(Misc.getFriendlyDateAtTimeText(context, notifyNextMillis, currentDateMillis));
                        } else {
                            textView.setText(R.string.task_reminder_blocked);
                        }
                        // textView.setTextColor(color);
                        textView.setVisibility(View.VISIBLE);
                    }
                    break;

                }

                case R.id.extra_textview: {

                    TextView textView = (TextView) view;

                    if (!notifyFlag) {
                        textView.setVisibility(View.GONE);
                        break;
                    }

                    extraInfoBuffer.setLength(0);

                    RepeatData.addExtraInfo(context, extraInfoBuffer, cursor, extraInfoRepeatColumns);

                    if (extraInfoBuffer.length() >= Misc.EXTRA_TEXT_DELIM.length())
                        extraInfoBuffer.setLength(extraInfoBuffer.length()
                                - Misc.EXTRA_TEXT_DELIM.length());

                    if (extraInfoBuffer.length() == 0) {
                        textView.setVisibility(View.GONE);
                    } else {
                        textView.setText(extraInfoBuffer.toString());
                        textView.setVisibility(View.VISIBLE);
                    }

                    break;
                }
            }
        }
    }

    @Override
    public void onClick(View v) {

        if (v.getId() != R.id.state_layout)
            return;

        Context context = v.getContext();
        if (context == null)
            return;

        long id = (Long) v.getTag();

        TaskInfo info = TaskInfo.createById(context, id);
        if (info == null)
            return;

        if (info.getLockFlag()) {
            Misc.shakeView(v);
            return;
        }

        info.toggleState();

        if (fragmentRef != null) {
            ListFragment fragment = fragmentRef.get();
            if (fragment != null) {
                ListView listView = fragment.getListView();
                if (listView != null) {
                    listView.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                    if (!info.saveEx(context, true, true)) return;
                    cacheList.put(id, new CacheInfo(info));
                    listView.invalidateViews();
                    return;
                }
            }
        }

        info.saveFromUI(context);

    }
}
