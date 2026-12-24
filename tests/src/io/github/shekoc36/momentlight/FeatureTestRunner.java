package io.github.shekoc36.momentlight;

import android.app.Activity;
import android.app.Instrumentation;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.database.DatabaseErrorHandler;
import android.database.sqlite.SQLiteDatabase;
import android.os.Bundle;
import android.service.notification.StatusBarNotification;
import java.io.File;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.TimeZone;
import java.util.UUID;

/** No user preferences or database are used: all app storage is namespaced by this runner. */
public final class FeatureTestRunner extends Instrumentation {
    private IsolatedContext context;
    private final List<Long> fixtureIds=new ArrayList<>();
    private int checks;
    private Throwable failure;

    @Override public void onCreate(Bundle args){super.onCreate(args);start();}
    @Override public void onStart(){
        context=new IsolatedContext(getTargetContext());
        runOnMainSync(()->{
            try{quietChecks();presetChecks();themeChecks();holidayChecks();scheduleChecks();featureChecks();}
            catch(Throwable error){failure=error;}
            finally{
                try{for(long id:fixtureIds)ReminderReceiver.cancel(context,id);context.cleanup();}
                catch(Throwable error){if(failure==null)failure=error;else failure.addSuppressed(error);}
            }
        });
        Bundle result=new Bundle();
        if(failure==null){result.putString("stream","\nPASS: "+checks+" feature checks; isolated storage and fixture reminders cleaned.\n");finish(Activity.RESULT_OK,result);}
        else{StringWriter trace=new StringWriter();failure.printStackTrace(new PrintWriter(trace));result.putString("stream","\nFAIL: "+trace);finish(Activity.RESULT_CANCELED,result);}
    }

    private void quietChecks(){
        TimeZone zone=TimeZone.getTimeZone("Asia/Shanghai");
        long noon=at(zone,2026,11,6,12,30),end=at(zone,2026,11,6,14,0);
        equal(QuietHours.nextAllowed(noon,false,12*60,14*60,zone),noon,"disabled quiet interval leaves time intact");
        equal(QuietHours.nextAllowed(noon,true,12*60,14*60,zone),end,"same-day quiet interval postpones to end");
        equal(QuietHours.nextAllowed(at(zone,2026,11,6,12,0),true,12*60,14*60,zone),end,"same-day start inclusive");
        equal(QuietHours.nextAllowed(end,true,12*60,14*60,zone),end,"same-day end exclusive");
        long before=at(zone,2026,11,6,11,59);equal(QuietHours.nextAllowed(before,true,12*60,14*60,zone),before,"before same-day interval unchanged");
        long night=at(zone,2026,12,31,22,0),morning=at(zone,2027,1,1,8,0);
        equal(QuietHours.nextAllowed(night,true,22*60,8*60,zone),morning,"overnight interval crosses year");
        equal(QuietHours.nextAllowed(at(zone,2027,1,1,7,59),true,22*60,8*60,zone),morning,"overnight morning postponed");
        equal(QuietHours.nextAllowed(morning,true,22*60,8*60,zone),morning,"overnight end exclusive");
        equal(QuietHours.nextAllowed(noon,true,22*60,8*60,zone),noon,"outside overnight interval unchanged");
        equal(QuietHours.nextAllowed(noon,true,0,0,zone),noon,"equal bounds cannot create permanent suppression");
        reject(()->QuietHours.nextAllowed(noon,true,-1,8*60,zone),"invalid quiet bounds rejected");
        require(!ReminderPrefs.enabled(context),"app quiet is disabled by default");
        ReminderPrefs.save(context,true,23*60,7*60+30);
        require(ReminderPrefs.enabled(context)&&ReminderPrefs.startMinute(context)==1380&&ReminderPrefs.endMinute(context)==450,"quiet preference persistence");
        reject(()->ReminderPrefs.save(context,true,600,600),"enabled zero-length interval rejected");
        ReminderPrefs.save(context,false,22*60,8*60);
    }

