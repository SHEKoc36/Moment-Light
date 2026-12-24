package io.github.shekoc36.momentlight;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;

/** Only the named partner, with the capability for one capsule, can call this API. */
public final class ProgressProvider extends ContentProvider {
    @Override public boolean onCreate(){return true;}
    @Override public Bundle call(String method,String token,Bundle extras){
        if(!ProgressBridge.PARTNER.equals(getCallingPackage()) || !ProgressBridge.available(getContext()))throw new SecurityException("Partner only");
        if(method.startsWith("pc_"))return DesktopSync.call(getContext(),method,extras);
        Bundle result=new Bundle();
        if(!ProgressBridge.enabled(getContext())){result.putString("result","disabled");return result;}
        if(token==null||token.length()!=36){result.putString("result","invalid");return result;}
        try(Store store=new Store(getContext())){
            Store.ProgressLink link=store.progressLink(token);
            Store.Capsule note=link==null?null:store.get(link.capsuleId);
            if(note==null){result.putString("result","missing");return result;}
            if("describe".equals(method)){
                if(!link.attached()&&"done".equals(note.status)){result.putString("result","completed");return result;}
                result.putLong("capsule_id",note.id);result.putString("body",note.body);result.putLong("due",note.firstPending?note.due:0);
            }else if("sync".equals(method)&&extras!=null){
                String status=store.applyProgressState(token,extras.getString("task_id",""),extras.getLong("revision",-1),extras.getString("state",""));
                result.putString("result",status);
                if("ok".equals(status)){
                    // A replay also retries alarm cancellation after a previous system-service failure.
                    long identity=android.os.Binder.clearCallingIdentity();
                    try{ReminderReceiver.cancel(getContext(),note.id);ReminderReceiver.reschedulePending(getContext());}
                    catch(RuntimeException failure){android.util.Log.e("ProgressBridge","Reminder cleanup deferred",failure);}
                    finally{android.os.Binder.restoreCallingIdentity(identity);}
                    getContext().getContentResolver().notifyChange(ProgressBridge.URI,null);
                }
                return result;
            }else{result.putString("result","invalid");return result;}
            result.putString("result","ok");return result;
        }
    }
    @Override public Cursor query(Uri u,String[] p,String s,String[] a,String o){throw new SecurityException("No table access");}
    @Override public String getType(Uri u){return null;}
    @Override public Uri insert(Uri u,ContentValues v){throw new SecurityException("No table access");}
    @Override public int update(Uri u,ContentValues v,String s,String[] a){throw new SecurityException("No table access");}
    @Override public int delete(Uri u,String s,String[] a){throw new SecurityException("No table access");}
}
