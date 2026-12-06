package com.wyan.meter;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.Locale;

/** User-editable information: names shown in the app and widget, unit prices and low-balance limits. */
final class Profile {
    private Profile(){}
    static final String DEFAULT_TITLE="包租婆管家助手";
    private static SharedPreferences p(Context c){return Store.prefs(c);}

    static String title(Context c){String s=p(c).getString("profile_title","").trim();return s.isEmpty()?DEFAULT_TITLE:s;}
    /** Room / door number, e.g. A101. Empty when not set. */
    static String room(Context c){return p(c).getString("profile_room","").trim();}
    static String meterName(Context c,Protocol.Meter m){
        String s=p(c).getString("profile_name_"+m.id,"").trim();return s.isEmpty()?Protocol.kind(m):s;
    }
    /** Yuan per unit; defaults are the hostel tariff shown in the vendor mini program (1.5 元/度, 11 元/m³). */
    static double price(Context c,Protocol.Meter m){return number(c,"profile_price_"+m.id,m==Protocol.POWER?1.5:11.0);}
    static boolean alarmOn(Context c){return p(c).getBoolean("alarm_on",true);}
    /** Remind when the remaining balance is worth less than this many yuan. */
    static double alarmBelow(Context c,Protocol.Meter m){return number(c,"alarm_below_"+m.id,20.0);}

    static double money(Context c,Protocol.Meter m,long hundredths){return hundredths/100.0*price(c,m);}
    static boolean isLow(Context c,Protocol.Meter m,long hundredths){return money(c,m,hundredths)<alarmBelow(c,m);}
    /** True when the meter has a reading, reminders are on and that reading is below the limit. */
    static boolean lowNow(Context c,Protocol.Meter m){
        return alarmOn(c)&&Store.configured(c,m)&&Store.updated(c,m)>0&&isLow(c,m,Store.prefs(c).getLong(Store.key(m,"remaining"),0));
    }
    /** Short heading for the widget and notifications: the room number when set, otherwise the title. */
    static String heading(Context c){String r=room(c);return r.isEmpty()?title(c):r;}

    static String yuan(double v){return String.format(Locale.US,"%.2f",v);}
    /** Prices and limits without trailing zeros, e.g. 11 or 0.65. */
    static String plain(double v){
        String s=String.format(Locale.US,"%.2f",v);
        return s.contains(".")?s.replaceAll("0+$","").replaceAll("\\.$",""):s;
    }

    static void save(Context c,String title,String room,String powerName,String waterName,double powerPrice,double waterPrice,
                     boolean alarm,double powerBelow,double waterBelow){
        p(c).edit().putString("profile_title",title).putString("profile_room",room)
            .putString("profile_name_power",powerName).putString("profile_name_water",waterName)
            .putString("profile_price_power",Double.toString(powerPrice)).putString("profile_price_water",Double.toString(waterPrice))
            .putBoolean("alarm_on",alarm)
            .putString("alarm_below_power",Double.toString(powerBelow)).putString("alarm_below_water",Double.toString(waterBelow)).apply();
    }
    private static double number(Context c,String key,double fallback){
        try{String s=p(c).getString(key,"");return s.isEmpty()?fallback:Double.parseDouble(s);}
        catch(NumberFormatException|ClassCastException e){return fallback;}
    }
}
