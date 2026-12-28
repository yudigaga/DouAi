package com.douai.module.analytics;

import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import com.douai.module.analytics.AnalyticsSnapshot.Rank;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Retained visit-level evidence, indexed by local start time. No work or visit identifiers escape. */
public final class RhythmEvidence {
    public static final class Action {
        public final String label, first, last;
        public final int manual, samples;
        public final boolean covered;
        Action(ReactionSummary.Metric metric,int manual,int samples,String first,String last) {
            this.label=metric.label; this.manual=manual; this.samples=samples; this.covered=metric.comparable;
            this.first=first; this.last=last;
        }
    }
    public static final class Cell {
        public final String first, last;
        public final int visits, manualVisits;
        public final List<Rank> types, topics;
        public final Map<String,Action> actions;
        Cell(Tally tally,ReactionSummary reactions) {
            first=tally.first; last=tally.last;
            visits=tally.visits; manualVisits=tally.manualVisits;
            types=rank(tally.types); topics=rank(tally.topics);
            Map<String,Action> counts=new LinkedHashMap<>();
            for(int i=0;i<reactions.metrics.size();i++){
                var metric=reactions.metrics.get(i);
                if(tally.samples[i]>0) counts.put(metric.positive,new Action(metric,tally.manual[i],tally.samples[i],
                        tally.actionFirst[i],tally.actionLast[i]));
            }
            actions=java.util.Collections.unmodifiableMap(counts);
        }
        private static List<Rank> rank(Map<String,Integer> counts) {
            List<Rank> rows=new ArrayList<>(counts.size());
            counts.forEach((k,v)->rows.add(new Rank(k,v)));
            rows.sort(Comparator.comparingLong((Rank r)->r.count).reversed().thenComparing(r->r.label));
            return List.copyOf(rows);
        }
    }

    private final Map<String,Cell> dates;
    private final Cell[] slots;
    private final Set<String> complete;
    private final boolean[] covered;
    public final boolean detailGap;
    private RhythmEvidence(Map<String,Cell> dates,Cell[] slots,Set<String> complete,boolean[] covered,boolean gap) {
        this.dates=dates; this.slots=slots; this.complete=complete; this.covered=covered; this.detailGap=gap;
    }
    static RhythmEvidence empty() { return new RhythmEvidence(Map.of(),new Cell[192],Set.of(),new boolean[7],false); }
    public Cell day(String day) { return dates.get(day); }
    public Cell cell(int weekday,int hour) { return slots[weekday*24+hour]; }
    public Cell hour(int hour) { return slots[168+hour]; }
    public boolean completeDay(String day) { return complete.contains(day); }
    public boolean completeWeekday(int weekday) { return covered[weekday]; }

