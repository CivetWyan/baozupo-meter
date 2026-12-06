package com.wyan.meter;

import android.Manifest;
import android.app.*;
import android.bluetooth.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.os.*;
import android.util.Log;
import java.io.ByteArrayOutputStream;
import java.util.UUID;

public class MeterService extends Service {
    public static final String START="com.wyan.meter.START", REFRESH="com.wyan.meter.REFRESH", STOP="com.wyan.meter.STOP";
    private final Handler h=new Handler(Looper.getMainLooper());
    private BluetoothGatt gatt;
    private BluetoothGattCharacteristic tx;
    private PowerManager.WakeLock wake;
    private boolean busy=false,finishing=false;
    private int sequence,attempt,index;
    private Protocol.Meter meter=Protocol.POWER;
    private boolean anySuccess,cycling,linked;
    private int connectTries;
    private final ByteArrayOutputStream fragments=new ByteArrayOutputStream();
    private final Runnable periodic=()->poll();
    private final Runnable transactionTimeout=()->{
        if(!busy)return;
        sequence=(sequence+1)&255;
        Store.prefs(this).edit().putInt(Store.key(meter,"next_sequence"),sequence).apply();
        if(++attempt<32)send();else finish("连接正常，读数未返回",false);
    };
    private final Runnable connectionTimeout=()->{if(busy)finish("暂时无法连接，稍后重试",false);};
    private final BroadcastReceiver screen=new BroadcastReceiver(){
        @Override public void onReceive(Context c,Intent i){
            if(Intent.ACTION_SCREEN_ON.equals(i.getAction())&&Store.prefs(c).getBoolean("enabled",false)){
                h.removeCallbacks(periodic);
                if(System.currentTimeMillis()-Store.lastUpdate(c)>15000)poll();
                else schedule(true);
            }
        }
    };
    @Override public void onCreate(){
        super.onCreate();
        NotificationChannel channel=new NotificationChannel("meter","自动读表",NotificationManager.IMPORTANCE_LOW);
        channel.setShowBadge(false);
        getSystemService(NotificationManager.class).createNotificationChannel(channel);
        IntentFilter filter=new IntentFilter(Intent.ACTION_SCREEN_ON);
        registerReceiver(screen,filter,Context.RECEIVER_NOT_EXPORTED);
    }
    private Notification notification(String text){
        PendingIntent open=PendingIntent.getActivity(this,0,new Intent(this,MainActivity.class),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
        PendingIntent stop=PendingIntent.getService(this,3,new Intent(this,MeterService.class).setAction(STOP),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
        return new Notification.Builder(this,"meter").setSmallIcon(R.drawable.ic_meter)
            .setContentTitle(Profile.title(this)).setContentText(text).setContentIntent(open)
            .setOngoing(true).setOnlyAlertOnce(true).setCategory(Notification.CATEGORY_SERVICE)
            .addAction(new Notification.Action.Builder(null,"暂停更新",stop).build()).build();
    }
    @Override public int onStartCommand(Intent intent,int flags,int id){
        String action=intent==null?START:intent.getAction();
        if(STOP.equals(action)){
            Store.prefs(this).edit().putBoolean("enabled",false).apply();
            h.removeCallbacksAndMessages(null);cycling=false;cleanup();Store.status(this,"自动更新已暂停");
            stopForeground(STOP_FOREGROUND_REMOVE);stopSelf();return START_NOT_STICKY;
        }
        if(START.equals(action))Store.prefs(this).edit().putBoolean("enabled",true).apply();
        if(checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)!=PackageManager.PERMISSION_GRANTED){
            Store.status(this,"请打开应用允许蓝牙连接");stopSelf();return START_NOT_STICKY;
        }
        startForeground(220,notification("正在读取电表和水表"),ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE);
        h.removeCallbacks(periodic);poll();
        return Store.prefs(this).getBoolean("enabled",false)?START_STICKY:START_NOT_STICKY;
    }
    private void poll(){
        if(busy||cycling)return;
        int first=nextConfigured(0);
        if(first<0){
            Store.status(this,"请先在应用中配置设备");
            boolean enabled=Store.prefs(this).getBoolean("enabled",false);
            if(enabled)schedule(false);else{stopForeground(STOP_FOREGROUND_REMOVE);stopSelf();}
            return;
        }
        anySuccess=false;cycling=true;
        readMeter(first);
    }
    private int nextConfigured(int from){
        for(int i=from;i<Protocol.METERS.length;i++)if(Store.configured(this,Protocol.METERS[i]))return i;
        return -1;
    }
    private void readMeter(int which){
        index=which;meter=Protocol.METERS[which];
        if(checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)!=PackageManager.PERMISSION_GRANTED){
            Store.status(this,"蓝牙权限已关闭");stopSelf();return;
        }
        BluetoothManager manager=getSystemService(BluetoothManager.class);
        BluetoothAdapter adapter=manager==null?null:manager.getAdapter();
        if(adapter==null||!adapter.isEnabled()){
            for(Protocol.Meter m:Protocol.METERS)if(Store.configured(this,m))Store.status(this,m,"蓝牙已关闭，显示上次读数");
            index=Protocol.METERS.length-1;finish("蓝牙已关闭，显示上次读数",false);return;
        }
        busy=true;finishing=false;attempt=0;fragments.reset();
        sequence=Store.prefs(this).getInt(Store.key(meter,"next_sequence"),meter.defaultSequence);
        Store.status(this,meter,"正在更新");
        wake=getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"Meter:read");
        wake.acquire(60000);
        h.postDelayed(connectionTimeout,55000);
        connectTries=0;connect(adapter);
    }
    private void connect(BluetoothAdapter adapter){
        linked=false;
        try{
            gatt=adapter.getRemoteDevice(Store.mac(this,meter)).connectGatt(this,false,callbacks,BluetoothDevice.TRANSPORT_LE);
            if(gatt==null)finish("蓝牙连接未建立",false);
        }catch(RuntimeException e){Log.w("Meter","connect",e);finish("连接失败，稍后重试",false);}
    }
    /** A meter that was just scanned or used by another phone often rejects the first link; retry a couple of times. */
    private boolean retryConnect(){
        if(linked||connectTries>=2||!busy)return false;
        connectTries++;
        BluetoothGatt old=gatt;gatt=null;tx=null;
        if(old!=null){try{old.disconnect();old.close();}catch(RuntimeException ignored){}}
        BluetoothManager manager=getSystemService(BluetoothManager.class);
        BluetoothAdapter adapter=manager==null?null:manager.getAdapter();
        if(adapter==null||!adapter.isEnabled())return false;
        Log.i("Meter",meter.id+" link refused, retry "+connectTries);
        h.postDelayed(()->{if(busy&&gatt==null)connect(adapter);},1500);
        return true;
    }
    private final BluetoothGattCallback callbacks=new BluetoothGattCallback(){
        @Override public void onConnectionStateChange(BluetoothGatt g,int status,int state){h.post(()->{
            if(g!=gatt||!busy)return;
            if(status==BluetoothGatt.GATT_SUCCESS&&state==BluetoothProfile.STATE_CONNECTED){
                linked=true;
                if(!g.discoverServices())finish("无法读取蓝牙服务",false);
            }else if(state==BluetoothProfile.STATE_DISCONNECTED||status!=BluetoothGatt.GATT_SUCCESS){
                if(!retryConnect())finish("未连接，保留上次读数",false);
            }
        });}
        @Override public void onServicesDiscovered(BluetoothGatt g,int status){h.post(()->{
            if(g!=gatt||!busy)return;
            BluetoothGattService s=g.getService(UUID.fromString(Protocol.SERVICE));
            if(status!=BluetoothGatt.GATT_SUCCESS||s==null){finish("蓝牙服务不匹配",false);return;}
            tx=s.getCharacteristic(UUID.fromString(Protocol.TX));
            BluetoothGattCharacteristic rx=s.getCharacteristic(UUID.fromString(Protocol.RX));
            if(tx==null||rx==null||!g.setCharacteristicNotification(rx,true)){finish("无法订阅读数",false);return;}
            BluetoothGattDescriptor descriptor=rx.getDescriptor(UUID.fromString("00002902-0000-1000-8000-00805f9b34fb"));
            if(descriptor==null){finish("通知不可用",false);return;}
            if(Build.VERSION.SDK_INT>=33){
                if(g.writeDescriptor(descriptor,BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)!=BluetoothStatusCodes.SUCCESS)finish("通知开启失败",false);
            }else{
                descriptor.setValue(BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE);
                if(!g.writeDescriptor(descriptor))finish("通知开启失败",false);
            }
        });}
        @Override public void onDescriptorWrite(BluetoothGatt g,BluetoothGattDescriptor d,int status){h.post(()->{
            if(g!=gatt||!busy)return;
            if(status==BluetoothGatt.GATT_SUCCESS)h.postDelayed(()->{if(g==gatt&&busy)send();},350);
            else finish("通知开启失败",false);
        });}
        @Override public void onCharacteristicChanged(BluetoothGatt g,BluetoothGattCharacteristic c,byte[] value){
            byte[] copy=value.clone();h.post(()->receive(g,c,copy));
        }
        @Override public void onCharacteristicChanged(BluetoothGatt g,BluetoothGattCharacteristic c){
            if(Build.VERSION.SDK_INT<33){byte[] v=c.getValue();if(v!=null){byte[] copy=v.clone();h.post(()->receive(g,c,copy));}}
        }
    };
    private void send(){
        if(!busy||gatt==null||tx==null)return;
        fragments.reset();h.removeCallbacks(transactionTimeout);
        byte[] request=meter.request(sequence);
        try{
            boolean ok;
            if(Build.VERSION.SDK_INT>=33)ok=gatt.writeCharacteristic(tx,request,BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE)==BluetoothStatusCodes.SUCCESS;
            else{tx.setWriteType(BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE);tx.setValue(request);ok=gatt.writeCharacteristic(tx);}
            if(!ok){finish("蓝牙繁忙，请稍后刷新",false);return;}
            h.postDelayed(transactionTimeout,1300);
        }catch(RuntimeException e){finish("读取中断，稍后重试",false);}
    }
    private void receive(BluetoothGatt g,BluetoothGattCharacteristic characteristic,byte[] bytes){
        if(g!=gatt||!busy||!characteristic.getUuid().equals(UUID.fromString(Protocol.RX)))return;
        fragments.write(bytes,0,bytes.length);
        if(fragments.size()<meter.rxLength)return;
        if(fragments.size()>meter.rxLength){fragments.reset();return;}
        try{
            Protocol.Reading r=meter.decode(fragments.toByteArray(),sequence);
            long now=System.currentTimeMillis();
            Store.prefs(this).edit().putLong(Store.key(meter,"remaining"),r.remaining).putLong(Store.key(meter,"total"),r.total)
                .putLong(Store.key(meter,"updated"),now).putInt(Store.key(meter,"next_sequence"),(sequence+1)&255)
                .putString(Store.key(meter,"raw"),hex(fragments.toByteArray())).apply();
            Log.i("Meter",meter.id+" read ok remaining="+Protocol.kwh(r.remaining)+" total="+Protocol.kwh(r.total)+" seq="+sequence);
            try{History.record(this,meter,Store.mac(this,meter),now,r.remaining,r.total);}
            catch(RuntimeException e){Log.w("Meter","history",e);}
            Alarm.check(this,meter,r.remaining);
            finish(Store.prefs(this).getBoolean("enabled",false)?"蓝牙自动更新":"刚刚读取",true);
        }catch(IllegalArgumentException e){fragments.reset();}
    }
    private static String hex(byte[] bytes){StringBuilder s=new StringBuilder();for(byte b:bytes)s.append(String.format("%02x",b&255));return s.toString();}
    private void finish(String message,boolean success){
        if(finishing)return;finishing=true;
        cleanup();Store.status(this,meter,message);
        anySuccess|=success;
        int next=nextConfigured(index+1);
        if(next>=0){
            finishing=false;
            h.postDelayed(()->{if(cycling&&!busy)readMeter(next);},400);
            return;
        }
        success=anySuccess;cycling=false;
        boolean enabled=Store.prefs(this).getBoolean("enabled",false);
        if(enabled){getSystemService(NotificationManager.class).notify(220,notification(Store.summary(this)));schedule(success);}
        else{stopForeground(STOP_FOREGROUND_REMOVE);stopSelf();}
        finishing=false;
    }
    private void schedule(boolean success){
        h.removeCallbacks(periodic);
        boolean interactive=getSystemService(PowerManager.class).isInteractive();
        long interval=Store.prefs(this).getLong("interval",60000);
        if(!interactive||!success)interval=Math.max(interval,300000);
        h.postDelayed(periodic,interval);
    }
    private void cleanup(){
        busy=false;h.removeCallbacks(transactionTimeout);h.removeCallbacks(connectionTimeout);
        BluetoothGatt old=gatt;gatt=null;tx=null;
        if(old!=null){try{old.disconnect();old.close();}catch(RuntimeException ignored){}}
        if(wake!=null&&wake.isHeld())wake.release();wake=null;
    }
    @Override public void onDestroy(){
        h.removeCallbacksAndMessages(null);cleanup();unregisterReceiver(screen);super.onDestroy();
    }
    @Override public IBinder onBind(Intent intent){return null;}
}
