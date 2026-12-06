package com.wyan.meter;

import android.app.Activity;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** Shared look for the code-built screens. */
final class Ui {
    private Ui(){}
    static final int BG=Color.rgb(245,246,242),INK=Color.rgb(32,59,44),SUB=Color.rgb(67,88,73),MUTED=Color.rgb(102,117,106),
        ACCENT=Color.rgb(56,100,71),SOFT=Color.rgb(228,235,224),CARD=Color.WHITE,LINE=Color.rgb(226,230,222),
        POWER_BG=Color.rgb(232,240,224),POWER=Color.rgb(56,100,71),POWER_FAINT=Color.rgb(176,202,178),
        WATER_BG=Color.rgb(222,236,244),WATER=Color.rgb(45,95,124),WATER_INK=Color.rgb(29,64,84),WATER_MUTED=Color.rgb(84,108,122),WATER_FAINT=Color.rgb(166,198,218),
        WARN=Color.rgb(152,106,41),WARN_BG=Color.rgb(250,234,208),DANGER=Color.rgb(176,58,46);

    static int color(Protocol.Meter m){return m==Protocol.POWER?POWER:WATER;}
    static int faint(Protocol.Meter m){return m==Protocol.POWER?POWER_FAINT:WATER_FAINT;}
    static int dp(Context c,float n){return Math.round(n*c.getResources().getDisplayMetrics().density);}
    static GradientDrawable bg(Context c,int color,int radius){GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(c,radius));return d;}
    static TextView text(Context c,String s,float size,int color){TextView v=new TextView(c);v.setText(s);v.setTextSize(size);v.setTextColor(color);return v;}
    static TextView bold(Context c,String s,float size,int color){TextView v=text(c,s,size,color);v.setTypeface(null,Typeface.BOLD);return v;}
    static TextView number(Context c,String s,float size,int color){TextView v=text(c,s,size,color);v.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));v.setIncludeFontPadding(false);return v;}
    static void space(LinearLayout root,int h){View v=new View(root.getContext());root.addView(v,new LinearLayout.LayoutParams(1,dp(root.getContext(),h)));}
    static LinearLayout column(Context c){LinearLayout l=new LinearLayout(c);l.setOrientation(LinearLayout.VERTICAL);return l;}
    static LinearLayout row(Context c){LinearLayout l=new LinearLayout(c);l.setOrientation(LinearLayout.HORIZONTAL);l.setGravity(Gravity.CENTER_VERTICAL);return l;}
    static LinearLayout card(Context c,int color){
        LinearLayout l=column(c);l.setPadding(dp(c,20),dp(c,18),dp(c,20),dp(c,18));l.setBackground(bg(c,color,22));return l;
    }
    static Button button(Context c,String label,boolean primary,View.OnClickListener listener){
        Button b=new Button(c);b.setText(label);b.setTextSize(15);b.setAllCaps(false);b.setStateListAnimator(null);
        b.setTextColor(primary?Color.WHITE:INK);
        b.setBackground(bg(c,primary?ACCENT:SOFT,18));
        b.setPadding(dp(c,14),dp(c,8),dp(c,14),dp(c,8));b.setOnClickListener(listener);return b;
    }
    static void fullButton(LinearLayout root,Button b,int height){
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,dp(root.getContext(),height));p.bottomMargin=dp(root.getContext(),10);root.addView(b,p);
    }
    /** Buttons sharing one row equally. */
    static LinearLayout buttonRow(LinearLayout root,Button... buttons){
        Context c=root.getContext();LinearLayout r=row(c);
        for(int i=0;i<buttons.length;i++){
            LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0,dp(c,50),1);if(i>0)p.leftMargin=dp(c,10);r.addView(buttons[i],p);
        }
        LinearLayout.LayoutParams rp=new LinearLayout.LayoutParams(-1,-2);rp.bottomMargin=dp(c,10);root.addView(r,rp);return r;
    }
    static EditText field(Context c,String hint,int type){
        EditText e=new EditText(c);e.setHint(hint);e.setSingleLine(true);e.setTextSize(16);e.setInputType(type);e.setTextColor(INK);
        return e;
    }
    static final int DECIMAL=InputType.TYPE_CLASS_NUMBER|InputType.TYPE_NUMBER_FLAG_DECIMAL;
    /** Scrolling page with the app background that keeps content clear of the system bars. */
    static LinearLayout page(Activity a){
        a.getWindow().setStatusBarColor(BG);a.getWindow().setNavigationBarColor(BG);
        ScrollView scroll=new ScrollView(a);scroll.setFillViewport(true);scroll.setBackgroundColor(BG);
        LinearLayout root=column(a);root.setBackgroundColor(BG);scroll.addView(root);
        // The top inset pads the scroll view itself so scrolled content never slides under the status bar.
        scroll.setClipToPadding(true);
        scroll.setOnApplyWindowInsetsListener((v,insets)->{
            android.graphics.Insets b=insets.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.ime());
            v.setPadding(0,b.top,0,0);
            root.setPadding(dp(a,20),dp(a,14),dp(a,20),b.bottom+dp(a,20));return insets;
        });
        a.setContentView(scroll);return root;
    }
    static String week(java.time.LocalDate d){return "周"+"一二三四五六日".charAt(d.getDayOfWeek().getValue()-1);}
    static String md(java.time.LocalDate d){return d.getMonthValue()+"月"+d.getDayOfMonth()+"日";}
}
