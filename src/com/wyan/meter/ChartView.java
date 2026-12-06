package com.wyan.meter;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.MotionEvent;
import android.view.View;
import java.util.Locale;

/** Month chart: daily bars (estimated days drawn faint) with an average line, or a line of the remaining balance. */
final class ChartView extends View {
    interface OnPick{void pick(int index);}
    static final int BARS=0,LINE=1;
    private int mode=BARS;
    private double[] values=new double[0];
    private boolean[] estimated=new boolean[0];
    private int selected=-1,today=-1,color=Ui.POWER,faint=Ui.POWER_FAINT;
    private double average=Double.NaN;
    private OnPick onPick;
    private final Paint fill=new Paint(Paint.ANTI_ALIAS_FLAG),label=new Paint(Paint.ANTI_ALIAS_FLAG),
        grid=new Paint(Paint.ANTI_ALIAS_FLAG),dash=new Paint(Paint.ANTI_ALIAS_FLAG),stroke=new Paint(Paint.ANTI_ALIAS_FLAG);
    private float left,right,top,bottom,slot,downX,downY;
    private boolean dragging;

    ChartView(Context c){
        super(c);
        label.setTextSize(Ui.dp(c,10.5f));label.setColor(Ui.MUTED);
        grid.setColor(Ui.LINE);grid.setStrokeWidth(Ui.dp(c,1));
        dash.setStyle(Paint.Style.STROKE);dash.setStrokeWidth(Ui.dp(c,1.2f));dash.setPathEffect(new DashPathEffect(new float[]{Ui.dp(c,4),Ui.dp(c,3)},0));
        stroke.setStyle(Paint.Style.STROKE);stroke.setStrokeWidth(Ui.dp(c,2.2f));stroke.setStrokeJoin(Paint.Join.ROUND);stroke.setStrokeCap(Paint.Cap.ROUND);
    }
    void set(int mode,double[] values,boolean[] estimated,int today,double average,int color,int faint){
        this.mode=mode;this.values=values;this.estimated=estimated==null?new boolean[values.length]:estimated;
        this.today=today;this.average=average;this.color=color;this.faint=faint;
        if(selected>=values.length)selected=-1;
        invalidate();
    }
    void setOnPick(OnPick p){onPick=p;}
    void select(int i){selected=i;invalidate();}
    int selected(){return selected;}

    private static double nice(double v){
        if(v<=0)return 1;
        double mag=Math.pow(10,Math.floor(Math.log10(v)));
        for(double f:new double[]{1,1.2,1.5,2,2.5,3,4,5,6,8,10})if(f*mag>=v)return f*mag;
        return 10*mag;
    }
    private static String fmt(double v){
        if(v>=100||v==Math.rint(v))return String.format(Locale.US,"%.0f",v);
        return String.format(Locale.US,v>=10?"%.1f":"%.2f",v).replaceAll("0+$","").replaceAll("\\.$","");
    }

