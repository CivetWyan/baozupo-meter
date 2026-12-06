package com.wyan.meter;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.util.Log;
import android.widget.RemoteViews;

public class MeterWidget extends AppWidgetProvider {
    @Override public void onUpdate(Context c,AppWidgetManager m,int[] ids){updateAll(c);}
    private static void fill(Context c,RemoteViews v,Protocol.Meter m,int label,int remaining,int total,int status){
        SharedPreferences p=Store.prefs(c);
        boolean has=Store.updated(c,m)>0;long rem=p.getLong(Store.key(m,"remaining"),0);
        v.setTextViewText(label,Profile.meterName(c,m)+" · "+m.unit);
        v.setTextViewText(remaining,has?Protocol.kwh(rem):"—");
        boolean low=Profile.lowNow(c,m);
        v.setTextColor(remaining,c.getColor(low?R.color.warning:m==Protocol.POWER?R.color.ink:R.color.water));
        String line;
        if(!Store.configured(c,m))line="未添加";
        else if(!has)line="等待读取";
        else{
            line="约 ¥"+Profile.yuan(Profile.money(c,m,rem));
            try{Usage.Daily d=History.todayUsage(c,m);if(d!=null)line+=" · 今日 "+Protocol.kwh(d.usage);}
            catch(RuntimeException e){Log.w("Meter","widget history",e);}
        }
        v.setTextViewText(total,low?line+" · 余额不足":line);
        v.setTextColor(total,c.getColor(low?R.color.warning:R.color.muted));
        v.setTextViewText(status,Store.brief(c,m));
        v.setTextColor(status,c.getColor(Store.stale(c,m)?R.color.warning:R.color.muted));
    }
    static void updateAll(Context c){
        AppWidgetManager manager=AppWidgetManager.getInstance(c);
        int[] ids=manager.getAppWidgetIds(new ComponentName(c,MeterWidget.class));
        if(ids.length==0)return;
        RemoteViews v=new RemoteViews(c.getPackageName(),R.layout.meter_widget);
        v.setTextViewText(R.id.header,Profile.heading(c));
        fill(c,v,Protocol.POWER,R.id.label,R.id.remaining,R.id.total,R.id.status);
        fill(c,v,Protocol.WATER,R.id.water_label,R.id.water_remaining,R.id.water_total,R.id.water_status);
        v.setOnClickPendingIntent(R.id.card,PendingIntent.getActivity(c,1,new Intent(c,MainActivity.class),PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE));
        Intent refresh=new Intent(c,MeterService.class).setAction(MeterService.REFRESH);
        v.setOnClickPendingIntent(R.id.refresh,PendingIntent.getForegroundService(c,2,refresh,PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE));
        for(int id:ids)manager.updateAppWidget(id,v);
    }
}
