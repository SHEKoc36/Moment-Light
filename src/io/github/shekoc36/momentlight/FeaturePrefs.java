package io.github.shekoc36.momentlight;

import android.content.Context;
import android.content.SharedPreferences;

/** Feature choices are independent of the permissions Android has granted. */
final class FeaturePrefs {
    private static SharedPreferences prefs(Context c){return c.getSharedPreferences("capsule_features",Context.MODE_PRIVATE);}
    static boolean remindersEnabled(Context c){return prefs(c).getBoolean("reminders",true);}
    static boolean calendarEnabled(Context c){return prefs(c).getBoolean("calendar",true);}
    static void setRemindersEnabled(Context c,boolean value){save(c,"reminders",value);}
    static void setCalendarEnabled(Context c,boolean value){save(c,"calendar",value);}
    static String fingerprint(Context c){return remindersEnabled(c)+"|"+calendarEnabled(c);}
    private static void save(Context c,String key,boolean value){if(!prefs(c).edit().putBoolean(key,value).commit())throw new IllegalStateException("Unable to save feature preference");}
}
