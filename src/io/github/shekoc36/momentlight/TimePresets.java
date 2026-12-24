package io.github.shekoc36.momentlight;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** User-defined relative time shortcuts. Existing capsules retain their already chosen due time. */
final class TimePresets {
    static final String[] UNITS={"分钟","小时","天"};
    private static SharedPreferences prefs(Context c){return c.getSharedPreferences("time_presets",Context.MODE_PRIVATE);}
    static final class Preset {
        final String id,label;
        final int amount,unit;
        Preset(String id,String label,int amount,int unit){this.id=id;this.label=label;this.amount=amount;this.unit=unit;}
        long dueFrom(long now){return TimePresets.dueFrom(amount,unit,now);}
        String description(){return amount+UNITS[unit]+"后";}
    }
    static synchronized List<Preset> list(Context context){
        List<Preset> out=new ArrayList<>();Set<String> seen=new HashSet<>();
        try{
            JSONArray array=new JSONArray(prefs(context).getString("items","[]"));
            for(int i=0;i<array.length();i++){
                JSONObject value=array.optJSONObject(i);if(value==null)continue;
                String id=value.optString("id","");String label=value.optString("label","").trim();
                int amount=value.optInt("amount",0),unit=value.optInt("unit",-1);
                if(id.isEmpty()||label.isEmpty()||!validInterval(amount,unit)||!seen.add(id))continue;
                out.add(new Preset(id,label,amount,unit));
            }
        }catch(JSONException ignored){}
        return out;
    }
    static synchronized Preset find(Context context,String id){if(id==null)return null;for(Preset p:list(context))if(p.id.equals(id))return p;return null;}
    static synchronized Preset add(Context context,String label,int amount,int unit){
        String name=label==null?"":label.trim();
        if(name.isEmpty())throw new IllegalArgumentException("给快捷时间起个名字");
        if(name.codePointCount(0,name.length())>20)throw new IllegalArgumentException("名称最多 20 个字");
        if(!validInterval(amount,unit))throw new IllegalArgumentException("时间间隔需大于 0，且不超过 365 天");
        for(String builtIn:Schedule.OPTIONS)if(name.equalsIgnoreCase(builtIn))throw new IllegalArgumentException("这个名称已用于常用时间，请换一个");
        List<Preset> all=list(context);for(Preset p:all)if(name.equalsIgnoreCase(p.label))throw new IllegalArgumentException("已经有同名的时间快捷项");
        Preset added=new Preset(UUID.randomUUID().toString(),name,amount,unit);all.add(added);write(context,all);return added;
    }
    static synchronized boolean remove(Context context,String id){List<Preset> all=list(context);boolean changed=all.removeIf(p->p.id.equals(id));if(changed)write(context,all);return changed;}
    static String fingerprint(Context context){return prefs(context).getString("items","[]");}
    static long dueFrom(int amount,int unit,long now){
        if(!validInterval(amount,unit))throw new IllegalArgumentException("无效的时间间隔");
        Calendar c=Calendar.getInstance();c.setTimeInMillis(now);c.add(unit==0?Calendar.MINUTE:unit==1?Calendar.HOUR_OF_DAY:Calendar.DAY_OF_YEAR,amount);return c.getTimeInMillis();
    }
    private static boolean validInterval(int amount,int unit){return unit>=0&&unit<3&&amount>0&&amount<=(unit==0?365*24*60:unit==1?365*24:365);}
    private static void write(Context context,List<Preset> values){
        JSONArray array=new JSONArray();
        try{for(Preset p:values){JSONObject item=new JSONObject();item.put("id",p.id).put("label",p.label).put("amount",p.amount).put("unit",p.unit);array.put(item);}}
        catch(JSONException error){throw new IllegalStateException("无法保存时间快捷项",error);}
        if(!prefs(context).edit().putString("items",array.toString()).commit())throw new IllegalStateException("无法保存时间快捷项，请重试");
    }
}
