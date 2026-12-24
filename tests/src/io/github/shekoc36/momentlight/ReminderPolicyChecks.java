package io.github.shekoc36.momentlight;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.TimeZone;

/** Deterministic scheduling contract checks, runnable on a desktop JVM or Android. */
public final class ReminderPolicyChecks {
    private int checks;
    public static void main(String[] args){System.out.println("PASS: "+run()+" reminder-policy checks");}
    static int run(){ReminderPolicyChecks suite=new ReminderPolicyChecks();suite.runChecks();return suite.checks;}

    private void runChecks(){
        equal(ReminderPolicy.dailyLimit("low"),1,"low permits one daily visit across a kind's queue");
        equal(ReminderPolicy.dailyLimit("medium"),2,"medium permits two daily visits across a kind's queue");
        equal(ReminderPolicy.dailyLimit("high"),3,"high permits three daily visits across a kind's queue");
        equal(ReminderPolicy.dailyLimit("invalid"),1,"unknown stored mode falls back to low frequency");
        for(String zoneName:new String[]{"Asia/Shanghai","America/Los_Angeles","Europe/Berlin"}){
            TimeZone zone=TimeZone.getTimeZone(zoneName);
            for(LocalDate date:new LocalDate[]{LocalDate.of(2026,12,31),LocalDate.of(2027,1,1),LocalDate.of(2027,3,14),LocalDate.of(2027,11,7)}){
                long day=date.atStartOfDay(zone.toZoneId()).toInstant().toEpochMilli();
                for(String mode:new String[]{"low","medium","high"}){
                    long[] slots=ReminderPolicy.slots(day,mode,zone,88391L);
                    equal(slots.length,ReminderPolicy.dailyLimit(mode),"one day's opportunity count follows frequency "+zoneName+"/"+date+"/"+mode);
                    require(Arrays.equals(slots,ReminderPolicy.slots(day,mode,zone,88391L)),"rescheduling/reboot preserves deterministic opportunities");
                    require(Arrays.equals(slots,ReminderPolicy.slots(day+8*3600000L,mode,zone,88391L)),"same local day yields identical opportunities");
                    for(int i=0;i<slots.length;i++){
                        require(Instant.ofEpochMilli(slots[i]).atZone(zone.toZoneId()).toLocalDate().equals(date),"opportunity remains in requested local date");
                        require(i==0||slots[i]>slots[i-1],"opportunities are ordered and distinct");
                        int minute=Instant.ofEpochMilli(slots[i]).atZone(zone.toZoneId()).getHour()*60+Instant.ofEpochMilli(slots[i]).atZone(zone.toZoneId()).getMinute();
                        require(minute>=12*60&&minute<=22*60,"self-selected opportunities stay out of sleep and work mornings");
                    }
                    if(slots.length==3)require(slots[2]-slots[1]>=2*3600000L,"high-frequency evening opportunities remain at least two hours apart");
                }
            }
        }
        TimeZone china=TimeZone.getTimeZone("Asia/Shanghai");
        require(ReminderPolicy.isWindow(at(china,"2027-01-01T19:00:00"),"low",china),"evening begins inside low window");
        require(!ReminderPolicy.isWindow(at(china,"2027-01-01T12:15:00"),"low",china),"low does not use lunch window");
        require(ReminderPolicy.isWindow(at(china,"2027-01-01T13:30:00"),"medium",china),"lunch boundary remains usable");
        require(!ReminderPolicy.isWindow(at(china,"2027-01-01T14:00:00"),"high",china),"delayed lunch alarm cannot deliver outside window");
        require(!ReminderPolicy.isWindow(at(china,"2027-01-01T21:31:00"),"high",china),"late evening alarm skips outside window");
        for(int seed=0;seed<32;seed++){
            long[] high=ReminderPolicy.slots(at(china,"2027-01-01T00:00:00"),"high",china,seed);
            require(high.length==3&&high[2]-high[1]>=2*3600000L,"random jitter cannot collapse high-frequency spacing, seed "+seed);
        }
        long evening=at(china,"2026-12-31T23:59:59"),midnight=at(china,"2027-01-01T00:00:00");
        require(ReminderPolicy.sameDay(evening,evening-1000,china),"same local date recognized");
        require(!ReminderPolicy.sameDay(evening,midnight,china),"midnight resets date despite one-second distance");
        require(ReminderPolicy.sameDay(at(china,"2026-11-06T00:01:00"),at(china,"2026-11-06T23:59:00"),china),"same-date duplicate guard covers all 24 local hours");
        equal(ReminderPolicy.nextEligibleAfterVisit(evening,1,china),midnight,"first regular revisit starts no earlier than next local day");
        equal(ReminderPolicy.nextEligibleAfterVisit(evening,2,china),midnight,"second regular revisit starts next local day");
        require(ReminderPolicy.nextEligibleAfterVisit(evening,3,china)>=evening+72*3600000L,"third unanswered reminder cools down at least 72 hours");
        require(ReminderPolicy.nextEligibleAfterVisit(evening,6,china)>=evening+7*86400000L,"six unanswered reminders cool down at least seven days");
        require(ReminderPolicy.nextEligibleAfterVisit(evening,9,china)>=evening+14*86400000L,"nine unanswered reminders cool down at least fourteen days");
        long morning=at(china,"2027-01-01T08:00:00");
        equal(QuietHours.nextAllowed(evening,true,22*60,8*60,china),morning,"quiet hours cross midnight and year");
        equal(QuietHours.nextAllowed(morning,true,22*60,8*60,china),morning,"quiet end is immediately usable");
        long noon=at(china,"2027-01-01T12:20:00");
        equal(QuietHours.nextAllowed(noon,true,12*60,14*60,china),at(china,"2027-01-01T14:00:00"),"midday opportunity respects app quiet hours");
        TimeZone pacific=TimeZone.getTimeZone("America/Los_Angeles");
        long dst=at(pacific,"2027-03-13T23:30:00");
        equal(QuietHours.nextAllowed(dst,true,22*60,8*60,pacific),at(pacific,"2027-03-14T08:00:00"),"quiet end uses local clock across daylight-saving change");
        equal(ReminderPolicy.nextEligibleAfterVisit(at(pacific,"2027-03-14T01:30:00"),1,pacific),at(pacific,"2027-03-15T00:00:00"),"next-day eligibility follows local date across daylight-saving change");
    }
    private static long at(TimeZone zone,String local){return LocalDateTime.parse(local).atZone(zone.toZoneId()).toInstant().toEpochMilli();}
    private void require(boolean condition,String message){if(!condition)throw new AssertionError(message);checks++;}
    private void equal(long actual,long expected,String message){require(actual==expected,message+" (actual="+actual+", expected="+expected+")");}
}
