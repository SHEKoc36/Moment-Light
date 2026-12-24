package io.github.shekoc36.momentlight;

import android.app.Activity;
import android.app.Application;
import android.app.Dialog;
import android.app.StatusBarManager;
import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Icon;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.view.Window;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

/** Public-system-settings entry points and visible Quick Settings request feedback. */
final class SettingsSupport {
    static void recordTileState(Context c,boolean added){c.getSharedPreferences("quick_settings",0).edit().putBoolean("known",true).putBoolean("added",added).apply();}
    static String tileStatus(Context c){
        android.content.SharedPreferences p=c.getSharedPreferences("quick_settings",0);
        if(!p.getBoolean("known",false))return "点此检查添加状态，并查看使用方法";
        return p.getBoolean("added",false)?"已添加「记录胶囊」，下拉两次可找到":"尚未添加「记录胶囊」";
    }
    static void showQuickSettings(Activity a){
        if(a.isFinishing()||a.isDestroyed())return;
        Dialog dialog=new Dialog(a,Ui.dark(a)?android.R.style.Theme_Material_NoActionBar:android.R.style.Theme_Material_Light_NoActionBar);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);dialog.setOwnerActivity(a);
        Application.ActivityLifecycleCallbacks cleanup=new Application.ActivityLifecycleCallbacks(){
            public void onActivityCreated(Activity activity,Bundle state){} public void onActivityStarted(Activity activity){}
            public void onActivityResumed(Activity activity){} public void onActivityPaused(Activity activity){}
            public void onActivityStopped(Activity activity){} public void onActivitySaveInstanceState(Activity activity,Bundle state){}
            public void onActivityDestroyed(Activity activity){if(activity==a){if(dialog.isShowing())dialog.dismiss();a.getApplication().unregisterActivityLifecycleCallbacks(this);}}
        };
        a.getApplication().registerActivityLifecycleCallbacks(cleanup);
        dialog.setOnDismissListener(d->a.getApplication().unregisterActivityLifecycleCallbacks(cleanup));
        LinearLayout content=new LinearLayout(a);content.setOrientation(LinearLayout.VERTICAL);int pad=Ui.dp(a,23);content.setPadding(pad,pad,pad,pad);
        content.setBackground(Ui.paper(a,false));
        TextView title=Ui.text(a,"把胶囊放进快捷栏",20,true);content.addView(title);space(a,content,14);
        TextView status=Ui.text(a,tileStatus(a),13,false);status.setTextColor(Ui.muted(a));content.addView(status);space(a,content,20);
        TextView guide=Ui.text(a,"手动添加也很简单：\n1. 从屏幕顶部下拉两次。\n2. 点「编辑」或铅笔图标。\n3. 把「记录胶囊」拖入快捷栏。\n\n添加后，轻点它就能开始记录。",13,false);guide.setLineSpacing(Ui.dp(a,5),1);content.addView(guide);space(a,content,22);
        if(Build.VERSION.SDK_INT>=33){
            TextView add=Ui.primary(a,"添加到快捷设置");content.addView(add,new LinearLayout.LayoutParams(-1,Ui.dp(a,48)));space(a,content,10);
            add.setOnClickListener(v->{
                add.setEnabled(false);add.setText("等待系统确认…");status.setText("请在系统弹窗中确认添加；已有入口时会直接显示结果。");
                try{
                    StatusBarManager manager=a.getSystemService(StatusBarManager.class);
                    if(manager==null)throw new IllegalStateException("No status bar service");
                    manager.requestAddTileService(new ComponentName(a,CapsuleTile.class),"记录胶囊",Icon.createWithResource(a,R.drawable.ic_stat_capsule),a.getMainExecutor(),result->{
                        if(a.isFinishing()||a.isDestroyed()||!dialog.isShowing())return;
                        add.setEnabled(true);add.setText("再次尝试添加");
                        if(result==StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED){recordTileState(a,true);status.setText("已添加成功。下拉两次，点击「记录胶囊」即可使用。");add.setText("已添加");add.setEnabled(false);}
                        else if(result==StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED){recordTileState(a,true);status.setText("快捷栏里已经有「记录胶囊」。下拉两次可找到，或在编辑页调整位置。");add.setText("已经在快捷栏中");add.setEnabled(false);}
                        else if(result==StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_NOT_ADDED){status.setText("这次没有添加。你可以再次尝试，也可以按上面的步骤手动添加。");}
                        else if(result==StatusBarManager.TILE_ADD_REQUEST_ERROR_REQUEST_IN_PROGRESS){status.setText("已有添加请求，请先处理系统弹窗；也可手动编辑快捷栏。");}
                        else if(result==StatusBarManager.TILE_ADD_REQUEST_ERROR_APP_NOT_IN_FOREGROUND){status.setText("请回到胶囊应用，再点一次添加；也可手动编辑快捷栏。");}
                        else status.setText("系统暂时无法自动添加，请按上面的步骤手动添加。");
                    });
                }catch(RuntimeException error){add.setEnabled(true);add.setText("再次尝试添加");status.setText("这台手机暂时无法自动添加，请按上面的步骤手动添加。");}
            });
        }
        TextView close=Ui.button(a,"知道了");close.setOnClickListener(v->dialog.dismiss());content.addView(close,new LinearLayout.LayoutParams(-1,Ui.dp(a,48)));
        ScrollView viewport=new ScrollView(a){@Override protected void onMeasure(int w,int h){int cap=(int)(a.getResources().getDisplayMetrics().heightPixels*.8f);super.onMeasure(w,MeasureSpec.makeMeasureSpec(cap,MeasureSpec.AT_MOST));}};
        viewport.setVerticalScrollBarEnabled(false);viewport.addView(content);dialog.setContentView(viewport);dialog.setCanceledOnTouchOutside(true);
        Window window=dialog.getWindow();if(window!=null){window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));window.setGravity(Gravity.CENTER);}
        dialog.show();if(window!=null)window.setLayout(Math.min(a.getResources().getDisplayMetrics().widthPixels-Ui.dp(a,40),Ui.dp(a,370)),-2);
    }
    private static void space(Context c,LinearLayout parent,int height){android.view.View v=new android.view.View(c);parent.addView(v,new LinearLayout.LayoutParams(1,Ui.dp(c,height)));}
    static Intent appDetails(Context c){return new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:"+c.getPackageName()));}
    static void openSettings(Activity a,Intent intent){
        try{a.startActivity(intent);return;}catch(ActivityNotFoundException|SecurityException unavailable){}
        try{a.startActivity(appDetails(a));return;}catch(ActivityNotFoundException|SecurityException unavailable){}
        try{a.startActivity(new Intent(Settings.ACTION_SETTINGS));}catch(ActivityNotFoundException|SecurityException unavailable){Toast.makeText(a,"未找到设置入口，请从手机系统设置中打开胶囊权限页。",Toast.LENGTH_LONG).show();}
    }
}
