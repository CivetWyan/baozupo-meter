package com.wyan.meter;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;

/**
 * Low-balance reminder. After each successful reading the remaining amount is valued at the user's unit
 * price; below the user's limit a high-priority notification is posted, repeated at most every 12 hours
 * while the balance stays low. Once the balance is back above the limit (after a top-up) the next drop
 * alerts again immediately.
 */
final class Alarm {
    private Alarm(){}
    static final String CHANNEL="balance";
    static final long REPEAT=12*3600*1000L;

    static void channel(Context c){
        NotificationChannel ch=new NotificationChannel(CHANNEL,"余额不足提醒",NotificationManager.IMPORTANCE_HIGH);
        ch.setDescription("电费或水费低于设定下限时提醒充值");
        c.getSystemService(NotificationManager.class).createNotificationChannel(ch);
    }
    static int id(Protocol.Meter m){return m==Protocol.POWER?301:302;}

    static void check(Context c,Protocol.Meter m,long remaining){
        SharedPreferences p=Store.prefs(c);
        String key=Store.key(m,"alarm_at");
        if(!Profile.alarmOn(c)||!Profile.isLow(c,m,remaining)){
            if(p.contains(key)){p.edit().remove(key).apply();c.getSystemService(NotificationManager.class).cancel(id(m));}
            return;
        }
        long now=System.currentTimeMillis();
        if(now-p.getLong(key,0)<REPEAT)return;
        if(send(c,m,remaining,false))p.edit().putLong(key,now).apply();
    }
    /** Re-evaluate both meters against their stored readings, e.g. after the limits were edited. */
    static void recheck(Context c){
        SharedPreferences p=Store.prefs(c);
        for(Protocol.Meter m:Protocol.METERS){
            p.edit().remove(Store.key(m,"alarm_at")).apply();
            c.getSystemService(NotificationManager.class).cancel(id(m));
            if(Store.configured(c,m)&&Store.updated(c,m)>0)check(c,m,p.getLong(Store.key(m,"remaining"),0));
        }
    }
    static boolean allowed(Context c){
        return c.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)==PackageManager.PERMISSION_GRANTED
            &&c.getSystemService(NotificationManager.class).areNotificationsEnabled();
    }
    /** Returns false when notifications are not permitted. */
    static boolean send(Context c,Protocol.Meter m,long remaining,boolean test){
        if(!allowed(c))return false;
        channel(c);
        String name=Profile.meterName(c,m);
        String title=(test?"【测试】":"")+(Profile.room(c).isEmpty()?"":Profile.room(c)+" ")+name+"余额不足，请及时充值";
        String text="剩余 "+Protocol.kwh(remaining)+" "+m.unit+"，约 ¥"+Profile.yuan(Profile.money(c,m,remaining))
            +"，已低于提醒线 ¥"+Profile.plain(Profile.alarmBelow(c,m))+"。";
        PendingIntent open=PendingIntent.getActivity(c,10+id(m),new Intent(c,MainActivity.class),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
        Notification n=new Notification.Builder(c,CHANNEL).setSmallIcon(R.drawable.ic_meter)
            .setContentTitle(title).setContentText(text).setStyle(new Notification.BigTextStyle().bigText(text))
            .setContentIntent(open).setAutoCancel(true).setCategory(Notification.CATEGORY_REMINDER)
            .setWhen(System.currentTimeMillis()).setShowWhen(true).build();
        c.getSystemService(NotificationManager.class).notify(id(m),n);
        return true;
    }
}
