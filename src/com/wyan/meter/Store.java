package com.wyan.meter;

import android.content.Context;
import android.content.SharedPreferences;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

final class Store {
    static SharedPreferences prefs(Context c){return c.getSharedPreferences("meter",Context.MODE_PRIVATE);}
    /** Electricity uses unprefixed keys (inherited from the single-meter version), water is prefixed. */
    static String key(Protocol.Meter m,String name){return m==Protocol.POWER?name:m.id+"_"+name;}
    static String mac(Context c,Protocol.Meter m){return prefs(c).getString(key(m,"mac"),"");}
    static String sn(Context c,Protocol.Meter m){return prefs(c).getString(key(m,"sn"),"");}
    static boolean configured(Context c,Protocol.Meter m){return !mac(c,m).isEmpty();}
    static boolean anyConfigured(Context c){for(Protocol.Meter m:Protocol.METERS)if(configured(c,m))return true;return false;}
    /** Saving a different address discards readings and transaction state that belonged to the old meter. */
    static void configure(Context c,Protocol.Meter m,String mac,String sn){
        SharedPreferences.Editor e=prefs(c).edit();
        if(!mac.equals(mac(c,m))){
            for(String k:new String[]{"remaining","total","updated","next_sequence","raw","alarm_at"})e.remove(key(m,k));
            e.putString(key(m,"status"),mac.isEmpty()?"未配置":"已配置，等待读取");
        }
        e.putString(key(m,"mac"),mac).putString(key(m,"sn"),sn==null?"":sn).apply();
        MeterWidget.updateAll(c);
    }
    static String time(long when){return new SimpleDateFormat("HH:mm:ss",Locale.CHINA).format(new Date(when));}
    static String shortTime(long when){return new SimpleDateFormat("HH:mm",Locale.CHINA).format(new Date(when));}
    static long updated(Context c,Protocol.Meter m){return prefs(c).getLong(key(m,"updated"),0);}
    static long lastUpdate(Context c){
        long latest=0;for(Protocol.Meter m:Protocol.METERS)latest=Math.max(latest,updated(c,m));return latest;
    }
    static String status(Context c,Protocol.Meter m){
        if(!configured(c,m))return "未配置";
        SharedPreferences p=prefs(c); long when=updated(c,m);
        String state=p.getString(key(m,"status"),"尚未读取");
        return state+(when>0?" · "+time(when)+" 更新":"");
    }
    /** Compact per-meter line for the widget. */
    static String brief(Context c,Protocol.Meter m){
        if(!configured(c,m))return "未配置 · 点卡片设置";
        SharedPreferences p=prefs(c); long when=updated(c,m);
        String state=p.getString(key(m,"status"),"尚未读取");
        if(when>0&&(state.startsWith("蓝牙自动更新")||state.startsWith("刚刚读取")))return shortTime(when)+" 更新";
        return state+(when>0?" · "+shortTime(when):"");
    }
    static String summary(Context c){
        StringBuilder s=new StringBuilder();
        for(Protocol.Meter m:Protocol.METERS){
            if(s.length()>0)s.append("；");
            s.append(m.name).append(" ").append(status(c,m));
        }
        return s.toString();
    }
    static void status(Context c,Protocol.Meter m,String value){prefs(c).edit().putString(key(m,"status"),value).apply();MeterWidget.updateAll(c);}
    static void status(Context c,String value){
        SharedPreferences.Editor e=prefs(c).edit();
        for(Protocol.Meter m:Protocol.METERS)e.putString(key(m,"status"),value);
        e.apply();MeterWidget.updateAll(c);
    }
    static boolean stale(Context c,Protocol.Meter m){
        if(!configured(c,m))return false;
        return System.currentTimeMillis()-updated(c,m)>Math.max(180000,prefs(c).getLong("interval",60000)*3);
    }
}
