package com.mbu.sync;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import org.json.*;
import java.util.*;

/** Per-entity LWW ledger. Native data remains in each application's original store. */
public final class SyncLedger extends SQLiteOpenHelper {
    public static final Object LOCK=new Object();
    private static final ThreadLocal<Boolean> IMPORTING=new ThreadLocal<>();
    private final Context context;
    public SyncLedger(Context context){super(context,"mbu_sync.db",null,1);this.context=context.getApplicationContext();setWriteAheadLoggingEnabled(true);}
    @Override public void onCreate(SQLiteDatabase db){
        db.execSQL("CREATE TABLE records(kind TEXT NOT NULL,id TEXT NOT NULL,native_id TEXT NOT NULL,ms INTEGER NOT NULL,counter INTEGER NOT NULL,device TEXT NOT NULL,deleted INTEGER NOT NULL,payload TEXT NOT NULL,PRIMARY KEY(kind,id))");
        db.execSQL("CREATE UNIQUE INDEX native_records ON records(kind,native_id)");
        db.execSQL("CREATE TABLE history(seq INTEGER PRIMARY KEY AUTOINCREMENT,kind TEXT,id TEXT,envelope TEXT,archived INTEGER)");
    }
    @Override public void onUpgrade(SQLiteDatabase db,int a,int b){}
    public static boolean importing(){return Boolean.TRUE.equals(IMPORTING.get());}
    public static void importing(Runnable action){Boolean old=IMPORTING.get();IMPORTING.set(true);try{action.run();}finally{IMPORTING.set(old);}}
    public String device(){synchronized(LOCK){android.content.SharedPreferences p=context.getSharedPreferences("mbu_identity",0);String id=p.getString("id",null);if(id==null){id=UUID.randomUUID().toString();if(!p.edit().putString("id",id).commit())throw new IllegalStateException("无法保存设备标识");}return id;}}
    public static String canonical(Object value)throws JSONException{
        if(value instanceof JSONObject){JSONObject o=(JSONObject)value;List<String> keys=new ArrayList<>();Iterator<String> i=o.keys();while(i.hasNext())keys.add(i.next());Collections.sort(keys);StringBuilder b=new StringBuilder("{");for(String key:keys){if(b.length()>1)b.append(',');b.append(JSONObject.quote(key)).append(':').append(canonical(o.get(key)));}return b.append('}').toString();}
        if(value instanceof JSONArray){JSONArray a=(JSONArray)value;StringBuilder b=new StringBuilder("[");for(int i=0;i<a.length();i++){if(i>0)b.append(',');b.append(canonical(a.get(i)));}return b.append(']').toString();}
        return value==null||value==JSONObject.NULL?"null":value instanceof String?JSONObject.quote((String)value):String.valueOf(value);
    }
    public void observe(String kind,Map<String,JSONObject> current){
        observeAt(kind,current,null);
    }
    public void observeAt(String kind,Map<String,JSONObject> current,Map<String,Long> clocks){
        if(importing())return;
        synchronized(LOCK){SQLiteDatabase db=getWritableDatabase();db.beginTransaction();try{
            Map<String,JSONObject> old=new LinkedHashMap<>();JSONArray all=export(kind);for(int i=0;i<all.length();i++){JSONObject r=all.getJSONObject(i);old.put(r.getString("nativeId"),r);}
            for(Map.Entry<String,JSONObject> e:current.entrySet()){
                JSONObject before=old.remove(e.getKey());String payload=canonical(e.getValue());
                if(before!=null&&!before.getBoolean("deleted")&&canonical(before.getJSONObject("data")).equals(payload))continue;
                String id=before!=null?before.getString("id"):"capsule".equals(kind)?UUID.randomUUID().toString():e.getKey();
                put(local(kind,id,e.getKey(),e.getValue(),false,clocks==null?0:clocks.getOrDefault(e.getKey(),0L)),true);
            }
            for(JSONObject before:old.values())if(!before.getBoolean("deleted"))put(local(kind,before.getString("id"),before.getString("nativeId"),before.getJSONObject("data"),true,clocks==null?0:clocks.getOrDefault(before.getString("nativeId"),0L)),true);
            db.setTransactionSuccessful();
        }catch(JSONException error){throw new IllegalStateException(error);}finally{db.endTransaction();}}
    }
    private JSONObject local(String kind,String id,String nativeId,JSONObject data,boolean deleted,long originalTime)throws JSONException{
        long now=originalTime>0?originalTime:System.currentTimeMillis(),last=0;int count=0;
        try(Cursor c=getReadableDatabase().rawQuery("SELECT ms,counter FROM records ORDER BY ms DESC,counter DESC LIMIT 1",null)){if(c.moveToFirst()){last=c.getLong(0);count=c.getInt(1);}}
        long ms=originalTime>0?now:Math.max(now,last);int logical=ms==last?count+1:0;JSONObject previous=find(kind,id);
        if(previous!=null&&ms<=previous.getLong("modified")){ms=previous.getLong("modified");logical=previous.optInt("counter")+1;}
        return new JSONObject().put("kind",kind).put("id",id).put("nativeId",nativeId).put("modified",ms).put("counter",logical).put("device",device()).put("deleted",deleted).put("data",data);
    }
    private void put(JSONObject r,boolean history)throws JSONException{
        SQLiteDatabase db=getWritableDatabase();JSONObject before=find(r.getString("kind"),r.getString("id"));
        if(history&&before!=null){ContentValues h=new ContentValues();h.put("kind",r.getString("kind"));h.put("id",r.getString("id"));h.put("envelope",before.toString());h.put("archived",System.currentTimeMillis());db.insertOrThrow("history",null,h);}
        ContentValues v=new ContentValues();v.put("kind",r.getString("kind"));v.put("id",r.getString("id"));v.put("native_id",r.optString("nativeId",r.getString("id")));v.put("ms",r.getLong("modified"));v.put("counter",r.optInt("counter"));v.put("device",r.getString("device"));v.put("deleted",r.getBoolean("deleted")?1:0);v.put("payload",canonical(r.getJSONObject("data")));db.insertWithOnConflict("records",null,v,SQLiteDatabase.CONFLICT_REPLACE);
    }
    public JSONObject find(String kind,String id){try(Cursor c=getReadableDatabase().rawQuery("SELECT kind,id,native_id,ms,counter,device,deleted,payload FROM records WHERE kind=? AND id=?",new String[]{kind,id})){return c.moveToFirst()?read(c):null;}}
    public JSONObject byNative(String kind,String id){try(Cursor c=getReadableDatabase().rawQuery("SELECT kind,id,native_id,ms,counter,device,deleted,payload FROM records WHERE kind=? AND native_id=?",new String[]{kind,id})){return c.moveToFirst()?read(c):null;}}
    private JSONObject read(Cursor c){try{return new JSONObject().put("kind",c.getString(0)).put("id",c.getString(1)).put("nativeId",c.getString(2)).put("modified",c.getLong(3)).put("counter",c.getInt(4)).put("device",c.getString(5)).put("deleted",c.getInt(6)!=0).put("data",new JSONObject(c.getString(7)));}catch(JSONException e){throw new IllegalStateException(e);}}
    public JSONArray export(String kind){JSONArray a=new JSONArray();try(Cursor c=getReadableDatabase().rawQuery("SELECT kind,id,native_id,ms,counter,device,deleted,payload FROM records "+(kind==null?"":"WHERE kind=? ")+"ORDER BY kind,id",kind==null?null:new String[]{kind})){while(c.moveToNext())a.put(read(c));}return a;}
    public static int compare(JSONObject a,JSONObject b)throws JSONException{int n=Long.compare(a.getLong("modified"),b.getLong("modified"));if(n==0)n=Integer.compare(a.optInt("counter"),b.optInt("counter"));if(n==0)n=a.getString("device").compareTo(b.getString("device"));return n;}
    public boolean merge(JSONObject incoming)throws JSONException{
        synchronized(LOCK){JSONObject before=find(incoming.getString("kind"),incoming.getString("id"));if(before!=null&&compare(incoming,before)<=0)return false;
            JSONObject copy=new JSONObject(incoming.toString());copy.put("nativeId",before==null?incoming.getString("id"):before.getString("nativeId"));put(copy,true);return true;}
    }
    public void bind(String kind,String id,String nativeId){ContentValues v=new ContentValues();v.put("native_id",nativeId);getWritableDatabase().update("records",v,"kind=? AND id=?",new String[]{kind,id});}
}
