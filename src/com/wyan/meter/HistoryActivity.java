package com.wyan.meter;

import android.app.Activity;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.text.SimpleDateFormat;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Date;
import java.util.Locale;

/** Month view for one meter: summary figures, daily usage chart, balance trend and the per-day list. */
public class HistoryActivity extends Activity {
    private Protocol.Meter meter=Protocol.POWER;
    private YearMonth month=YearMonth.now();
    private LinearLayout content;
    private TextView monthLabel;
    private Button powerTab,waterTab,next;
    private int selectedDay=-1;

    @Override protected void onCreate(Bundle state){
        super.onCreate(state);
        if("water".equals(getIntent().getStringExtra("meter")))meter=Protocol.WATER;
        if(state!=null){
            meter="water".equals(state.getString("meter"))?Protocol.WATER:Protocol.POWER;
            String m=state.getString("month");if(m!=null)month=YearMonth.parse(m);
        }
        LinearLayout root=Ui.page(this);
        LinearLayout top=Ui.row(this);
        TextView back=Ui.text(this,"‹",30,Ui.INK);back.setPadding(0,0,Ui.dp(this,14),Ui.dp(this,4));back.setOnClickListener(v->finish());
        top.addView(back);
        top.addView(Ui.bold(this,"用量统计",24,Ui.INK),new LinearLayout.LayoutParams(0,-2,1));
        root.addView(top);Ui.space(root,14);

        LinearLayout tabs=Ui.row(this);tabs.setBackground(Ui.bg(this,Ui.SOFT,16));tabs.setPadding(Ui.dp(this,4),Ui.dp(this,4),Ui.dp(this,4),Ui.dp(this,4));
        powerTab=tab(Profile.meterName(this,Protocol.POWER),Protocol.POWER);waterTab=tab(Profile.meterName(this,Protocol.WATER),Protocol.WATER);
        tabs.addView(powerTab,new LinearLayout.LayoutParams(0,Ui.dp(this,42),1));tabs.addView(waterTab,new LinearLayout.LayoutParams(0,Ui.dp(this,42),1));
        root.addView(tabs,new LinearLayout.LayoutParams(-1,-2));Ui.space(root,12);

        LinearLayout nav=Ui.row(this);
        Button prev=small("‹ 上月",v->{month=month.minusMonths(1);selectedDay=-1;render();});
        next=small("下月 ›",v->{month=month.plusMonths(1);selectedDay=-1;render();});
        monthLabel=Ui.bold(this,"",18,Ui.INK);monthLabel.setGravity(Gravity.CENTER);
        nav.addView(prev,new LinearLayout.LayoutParams(Ui.dp(this,84),Ui.dp(this,40)));
        nav.addView(monthLabel,new LinearLayout.LayoutParams(0,-2,1));
        nav.addView(next,new LinearLayout.LayoutParams(Ui.dp(this,84),Ui.dp(this,40)));
        root.addView(nav,new LinearLayout.LayoutParams(-1,-2));Ui.space(root,12);

        content=Ui.column(this);root.addView(content,new LinearLayout.LayoutParams(-1,-2));
        render();
    }
    @Override protected void onSaveInstanceState(Bundle out){super.onSaveInstanceState(out);out.putString("meter",meter.id);out.putString("month",month.toString());}
    @Override protected void onResume(){super.onResume();render();}

    private Button tab(String label,Protocol.Meter m){
        Button b=Ui.button(this,label,false,v->{meter=m;selectedDay=-1;render();});b.setTextSize(15);return b;
    }
    private Button small(String label,View.OnClickListener l){Button b=Ui.button(this,label,false,l);b.setTextSize(13);b.setPadding(0,0,0,0);return b;}

    private String q(long hundredths){return Protocol.kwh(hundredths);}
    private String money(long hundredths){return "¥"+Profile.yuan(Profile.money(this,meter,hundredths));}

