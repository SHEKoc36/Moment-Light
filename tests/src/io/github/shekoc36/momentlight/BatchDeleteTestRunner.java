package io.github.shekoc36.momentlight;

import android.app.Activity;
import android.app.AlarmManager;
import android.app.Instrumentation;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.database.Cursor;
import android.os.Bundle;
import android.os.SystemClock;
import android.service.notification.StatusBarNotification;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/** Tests exact selected-ID deletion; every fixture belongs to this invocation. */
public final class BatchDeleteTestRunner extends Instrumentation {
    private final String prefix="[batch-delete-qa-"+UUID.randomUUID()+"] ";
    private final List<Long> created=new ArrayList<>();
    private Context target;
    private NotificationManager notifications;
    private String channel,otherTag;
    private int checks,skipped;
    private Throwable failure;
    @Override public void onCreate(Bundle arguments){super.onCreate(arguments);start();}
    @Override public void onStart(){
        target=getTargetContext();notifications=target.getSystemService(NotificationManager.class);
        channel="batch_delete_qa_"+UUID.randomUUID();otherTag="batch_other_"+UUID.randomUUID();
        runOnMainSync(()->{try{runChecks();}catch(Throwable error){failure=error;}});
        Bundle result=new Bundle();
        if(failure==null){result.putString("stream","\nPASS: "+checks+" batch-deletion checks; "+skipped+" notification checks skipped; fixtures removed and pre-existing records/settings unchanged.\n");finish(Activity.RESULT_OK,result);}
        else{StringWriter trace=new StringWriter();failure.printStackTrace(new PrintWriter(trace));result.putString("stream","\nFAIL: "+trace);finish(Activity.RESULT_CANCELED,result);}
    }
    private void runChecks(){
        Map<Long,String> before=snapshot();List<String> categories;
        String features=FeaturePrefs.fingerprint(target),quiet=ReminderPrefs.fingerprint(target);
        try(Store db=new Store(target)){categories=db.categories();}
        boolean canNotify=notifications.areNotificationsEnabled();
        try{
            notifications.createNotificationChannel(new NotificationChannel(channel,"临时批量删除验证",NotificationManager.IMPORTANCE_LOW));
            long keep=fixture("keep"),pending=fixture("pending"),done=fixture("done"),stale=fixture("already-deleted");
            try(Store db=new Store(target)){db.complete(done);db.deleteCapsule(stale);}
            arm(keep);arm(pending);arm(done);arm(stale);
            if(canNotify){post(ReminderReceiver.NOTIFICATION_TAG,pending);post(ReminderReceiver.NOTIFICATION_TAG,done);post(otherTag,pending);await(ReminderReceiver.NOTIFICATION_TAG,pending,true);await(ReminderReceiver.NOTIFICATION_TAG,done,true);await(otherTag,pending,true);}
            else skipped+=6;
            require(ReminderReceiver.deleteCapsules(target,null)==0,"null selection is harmless");
            require(ReminderReceiver.deleteCapsules(target,new long[0])==0,"empty selection is harmless");
            require(ReminderReceiver.deleteCapsules(target,new long[]{0,-1})==0,"invalid IDs are ignored");
            require(note(pending)!=null&&note(done)!=null,"empty/invalid selection deletes nothing");
            long[] selected={pending,done,pending,stale,0,-1};
            require(ReminderReceiver.deleteCapsules(target,selected)==2,"mixed pending/done selection counts unique existing rows");
            require(note(pending)==null&&note(done)==null,"both selected records are removed");
            require(alarm(pending)==null&&alarm(done)==null&&alarm(stale)==null,"selected and stale alarms are canceled");
            require(note(keep)!=null&&alarm(keep)!=null,"unselected record and alarm survive");
            if(canNotify){await(ReminderReceiver.NOTIFICATION_TAG,pending,false);await(ReminderReceiver.NOTIFICATION_TAG,done,false);require(hasNotification(otherTag,pending),"same-ID unrelated notification survives");}
            require(ReminderReceiver.deleteCapsules(target,selected)==0,"repeat batch deletion is idempotent");
            new ReminderReceiver().onReceive(target,new Intent(target,ReminderReceiver.class).setAction("SHOW").putExtra("id",pending));
            require(note(pending)==null&&alarm(pending)==null,"stale SHOW cannot recreate deleted record or alarm");

            long first=fixture("rollback-first"),second=fixture("rollback-second"),third=fixture("rollback-done");
            try(Store db=new Store(target)){db.complete(third);}
            arm(first);arm(second);arm(third);
            Context failSecondCancellation=new ContextWrapper(target){int calls;@Override public Object getSystemService(String name){if(Context.NOTIFICATION_SERVICE.equals(name)&&++calls==2)return null;return super.getSystemService(name);}};
            boolean surfaced=false;
            try{ReminderReceiver.deleteCapsules(failSecondCancellation,new long[]{first,second,third});}catch(RuntimeException expected){surfaced=true;}
            require(surfaced,"mid-batch cancellation failure reaches caller");
            require(note(first)!=null&&note(second)!=null&&note(third)!=null,"mid-batch failure restores every selected row");
            require("pending".equals(note(first).status)&&"pending".equals(note(second).status)&&"done".equals(note(third).status),"rollback preserves original states");
            if(FeaturePrefs.remindersEnabled(target))require(alarm(first)!=null&&alarm(second)!=null,"rollback restores pending alarms");
            require(ReminderReceiver.deleteCapsules(target,new long[]{first,second,third})==3,"failed batch can be retried");
            require(note(keep)!=null&&alarm(keep)!=null,"rollback and retry leave unselected data intact");
        }finally{cleanup();}
        require(before.equals(snapshot()),"all pre-existing capsule rows remain equal");
        try(Store db=new Store(target)){require(categories.equals(db.categories()),"categories remain unchanged");}
        require(features.equals(FeaturePrefs.fingerprint(target))&&quiet.equals(ReminderPrefs.fingerprint(target)),"feature and quiet settings remain unchanged");
    }
    private long fixture(String role){try(Store db=new Store(target)){long id=db.add(prefix+role,"其他","Batch QA only",System.currentTimeMillis()+3600000L);if(id<0)throw new AssertionError("Fixture insert failed");created.add(id);return id;}}
    private Store.Capsule note(long id){try(Store db=new Store(target)){return db.get(id);}}
    private void arm(long id){Intent i=new Intent(target,ReminderReceiver.class).setAction("SHOW").putExtra("id",id);PendingIntent p=PendingIntent.getBroadcast(target,(int)id,i,PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);target.getSystemService(AlarmManager.class).setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,System.currentTimeMillis()+3600000L,p);}
    private PendingIntent alarm(long id){return PendingIntent.getBroadcast(target,(int)id,new Intent(target,ReminderReceiver.class).setAction("SHOW"),PendingIntent.FLAG_NO_CREATE|PendingIntent.FLAG_IMMUTABLE);}
    private void post(String tag,long id){notifications.notify(tag,(int)id,new Notification.Builder(target,channel).setSmallIcon(R.drawable.ic_stat_capsule).setContentTitle("批量删除验证").setContentText(prefix).setOnlyAlertOnce(true).build());}
    private boolean hasNotification(String tag,long id){for(StatusBarNotification n:notifications.getActiveNotifications())if(n.getId()==(int)id&&Objects.equals(n.getTag(),tag))return true;return false;}
    private void await(String tag,long id,boolean present){long until=SystemClock.uptimeMillis()+3000;while(hasNotification(tag,id)!=present&&SystemClock.uptimeMillis()<until)SystemClock.sleep(25);require(hasNotification(tag,id)==present,"fixture notification "+(present?"posted":"canceled"));}
    private Map<Long,String> snapshot(){Map<Long,String> rows=new LinkedHashMap<>();try(Store db=new Store(target);Cursor c=db.getReadableDatabase().rawQuery("SELECT * FROM capsules ORDER BY id",null)){while(c.moveToNext()){StringBuilder b=new StringBuilder();for(int col=0;col<c.getColumnCount();col++){String value=c.getString(col);b.append(value==null?-1:value.length()).append(':').append(value).append('|');}rows.put(c.getLong(c.getColumnIndexOrThrow("id")),b.toString());}}return rows;}
    private void cleanup(){
        RuntimeException failure=null;
        for(long id:created){
            try{ReminderReceiver.cancel(target,id);notifications.cancel(otherTag,(int)id);}catch(RuntimeException error){if(failure==null)failure=error;else failure.addSuppressed(error);}
            try(Store db=new Store(target)){Store.Capsule row=db.get(id);if(row!=null){if(!row.body.startsWith(prefix))throw new IllegalStateException("Refusing cleanup: fixture ownership mismatch");db.deleteCapsule(id);}}catch(RuntimeException error){if(failure==null)failure=error;else failure.addSuppressed(error);}
        }
        notifications.deleteNotificationChannel(channel);if(failure!=null)throw failure;
    }
    private void require(boolean value,String message){if(!value)throw new AssertionError(message);checks++;}
}
