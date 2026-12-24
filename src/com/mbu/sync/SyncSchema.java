package com.mbu.sync;
import org.json.*;
import java.time.*;
import java.util.*;

public final class SyncSchema {
    public static void validate(JSONObject r)throws JSONException{
        String kind=r.getString("kind"),id=r.getString("id");
        if(!Arrays.asList("task","routine","tag","order","skip","capsule","category").contains(kind)||id.isEmpty()||id.length()>256)throw new JSONException("Unknown record");
        if(r.getLong("modified")<0||r.getLong("modified")>System.currentTimeMillis()+300000||r.optInt("counter")<0||r.getString("device").length()>128)throw new JSONException("Invalid version");
        r.getBoolean("deleted");JSONObject d=r.getJSONObject("data");if(r.getBoolean("deleted"))return;
        try{
            if("task".equals(kind)){
                text(d,"title",20000);String date=d.getString("date"),original=d.getString("original"),time=d.getString("time");
                if(!date.isEmpty())LocalDate.parse(date);if(!original.isEmpty())LocalDate.parse(original);if(!time.isEmpty())LocalTime.parse(time);
                if(date.isEmpty()&&!time.isEmpty())throw new JSONException("Undated task has a time");
                if(!Arrays.asList("NOTICE","ALARM","NONE").contains(d.getString("alertMode")))throw new JSONException("Invalid reminder");
                d.getString("tag");d.getString("routine");String at=d.optString("completedAt");if(!at.isEmpty())OffsetDateTime.parse(at);
                if(date.isEmpty()&&!d.getString("routine").isEmpty())throw new JSONException("固定任务实例必须有日期");
            }else if("capsule".equals(kind)){
                text(d,"body",20000);text(d,"category",100);d.getString("schedule");if(d.getLong("created")<0||d.getLong("due")<0)throw new JSONException("Invalid capsule time");
                if(!Arrays.asList("pending","doing","done").contains(d.getString("status"))||!Arrays.asList("action","inspiration").contains(d.getString("kind")))throw new JSONException("Invalid capsule state");
                if("inspiration".equals(d.getString("kind"))&&!"pending".equals(d.getString("status")))throw new JSONException("收藏没有完成状态");
            }else if("routine".equals(kind)){
                JSONArray versions=d.getJSONArray("versions");if(versions.length()==0||versions.length()>1000)throw new JSONException("Invalid template");
                LocalDate previous=null;for(int i=0;i<versions.length();i++){JSONObject v=versions.getJSONObject(i);text(v,"title",10000);LocalDate from=LocalDate.parse(v.getString("from"));if(previous!=null&&!from.isAfter(previous))throw new JSONException("Unordered versions");previous=from;int days=v.getInt("days");if(days<0||days>127)throw new JSONException("Invalid weekdays");String time=v.getString("time");if(!time.isEmpty())LocalTime.parse(time);if(!Arrays.asList("NOTICE","ALARM","NONE").contains(v.getString("alertMode")))throw new JSONException("Invalid reminder");v.getString("tag");}
            }else if("tag".equals(kind)||"category".equals(kind)){text(d,"name",100);
            }else if("order".equals(kind)){JSONArray a=d.getJSONArray("ids");if(a.length()>10000)throw new JSONException("Order too long");for(int i=0;i<a.length();i++)a.getString(i);}
        }catch(DateTimeException e){throw new JSONException("Invalid date/time: "+e.getMessage());}
    }
    private static void text(JSONObject d,String key,int max)throws JSONException{String s=d.getString(key);if(s.trim().isEmpty()||s.length()>max)throw new JSONException("Invalid "+key);}
}
