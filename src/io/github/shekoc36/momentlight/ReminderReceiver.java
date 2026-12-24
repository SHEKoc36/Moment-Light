package io.github.shekoc36.momentlight;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.os.Bundle;
import android.service.notification.StatusBarNotification;
import java.util.Calendar;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.TimeZone;

/** Explicit appointments and two independently budgeted, gently spaced revisit queues. */
public class ReminderReceiver extends BroadcastReceiver {
    static final String CHANNEL="capsule_reminders_heads_up_v1";
    static final String NOTIFICATION_TAG="capsule_reminder";
    private static final String[] KINDS={"action","inspiration"};
    private static volatile boolean appVisible;
    static void setAppVisible(boolean visible){appVisible=visible;}
    private static boolean inspiration(String kind){return "inspiration".equals(kind);}
    private static int queueId(String kind){return inspiration(kind)?-202:-201;}
    private static String queueAction(String kind){return inspiration(kind)?"QUEUE_INSPIRATION":"QUEUE_ACTION";}
    private static String queueTag(String kind){return "capsule_visit_"+kind;}
    private static boolean enabled(Context c,String kind){return FeaturePrefs.remindersEnabled(c)&&(!inspiration(kind)||ReminderFrequency.inspirationEnabled(c));}
    private static NotificationManager manager(Context c){return (NotificationManager)c.getSystemService(Context.NOTIFICATION_SERVICE);}
    private static boolean canNotify(Context c){
        NotificationManager nm=manager(c);if(!nm.areNotificationsEnabled())return false;
        NotificationChannel channel=nm.getNotificationChannel(CHANNEL);return channel==null||channel.getImportance()!=NotificationManager.IMPORTANCE_NONE;
    }
    private static long nextAllowed(Context c,long when){return QuietHours.nextAllowed(when,ReminderPrefs.enabled(c),ReminderPrefs.startMinute(c),ReminderPrefs.endMinute(c),TimeZone.getDefault());}

