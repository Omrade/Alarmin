package com.omrade.alarmin.tasks;

import android.app.PendingIntent;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.util.Log;

import java.util.ArrayList;
import java.util.List;

import com.omrade.alarmin.Misc;
import com.omrade.alarmin.PlatformAlarm;
import com.omrade.alarmin.RepeatData;

/** Bridges the existing task data and notification UI to a single system wakeup. */
final class TaskReminders {
    private static final String LOG = "AlarminTasks";
    private static final String ACTION = "com.omrade.alarmin.TASK_ALERT";
    private static final String ID = "_id";
    private static final String TIME = "notify_next_millis";
    private static final String STATE = "state_id";
    private static final String ACTIVE = "_id > 0 AND state_id > 0 AND notify_flag = 1"
            + " AND notify_next_millis > 0";
    private static final String ORDER = "notify_next_millis, _id";
    private static final String OCCURRENCE = "_id = ? AND notify_next_millis = ?"
            + " AND state_id = ? AND notify_flag = 1";
    private static final Uri TASKS = Uri.parse("content://com.omrade.alarmin.DatabaseProvider/tasks");
    private static final Uri RAW_TASKS = Uri.parse("content://com.omrade.alarmin.DatabaseProvider/custom/tasks");
    private TaskReminders() {}

    static synchronized void schedule(Context context) {
        schedule(context, 0L);
    }

    private static void schedule(Context context, long retryBatch) {
        Intent intent = new Intent(ACTION).setClass(context, TaskReceiver.class);
        try (Cursor cursor = context.getContentResolver().query(RAW_TASKS,
                new String[]{ID, TIME, "notify_sound_flag", "notify_vibrate_flag"}, ACTIVE, null, ORDER)) {
            if (cursor == null) return;
            // A disabled channel must neither consume its tasks nor block later allowed ones.
            Boolean[] allowed = new Boolean[4];
            long id = 0, time = 0, trigger = Long.MAX_VALUE;
            long retryAt = System.currentTimeMillis() + 300_000L;
            while (cursor.moveToNext()) {
                long due = cursor.getLong(1);
                if (due >= trigger) break;
                boolean sound = cursor.getInt(2) != 0, vibrate = cursor.getInt(3) != 0;
                int channel = (sound ? 2 : 0) + (vibrate ? 1 : 0);
                if (allowed[channel] == null) allowed[channel] = TaskReceiver.canPost(context, sound, vibrate);
                if (!allowed[channel]) continue;
                long at = due <= retryBatch ? retryAt : due;
                if (at < trigger) {
                    id = cursor.getLong(0);
                    time = due;
                    trigger = at;
                }
                if (due > retryBatch) break;
            }
            if (id == 0) {
                PendingIntent previous = PendingIntent.getBroadcast(context, 0, intent,
                        PendingIntent.FLAG_NO_CREATE | PendingIntent.FLAG_IMMUTABLE);
                if (previous != null) {
                    Misc.cancelTimer(context, previous, TaskReceiver.class);
                    previous.cancel();
                }
                return;
            }
            intent.putExtra(ID, id).putExtra(TIME, time).putExtra("generation", PlatformAlarm.generation(context));
            // Replace the token rather than filling an existing token with a newer occurrence.
            PendingIntent delivery = PendingIntent.getBroadcast(context, 0, intent,
                    PendingIntent.FLAG_CANCEL_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            Misc.setTimer(context, trigger, delivery, TaskReceiver.class, "task #" + id + " at " + trigger);
        }
    }

    static synchronized void receive(Context context, Intent intent) {
        if (!ACTION.equals(intent.getAction()) || !PlatformAlarm.generation(context).equals(intent.getStringExtra("generation"))) {
            return;
        }
        long id = intent.getLongExtra(ID, 0);
        long time = intent.getLongExtra(TIME, 0);

        ContentResolver resolver = context.getContentResolver();
        long now = System.currentTimeMillis();
        boolean changed = false;
        boolean retry = false;
        try {
            if (id <= 0 || time <= 0 || time > now) {
                return;
            }
            List<TaskInfo> due = dueTasks(resolver, now, id, time);
            for (TaskInfo task : due) {
                try {
                    // Delivery is serialized. Keep the original deadline, including for
                    // disposable tasks, when Android denies this app or channel.
                    if (TaskReceiver.publishReminder(context, task)) {
                        if (advance(resolver, task, now)) changed = true;
                        else retry = true;
                    } else retry = true;
                } catch (RuntimeException error) {
                    retry = true;
                    Log.w(LOG, "Could not publish task " + task.getId(), error);
                }
            }
        } finally {
            if (changed) {
                resolver.notifyChange(TASKS, null, false);
            }
            schedule(context, retry ? now : 0L);
        }
    }

    private static List<TaskInfo> dueTasks(ContentResolver resolver, long now, long id, long time) {
        List<TaskInfo> tasks = new ArrayList<>();
        boolean current = false;
        try (Cursor rows = resolver.query(RAW_TASKS, null, ACTIVE + " AND " + TIME + " <= ?",
                new String[]{Long.toString(now)}, ORDER)) {
            while (rows != null && rows.moveToNext()) {
                TaskInfo task = new TaskInfo(rows);
                tasks.add(task);
                current |= task.getId() == id && task.getNotifyNextMillis() == time;
            }
        }
        return current ? tasks : java.util.Collections.emptyList();
    }

    private static boolean advance(ContentResolver resolver, TaskInfo task, long now) {
        String[] expected = {
                Long.toString(task.getId()), Long.toString(task.getNotifyNextMillis()),
                Integer.toString(task.getStateId())
        };
        RepeatData recurrence = task.getRepeatData();
        int repeatId = recurrence.getRepeatId();
        if (repeatId == 25) {
            // A disposable parent must never remove or silence independently scheduled children.
            ContentValues delivered = new ContentValues();
            delivered.put(STATE, 0);
            delivered.put("trashed_at", System.currentTimeMillis());
            delivered.put("trashed_by", task.getId());
            if (resolver.update(RAW_TASKS, delivered, OCCURRENCE
                    + " AND lock_flag=0 AND NOT EXISTS (SELECT 1 FROM tasks c WHERE c.parent_id=tasks._id)", expected) == 1) {
                resolver.notifyChange(com.omrade.alarmin.database.DatabaseProvider.CONTENT_URI_TASK_TRASH, null, false);
                return true;
            }
            delivered.clear();
            delivered.put(STATE, 0);
            return resolver.update(RAW_TASKS, delivered, OCCURRENCE, expected) == 1;
        }
        ContentValues next = new ContentValues();
        if (repeatId == 0) {
            next.put(STATE, 0);
        } else {
            long nextTime = task.nextReminder(now);
            next.put(TIME, nextTime > now ? nextTime : 0L);
            next.put(STATE, nextTime > now ? 1 : 0);
        }
        // Never advance another occurrence if this one changed during publication.
        return resolver.update(RAW_TASKS, next, OCCURRENCE, expected) == 1;
    }
}
