package com.wyan.meter;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothManager;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanResult;
import android.bluetooth.le.ScanSettings;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Finds a Yunmu meter by its device number without any network service:
 * meters advertise "YUNM" + reversed address, and the device number ends with the last two address bytes.
 */
final class DeviceFinder {
    interface Listener{void done(String mac,int matches,int seen,String error);}
    private final Handler h=new Handler(Looper.getMainLooper());
    private BluetoothLeScanner scanner;
    private ScanCallback callback;
    private boolean running,deciding;

    boolean running(){return running;}

    void find(Context c,String sn,Listener listener){
        stop();
        BluetoothManager bm=c.getSystemService(BluetoothManager.class);
        BluetoothAdapter adapter=bm==null?null:bm.getAdapter();
        if(adapter==null||!adapter.isEnabled()){listener.done(null,0,0,"请先打开手机蓝牙");return;}
        scanner=adapter.getBluetoothLeScanner();
        if(scanner==null){listener.done(null,0,0,"蓝牙扫描不可用");return;}
        final Map<String,Integer> yunmu=new LinkedHashMap<>();
        final Map<String,Integer> matched=new LinkedHashMap<>();
        callback=new ScanCallback(){
            @Override public void onScanResult(int type,ScanResult r){
                String name=r.getScanRecord()==null?null:r.getScanRecord().getDeviceName();
                String mac=Protocol.macFromName(name);
                if(mac==null||!mac.equalsIgnoreCase(r.getDevice().getAddress()))return;
                yunmu.put(mac,r.getRssi());
                if(Protocol.macMatchesSn(mac,sn)){
                    matched.put(mac,r.getRssi());
                    // Decide 1.5 s after the first match, giving other meters with the same tail a moment to appear.
                    // Schedule this only once: a meter advertising faster than that must not keep postponing it.
                    if(!deciding){deciding=true;h.postDelayed(()->complete(listener,matched,yunmu),1500);}
                }
            }
            @Override public void onScanFailed(int code){
                h.post(()->{stop();listener.done(null,0,0,"蓝牙扫描失败（"+code+"），请稍后重试");});
            }
        };
        running=true;deciding=false;
        try{
            scanner.startScan(null,new ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(),callback);
        }catch(RuntimeException e){stop();listener.done(null,0,0,"无法开始扫描："+e.getMessage());return;}
        h.postDelayed(()->complete(listener,matched,yunmu),30000);
    }
    private void complete(Listener listener,Map<String,Integer> matched,Map<String,Integer> yunmu){
        if(!running)return;
        stop();
        String best=null;int rssi=Integer.MIN_VALUE;
        for(Map.Entry<String,Integer> e:matched.entrySet())if(e.getValue()>rssi){rssi=e.getValue();best=e.getKey();}
        listener.done(best,matched.size(),yunmu.size(),null);
    }
    void stop(){
        h.removeCallbacksAndMessages(null);
        if(running&&scanner!=null&&callback!=null){try{scanner.stopScan(callback);}catch(RuntimeException ignored){}}
        running=false;callback=null;
    }
}
