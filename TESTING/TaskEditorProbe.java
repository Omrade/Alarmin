package com.omrade.alarmin.qa;

import android.app.Notification;
import android.app.NotificationManager;
import android.content.ContentResolver;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.os.UserManager;
import android.service.notification.StatusBarNotification;
import android.text.format.DateFormat;

import java.util.Calendar;
import java.util.Date;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

/** Test-only. Exercises the common save path with temporary rows on the instrumentation target. */
public final class TaskEditorProbe {
    private static final String APP = "com.omrade.alarmin";
    private static final Uri ROWS = Uri.parse("content://" + APP + ".DatabaseProvider/tasks");
    private static final String OWN = "_id>0 AND name IN (?,?,?,?)";
    private static final String TEMPLATE = "_id=0 AND notify_start_millis=? AND repeat_id=50"
            + " AND notify_flag=1 AND notify_sound_flag=0 AND notify_vibrate_flag=0";
    private final String label = "TaskEditorQA-" + UUID.randomUUID();
    private final String[] names = {label, label + "-done", label + "-copy", label + "-protected"};
    private final String previewTitle = label + "-preview";
    private final Context app;
    private final ContentResolver resolver;
    private final NotificationManager notifications;
    private final Class<?> info, action, receiver;
    private final int notificationId;
    private final long anchor, changed;
    private boolean ownTemplate, sentPreview;