    static void schedule(Context c,long id,long ignoredWhen){
        try(Store db=new Store(c)){
            Store.Capsule x=db.get(id);
            if(x==null||!"pending".equals(x.status)||!enabled(c,x.kind))cancel(c,id);
            else if(x.firstPending&&canNotify(c))armManual(c,id,x.nextDue);
            else cancelAlarm(c,id);
            scheduleQueues(c,db);
        }
    }
    private static void armManual(Context c,long id,long when){
        PendingIntent p=PendingIntent.getBroadcast(c,(int)id,new Intent(c,ReminderReceiver.class).setAction("SHOW").putExtra("id",id),PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
        ((AlarmManager)c.getSystemService(Context.ALARM_SERVICE)).setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,nextAllowed(c,Math.max(when,System.currentTimeMillis()+3000)),p);
    }
    static void reschedulePending(Context c){
        long now=System.currentTimeMillis();boolean quiet=nextAllowed(c,now)>now;
        try(Store db=new Store(c);Cursor rows=db.all("")){
            while(rows.moveToNext()){
                Store.Capsule x=Store.read(rows);
                if(!"pending".equals(x.status)||!enabled(c,x.kind)){cancel(c,x.id);continue;}
                if(x.firstPending&&canNotify(c))armManual(c,x.id,x.nextDue);else cancelAlarm(c,x.id);
                if(!canNotify(c)||quiet)cancelNotification(c,x.id);
            }
            scheduleQueues(c,db);
        }
    }
    /** A stable future opportunity, not an immediate catch-up of missed slots. */
    static long nextQueueTime(Context c,Store db,String kind,long now){
        if(!enabled(c,kind)||!db.hasQueued(kind))return 0;
        TimeZone zone=TimeZone.getDefault();String mode=ReminderFrequency.mode(c,kind);
        long seed=ReminderFrequency.seed(c)^kind.hashCode(),last=db.lastSlot(kind);
        long earliest=Math.max(now+3000,db.latestQueueVisit()+ReminderPolicy.CROSS_QUEUE_COOLDOWN);
        Calendar day=Calendar.getInstance(zone);day.setTimeInMillis(now);
        for(int n=0;n<370;n++,day.add(Calendar.DAY_OF_YEAR,1)){
            long date=day.getTimeInMillis();
            if(db.visitsOnDay(date,zone,kind)>=ReminderPolicy.dailyLimit(mode))continue;
            for(long slot:ReminderPolicy.slots(date,mode,zone,seed)){
                if(slot<earliest||slot<=last||nextAllowed(c,slot)!=slot)continue;
                if(!db.queueCandidates(slot,kind,zone).isEmpty())return slot;
            }
        }
        return 0;
    }
    private static void scheduleQueues(Context c,Store db){
        for(String kind:KINDS){
            long slot=canNotify(c)?nextQueueTime(c,db,kind,System.currentTimeMillis()):0;
            Intent intent=new Intent(c,ReminderReceiver.class).setAction(queueAction(kind));
            if(slot==0){
                PendingIntent old=PendingIntent.getBroadcast(c,queueId(kind),intent,PendingIntent.FLAG_NO_CREATE|PendingIntent.FLAG_IMMUTABLE);
                if(old!=null){((AlarmManager)c.getSystemService(Context.ALARM_SERVICE)).cancel(old);old.cancel();}
                if(!enabled(c,kind)||!db.hasQueued(kind))manager(c).cancel(queueTag(kind),queueId(kind));
            }else{
                intent.putExtra("slot",slot).putExtra("kind",kind);
                PendingIntent alarm=PendingIntent.getBroadcast(c,queueId(kind),intent,PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
                ((AlarmManager)c.getSystemService(Context.ALARM_SERVICE)).setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,slot,alarm);
            }
        }
    }
    private static void safeReplan(Context c){try(Store db=new Store(c)){scheduleQueues(c,db);}catch(RuntimeException e){android.util.Log.e("CapsuleQueue","Unable to rebuild queue alarms",e);}}
    private static void cancelAlarm(Context c,long id){
        PendingIntent old=PendingIntent.getBroadcast(c,(int)id,new Intent(c,ReminderReceiver.class).setAction("SHOW"),PendingIntent.FLAG_NO_CREATE|PendingIntent.FLAG_IMMUTABLE);
        if(old!=null){((AlarmManager)c.getSystemService(Context.ALARM_SERVICE)).cancel(old);old.cancel();}
    }
    static void cancel(Context c,long id){cancelAlarm(c,id);cancelNotification(c,id);}
    private static void cancelNotification(Context c,long id){
        NotificationManager nm=manager(c);nm.cancel(NOTIFICATION_TAG,(int)id);
        for(StatusBarNotification active:nm.getActiveNotifications()){
            Notification n=active.getNotification();String tag=active.getTag();
            boolean legacy=tag==null&&active.getId()==(int)id&&CHANNEL.equals(n.getChannelId());
            boolean queue=(queueTag("action").equals(tag)||queueTag("inspiration").equals(tag))&&n.extras.getLong("capsule_id",-1)==id;
            if(legacy||queue){if(tag==null)nm.cancel(active.getId());else nm.cancel(tag,active.getId());}
        }
    }

