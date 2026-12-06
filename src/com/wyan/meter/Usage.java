package com.wyan.meter;

import java.util.List;

/**
 * Daily consumption from at most one stored row per meter per day (the day's first and latest reading).
 * Consumption comes from the cumulative counter, so recharges do not distort it. When several days pass
 * without a reading, the counter difference is spread evenly over those days and marked as estimated.
 * Pure Java so it can be tested on a desktop JVM.
 */
public final class Usage {
    private Usage(){}

    /** One stored row: day is the local epoch day; values are hundredths of a unit. */
    public static final class Row {
        public final int day;
        public final long firstTs,lastTs,firstTotal,lastTotal,firstRemaining,lastRemaining;
        public Row(int day,long firstTs,long lastTs,long firstTotal,long lastTotal,long firstRemaining,long lastRemaining){
            this.day=day;this.firstTs=firstTs;this.lastTs=lastTs;this.firstTotal=firstTotal;this.lastTotal=lastTotal;
            this.firstRemaining=firstRemaining;this.lastRemaining=lastRemaining;
        }
    }

    /** Computed figures for one calendar day. */
    public static final class Daily {
        public final int day;
        /** Consumption in hundredths. */
        public long usage;
        /** Averaged across a gap of days without readings. */
        public boolean estimated;
        /** First day on record: only covers the time since the first reading. */
        public boolean partial;
        /** Detected top-up, in hundredths of a unit; 0 if none. */
        public long recharge;
        /** Latest reading taken that day, or -1 when the day has no reading of its own. */
        public long endTotal=-1,endRemaining=-1,endTs=-1;
        Daily(int day){this.day=day;}
        public boolean hasReading(){return endTs>=0;}
    }

    /** Top-ups smaller than this (0.10 unit) are treated as rounding noise. */
    static final long RECHARGE_MIN=10;

    /**
     * Rows must be sorted by day, at most one per day. They may extend beyond [from,to]; rows just outside
     * the range are needed so that gaps crossing the range boundary are averaged correctly.
     * Returns an array indexed by day-from; entries are null where nothing is known.
     */
    public static Daily[] compute(List<Row> rows,int from,int to){
        Daily[] out=new Daily[Math.max(0,to-from+1)];
        Row prev=null;
        for(Row r:rows){
            if(prev!=null&&r.day<=prev.day)throw new IllegalArgumentException("rows must be sorted by day without duplicates");
            if(prev==null){
                Daily d=at(out,from,r.day);
                if(d!=null){
                    d.usage=Math.max(0,r.lastTotal-r.firstTotal);d.partial=true;
                    d.recharge=recharge(r.firstRemaining,r.lastRemaining,d.usage);
                }
            }else{
                int gap=r.day-prev.day;
                long delta=Math.max(0,r.lastTotal-prev.lastTotal);
                long base=delta/gap,extra=delta%gap;
                for(int k=1;k<=gap;k++){
                    Daily d=at(out,from,prev.day+k);
                    if(d==null)continue;
                    // Spread the remainder over the last days so the parts add up exactly.
                    d.usage=base+(k>gap-extra?1:0);
                    d.estimated=gap>1;
                }
                Daily d=at(out,from,r.day);
                if(d!=null)d.recharge=recharge(prev.lastRemaining,r.lastRemaining,delta);
            }
            Daily d=at(out,from,r.day);
            if(d!=null){d.endTotal=r.lastTotal;d.endRemaining=r.lastRemaining;d.endTs=r.lastTs;}
            prev=r;
        }
        return out;
    }
    private static Daily at(Daily[] out,int from,int day){
        int i=day-from;
        if(i<0||i>=out.length)return null;
        if(out[i]==null)out[i]=new Daily(day);
        return out[i];
    }
    /** Remaining balance only rises through a top-up: rise = (after - before) + what was used in between. */
    static long recharge(long before,long after,long used){
        long r=after-before+used;
        return r>=RECHARGE_MIN?r:0;
    }

    /** Totals over a computed range. */
    public static final class Summary {
        public long total,max=-1,recharged;
        public int days,measured,estimated,maxDay=-1;
        public double average(){return days==0?0:(double)total/days;}
    }
    public static Summary summarise(Daily[] days){
        Summary s=new Summary();
        for(Daily d:days){
            if(d==null)continue;
            s.days++;s.total+=d.usage;s.recharged+=d.recharge;
            if(d.estimated)s.estimated++;else s.measured++;
            if(d.usage>s.max){s.max=d.usage;s.maxDay=d.day;}
        }
        return s;
    }
}