    private TaskEditorProbe(Context app) throws Exception {
        check(APP.equals(app.getPackageName()), "Expected Alarmin target");
        check(Looper.myLooper() != Looper.getMainLooper(), "Call on instrumentation worker");
        check(app.getSystemService(UserManager.class).isUserUnlocked(), "Unlock target first");
        this.app = app;
        resolver = app.getContentResolver();
        notifications = app.getSystemService(NotificationManager.class);
        info = type("tasks.TaskInfo");
        action = type("CustomInfo$ActionKind");
        receiver = type("tasks.TaskReceiver");
        notificationId = type("Setup").getField("NOTIFY_TASK").getInt(null);
        Calendar local = Calendar.getInstance();
        local.add(Calendar.DAY_OF_MONTH, 4);
        local.set(Calendar.HOUR_OF_DAY, 12);
        local.set(Calendar.MINUTE, 10 + Math.floorMod(label.hashCode(), 40));
        local.set(Calendar.SECOND, 0);
        local.set(Calendar.MILLISECOND, 0);
        anchor = local.getTimeInMillis();
        local.add(Calendar.DAY_OF_MONTH, 2);
        local.add(Calendar.MINUTE, 7);
        changed = local.getTimeInMillis();
    }

    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }

    private Class<?> type(String suffix) throws Exception {
        return Class.forName(APP + "." + suffix, true, app.getClassLoader());
    }

    private static <T> T main(Callable<T> code) throws Exception {
        FutureTask<T> call = new FutureTask<>(code);
        check(new Handler(Looper.getMainLooper()).post(call), "Main thread unavailable");
        return call.get(15, TimeUnit.SECONDS);
    }

    private int count(String where, String... args) {
        try (Cursor rows = resolver.query(ROWS, new String[]{"_id"}, where, args, null)) {
            check(rows != null, "Task query unavailable");
            return rows.getCount();
        }
    }

    private Object draft(String kind, long id) throws Exception {
        Object target = info.getMethod("createFor", Context.class, action, long.class)
                .invoke(null, app, action.getField(kind).get(null), id);
        check(target != null, "Missing " + kind + " draft");
        return target;
    }

    private long id(Object target) throws Exception {
        return (Long) info.getMethod("getId").invoke(target);
    }

    private void prepare(Object target, String name, long at) throws Exception {
        info.getMethod("setName", CharSequence.class).invoke(target, name);
        info.getMethod("setNotifyFlag", boolean.class).invoke(target, true);
        info.getMethod("setNotifyStartMillis", long.class).invoke(target, at);
        info.getMethod("setNotifySoundFlag", boolean.class).invoke(target, false);
        info.getMethod("setNotifyVibrateFlag", boolean.class).invoke(target, false);
        Object repeat = info.getMethod("getRepeatData").invoke(target);
        repeat.getClass().getMethod("setRepeatId", int.class).invoke(repeat, 50);
    }

    private boolean save(Object target, String kind) throws Exception {
        return (Boolean) info.getMethod("saveEditor", Context.class, action)
                .invoke(target, app, action.getField(kind).get(null));
    }

    private void verify(long id, String name, boolean active, boolean locked) {
        check(count("_id=? AND name=? AND state_id=? AND lock_flag=? AND repeat_id=50"
                        + " AND notify_flag=1 AND notify_start_millis=? AND notify_next_millis=?"
                        + " AND notify_sound_flag=0 AND notify_vibrate_flag=0",
                Long.toString(id), name, active ? "1" : "0", locked ? "1" : "0",
                Long.toString(anchor), active ? Long.toString(anchor) : "0") == 1, "Task state mismatch");
    }

    private long exercise() throws Exception {
        if (count("_id=0") == 0) {
            Object template = draft("TEMPLATE", 0);
            prepare(template, label, anchor);
            check(count("_id=0") == 0, "Template appeared during setup");
            ownTemplate = true;
            check(save(template, "TEMPLATE"), "Cannot save test template");
            check(count(TEMPLATE + " AND state_id=0 AND notify_next_millis=0 AND name IS NULL",
                    Long.toString(anchor)) == 1, "Unexpected template fields");
        }

        Object add = draft("ADD", -1);
        if (ownTemplate) {
            Object repeat = info.getMethod("getRepeatData").invoke(add);
            check((Long) info.getMethod("getNotifyStartMillis").invoke(add) == anchor
                    && (Boolean) info.getMethod("getNotifyFlag").invoke(add)
                    && !(Boolean) info.getMethod("isNotifySoundFlag").invoke(add)
                    && !(Boolean) info.getMethod("isNotifyVibrateFlag").invoke(add)
                    && (Integer) repeat.getClass().getMethod("getRepeatId").invoke(repeat) == 50,
                    "New task did not inherit template");
        }
        prepare(add, label, anchor);
        check(save(add, "ADD"), "Cannot add task");
        long original = id(add);
        check(original > 0, "Bad task ID");
        verify(original, label, true, false);

        Object edit = draft("EDIT", original);
        Object done = draft("EDIT", original);
        info.getMethod("toggleState").invoke(done);
        check((Boolean) info.getMethod("save", Context.class).invoke(done, app), "Cannot complete task");
        prepare(edit, names[1], anchor);
        check(save(edit, "EDIT"), "Cannot rename completed task");
        verify(original, names[1], false, false);

        Object stale = draft("EDIT", original);
        Object locked = draft("EDIT", original);
        info.getMethod("setLockFlag", boolean.class).invoke(locked, true);
        check((Boolean) info.getMethod("save", Context.class).invoke(locked, app), "Cannot lock task");
        prepare(stale, names[3], anchor);
        check(!save(stale, "EDIT"), "Stale edit bypassed protection");
        check(!(Boolean) info.getMethod("deleteFromUI", Context.class).invoke(locked, app),
                "Protected task was deleted");
        verify(original, names[1], false, true);

        Object clone = draft("CLONE", original);
        check(id(clone) < 0 && !(Boolean) info.getMethod("getLockFlag").invoke(clone), "Clone still bound");
        prepare(clone, names[2], anchor);
        check(save(clone, "CLONE"), "Cannot save clone");
        long copy = id(clone);
        check(copy > 0 && copy != original, "Clone overwrote original");
        verify(copy, names[2], true, false);
        verify(original, names[1], false, true);
        return copy;
    }

    private Notification preview() {
        for (StatusBarNotification row : notifications.getActiveNotifications()) {
            if (row.getId() == notificationId && "0".equals(row.getTag())) return row.getNotification();
        }
        return null;
    }

    private boolean ours(Notification n) {
        return n != null && previewTitle.contentEquals(n.extras.getCharSequence(Notification.EXTRA_TITLE, ""));
    }

    private String testPreview(long copy) throws Exception {
        if (!(Boolean) receiver.getMethod("canPost", Context.class, boolean.class, boolean.class)
                .invoke(null, app, false, false)) return "skipped (notifications blocked)";
        if (preview() != null) return "skipped (existing preview)";
        main(() -> {
            Object draft = draft("EDIT", copy);
            prepare(draft, previewTitle, changed);
            check(preview() == null, "Existing preview must be preserved");
            sentPreview = true;
            receiver.getMethod("example", Context.class, info).invoke(null, app, draft);
            return null;
        });
        String text = DateFormat.getDateFormat(app).format(new Date(changed)) + " "
                + DateFormat.getTimeFormat(app).format(new Date(changed));
        long end = SystemClock.elapsedRealtime() + 5000L;
        while (SystemClock.elapsedRealtime() < end) {
            Notification n = preview();
            if (ours(n)) {
                check(text.contentEquals(n.extras.getCharSequence(Notification.EXTRA_TEXT, "")),
                        "Preview did not use the draft date");
                verify(copy, names[2], true, false);
                check(count(OWN, names) == 2, "Unexpected insertion by preview");
                return "passed";
            }
            SystemClock.sleep(120L);
        }
        throw new AssertionError("Missing reminder preview");
    }

    private void cleanup() throws Exception {
        try {
            if (sentPreview && ours(preview())) notifications.cancel("0", notificationId);
        } finally {
            try {
                // IDs and UUID labels must both match, including after a partially completed save.
                try (Cursor rows = resolver.query(ROWS, new String[]{"_id", "name"}, OWN, names, null)) {
                    check(rows != null, "Cannot identify test rows");
                    while (rows.moveToNext()) {
                        resolver.delete(ROWS, "_id=? AND name=?", new String[]{rows.getString(0), rows.getString(1)});
                    }
                }
            } finally {
                try {
                    if (ownTemplate) resolver.delete(ROWS, TEMPLATE, new String[]{Long.toString(anchor)});
                } finally {
                    receiver.getMethod("updateAll", Context.class).invoke(null, app);
                }
            }
        }
        check(count(OWN, names) == 0, "Synthetic tasks remain");
        if (ownTemplate) check(count(TEMPLATE, Long.toString(anchor)) == 0, "Synthetic template remains");
    }

    public static String run(Context app) throws Exception {
        TaskEditorProbe probe = new TaskEditorProbe(app);
        check(probe.count("_id<>0") == 0, "Task editor probe requires a clean tasks table");
        try {
            long copy = main(probe::exercise);
            String preview = probe.testPreview(copy);
            return "PASS completed edit, lock, clone. Template="
                    + (probe.ownTemplate ? "passed" : "skipped (existing template)") + ", preview=" + preview;
        } finally {
            main(() -> { probe.cleanup(); return null; });
        }
    }
}