    @Override protected void onDraw(Canvas canvas){
        int n=values.length;if(n==0)return;
        Context c=getContext();
        double max=0,min=Double.MAX_VALUE;boolean any=false;
        for(double v:values)if(!Double.isNaN(v)){any=true;max=Math.max(max,v);min=Math.min(min,v);}
        if(mode==BARS&&!Double.isNaN(average))max=Math.max(max,average);
        double lo=0,hi=nice(max*1.08);
        if(mode==LINE&&any){
            double span=Math.max(max-min,max*0.1);if(span<=0)span=1;
            double step=nice(span*0.75);
            lo=Math.floor((min-span*0.1)/step)*step;if(min>=0)lo=Math.max(0,lo);
            hi=lo+2*step;
            while(hi<max+span*0.05)hi+=2*step;
        }
        left=Ui.dp(c,36);right=getWidth()-Ui.dp(c,8);top=Ui.dp(c,20);bottom=getHeight()-Ui.dp(c,22);
        slot=(right-left)/n;
        float range=bottom-top;
        // grid with three labels
        label.setTextAlign(Paint.Align.RIGHT);
        for(int g=0;g<=2;g++){
            double v=lo+(hi-lo)*g/2;float y=(float)(bottom-range*(v-lo)/(hi-lo));
            canvas.drawLine(left,y,right,y,grid);
            canvas.drawText(fmt(v),left-Ui.dp(c,6),y+Ui.dp(c,3.5f),label);
        }
        // day labels: 1, 5, 10, ... and the last day
        label.setTextAlign(Paint.Align.CENTER);
        for(int i=0;i<n;i++){
            int day=i+1;
            if(day==1||day%5==0&&n-day>=2||day==n){
                label.setColor(i==today?color:Ui.MUTED);label.setFakeBoldText(i==today);
                canvas.drawText(Integer.toString(day),left+slot*(i+0.5f),getHeight()-Ui.dp(c,6),label);
            }
        }
        label.setColor(Ui.MUTED);label.setFakeBoldText(false);
        if(!any){
            label.setTextAlign(Paint.Align.CENTER);
            canvas.drawText("本月暂无记录",(left+right)/2,(top+bottom)/2,label);
            return;
        }
        if(mode==BARS){
            float bw=Math.max(Ui.dp(c,2),Math.min(slot*0.64f,Ui.dp(c,18)));
            for(int i=0;i<n;i++){
                double v=values[i];if(Double.isNaN(v))continue;
                float x=left+slot*(i+0.5f);
                float h=(float)Math.max(Ui.dp(c,1.5f),range*v/(hi-lo));
                fill.setColor(estimated[i]?faint:color);
                if(selected>=0&&i!=selected)fill.setAlpha(estimated[i]?150:170);else fill.setAlpha(255);
                float radius=Math.min(bw/2,Ui.dp(c,4));
                canvas.save();canvas.clipRect(x-bw/2,top-radius,x+bw/2,bottom);
                canvas.drawRoundRect(new RectF(x-bw/2,bottom-h,x+bw/2,bottom+radius),radius,radius,fill);
                canvas.restore();
            }
            if(!Double.isNaN(average)&&average>0){
                float y=(float)(bottom-range*average/(hi-lo));
                dash.setColor(Ui.WARN);
                Path p=new Path();p.moveTo(left,y);p.lineTo(right,y);canvas.drawPath(p,dash);
                // Keep the average label clear of the selected day's value label.
                boolean selectedRight=selected>=0&&left+slot*(selected+0.5f)>right-Ui.dp(c,80);
                label.setTextAlign(selectedRight?Paint.Align.LEFT:Paint.Align.RIGHT);label.setColor(Ui.WARN);
                canvas.drawText("日均 "+fmt(average),selectedRight?left+Ui.dp(c,2):right,y-Ui.dp(c,4),label);label.setColor(Ui.MUTED);
            }
        }else{
            Path line=new Path(),area=new Path();boolean started=false;float firstX=0,lastX=0;
            for(int i=0;i<n;i++){
                double v=values[i];if(Double.isNaN(v))continue;
                float x=left+slot*(i+0.5f),y=(float)(bottom-range*(v-lo)/(hi-lo));
                if(!started){line.moveTo(x,y);area.moveTo(x,bottom);area.lineTo(x,y);firstX=x;started=true;}
                else{line.lineTo(x,y);area.lineTo(x,y);}
                lastX=x;
            }
            area.lineTo(lastX,bottom);area.lineTo(firstX,bottom);area.close();
            fill.setAlpha(255);
            fill.setShader(new LinearGradient(0,top,0,bottom,(color&0x00FFFFFF)|0x40000000,(color&0x00FFFFFF),Shader.TileMode.CLAMP));
            canvas.drawPath(area,fill);fill.setShader(null);
            stroke.setColor(color);canvas.drawPath(line,stroke);
            fill.setColor(color);
            for(int i=0;i<n;i++){
                double v=values[i];if(Double.isNaN(v))continue;
                float x=left+slot*(i+0.5f),y=(float)(bottom-range*(v-lo)/(hi-lo));
                canvas.drawCircle(x,y,Ui.dp(c,i==selected?4.5f:2.4f),fill);
            }
        }
        if(selected>=0&&selected<n&&!Double.isNaN(values[selected])){
            double v=values[selected];
            float x=left+slot*(selected+0.5f);
            float y=mode==BARS?(float)(bottom-Math.max(Ui.dp(c,1.5f),range*v/(hi-lo))):(float)(bottom-range*(v-lo)/(hi-lo));
            label.setTextAlign(Paint.Align.CENTER);label.setColor(Ui.INK);label.setFakeBoldText(true);
            float tx=Math.max(left+Ui.dp(c,14),Math.min(right-Ui.dp(c,14),x));
            canvas.drawText(fmt(v),tx,Math.max(top-Ui.dp(c,6),y-Ui.dp(c,7)),label);
            label.setFakeBoldText(false);label.setColor(Ui.MUTED);
        }
    }

    /** Tap or drag sideways to pick a day; a vertical drag is left to the page so it still scrolls. */
    @Override public boolean onTouchEvent(MotionEvent e){
        if(values.length==0||slot<=0)return false;
        switch(e.getActionMasked()){
            case MotionEvent.ACTION_DOWN:downX=e.getX();downY=e.getY();dragging=false;return true;
            case MotionEvent.ACTION_MOVE:{
                float dx=Math.abs(e.getX()-downX),dy=Math.abs(e.getY()-downY),slop=Ui.dp(getContext(),8);
                if(!dragging&&dx>slop&&dx>dy){dragging=true;getParent().requestDisallowInterceptTouchEvent(true);}
                if(dragging)pickAt(e.getX());
                return true;
            }
            case MotionEvent.ACTION_UP:
                if(!dragging)pickAt(e.getX());
                getParent().requestDisallowInterceptTouchEvent(false);performClick();return true;
            case MotionEvent.ACTION_CANCEL:getParent().requestDisallowInterceptTouchEvent(false);return true;
        }
        return super.onTouchEvent(e);
    }
    private void pickAt(float x){
        int i=Math.max(0,Math.min(values.length-1,(int)((x-left)/slot)));
        if(!Double.isNaN(values[i])&&i!=selected){selected=i;invalidate();if(onPick!=null)onPick.pick(i);}
    }
    @Override public boolean performClick(){return super.performClick();}
}