    private void presetChecks(){
        require(TimePresets.list(context).isEmpty(),"time presets initially empty in isolated storage");
        long now=local(2026,11,6,10,15);
        TimePresets.Preset p=TimePresets.add(context,"稍后散步",2,1);
        require(TimePresets.list(context).size()==1&&TimePresets.find(context,p.id)!=null,"custom time survives a fresh read");
        equal(TimePresets.find(context,p.id).dueFrom(now),now+2*3600000L,"hour shortcut computes expected due time");
        equal(TimePresets.dueFrom(15,0,now),now+15*60000L,"minute shortcut computes expected due time");
        Calendar days=Calendar.getInstance();days.setTimeInMillis(now);days.add(Calendar.DAY_OF_YEAR,2);
        equal(TimePresets.dueFrom(2,2,now),days.getTimeInMillis(),"day shortcut adds local calendar days");
        reject(()->TimePresets.add(context,"稍后散步",3,1),"duplicate custom label rejected");
        reject(()->TimePresets.add(context,Schedule.OPTIONS[0],1,1),"built-in label cannot be duplicated");
        reject(()->TimePresets.add(context,"   ",1,1),"blank label rejected");
        reject(()->TimePresets.add(context,"太久",366,2),"interval longer than 365 days rejected");
        reject(()->TimePresets.add(context,"零",0,0),"zero duration rejected");
        require(TimePresets.remove(context,p.id),"time shortcut removed");
        require(TimePresets.find(context,p.id)==null&&TimePresets.list(context).isEmpty(),"removed shortcut stays absent");
        require(!TimePresets.remove(context,p.id),"repeated removal is harmless");
        equal(TimePresets.dueFrom(p.amount,p.unit,now),now+7200000L,"draft snapshot remains computable after shortcut removal");
    }

    private void themeChecks(){
        Context day=context.withNight(false),night=context.withNight(true);
        ThemePrefs.set(context,"dark");require(Ui.dark(day)&&Ui.dark(night),"manual dark overrides system");
        ThemePrefs.set(context,"light");require(!Ui.dark(day)&&!Ui.dark(night),"manual light overrides system");
        ThemePrefs.set(context,"system");require(!Ui.dark(day)&&Ui.dark(night),"system theme follows each configuration");
        require("system".equals(ThemePrefs.mode(context)),"theme mode persists in isolated preferences");
        reject(()->ThemePrefs.set(context,"unknown"),"unknown theme mode rejected");
    }

    private void holidayChecks(){
        long begin=Instant.parse("2027-01-01T00:00:00Z").toEpochMilli(),end=Instant.parse("2027-01-02T00:00:00Z").toEpochMilli();
        for(String name:new String[]{"America/Los_Angeles","Asia/Shanghai"}){
            ZoneId zone=ZoneId.of(name);HolidayCalendar.Event event=HolidayCalendar.normalize("元旦",begin,end,true,zone);
            require(Instant.ofEpochMilli(event.start).atZone(zone).toLocalDate().equals(LocalDate.of(2027,1,1)),"all-day UTC date preserved in "+name);
            require(Instant.ofEpochMilli(event.end).atZone(zone).toLocalDate().equals(LocalDate.of(2027,1,2)),"all-day exclusive end preserved in "+name);
        }
        require(HolidayCalendar.isHoliday("国庆节","日历"),"known holiday recognized");
        require(HolidayCalendar.isHoliday("休","中国节假日"),"holiday calendar short rest label recognized");
        require(!HolidayCalendar.isHoliday("春节补班","节假日"),"make-up working day excluded");
        require(!HolidayCalendar.isHoliday("调休上班","节假日"),"working adjustment excluded");
        require(!HolidayCalendar.isHoliday("工作会议","Holiday"),"ordinary event in holiday calendar is not assumed a break");
        List<HolidayCalendar.Event> merged=HolidayCalendar.mergeEvents(Arrays.asList(
            new HolidayCalendar.Event("元旦",100,200),new HolidayCalendar.Event("元旦",100,200),
            new HolidayCalendar.Event("元旦假期",200,300),new HolidayCalendar.Event("另一假期",400,500)));
        require(merged.size()==2&&merged.get(0).start==100&&merged.get(0).end==300,"duplicate and consecutive holiday events merge");
        FeaturePrefs.setCalendarEnabled(context,false);require(HolidayCalendar.upcoming(context).isEmpty(),"calendar switch off returns no holiday data");
        FeaturePrefs.setCalendarEnabled(context,true);require(FeaturePrefs.calendarEnabled(context),"calendar switch state persists independently of permission");
    }

