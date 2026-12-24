package io.github.shekoc36.momentlight;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.Random;

final class ReminderFrequency {
    private static SharedPreferences prefs(Context c){return c.getSharedPreferences("reminder_frequency",0);}
    static String mode(Context c){return mode(c,"action");}
    static String mode(Context c,String kind){String value=prefs(c).getString("mode_"+kind,"low");return "medium".equals(value)||"high".equals(value)?value:"low";}
    static void save(Context c,String mode){save(c,"action",mode);}
    static void save(Context c,String kind,String mode){if(!"low".equals(mode)&&!"medium".equals(mode)&&!"high".equals(mode))throw new IllegalArgumentException("Unknown reminder frequency");if(!prefs(c).edit().putString("mode_"+kind,mode).commit())throw new IllegalStateException("Unable to save frequency");}
    static String label(Context c){return label(c,"action");}
    static String label(Context c,String kind){String m=mode(c,kind);return "high".equals(m)?"高 · 更常遇见":"medium".equals(m)?"中 · 适时想起":"低 · 偶尔遇见";}
    static boolean inspirationEnabled(Context c){return prefs(c).getBoolean("inspiration_enabled",true);}
    static void setInspirationEnabled(Context c,boolean enabled){if(!prefs(c).edit().putBoolean("inspiration_enabled",enabled).commit())throw new IllegalStateException("Unable to save inspiration setting");}
    static long seed(Context c){SharedPreferences p=prefs(c);if(!p.contains("seed")){long seed=new Random().nextLong();p.edit().putLong("seed",seed).commit();return seed;}return p.getLong("seed",0);}
}
