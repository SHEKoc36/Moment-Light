package io.github.shekoc36.momentlight;

import android.app.Activity;
import android.app.Instrumentation;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.content.SharedPreferences;
import android.database.DatabaseErrorHandler;
import android.database.sqlite.SQLiteDatabase;
import android.os.Bundle;
import java.io.File;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.TimeZone;
import java.util.UUID;

/** Global reminder tests are restricted to the independent test app, never the user's app. */
public final class ReminderPolicyTestRunner extends Instrumentation {
    private IsolatedContext context;
    private int checks;
    private Throwable failure;
    private final List<Long> fixtures=new ArrayList<>();
    private final TimeZone zone=TimeZone.getTimeZone("Asia/Shanghai");
    @Override public void onCreate(Bundle args){super.onCreate(args);start();}
    @Override public void onStart(){
        runOnMainSync(()->{
            TimeZone previous=TimeZone.getDefault();
            try{
                TimeZone.setDefault(zone);
                require("io.github.shekoc36.momentlight.tests".equals(getTargetContext().getPackageName()),"global queue checks only run inside the standalone test package");
                context=new IsolatedContext(getTargetContext());
                checks+=ReminderPolicyChecks.run();
                storageChecks();
                resetStorage();
                queueChecks();
                resetStorage();
                quotaChecks();
                resetStorage();
                editChecks();
                resetStorage();
                directCompletionChecks();
                resetStorage();
                migrationChecks();
            }catch(Throwable error){failure=error;}
            finally{
                if(context!=null)try{
                    FeaturePrefs.setRemindersEnabled(context,false);
                    ReminderReceiver.reschedulePending(context);
                    for(long id:fixtures)ReminderReceiver.cancel(context,id);
                    context.cleanup();
                }catch(Throwable error){if(failure==null)failure=error;else failure.addSuppressed(error);}
                TimeZone.setDefault(previous);
            }
        });
        Bundle result=new Bundle();
        if(failure==null){result.putString("stream","\nPASS: "+checks+" reminder policy/state checks; standalone package and isolated storage only.\n");finish(Activity.RESULT_OK,result);}
        else{StringWriter trace=new StringWriter();failure.printStackTrace(new PrintWriter(trace));result.putString("stream","\nFAIL: "+trace);finish(Activity.RESULT_CANCELED,result);}
    }
    private void storageChecks(){
        long now=at(zone,"2027-01-01T12:00:00"),due=now-86400000L;
        long first,second,manual,inspiration;
        try(Store db=new Store(context)){
            first=fixture(db,"first action","随机掉落",due);
            second=fixture(db,"second action","随机掉落",due);
            manual=fixture(db,"manual action","明晚",due);
            inspiration=fixture(db,"inspiration","随机掉落",due,"inspiration");
            require("action".equals(db.get(first).kind),"legacy add defaults to an action capsule");
            require(!db.get(first).firstPending&&db.get(manual).firstPending,"random joins queue and manual first reminder stays separate");
            require(ids(db.queueCandidates(now,"action")).contains(first)&&ids(db.queueCandidates(now,"action")).contains(second),"random action capsules are eligible together");
            require(!ids(db.queueCandidates(now,"action")).contains(manual),"manual first reminder is not consumed by random queue");
            require(!ids(db.queueCandidates(now,"action")).contains(inspiration),"action queue excludes inspiration");
            require(ids(db.queueCandidates(now,"inspiration")).equals(java.util.Arrays.asList(inspiration)),"inspiration queue has only inspiration records");
            db.recordNotified(manual,now,false,zone);
            equal(db.visitsOnDay(now,zone,"action"),0,"manual first reminder is exempt from app queue quota");
            require(!db.get(manual).firstPending&&db.get(manual).lastNotified==now,"manual notification clears first flag and records duplicate guard");
            equal(db.get(manual).due,due,"sending a reminder preserves original user date");
            require(!ids(db.queueCandidates(now,"action")).contains(manual),"manual notification cannot recur from queue on the same day");
            db.recordNotified(first,now,true,zone);
            equal(db.visitsOnDay(now,zone,"action"),1,"one queue visit counts once across all action capsules");
            equal(db.visitsOnDay(now,zone,"inspiration"),0,"action visit does not consume inspiration quota");
            equal(db.latestQueueVisit(),now,"shared cooldown records the last spontaneous visit");
            require(db.consumeSlot("action",now),"a fresh action opportunity can be consumed");
            require(!db.consumeSlot("action",now)&&!db.consumeSlot("action",now-1000),"same or older opportunity cannot be consumed twice");
            require(db.consumeSlot("inspiration",now),"opportunity bookkeeping is independent for inspiration");
            require(!ids(db.queueCandidates(now,"action")).contains(first),"same capsule cannot repeat on same local day");
            require(ids(db.queueCandidates(now,"action")).get(0)==second,"an unseen capsule is prioritized over visited capsules");
            equal(db.visitsOnDay(at(zone,"2027-01-02T00:00:00"),zone,"action"),0,"queue quota resets at local midnight");
        }
        try(Store db=new Store(context)){
            equal(db.get(first).lastNotified,now,"notification timestamp survives database reopen");
            equal(db.get(first).notifyCount,1,"notification count survives database reopen");
            equal(db.visitsOnDay(now,zone,"action"),1,"daily quota survives database reopen/reboot");
            equal(db.lastSlot("action"),now,"consumed opportunity survives database reopen/reboot");
            require(!db.consumeSlot("action",now),"reboot cannot replay an already consumed opportunity");
            require(!ids(db.queueCandidates(now,"action")).contains(first),"reopen does not bypass same-day guard");
        }
        require(ReminderReceiver.execute(context,first)&&ReminderReceiver.resume(context,first),"visited action can enter and leave doing");
        try(Store db=new Store(context)){
            require(db.get(first).lastNotified==now&&db.visitsOnDay(now,zone,"action")==1,"resume preserves same-day delivery history and quota");
            require(!ids(db.queueCandidates(now,"action")).contains(first),"resuming cannot bypass same-day duplicate protection");
        }
        require(ReminderReceiver.execute(context,second),"action enters doing state");
        try(Store db=new Store(context)){
            require("doing".equals(db.get(second).status),"executing keeps record in doing state");
            require(!ids(db.queueCandidates(now,"action")).contains(second),"doing capsule leaves normal revisit queue");
        }
        require(ReminderReceiver.resume(context,second),"doing action can return to pending");
        try(Store db=new Store(context)){require("pending".equals(db.get(second).status),"resume restores pending state");}
        require(ReminderReceiver.execute(context,second),"resumed capsule can enter doing again");
        require(ReminderReceiver.complete(context,second),"user can explicitly complete a doing capsule");
        try(Store db=new Store(context)){require("done".equals(db.get(second).status),"completion is persisted");require(!ids(db.queueCandidates(now,"action")).contains(second),"done action is not revisited");}
        require(!ReminderReceiver.execute(context,inspiration),"inspiration cannot be marked as executing");
        require(!ReminderReceiver.complete(context,inspiration),"inspiration cannot be marked completed");
        require(!ReminderReceiver.resume(context,inspiration),"inspiration cannot enter action recovery workflow");
        try(Store db=new Store(context)){require("pending".equals(db.get(inspiration).status),"inspiration survives invalid action transitions unchanged");}
        require(ReminderReceiver.deleteCapsules(context,new long[]{first,second})==2,"batch removal deletes exactly selected action IDs");
        try(Store db=new Store(context)){
            require(db.get(inspiration)!=null&&db.get(manual)!=null,"batch deletion leaves other kinds and unselected actions intact");
            equal(db.visitsOnDay(now,zone,"action"),1,"deleting an already visited capsule does not refund daily quota");
        }
    }
    private void editChecks(){
        long now=System.currentTimeMillis(),originalDue=now+3600000L,changedDue=now+7200000L;
        long action,idea,created;
        try(Store db=new Store(context)){
            action=fixture(db,"to edit","明晚",originalDue);
            idea=fixture(db,"a saved thought","随机掉落",originalDue,"inspiration");
            created=db.get(action).created;
        }
        ReminderReceiver.schedule(context,action,originalDue);
        require(ReminderReceiver.editCapsule(context,action,"new words","电影",null,0),"content edit succeeds");
        try(Store db=new Store(context)){
            Store.Capsule row=db.get(action);
            equal(row.created,created,"editing retains the original recorded timestamp");
            equal(row.nextDue,originalDue,"content-only edit retains the appointment");
            require(row.firstPending&&"电影".equals(row.category)&&"new words".equals(row.body),"content and category update in place");
        }
        require(ReminderReceiver.editCapsule(context,action,"new words","电影","自选日期",changedDue),"rescheduling an existing capsule succeeds");
        // Simulate an old broadcast already queued for delivery while the edit was saved.
        new ReminderReceiver().onReceive(context,new Intent(context,ReminderReceiver.class).setAction("SHOW").putExtra("id",action));
        try(Store db=new Store(context)){
            Store.Capsule row=db.get(action);
            equal(row.nextDue,changedDue,"stale broadcast still sees the new scheduled time");
            require(row.firstPending&&row.lastNotified==0,"stale broadcast does not deliver the new appointment early");
        }
        require(ReminderReceiver.editCapsule(context,action,"new words","电影","随机掉落",0),"the time can return to the random queue");
        require(legacyAlarm(action)==null,"switching to random removes the old individual alarm");
        try(Store db=new Store(context)){
            require(!db.get(action).firstPending&&db.hasQueued("action"),"random edit enters the action queue");
        }
        require(ReminderReceiver.executeCapsule(context,action),"edited action can move into progress");
        require(!ReminderReceiver.editCapsule(context,action,"unexpected","电影","自选日期",changedDue),"time edits cannot reopen a running action");
        require(ReminderReceiver.editCapsule(context,action,"in progress","电影",null,0),"running action remains editable");
        require(ReminderReceiver.completeCapsule(context,action),"action can be completed");
        require(ReminderReceiver.editCapsule(context,action,"completed","电影",null,0),"completed action remains editable");
        require(ReminderReceiver.editCapsule(context,idea,"a better thought","点子","自选日期",changedDue),"inspiration can also be edited and rescheduled");
        try(Store db=new Store(context)){
            require("done".equals(db.get(action).status),"content edit keeps the completed status");
            require("inspiration".equals(db.get(idea).kind)&&db.get(idea).firstPending,"inspiration edit keeps its own kind and appointment");
        }
        require(!ReminderReceiver.editCapsule(context,Long.MAX_VALUE,"missing","其他",null,0),"missing capsules cannot be silently recreated");
    }

