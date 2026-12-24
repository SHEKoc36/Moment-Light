package io.github.shekoc36.momentlight;

import android.app.Activity;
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

/** Same-signed instrumentation: operates on its own uniquely named fixtures only. */
public final class DeleteTestRunner extends Instrumentation {
    private final String prefix="[delete-qa-"+UUID.randomUUID()+"] ";
    private final List<Long> created=new ArrayList<>();
    private Context target;
    private NotificationManager notifications;
    private String channel;
    private int checks;
    private Throwable failure;

    @Override public void onCreate(Bundle arguments){super.onCreate(arguments);start();}
    @Override public void onStart(){
        target=getTargetContext();notifications=target.getSystemService(NotificationManager.class);
        channel="capsule_delete_qa_"+UUID.randomUUID();
        runOnMainSync(()->{try{runChecks();}catch(Throwable error){failure=error;}});
        Bundle result=new Bundle();
        if(failure==null){result.putString("stream","\nPASS: "+checks+" deletion checks; all QA records removed; existing records unchanged.\n");finish(Activity.RESULT_OK,result);}
        else {StringWriter trace=new StringWriter();failure.printStackTrace(new PrintWriter(trace));result.putString("stream","\nFAIL: "+trace);finish(Activity.RESULT_CANCELED,result);}
    }

    private void runChecks(){
        Map<Long,String> before=snapshot();
        List<String> categoriesBefore;
        try(Store db=new Store(target)){categoriesBefore=db.categories();}
        try{
            notifications.createNotificationChannel(new NotificationChannel(channel,"临时删除验证",NotificationManager.IMPORTANCE_LOW));
            long kept=fixture("keep-control"),pending=fixture("pending"),done=fixture("done");
            // Existing public notification IDs 1/2 may be used by a foreground service.
            while(pending<=2)pending=fixture("pending-reserved-id-guard");
            while(done<=2||done==pending)done=fixture("done-reserved-id-guard");
            final long pendingId=pending,doneId=done;

            ReminderReceiver.schedule(target,pendingId,System.currentTimeMillis()+3600000L);
            require(alarm(pendingId)!=null,"pending fixture has an alarm token");
            postFixtureNotification(ReminderReceiver.NOTIFICATION_TAG,pendingId);
            postFixtureNotification(null,pendingId); // Same number, unrelated channel/tag: must survive deletion.
            awaitNotification(ReminderReceiver.NOTIFICATION_TAG,pendingId,true);
            awaitNotification(null,pendingId,true);

            require(ReminderReceiver.deleteCapsule(target,pendingId),"first pending deletion returns true");
            require(note(pendingId)==null,"pending record is removed");
            require(alarm(pendingId)==null,"pending alarm token is canceled");
            awaitNotification(ReminderReceiver.NOTIFICATION_TAG,pendingId,false);
            require(hasNotification(null,pendingId),"unrelated same-number notification remains");
            require(!ReminderReceiver.deleteCapsule(target,pendingId),"repeat deletion returns false without error");
            require(note(kept)!=null&&"pending".equals(note(kept).status),"other pending fixture is preserved");

            try(Store db=new Store(target)){db.complete(doneId);}
            require(note(doneId)!=null&&"done".equals(note(doneId).status),"completion keeps a done record");
            ReminderReceiver.schedule(target,doneId,System.currentTimeMillis()+3600000L);
            postFixtureNotification(ReminderReceiver.NOTIFICATION_TAG,doneId);
            awaitNotification(ReminderReceiver.NOTIFICATION_TAG,doneId,true);
            require(ReminderReceiver.deleteCapsule(target,doneId),"completed record can be deleted");
            require(note(doneId)==null&&alarm(doneId)==null,"completed record and stale alarm are removed");
            awaitNotification(ReminderReceiver.NOTIFICATION_TAG,doneId,false);

            new ReminderReceiver().onReceive(target,new Intent(target,ReminderReceiver.class).setAction("SHOW").putExtra("id",pendingId));
            require(note(pendingId)==null&&alarm(pendingId)==null,"stale SHOW after deletion cannot restore record/alarm");
            require(!hasNotification(ReminderReceiver.NOTIFICATION_TAG,pendingId),"stale SHOW cannot recreate notification");
            require(note(kept)!=null,"control fixture still exists at end");
            long retry=fixture("cancel-failure-rollback");
            ReminderReceiver.schedule(target,retry,System.currentTimeMillis()+3600000L);
            Context failCancellation=new ContextWrapper(target){
                @Override public Object getSystemService(String name){return Context.NOTIFICATION_SERVICE.equals(name)?null:super.getSystemService(name);}
            };
            boolean reportedFailure=false;
            try{ReminderReceiver.deleteCapsule(failCancellation,retry);}catch(RuntimeException expected){reportedFailure=true;}
            require(reportedFailure,"cancellation failure is surfaced to caller");
            require(note(retry)!=null&&"pending".equals(note(retry).status),"failed deletion rolls back the record");
            require(alarm(retry)!=null,"failed cancellation restores the pending alarm");
            require(ReminderReceiver.deleteCapsule(target,retry),"deletion can be retried successfully");
        }finally{
            // Never delete by category or name prefix: cleanup is limited to exact IDs created above.
            for(long id:created){
                try{ReminderReceiver.cancel(target,id);}finally{
                    if(id>2)notifications.cancel((int)id); // Only the unrelated QA notification created by this runner.
                    try(Store db=new Store(target)){Store.Capsule row=db.get(id);if(row!=null){
                        if(!row.body.startsWith(prefix))throw new AssertionError("Refusing cleanup: fixture ownership mismatch");
                        db.deleteCapsule(id);
                    }}
                }
            }
            notifications.deleteNotificationChannel(channel);
        }
        require(before.equals(snapshot()),"all pre-existing records remain byte-for-byte equal");
        try(Store db=new Store(target)){require(categoriesBefore.equals(db.categories()),"categories remain unchanged");}
    }

