package io.github.shekoc36.momentlight;

import android.Manifest;
import android.app.Activity;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.PowerManager;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.Locale;

/** Read-only checks with user-initiated, individual system permission entry points. */
public class DiagnosticsActivity extends Activity {
    private static final int OK=0,ACTION=1,INFO=2;
    private LinearLayout content;
    @Override public void onCreate(Bundle state){setTheme(Ui.dark(this)?android.R.style.Theme_Material_NoActionBar:android.R.style.Theme_Material_Light_NoActionBar);super.onCreate(state);}
    @Override public void onResume(){super.onResume();show();}
    @Override public void onRequestPermissionsResult(int request,String[] names,int[] grants){super.onRequestPermissionsResult(request,names,grants);show();}
    private int dp(float n){return Ui.dp(this,n);}
    private void gap(int n){content.addView(new View(this),new LinearLayout.LayoutParams(1,dp(n)));}
    private TextView text(String value,int size,boolean bold){return Ui.text(this,value,size,bold);}
    private void show(){
        getWindow().setStatusBarColor(Ui.bg(this));getWindow().setNavigationBarColor(Ui.bg(this));
        if(Build.VERSION.SDK_INT>=30)getWindow().setDecorFitsSystemWindows(false);
        if(Build.VERSION.SDK_INT>=29)getWindow().setNavigationBarContrastEnforced(false);
        LinearLayout shell=new LinearLayout(this);shell.setOrientation(LinearLayout.VERTICAL);shell.setBackgroundColor(Ui.bg(this));
        if(Build.VERSION.SDK_INT>=30)shell.setOnApplyWindowInsetsListener((v,insets)->{android.graphics.Insets bars=insets.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());v.setPadding(bars.left,bars.top,bars.right,bars.bottom);return insets;});
        ScrollView scroll=new ScrollView(this);scroll.setFillViewport(true);scroll.setVerticalScrollBarEnabled(false);content=new LinearLayout(this);content.setOrientation(LinearLayout.VERTICAL);content.setPadding(dp(23),dp(18),dp(23),dp(30));scroll.addView(content);shell.addView(scroll,new LinearLayout.LayoutParams(-1,-1));
        TextView back=text("‹  返回",14,false);back.setGravity(Gravity.CENTER_VERTICAL);back.setContentDescription("返回偏好设置");back.setOnClickListener(v->finish());content.addView(back,new LinearLayout.LayoutParams(dp(100),dp(44)));gap(12);
        content.addView(text("功能自检",27,true));gap(10);TextView intro=text("逐项查看状态，只为你需要的功能授权。",12,false);intro.setTextColor(Ui.muted(this));content.addView(intro);gap(24);
        NotificationManager nm=getSystemService(NotificationManager.class);
        boolean permission=Build.VERSION.SDK_INT<33||checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)==PackageManager.PERMISSION_GRANTED;
        boolean notifications=permission&&nm.areNotificationsEnabled();
        boolean reminders=FeaturePrefs.remindersEnabled(this);
        row("胶囊提醒",!reminders?"应用内已停用；系统通知"+(notifications?"仍已允许":"尚未允许"):notifications?"系统通知已允许":"系统通知未允许，提醒暂时无法显示",!reminders?"已停用":notifications?"正常":"待授权",!reminders?INFO:notifications?OK:ACTION,reminders?"查看权限":"返回偏好",reminders?this::notificationPermission:()->finish());
        NotificationChannel channel=nm.getNotificationChannel(ReminderReceiver.CHANNEL);
        String channelState=channel==null?"提醒通道将在使用时建立":channel.getImportance()==NotificationManager.IMPORTANCE_NONE?"此提醒通道已被系统关闭":channel.getImportance()<NotificationManager.IMPORTANCE_HIGH?"当前通道只适合通知栏显示，可在系统里开启横幅":"已使用高重要性提醒；横幅仍由系统设置决定";
        boolean channelReady=notifications&&channel!=null&&channel.getImportance()>=NotificationManager.IMPORTANCE_HIGH;
        row("顶部横幅",notifications?channelState:"系统通知尚未允许；授权后可进一步检查横幅通道。",!reminders?"已停用":!notifications?"待授权":channel==null?"待建立":channelReady?"正常":"需设置",!reminders?INFO:!notifications?ACTION:channel==null?INFO:channelReady?OK:ACTION,"通道设置",this::channelSettings);
        int filter=nm.getCurrentInterruptionFilter();boolean dnd=filter!=NotificationManager.INTERRUPTION_FILTER_ALL&&filter!=NotificationManager.INTERRUPTION_FILTER_UNKNOWN;
        row("系统勿扰",(dnd?"当前已开启。":"当前未开启。")+"系统勿扰优先于应用内设置，胶囊不会绕过它。",dnd?"已开启":"未开启",INFO,null,null);
        String quiet=ReminderPrefs.enabled(this)?String.format(Locale.ROOT,"应用内勿扰：%02d:%02d–%02d:%02d，提醒将避开这段时间。",ReminderPrefs.startMinute(this)/60,ReminderPrefs.startMinute(this)%60,ReminderPrefs.endMinute(this)/60,ReminderPrefs.endMinute(this)%60):"应用内勿扰未开启，可在偏好设置单独配置。";
        row("应用内勿扰",quiet,ReminderPrefs.enabled(this)?"已开启":"未开启",INFO,"返回偏好",()->finish());gap(10);
        boolean overlay=Settings.canDrawOverlays(this);
        row("悬浮记录",overlay?"已允许显示在其他应用上层":"尚未允许；应用内记录仍可使用",overlay?"正常":"待授权",overlay?OK:ACTION,overlay?"查看授权":"去授权",()->SettingsSupport.openSettings(this,new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,Uri.parse("package:"+getPackageName()))));
        android.content.SharedPreferences tile=getSharedPreferences("quick_settings",0);boolean tileKnown=tile.getBoolean("known",false),tileAdded=tileKnown&&tile.getBoolean("added",false);
        row("下拉快捷入口",SettingsSupport.tileStatus(this),tileAdded?"已添加":tileKnown?"可选":"待检查",tileAdded?OK:INFO,"添加指引",()->SettingsSupport.showQuickSettings(this));
        boolean calendar=checkSelfPermission(Manifest.permission.READ_CALENDAR)==PackageManager.PERMISSION_GRANTED;
        boolean useCalendar=FeaturePrefs.calendarEnabled(this);
        row("假期日历（可选）",!useCalendar?"应用内已停用；系统日历权限"+(calendar?"仍然保留":"尚未授予"):calendar?"已允许读取手机日历；假期来源于设备日历":"尚未授权；节假日选项需要此权限",!useCalendar?"已停用":calendar?"正常":"待授权",!useCalendar?INFO:calendar?OK:ACTION,useCalendar?(calendar?"查看权限":"去授权"):"返回偏好",useCalendar?this::calendarPermission:()->finish());
        PowerManager pm=getSystemService(PowerManager.class);boolean unoptimized=pm!=null&&pm.isIgnoringBatteryOptimizations(getPackageName());
        row("后台电池策略（可选）",unoptimized?"系统未对胶囊进行电池优化。":"系统可能限制后台运行；仅在提醒经常迟到时检查。","可选",INFO,"电池设置",()->SettingsSupport.openSettings(this,new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)));
        setContentView(shell);shell.requestApplyInsets();shell.post(()->{if(isFinishing()||isDestroyed())return;if(Build.VERSION.SDK_INT>=30){WindowInsetsController c=shell.getWindowInsetsController();if(c!=null)c.setSystemBarsAppearance(Ui.dark(this)?0:WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS|WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS,WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS|WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS);}else getWindow().getDecorView().setSystemUiVisibility(Ui.dark(this)?0:View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR|View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);});
    }
    private void row(String title,String summary,String badge,int state,String action,Runnable click){
        LinearLayout card=new LinearLayout(this);card.setOrientation(LinearLayout.VERTICAL);card.setPadding(dp(18),dp(18),dp(18),dp(18));card.setBackground(Ui.softCard(this));
        LinearLayout heading=new LinearLayout(this);heading.setGravity(Gravity.CENTER_VERTICAL);heading.addView(text(title,15,true),new LinearLayout.LayoutParams(0,-2,1));
        int color=state==OK?(Ui.dark(this)?0xffa6ca91:0xff4c7a50):state==ACTION?(Ui.dark(this)?0xffe7bd74:0xffb97923):Ui.muted(this);
        View dot=new View(this);dot.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);dot.setBackground(Ui.shape(color,dp(4),0));LinearLayout.LayoutParams dotLp=new LinearLayout.LayoutParams(dp(6),dp(6));dotLp.leftMargin=dp(10);dotLp.rightMargin=dp(5);heading.addView(dot,dotLp);
        TextView status=text(badge,11,true);status.setSingleLine();status.setTextColor(color);heading.addView(status,new LinearLayout.LayoutParams(-2,-2));card.addView(heading,new LinearLayout.LayoutParams(-1,-2));
        TextView detail=text(summary,12,false);detail.setTextColor(Ui.muted(this));detail.setLineSpacing(dp(4),1.1f);LinearLayout.LayoutParams desc=new LinearLayout.LayoutParams(-1,-2);desc.topMargin=dp(9);card.addView(detail,desc);
        if(click!=null){TextView button=Ui.button(this,action);button.setTextSize(12);button.setOnClickListener(v->click.run());LinearLayout.LayoutParams bp=new LinearLayout.LayoutParams(-2,dp(44));bp.topMargin=dp(12);bp.gravity=Gravity.END;card.addView(button,bp);}
        LinearLayout.LayoutParams cp=new LinearLayout.LayoutParams(-1,-2);cp.bottomMargin=dp(12);content.addView(card,cp);
    }
    private void notificationPermission(){
        if(Build.VERSION.SDK_INT>=33&&checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED&&!getPreferences(0).getBoolean("asked_notifications",false)){
            getPreferences(0).edit().putBoolean("asked_notifications",true).apply();requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},21);return;
        }
        SettingsSupport.openSettings(this,new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE,getPackageName()));
    }
    private void channelSettings(){
        NotificationManager nm=getSystemService(NotificationManager.class);
        if(nm.getNotificationChannel(ReminderReceiver.CHANNEL)==null){NotificationChannel channel=new NotificationChannel(ReminderReceiver.CHANNEL,"胶囊横幅提醒",NotificationManager.IMPORTANCE_HIGH);channel.setDescription("胶囊到期时在屏幕顶部显示提醒");nm.createNotificationChannel(channel);}
        SettingsSupport.openSettings(this,new Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE,getPackageName()).putExtra(Settings.EXTRA_CHANNEL_ID,ReminderReceiver.CHANNEL));
    }
    private void calendarPermission(){
        if(checkSelfPermission(Manifest.permission.READ_CALENDAR)!=PackageManager.PERMISSION_GRANTED&&!getPreferences(0).getBoolean("asked_calendar",false)){
            getPreferences(0).edit().putBoolean("asked_calendar",true).apply();requestPermissions(new String[]{Manifest.permission.READ_CALENDAR},22);return;
        }
        SettingsSupport.openSettings(this,SettingsSupport.appDetails(this));
    }
}
