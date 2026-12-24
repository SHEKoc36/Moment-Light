package io.github.shekoc36.momentlight;

import java.util.Calendar;
import java.util.Random;

final class Schedule {
    // Keep the old indices stable so a saved draft retains its meaning.
    static final String[] OPTIONS={"明晚","下周末","随机掉落","自选日期","节假日","节假日前","今晚","明早","一小时后"};
    static final int CUSTOM=9;
    static final int[] PICKER_ORDER={2,8,6,7,0,1,4,5,3};
    static long due(int option,int daysBefore,long eventDate){return dueAt(option,daysBefore,eventDate,System.currentTimeMillis());}
    static long dueAt(int option,int daysBefore,long eventDate,long now){
        Calendar c=Calendar.getInstance();c.setTimeInMillis(now);
        if(option==8)return now+3600000L;
        if(option==0){c.add(Calendar.DAY_OF_YEAR,1);c.set(Calendar.HOUR_OF_DAY,20);}
        else if(option==1){int day=c.get(Calendar.DAY_OF_WEEK),add=(Calendar.SATURDAY-day+7)%7;if(add==0)add=7;c.add(Calendar.DAY_OF_YEAR,add);c.set(Calendar.HOUR_OF_DAY,18);}
        else if(option==2){c.add(Calendar.DAY_OF_YEAR,1+new Random().nextInt(30));c.set(Calendar.HOUR_OF_DAY,10+new Random().nextInt(11));}
        else if(option==3||option==4||option==5){c.setTimeInMillis(eventDate);c.add(Calendar.DAY_OF_YEAR,-(option==5?2:daysBefore));c.set(Calendar.HOUR_OF_DAY,18);}
        else if(option==6)c.set(Calendar.HOUR_OF_DAY,20);
        else if(option==7){c.add(Calendar.DAY_OF_YEAR,1);c.set(Calendar.HOUR_OF_DAY,9);}
        else throw new IllegalArgumentException("Unsupported schedule option");
        c.set(Calendar.MINUTE,0);c.set(Calendar.SECOND,0);c.set(Calendar.MILLISECOND,0);return c.getTimeInMillis();
    }
}
