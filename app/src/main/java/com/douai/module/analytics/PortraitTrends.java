package com.douai.module.analytics;

import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import com.douai.module.analytics.AnalyticsSnapshot.Rank;
import com.douai.module.analytics.PortraitSnapshot.Comparison;
import com.douai.module.analytics.PortraitSnapshot.Movement;
import com.douai.module.analytics.PortraitSnapshot.Ranked;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.*;

/** Adjacent, finished calendar windows over day summaries. Detail retention does not limit these counts. */
final class PortraitTrends {
    private PortraitTrends() {}

    static Comparison comparison(SQLiteDatabase db, LocalDate start, LocalDate end, long earliest,
            ZoneId zone, LocalDate today) {
        if (start.equals(end)) return Comparison.empty();
        long length = ChronoUnit.DAYS.between(start, end) + 1;
        LocalDate last = end.isBefore(today) ? end : today.minusDays(1);
        LocalDate split = last.minusDays(length - 1);
        LocalDate first = split.minusDays(length);
        var gaps = new PortraitEvidenceQuery.Gaps(db, zone);
        Period before = new Period(db, first, split.minusDays(1), earliest, zone, today, gaps);
        Period after = new Period(db, split, last, earliest, zone, today, gaps);
        List<String> matched = new ArrayList<>();
        List<String> limits = new ArrayList<>();
        if (!before.viewsCovered || !after.viewsCovered) limits.add("浏览采集有缺口或超出可追溯范围");
        if (!before.featuresCovered || !after.featuresCovered) limits.add("功能采集有缺口或超出可追溯范围");
        String limitation = "以已结束的等长自然日对照。"
                + (limits.isEmpty() ? "采集不覆盖所有页面。" : String.join("，",limits)+"，相关指标仅列保留计数。")
                + "次数变化不能直接归因为兴趣变化。";
        List<Movement> topics = match("话题", before.topics, after.topics, before.viewsCovered, after.viewsCovered, matched);
        List<Movement> authors = match("作者", before.authors, after.authors, before.viewsCovered, after.viewsCovered, matched);
        return new Comparison(split.toString(), last.toString(), first.toString(), split.minusDays(1).toString(),
                after.views, before.views, after.features, before.features,
                after.types, before.types, after.viewsCovered, before.viewsCovered, limitation,
                after.topics.head(), before.topics.head(), after.authors.head(), before.authors.head(),
                after.featuresCovered, before.featuresCovered, matched, topics, authors);
    }

    private static final class Period {
        long views, features;
        final boolean viewsCovered, featuresCovered;
        final Distribution topics = new Distribution(), authors = new Distribution();
        final List<Rank> types = new ArrayList<>();

        Period(SQLiteDatabase db, LocalDate first, LocalDate last, long earliest, ZoneId zone,
                LocalDate today, PortraitEvidenceQuery.Gaps gaps) {
            boolean covered = earliest > 0 && earliest <= first.atStartOfDay(zone).toInstant().toEpochMilli()
                    && !first.isBefore(today.minusDays(LocalAnalytics.RETENTION_DAYS - 1L))
                    && PortraitEvidenceQuery.covered(db, first, last, zone);
            viewsCovered = covered && !gaps.affectsViews(first,last);
            featuresCovered = covered && !gaps.matches(first,last,Set.of("summary","events"));
            String[] dates = {first.toString(), last.toString()};
            try (Cursor c = db.rawQuery("SELECT SUM(views),SUM(features) FROM daily WHERE day BETWEEN ? AND ?", dates)) {
                c.moveToFirst();
                views = c.getLong(0);
                features = c.getLong(1);
            }
            try (Cursor c = db.rawQuery("SELECT kind,item_key,MAX(label),SUM(count) AS n,COUNT(*),MAX(count) "
                    + "FROM ranks WHERE day BETWEEN ? AND ? AND kind IN ('topic','author','type') AND count>0 "
                    + "GROUP BY kind,item_key ORDER BY kind,n DESC,MAX(label),item_key", dates)) {
                while(c.moveToNext()) {
                    String kind = c.getString(0), label = c.getString(2);
                    if ("type".equals(kind)) {
                        types.add(new Rank(label,c.getLong(3)));
                    } else if (!"author".equals(kind) || !"未识别作者".equals(label)) {
                        Distribution distribution = "topic".equals(kind) ? topics : authors;
                        distribution.add(c.getString(1), new Item(label,c.getLong(3),c.getInt(4),c.getLong(5)));
                    }
                }
            }
        }
    }

    private static final class Distribution {
        final Map<String,Item> items = new LinkedHashMap<>();
        long total;
        Item last;

        void add(String key,Item item) {
            item.rank=items.size()+1;
            if(last!=null && last.count==item.count) {
                item.rank=last.rank;
                last.tied=item.tied=true;
            }
            items.put(key,item);
            last=item;
            total += item.count;
        }
        Ranked at(String key,boolean covered) {
            Item item=items.get(key);
            if(item==null)return new Ranked(0,0,0,total,0,false,covered);
            return new Ranked(item.rank,item.days,item.count,total,item.peak,item.tied,covered);
        }

        List<Rank> head() {
            List<Rank> shown = new ArrayList<>();
            long tail = total;
            for (Item item : items.values()) {
                if (shown.size() == 8) break;
                shown.add(new Rank(item.label,item.count));
                tail -= item.count;
            }
            if (tail > 0) shown.add(new Rank("其他（"+(items.size()-8)+" 类）",tail));
            return shown;
        }