    static boolean deleteCapsule(Context c,long id){return deleteCapsules(c,new long[]{id})>0;}
    /** Save in place. A null reminder keeps the existing delivery history and schedule. */
    static boolean editCapsule(Context c,long id,String body,String category,String reminder,long due){
        long now=System.currentTimeMillis();
        if(body.trim().isEmpty())throw new IllegalArgumentException("Empty capsule");
        boolean random=Schedule.OPTIONS[2].equals(reminder);
        if(reminder!=null&&!random&&due<=now)throw new IllegalArgumentException("Reminder has passed");
        try(Store db=new Store(c)){
            SQLiteDatabase sql=db.getWritableDatabase();
            sql.beginTransaction();
            try{
                if(!db.edit(id,body,category,reminder,due,now))return false;
                if(reminder!=null){
                    Store.Capsule updated=db.get(id);
                    if(updated.firstPending&&enabled(c,updated.kind)&&canNotify(c)){
                        // The same PendingIntent identity replaces the previous alarm.
                        armManual(c,id,updated.nextDue);
                    }else{
                        cancelAlarm(c,id);
                    }
                    scheduleQueues(c,db);
                }
                sql.setTransactionSuccessful();
            }finally{
                sql.endTransaction();
            }
        }catch(RuntimeException failure){
            if(reminder!=null){
                try{schedule(c,id,0);}
                catch(RuntimeException recovery){failure.addSuppressed(recovery);}
            }
            throw failure;
        }
        // Only clear the earlier notification after the new appointment has committed.
        if(reminder!=null){
            try{cancelNotification(c,id);}
            catch(RuntimeException error){android.util.Log.e("CapsuleEdit","Unable to clear an old notification",error);}
        }
        return true;
    }
    static int deleteCapsules(Context c,long[] ids){
        LinkedHashSet<Long> selected=new LinkedHashSet<>();if(ids!=null)for(long id:ids)if(id>0)selected.add(id);
        if(selected.isEmpty())return 0;int removed=0;
        try(Store db=new Store(c)){
            SQLiteDatabase sql=db.getWritableDatabase();sql.beginTransaction();
            try{
                for(long id:selected)if(db.deleteCapsule(id))removed++;
                // Recovery also needs NotificationManager. Keep all alarms intact
                // until notification cancellation has succeeded for the entire batch.
                for(long id:selected)cancelNotification(c,id);
                for(long id:selected)cancelAlarm(c,id);
                sql.setTransactionSuccessful();
            }
            finally{sql.endTransaction();}
        }catch(RuntimeException failure){
            try{reschedulePending(c);}catch(RuntimeException recovery){failure.addSuppressed(recovery);}throw failure;
        }
        // Committed deletion stays successful even if a later alarm-manager call fails.
        safeReplan(c);return removed;
    }
    static boolean executeCapsule(Context c,long id){return transition(c,id,"doing");}
    static boolean resumeCapsule(Context c,long id){return transition(c,id,"pending");}
    static boolean completeCapsule(Context c,long id){return transition(c,id,"done");}
    static boolean execute(Context c,long id){return executeCapsule(c,id);}
    static boolean resume(Context c,long id){return resumeCapsule(c,id);}
    static boolean complete(Context c,long id){return completeCapsule(c,id);}
    private static boolean transition(Context c,long id,String status){
        boolean changed=false;
        try(Store db=new Store(c)){
            SQLiteDatabase sql=db.getWritableDatabase();sql.beginTransaction();
            try{
                Store.Capsule x=db.get(id);
                if(ProgressBridge.linked(c,db,id))return false;
                if(x==null||inspiration(x.kind)||"done".equals(x.status)||status.equals(x.status))return false;
                if("pending".equals(status)&&!"doing".equals(x.status))return false;
                changed=db.changeState(id,status,System.currentTimeMillis());
                cancelNotification(c,id);
                cancelAlarm(c,id);
                sql.setTransactionSuccessful();
            }finally{sql.endTransaction();}
        }catch(RuntimeException failure){try{reschedulePending(c);}catch(RuntimeException recovery){failure.addSuppressed(recovery);}throw failure;}
        safeReplan(c);return changed;
    }
    static boolean postponeUntilTomorrow(Context c,long id){
        Calendar next=Calendar.getInstance();next.add(Calendar.DAY_OF_YEAR,1);next.set(Calendar.HOUR_OF_DAY,20);next.set(Calendar.MINUTE,0);next.set(Calendar.SECOND,0);next.set(Calendar.MILLISECOND,0);
        try(Store db=new Store(c)){
            SQLiteDatabase sql=db.getWritableDatabase();sql.beginTransaction();
            try{Store.Capsule x=db.get(id);if(x==null||ProgressBridge.linked(c,db,id)||inspiration(x.kind)||"done".equals(x.status))return false;db.postpone(id,next.getTimeInMillis());cancel(c,id);sql.setTransactionSuccessful();}
            finally{sql.endTransaction();}
        }catch(RuntimeException failure){try{reschedulePending(c);}catch(RuntimeException recovery){failure.addSuppressed(recovery);}throw failure;}
        schedule(c,id,next.getTimeInMillis());return true;
    }
    private static Notification notification(Context c,Store.Capsule x){
        NotificationManager nm=manager(c);NotificationChannel channel=new NotificationChannel(CHANNEL,"胶囊横幅提醒",NotificationManager.IMPORTANCE_HIGH);channel.setDescription("约定的提醒，以及合适时刻的灵感回访");nm.createNotificationChannel(channel);
        Intent intent=new Intent(c,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP).putExtra("capsule_id",x.id).putExtra("kind",x.kind);
        PendingIntent open=PendingIntent.getActivity(c,(int)x.id,intent,PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
        Bundle extras=new Bundle();extras.putLong("capsule_id",x.id);extras.putString("kind",x.kind);
        Notification.Builder builder=new Notification.Builder(c,CHANNEL).setSmallIcon(R.drawable.ic_stat_capsule).setContentTitle(inspiration(x.kind)?"重逢一颗灵感 · "+x.category:"一颗胶囊打开了 · "+x.category).setContentText(x.body).setStyle(new Notification.BigTextStyle().bigText(x.body)).setCategory(Notification.CATEGORY_REMINDER).setContentIntent(open).setAutoCancel(false).addExtras(extras);
        if(inspiration(x.kind))builder.addAction(android.R.drawable.ic_menu_close_clear_cancel,"收好",action(c,x.id,"SHELVE"));
        else builder.addAction(android.R.drawable.ic_media_play,"执行",action(c,x.id,"EXECUTE")).addAction(android.R.drawable.checkbox_on_background,"完成",action(c,x.id,"COMPLETE")).addAction(android.R.drawable.ic_menu_recent_history,"明天再看",action(c,x.id,"LATER"));
        return builder.build();
    }
    private static PendingIntent action(Context c,long id,String action){return PendingIntent.getBroadcast(c,(int)id,new Intent(c,ReminderReceiver.class).setAction(action).putExtra("id",id),PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);}
    private static void deliver(Context c,Store db,Store.Capsule x,long now,boolean queue){
        Notification n=notification(c,x);
        // Persist first, so a process death after notify cannot cause a duplicate on restore.
        if(!db.recordNotified(x.id,now,queue,TimeZone.getDefault()))return;
        cancelAlarm(c,x.id);cancelNotification(c,x.id);
        manager(c).notify(queue?queueTag(x.kind):NOTIFICATION_TAG,queue?queueId(x.kind):(int)x.id,n);
    }
    private void handleQueue(Context c,String kind,long slot){
        long now=System.currentTimeMillis();
        try(Store db=new Store(c)){
            if(slot<=0||slot>now+1000||!db.consumeSlot(kind,slot)){scheduleQueues(c,db);return;}
            NotificationManager nm=manager(c);int interruption=nm.getCurrentInterruptionFilter();
            boolean dnd=interruption!=NotificationManager.INTERRUPTION_FILTER_ALL&&interruption!=NotificationManager.INTERRUPTION_FILTER_UNKNOWN;
            if(!enabled(c,kind)||appVisible||dnd||!canNotify(c)||nextAllowed(c,now)>now||now-slot>45L*60*1000||!ReminderPolicy.sameDay(now,slot,TimeZone.getDefault())||!ReminderPolicy.isWindow(now,ReminderFrequency.mode(c,kind),TimeZone.getDefault())){scheduleQueues(c,db);return;}
            if(db.visitsOnDay(now,TimeZone.getDefault(),kind)<ReminderPolicy.dailyLimit(ReminderFrequency.mode(c,kind))&&now>=db.latestQueueVisit()+ReminderPolicy.CROSS_QUEUE_COOLDOWN){
                List<Store.Capsule> eligible=db.queueCandidates(now,kind);
                if(!eligible.isEmpty())deliver(c,db,eligible.get(0),now,true);
            }
            scheduleQueues(c,db);
        }
    }
    @Override public void onReceive(Context c,Intent intent){
        if(intent==null)return;String action=intent.getAction();
        try{
            if("QUEUE_ACTION".equals(action)||"QUEUE_INSPIRATION".equals(action)){handleQueue(c,"QUEUE_INSPIRATION".equals(action)?"inspiration":"action",intent.getLongExtra("slot",0));return;}
            long id=intent.getLongExtra("id",-1);if(id<=0)return;
            if("EXECUTE".equals(action)){executeCapsule(c,id);return;}
            if("COMPLETE".equals(action)){completeCapsule(c,id);return;}
            if("LATER".equals(action)){postponeUntilTomorrow(c,id);return;}
            if("SHELVE".equals(action)){cancelNotification(c,id);return;}
            if(!"SHOW".equals(action))return;
            try(Store db=new Store(c)){
                Store.Capsule x=db.get(id);
                if(x==null||!"pending".equals(x.status)||!enabled(c,x.kind)){cancel(c,id);return;}
                if(!x.firstPending){cancelAlarm(c,id);scheduleQueues(c,db);return;}
                long now=System.currentTimeMillis(),allowed=nextAllowed(c,Math.max(now,x.nextDue));
                if(allowed>now){armManual(c,id,allowed);return;}
                if(!canNotify(c)){cancelAlarm(c,id);return;}
                deliver(c,db,x,now,false);scheduleQueues(c,db);
            }
        }catch(RuntimeException error){android.util.Log.e("CapsuleReminder","Unable to handle reminder",error);safeReplan(c);}
    }
}
