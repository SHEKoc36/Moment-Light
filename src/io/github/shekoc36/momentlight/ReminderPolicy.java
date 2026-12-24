package io.github.shekoc36.momentlight;

import java.util.Calendar;
import java.util.Random;
import java.util.TimeZone;

/** Deterministic daily opportunities; missed slots are not made up outside these windows. */
final class ReminderPolicy {
    static final long CROSS_QUEUE_COOLDOWN=2L*60*60*1000;
    static int dailyLimit(String mode){return "high".equals(mode)?3:"medium".equals(mode)?2:1;}
    static boolean isWindow(long when,String mode,TimeZone zone){Calendar c=Calendar.getInstance(zone);c.setTimeInMillis(when);int minute=c.get(Calendar.HOUR_OF_DAY)*60+c.get(Calendar.MINUTE);return (minute>=19*60&&minute<=21*60+30)||(dailyLimit(mode)>1&&minute>=12*60&&minute<=13*60+30);}
    static boolean sameDay(long a,long b,TimeZone zone){if(a<=0||b<=0)return false;Calendar x=Calendar.getInstance(zone),y=Calendar.getInstance(zone);x.setTimeInMillis(a);y.setTimeInMillis(b);return x.get(Calendar.ERA)==y.get(Calendar.ERA)&&x.get(Calendar.YEAR)==y.get(Calendar.YEAR)&&x.get(Calendar.DAY_OF_YEAR)==y.get(Calendar.DAY_OF_YEAR);}
    static long[] slots(long day,String mode,TimeZone zone,long seed){
        Calendar c=Calendar.getInstance(zone);c.setTimeInMillis(day);Random r=new Random(seed^(c.get(Calendar.YEAR)*367L+c.get(Calendar.DAY_OF_YEAR))*0x9e3779b97f4a7c15L);
        int limit=dailyLimit(mode);
        if(limit==1)return new long[]{at(c,19*60+r.nextInt(151))};
        int lunch=12*60+r.nextInt(91);
        if(limit==2)return new long[]{at(c,lunch),at(c,19*60+r.nextInt(151))};
        int first=19*60+r.nextInt(31),second=first+120+r.nextInt(21*60+30-first-120+1);
        return new long[]{at(c,lunch),at(c,first),at(c,second)};
    }
    static long nextEligibleAfterVisit(long now,int newCount,TimeZone zone){
        if(newCount>=3)return now+(newCount>=9?14L:newCount>=6?7L:3L)*24*60*60*1000;
        Calendar c=Calendar.getInstance(zone);c.setTimeInMillis(now);c.add(Calendar.DAY_OF_MONTH,1);c.set(Calendar.HOUR_OF_DAY,0);c.set(Calendar.MINUTE,0);c.set(Calendar.SECOND,0);c.set(Calendar.MILLISECOND,0);return c.getTimeInMillis();
    }
    private static long at(Calendar base,int minute){Calendar c=(Calendar)base.clone();c.set(Calendar.HOUR_OF_DAY,minute/60);c.set(Calendar.MINUTE,minute%60);c.set(Calendar.SECOND,0);c.set(Calendar.MILLISECOND,0);return c.getTimeInMillis();}
}
