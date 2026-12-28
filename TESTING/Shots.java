package com.omrade.alarmin.qa;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.app.Instrumentation;
import android.app.Notification;
import android.app.UiAutomation;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Rect;
import android.os.Bundle;
import android.os.SystemClock;
import android.util.Base64;
import android.util.Log;
import android.view.accessibility.AccessibilityNodeInfo;
import java.io.ByteArrayOutputStream;

/** Transport test images only through the instrumentation connection. No storage permission or file on device. */
public final class Shots {
    private static final String APP = "com.omrade.alarmin";
    private static Instrumentation host;
    private static boolean enabled;

    static void start(Instrumentation test, Context app, boolean capture) {
        host = test;
        enabled = capture && app.getSharedPreferences("qa_alpha_3_update_work",0).contains("path")
                && app.getSharedPreferences("database",0).getString("custom_folder","")
                    .equals(app.getSharedPreferences("qa_alpha_3_update_work",0).getString("path",null));
    }

    public static void report(String text) {
        Log.i("AlarminProbe", text);
        Bundle details = new Bundle();
        details.putString("observation",text);
        host.sendStatus(1,details);
    }

    private static void send(String name, Bitmap picture) {
        if (picture == null || !name.matches("[a-z0-9-]+")) throw new AssertionError("Invalid image " + name);
        var bytes = new ByteArrayOutputStream();
        picture.compress(Bitmap.CompressFormat.PNG,100,bytes);
        picture.recycle();
        var data = Base64.encodeToString(bytes.toByteArray(),Base64.NO_WRAP);
        for (int i=0; i<data.length(); i+=30000) {
            var chunk = new Bundle();
            chunk.putString("png", name+" "+i+" "+data.substring(i,Math.min(i+30000,data.length())));
            host.sendStatus(1,chunk);
        }
        report("Saved "+name+" "+bytes.size());
    }

    private static boolean ours(UiAutomation ui) {
        var root = ui.getRootInActiveWindow();
        return root != null && APP.equals(String.valueOf(root.getPackageName()));
    }