    private void render(){
        if(content==null)return;
        boolean power=meter==Protocol.POWER;
        style(powerTab,power);style(waterTab,!power);
        monthLabel.setText(month.getYear()+"年"+month.getMonthValue()+"月");
        next.setEnabled(month.isBefore(YearMonth.now()));next.setAlpha(next.isEnabled()?1f:0.4f);
        content.removeAllViews();
        int color=Ui.color(meter);String unit=meter.unit;
        if(!Store.configured(this,meter)){
            empty("还没有添加"+Profile.meterName(this,meter)+"。回到首页点「扫码添加」，扫一下表上的二维码即可。");return;
        }
        int today=History.today();
        int from=(int)month.atDay(1).toEpochDay(),to=(int)month.atEndOfMonth().toEpochDay();
        Usage.Daily[] days=History.range(this,meter,from,to);
        Usage.Summary s=Usage.summarise(days);
        Usage.Summary prev=Usage.summarise(History.month(this,meter,month.minusMonths(1)));
        Usage.Summary week=Usage.summarise(History.range(this,meter,today-6,today));

        // Summary tiles
        SharedPreferences p=Store.prefs(this);
        boolean has=Store.updated(this,meter)>0;long rem=p.getLong(Store.key(meter,"remaining"),0);
        LinearLayout grid=Ui.column(this);
        tiles(grid,
            tile("本月用量",s.days==0?"—":q(s.total)+" "+unit,s.days==0?"暂无记录":"实测 "+s.measured+" 天 · 估算 "+s.estimated+" 天",color),
            tile("本月费用",s.days==0?"—":money(s.total),"单价 ¥"+Profile.plain(Profile.price(this,meter))+"/"+unit,color));
        tiles(grid,
            tile("日均用量",s.days==0?"—":String.format(Locale.US,"%.2f %s",s.average()/100,unit),s.days==0?"":"按有数据的 "+s.days+" 天",color),
            tile("用量最高",s.maxDay<0?"—":q(s.max)+" "+unit,s.maxDay<0?"":Ui.md(History.date(s.maxDay))+" "+Ui.week(History.date(s.maxDay)),color));
        String left="—",leftSub=week.days==0?"近 7 天暂无用量":"按近 7 天日均 "+String.format(Locale.US,"%.2f",week.average()/100)+" "+unit;
        if(has&&week.days>0&&week.average()>0)left="约 "+(int)Math.floor(rem/week.average())+" 天";
        else if(has&&week.days>0)left="很久";
        tiles(grid,
            tile("当前剩余",has?q(rem)+" "+unit:"—",has?"约 "+money(rem)+(Profile.lowNow(this,meter)?" · 低于提醒线":""):"尚未读取",Profile.lowNow(this,meter)?Ui.WARN:color),
            tile("预计还能用",left,leftSub,color));
        String vs="—",vsSub="上月无记录";
        if(prev.days>0&&s.days>0){
            double a=s.average(),b=prev.average();
            vs=b>0?String.format(Locale.US,"%+.0f%%",(a-b)/b*100):"—";
            vsSub="按日均比较 · 上月 "+q(prev.total)+" "+unit;
        }
        tiles(grid,
            tile("较上月",vs,vsSub,color),
            tile("本月充值",s.recharged==0?"—":"+"+q(s.recharged)+" "+unit,s.recharged==0?"未发现充值":"约 "+money(s.recharged),color));
        content.addView(grid);Ui.space(content,6);

        // Daily usage chart
        int n=days.length;
        double[] usage=new double[n],remaining=new double[n];boolean[] est=new boolean[n];
        for(int i=0;i<n;i++){
            Usage.Daily d=days[i];
            usage[i]=d==null?Double.NaN:d.usage/100.0;est[i]=d!=null&&d.estimated;
            remaining[i]=d==null||!d.hasReading()?Double.NaN:d.endRemaining/100.0;
        }
        int todayIndex=today>=from&&today<=to?today-from:-1;
        LinearLayout chartCard=Ui.card(this,Ui.CARD);
        LinearLayout head=Ui.row(this);
        head.addView(Ui.bold(this,"每日用量 · "+unit,15,Ui.INK),new LinearLayout.LayoutParams(0,-2,1));
        head.addView(legend(color,"实测"));head.addView(legend(Ui.faint(meter),"平均估算"));
        chartCard.addView(head);Ui.space(chartCard,6);
        ChartView chart=new ChartView(this);
        chart.set(ChartView.BARS,usage,est,todayIndex,s.days==0?Double.NaN:s.average()/100,color,Ui.faint(meter));
        chartCard.addView(chart,new LinearLayout.LayoutParams(-1,Ui.dp(this,200)));
        TextView pick=Ui.text(this,"",13,Ui.SUB);pick.setMinLines(2);
        chartCard.addView(pick);
        chart.setOnPick(i->{selectedDay=i;pick.setText(describe(days[i]));});
        int initial=selectedDay>=0&&selectedDay<n&&days[selectedDay]!=null?selectedDay:-1;
        if(initial<0)for(int i=n-1;i>=0;i--)if(days[i]!=null){initial=i;break;}
        if(initial>=0){chart.select(initial);pick.setText(describe(days[initial]));}
        else pick.setText("点按柱子查看当天详情。缺读的日子按前后两次抄表平均分摊，以浅色显示。");
        content.addView(chartCard);Ui.space(content,12);

        // Remaining balance trend
        LinearLayout trendCard=Ui.card(this,Ui.CARD);
        trendCard.addView(Ui.bold(this,"剩余走势 · "+unit,15,Ui.INK));
        trendCard.addView(Ui.text(this,"每天最后一次抄表时的剩余量；上升表示充值",12,Ui.MUTED));Ui.space(trendCard,6);
        ChartView trend=new ChartView(this);
        trend.set(ChartView.LINE,remaining,null,todayIndex,Double.NaN,color,Ui.faint(meter));
        TextView trendPick=Ui.text(this,"",13,Ui.SUB);
        trend.setOnPick(i->{Usage.Daily d=days[i];trendPick.setText(Ui.md(History.date(d.day))+" 剩余 "+q(d.endRemaining)+" "+unit+" · 约 "+money(d.endRemaining));});
        trendCard.addView(trend,new LinearLayout.LayoutParams(-1,Ui.dp(this,170)));trendCard.addView(trendPick);
        content.addView(trendCard);Ui.space(content,12);

        // Per-day list
        LinearLayout list=Ui.card(this,Ui.CARD);
        list.addView(Ui.bold(this,"每日记录",15,Ui.INK));
        list.addView(Ui.text(this,"同一天多次抄表只保留最新一次；几天没抄表时，中间几天按平均值估算",12,Ui.MUTED));
        Ui.space(list,4);
        int shown=0;
        for(int i=n-1;i>=0;i--){
            Usage.Daily d=days[i];
            if(d==null)continue;
            list.addView(dayRow(d,color));shown++;
        }
        if(shown==0)list.addView(Ui.text(this,"\n本月还没有记录。应用每次读到表数时会自动记下当天的读数。",13,Ui.MUTED));
        content.addView(list);
    }

