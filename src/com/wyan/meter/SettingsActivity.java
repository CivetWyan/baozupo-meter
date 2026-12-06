package com.wyan.meter;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.text.InputType;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

/** Custom information (title, room number, meter names), unit prices and low-balance reminders. */
public class SettingsActivity extends Activity {
    private EditText title,room,powerName,waterName,powerPrice,waterPrice,powerBelow,waterBelow;
    private Switch alarm;

    @Override protected void onCreate(Bundle state){
        super.onCreate(state);
        LinearLayout root=Ui.page(this);
        LinearLayout top=Ui.row(this);
        TextView back=Ui.text(this,"‹",30,Ui.INK);back.setPadding(0,0,Ui.dp(this,14),Ui.dp(this,4));back.setOnClickListener(v->finish());
        top.addView(back);top.addView(Ui.bold(this,"设置",24,Ui.INK),new LinearLayout.LayoutParams(0,-2,1));
        root.addView(top);Ui.space(root,16);

        LinearLayout info=section(root,"基本信息","显示在首页、桌面卡片和提醒通知里");
        title=input(info,"标题",Profile.title(this),"如 包租婆管家助手",InputType.TYPE_CLASS_TEXT);
        room=input(info,"门牌号 / 房间",Profile.room(this),"如 A101",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS);
        powerName=input(info,"电表名称",Profile.meterName(this,Protocol.POWER),"如 电表",InputType.TYPE_CLASS_TEXT);
        waterName=input(info,"水表名称",Profile.meterName(this,Protocol.WATER),"如 水表",InputType.TYPE_CLASS_TEXT);

        LinearLayout prices=section(root,"单价","表里存的是剩余度数 / 方数，乘以单价得到金额。请按你那里的实际收费填写。");
        powerPrice=input(prices,"电价（元 / 度）",Profile.plain(Profile.price(this,Protocol.POWER)),"如 1.5",Ui.DECIMAL);
        waterPrice=input(prices,"水价（元 / m³）",Profile.plain(Profile.price(this,Protocol.WATER)),"如 11",Ui.DECIMAL);

        LinearLayout alarms=section(root,"余额不足提醒","每次抄表后，剩余金额低于下限就推送通知提醒充值；余额一直偏低时每 12 小时最多提醒一次。");
        alarm=new Switch(this);alarm.setText("开启提醒");alarm.setTextSize(15);alarm.setTextColor(Ui.INK);alarm.setChecked(Profile.alarmOn(this));
        alarm.setOnCheckedChangeListener((b,on)->{if(on)askNotify();});
        alarms.addView(alarm,new LinearLayout.LayoutParams(-1,Ui.dp(this,48)));
        powerBelow=input(alarms,"电费低于（元）时提醒",Profile.plain(Profile.alarmBelow(this,Protocol.POWER)),"如 20",Ui.DECIMAL);
        waterBelow=input(alarms,"水费低于（元）时提醒",Profile.plain(Profile.alarmBelow(this,Protocol.WATER)),"如 20",Ui.DECIMAL);
        Button test=Ui.button(this,"发送一条测试提醒",false,v->test());
        alarms.addView(test,new LinearLayout.LayoutParams(-1,Ui.dp(this,46)));

        Ui.fullButton(root,Ui.button(this,"保存",true,v->save()),54);
        Button clear=Ui.button(this,"清空历史记录",false,v->new AlertDialog.Builder(this).setTitle("清空历史记录？")
            .setMessage("会删除所有按天保存的抄表记录和统计，无法恢复。当前读数和设备配置不受影响。")
            .setPositiveButton("清空",(d,w)->{History.clear(this);Toast.makeText(this,"历史记录已清空",Toast.LENGTH_SHORT).show();})
            .setNegativeButton("取消",null).show());
        clear.setTextColor(Ui.DANGER);
        Ui.fullButton(root,clear,48);
    }

    private LinearLayout section(LinearLayout root,String heading,String note){
        root.addView(Ui.bold(this,heading,17,Ui.INK));
        TextView n=Ui.text(this,note,12,Ui.MUTED);n.setLineSpacing(Ui.dp(this,2),1);root.addView(n);Ui.space(root,8);
        LinearLayout card=Ui.card(this,Ui.CARD);card.setPadding(Ui.dp(this,18),Ui.dp(this,10),Ui.dp(this,18),Ui.dp(this,14));
        root.addView(card,new LinearLayout.LayoutParams(-1,-2));Ui.space(root,18);
        return card;
    }
    private EditText input(LinearLayout card,String label,String value,String hint,int type){
        Ui.space(card,6);card.addView(Ui.text(this,label,12,Ui.SUB));
        EditText e=Ui.field(this,hint,type);e.setText(value);card.addView(e,new LinearLayout.LayoutParams(-1,-2));
        return e;
    }
    private static Double parse(EditText e){
        try{double v=Double.parseDouble(e.getText().toString().trim());return Double.isNaN(v)||Double.isInfinite(v)?null:v;}
        catch(NumberFormatException ex){return null;}
    }
    private void save(){
        Double pp=parse(powerPrice),wp=parse(waterPrice),pb=parse(powerBelow),wb=parse(waterBelow);
        if(pp==null||pp<=0){powerPrice.setError("请填写大于 0 的电价");return;}
        if(wp==null||wp<=0){waterPrice.setError("请填写大于 0 的水价");return;}
        if(pb==null||pb<0){powerBelow.setError("请填写 0 或以上的金额");return;}
        if(wb==null||wb<0){waterBelow.setError("请填写 0 或以上的金额");return;}
        Profile.save(this,title.getText().toString().trim(),room.getText().toString().trim(),
            powerName.getText().toString().trim(),waterName.getText().toString().trim(),pp,wp,alarm.isChecked(),pb,wb);
        Alarm.recheck(this);
        MeterWidget.updateAll(this);
        Toast.makeText(this,"已保存",Toast.LENGTH_SHORT).show();
        finish();
    }
    private void askNotify(){
        if(checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},41);
    }
    private void test(){
        if(!Alarm.allowed(this)){
            askNotify();
            Toast.makeText(this,"请允许通知后再试；如已拒绝，请在系统设置中为本应用打开通知",Toast.LENGTH_LONG).show();return;
        }
        Protocol.Meter m=Protocol.POWER;
        long rem=Store.prefs(this).getLong(Store.key(m,"remaining"),0);
        Alarm.send(this,m,rem,true);
        Toast.makeText(this,"已发送测试提醒（按已保存的设置）",Toast.LENGTH_SHORT).show();
    }
}