    private void directCompletionChecks(){
        long now=System.currentTimeMillis();
        long due=now+3600000L,id,other;
        try(Store db=new Store(context)){
            id=fixture(db,"already done in real life","明晚",due);
            other=fixture(db,"leave this one alone","随机掉落",due);
            require("pending".equals(db.get(id).status),"direct completion starts from pending");
        }
        ReminderReceiver.schedule(context,id,due);
        require(ReminderReceiver.completeCapsule(context,id),"pending action completes without entering progress");
        require(legacyAlarm(id)==null,"completion removes the old appointment alarm");
        new ReminderReceiver().onReceive(context,new Intent(context,ReminderReceiver.class).setAction("SHOW").putExtra("id",id));
        try(Store db=new Store(context)){
            Store.Capsule completed=db.get(id);
            require("done".equals(completed.status)&&!completed.firstPending,"completed capsule no longer has a pending appointment");
            equal(completed.lastNotified,0,"old appointment cannot remind after direct completion");
            require("pending".equals(db.get(other).status),"other actions are unaffected");
            require(!ids(db.queueCandidates(now+60000L,"action")).contains(id),"directly completed capsule cannot enter the revisit queue");
        }
        require(!ReminderReceiver.completeCapsule(context,id),"a second completion is harmless");
    }