    private String describe(Usage.Daily d){
        if(d==null)return "";
        LocalDate date=History.date(d.day);
        StringBuilder b=new StringBuilder();
        b.append(Ui.md(date)).append(" ").append(Ui.week(date)).append(" · 用量 ").append(q(d.usage)).append(" ").append(meter.unit)
            .append(" · ").append(money(d.usage));
        if(d.estimated)b.append(" · 平均估算");
        if(d.partial)b.append(" · 首日（从首次抄表算起）");
        if(d.recharge>0)b.append("\n当天充值约 +").append(q(d.recharge)).append(" ").append(meter.unit);
        if(d.hasReading())b.append(d.recharge>0?" · ":"\n").append("表底 ").append(q(d.endTotal)).append(" · 剩余 ").append(q(d.endRemaining));
        else b.append("\n当天没有抄表");
        return b.toString();
    }

    private View dayRow(Usage.Daily d,int color){
        LocalDate date=History.date(d.day);
        LinearLayout row=Ui.column(this);row.setPadding(0,Ui.dp(this,10),0,Ui.dp(this,10));
        LinearLayout line=Ui.row(this);
        TextView day=Ui.bold(this,Ui.md(date)+"  "+Ui.week(date),15,Ui.INK);
        line.addView(day,new LinearLayout.LayoutParams(0,-2,1));
        if(d.estimated)line.addView(chip("估算",Ui.SOFT,Ui.SUB));
        if(d.partial)line.addView(chip("首日",Ui.SOFT,Ui.SUB));
        if(d.recharge>0)line.addView(chip("充值",Ui.WARN_BG,Ui.WARN));
        TextView amount=Ui.number(this,q(d.usage)+" "+meter.unit,16,color);amount.setPadding(Ui.dp(this,10),0,0,0);
        line.addView(amount);
        row.addView(line);
        StringBuilder sub=new StringBuilder(money(d.usage));
        if(d.hasReading()){
            sub.append(" · 表底 ").append(q(d.endTotal)).append(" · 剩余 ").append(q(d.endRemaining));
            sub.append(" · ").append(new SimpleDateFormat("HH:mm",Locale.CHINA).format(new Date(d.endTs))).append(" 抄表");
        }else sub.append(" · 当天未抄表，按前后读数平均");
        if(d.recharge>0)sub.append(" · 充值约 +").append(q(d.recharge));
        TextView detail=Ui.text(this,sub.toString(),12,Ui.MUTED);
        row.addView(detail);
        View divider=new View(this);divider.setBackgroundColor(Ui.LINE);
        LinearLayout wrap=Ui.column(this);wrap.addView(row);wrap.addView(divider,new LinearLayout.LayoutParams(-1,1));
        return wrap;
    }

