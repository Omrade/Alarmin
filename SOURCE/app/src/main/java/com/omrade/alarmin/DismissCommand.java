package com.omrade.alarmin;

import android.app.Activity;
import android.content.ContentValues;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.provider.AlarmClock;
import com.omrade.alarmin.alarms.AlarmInfo;
import com.omrade.alarmin.alarms.AlarmReceiver;
import com.omrade.alarmin.alarms.RingControl;
import com.omrade.alarmin.database.DatabaseProvider;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;

/** Select exactly the displayed occurrence. Database rows are read again when the user confirms. */
final class DismissCommand {
    private static final Uri ROWS = DatabaseProvider.CONTENT_URI_ALARMS;
    private static final String[] KEY = {"_id","next_millis","state_id","repeat_id","insert_datetime",
            "time_minutes","name","startdate_millis_utc","everyweek_exclude_mask",
            "everymonth_include_mask","schedule_workdays","schedule_holidays","offset_millis_utc_to_local"};

    final List<Target> choices = new ArrayList<>();
    final boolean all, clarify;

    static final class Target {
        final long id, time;
        final int state, repeat;
        final String name, database;
        final String where;
        final String[] args;
        final String inserted;
        final RingControl.Item item;
        Target(Cursor c, String db, RingControl.Item live) {
            item = live;
            database = db;
            StringBuilder predicate = new StringBuilder();
            ArrayList<String> parameters = new ArrayList<>();
            String[] fields = new String[KEY.length];
            for (int i=0; i<KEY.length; i++) {
                fields[i] = c.getString(c.getColumnIndexOrThrow(KEY[i]));
                if(i!=0) predicate.append(" AND ");
                predicate.append(KEY[i]);
                if(fields[i]==null) predicate.append(" IS NULL");
                else { predicate.append("=?"); parameters.add(fields[i]); }
            }
            where=predicate.toString();
            args=parameters.toArray(new String[0]);
            id = Long.parseLong(fields[0]);
            time = live != null ? live.time : Long.parseLong(fields[1]);
            state = Integer.parseInt(fields[2]);
            repeat = Integer.parseInt(fields[3]);
            inserted = fields[4];
            name = live != null ? live.name : fields[6];
        }
        Uri link() {
            // Opaque per-database, per-row and per-occurrence reference. Never expose a database path.
            try {
                MessageDigest digest = MessageDigest.getInstance("SHA-256");
                for (String part : new String[]{database,Long.toString(id),inserted,Long.toString(time)}) {
                    if (part != null) digest.update(part.getBytes(StandardCharsets.UTF_8));
                    digest.update((byte)0);
                }
                return new Uri.Builder().scheme("alarmin").authority("alarm")
                        .appendPath(android.util.Base64.encodeToString(digest.digest(),
                              android.util.Base64.NO_WRAP|android.util.Base64.URL_SAFE|android.util.Base64.NO_PADDING)).build();
            } catch (NoSuchAlgorithmException impossible) { throw new AssertionError(impossible); }
        }
        String label(Activity a) {
            String title = name == null ? "" : name.replaceAll("[\\p{Cntrl}\\p{Cf}]", " ").trim();
            if (title.length() > 84) title = title.substring(0,81)+"…";
            return android.text.format.DateFormat.format("dd.MM.yyyy  HH:mm", time)
                    + (title.isEmpty() ? "" : "   "+title) + "   №"+id;
        }
    }

    private static Target byId(Activity owner, String db, long id, RingControl.Item item) {
        if (id <= 0) return null;
        try (Cursor c = owner.getContentResolver().query(ROWS, null, "_id=?", new String[]{Long.toString(id)}, null)) {
            return c != null && c.moveToFirst() ? new Target(c,db,item) : null;
        }
    }

    static Uri linkFor(Activity owner, long id) {
        Target target = byId(owner,DatabaseProvider.getCurrentDatabaseName(owner),id,null);
        return target == null ? null : target.link();
    }

    @SuppressWarnings("deprecation")
    static <T> T field(Bundle b, String key, Class<T> type) {
        if (b == null || !b.containsKey(key)) return null;
        Object obj = b.get(key);
        if (!type.isInstance(obj)) throw new IllegalArgumentException();
        return type.cast(obj);
    }