    public static void show(String name) {
        if (!enabled) return;
        var ui = host.getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES);
        SystemClock.sleep(600);
        for(int i=0;i<8 && !ours(ui);i++) SystemClock.sleep(100);
        if (!ours(ui)) { report("Skipped "+name+" outside app window"); return; }
        Bitmap bitmap = ui.takeScreenshot();
        if (ours(ui)) send(name,bitmap);
        else report("Skipped "+name+" while switching window");
    }

    /** Capture only the app surface when a persistent system banner covers its title. */
    public static void alarmWindow(String name) throws Exception {
        if (!enabled) return;
        var result = new java.util.concurrent.CompletableFuture<Bitmap>();
        host.runOnMainSync(() -> {
            var a = ((ProbeRunner)host).alarmWindow();
            if (a == null || a.isDestroyed() || a.isFinishing()) {
                result.complete(null);
                return;
            }
            var view = a.getWindow().getDecorView();
            var frame = Bitmap.createBitmap(view.getWidth(),view.getHeight(),Bitmap.Config.ARGB_8888);
            android.view.PixelCopy.request(a.getWindow(),frame,
                    code -> result.complete(code == android.view.PixelCopy.SUCCESS ? frame : null),
                    view.getHandler());
        });
        var bitmap = result.get(3,java.util.concurrent.TimeUnit.SECONDS);
        if (bitmap == null) report("Missing alarm surface");
        else send(name,bitmap);
    }

    private static String shell(Context app) {
        return app.createDeviceProtectedStorageContext().getSharedPreferences("appearance",0)
                .getBoolean("expressive",false) ? "expressive" : "classic";
    }

    public static void icon(Context app, Notification n, String kind) {
        int small = app.getResources().getIdentifier("status_expressive","drawable",APP);
        if (n == null || small == 0 || n.getSmallIcon() == null || n.icon != small
                || n.getLargeIcon() != null || n.largeIcon != null
                || n.extras.get(Notification.EXTRA_LARGE_ICON) != null)
            throw new AssertionError("Unexpected "+kind+" icon");
        if (android.os.Build.VERSION.SDK_INT >= 28 && n.getSmallIcon().getResId()!=small)
            throw new AssertionError("Mismatched small icon "+kind);
        report("PASS "+kind+" notification, "+app.getResources().getResourceEntryName(small)
                +", no large icon");
    }

    /** Prepare two silent cards with the old app. Inspect them after install -r, before refreshing the UI. */
    static String migration(Context app,String action) throws Exception {
        if (!enabled) throw new AssertionError("Expected isolated test session");
        var manager = app.getSystemService(android.app.NotificationManager.class);
        var marker = app.getSharedPreferences("qa_alarmin_icons",0);
        String tag = marker.getString("tag",null);
        boolean replay = action.equals("replayIcons") || action.equals("stageLegacy");
        if (action.equals("prepareIcons") || replay) {
            if (tag != null) throw new AssertionError("Outstanding marked cards");
            tag = "AlarminIconsQA-"+java.util.UUID.randomUUID();
            if (!marker.edit().putString("tag",tag).commit()) throw new AssertionError("No QA marker");
            var make = Class.forName(APP+".birthdays.ReminderNotifications",true,app.getClassLoader())
                    .getMethod("create",Context.class,boolean.class,boolean.class,boolean.class);
            for (int id=1; id<=2; id++) {
                var builder=(Notification.Builder)make.invoke(null,app,id==1,false,false);
                var open = new android.content.Intent().setClassName(APP,APP+".RouterActivity")
                        .setData(android.net.Uri.parse("alarmin://test/"+tag+"/"+id));
                var target=android.app.PendingIntent.getActivity(app,id,open,android.app.PendingIntent.FLAG_IMMUTABLE);
                if (replay) builder.setLargeIcon(android.graphics.drawable.Icon.createWithResource(app,
                        app.getResources().getIdentifier("ex_launcher","mipmap",APP)));
                manager.notify(tag,id,builder.setContentTitle(tag+id).setContentIntent(target)
                        .addAction(new Notification.Action.Builder(null,"QA",target).build()).build());
            }
            SystemClock.sleep(900);
            if (verifyIcons(app,tag,true)!=2) throw new AssertionError("Two old pictures expected");
            if (!action.equals("replayIcons")) return "PASS two marked reminders with large icons before update";
            var refresh = Class.forName(APP+".NotificationAppearance",true,app.getClassLoader())
                    .getDeclaredMethod("refreshPosted",Context.class);
            refresh.setAccessible(true);
            refresh.invoke(null,app);
        }
        if (tag==null || !tag.startsWith("AlarminIconsQA-")) throw new AssertionError("Missing card marker");
        try {
            if (action.equals("cleanIcons")) return "Removed test notifications";
            SystemClock.sleep(1200);
            int found = verifyIcons(app,tag,false);
            if (found!=2) throw new AssertionError("Retained after update: "+found);
            return "PASS two retained reminders, original tags, titles, intents and actions, no large icons";
        } finally {
            for (int id=1; id<=2; id++) manager.cancel(tag,id);
            app.deleteSharedPreferences("qa_alarmin_icons");
        }
    }

    private static int verifyIcons(Context app,String tag,boolean before) {
        int count=0;
        for (var entry : app.getSystemService(android.app.NotificationManager.class).getActiveNotifications()) {
            if (!tag.equals(entry.getTag())) continue;
            var n=entry.getNotification();
            if (!(tag+entry.getId()).equals(n.extras.getString(Notification.EXTRA_TITLE))
                    || n.contentIntent==null || !APP.equals(n.contentIntent.getCreatorPackage())
                    || n.actions==null || n.actions.length!=1 || !n.contentIntent.equals(n.actions[0].actionIntent)
                    || !(entry.getId()==1?"task_silent":"event_silent").equals(n.getChannelId()))
                throw new AssertionError("Reminder identity or action lost");
            if (before) {
                if (n.getLargeIcon()==null) throw new AssertionError("No original picture");
            } else {
                icon(app,n,entry.getId()==1?"task after upgrade":"event after upgrade");
                if ((n.flags&Notification.FLAG_ONLY_ALERT_ONCE)==0) throw new AssertionError("Repeat alert allowed");
            }
            count++;
        }
        return count;
    }

    // Only the matched QA notification can leave SystemUI. Never export the full shade.
    private static AccessibilityNodeInfo findLabel(AccessibilityNodeInfo root, String label, int depth) {
        if (root == null || depth > 48 || !root.isVisibleToUser()) return null;
        if (label.equals(String.valueOf(root.getText()))) return root;
        for (int i=0; i<root.getChildCount(); i++) {
            var match = findLabel(root.getChild(i),label,depth+1);
            if (match != null) return match;
        }
        return null;
    }

    private static Rect card(AccessibilityNodeInfo root,String label) {
        if (root == null || !"com.android.systemui".equals(String.valueOf(root.getPackageName()))) return null;
        var node = findLabel(root,label,0);
        if (node != null) {
            StringBuilder ids=new StringBuilder();
            for(var p=node.getParent();p!=null;p=p.getParent()) {
                var id = p.getViewIdResourceName();
                if (id!=null) ids.append(id.substring(id.lastIndexOf('/')+1)).append(" ");
                if (id!=null && (id.endsWith("/status_bar_latest_event_content")
                        || id.endsWith("/expandableNotificationRow") || id.endsWith("/notification_content_container")
                        || id.endsWith("/notification_main_column_container") || id.endsWith("/notification_view"))) {
                    Rect r = new Rect();
                    p.getBoundsInScreen(r);
                    if (r.height()>0 && r.width()>0) return r;
                }
            }
            report("QA notification parents "+ids);
        }
        return null;
    }

    static void settingsIcon(Context app) {
        if (!enabled) throw new AssertionError("Isolated profile required");
        UiAutomation ui = host.getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES);
        var config = ui.getServiceInfo();
        config.flags |= AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS
                | AccessibilityServiceInfo.FLAG_INCLUDE_NOT_IMPORTANT_VIEWS;
        ui.setServiceInfo(config);
        var launcher = app.getSystemService(android.content.pm.LauncherApps.class)
                .getActivityList(APP, android.os.Process.myUserHandle());
        var icon = launcher.get(0).getIcon(0);
        Bitmap resolved = Bitmap.createBitmap(180, 180, Bitmap.Config.ARGB_8888);
        icon.setBounds(0,0,180,180);
        icon.draw(new android.graphics.Canvas(resolved));
        send("launcher-api-"+shell(app),resolved);
        var details = new android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                android.net.Uri.parse("package:"+APP)).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK);
        app.startActivity(details);
        try {
            for(int i=0;i<30;i++) {
                SystemClock.sleep(350);
                var root = ui.getRootInActiveWindow();
                if (root == null || !"com.android.settings".contentEquals(root.getPackageName())) continue;
                var title = findLabel(root, "Alarmin", 0);
                if (title == null) continue;
                var bounds = new Rect();
                title.getBoundsInScreen(bounds);
                SystemClock.sleep(650);
                var image = ui.takeScreenshot();
                if (image == null) continue;
                int margin = Math.round(app.getResources().getDisplayMetrics().density * 112);
                int y = Math.max(bounds.top - margin, margin / 3);
                int bottom = Math.min(image.getHeight(), bounds.bottom + margin/2);
                if (bottom <= y) { image.recycle(); continue; }
                Bitmap header = Bitmap.createBitmap(image, 0, y, image.getWidth(), bottom - y);
                image.recycle();
                send("android-settings-"+shell(app), header);
                report("PASS Alarmin details via Android Settings and single LauncherApps icon");
                return;
            }
            throw new AssertionError("Alarmin app details missing");
        } finally {
            var root = ui.getRootInActiveWindow();
            if (root != null && "com.android.settings".contentEquals(root.getPackageName()))
                ui.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK);
        }
    }

    public static void verifyUpcoming(Context app) {
        long end = SystemClock.elapsedRealtime()+5000;
        do {
            for (var entry : app.getSystemService(android.app.NotificationManager.class).getActiveNotifications()) {
                if (entry.getId()==10) {
                    icon(app,entry.getNotification(),"restored-upcoming");
                    return;
                }
            }
            SystemClock.sleep(120);
        } while (SystemClock.elapsedRealtime()<end);
        throw new AssertionError("No restored upcoming notification");
    }

    private static boolean saveCard(UiAutomation ui, String label, String name) {
        Rect r = card(ui.getRootInActiveWindow(),label);
        if (r==null) for (var window : ui.getWindows()) {
            r = card(window.getRoot(),label);
            if (r!=null) break;
        }
        if (r==null) return false;
        Bitmap image = ui.takeScreenshot();
        if (image==null || !r.intersect(0,0,image.getWidth(),image.getHeight())
                || r.height() > image.getHeight()/3) return false;
        Bitmap crop = Bitmap.createBitmap(image,r.left,r.top,r.width(),r.height());
        image.recycle();
        send(name,crop);
        return true;
    }

    public static void shade(Context app, String label) {
        if (!enabled) return;
        String shell=shell(app);
        UiAutomation ui = host.getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES);
        var config=ui.getServiceInfo();
        config.flags |= AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS
                | AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
                | AccessibilityServiceInfo.FLAG_INCLUDE_NOT_IMPORTANT_VIEWS;
        ui.setServiceInfo(config);
        if (!ours(ui)) return;
        if (!ui.performGlobalAction(AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS)) return;
        try {
            SystemClock.sleep(1350);
            for (int i=0; i<3; i++) {
                if (saveCard(ui,label,shell+"-upcoming")) return;
                SystemClock.sleep(450);
            }
            report("No visible QA countdown card");
        } finally {
            var root=ui.getRootInActiveWindow();
            if (root != null && "com.android.systemui".equals(String.valueOf(root.getPackageName()))) {
                ui.performGlobalAction(android.os.Build.VERSION.SDK_INT >= 31 ?
                        AccessibilityService.GLOBAL_ACTION_DISMISS_NOTIFICATION_SHADE :
                        AccessibilityService.GLOBAL_ACTION_BACK);
                SystemClock.sleep(1200);
            }
        }
    }

    public static void ringing(Context app,String label) {
        if (!enabled) return;
        String shell=shell(app);
        UiAutomation ui = host.getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES);
        var config=ui.getServiceInfo();
        config.flags |= AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS
                | AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS;
        ui.setServiceInfo(config);
        if (!saveCard(ui,label,shell+"-popup")) report("No visible matching heads-up card");
        show(shell+"-ring");
        if (!ours(ui)) return;
        if (ui.performGlobalAction(AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS)) {
            try {
                SystemClock.sleep(1100);
                if (!saveCard(ui,label,shell+"-notice")) report("No matching shade card bounds");
            } finally {
                var root = ui.getRootInActiveWindow();
                if (root!=null && "com.android.systemui".equals(String.valueOf(root.getPackageName()))) {
                    if (android.os.Build.VERSION.SDK_INT >= 31)
                        ui.performGlobalAction(AccessibilityService.GLOBAL_ACTION_DISMISS_NOTIFICATION_SHADE);
                    else ui.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK);
                    SystemClock.sleep(800);
                }
            }
        }
    }
}
