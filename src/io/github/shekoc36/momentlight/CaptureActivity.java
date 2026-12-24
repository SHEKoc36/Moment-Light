package io.github.shekoc36.momentlight;

import android.app.Activity;
import android.content.Intent;
import android.content.Context;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Build;
import android.provider.Settings;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.Toast;

/** Transparent fallback when overlay permission has not been granted. */
public class CaptureActivity extends Activity {
    private static final String FROM_TILE="from_quick_tile";
    private CaptureComposer composer;
    private FrameLayout stage;
    static Intent quickTileIntent(Context context){
        return new Intent(context,CaptureActivity.class).setAction("io.github.shekoc36.momentlight.CAPTURE_FROM_TILE")
            .putExtra(FROM_TILE,true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_MULTIPLE_TASK|Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS|Intent.FLAG_ACTIVITY_NO_ANIMATION);
    }
    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        overridePendingTransition(0,0);
        if(Build.VERSION.SDK_INT>=34){overrideActivityTransition(OVERRIDE_TRANSITION_OPEN,0,0);overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE,0,0);}
        if(Settings.canDrawOverlays(this)){
            try{
                startForegroundService(new Intent(this,BubbleService.class).setAction("OPEN").putExtra("temporary",!BubbleService.isRunning()).putExtra("kind",getIntent().getStringExtra("kind")));
                finishCaptureEntry();return;
            }catch(RuntimeException error){android.util.Log.e("CapsuleCapture","Overlay handoff failed",error);Toast.makeText(this,"悬浮入口暂时不可用，已改用透明记录窗",Toast.LENGTH_LONG).show();}
        }else if(getIntent().getBooleanExtra(FROM_TILE,false)){
            Toast.makeText(this,"暂用透明记录窗，可在胶囊设置中开启悬浮权限",Toast.LENGTH_LONG).show();
        }
        getWindow().setStatusBarColor(Color.TRANSPARENT);getWindow().setNavigationBarColor(Color.TRANSPARENT);
        stage=new FrameLayout(this);stage.setBackgroundColor(Color.TRANSPARENT);setContentView(stage);
        stage.post(()->{if(isFinishing())return;composer=new CaptureComposer(this,new CaptureComposer.Host(){
            public void attach(View view,int x,int y,int w,int h,boolean input){FrameLayout.LayoutParams p=new FrameLayout.LayoutParams(w,h);p.leftMargin=x;p.topMargin=y;stage.addView(view,p);}
            public void detach(View view){stage.removeView(view);}
            public void close(boolean saved){finishCaptureEntry();}
            public void requestCalendar(){requestPermissions(new String[]{android.Manifest.permission.READ_CALENDAR},2);}
        },false,getIntent().getStringExtra("kind"));composer.show(stage.getWidth(),stage.getHeight());});
    }
    private void finishCaptureEntry(){if(getIntent().getBooleanExtra(FROM_TILE,false)&&isTaskRoot())finishAndRemoveTask();else finish();overridePendingTransition(0,0);}
    @Override public void onBackPressed(){
        if(composer==null){finishCaptureEntry();return;}
        if(!composer.dismissPickerIfOpen())composer.close(false,null);
    }
    @Override public void onDestroy(){if(composer!=null)composer.dispose();super.onDestroy();}
}