    private TextView chip(String s,int bg,int fg){
        TextView t=Ui.text(this,s,11,fg);t.setBackground(Ui.bg(this,bg,8));t.setPadding(Ui.dp(this,7),Ui.dp(this,2),Ui.dp(this,7),Ui.dp(this,2));
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-2,-2);p.leftMargin=Ui.dp(this,6);t.setLayoutParams(p);return t;
    }
    private View legend(int color,String label){
        LinearLayout l=Ui.row(this);
        View dot=new View(this);dot.setBackground(Ui.bg(this,color,3));
        l.addView(dot,new LinearLayout.LayoutParams(Ui.dp(this,10),Ui.dp(this,10)));
        TextView t=Ui.text(this,label,11,Ui.MUTED);t.setPadding(Ui.dp(this,4),0,Ui.dp(this,10),0);l.addView(t);
        return l;
    }
    private void style(Button b,boolean on){
        b.setBackground(Ui.bg(this,on?Ui.CARD:Ui.SOFT,13));b.setTextColor(on?Ui.color(meter):Ui.MUTED);
        b.setTypeface(null,on?android.graphics.Typeface.BOLD:android.graphics.Typeface.NORMAL);
    }
    private void empty(String text){
        LinearLayout c=Ui.card(this,Ui.CARD);
        TextView t=Ui.text(this,text,14,Ui.SUB);t.setLineSpacing(Ui.dp(this,3),1);c.addView(t);content.addView(c);
    }
    private View tile(String label,String value,String sub,int color){
        LinearLayout t=Ui.card(this,Ui.CARD);t.setPadding(Ui.dp(this,16),Ui.dp(this,14),Ui.dp(this,16),Ui.dp(this,14));
        t.addView(Ui.text(this,label,12,Ui.MUTED));Ui.space(t,4);
        TextView v=Ui.number(this,value,21,color);v.setMaxLines(1);v.setEllipsize(TextUtils.TruncateAt.END);t.addView(v);Ui.space(t,4);
        TextView s=Ui.text(this,sub,11,Ui.MUTED);s.setMaxLines(2);t.addView(s);
        return t;
    }
    private void tiles(LinearLayout grid,View a,View b){
        LinearLayout r=new LinearLayout(this);r.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams pa=new LinearLayout.LayoutParams(0,-1,1);pa.rightMargin=Ui.dp(this,5);
        LinearLayout.LayoutParams pb=new LinearLayout.LayoutParams(0,-1,1);pb.leftMargin=Ui.dp(this,5);
        r.addView(a,pa);r.addView(b,pb);
        LinearLayout.LayoutParams rp=new LinearLayout.LayoutParams(-1,-2);rp.bottomMargin=Ui.dp(this,10);grid.addView(r,rp);
    }
}