    private void scheduleChecks(){
        long now=local(2026,12,25,12,0),holiday=local(2027,1,1,0,0);
        equal(Schedule.dueAt(5,0,holiday,now),local(2026,12,30,18,0),"holiday-before shortcut crosses year by two days");
        equal(Schedule.dueAt(4,0,holiday,now),local(2027,1,1,18,0),"holiday shortcut selects the holiday itself");
        equal(Schedule.dueAt(0,0,0,now),local(2026,12,26,20,0),"existing tomorrow-evening index preserved");
        equal(Schedule.dueAt(7,0,0,now),local(2026,12,26,9,0),"tomorrow-morning choice");
        equal(Schedule.dueAt(8,0,0,now),now+3600000L,"one-hour choice");
        equal(Schedule.dueAt(3,0,holiday,now),local(2027,1,1,18,0),"explicit date retains the selected day");
        require("节假日".equals(Schedule.OPTIONS[4])&&"节假日前".equals(Schedule.OPTIONS[5]),"holiday labels and indices stable");
    }

    private void featureChecks(){
        require(FeaturePrefs.remindersEnabled(context),"reminders enabled by default");
        long id;
        try(Store db=new Store(context)){
            // High IDs isolate AlarmManager/PendingIntent and NotificationManager from real capsules.
            db.getWritableDatabase().execSQL("INSERT INTO capsules(id,body,category,schedule,created,due,status) VALUES(1600000000,'QA sequence seed','其他','QA',0,0,'done')");
            db.deleteCapsule(1600000000L);
            id=db.add("isolated feature QA","其他","QA",System.currentTimeMillis()+86400000L);fixtureIds.add(id);
        }
        require(id>1600000000L&&id<1700000000L,"fixture request code stays in isolated high range");
        ReminderPrefs.save(context,false,22*60,8*60);
        ReminderReceiver.schedule(context,id,System.currentTimeMillis()+86400000L);
        require(alarm(id)!=null,"enabled reminder produces alarm token");
        FeaturePrefs.setRemindersEnabled(context,false);ReminderReceiver.reschedulePending(context);
        require(alarm(id)==null,"turning reminders off cancels existing alarm");
        ReminderReceiver.schedule(context,id,System.currentTimeMillis()+86400000L);
        require(alarm(id)==null,"scheduling while disabled does not create alarm");
        new ReminderReceiver().onReceive(context,new Intent(context,ReminderReceiver.class).setAction("SHOW").putExtra("id",id));
        require(alarm(id)==null&&!hasReminder(id),"SHOW while disabled creates neither alarm nor notification");
        try(Store db=new Store(context)){require(db.get(id)!=null&&"pending".equals(db.get(id).status),"disabled reminder preserves pending record");}
        FeaturePrefs.setRemindersEnabled(context,true);ReminderReceiver.reschedulePending(context);
        require(alarm(id)!=null,"enabling reminders restores pending alarm");
        long now=System.currentTimeMillis();Calendar clock=Calendar.getInstance();clock.setTimeInMillis(now);int minute=clock.get(Calendar.HOUR_OF_DAY)*60+clock.get(Calendar.MINUTE);
        ReminderPrefs.save(context,true,(minute+1439)%1440,(minute+2)%1440);
        new ReminderReceiver().onReceive(context,new Intent(context,ReminderReceiver.class).setAction("SHOW").putExtra("id",id));
        require(alarm(id)!=null&&!hasReminder(id),"SHOW inside app quiet is deferred without notification");
        try(Store db=new Store(context)){require(db.get(id)!=null&&"pending".equals(db.get(id).status),"quiet deferral never completes the record");}
    }

