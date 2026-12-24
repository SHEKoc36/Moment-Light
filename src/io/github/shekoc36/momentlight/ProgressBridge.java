package io.github.shekoc36.momentlight;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;

/** Opt-in, same-device integration. No shared database or network access. */
final class ProgressBridge {
    static final String PARTNER="io.github.shekoc36.infiniteprogress";
    static final Uri URI=Uri.parse("content://io.github.shekoc36.momentlight.progress");
    static boolean available(Context c){
        android.content.pm.PackageManager pm=c.getPackageManager();
        return pm.checkSignatures(c.getPackageName(),PARTNER)==android.content.pm.PackageManager.SIGNATURE_MATCH;
    }
    static boolean enabled(Context c){return c.getSharedPreferences("progress_bridge",0).getBoolean("enabled",false);}
    static void setEnabled(Context c,boolean enabled){
        if(!c.getSharedPreferences("progress_bridge",0).edit().putBoolean("enabled",enabled).commit())throw new IllegalStateException("无法保存联动设置");
    }
    static boolean linked(Context c,Store store,long id){Store.ProgressLink link=enabled(c)?store.progressLink(id):null;return link!=null&&link.attached();}
    static void open(Activity activity,Store store,long id){
        if(!enabled(activity) || !available(activity))return;
        try{
            if(activity.getPackageManager().getPackageInfo(PARTNER,0).versionCode<5)throw new IllegalStateException("请更新无限进步开源版至 0.5.0 或更高版本");
        }catch(android.content.pm.PackageManager.NameNotFoundException missing){throw new IllegalStateException("请先安装无限进步开源版 0.5.0 或更高版本");}
        Store.ProgressLink link=store.prepareProgressLink(id);
        activity.startActivity(new Intent("io.github.shekoc36.infiniteprogress.IMPORT_CAPSULE")
                .setClassName(PARTNER,PARTNER+".MainActivity")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP)
                .putExtra("bridge_version",1).putExtra("capsule_id",id).putExtra("link_token",link.token));
    }
}
