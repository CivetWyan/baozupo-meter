package com.wyan.meter;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

/**
 * Reading history: one row per meter (and Bluetooth address) per day, holding that day's first and latest
 * reading. Later readings on the same day overwrite the latest values, so the table stays small no matter
 * how often the service polls. Rows are keyed by address, so scanning a different meter starts a fresh history.
 */
final class History extends SQLiteOpenHelper {
    private static History instance;
    static synchronized History get(Context c){
        if(instance==null)instance=new History(c.getApplicationContext());
        return instance;
    }
    private History(Context c){super(c,"history.db",null,1);}
    @Override public void onCreate(SQLiteDatabase db){
        db.execSQL("CREATE TABLE days(meter TEXT NOT NULL,mac TEXT NOT NULL,day INTEGER NOT NULL,"
            +"first_ts INTEGER NOT NULL,last_ts INTEGER NOT NULL,first_total INTEGER NOT NULL,last_total INTEGER NOT NULL,"
            +"first_rem INTEGER NOT NULL,last_rem INTEGER NOT NULL,PRIMARY KEY(meter,mac,day))");
    }
    @Override public void onUpgrade(SQLiteDatabase db,int from,int to){}

    static int day(long ts){return (int)Instant.ofEpochMilli(ts).atZone(ZoneId.systemDefault()).toLocalDate().toEpochDay();}
    static int today(){return day(System.currentTimeMillis());}
    static LocalDate date(int day){return LocalDate.ofEpochDay(day);}

    static void record(Context c,Protocol.Meter m,String mac,long ts,long remaining,long total){
        if(mac==null||mac.isEmpty())return;
        SQLiteDatabase db=get(c).getWritableDatabase();
        int d=day(ts);
        ContentValues v=new ContentValues();
        v.put("last_ts",ts);v.put("last_total",total);v.put("last_rem",remaining);
        int n=db.update("days",v,"meter=? AND mac=? AND day=?",new String[]{m.id,mac,Integer.toString(d)});
        if(n==0){
            v.put("meter",m.id);v.put("mac",mac);v.put("day",d);
            v.put("first_ts",ts);v.put("first_total",total);v.put("first_rem",remaining);
            db.insert("days",null,v);
        }
    }

    /** Rows inside [from,to] plus the nearest row on either side, which gap averaging needs. */
    static List<Usage.Row> rows(Context c,Protocol.Meter m,String mac,int from,int to){
        SQLiteDatabase db=get(c).getReadableDatabase();
        List<Usage.Row> out=new ArrayList<>();
        query(db,m,mac,"day<?",new String[]{Integer.toString(from)},"day DESC","1",out);
        query(db,m,mac,"day>=? AND day<=?",new String[]{Integer.toString(from),Integer.toString(to)},"day ASC",null,out);
        query(db,m,mac,"day>?",new String[]{Integer.toString(to)},"day ASC","1",out);
        return out;
    }
    private static void query(SQLiteDatabase db,Protocol.Meter m,String mac,String where,String[] extra,String order,String limit,List<Usage.Row> out){
        String[] args=new String[2+extra.length];args[0]=m.id;args[1]=mac;System.arraycopy(extra,0,args,2,extra.length);
        try(Cursor q=db.query("days",new String[]{"day","first_ts","last_ts","first_total","last_total","first_rem","last_rem"},
                "meter=? AND mac=? AND "+where,args,null,null,order,limit)){
            while(q.moveToNext())out.add(new Usage.Row(q.getInt(0),q.getLong(1),q.getLong(2),q.getLong(3),q.getLong(4),q.getLong(5),q.getLong(6)));
        }
    }

    /** Daily figures for the meter currently configured in this slot; all null when it has no history. */
    static Usage.Daily[] range(Context c,Protocol.Meter m,int from,int to){
        String mac=Store.mac(c,m);
        if(mac.isEmpty())return new Usage.Daily[Math.max(0,to-from+1)];
        return Usage.compute(rows(c,m,mac,from,to),from,to);
    }
    static Usage.Daily[] month(Context c,Protocol.Meter m,YearMonth ym){
        return range(c,m,(int)ym.atDay(1).toEpochDay(),(int)ym.atEndOfMonth().toEpochDay());
    }
    static Usage.Daily todayUsage(Context c,Protocol.Meter m){int t=today();return range(c,m,t,t)[0];}
    static void clear(Context c){get(c).getWritableDatabase().delete("days",null,null);}
}
