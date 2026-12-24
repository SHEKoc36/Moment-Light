package io.github.shekoc36.momentlight;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Comparator;
import java.util.List;
import java.util.TimeZone;

final class Store extends SQLiteOpenHelper {
    private static final String COLUMNS="id,body,category,schedule,created,due,status,kind,next_due,last_notified,notify_count,first_pending";
    Store(Context c){super(c,"capsules.db",null,5);setWriteAheadLoggingEnabled(true);}
    public void onCreate(SQLiteDatabase db){
        db.execSQL("CREATE TABLE categories(id INTEGER PRIMARY KEY AUTOINCREMENT,name TEXT NOT NULL UNIQUE)");
        db.execSQL("CREATE TABLE capsules(id INTEGER PRIMARY KEY AUTOINCREMENT,body TEXT NOT NULL,category TEXT NOT NULL,schedule TEXT NOT NULL,created INTEGER NOT NULL,due INTEGER NOT NULL,status TEXT NOT NULL DEFAULT 'pending',kind TEXT NOT NULL DEFAULT 'action',next_due INTEGER NOT NULL DEFAULT 0,last_notified INTEGER NOT NULL DEFAULT 0,notify_count INTEGER NOT NULL DEFAULT 0,first_pending INTEGER NOT NULL DEFAULT 0)");
        for(String n:new String[]{"其他","电影","音乐","游戏","兴趣","旅行","点子"})db.execSQL("INSERT INTO categories(name) VALUES(?)",new Object[]{n});
        createReminderTables(db);
        createLinkTable(db);
        createPcClock(db);
    }
    private void createReminderTables(SQLiteDatabase db){
        db.execSQL("CREATE TABLE IF NOT EXISTS reminder_history(id INTEGER PRIMARY KEY AUTOINCREMENT,capsule_id INTEGER NOT NULL,kind TEXT NOT NULL,notified INTEGER NOT NULL)");
        db.execSQL("CREATE INDEX IF NOT EXISTS reminder_history_time ON reminder_history(kind,notified)");
        db.execSQL("CREATE TABLE IF NOT EXISTS reminder_runtime(kind TEXT PRIMARY KEY,last_slot INTEGER NOT NULL DEFAULT 0)");
    }
    public void onUpgrade(SQLiteDatabase db,int oldV,int newV){
        if(oldV<2)db.execSQL("INSERT OR IGNORE INTO categories(name) VALUES('其他')");
        if(oldV<3){
            db.execSQL("ALTER TABLE capsules ADD COLUMN kind TEXT NOT NULL DEFAULT 'action'");
            db.execSQL("ALTER TABLE capsules ADD COLUMN next_due INTEGER NOT NULL DEFAULT 0");
            db.execSQL("ALTER TABLE capsules ADD COLUMN last_notified INTEGER NOT NULL DEFAULT 0");
            db.execSQL("ALTER TABLE capsules ADD COLUMN notify_count INTEGER NOT NULL DEFAULT 0");
            db.execSQL("ALTER TABLE capsules ADD COLUMN first_pending INTEGER NOT NULL DEFAULT 0");
            // Old overdue records have no delivery history: route them through gentle visits.
            db.execSQL("UPDATE capsules SET next_due=due,first_pending=CASE WHEN status='pending' AND schedule!='随机掉落' AND due>? THEN 1 ELSE 0 END",new Object[]{System.currentTimeMillis()});
            createReminderTables(db);
        }
        if(oldV<4)createLinkTable(db);
        if(oldV<5)createPcClock(db);
    }
    private void createPcClock(SQLiteDatabase db){
        db.execSQL("CREATE TABLE IF NOT EXISTS pc_clock(native_id TEXT PRIMARY KEY,modified INTEGER NOT NULL)");
        db.execSQL("INSERT OR IGNORE INTO pc_clock SELECT CAST(id AS TEXT),CAST((julianday('now')-2440587.5)*86400000 AS INTEGER) FROM capsules");
        db.execSQL("CREATE TRIGGER IF NOT EXISTS capsule_pc_insert AFTER INSERT ON capsules BEGIN INSERT OR REPLACE INTO pc_clock VALUES(CAST(NEW.id AS TEXT),CAST((julianday('now')-2440587.5)*86400000 AS INTEGER)); END");
        db.execSQL("CREATE TRIGGER IF NOT EXISTS capsule_pc_update AFTER UPDATE OF body,category,schedule,created,due,status,kind ON capsules WHEN NEW.body!=OLD.body OR NEW.category!=OLD.category OR NEW.schedule!=OLD.schedule OR NEW.created!=OLD.created OR NEW.due!=OLD.due OR NEW.status!=OLD.status OR NEW.kind!=OLD.kind BEGIN INSERT OR REPLACE INTO pc_clock VALUES(CAST(NEW.id AS TEXT),CAST((julianday('now')-2440587.5)*86400000 AS INTEGER)); END");
        db.execSQL("CREATE TRIGGER IF NOT EXISTS capsule_pc_delete AFTER DELETE ON capsules BEGIN INSERT OR REPLACE INTO pc_clock VALUES(CAST(OLD.id AS TEXT),CAST((julianday('now')-2440587.5)*86400000 AS INTEGER)); END");
    }
    private void createLinkTable(SQLiteDatabase db){
        db.execSQL("CREATE TABLE IF NOT EXISTS capsule_links(capsule_id INTEGER PRIMARY KEY,token TEXT NOT NULL UNIQUE,task_id TEXT NOT NULL DEFAULT '',revision INTEGER NOT NULL DEFAULT -1)");
    }
    static final class ProgressLink {
        long capsuleId,revision;String token,taskId;
        boolean attached(){return !taskId.isEmpty();}
    }
    ProgressLink progressLink(long id){return findLink("capsule_id=?",Long.toString(id));}
    ProgressLink progressLink(String token){return findLink("token=?",token);}
    private ProgressLink findLink(String where,String value){
        try(Cursor c=getReadableDatabase().query("capsule_links",new String[]{"capsule_id","token","task_id","revision"},where,new String[]{value},null,null,null)){
            if(!c.moveToFirst())return null;ProgressLink link=new ProgressLink();link.capsuleId=c.getLong(0);link.token=c.getString(1);link.taskId=c.getString(2);link.revision=c.getLong(3);return link;
        }
    }
    ProgressLink prepareProgressLink(long id){
        SQLiteDatabase db=getWritableDatabase();db.beginTransaction();try{
            Capsule note=get(id);if(note==null||!"action".equals(note.kind))throw new IllegalStateException("胶囊不可转入");
            ProgressLink link=progressLink(id);
            if(link==null){
                if("done".equals(note.status))throw new IllegalStateException("已完成胶囊不可转入");
                ContentValues values=new ContentValues();values.put("capsule_id",id);values.put("token",java.util.UUID.randomUUID().toString());db.insertOrThrow("capsule_links",null,values);link=progressLink(id);
            }
            db.setTransactionSuccessful();return link;
        }finally{db.endTransaction();}
    }
    // Status and monotonic acknowledgement commit together, including completion undo.
    String applyProgressState(String token,String taskId,long revision,String state){
        if(revision<0||(!"doing".equals(state)&&!"done".equals(state)&&!"deleted".equals(state)))return "invalid";
        SQLiteDatabase db=getWritableDatabase();db.beginTransaction();try{
            ProgressLink link=progressLink(token);
            if(link==null||get(link.capsuleId)==null)return "missing";
            if(!taskId.equals("capsule-"+token)||(link.attached()&&!taskId.equals(link.taskId)))return "invalid";
            if(revision<=link.revision){db.setTransactionSuccessful();return "ok";}
            if("deleted".equals(state)){
                db.delete("capsule_links","token=?",new String[]{token});
            }else{
                ContentValues values=new ContentValues();values.put("status",state);values.put("first_pending",0);values.put("notify_count",0);
                db.update("capsules",values,"id=? AND kind='action'",new String[]{Long.toString(link.capsuleId)});
                ContentValues update=new ContentValues();update.put("task_id",taskId);update.put("revision",revision);db.update("capsule_links",update,"token=?",new String[]{token});
            }
            db.setTransactionSuccessful();return "ok";
        }finally{db.endTransaction();}
    }
    List<String> categories(){List<String> out=new ArrayList<>();try(Cursor c=getReadableDatabase().rawQuery("SELECT name FROM categories ORDER BY id",null)){while(c.moveToNext())out.add(c.getString(0));}return out;}
    void addCategory(String name){ContentValues v=new ContentValues();v.put("name",name.trim());getWritableDatabase().insertWithOnConflict("categories",null,v,SQLiteDatabase.CONFLICT_IGNORE);}
    void deleteCategory(String name){if(!"其他".equals(name))getWritableDatabase().delete("categories","name=?",new String[]{name});}
    long add(String body,String category,String schedule,long due){return add(body,category,schedule,due,"action");}
    long add(String body,String category,String schedule,long due,String kind){
        long now=System.currentTimeMillis();boolean manual=!"随机掉落".equals(schedule);ContentValues v=new ContentValues();v.put("body",body);v.put("category",category);v.put("schedule",schedule);v.put("created",now);v.put("due",due);v.put("status","pending");v.put("kind","inspiration".equals(kind)?"inspiration":"action");v.put("next_due",manual?due:now);v.put("first_pending",manual?1:0);return getWritableDatabase().insert("capsules",null,v);
    }
    Cursor all(String category){return getReadableDatabase().rawQuery("SELECT "+COLUMNS+" FROM capsules WHERE (?='' OR category=?) ORDER BY CASE status WHEN 'pending' THEN 0 WHEN 'doing' THEN 1 ELSE 2 END,due DESC",new String[]{category,category});}
    Cursor pending(){return getReadableDatabase().rawQuery("SELECT id,next_due FROM capsules WHERE status='pending'",null);}
    int pendingCount(){try(Cursor c=getReadableDatabase().rawQuery("SELECT COUNT(*) FROM capsules WHERE status='pending' AND kind='action'",null)){return c.moveToFirst()?c.getInt(0):0;}}
    Capsule get(long id){try(Cursor c=getReadableDatabase().rawQuery("SELECT "+COLUMNS+" FROM capsules WHERE id=?",new String[]{Long.toString(id)})){return c.moveToFirst()?read(c):null;}}
    static Capsule read(Cursor c){Capsule x=new Capsule();x.id=c.getLong(0);x.body=c.getString(1);x.category=c.getString(2);x.schedule=c.getString(3);x.created=c.getLong(4);x.due=c.getLong(5);x.status=c.getString(6);x.kind=c.getString(7);x.nextDue=c.getLong(8);x.lastNotified=c.getLong(9);x.notifyCount=c.getInt(10);x.firstPending=c.getInt(11)!=0;return x;}
    void complete(long id){ContentValues v=new ContentValues();v.put("status","done");v.put("first_pending",0);getWritableDatabase().update("capsules",v,"id=? AND kind='action'",new String[]{Long.toString(id)});}
    void postpone(long id,long due){ContentValues v=new ContentValues();v.put("due",due);v.put("next_due",due);v.put("status","pending");v.put("first_pending",1);v.put("notify_count",0);getWritableDatabase().update("capsules",v,"id=? AND kind='action' AND status!='done'",new String[]{Long.toString(id)});}
    boolean changeState(long id,String status,long now){ContentValues v=new ContentValues();v.put("status",status);v.put("first_pending",0);v.put("notify_count",0);if("pending".equals(status))v.put("next_due",now);return getWritableDatabase().update("capsules",v,"id=? AND kind='action' AND status!='done'",new String[]{Long.toString(id)})>0;}
    boolean deleteCapsule(long id){SQLiteDatabase db=getWritableDatabase();db.delete("capsule_links","capsule_id=?",new String[]{Long.toString(id)});return db.delete("capsules","id=?",new String[]{Long.toString(id)})>0;}
    boolean edit(long id,String body,String category,String reminder,long due,long now){
        ContentValues values=new ContentValues();
        values.put("body",body);
        values.put("category",category);
        String where="id=?";
        if(reminder!=null){
            boolean random=Schedule.OPTIONS[2].equals(reminder);
            values.put("schedule",reminder);
            values.put("due",random?now:due);
            values.put("next_due",random?now:due);
            values.put("first_pending",random?0:1);
            values.put("notify_count",0);
            where+=" AND status='pending'";
        }
        return getWritableDatabase().update("capsules",values,where,new String[]{Long.toString(id)})>0;
    }
    List<Capsule> queueCandidates(long now){return queueCandidates(now,"action");}
    List<Capsule> queueCandidates(long now,String kind){return queueCandidates(now,kind,TimeZone.getDefault());}
    List<Capsule> queueCandidates(long now,String kind,TimeZone zone){
        List<Capsule> out=new ArrayList<>();try(Cursor c=getReadableDatabase().rawQuery("SELECT "+COLUMNS+" FROM capsules WHERE kind=? AND status='pending' AND first_pending=0 AND next_due<=?",new String[]{kind,Long.toString(now)})){while(c.moveToNext()){Capsule x=read(c);if(!ReminderPolicy.sameDay(x.lastNotified,now,zone))out.add(x);}}
        out.sort(Comparator.comparingLong((Capsule x)->x.lastNotified).thenComparingLong(x->x.created).thenComparingLong(x->x.id));return out;
    }
    boolean hasQueued(String kind){try(Cursor c=getReadableDatabase().rawQuery("SELECT 1 FROM capsules WHERE kind=? AND status='pending' AND first_pending=0 LIMIT 1",new String[]{kind})){return c.moveToFirst();}}
    int visitsOnDay(long when,TimeZone zone){return visitsOnDay(when,zone,"action");}
    int visitsOnDay(long when,TimeZone zone,String kind){Calendar day=Calendar.getInstance(zone);day.setTimeInMillis(when);day.set(Calendar.HOUR_OF_DAY,0);day.set(Calendar.MINUTE,0);day.set(Calendar.SECOND,0);day.set(Calendar.MILLISECOND,0);long start=day.getTimeInMillis();day.add(Calendar.DAY_OF_MONTH,1);try(Cursor c=getReadableDatabase().rawQuery("SELECT COUNT(*) FROM reminder_history WHERE kind=? AND notified>=? AND notified<?",new String[]{kind,Long.toString(start),Long.toString(day.getTimeInMillis())})){return c.moveToFirst()?c.getInt(0):0;}}
    long latestQueueVisit(){try(Cursor c=getReadableDatabase().rawQuery("SELECT MAX(notified) FROM reminder_history",null)){return c.moveToFirst()?c.getLong(0):0;}}
    long lastSlot(String kind){try(Cursor c=getReadableDatabase().rawQuery("SELECT last_slot FROM reminder_runtime WHERE kind=?",new String[]{kind})){return c.moveToFirst()?c.getLong(0):0;}}
    boolean consumeSlot(String kind,long slot){if(slot<=lastSlot(kind))return false;ContentValues v=new ContentValues();v.put("kind",kind);v.put("last_slot",slot);getWritableDatabase().insertWithOnConflict("reminder_runtime",null,v,SQLiteDatabase.CONFLICT_REPLACE);return true;}
    boolean recordNotified(long id,long when,boolean queue,TimeZone zone){
        SQLiteDatabase db=getWritableDatabase();db.beginTransaction();try{Capsule x=get(id);if(x==null||!"pending".equals(x.status))return false;int count=x.notifyCount+1;ContentValues v=new ContentValues();v.put("last_notified",when);v.put("notify_count",count);v.put("first_pending",0);v.put("next_due",ReminderPolicy.nextEligibleAfterVisit(when,count,zone));db.update("capsules",v,"id=?",new String[]{Long.toString(id)});if(queue){ContentValues h=new ContentValues();h.put("capsule_id",id);h.put("kind",x.kind);h.put("notified",when);db.insertOrThrow("reminder_history",null,h);}db.setTransactionSuccessful();return true;}finally{db.endTransaction();}
    }
    static class Capsule{long id,created,due,nextDue,lastNotified;int notifyCount;boolean firstPending;String body,category,schedule,status,kind;}
}