    static RhythmEvidence read(SQLiteDatabase db, LocalDate start, LocalDate end, LocalDate today, ZoneId zone,
                               PortraitEvidenceQuery.Gaps gaps, ReactionSummary reactions) {
        Set<String> complete=new HashSet<>();
        boolean[] covered=new boolean[7];
        int[] totalDays=new int[7], fullDays=new int[7];
        // One ordered boundary scan avoids a query for every day in the 365-day report.
        try(Cursor c=db.rawQuery("SELECT ts,enabled FROM collection_boundaries WHERE ts<? ORDER BY ts,id",
                new String[]{Long.toString(end.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli())})){
            boolean next=c.moveToFirst(), enabled=false;
            for(LocalDate d=start;!d.isAfter(end);d=d.plusDays(1)){
                long from=d.atStartOfDay(zone).toInstant().toEpochMilli();
                long until=d.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli();
                while(next && c.getLong(0)<=from){enabled=c.getInt(1)==1;next=c.moveToNext();}
                boolean intact=enabled && d.isBefore(today) && !gaps.affectsViews(d,d);
                while(next && c.getLong(0)<until){
                    enabled=c.getInt(1)==1;
                    intact&=enabled;
                    next=c.moveToNext();
                }
                int weekday=d.getDayOfWeek().getValue()-1;
                totalDays[weekday]++;
                if(intact){complete.add(d.toString());fullDays[weekday]++;}
            }
        }
        for(int i=0;i<7;i++) covered[i]=totalDays[i]>0 && totalDays[i]==fullDays[i];
        LocalDate first=today.minusDays(LocalAnalytics.VISIT_RETENTION_DAYS-1L);
        if(first.isBefore(start)) first=start;
        boolean hasHour=false, hasAd=false;
        try(Cursor c=db.rawQuery("PRAGMA table_info(visits)",null)){
            while(c.moveToNext()){
                if("hour".equals(c.getString(1)))hasHour=true;
                if("is_ad".equals(c.getString(1)))hasAd=true;
            }
        }
        if(!hasHour || first.isAfter(end)) return new RhythmEvidence(Map.of(),new Cell[192],complete,covered,true);
        boolean detailGap=gaps.affectsActions(first,end)||!PortraitEvidenceQuery.covered(db,first,end,zone);
        if(PortraitEvidenceQuery.hasTable(db,"source_coverage")){
            try(Cursor c=db.rawQuery("SELECT 1 FROM source_coverage WHERE source='visits' AND trimmed_before>=?",
                    new String[]{Long.toString(first.atStartOfDay(zone).toInstant().toEpochMilli())})){
                detailGap|=c.moveToFirst();
            }
        }
        Map<String,Tally> dates=new HashMap<>();
        Tally[] slots=new Tally[192];
        String sql="SELECT v.rowid,v.day,v.hour,v.token,v.type,t.topic FROM visits v "
                +"LEFT JOIN visit_topics t ON t.token=v.token WHERE v.day BETWEEN ? AND ? AND v.token<>'' "
                +(hasAd?"AND COALESCE(v.is_ad,0)<>1 ":"")+"ORDER BY v.rowid";
        try(Cursor c=db.rawQuery(sql,new String[]{first.toString(),end.toString()})){
            long prior=Long.MIN_VALUE;
            Tally day=null, cell=null, hour=null;
            while(c.moveToNext()){
                long row=c.getLong(0);
                if(row!=prior){
                    int h=c.getInt(2);
                    if(c.isNull(2) || h<0 || h>=24)continue;
                    prior=row;
                    String date=c.getString(1),token=c.getString(3);
                    day=dates.computeIfAbsent(date,d->new Tally(reactions.metrics.size(), LocalDate.parse(d).getDayOfWeek().getValue()-1));
                    int index=day.weekday*24+h;
                    if(slots[index]==null)slots[index]=new Tally(reactions.metrics.size(),day.weekday);
                    if(slots[168+h]==null)slots[168+h]=new Tally(reactions.metrics.size(),-1);
                    cell=slots[index]; hour=slots[168+h];
                    String type=LocalAnalytics.typeLabel(c.getString(4));
                    day.add(date,type); cell.add(date,type); hour.add(date,type);
                    boolean acted=false;
                    for(int i=0;i<reactions.metrics.size();i++){
                        var metric=reactions.metrics.get(i);
                        if(!metric.samples.contains(token))continue;
                        boolean manual=metric.manual.contains(token);
                        day.action(i,date,manual); cell.action(i,date,manual); hour.action(i,date,manual);
                        acted|=manual;
                    }
                    if(acted){day.manualVisits++;cell.manualVisits++;hour.manualVisits++;}
                }
                if(!c.isNull(5)){
                    String topic=c.getString(5);
                    day.topics.merge(topic,1,Integer::sum);
                    cell.topics.merge(topic,1,Integer::sum);
                    hour.topics.merge(topic,1,Integer::sum);
                }
            }
        }
        Map<String,Cell> byDate=new HashMap<>();
        dates.forEach((k,v)->byDate.put(k,new Cell(v,reactions)));
        Cell[] frozen=new Cell[slots.length];
        for(int i=0;i<slots.length;i++)if(slots[i]!=null)frozen[i]=new Cell(slots[i],reactions);
        return new RhythmEvidence(byDate,frozen,complete,covered,detailGap);
    }

    private static final class Tally {
        final Map<String,Integer> topics=new HashMap<>(),types=new HashMap<>();
        final int[] samples,manual;
        final String[] actionFirst,actionLast;
        final int weekday;
        int visits,manualVisits;
        String first,last;
        Tally(int size,int weekday){
            samples=new int[size]; manual=new int[size]; this.weekday=weekday;
            actionFirst=new String[size];actionLast=new String[size];
        }
        void action(int index,String date,boolean acted) {
            samples[index]++;
            if(acted)manual[index]++;
            if(actionFirst[index]==null || date.compareTo(actionFirst[index])<0)actionFirst[index]=date;
            if(actionLast[index]==null || date.compareTo(actionLast[index])>0)actionLast[index]=date;
        }
        void add(String date,String type){
            if(first==null||first.compareTo(date)>0)first=date;
            if(last==null||last.compareTo(date)<0)last=date;
            visits++;
            types.merge(type,1,Integer::sum);
        }
    }
}
