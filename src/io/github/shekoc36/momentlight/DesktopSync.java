package io.github.shekoc36.momentlight;

import android.content.*;
import android.database.Cursor;
import android.os.Bundle;
import com.mbu.sync.*;
import org.json.*;
import java.util.*;

final class DesktopSync {
    static boolean enabled(Context c){return c.getSharedPreferences("desktop_sync",0).getBoolean("enabled",false);}
    static void enable(Context c,boolean value){if(!c.getSharedPreferences("desktop_sync",0).edit().putBoolean("enabled",value).commit())throw new IllegalStateException("无法保存电脑同步设置");}
    static void capture(Store store,SyncLedger ledger)throws JSONException{
        Map<String,JSONObject> notes=new LinkedHashMap<>(),categories=new LinkedHashMap<>();Map<String,Long> clocks=new HashMap<>();
        try(Cursor rows=store.all("")){while(rows.moveToNext()){Store.Capsule n=Store.read(rows);notes.put(Long.toString(n.id),new JSONObject().put("body",n.body).put("category",n.category).put("schedule",n.schedule).put("created",n.created).put("due",n.due).put("status",n.status).put("kind",n.kind));}}
        try(Cursor c=store.getReadableDatabase().rawQuery("SELECT native_id,modified FROM pc_clock",null)){while(c.moveToNext())clocks.put(c.getString(0),c.getLong(1));}
        List<String> names=store.categories();for(int i=0;i<names.size();i++)categories.put(names.get(i),new JSONObject().put("name",names.get(i)).put("position",i));
        ledger.observeAt("capsule",notes,clocks);ledger.observe("category",categories);
    }
    static Bundle call(Context c,String method,Bundle args){
        Bundle out=new Bundle();if(!enabled(c)){out.putString("result","disabled");return out;}
        synchronized(SyncLedger.LOCK){try(Store store=new Store(c);SyncLedger ledger=new SyncLedger(c)){
            capture(store,ledger);
            if("pc_export".equals(method)){
                JSONArray all=ledger.export(null),page=new JSONArray();int start=args==null?0:args.getInt("offset");int end=Math.min(all.length(),start+10);for(int i=start;i<end;i++)page.put(all.get(i));out.putString("records",page.toString());out.putInt("next",end<all.length()?end:-1);
            }else if("pc_apply".equals(method)&&args!=null){
                JSONArray incoming=new JSONArray(args.getString("records","[]"));for(int i=0;i<incoming.length();i++){JSONObject r=incoming.getJSONObject(i);SyncSchema.validate(r);if(!"capsule".equals(r.getString("kind"))&&!"category".equals(r.getString("kind")))throw new JSONException("Wrong source");}
                for(int i=0;i<incoming.length();i++){
                    JSONObject r=incoming.getJSONObject(i),before=ledger.find(r.getString("kind"),r.getString("id"));if(before!=null&&SyncLedger.compare(r,before)<=0)continue;
                    String nativeId=before==null?r.getString("id"):before.getString("nativeId");JSONObject data=r.getJSONObject("data");boolean deleted=r.getBoolean("deleted");
                    if("category".equals(r.getString("kind"))){if(deleted)store.deleteCategory(nativeId);else store.addCategory(data.getString("name"));ledger.merge(r);continue;}
                    long id=0;try{id=Long.parseLong(nativeId);}catch(NumberFormatException ignored){}
                    if(deleted){if(id>0)ReminderReceiver.deleteCapsules(c,new long[]{id});ledger.merge(r);continue;}
                    Store.Capsule old=id>0?store.get(id):null;ContentValues v=new ContentValues();for(String key:new String[]{"body","category","schedule","status","kind"})v.put(key,data.getString(key));v.put("created",data.getLong("created"));v.put("due",data.getLong("due"));
                    boolean manual=!"随机掉落".equals(data.getString("schedule"))&&data.getLong("due")>0;
                    if(old==null||old.due!=data.getLong("due")||!old.status.equals(data.getString("status"))){v.put("first_pending",manual&&"pending".equals(data.getString("status"))?1:0);v.put("next_due",manual?data.getLong("due"):System.currentTimeMillis());v.put("notify_count",0);}
                    if(old==null)id=store.getWritableDatabase().insertOrThrow("capsules",null,v);else store.getWritableDatabase().update("capsules",v,"id=?",new String[]{Long.toString(id)});
                    store.addCategory(data.getString("category"));ledger.merge(r);ledger.bind("capsule",r.getString("id"),Long.toString(id));
                }
                ReminderReceiver.reschedulePending(c);c.getContentResolver().notifyChange(ProgressBridge.URI,null);
            }else if("pc_link".equals(method)&&args!=null){
                JSONObject r=ledger.find("capsule",args.getString("capsuleRef",""));if(r==null||r.getBoolean("deleted")){out.putString("result","missing");return out;}
                long id=Long.parseLong(r.getString("nativeId"));String task=args.getString("taskId","");if(!task.matches("capsule-[0-9a-fA-F-]{36}"))throw new JSONException("Invalid task link");
                Store.ProgressLink existing=store.progressLink(id);String token=task.substring(8);
                if(existing!=null&&existing.attached()&&!existing.taskId.equals(task)){out.putString("result","linked_elsewhere");return out;}
                ContentValues v=new ContentValues();v.put("capsule_id",id);v.put("token",token);v.put("task_id",task);v.put("revision",-1);if(existing==null||!existing.attached())store.getWritableDatabase().insertWithOnConflict("capsule_links",null,v,android.database.sqlite.SQLiteDatabase.CONFLICT_REPLACE);
                out.putLong("capsuleId",id);out.putString("token",token);
            }else{out.putString("result","invalid");return out;}
            out.putString("result","ok");return out;
        }catch(Exception e){throw new IllegalStateException("胶囊电脑同步失败",e);}}
    }
}
