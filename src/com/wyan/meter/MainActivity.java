package com.wyan.meter;

import android.Manifest;
import android.app.*;
import android.appwidget.AppWidgetManager;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothManager;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.time.YearMonth;
import java.util.Locale;

public class MainActivity extends Activity {
    private static final int REQ_BT=10,REQ_FIND=11,REQ_SCAN_BT=13,SCAN=21;
    private static final int N=Protocol.METERS.length;
    private final Handler h=new Handler(Looper.getMainLooper());
    private TextView eyebrow,title,mode;
    private final TextView[] label=new TextView[N],big=new TextView[N],money=new TextView[N],usage=new TextView[N],state=new TextView[N],badge=new TextView[N];
    private final long[] usageFor=new long[N];
    private String pendingAction=MeterService.START,pendingScanSn;
    private final DeviceFinder finder=new DeviceFinder();
    private AlertDialog scanDialog;
    private final EditText[] inputs=new EditText[N];
    private final TextView[] configLines=new TextView[N],configTitles=new TextView[N];
    private final Button[] findButtons=new Button[N];
    private int pendingFind=-1;
    private final String[] messages=new String[N];
    private final boolean[] warnings=new boolean[N];
    private final long[] messageAt=new long[N];
    private void message(int i,String text,boolean warn){messages[i]=text;warnings[i]=warn;messageAt[i]=System.currentTimeMillis();renderConfig();}
    private final Runnable repaint=new Runnable(){@Override public void run(){render();h.postDelayed(this,1000);}};
    private int dp(int n){return Ui.dp(this,n);}

    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        LinearLayout root=Ui.page(this);
        eyebrow=Ui.text(this,"",13,Ui.MUTED);root.addView(eyebrow);Ui.space(root,4);
        LinearLayout head=Ui.row(this);
        title=Ui.bold(this,"",27,Ui.INK);head.addView(title,new LinearLayout.LayoutParams(0,-2,1));
        TextView gear=Ui.text(this,"设置",14,Ui.ACCENT);gear.setPadding(dp(12),dp(8),0,dp(8));
        gear.setOnClickListener(v->startActivity(new Intent(this,SettingsActivity.class)));head.addView(gear);
        root.addView(head);Ui.space(root,18);
        for(int i=0;i<N;i++){addMeterCard(root,i);Ui.space(root,12);}
        Ui.space(root,4);
        Ui.fullButton(root,Ui.button(this,"扫码添加电表 / 水表",true,v->startScan()),54);
        Ui.buttonRow(root,Ui.button(this,"立即读取",false,v->begin(MeterService.REFRESH)),
            Ui.button(this,"用量统计",false,v->openHistory(Protocol.POWER)));
        Ui.buttonRow(root,Ui.button(this,"个人设置",false,v->startActivity(new Intent(this,SettingsActivity.class))),
            Ui.button(this,"添加到桌面",false,v->pin()));
        mode=Ui.text(this,"",13,Ui.SUB);root.addView(mode);Ui.space(root,10);
        Button start=Ui.button(this,"开启自动更新",false,v->begin(MeterService.START));
        Button stop=Ui.button(this,"暂停",false,v->{
            Store.prefs(this).edit().putBoolean("enabled",false).apply();stopService(new Intent(this,MeterService.class));
            Store.status(this,"自动更新已暂停");render();
        });
        LinearLayout row=Ui.row(this);
        LinearLayout.LayoutParams left=new LinearLayout.LayoutParams(0,dp(50),2);left.rightMargin=dp(10);row.addView(start,left);row.addView(stop,new LinearLayout.LayoutParams(0,dp(50),1));
        root.addView(row);Ui.space(root,16);
        root.addView(Ui.text(this,"刷新间隔",13,Ui.MUTED));Ui.space(root,4);
        RadioGroup group=new RadioGroup(this);group.setOrientation(RadioGroup.HORIZONTAL);
        String[] labels={"15 秒","1 分钟","5 分钟"};long[] intervals={15000,60000,300000};
        long interval=Store.prefs(this).getLong("interval",60000);
        for(int i=0;i<labels.length;i++){
            RadioButton b=new RadioButton(this);b.setText(labels[i]);b.setTextSize(13);b.setId(100+i);
            group.addView(b,new RadioGroup.LayoutParams(0,-2,1));if(interval==intervals[i])group.check(100+i);
        }
        group.setOnCheckedChangeListener((g,id)->{
            int n=id-100;if(n<0||n>2)return;
            Store.prefs(this).edit().putLong("interval",intervals[n]).apply();
            if(Store.prefs(this).getBoolean("enabled",false))begin(MeterService.START);render();
        });root.addView(group);Ui.space(root,22);
        root.addView(Ui.bold(this,"设备",17,Ui.INK));Ui.space(root,4);
        TextView how=Ui.text(this,"推荐直接扫表上的二维码：扫完会通过蓝牙自动判断是电表还是水表并保存；每种表各保存一块，再扫同类表会覆盖旧的。也可以在下面手动输入设备号（如 YM00243K5678）后点「查找」，或直接填 MAC 地址。",12,Ui.MUTED);
        how.setLineSpacing(dp(2),1);root.addView(how);Ui.space(root,10);
        for(int i=0;i<N;i++)addConfig(root,i);
        Ui.space(root,8);
        TextView note=Ui.text(this,"靠近电表和水表时通过蓝牙依次读取，离开范围会保留上次读数。每次读到表数会自动记入当天的历史记录，并按设置检查余额。锁屏时降低读取频率以节省电量；用微信小程序抄表或充值前，可先暂停自动更新。",12,Ui.MUTED);
        note.setLineSpacing(dp(3),1);root.addView(note);
        handleIntent(getIntent());
    }

    private void addMeterCard(LinearLayout root,int i){
        Protocol.Meter m=Protocol.METERS[i];boolean power=m==Protocol.POWER;
        int ink=power?Ui.INK:Ui.WATER_INK,muted=power?Ui.MUTED:Ui.WATER_MUTED;
        LinearLayout card=Ui.card(this,power?Ui.POWER_BG:Ui.WATER_BG);card.setPadding(dp(22),dp(18),dp(22),dp(18));
        card.setOnClickListener(v->openHistory(m));
        LinearLayout top=Ui.row(this);
        label[i]=Ui.text(this,"",13,muted);top.addView(label[i],new LinearLayout.LayoutParams(0,-2,1));
        badge[i]=Ui.bold(this,"余额不足 · 请充值",11,Ui.WARN);badge[i].setBackground(Ui.bg(this,Ui.WARN_BG,10));
        badge[i].setPadding(dp(8),dp(3),dp(8),dp(3));badge[i].setVisibility(View.GONE);top.addView(badge[i]);
        card.addView(top);Ui.space(card,2);
        big[i]=Ui.number(this,"—",50,ink);card.addView(big[i]);Ui.space(card,4);
        money[i]=Ui.text(this,"",15,power?Ui.SUB:Ui.WATER_MUTED);card.addView(money[i]);
        usage[i]=Ui.text(this,"",13,muted);card.addView(usage[i]);Ui.space(card,8);
        LinearLayout bottom=Ui.row(this);
        state[i]=Ui.text(this,"",12,muted);state[i].setMaxLines(2);bottom.addView(state[i],new LinearLayout.LayoutParams(0,-2,1));
        bottom.addView(Ui.text(this,"统计 ›",12,power?Ui.ACCENT:Ui.WATER));
        card.addView(bottom);
        root.addView(card,new LinearLayout.LayoutParams(-1,-2));
    }
    private void openHistory(Protocol.Meter m){startActivity(new Intent(this,HistoryActivity.class).putExtra("meter",m.id));}

    private void addConfig(LinearLayout root,int i){
        Protocol.Meter m=Protocol.METERS[i];
        configTitles[i]=Ui.text(this,"",13,Ui.SUB);root.addView(configTitles[i]);Ui.space(root,4);
        LinearLayout row=Ui.row(this);
        EditText input=Ui.field(this,m==Protocol.POWER?"设备号，如 YM00243P1234":"设备号，如 YM00243K5678",
            android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS|android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        input.setTextSize(15);
        String sn=Store.sn(this,m);input.setText(sn.isEmpty()?Store.mac(this,m):sn);
        inputs[i]=input;row.addView(input,new LinearLayout.LayoutParams(0,-2,1));
        Button find=Ui.button(this,"查找",false,v->findDevice(i));find.setTextSize(14);findButtons[i]=find;
        LinearLayout.LayoutParams fp=new LinearLayout.LayoutParams(dp(70),dp(44));fp.leftMargin=dp(8);row.addView(find,fp);
        Button clear=Ui.button(this,"清除",false,v->{finder.stop();pendingFind=-1;Store.configure(this,m,"","");inputs[i].setText("");message(i,null,false);render();});clear.setTextSize(14);
        LinearLayout.LayoutParams cp=new LinearLayout.LayoutParams(dp(64),dp(44));cp.leftMargin=dp(6);row.addView(clear,cp);
        root.addView(row);
        configLines[i]=Ui.text(this,"",12,Ui.MUTED);root.addView(configLines[i]);Ui.space(root,12);
    }
    private void renderConfig(){
        for(int i=0;i<N;i++){
            if(configLines[i]==null)continue;
            Protocol.Meter m=Protocol.METERS[i];String mac=Store.mac(this,m),sn=Store.sn(this,m);
            configTitles[i].setText(Profile.meterName(this,m)+(Profile.meterName(this,m).equals(Protocol.kind(m))?"":"（"+Protocol.kind(m)+"）"));
            if(messages[i]!=null&&!finder.running()&&Store.updated(this,m)>messageAt[i]){messages[i]=null;warnings[i]=false;}
            configLines[i].setText(messages[i]!=null?messages[i]:mac.isEmpty()?"未配置":"已保存 · 蓝牙地址 "+mac+(sn.isEmpty()?"":" · "+sn));
            configLines[i].setTextColor(warnings[i]?Ui.WARN:Ui.MUTED);
            findButtons[i].setEnabled(!finder.running());
        }
    }

    // ---- Scanning a sticker ----
    private void startScan(){startActivityForResult(new Intent(this,ScanActivity.class),SCAN);}
    @Override protected void onActivityResult(int code,int result,Intent data){
        super.onActivityResult(code,result,data);
        if(code==SCAN&&result==RESULT_OK&&data!=null&&data.getStringExtra("sn")!=null)h.post(()->scanned(data.getStringExtra("sn")));
    }
    private boolean canScan(){
        return checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN)==PackageManager.PERMISSION_GRANTED
            &&checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)==PackageManager.PERMISSION_GRANTED;
    }
    /** Work out whether the scanned device number is the electricity or the water meter, then save it. */
    private void scanned(String sn){
        if(!canScan()){
            pendingScanSn=sn;
            requestPermissions(new String[]{Manifest.permission.BLUETOOTH_SCAN,Manifest.permission.BLUETOOTH_CONNECT,Manifest.permission.POST_NOTIFICATIONS},REQ_SCAN_BT);
            return;
        }
        BluetoothManager bm=getSystemService(BluetoothManager.class);
        if(bm==null||bm.getAdapter()==null||!bm.getAdapter().isEnabled()){
            askType(sn,null,"手机蓝牙没有打开，无法自动判断类型。");return;
        }
        finder.stop();if(scanDialog!=null)scanDialog.dismiss();
        AlertDialog d=new AlertDialog.Builder(this).setTitle("已扫描 "+sn)
            .setMessage("正在通过蓝牙判断这是电表还是水表…\n请靠近这块表，最多约 30 秒。\n\n如果你知道类型，也可以直接选：")
            .setPositiveButton("是电表",(x,w)->{finder.stop();assign(Protocol.POWER,Protocol.guessMac(Protocol.POWER,sn),sn,null);})
            .setNeutralButton("是水表",(x,w)->{finder.stop();assign(Protocol.WATER,Protocol.guessMac(Protocol.WATER,sn),sn,null);})
            .setNegativeButton("取消",(x,w)->finder.stop())
            .setCancelable(false).create();
        scanDialog=d;d.show();
        finder.find(this,sn,(found,matches,seen,error)->{
            if(scanDialog!=d||!d.isShowing())return;
            d.dismiss();scanDialog=null;
            Protocol.Meter type=Protocol.typeFromMac(found);
            if(found!=null&&type!=null)assign(type,found,sn,"已自动识别为"+Protocol.kind(type));
            else if(error!=null)askType(sn,null,error+"。");
            else if(found==null)askType(sn,null,"30 秒内没有收到这块表的蓝牙信号"+(seen>0?"（附近有 "+seen+" 块其他云木表）":"")+"，无法自动判断类型。");
            else askType(sn,found,"找到了这块表（"+found+"），但无法从地址判断类型。");
        });
    }
    private void askType(String sn,String mac,String why){
        if(isFinishing())return;
        new AlertDialog.Builder(this).setTitle(sn+" 是什么表？")
            .setMessage(why+"\n请选择它的类型，保存后会马上尝试读取；读取成功就说明配置正确。")
            .setPositiveButton("电表",(x,w)->assign(Protocol.POWER,mac!=null?mac:Protocol.guessMac(Protocol.POWER,sn),sn,null))
            .setNeutralButton("水表",(x,w)->assign(Protocol.WATER,mac!=null?mac:Protocol.guessMac(Protocol.WATER,sn),sn,null))
            .setNegativeButton("取消",null).show();
    }
    /** Save into the slot for this type, replacing whatever meter was there before. */
    private void assign(Protocol.Meter m,String mac,String sn,String how){
        if(mac==null){Toast.makeText(this,"设备号 "+sn+" 无法换算出蓝牙地址",Toast.LENGTH_LONG).show();return;}
        int i=m==Protocol.POWER?0:1;Protocol.Meter other=Protocol.METERS[1-i];
        if(mac.equals(Store.mac(this,other))||sn.equals(Store.sn(this,other))){
            Store.configure(this,other,"","");inputs[1-i].setText("");message(1-i,"这块表已改为"+Protocol.kind(m),true);
        }
        String old=Store.sn(this,m);boolean replaced=!old.isEmpty()&&!old.equals(sn);
        Store.configure(this,m,mac,sn);inputs[i].setText(sn);
        message(i,(how!=null?how+" · ":"")+"已保存 "+sn+" · 蓝牙地址 "+mac+(replaced?"（已替换旧设备 "+old+"）":""),false);
        Toast.makeText(this,Profile.meterName(this,m)+"已"+(replaced?"更换为 ":"添加 ")+sn+"，正在读取",Toast.LENGTH_LONG).show();
        begin(MeterService.REFRESH);render();
    }

    // ---- Manual entry ----
    private void findDevice(int i){
        Protocol.Meter m=Protocol.METERS[i];
        String raw=inputs[i].getText().toString().trim().toUpperCase(Locale.US);
        String fromQr=Protocol.snFromQr(raw);if(fromQr!=null)raw=fromQr;
        String mac=Protocol.normaliseMac(raw);
        if(mac!=null&&Protocol.snSuffix(raw)==null){saveDevice(i,mac,"");return;}
        if(Protocol.snSuffix(raw)==null){message(i,"设备号格式不对：应以 YM 开头、末 4 位为 0–9/A–F，或直接填 12 位 MAC",true);return;}
        if(!canScan()){pendingFind=i;requestPermissions(new String[]{Manifest.permission.BLUETOOTH_SCAN,Manifest.permission.BLUETOOTH_CONNECT},REQ_FIND);return;}
        BluetoothManager bm=getSystemService(BluetoothManager.class);
        if(bm==null||bm.getAdapter()==null||!bm.getAdapter().isEnabled()){startActivity(new Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE));return;}
        pendingFind=i;
        final String sn=raw;
        finder.find(this,sn,(found,matches,seen,error)->{
            pendingFind=-1;
            if(error!=null)message(i,error,true);
            else if(found==null){
                String guess=Protocol.guessMac(m,sn);
                if(guess!=null&&saveDevice(i,guess,sn))
                    message(i,"30 秒内没听到这块表的广播（"+(seen==0?"附近未发现云木表":"附近有 "+seen+" 个其他云木表")+"），已按设备号推测地址 "+guess+" 并保存，正在尝试读取；读取成功即说明配置正确",true);
                else if(guess==null)message(i,"附近没有找到与 "+sn+" 匹配的表，请核对设备号",true);
            }
            else if(saveDevice(i,found,sn)&&matches>1)message(i,messages[i]+"\n附近有 "+matches+" 个尾号相同的表，已选信号最强的一个；如不对，请直接填 MAC",true);
        });
        message(i,"正在查找 "+sn+"（最多 30 秒）…请靠近表，并确保微信没有连着它",false);
    }
    private boolean saveDevice(int i,String mac,String sn){
        Protocol.Meter m=Protocol.METERS[i];
        Protocol.Meter other=Protocol.METERS[1-i];
        if(mac.equals(Store.mac(this,other))){message(i,"这个地址已经配置给"+Profile.meterName(this,other)+"了",true);return false;}
        Store.configure(this,m,mac,sn);
        message(i,(sn.isEmpty()?"已保存":"已找到并保存")+" · 蓝牙地址 "+mac+(sn.isEmpty()?"":" · "+sn),false);
        begin(MeterService.REFRESH);return true;
    }
    @Override protected void onDestroy(){finder.stop();if(scanDialog!=null)scanDialog.dismiss();super.onDestroy();}
    private void handleIntent(Intent intent){
        if(intent.getBooleanExtra("start",false))begin(MeterService.START);
        if(intent.getBooleanExtra("pin",false))h.postDelayed(()->pin(),500);
    }
    @Override protected void onNewIntent(Intent i){super.onNewIntent(i);setIntent(i);handleIntent(i);}
    private void pin(){
        AppWidgetManager m=AppWidgetManager.getInstance(this);
        if(m.isRequestPinAppWidgetSupported())m.requestPinAppWidget(new ComponentName(this,MeterWidget.class),null,null);
        else Toast.makeText(this,"请长按桌面，在小组件中选择「"+getString(R.string.app_name)+"」",Toast.LENGTH_LONG).show();
    }
    private void begin(String action){
        pendingAction=action;
        if(checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)!=PackageManager.PERMISSION_GRANTED){
            requestPermissions(new String[]{Manifest.permission.BLUETOOTH_CONNECT,Manifest.permission.POST_NOTIFICATIONS},REQ_BT);
            return;
        }
        BluetoothManager bm=getSystemService(BluetoothManager.class);
        if(bm==null||bm.getAdapter()==null){Toast.makeText(this,"手机蓝牙不可用",Toast.LENGTH_LONG).show();return;}
        if(!bm.getAdapter().isEnabled()){startActivity(new Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE));return;}
        startForegroundService(new Intent(this,MeterService.class).setAction(action));render();
    }
    @Override public void onRequestPermissionsResult(int code,String[] p,int[] result){
        super.onRequestPermissionsResult(code,p,result);
        if(code==REQ_FIND){
            int i=pendingFind;pendingFind=-1;
            if(i>=0&&canScan())findDevice(i);
            else Toast.makeText(this,"需要允许附近设备权限才能查找表",Toast.LENGTH_LONG).show();
            return;
        }
        if(code==REQ_SCAN_BT){
            String sn=pendingScanSn;pendingScanSn=null;
            if(sn==null)return;
            if(canScan())scanned(sn);else askType(sn,null,"没有附近设备权限，无法自动判断类型。");
            return;
        }
        if(code==REQ_BT&&checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)==PackageManager.PERMISSION_GRANTED)begin(pendingAction);
        else if(code==REQ_BT)Toast.makeText(this,"需要允许附近设备权限才能读取电表和水表",Toast.LENGTH_LONG).show();
    }

    private void render(){
        if(title==null)return;
        String room=Profile.room(this);
        eyebrow.setText(room.isEmpty()?"水电一目了然 · 在「设置」里填写门牌号":room+" · 水电一目了然");
        title.setText(Profile.title(this));
        for(int i=0;i<N;i++)show(i);
        renderConfig();
        android.content.SharedPreferences p=Store.prefs(this);
        long seconds=p.getLong("interval",60000)/1000;
        mode.setText(p.getBoolean("enabled",false)?"自动更新已开启 · 亮屏时每 "+seconds+" 秒读取":"自动更新已暂停");
    }
    private void show(int i){
        Protocol.Meter m=Protocol.METERS[i];
        android.content.SharedPreferences p=Store.prefs(this);
        long updated=Store.updated(this,m);boolean has=updated>0;boolean configured=Store.configured(this,m);
        long rem=p.getLong(Store.key(m,"remaining"),0);
        label[i].setText(Profile.meterName(this,m)+" · 剩余"+(m==Protocol.POWER?"电量":"水量")+"（"+m.unit+"）");
        big[i].setText(has?Protocol.kwh(rem):"—");
        boolean low=Profile.lowNow(this,m);
        big[i].setTextColor(low?Ui.WARN:m==Protocol.POWER?Ui.INK:Ui.WATER_INK);
        badge[i].setVisibility(low?View.VISIBLE:View.GONE);
        String price="¥"+Profile.plain(Profile.price(this,m))+"/"+m.unit;
        if(!configured){money[i].setText("未添加");usage[i].setText("点下方「扫码添加」扫表上的二维码");}
        else if(!has){money[i].setText("单价 "+price);usage[i].setText("等待第一次读取");}
        else{
            money[i].setText("约 ¥"+Profile.yuan(Profile.money(this,m,rem))+" · 单价 "+price);
            // Usage figures only change when a reading lands; avoid querying the database every second.
            if(usageFor[i]!=updated){usageFor[i]=updated;usage[i].setText(usageLine(m));}
        }
        state[i].setText(Store.status(this,m));
    }
    private String usageLine(Protocol.Meter m){
        Usage.Daily today=History.todayUsage(this,m);
        Usage.Summary month=Usage.summarise(History.month(this,m,YearMonth.now()));
        return "今日 "+(today==null?"—":Protocol.kwh(today.usage))+" · 本月 "+(month.days==0?"—":Protocol.kwh(month.total))+" "+m.unit;
    }
    @Override protected void onResume(){super.onResume();java.util.Arrays.fill(usageFor,-1);h.removeCallbacks(repaint);h.post(repaint);}
    @Override protected void onPause(){h.removeCallbacks(repaint);super.onPause();}
}
