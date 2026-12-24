package io.github.shekoc36.momentlight;

import android.content.Context;
import android.content.res.Configuration;

final class ThemePrefs {
    static String mode(Context c){String mode=c.getSharedPreferences("appearance",0).getString("theme","system");return "light".equals(mode)||"dark".equals(mode)?mode:"system";}
    static boolean dark(Context c){String mode=mode(c);return "dark".equals(mode)||("system".equals(mode)&&(c.getResources().getConfiguration().uiMode&Configuration.UI_MODE_NIGHT_MASK)==Configuration.UI_MODE_NIGHT_YES);}
    static String label(Context c){switch(mode(c)){case "light":return "浅色";case "dark":return "深色";default:return "跟随系统";}}
    static void set(Context c,String mode){if(!"system".equals(mode)&&!"light".equals(mode)&&!"dark".equals(mode))throw new IllegalArgumentException("Unknown theme");if(!c.getSharedPreferences("appearance",0).edit().putString("theme",mode).commit())throw new IllegalStateException("Unable to save theme");}
}
