package com.omrade.alarmin;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.KeyguardManager;
import android.app.VoiceInteractor;
import android.content.Intent;
import android.os.Bundle;
import android.provider.AlarmClock;
import android.util.Log;
import android.view.WindowManager;

import com.omrade.alarmin.alarms.DirectBoot;
import com.omrade.alarmin.alarms.RingControl;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Android verifies SET_ALARM on this activity before it receives any command, even explicit intents. */
public final class AlarmCommandActivity extends Activity {
    private boolean completed;
    private DismissCommand dismissal;
    private AlertDialog dialog;
    private VoiceInteractor.Request voiceRequest;

    private String text(String ru, String en) {
        return "ru".equals(Locale.getDefault().getLanguage()) ? ru : en;
    }

    private boolean unlocked() {
        return DirectBoot.unlocked(this) && !getSystemService(KeyguardManager.class).isDeviceLocked();
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        Intent command = getIntent();
        // These are one-use requests. A new invocation gets a new Activity. Never replay a restored task.
        if (state!=null || command==null || (command.getFlags()&Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY)!=0
                || !unlocked()) { finish(); return; }
        setIntent(new Intent());
        try {
            String action=command.getAction();
            if (AlarmClock.ACTION_SET_ALARM.equals(action)) {
                long id=SetAlarmCommand.set(this,command);
                Intent result=null;
                if(id>0) {
                    var link=DismissCommand.linkFor(this,id);
                    if(link!=null) result=new Intent().setData(link);
                }
                finishRequest(id>=0,result,id>0 ? text("Будильник включён","Alarm set") : null);
            } else if (AlarmClock.ACTION_SNOOZE_ALARM.equals(action)) {
                Integer minutes=DismissCommand.field(command.getExtras(),AlarmClock.EXTRA_ALARM_SNOOZE_DURATION,Integer.class);
                if(command.getData()!=null || (minutes!=null&&(minutes<1||minutes>1440))) {
                    finishRequest(false,null,null);
                    return;
                }
                boolean snoozed=false;
                for (RingControl.Item item:RingControl.active(this)) {
                    if(item.ringing) {
                        snoozed=RingControl.snooze(this,item,minutes==null?0:minutes);
                        break;
                    }
                }
                finishRequest(snoozed,null,text("Сигнал отложен","Alarm snoozed"));
            } else if (AlarmClock.ACTION_DISMISS_ALARM.equals(action)) {
                dismissal=new DismissCommand(this,command);
                if (dismissal.choices.isEmpty()) finishRequest(false,null,null);
                else if (dismissal.choices.size()==1 && !dismissal.all && !dismissal.clarify) select(0);
                else choose();
            } else finish();
        } catch (RuntimeException invalid) {
            Log.w("Alarmin","AlarmClock request rejected ("+invalid.getClass().getSimpleName()+")");
            finishRequest(false,null,null);
        }
    }

    private void select(int index) {
        if (completed || isFinishing() || isDestroyed()) return;
        boolean applied=false;
        try {
            applied=unlocked() && dismissal.apply(this,index);
        } catch (RuntimeException failure) {
            Log.w("Alarmin","AlarmClock selection failed ("+failure.getClass().getSimpleName()+")");
        }
        finishRequest(applied,null,text("Сигнал отменён","Alarm dismissed"));
    }

    private void choose() {
        String title=text("Какой сигнал отменить?", "Which alarm should be dismissed?");
        List<String> options=new ArrayList<>();
        for(DismissCommand.Target target:dismissal.choices) {
            String prefix=target.item==null?"":target.item.ringing?
                    text("Звонит · ","Ringing · "):text("В очереди · ","Queued · ");
            options.add(prefix+target.label(this));
        }
        int count=options.size();
        if (dismissal.all && count>1) options.add(text("Отменить все сигналы из списка", "Dismiss all listed alarms")+" ("+count+")");
        dialog=new AlertDialog.Builder(this,android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle(title).setItems(options.toArray(new String[0]),(d,n)->select(n==count?-1:n))
                .setNegativeButton(android.R.string.cancel,(d,n)->finishRequest(false,null,null))
                .setOnCancelListener(d->finishRequest(false,null,null)).create();
        if (dialog.getWindow()!=null) dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        dialog.show();
        if (!isVoiceInteraction() || getVoiceInteractor()==null || options.size()>32) return;
        try {
            VoiceInteractor.PickOptionRequest.Option[] entries=new VoiceInteractor.PickOptionRequest.Option[options.size()];
            for(int i=0;i<entries.length;i++) entries[i]=new VoiceInteractor.PickOptionRequest.Option(options.get(i),i);
            voiceRequest=new VoiceInteractor.PickOptionRequest(new VoiceInteractor.Prompt(title),entries,null) {
                @Override public void onPickOptionResult(boolean finished,Option[] selected,Bundle data) {
                    if (!finished || completed || isDestroyed()) return;
                    voiceRequest=null;
                    if(selected==null || selected.length!=1 || selected[0]==null) return;
                    int i=selected[0].getIndex();
                    if (i<0 || i>=entries.length) return;
                    if(i==count) {
                        // Never accept a bulk operation from unconfirmed speech recognition.
                        return;
                    }
                    select(i);
                }
                @Override public void onCancel() {
                    if (voiceRequest==this && !completed) finishRequest(false,null,null);
                }
            };
            if(!getVoiceInteractor().submitRequest(voiceRequest)) voiceRequest=null;
        } catch(RuntimeException unavailable) { voiceRequest=null; }
    }

    private void finishRequest(boolean success,Intent data,String message) {
        if(completed) return;
        completed=true;
        setResult(success?RESULT_OK:RESULT_CANCELED,data);
        if(dialog!=null) dialog.dismiss();
        cancelVoice();
        if (success && message!=null && isVoiceInteraction() && getVoiceInteractor()!=null) {
            try {
                voiceRequest=new VoiceInteractor.CompleteVoiceRequest(new VoiceInteractor.Prompt(message),null) {
                    @Override public void onCompleteResult(Bundle result) { finish(); }
                    @Override public void onCancel() { finish(); }
                };
                if(getVoiceInteractor().submitRequest(voiceRequest)) {
                    getWindow().getDecorView().postDelayed(this::finish,5000);
                    return;
                }
            } catch (RuntimeException unavailable) { voiceRequest=null; }
        }
        finish();
    }

    private void cancelVoice() {
        VoiceInteractor.Request request=voiceRequest;
        voiceRequest=null;
        if(request!=null) try { request.cancel(); }
        catch(RuntimeException ignored) { }
    }

    @Override protected void onDestroy() {
        completed=true;
        cancelVoice();
        if(dialog!=null) dialog.dismiss();
        super.onDestroy();
    }
}
