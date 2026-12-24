package io.github.shekoc36.momentlight;

import android.content.Context;
import android.content.SharedPreferences;

/** App-specific quiet hours; these preferences never change Android's system DND mode. */
final class ReminderPrefs {
    private static SharedPreferences prefs(Context c){return c.getSharedPreferences("reminder_preferences",Context.MODE_PRIVATE);}
    static boolean enabled(Context c){return prefs(c).getBoolean("quiet_enabled",false);}
    static int startMinute(Context c){return validMinute(prefs(c).getInt("quiet_start",22*60),22*60);}
    static int endMinute(Context c){return validMinute(prefs(c).getInt("quiet_end",8*60),8*60);}
    static String fingerprint(Context c){return enabled(c)+"|"+startMinute(c)+"|"+endMinute(c);}
    static void save(Context c,boolean enabled,int startMinute,int endMinute){
        if(startMinute<0||startMinute>=1440||endMinute<0||endMinute>=1440)
            throw new IllegalArgumentException("Quiet-hour minute outside 0..1439");
        if(enabled&&startMinute==endMinute)
            throw new IllegalArgumentException("Quiet-hour start and end must differ");
        if(!prefs(c).edit().putBoolean("quiet_enabled",enabled).putInt("quiet_start",startMinute).putInt("quiet_end",endMinute).commit())
            throw new IllegalStateException("Unable to save reminder preferences");
    }
    private static int validMinute(int value,int fallback){return value>=0&&value<1440?value:fallback;}
}