    private void queueChecks(){
        long midnight=at(zone,"2027-02-01T00:00:00");
        ReminderPrefs.save(context,false,22*60,8*60);
        ReminderFrequency.setInspirationEnabled(context,true);
        ReminderFrequency.save(context,"action","low");
        ReminderFrequency.save(context,"inspiration","low");
        long a,b,c,i,manual,inspirationManual;
        try(Store db=new Store(context)){
            a=fixture(db,"queue a","随机掉落",midnight-86400000L);
            b=fixture(db,"queue b","随机掉落",midnight-86400000L);
            c=fixture(db,"queue c","随机掉落",midnight-86400000L);
            i=fixture(db,"queue inspiration","随机掉落",midnight-86400000L,"inspiration");
            manual=fixture(db,"quota-exempt manual","明晚",midnight);
            long first=ReminderReceiver.nextQueueTime(context,db,"action",midnight);
            require(first>midnight&&ReminderPolicy.sameDay(first,midnight,zone),"low mode plans an opportunity in the current local day");
            equal(ReminderReceiver.nextQueueTime(context,db,"action",midnight),first,"replanning same state is stable");
            long missed=ReminderReceiver.nextQueueTime(context,db,"action",midnight+23*3600000L);
            require(missed>midnight&&!ReminderPolicy.sameDay(missed,midnight,zone),"restoring after all daily opportunities passed does not immediately catch up");
            db.recordNotified(a,first,true,zone);
            long next=ReminderReceiver.nextQueueTime(context,db,"action",first+1);
            require(next>first&&!ReminderPolicy.sameDay(first,next,zone),"daily action quota is shared: another ready capsule waits for a later day");
            db.recordNotified(manual,first+1000,false,zone);
            equal(db.visitsOnDay(first,zone,"action"),1,"manual first reminder remains exempt when the queue's quota is full");
            long inspirationNext=ReminderReceiver.nextQueueTime(context,db,"inspiration",first+1001);
            require(inspirationNext>=first+2*3600000L,"separate inspiration queue respects shared two-hour quiet spacing");
            equal(db.visitsOnDay(first,zone,"inspiration"),0,"inspiration still retains its own daily allowance");
            ReminderFrequency.save(context,"action","medium");
            require(ReminderFrequency.mode(context,"inspiration").equals("low"),"changing action frequency leaves inspiration frequency unchanged");
            ReminderFrequency.save(context,"action","high");
            long highNext=ReminderReceiver.nextQueueTime(context,db,"action",first+1001);
            require(highNext>=first+2*3600000L,"raising frequency cannot create a notification burst");
            ReminderFrequency.setInspirationEnabled(context,false);
            equal(ReminderReceiver.nextQueueTime(context,db,"inspiration",midnight),0,"inspiration switch removes only inspiration opportunities");
            require(ReminderReceiver.nextQueueTime(context,db,"action",midnight)>0,"inspiration switch leaves action queue active");
            require(db.get(manual)!=null&&"pending".equals(db.get(manual).status),"inspiration switch leaves manual action untouched");
            FeaturePrefs.setRemindersEnabled(context,false);
            equal(ReminderReceiver.nextQueueTime(context,db,"action",midnight),0,"global reminder switch stops action queue");
            equal(ReminderReceiver.nextQueueTime(context,db,"inspiration",midnight),0,"global reminder switch stops inspiration queue");
            FeaturePrefs.setRemindersEnabled(context,true);ReminderFrequency.setInspirationEnabled(context,true);
        }
        // Alarm integration uses actual future dates, independently of the fixed-clock planning cases.
        resetStorage();ReminderFrequency.setInspirationEnabled(context,true);
        long actualDue=System.currentTimeMillis()+86400000L;
        try(Store db=new Store(context)){
            a=fixture(db,"alarm action a","随机掉落",actualDue);
            b=fixture(db,"alarm action b","随机掉落",actualDue);
            c=fixture(db,"alarm action c","随机掉落",actualDue);
            i=fixture(db,"alarm inspiration","随机掉落",actualDue,"inspiration");
            manual=fixture(db,"alarm manual","明晚",actualDue);
            inspirationManual=fixture(db,"alarm inspiration manual","明晚",actualDue,"inspiration");
        }
        ReminderReceiver.reschedulePending(context);
        NotificationManager notifications=context.getSystemService(NotificationManager.class);
        NotificationChannel channel=notifications.getNotificationChannel(ReminderReceiver.CHANNEL);
        boolean canNotify=notifications.areNotificationsEnabled()&&(channel==null||channel.getImportance()!=NotificationManager.IMPORTANCE_NONE);
        require((queueAlarm("action")!=null)==canNotify&&(queueAlarm("inspiration")!=null)==canNotify,"each queue alarm is present exactly when Android permits notifications");
        require(legacyAlarm(a)==null&&legacyAlarm(b)==null&&legacyAlarm(c)==null,"random capsules do not each receive an alarm");
        require((legacyAlarm(manual)!=null)==canNotify&&(legacyAlarm(inspirationManual)!=null)==canNotify,"manual first alarms follow notification permission without affecting state");
        ReminderFrequency.setInspirationEnabled(context,false);ReminderReceiver.reschedulePending(context);
        require(queueAlarm("inspiration")==null&&legacyAlarm(inspirationManual)==null,"inspiration switch cancels inspiration queue and its manual first reminder");
        require((queueAlarm("action")!=null)==canNotify&&(legacyAlarm(manual)!=null)==canNotify,"inspiration switch leaves permitted action alarms intact");
        ReminderFrequency.setInspirationEnabled(context,true);ReminderReceiver.reschedulePending(context);
        require((queueAlarm("inspiration")!=null)==canNotify&&(legacyAlarm(inspirationManual)!=null)==canNotify,"reenabling inspiration restores its permitted pending opportunities");
        String before=snapshot();
        new BootReceiver().onReceive(context,new Intent(Intent.ACTION_BOOT_COMPLETED));
        new BootReceiver().onReceive(context,new Intent(Intent.ACTION_MY_PACKAGE_REPLACED));
        require(before.equals(snapshot()),"reboot/package restore rebuilds alarms without delivering or changing records");
        ReminderPrefs.save(context,true,18*60,23*60);
        try(Store db=new Store(context)){
            long future=at(zone,"2027-02-02T00:00:00");
            long next=ReminderReceiver.nextQueueTime(context,db,"action",future);
            require(next==0||(next>future&&QuietHours.nextAllowed(next,true,18*60,23*60,zone)==next),"fully covered daily opportunities stay suppressed rather than being pushed outside the opportunity window");
            ReminderPrefs.save(context,true,18*60,8*60);
            next=ReminderReceiver.nextQueueTime(context,db,"action",future);
            require(next==0||(next>future&&QuietHours.nextAllowed(next,true,18*60,8*60,zone)==next),"overnight quiet never forces an out-of-window queue notification");
            ReminderPrefs.save(context,true,12*60,14*60);
            next=ReminderReceiver.nextQueueTime(context,db,"action",future);
            require(next>future&&QuietHours.nextAllowed(next,true,12*60,14*60,zone)==next,"partial quiet interval keeps an available evening opportunity");
        }
        FeaturePrefs.setRemindersEnabled(context,false);ReminderReceiver.reschedulePending(context);
        require(queueAlarm("action")==null&&queueAlarm("inspiration")==null,"global switch cancels both queue alarms");
        require(legacyAlarm(manual)==null,"global switch also cancels explicit first reminders");
    }
    private void migrationChecks(){
        long due=System.currentTimeMillis()+60*86400000L,past=System.currentTimeMillis()-3*86400000L;
        try(SQLiteDatabase old=context.openOrCreateDatabase("capsules.db",Context.MODE_PRIVATE,null)){
            old.execSQL("CREATE TABLE categories(id INTEGER PRIMARY KEY AUTOINCREMENT,name TEXT NOT NULL UNIQUE)");
            old.execSQL("CREATE TABLE capsules(id INTEGER PRIMARY KEY AUTOINCREMENT,body TEXT NOT NULL,category TEXT NOT NULL,schedule TEXT NOT NULL,created INTEGER NOT NULL,due INTEGER NOT NULL,status TEXT NOT NULL DEFAULT 'pending')");
            old.execSQL("INSERT INTO categories(name) VALUES('其他')");
            old.execSQL("INSERT INTO capsules(id,body,category,schedule,created,due,status) VALUES(1,'old random','其他','随机掉落',1,?,'pending')",new Object[]{due});
            old.execSQL("INSERT INTO capsules(id,body,category,schedule,created,due,status) VALUES(2,'old manual','其他','明晚',1,?,'pending')",new Object[]{due});
            old.execSQL("INSERT INTO capsules(id,body,category,schedule,created,due,status) VALUES(3,'old done','其他','明晚',1,?,'done')",new Object[]{due});
            old.execSQL("INSERT INTO capsules(id,body,category,schedule,created,due,status) VALUES(4,'old overdue manual','其他','明晚',1,?,'pending')",new Object[]{past});
            old.setVersion(2);
        }
        try(Store upgraded=new Store(context)){
            require("action".equals(upgraded.get(1).kind)&&"action".equals(upgraded.get(2).kind),"existing records migrate to action kind");
            require("old random".equals(upgraded.get(1).body)&&upgraded.get(1).due==due,"migration preserves content and user-selected due date");
            require(!upgraded.get(1).firstPending&&upgraded.get(2).firstPending,"migration separates old random and explicit first reminders");
            require("done".equals(upgraded.get(3).status),"migration does not reopen completed capsules");
            require(!upgraded.get(4).firstPending&&upgraded.get(4).due==past,"overdue legacy manual reminder joins queue without immediately replaying every old capsule");
        }
    }
    private void quotaChecks(){
        ReminderPrefs.save(context,false,22*60,8*60);
        ReminderFrequency.setInspirationEnabled(context,true);
        for(String kind:new String[]{"action","inspiration"})for(int index=0;index<3;index++){
            String mode=new String[]{"low","medium","high"}[index];
            int limit=index+1;
            ReminderFrequency.save(context,kind,mode);
            long day=at(zone,"2028-01-0"+(index+1+("inspiration".equals(kind)?3:0))+"T00:00:00");
            try(Store db=new Store(context)){
                for(int visit=0;visit<limit;visit++){
                    long id=fixture(db,kind+" "+mode+" visit "+visit,"随机掉落",day-86400000L,kind);
                    db.recordNotified(id,day+(8+visit*2)*3600000L,true,zone);
                }
                long waiting=fixture(db,kind+" "+mode+" waiting","随机掉落",day-86400000L,kind);
                equal(db.visitsOnDay(day+15*3600000L,zone,kind),limit,kind+" "+mode+" quota totals visits across different capsules");
                long next=ReminderReceiver.nextQueueTime(context,db,kind,day+15*3600000L);
                require(next>day&&!ReminderPolicy.sameDay(day,next,zone),kind+" "+mode+" cannot give each waiting capsule a separate daily allowance");
                require(ids(db.queueCandidates(day+15*3600000L,kind)).contains(waiting),"quota postponement preserves the waiting capsule");
            }
        }
    }
    private long fixture(Store db,String body,String schedule,long due){long id=db.add("Reminder policy QA: "+body,"其他",schedule,due);require(id>0,"fixture inserted");fixtures.add(id);return id;}
    private long fixture(Store db,String body,String schedule,long due,String kind){long id=db.add("Reminder policy QA: "+body,"其他",schedule,due,kind);require(id>0,"kind fixture inserted");fixtures.add(id);return id;}
    private static List<Long> ids(List<Store.Capsule> capsules){List<Long> out=new ArrayList<>();for(Store.Capsule capsule:capsules)out.add(capsule.id);return out;}
    private PendingIntent queueAlarm(String kind){boolean inspiration="inspiration".equals(kind);return PendingIntent.getBroadcast(context,inspiration?-202:-201,new Intent(context,ReminderReceiver.class).setAction(inspiration?"QUEUE_INSPIRATION":"QUEUE_ACTION"),PendingIntent.FLAG_NO_CREATE|PendingIntent.FLAG_IMMUTABLE);}
    private PendingIntent legacyAlarm(long id){return PendingIntent.getBroadcast(context,(int)id,new Intent(context,ReminderReceiver.class).setAction("SHOW"),PendingIntent.FLAG_NO_CREATE|PendingIntent.FLAG_IMMUTABLE);}
    private String snapshot(){StringBuilder result=new StringBuilder();try(Store db=new Store(context);android.database.Cursor rows=db.getReadableDatabase().rawQuery("SELECT * FROM capsules ORDER BY id",null)){while(rows.moveToNext())for(int col=0;col<rows.getColumnCount();col++)result.append(rows.getString(col)).append('|');}return result.toString();}
    private void resetStorage(){FeaturePrefs.setRemindersEnabled(context,false);ReminderReceiver.reschedulePending(context);for(long id:fixtures)ReminderReceiver.cancel(context,id);context.cleanup();fixtures.clear();context=new IsolatedContext(getTargetContext());}
    private static long at(TimeZone zone,String local){return LocalDateTime.parse(local).atZone(zone.toZoneId()).toInstant().toEpochMilli();}
    private void require(boolean condition,String message){if(!condition)throw new AssertionError(message);checks++;}
    private void equal(long actual,long expected,String message){require(actual==expected,message+" (actual="+actual+", expected="+expected+")");}
    private static final class IsolatedContext extends ContextWrapper {
        private final String prefix="capsule_policy_qa_"+UUID.randomUUID().toString().replace("-","");
        private final Set<String> preferences=new LinkedHashSet<>(),databases=new LinkedHashSet<>();
        IsolatedContext(Context base){super(base);}
        @Override public Context getApplicationContext(){return this;}
        @Override public SharedPreferences getSharedPreferences(String name,int mode){String isolated=prefix+"_"+name;preferences.add(isolated);return getBaseContext().getSharedPreferences(isolated,mode);}
        @Override public File getDatabasePath(String name){return getBaseContext().getDatabasePath(databaseName(name));}
        @Override public SQLiteDatabase openOrCreateDatabase(String name,int mode,SQLiteDatabase.CursorFactory factory){return getBaseContext().openOrCreateDatabase(databaseName(name),mode,factory);}
        @Override public SQLiteDatabase openOrCreateDatabase(String name,int mode,SQLiteDatabase.CursorFactory factory,DatabaseErrorHandler handler){return getBaseContext().openOrCreateDatabase(databaseName(name),mode,factory,handler);}
        @Override public boolean deleteDatabase(String name){return getBaseContext().deleteDatabase(databaseName(name));}
        private String databaseName(String name){if(name.contains("/")||name.contains("\\"))throw new IllegalArgumentException("Only relative database names allowed in QA");String isolated=prefix+"_"+name;databases.add(isolated);return isolated;}
        void cleanup(){for(String name:preferences){getBaseContext().getSharedPreferences(name,Context.MODE_PRIVATE).edit().clear().commit();getBaseContext().deleteSharedPreferences(name);}for(String name:databases)getBaseContext().deleteDatabase(name);}
    }
}
