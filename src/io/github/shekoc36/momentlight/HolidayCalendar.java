package io.github.shekoc36.momentlight;

import android.Manifest;
import android.content.Context;
import android.content.ContentUris;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.provider.CalendarContract;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/** Reads existing calendar events only. No dates are guessed or written to the calendar. */
final class HolidayCalendar {
    static final class Event {
        final String title;
        final long start,end;
        Event(String title,long start){this(title,start,Instant.ofEpochMilli(start).atZone(ZoneId.systemDefault()).toLocalDate().plusDays(1).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli());}
        Event(String title,long start,long end){this.title=title;this.start=start;this.end=end;}
    }
    static boolean permitted(Context c){return c.checkSelfPermission(Manifest.permission.READ_CALENDAR)==PackageManager.PERMISSION_GRANTED;}

    static boolean isHoliday(String title,String calendarName){
        if(title==null||title.trim().isEmpty())return false;
        String name=title.toLowerCase(Locale.ROOT);
        if(name.matches(".*(补班|补课|上班|工作日|调班|working[ -]?day|workday|make[ -]?up.*work).*") )return false;
        if(name.matches(".*(春节|元旦|清明|端午|中秋|国庆|劳动节|五一|假期|节假日|放假|公休|休假|holiday|new year|spring festival|qingming|tomb.sweeping|labou?r day|dragon boat|mid.autumn|national day).*") )return true;
        // A named holiday calendar may also expose short labels such as “休”.
        String cal=calendarName==null?"":calendarName.toLowerCase(Locale.ROOT);
        return (cal.contains("节假日")||cal.contains("holiday"))&&name.matches("\\s*(休|假|休息|day off)\\s*");
    }

    /** ALL_DAY values use UTC calendar dates, not instants in the user's time zone. */
    static Event normalize(String title,long begin,long end,boolean allDay,ZoneId localZone){
        ZoneId source=allDay?ZoneOffset.UTC:localZone;
        LocalDate first=Instant.ofEpochMilli(begin).atZone(source).toLocalDate();
        LocalDate until=end>begin?Instant.ofEpochMilli(end-1).atZone(source).toLocalDate().plusDays(1):first.plusDays(1);
        if(!until.isAfter(first))until=first.plusDays(1);
        return new Event(title,first.atStartOfDay(localZone).toInstant().toEpochMilli(),until.atStartOfDay(localZone).toInstant().toEpochMilli());
    }

    /** Deduplicate subscriptions and join adjacent days into one actual break. */
    static List<Event> mergeEvents(List<Event> input){
        List<Event> sorted=new ArrayList<>(input);sorted.sort(Comparator.comparingLong(e->e.start));
        List<Event> result=new ArrayList<>();
        for(Event event:sorted){
            if(result.isEmpty()){result.add(event);continue;}
            Event previous=result.get(result.size()-1);
            if(event.start<=previous.end){
                String title=previous.title;
                if(!title.contains(event.title)&&!event.title.contains(title)&&title.length()<40)title+=" / "+event.title;
                result.set(result.size()-1,new Event(title,previous.start,Math.max(previous.end,event.end)));
            }else result.add(event);
        }
        return result;
    }

    static List<Event> upcoming(Context c){
        List<Event> raw=new ArrayList<>();if(!FeaturePrefs.calendarEnabled(c)||!permitted(c))return raw;
        long now=System.currentTimeMillis();ZoneId zone=ZoneId.systemDefault();
        LocalDate today=Instant.ofEpochMilli(now).atZone(zone).toLocalDate();
        long from=today.minusMonths(1).atStartOfDay(zone).toInstant().toEpochMilli();
        long until=today.plusYears(1).plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli();
        Uri.Builder uri=CalendarContract.Instances.CONTENT_URI.buildUpon();ContentUris.appendId(uri,from);ContentUris.appendId(uri,until);
        String[] columns={CalendarContract.Instances.TITLE,CalendarContract.Instances.BEGIN,CalendarContract.Instances.END,CalendarContract.Instances.ALL_DAY,CalendarContract.Instances.CALENDAR_DISPLAY_NAME};
        try(Cursor rows=c.getContentResolver().query(uri.build(),columns,null,null,CalendarContract.Instances.BEGIN+" ASC")){
            if(rows!=null)while(rows.moveToNext()){
                String title=rows.getString(0);if(!isHoliday(title,rows.getString(4)))continue;
                raw.add(normalize(title,rows.getLong(1),rows.getLong(2),rows.getInt(3)!=0,zone));
            }
        }catch(SecurityException|IllegalArgumentException unavailable){return new ArrayList<>();}
        List<Event> upcoming=new ArrayList<>();for(Event event:mergeEvents(raw))if(event.end>now)upcoming.add(event);
        return upcoming;
    }
}
