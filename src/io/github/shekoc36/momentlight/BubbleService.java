package io.github.shekoc36.momentlight;

import android.animation.ValueAnimator;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.PixelFormat;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.provider.Settings;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.WindowManager;
import android.widget.Toast;

public class BubbleService extends Service {
    private static BubbleService active;
    @Override public void onCreate(){super.onCreate();active=this;}
    static void refreshAppearance(){BubbleService service=active;if(service!=null)service.handler.post(()->{if(!service.destroyed&&service.wm!=null&&service.bubble!=null)service.onConfigurationChanged(service.getResources().getConfiguration());});}
    private static volatile boolean running;
    public static boolean isRunning(){return running;}
    private final Handler handler=new Handler(Looper.getMainLooper());
    private final Runnable tuckTask=this::tuck;
    private WindowManager wm;
    private CapsuleGlyph bubble;
    private WindowManager.LayoutParams position;
    private CaptureComposer composer;
    private ValueAnimator resize;
    private boolean exposed,destroyed,temporary;
    public IBinder onBind(Intent intent){return null;}
    public int onStartCommand(Intent intent,int flags,int startId){
        if(intent!=null&&"STOP".equals(intent.getAction())){stopSelf();return START_NOT_STICKY;}
        if(!Settings.canDrawOverlays(this)){stopSelf();return START_NOT_STICKY;}
        if(wm==null)wm=(WindowManager)getSystemService(WINDOW_SERVICE);
        if(bubble==null)temporary=intent!=null&&intent.getBooleanExtra("temporary",false);
        if(intent==null||!"OPEN".equals(intent.getAction()))temporary=false;
        NotificationManager nm=(NotificationManager)getSystemService(NOTIFICATION_SERVICE);
        nm.createNotificationChannel(new NotificationChannel("bubble","悬浮胶囊",NotificationManager.IMPORTANCE_LOW));
        PendingIntent open=PendingIntent.getActivity(this,2,new Intent(this,MainActivity.class),PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
        PendingIntent stop=PendingIntent.getService(this,3,new Intent(this,BubbleService.class).setAction("STOP"),PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
        startForeground(2,new Notification.Builder(this,"bubble").setSmallIcon(R.drawable.ic_stat_capsule).setContentTitle("胶囊在侧边等你").setContentText("轻点唤醒，写下一个念头").setContentIntent(open).addAction(android.R.drawable.ic_menu_close_clear_cancel,"关闭悬浮胶囊",stop).build());
        running=true;if(bubble==null)createBubble();
        if(intent!=null&&"OPEN".equals(intent.getAction()))openComposer(intent.getStringExtra("kind"));
        return temporary?START_NOT_STICKY:START_STICKY;
    }
    private void createBubble(){
        bubble=new CapsuleGlyph(this);bubble.setTucked(true);bubble.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);bubble.setContentDescription("侧边胶囊，点按露出，再点按记录");
        position=new WindowManager.LayoutParams(Ui.dp(this,22),Ui.dp(this,52),WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,PixelFormat.TRANSLUCENT);
        position.gravity=Gravity.RIGHT|Gravity.CENTER_VERTICAL;position.x=0;position.y=getSharedPreferences("bubble",0).getInt("y",0);clampPosition();wm.addView(bubble,position);
        bubble.setOnClickListener(v->{if(exposed)openComposer();else expose();});
        bubble.setOnTouchListener(new View.OnTouchListener(){float initialY;int initialOffset;boolean dragged;public boolean onTouch(View v,MotionEvent event){switch(event.getActionMasked()){
            case MotionEvent.ACTION_DOWN:handler.removeCallbacks(tuckTask);initialY=event.getRawY();initialOffset=position.y;dragged=false;return true;
            case MotionEvent.ACTION_MOVE:int dy=Math.round(event.getRawY()-initialY);if(Math.abs(dy)>ViewConfiguration.get(BubbleService.this).getScaledTouchSlop())dragged=true;if(dragged){position.y=initialOffset+dy;clampPosition();wm.updateViewLayout(bubble,position);}return true;
            case MotionEvent.ACTION_UP:if(dragged){getSharedPreferences("bubble",0).edit().putInt("y",position.y).apply();if(exposed)delayTuck();}else v.performClick();return true;
            case MotionEvent.ACTION_CANCEL:if(exposed)delayTuck();return true;
            default:return false;
        }}});
    }
    private void clampPosition(){int bound=Math.max(0,getResources().getDisplayMetrics().heightPixels/2-Ui.dp(this,110));position.y=Math.max(-bound,Math.min(bound,position.y));}
    private void resizeBubble(int target){if(resize!=null)resize.cancel();resize=ValueAnimator.ofInt(position.width,Ui.dp(this,target));resize.setDuration(210);resize.addUpdateListener(a->{if(destroyed||bubble==null||!bubble.isAttachedToWindow())return;position.width=(int)a.getAnimatedValue();wm.updateViewLayout(bubble,position);});resize.start();}
    private void expose(){exposed=true;bubble.setTucked(false);resizeBubble(78);delayTuck();}
    private void delayTuck(){handler.removeCallbacks(tuckTask);handler.postDelayed(tuckTask,3500);}
    private void tuck(){if(composer!=null||destroyed)return;exposed=false;bubble.setTucked(true);resizeBubble(22);}
    private void openComposer(){
        openComposer(null);
    }
    private void openComposer(String suggestedKind){
        if(composer!=null)return;handler.removeCallbacks(tuckTask);if(resize!=null)resize.cancel();bubble.setVisibility(View.GONE);
        composer=new CaptureComposer(this,new CaptureComposer.Host(){
            public void attach(View v,int x,int y,int w,int h,boolean input){int flags=WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL;if(!input)flags|=WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE|WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM;WindowManager.LayoutParams p=new WindowManager.LayoutParams(w,h,WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,flags,PixelFormat.TRANSLUCENT);p.gravity=Gravity.TOP|Gravity.LEFT;p.x=x;p.y=y;p.softInputMode=WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING;wm.addView(v,p);}
            public void detach(View v){if(v.getParent()!=null)wm.removeView(v);}
            public void close(boolean saved){closeComposer();}
            public void requestCalendar(){Toast.makeText(BubbleService.this,"请在胶囊设置中允许读取手机日历，然后再次选择",Toast.LENGTH_LONG).show();}
        },true,suggestedKind);
        try{composer.show(getResources().getDisplayMetrics().widthPixels,getResources().getDisplayMetrics().heightPixels);}catch(RuntimeException error){closeComposer();Toast.makeText(this,"暂时无法打开，请从应用里记录",Toast.LENGTH_LONG).show();}
    }
    private void closeComposer(){if(composer!=null){composer.dispose();composer=null;}if(destroyed)return;if(temporary){stopSelf();return;}bubble.setVisibility(View.VISIBLE);exposed=true;bubble.setTucked(false);resizeBubble(78);delayTuck();}
    @Override public void onConfigurationChanged(Configuration config){super.onConfigurationChanged(config);if(composer!=null){composer.dispose();composer=null;}if(bubble!=null){if(resize!=null)resize.cancel();wm.removeView(bubble);bubble=null;}exposed=false;createBubble();}
    @Override public void onDestroy(){destroyed=true;running=false;if(active==this)active=null;handler.removeCallbacksAndMessages(null);if(resize!=null)resize.cancel();if(composer!=null){composer.dispose();composer=null;}if(bubble!=null&&bubble.isAttachedToWindow())wm.removeView(bubble);bubble=null;super.onDestroy();}
}