    private PendingIntent alarm(long id){return PendingIntent.getBroadcast(context,(int)id,new Intent(context,ReminderReceiver.class).setAction("SHOW"),PendingIntent.FLAG_NO_CREATE|PendingIntent.FLAG_IMMUTABLE);}
    private boolean hasReminder(long id){for(StatusBarNotification n:context.getSystemService(NotificationManager.class).getActiveNotifications())if(n.getId()==(int)id&&ReminderReceiver.NOTIFICATION_TAG.equals(n.getTag()))return true;return false;}
    private long local(int year,int month,int day,int hour,int minute){return at(TimeZone.getDefault(),year,month,day,hour,minute);}
    private long at(TimeZone zone,int year,int month,int day,int hour,int minute){Calendar c=Calendar.getInstance(zone);c.clear();c.set(year,month-1,day,hour,minute,0);return c.getTimeInMillis();}
    private void require(boolean yes,String message){if(!yes)throw new AssertionError(message);checks++;}
    private void equal(long value,long expected,String message){require(value==expected,message+" (actual="+value+", expected="+expected+")");}
    private void reject(Runnable action,String message){boolean rejected=false;try{action.run();}catch(IllegalArgumentException expected){rejected=true;}require(rejected,message);}

    private static final class IsolatedContext extends ContextWrapper {
        private final String prefix="capsule_feature_qa_"+UUID.randomUUID().toString().replace("-","");
        private final Set<String> preferences=new LinkedHashSet<>(),databases=new LinkedHashSet<>();
        IsolatedContext(Context base){super(base);}
        @Override public Context getApplicationContext(){return this;}
        @Override public SharedPreferences getSharedPreferences(String name,int mode){String isolated=prefix+"_"+name;preferences.add(isolated);return getBaseContext().getSharedPreferences(isolated,mode);}
        @Override public File getDatabasePath(String name){String isolated=databaseName(name);return getBaseContext().getDatabasePath(isolated);}
        @Override public SQLiteDatabase openOrCreateDatabase(String name,int mode,SQLiteDatabase.CursorFactory factory){return getBaseContext().openOrCreateDatabase(databaseName(name),mode,factory);}
        @Override public SQLiteDatabase openOrCreateDatabase(String name,int mode,SQLiteDatabase.CursorFactory factory,DatabaseErrorHandler handler){return getBaseContext().openOrCreateDatabase(databaseName(name),mode,factory,handler);}
        @Override public boolean deleteDatabase(String name){return getBaseContext().deleteDatabase(databaseName(name));}
        private String databaseName(String name){if(name.contains("/")||name.contains("\\"))throw new IllegalArgumentException("Only relative database names allowed in QA");String isolated=prefix+"_"+name;databases.add(isolated);return isolated;}
        Context withNight(boolean dark){
            Configuration config=new Configuration(getResources().getConfiguration());config.uiMode=(config.uiMode&~Configuration.UI_MODE_NIGHT_MASK)|(dark?Configuration.UI_MODE_NIGHT_YES:Configuration.UI_MODE_NIGHT_NO);
            Resources resources=getBaseContext().createConfigurationContext(config).getResources();
            return new ContextWrapper(this){@Override public Context getApplicationContext(){return this;}@Override public Resources getResources(){return resources;}};
        }
        void cleanup(){
            for(String name:preferences){getBaseContext().getSharedPreferences(name,Context.MODE_PRIVATE).edit().clear().commit();getBaseContext().deleteSharedPreferences(name);}
            for(String name:databases)getBaseContext().deleteDatabase(name);
        }
    }
}