    private long fixture(String role){try(Store db=new Store(target)){long id=db.add(prefix+role,"其他","QA only",System.currentTimeMillis()+3600000L);if(id<0)throw new AssertionError("Fixture insert failed");created.add(id);return id;}}
    private Store.Capsule note(long id){try(Store db=new Store(target)){return db.get(id);}}
    private PendingIntent alarm(long id){return PendingIntent.getBroadcast(target,(int)id,new Intent(target,ReminderReceiver.class).setAction("SHOW"),PendingIntent.FLAG_NO_CREATE|PendingIntent.FLAG_IMMUTABLE);}
    private void postFixtureNotification(String tag,long id){Notification n=new Notification.Builder(target,channel).setSmallIcon(R.drawable.ic_stat_capsule).setContentTitle("删除功能验证").setContentText(prefix).setOnlyAlertOnce(true).build();notifications.notify(tag,(int)id,n);}
    private boolean hasNotification(String tag,long id){for(StatusBarNotification n:notifications.getActiveNotifications())if(n.getId()==(int)id&&Objects.equals(tag,n.getTag()))return true;return false;}
    private void awaitNotification(String tag,long id,boolean expected){long until=SystemClock.uptimeMillis()+3000;while(hasNotification(tag,id)!=expected&&SystemClock.uptimeMillis()<until)SystemClock.sleep(25);require(hasNotification(tag,id)==expected,"notification "+(expected?"posted":"canceled")+" for QA record");}
    private Map<Long,String> snapshot(){Map<Long,String> out=new LinkedHashMap<>();try(Store db=new Store(target);Cursor rows=db.all("")){while(rows.moveToNext()){Store.Capsule n=Store.read(rows);out.put(n.id,n.body+'\u0000'+n.category+'\u0000'+n.schedule+'\u0000'+n.created+'\u0000'+n.due+'\u0000'+n.status);}}return out;}
    private void require(boolean condition,String message){if(!condition)throw new AssertionError(message);checks++;}
}
