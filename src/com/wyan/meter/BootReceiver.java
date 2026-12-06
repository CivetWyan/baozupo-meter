package com.wyan.meter;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

public class BootReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context c,Intent i){
        if(Intent.ACTION_BOOT_COMPLETED.equals(i.getAction())&&Store.prefs(c).getBoolean("enabled",false)){
            try{c.startForegroundService(new Intent(c,MeterService.class).setAction(MeterService.START));}
            catch(RuntimeException e){Store.status(c,"请打开应用恢复自动更新");}
        }
    }
}