        String describe(String key) {
            Item item = items.get(key);
            if (item == null) return "未见记录";
            return item.count+"/"+total+"（"+PortraitMetrics.percent((double)item.count/total)+"）"
                    +" · "+item.days+" 天 · 峰日占 "+PortraitMetrics.percent((double)item.peak/item.count);
        }
    }

    private static final class Item {
        final String label;
        final long count, peak;
        final int days;
        int rank;
        boolean tied;
        Item(String label,long count,int days,long peak) {
            this.label=label;this.count=count;this.days=days;this.peak=peak;
        }
    }

    private static List<Movement> match(String kind, Distribution before, Distribution after,
                                        boolean oldCovered,boolean newCovered,List<String> lines) {
        Set<String> leaders = new LinkedHashSet<>(), shown = new LinkedHashSet<>();
        for (Distribution side : List.of(after,before)) {
            if (!side.items.isEmpty()) leaders.add(side.items.keySet().iterator().next());
            side.items.keySet().stream().limit(8).forEach(shown::add);
        }
        List<Movement> result=new ArrayList<>();
        Map<String,Integer> names=new HashMap<>(), cursors=new HashMap<>();
        for(String key:shown) names.merge(after.items.getOrDefault(key,before.items.get(key)).label,1,Integer::sum);
        for (String key : shown) {
            Item item = after.items.containsKey(key) ? after.items.get(key) : before.items.get(key);
            String label=item.label;
            if(names.get(label)>1)label+="（"+cursors.merge(label,1,Integer::sum)+"）";
            result.add(new Movement(label,before.at(key,oldCovered),after.at(key,newCovered)));
            if(leaders.contains(key))lines.add(kind+" · "+label+"\n"+before.describe(key)+" → "+after.describe(key));
        }
        return result;
    }

    static void append(List<String> details, String label, Comparison period) {
        if (period == null || period.currentStart.isEmpty()) return;
        details.add(label+"  "+period.previousStart+" 至 "+period.previousEnd+" → "
                +period.currentStart+" 至 "+period.currentEnd+"\n浏览 "+period.previousViews+" → "
                +period.currentViews+" 次，功能 "+period.previousFeatures+" → "+period.currentFeatures+" 次。"
                +period.limitation);
        details.addAll(period.matchedRanks);
    }

    static void history(SQLiteDatabase db,Comparison selected,LocalDate today,ZoneId zone,
            PortraitEvidenceQuery.Gaps gaps,List<String> weekly,List<String> monthly) {
        LocalDate start=LocalDate.parse(selected.currentStart), end=LocalDate.parse(selected.currentEnd);
        LocalDate cutoff=today.minusDays(LocalAnalytics.RETENTION_DAYS-1L);
        if(start.isBefore(cutoff))start=cutoff;
        if(ChronoUnit.DAYS.between(start,end)+1<21)return;
        // Select a fixed subject over the whole window, not a different leader in each period.
        History topics=new History(db,start,end,"topic"),authors=new History(db,start,end,"author");
        if(topics.daily.isEmpty()&&authors.daily.isEmpty())return;
        for(int width:new int[]{7,30}){
            int periods=(int)(ChronoUnit.DAYS.between(start,end)+1)/width;
            if(periods<3)continue;
            for(int i=periods-1;i>=0;i--){
                LocalDate last=end.minusDays((long)i*width), first=last.minusDays(width-1);
                boolean covered=PortraitEvidenceQuery.covered(db,first,last,zone)&&!gaps.affectsViews(first,last);
                String text=first+" 至 "+last+(covered?"":" · 覆盖不足，仅列保留记录")
                        +topics.line(first,last)+authors.line(first,last);
                (width==7?weekly:monthly).add(text);
            }
        }
    }

    private static final class History {
        final NavigableMap<LocalDate,long[]> daily=new TreeMap<>();
        String name;

        History(SQLiteDatabase db,LocalDate from,LocalDate to,String kind){
            String filter=" FROM ranks WHERE kind=? AND day BETWEEN ? AND ? AND count>0"
                    +("author".equals(kind)?" AND label<>'未识别作者'":"");
            String key;
            try(Cursor c=db.rawQuery("SELECT item_key,MAX(label)"+filter
                    +" GROUP BY item_key ORDER BY SUM(count) DESC,item_key LIMIT 1",
                    new String[]{kind,from.toString(),to.toString()})){
                if(!c.moveToFirst())return;
                key=c.getString(0);
                name=("author".equals(kind)?"作者 · ":"话题 · ")+c.getString(1);
            }
            try(Cursor c=db.rawQuery("SELECT day,SUM(CASE WHEN item_key=? THEN count ELSE 0 END),SUM(count)"
                    +filter+" GROUP BY day",new String[]{key,kind,from.toString(),to.toString()})){
                while(c.moveToNext())daily.put(LocalDate.parse(c.getString(0)),new long[]{c.getLong(1),c.getLong(2)});
            }
        }

        String line(LocalDate first,LocalDate last){
            if(daily.isEmpty())return "";
            long n=0,total=0,peak=0;int days=0;
            for(long[] row:daily.subMap(first,true,last,true).values()){
                if(row[0]>0)days++;
                n+=row[0];total+=row[1];peak=Math.max(peak,row[0]);
            }
            String prefix="\n"+name+"   ";
            if(n==0)return prefix+(total==0?"缺少可用记录":"未见记录");
            return prefix+n+"/"+total+"（"+PortraitMetrics.percent((double)n/total)+"）"
                    +" · "+days+" 天 · 峰日占 "+PortraitMetrics.percent((double)peak/n);
        }
    }
}