    DismissCommand(Activity a, Intent input) {
        Bundle b = input.getExtras();
        String mode = field(b, AlarmClock.EXTRA_ALARM_SEARCH_MODE, String.class);
        String label = field(b,AlarmClock.EXTRA_MESSAGE,String.class);
        Integer hour = field(b,AlarmClock.EXTRA_HOUR,Integer.class);
        Integer minute = field(b,AlarmClock.EXTRA_MINUTES,Integer.class);
        Boolean pm = field(b,AlarmClock.EXTRA_IS_PM,Boolean.class);
        Uri link = input.getData();
        boolean byName = AlarmClock.ALARM_SEARCH_MODE_LABEL.equals(mode);
        boolean byTime = AlarmClock.ALARM_SEARCH_MODE_TIME.equals(mode);
        boolean next = AlarmClock.ALARM_SEARCH_MODE_NEXT.equals(mode);
        all = AlarmClock.ALARM_SEARCH_MODE_ALL.equals(mode);
        if (mode != null && !all && !next && !byName && !byTime) throw new IllegalArgumentException();
        if (link != null && (mode != null || !"alarmin".equals(link.getScheme())
                || !"alarm".equals(link.getEncodedAuthority()) || link.toString().length()!="alarmin://alarm/".length()+43))
            throw new IllegalArgumentException();
        if (byName && (label == null || label.trim().isEmpty() || label.length()>4096 || label.indexOf('\0')!=-1))
            throw new IllegalArgumentException();
        if (!byTime && (hour != null || minute != null || pm != null) || !byName && label != null)
            throw new IllegalArgumentException();
        AlarmSearch time = byTime ? new AlarmSearch(hour,minute,pm) : null;
        clarify = time != null && time.ambiguous();
        String db = Objects.requireNonNull(DatabaseProvider.getCurrentDatabaseName(a));
        HashSet<Long> activeIds = new HashSet<>();
        for (RingControl.Item live : RingControl.active(a)) {
            activeIds.add(live.id);
            Target current = byId(a,db,live.id,live);
            if (current != null) choices.add(current);
        }
        long now=System.currentTimeMillis();
        try (Cursor c = a.getContentResolver().query(ROWS,null,"_id>0 AND state_id IN (1,2) AND next_millis>?",
                new String[]{Long.toString(now)},"next_millis,_id")) {
            if(c==null) throw new IllegalStateException();
            while(c.moveToNext()) {
                Target target = new Target(c,db,null);
                if (!activeIds.contains(target.id)) choices.add(target);
            }
        }
        if (next && !choices.isEmpty()) {
            Target first=Collections.min(choices,(x,y)->Long.compare(x.time,y.time));
            choices.removeIf(t -> activeIds.isEmpty() ? t.time!=first.time : t.item==null);
        }
        if (link != null) choices.removeIf(t -> !link.equals(t.link()));
        if (byName) choices.removeIf(t -> !AlarmSearch.contains(t.name,label.trim()));
        if (byTime) choices.removeIf(t -> {
            Calendar local=Calendar.getInstance();
            local.setTimeInMillis(t.time);
            return !time.matches(local.get(Calendar.HOUR_OF_DAY),local.get(Calendar.MINUTE));
        });
    }

    private static boolean current(Activity owner, Target t) {
        if (!t.database.equals(DatabaseProvider.getCurrentDatabaseName(owner))) return false;
        if (t.item != null) return RingControl.valid(owner,t.item);
        if (t.time <= System.currentTimeMillis()) return false;
        for (RingControl.Item live: RingControl.active(owner)) if (live.id == t.id) return false;
        try (Cursor row=owner.getContentResolver().query(ROWS,new String[]{"_id"},t.where,t.args,null)) {
            return row!=null && row.moveToFirst();
        }
    }

    private static boolean skip(Activity owner, Target t) {
        if (!current(owner,t)) return false;
        if (t.item != null) return RingControl.dismiss(owner,t.item);
        var resolver=owner.getContentResolver();
        if (RingControl.isTemporary(t.repeat,t.inserted)) return resolver.delete(ROWS,t.where,t.args)==1;
        ContentValues update=new ContentValues();
        if (t.repeat==0 || t.repeat==25) {
            update.put("state_id",0);
        } else {
            if (t.repeat!=50 && t.repeat!=100 && t.repeat!=150 && t.repeat!=200) return false;
            try (Cursor row=resolver.query(ROWS,null,t.where,t.args,null)) {
                if (row==null || !row.moveToFirst()) return false;
                AlarmInfo alarm=new AlarmInfo(row);
                alarm.setStateId(1);
                ContentValues generated=new ContentValues();
                // Native calendar uses an exclusive lower bound. Keep the saved schedule unchanged.
                alarm.getContentValues(generated,t.time);
                if (alarm.getNextMillis()<=t.time || !Integer.valueOf(1).equals(generated.getAsInteger("state_id")))
                    return false;
                update.put("next_millis",alarm.getNextMillis());
                update.put("state_id",1);
                if (generated.containsKey("offset_millis_utc_to_local"))
                    update.put("offset_millis_utc_to_local",generated.getAsLong("offset_millis_utc_to_local"));
            }
        }
        return t.time>System.currentTimeMillis() && resolver.update(ROWS,update,t.where,t.args)==1;
    }

    boolean apply(Activity owner, int index) {
        boolean changed=false;
        try {
            if (index >= 0 && index<choices.size()) return changed=skip(owner,choices.get(index));
            if (index != -1 || !all || choices.isEmpty()) return false;
            for (Target t: choices) if (!current(owner,t)) return false;
            // Stop the head last. Waiting entries must not start solely because of "dismiss all".
            for(int i=choices.size()-1;i>=0;i--) {
                if (!skip(owner,choices.get(i))) return false;
                changed=true;
            }
            return true;
        } finally {
            if (changed) AlarmReceiver.updateAll(owner,"DISMISS_ALARM");
        }
    }
}
