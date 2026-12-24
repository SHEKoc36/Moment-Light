package io.github.shekoc36.momentlight;

import java.util.Calendar;
import java.util.TimeZone;

/** Daily local-time quiet interval. The start is inclusive; the end is exclusive. */
final class QuietHours {
    private QuietHours() {}

    static long nextAllowed(long when,boolean enabled,int startMinute,int endMinute,TimeZone zone) {
        if(!enabled||startMinute==endMinute)return when;
        if(startMinute<0||startMinute>=1440||endMinute<0||endMinute>=1440)
            throw new IllegalArgumentException("Quiet-hour minute outside 0..1439");
        Calendar local=Calendar.getInstance(zone);
        local.setTimeInMillis(when);
        int minute=local.get(Calendar.HOUR_OF_DAY)*60+local.get(Calendar.MINUTE);
        boolean overnight=startMinute>endMinute;
        boolean quiet=overnight?(minute>=startMinute||minute<endMinute):(minute>=startMinute&&minute<endMinute);
        if(!quiet)return when;
        if(overnight&&minute>=startMinute)local.add(Calendar.DAY_OF_MONTH,1);
        // Calendar resolves calendar days and daylight-saving transitions in the user's zone.
        local.set(Calendar.HOUR_OF_DAY,endMinute/60);
        local.set(Calendar.MINUTE,endMinute%60);
        local.set(Calendar.SECOND,0);
        local.set(Calendar.MILLISECOND,0);
        return Math.max(when,local.getTimeInMillis());
    }
}
