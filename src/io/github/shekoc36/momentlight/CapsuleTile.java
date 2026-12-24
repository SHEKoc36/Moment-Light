package io.github.shekoc36.momentlight;

import android.app.PendingIntent;
import android.app.ActivityOptions;
import android.content.Intent;
import android.os.Build;
import android.service.quicksettings.TileService;
import android.widget.Toast;

public class CapsuleTile extends TileService {
    @Override public void onTileAdded(){super.onTileAdded();SettingsSupport.recordTileState(this,true);}
    @Override public void onTileRemoved(){super.onTileRemoved();SettingsSupport.recordTileState(this,false);}
    @Override public void onStartListening(){super.onStartListening();SettingsSupport.recordTileState(this,true);}
    public void onClick(){super.onClick();if(isLocked())unlockAndRun(this::openCapture);else openCapture();}
    private void openCapture(){
        // A separate transparent task keeps the warehouse task in the background.
        Intent intent=CaptureActivity.quickTileIntent(this);
        try{
            if(Build.VERSION.SDK_INT>=34){
                PendingIntent pending=PendingIntent.getActivity(this,3,intent,PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE,ActivityOptions.makeCustomAnimation(this,0,0).toBundle());
                startActivityAndCollapse(pending);
            }else startActivityAndCollapse(intent);
        }catch(RuntimeException error){android.util.Log.e("CapsuleTile","Unable to open capture",error);Toast.makeText(this,"暂时无法打开胶囊，请从应用内记录",Toast.LENGTH_LONG).show();}
    }
}
