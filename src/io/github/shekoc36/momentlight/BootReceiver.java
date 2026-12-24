package io.github.shekoc36.momentlight;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

public class BootReceiver extends BroadcastReceiver {
    public void onReceive(Context c,Intent i) {
        if(i==null)return;
        String action=i.getAction();
        if(!Intent.ACTION_BOOT_COMPLETED.equals(action)&&!Intent.ACTION_MY_PACKAGE_REPLACED.equals(action)
                &&!Intent.ACTION_TIME_CHANGED.equals(action)&&!Intent.ACTION_TIMEZONE_CHANGED.equals(action))return;
        try{ReminderReceiver.reschedulePending(c);}
        catch(RuntimeException error){android.util.Log.e("CapsuleRestore","Unable to restore all capsule reminders",error);}
    }
}
