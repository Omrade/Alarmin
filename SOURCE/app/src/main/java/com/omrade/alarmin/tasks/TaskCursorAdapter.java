package com.omrade.alarmin.tasks;

import java.lang.ref.WeakReference;
import java.util.HashMap;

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
        super(context, LIST_ITEM_RESOURCE, null, true);
        fragmentRef = new WeakReference<ListFragment>(fragment);
    }

    @Override
    public Cursor swapCursor(Cursor newCursor) {
        if (Log.LOGD)
            Log.d(getClass(), "swapCursor");
        currentDateMillis = Misc.currentDateMillis();
        cacheList.clear();
        return super.swapCursor(newCursor);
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
                    view.setVisibility(!TextUtils.isEmpty(name) ? View.VISIBLE : View.GONE);
                    break;
                }

                case R.id.state_layout: {
                    view.setTag(cursor.getPosition());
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

        int position = (Integer) v.getTag();
        long id = getItemId(position);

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
