package com.douai.module.analytics;

import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;

/** Reads retained evidence; older rows lack sequence and loss-location evidence. */
final class PortraitEvidenceQuery {
    private static final String[] ACTIONS={"save_media:entry","copy_text:success"};
    private static final List<String> LIMITS=List.of("仅表示保留片段中记录到的操作；明细最多30天，历史完整性未知。","话题可重叠；无标签片段不进入话题对照。无记录不等于没有行为。");
    static PortraitEvidence read(SQLiteDatabase db,LocalDate start,LocalDate end){
        return read(db,start,end,end);
    }
    static PortraitEvidence read(SQLiteDatabase db,LocalDate start,LocalDate end,LocalDate today){
        return read(db,start,end,today,ZoneId.systemDefault(),null,null,null);
    }
    static PortraitEvidence read(SQLiteDatabase db,LocalDate start,LocalDate end,LocalDate today,ZoneId zone,
            PortraitSnapshot.Comparison comparison,PortraitSnapshot.Comparison week,PortraitSnapshot.Comparison month){
        if(end.isBefore(start))throw new IllegalArgumentException("Invalid evidence window");
        if(start.isBefore(end.minusDays(364)))start=end.minusDays(364);
        String[] range={start.toString(),end.toString()};
        Map<String,Long> views=new TreeMap<>();
        try(Cursor c=db.rawQuery("SELECT day,SUM(views) FROM daily WHERE day BETWEEN ? AND ? GROUP BY day",range)){while(c.moveToNext())views.put(c.getString(0),c.getLong(1));}
        int browseDays=(int)views.values().stream().filter(v->v>0).count();
        Map<String,Map<String,Long>> counts=new TreeMap<>();Map<String,String> labels=new HashMap<>();
        try(Cursor c=db.rawQuery("SELECT item_key,MAX(label),day,SUM(count) FROM ranks WHERE kind='topic' AND day BETWEEN ? AND ? GROUP BY item_key,day ORDER BY item_key,day",range)){
            while(c.moveToNext()){String key=c.getString(0);labels.put(key,c.getString(1));counts.computeIfAbsent(key,k->new HashMap<>()).put(c.getString(2),c.getLong(3));}}
        Map<String,Long> occurrences=new HashMap<>();
        List<PortraitEvidence.Topic> ranked=new ArrayList<>();
        for(var entry:counts.entrySet()){
            long total=0,peak=0;int appearances=0;
            for(var day:entry.getValue().entrySet()){
                long n=day.getValue();total+=n;peak=Math.max(peak,n);
                occurrences.merge(day.getKey(),n,Long::sum);
                if(n>0&&views.getOrDefault(day.getKey(),0L)>0)appearances++;
            }
            ranked.add(new PortraitEvidence.Topic("topic:"+entry.getKey(),labels.get(entry.getKey()),total,appearances,browseDays,total==0?0:(double)peak/total,List.of()));
        }
        ranked.sort(Comparator.comparingLong((PortraitEvidence.Topic t)->t.total).reversed().thenComparing(t->t.id));
        Gaps gaps=new Gaps(db,zone);
        boolean viewLoss=gaps.affectsViews(start,end);
        List<PortraitEvidence.Topic> focus=viewLoss?List.of():chooseTopicFocus(ranked,browseDays);
        // Select from the whole population. Only materialise daily series for the displayed examples.
        Set<PortraitEvidence.Topic> displayed=new HashSet<>(focus);
        for(PortraitEvidence.Topic t:ranked){if(displayed.size()==8)break;displayed.add(t);}
        List<PortraitEvidence.Topic> topics=new ArrayList<>();
        for(PortraitEvidence.Topic t:ranked)if(displayed.contains(t)){
            Map<String,Long> perDay=counts.get(t.id.substring("topic:".length()));
            List<PortraitEvidence.TopicDay> days=new ArrayList<>();
            for(LocalDate d=start;!d.isAfter(end);d=d.plusDays(1)){
                String date=d.toString();days.add(new PortraitEvidence.TopicDay(date,perDay.getOrDefault(date,0L),views.get(date),occurrences.get(date)));
            }
            topics.add(new PortraitEvidence.Topic(t.id,t.label,t.total,t.appearanceDays,browseDays,t.peakDayShare,days));
        }
        // Fetch complete bounded raw relations once, never reconstruct from ranked joint tiles.
        LocalDate detailStart=start.isBefore(today.minusDays(29))?today.minusDays(29):start;
        String[] detailRange={detailStart.toString(),end.toString()};
        // Include an adjacent comparison week when the selected view is only seven days.
        LocalDate scanStart=detailStart;
        if(java.time.temporal.ChronoUnit.DAYS.between(start,end)>=6){
            LocalDate last=end.isBefore(today)?end:today.minusDays(1),first=last.minusDays(13);
            if(!first.isBefore(today.minusDays(29))&&first.isBefore(scanStart))scanStart=first;
        }
        Samples samples=new Samples(db,scanStart,end,zone);
        boolean detailCovered=covered(db,detailStart,end,zone)&&retained(db,detailStart,zone)&&!gaps.affectsActions(detailStart,end);
        List<String> actionLimits=new ArrayList<>(LIMITS);
        if(!detailCovered) actionLimits.add("采集起点、队列丢失或明细裁剪影响本窗口；仅展示保留样本。");
        ReactionSummary reactions=ReactionSummary.read(db,detailStart,end,zone,gaps);
        List<PortraitEvidence.ActionRate> rates=samples.actionRates(db,detailRange,detailCovered,actionLimits,reactions,ranked);
        PortraitEvidence.Decomposition decomposition=decompose(db,start,end,today,gaps,samples,zone);
        PortraitMetrics.Candidates choices=new PortraitMetrics.Candidates();
        if(focus.size()==1){
            PortraitEvidence.Topic t=focus.get(0);
            String title=t.label+"："+t.total+" 次，覆盖 "+t.appearanceDays+" / "+browseDays+" 个浏览日";
            choices.add(new PortraitEvidence.Observation(t.id,"topic",title,
                    "峰日占本话题出现总次数的 "+PortraitMetrics.percent(t.peakDayShare)+"。",
                    "有浏览的自然日","浏览日",range[0],range[1],(long)t.appearanceDays,(long)browseDays,null,
                    t.id,"topic:"+range[0]+":"+range[1],List.of("只描述有记录的日期。话题可重叠，不能据此判断喜好。")),
                    4,t.appearanceDays,1-t.peakDayShare);
        }
        if(focus.size()==2){
            Set<String> observedDays=new HashSet<>();
            for(var topic:focus)observedDays.addAll(counts.get(topic.id.substring("topic:".length())).keySet());
            addTopicContrast(focus.get(0),focus.get(1),browseDays,observedDays.size(),range,choices);
        }
        for(var r:rates)if(r.eligible && r.differencePoints != 0){
            String body="带「"+r.topic+"」标签的片段中，"+r.label+" "+r.withTopic.numerator+"/"+r.withTopic.denominator
                    +"；不含该话题但有其他已识别话题的片段中，"+r.label+" "+r.withoutTopic.numerator+"/"+r.withoutTopic.denominator+"。";
            choices.add(new PortraitEvidence.Observation(r.id,"action",r.topic+"与其他已识别话题的"+r.label+"记录",
                    body,"不含此话题且有其他已识别话题的片段","片段",r.startDate,r.endDate,
                    r.withTopic.numerator,r.withTopic.denominator,r.withTopic.uniqueWorks,r.id,
                    "visits:"+r.startDate+":"+r.endDate,r.coverage),
                    3,Math.min(r.withTopic.sampleDays,r.withoutTopic.sampleDays),Math.abs(r.differencePoints)/100);
        }
        samples.reactionHighlights(reactions,rates,choices);
        if(!gaps.matches(detailStart,end,Set.of("ai")))addExploration(db,detailRange,choices);
        if(decomposition.available && decomposition.differencePoints!=0){
            var d=decomposition;
            String body=String.format(Locale.ROOT,"%s 至 %s：%d/%d（%.1f%%）→ %s 至 %s：%d/%d（%.1f%%）。构成 %+.2f 个百分点，类内 %+.2f 个百分点，总差 %+.2f 个百分点。",
                    d.previousStart,d.previousEnd,d.previous.numerator,d.previous.denominator,100*d.previous.rate,
                    d.currentStart,d.currentEnd,d.current.numerator,d.current.denominator,100*d.current.rate,
                    d.compositionPoints,d.withinPoints,d.differencePoints);
            choices.add(new PortraitEvidence.Observation("decomposition:save_media:entry","change","保存入口记录率的两期变化",
                    body,"相邻完整7日窗","百分点",d.previousStart,d.currentEnd,null,null,null,
                    "save_media:entry","visits:"+d.previousStart+":"+d.currentEnd,List.of(d.limitation)),
                    3,Math.min(d.previous.sampleDays,d.current.sampleDays),Math.abs(d.differencePoints)/100);
        }
        List<String> coverage=new ArrayList<>(LIMITS);
        if(viewLoss)coverage.add("所选日期有浏览汇总缺口，按保留计数展示。");
        if(gaps.any(detailStart,end))coverage.add("此明细窗口可能有队列拒绝的记录；仅按保留数据展示。");
        List<PortraitEvidence.StageCount> stages=new ArrayList<>();List<PortraitEvidence.FlowPath> paths=new ArrayList<>();
        boolean legacyAi=readFlows(db,detailRange,stages,paths);
        List<PortraitEvidence.Familiarity> familiarity=readFamiliarity(db,detailRange,samples,gaps,zone);
        for(var f:familiarity)if(f.eligible && !f.familiar.median.equals(f.unseen.median)){
            String body=LocalAnalytics.typeLabel(f.type)+" · "+("manual".equals(f.source)?"手动":"自动")+"到达。近期遇见 "
                    +f.familiar.n+" 个作品日，中位 "+f.familiar.median+" 毫秒；没有保留相遇记录 "+f.unseen.n
                    +" 个作品日，中位 "+f.unseen.median+" 毫秒；排除 "+f.excluded+" 段。";
            choices.add(new PortraitEvidence.Observation(f.id,"familiarity","近期重逢与可见停留",body,
                    "前28天作品日记录","作品日",detailRange[0],detailRange[1],f.familiar.n,f.familiar.n+f.unseen.n,
                    null,f.id,"work_days:"+detailRange[0]+":"+detailRange[1],f.coverage),3,PortraitEvidence.MIN_GROUP_DAYS,
                    Math.abs(f.familiar.median-f.unseen.median)/Math.max(f.familiar.median,f.unseen.median));
        }
        List<String> details=new ArrayList<>();
        if(!views.isEmpty())addRhythm(details,views,range);
        if(!viewLoss && browseDays>=PortraitEvidence.MIN_BROWSE_DAYS)
            addDimensions(db,range,views,browseDays,choices);
        if(comparison!=null && browseDays>=PortraitEvidence.MIN_BROWSE_DAYS)addTrend(comparison,choices);
        if(!start.equals(end)){
            if(java.time.temporal.ChronoUnit.DAYS.between(start,end)>=6)PortraitTrends.append(details,"7 日对照",week);
            if(java.time.temporal.ChronoUnit.DAYS.between(start,end)>=29)PortraitTrends.append(details,"30 日对照",month);
        }
        if(samples.detailCount>0)details.add("标签覆盖 · "+detailRange[0]+" 至 "+detailRange[1]+"，"
                +samples.taggedCount+"/"+samples.detailCount+" 个保留片段带标签，同一片段只计一次。");
        List<PortraitEvidence.Observation> candidates=choices.ranked();
        boolean hasDetailWindow=!detailStart.isAfter(end);
        List<String> weekly=new ArrayList<>(),monthly=new ArrayList<>();
        if(comparison!=null && !start.equals(end) && browseDays>0){
            PortraitTrends.history(db,comparison,today,zone,gaps,weekly,monthly);
        }
        return new PortraitEvidence(range[0],range[1],browseDays,topics,rates,decomposition,
                PortraitMetrics.highlights(candidates,""),coverage,stages,paths,familiarity,
                hasDetailWindow?detailRange[0]:"",hasDetailWindow?detailRange[1]:"",legacyAi,candidates,details,
                hasDetailWindow?BrowsingBehavior.read(db,detailStart,end,zone,gaps,reactions):BrowsingBehavior.empty(),weekly,monthly,
                samples.interactions,RhythmEvidence.read(db,start,end,today,zone,gaps,reactions));
    }
    private static void addDimensions(SQLiteDatabase db,String[] range,Map<String,Long> views,int browseDays,
            PortraitMetrics.Candidates choices) {
        long total=views.values().stream().mapToLong(Long::longValue).sum();
        if(total<PortraitEvidence.MIN_GROUP_VISITS)return;
        String sample="daily:"+range[0]+":"+range[1];
        for(String kind:List.of("author","type")){
            boolean author="author".equals(kind);
            String label=null;
            int days=0;
            long count=0,denominator=0;
            try(Cursor c=db.rawQuery("SELECT MAX(label),SUM(count) AS n,COUNT(DISTINCT day) FROM ranks "
                    +"WHERE day BETWEEN ? AND ? AND kind=? AND count>0 GROUP BY item_key "
                    +"ORDER BY n DESC,MAX(label),item_key", new String[]{range[0],range[1],kind})){
                while(c.moveToNext()){
                    String name=c.getString(0);
                    if(author&&"未识别作者".equals(name))continue;
                    if(label==null){label=name;count=c.getLong(1);days=c.getInt(2);}
                    denominator+=c.getLong(1);
                }
            }
            if(label==null||days<PortraitEvidence.MIN_BROWSE_DAYS||count<PortraitEvidence.MIN_TOPIC_COUNT)continue;
            if(author&&denominator<PortraitEvidence.MIN_GROUP_VISITS)continue;
            if(!author){denominator=total;if(label.equals(LocalAnalytics.typeLabel("unknown")))continue;}
            String type=author?"authors":"types";
            String base=author?"已识别作者记录":"浏览记录";
            String limit=author?"排除未识别作者。接触次数无法说明关注或喜爱程度。":"只按被选中的作品统计，无法说明实际观看时长。";
            double share=PortraitMetrics.ratio(count,denominator);
            choices.add(new PortraitEvidence.Observation(type+":leading",type,
                    (author?"接触最多的作者 · ":"最常出现的作品类型 · ")+label,
                    "在 "+browseDays+" 个浏览日里出现 "+days+" 天，占"+base+"的 "+count+"/"+denominator
                            +"（"+PortraitMetrics.percent(share)+"）。",base,"次",range[0],range[1],count,denominator,null,
                    type,sample,List.of(limit)),2,days,share);
        }
        if(!hasTable(db,"hours"))return;
        try(Cursor c=db.rawQuery("SELECT hour,SUM(count) AS n,COUNT(DISTINCT day) FROM hours "
                +"WHERE day BETWEEN ? AND ? AND count>0 GROUP BY hour ORDER BY n DESC,hour LIMIT 1",range)){
            if(!c.moveToFirst()||c.getInt(2)<PortraitEvidence.MIN_BROWSE_DAYS||c.getLong(1)<PortraitEvidence.MIN_TOPIC_COUNT)return;
            long n=c.getLong(1);
            int days=c.getInt(2);
            choices.add(new PortraitEvidence.Observation("hours:peak","hours",
                    String.format(Locale.ROOT,"浏览次数最多的时段 · %02d:00–%02d:59",c.getInt(0),c.getInt(0)),
                    "这个时段有 "+days+"/"+browseDays+" 天记录到浏览，共 "+n+"/"+total+" 次。",
                    "各小时的浏览次数","次",range[0],range[1],n,total,null,"hours",sample,
                    List.of("按作品选中的本地小时统计，不将跨小时的可见时长归入起始时段。")),
                    2,days,PortraitMetrics.ratio(n,total));
        }
    }

    private static void addRhythm(List<String> details,Map<String,Long> views,String[] range){
        int[] days=new int[2];long[] sums=new long[2];
        for(var entry:views.entrySet())if(entry.getValue()>0){
            int group=LocalDate.parse(entry.getKey()).getDayOfWeek().getValue()<=5?0:1;
            days[group]++;
            sums[group]+=entry.getValue();
        }
        if(days[0]+days[1]==0)return;
        StringBuilder rhythm=new StringBuilder(range[0]+" 至 "+range[1]+" · 仅计有浏览记录的日期");
        for(int i=0;i<2;i++){
            rhythm.append(i==0?"\n工作日 ":"\n周末 ");
            if(days[i]==0)rhythm.append("无浏览样本");
            else rhythm.append(days[i]).append(" 天，").append(sums[i]).append(" 次，日均 ")
                    .append(String.format(Locale.ROOT,"%.1f 次",(double)sums[i]/days[i]));
        }
        details.add(rhythm.toString());
    }

    private static void addTrend(PortraitSnapshot.Comparison c,PortraitMetrics.Candidates choices){
        if(!c.currentViewsComplete||!c.previousViewsComplete||c.currentViews==c.previousViews
                ||Math.min(c.currentViews,c.previousViews)<PortraitEvidence.MIN_GROUP_VISITS)return;
        String body=c.previousStart+" 至 "+c.previousEnd+" 有 "+c.previousViews+" 次浏览，"
                +c.currentStart+" 至 "+c.currentEnd+" 有 "+c.currentViews+" 次浏览。";
        choices.add(new PortraitEvidence.Observation("trend:views","trend","两个完整时段的浏览次数",
                body,"前后等长自然日","次",c.previousStart,c.currentEnd,null,null,null,
                "trend","views:"+c.previousStart+":"+c.currentEnd,List.of(c.limitation)),3,PortraitEvidence.MIN_BROWSE_DAYS,
                (double)Math.abs(c.currentViews-c.previousViews)/Math.max(c.currentViews,c.previousViews));
    }

    private static List<PortraitEvidence.Topic> chooseTopicFocus(List<PortraitEvidence.Topic> ranked,int browseDays){
        if(ranked.isEmpty()||browseDays==0)return List.of();
        Comparator<PortraitEvidence.Topic> byDays=Comparator.comparingInt((PortraitEvidence.Topic t)->t.appearanceDays).thenComparingLong(t->t.total).thenComparing(t->t.id,Comparator.reverseOrder());
        if(browseDays>=PortraitEvidence.MIN_BROWSE_DAYS){
            // Totals descend: among earlier topics within 20%, only the min/max day counts can win.
            NavigableSet<PortraitEvidence.Topic> comparable=new TreeSet<>(byDays);
            int left=0,best=1;PortraitEvidence.Topic broad=null,brief=null;
            for(PortraitEvidence.Topic t:ranked){
                if(t.total<PortraitEvidence.MIN_TOPIC_COUNT)break;
                while(!comparable.isEmpty()&&t.total<.8*ranked.get(left).total)comparable.remove(ranked.get(left++));
                if(!comparable.isEmpty())for(PortraitEvidence.Topic other:List.of(comparable.first(),comparable.last())){
                    int difference=Math.abs(other.appearanceDays-t.appearanceDays);
                    if(difference>best){best=difference;broad=other.appearanceDays>t.appearanceDays?other:t;brief=broad==t?other:t;}
                }
                comparable.add(t);
            }
            if(broad!=null)return List.of(broad,brief);
        }
        return ranked.stream().filter(t->t.total>=PortraitEvidence.MIN_TOPIC_COUNT
                &&t.appearanceDays>=PortraitEvidence.MIN_BROWSE_DAYS&&t.peakDayShare<=.8)
                .max(byDays).map(List::of).orElse(List.of());
    }
    private static void addTopicContrast(PortraitEvidence.Topic broad,PortraitEvidence.Topic brief,int browseDays,int observedDays,String[] range,PortraitMetrics.Candidates selected){
        String title=(broad.total==brief.total?"同样 "+broad.total+" 次":"次数相近")+"，一个贯穿 "+broad.appearanceDays+" 天，一个集中在 "+brief.appearanceDays+" 天";
        String body=broad.label+"："+broad.total+" 次，出现在 "+broad.appearanceDays+" / "+browseDays+" 个浏览日；"+brief.label+"："+brief.total+" 次，出现在 "+brief.appearanceDays+" / "+browseDays+" 个浏览日。比较基于同一范围的 "+browseDays+" 个浏览日；话题可能重叠，次数不相加。";
        selected.add(new PortraitEvidence.Observation("topic:contrast:"+broad.id+":"+brief.id,"topic",title,body,brief.label,"浏览日",range[0],range[1],(long)broad.appearanceDays,(long)browseDays,null,broad.id,"topic:"+range[0]+":"+range[1],List.of("这是出现节奏的描述，不代表偏好强度或统计显著。"),brief.id),
                5,observedDays,(double)(broad.appearanceDays-brief.appearanceDays)/browseDays);
    }
    private static void addExploration(SQLiteDatabase db,String[] range,PortraitMetrics.Candidates observations){
        if(scalar(db,"SELECT COUNT(*) FROM sqlite_master WHERE type='table' AND name='flow_events'")==0)return;
        Set<String> clicks=new HashSet<>(),follow=new HashSet<>(),video=new HashSet<>(),routes=new HashSet<>();
        try(Cursor c=db.rawQuery("SELECT operation_id,stage FROM flow_events WHERE kind='ai' AND day BETWEEN ? AND ? ORDER BY ts,id",range)){
            while(c.moveToNext()){String op=c.getString(0),stage=c.getString(1);if(stage.equals("followup_click")||stage.equals("more_click")||stage.equals("video_click"))clicks.add(op);if(stage.equals("followup_click"))follow.add(op);if(stage.equals("video_click"))video.add(op);if(stage.equals("route_dispatched"))routes.add(op);}}
        if(clicks.isEmpty())return;
        routes.retainAll(clicks);
        observations.add(new PortraitEvidence.Observation("exploration:click_sessions","exploration","主动继续探索的 AI 会话："+clicks.size()+" 次","追问点击 "+follow.size()+" 个会话，相关视频点击 "+video.size()+" 个会话；路由派发 "+routes.size()+" 个会话，不代表播放。","仅实际点击会话；不假定经过固定顺序","会话",range[0],range[1],(long)clicks.size(),null,null,"ai:flow_events","ai:"+range[0]+":"+range[1],List.of("未确认推荐可见，不计算曝光转化率。","无来源会话不归入后来刷到的作品；会话阶段可以分叉。")),clicks.size()>=5?2:1,1,0);
    }

    private static boolean readFlows(SQLiteDatabase db,String[] range,List<PortraitEvidence.StageCount> stages,List<PortraitEvidence.FlowPath> paths){
        if(!hasTable(db,"flow_events"))return false;
        boolean hasSeq=false, legacy=false;
        try(Cursor c=db.rawQuery("PRAGMA table_info(flow_events)",null)){while(c.moveToNext())if("seq".equals(c.getString(1)))hasSeq=true;}
        Map<String,Set<String>> stageSessions=new TreeMap<>(),stageTasks=new TreeMap<>(),edgeSessions=new TreeMap<>();
        String prevOp=null, prevStage=null; long prevSeq=0;
        String seq=hasSeq?"seq":"NULL";
        try(Cursor c=db.rawQuery("SELECT operation_id,stage,kind,task,"+seq+" FROM flow_events WHERE day BETWEEN ? AND ? ORDER BY operation_id,"+seq+",id",range)){
            while(c.moveToNext()){
                String op=c.getString(0), stage=c.getString(1), kind=c.getString(2), key=kind+"\n"+stage;
                stageSessions.computeIfAbsent(key,k->new HashSet<>()).add(op);
                if(kind.equals("download")&&c.getInt(3)>0)stageTasks.computeIfAbsent(key,k->new HashSet<>()).add(op+"\n"+c.getInt(3));
                if(!kind.equals("ai"))continue;
                if(c.isNull(4)){legacy=true;continue;}
                long current=c.getLong(4);
                if(op.equals(prevOp)&&current==prevSeq+1) edgeSessions.computeIfAbsent(prevStage+"\n"+stage,k->new HashSet<>()).add(op);
                prevOp=op; prevStage=stage; prevSeq=current;
            }
        }
        for(String key:stageSessions.keySet()){String[] pair=key.split("\n",2);stages.add(new PortraitEvidence.StageCount(pair[0],pair[1],stageSessions.get(key).size(),stageTasks.getOrDefault(key,Set.of()).size()));}
        for(String edge:edgeSessions.keySet()){String[] pair=edge.split("\n",2);paths.add(new PortraitEvidence.FlowPath(pair[0],pair[1],edgeSessions.get(edge).size()));}
        return legacy;
    }
    private static List<PortraitEvidence.Familiarity> readFamiliarity(SQLiteDatabase db,String[] range,Samples samples,Gaps gaps,ZoneId zone){
        if(!samples.hasVisitMetadata||samples.rows.isEmpty()||range[0].compareTo(range[1])>0)return List.of();
        LocalDate start=LocalDate.parse(range[0]),end=LocalDate.parse(range[1]),historyStart=start.minusDays(28);
        Map<String,Boolean> dayCoverage=historyCoverage(db,start,end,gaps,zone);
        // At most 58 calendar dates (30 retained + 28 history). Keep bits only for works
        // that actually occur in the visit window; historic work-day rows are streamed.
        Map<String,Integer> offsets=new HashMap<>();
        for(LocalDate d=historyStart;!d.isAfter(end);d=d.plusDays(1))offsets.put(d.toString(),offsets.size());
        long[] history=new long[samples.works.size()],chosen=new long[history.length];
        try(Cursor c=db.rawQuery("SELECT work_hash,day FROM work_days WHERE day BETWEEN ? AND ?",new String[]{historyStart.toString(),range[1]})){
            while(c.moveToNext()){
                Integer w=samples.works.get(c.getString(0));
                if(w!=null)history[w]|=1L<<offsets.get(c.getString(1));
            }
        }
        Map<String,FamiliaritySamples> groups=new TreeMap<>();
        for(Row row:samples.rows){
            if(row.day.compareTo(range[0])<0)continue;
            String key=row.type+"\n"+row.source;
            FamiliaritySamples group=groups.computeIfAbsent(key,k->new FamiliaritySamples());
            int offset=offsets.get(row.day),w=row.workIndex;
            long bit=1L<<offset;
            boolean covered=Boolean.TRUE.equals(dayCoverage.get(row.day));
            if(covered)group.historyCoveredVisits++;
            if(w<0){group.missingWork++;continue;}
            if(!row.natural){group.notNaturallyEnded++;continue;}
            if(!covered){group.unknownHistory++;continue;}
            if((chosen[w]&bit)!=0){group.duplicateWorkDay++;continue;}
            chosen[w]|=bit;
            boolean seen=(history[w]&(((1L<<28)-1)<<(offset-28)))!=0;
            (seen?group.familiar:group.unseen).add((double)row.visible);
            (seen?group.familiarWorks:group.unseenWorks).set(w);
            (seen?group.familiarDays:group.unseenDays).set(offset);
        }
        List<PortraitEvidence.Familiarity> result=new ArrayList<>();
        for(Map.Entry<String,FamiliaritySamples> entry:groups.entrySet()){
            String[] parts=entry.getKey().split("\n",2);
            FamiliaritySamples group=entry.getValue();
            boolean eligible=("manual".equals(parts[1])||"automatic".equals(parts[1]))
                    &&group.familiar.size()>=PortraitEvidence.MIN_GROUP_VISITS&&group.unseen.size()>=PortraitEvidence.MIN_GROUP_VISITS
                    &&group.familiarWorks.cardinality()>=PortraitEvidence.MIN_GROUP_WORKS&&group.unseenWorks.cardinality()>=PortraitEvidence.MIN_GROUP_WORKS
                    &&group.familiarDays.cardinality()>=PortraitEvidence.MIN_GROUP_DAYS&&group.unseenDays.cardinality()>=PortraitEvidence.MIN_GROUP_DAYS;
            var familiar=distribution(group.familiar);var unseen=distribution(group.unseen);
            eligible=eligible&&familiar.median>=LocalAnalytics.HEARTBEAT_MILLIS&&unseen.median>=LocalAnalytics.HEARTBEAT_MILLIS;
            var exclusions=new PortraitEvidence.FamiliarityExclusions(group.missingWork,group.notNaturallyEnded,group.unknownHistory,
                    group.duplicateWorkDay,group.historyCoveredVisits);
            result.add(new PortraitEvidence.Familiarity(parts[0],parts[1],familiar,unseen,exclusions,eligible,
                    List.of("按此前28天的作品记录分组；同一作品在同一天只取首次因切换作品而自然结束的可见片段。","可见毫秒不是完播率；未结束、恢复合成结束、覆盖未知及重复片段均排除。")));
        }
        return result;
    }
    private static final class FamiliaritySamples {
        final List<Double> familiar=new ArrayList<>(),unseen=new ArrayList<>();
        final BitSet familiarWorks=new BitSet(),unseenWorks=new BitSet(),familiarDays=new BitSet(),unseenDays=new BitSet();
        long missingWork,notNaturallyEnded,unknownHistory,duplicateWorkDay,historyCoveredVisits;
    }
    // Fold collection transitions into at most 30 history windows. An event exactly
    // at the left edge establishes the initial state; a later disable is always a gap.
    private static Map<String,Boolean> historyCoverage(SQLiteDatabase db,LocalDate start,LocalDate end,Gaps gaps,ZoneId zone){
        Map<String,Boolean> result=new HashMap<>();
        if(start.isAfter(end))return result;
        int n=(int)java.time.temporal.ChronoUnit.DAYS.between(start,end)+1;
        long[] from=new long[n],until=new long[n];boolean[] initial=new boolean[n],gap=new boolean[n];
        for(int i=0;i<n;i++){
            LocalDate d=start.plusDays(i);
            from[i]=d.minusDays(28).atStartOfDay(zone).toInstant().toEpochMilli();
            until[i]=d.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli();
        }
        try(Cursor c=db.rawQuery("SELECT enabled FROM collection_boundaries WHERE ts<? ORDER BY ts DESC,id DESC LIMIT 1",new String[]{Long.toString(from[0])})){
            if(c.moveToFirst()&&c.getInt(0)==1)Arrays.fill(initial,true);
        }
        try(Cursor c=db.rawQuery("SELECT ts,enabled FROM collection_boundaries WHERE ts>=? AND ts<? ORDER BY ts,id",new String[]{Long.toString(from[0]),Long.toString(until[n-1])})){
            while(c.moveToNext()){
                long ts=c.getLong(0);boolean enabled=c.getInt(1)==1;
                for(int i=0;i<n;i++){
                    if(ts<=from[i])initial[i]=enabled;
                    else if(ts<until[i]&&!enabled)gap[i]=true;
                }
            }
        }
        long trimmed=hasTable(db,"source_coverage")
                ?scalar(db,"SELECT trimmed_before FROM source_coverage WHERE source='visits'"):0;
        for(int i=0;i<n;i++){
            LocalDate day=start.plusDays(i);
            boolean complete=initial[i]&&!gap[i]&&trimmed<day.atStartOfDay(zone).toInstant().toEpochMilli()
                    &&!gaps.matches(day.minusDays(28),day.minusDays(1),Set.of("history","visit_history"))
                    &&!gaps.matches(day,day,Set.of("visit_history","visits","dwell"));
            result.put(day.toString(),complete);
        }
        return result;
    }
    private static PortraitEvidence.Distribution distribution(List<Double> samples){samples.sort(Double::compare);return new PortraitEvidence.Distribution(samples.size(),quantile(samples,.5),quantile(samples,.25),quantile(samples,.75));}
    private static Double quantile(List<Double> samples,double fraction){if(samples.isEmpty())return null;double position=(samples.size()-1)*fraction;int low=(int)position,high=(int)Math.ceil(position);return samples.get(low)+(samples.get(high)-samples.get(low))*(position-low);}
    private static boolean retained(SQLiteDatabase db,LocalDate start,ZoneId zone){
        if(scalar(db,"SELECT COUNT(*) FROM sqlite_master WHERE name='source_coverage'")==0)return false;
        long since=start.atStartOfDay(zone).toInstant().toEpochMilli();int known=0;
        try(Cursor c=db.rawQuery("SELECT source,status,since,trimmed_before FROM source_coverage WHERE source IN ('visits','events')",null)){
            while(c.moveToNext()){if(!"available".equals(c.getString(1))||c.getLong(2)>since||(!c.isNull(3)&&c.getLong(3)>=since))return false;known++;}}
        return known==2;
    }
    static boolean covered(SQLiteDatabase db,LocalDate start,LocalDate end,ZoneId zone){
        long from=start.atStartOfDay(zone).toInstant().toEpochMilli(),until=end.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli();
        try(Cursor c=db.rawQuery("SELECT enabled FROM collection_boundaries WHERE ts<=? ORDER BY ts DESC,id DESC LIMIT 1",
                new String[]{Long.toString(from)})){
            if(!c.moveToFirst()||c.getInt(0)!=1)return false;
        }
        try(Cursor c=db.rawQuery("SELECT 1 FROM collection_boundaries WHERE ts>? AND ts<? AND enabled=0 LIMIT 1",
                new String[]{Long.toString(from),Long.toString(until)})){
            return !c.moveToFirst();
        }
    }
    static boolean adequate(PortraitEvidence.Group g){return g.denominator>=PortraitEvidence.MIN_GROUP_VISITS&&g.uniqueWorks>=PortraitEvidence.MIN_GROUP_WORKS&&g.sampleDays>=PortraitEvidence.MIN_GROUP_DAYS;}
    static final class Row {
        final int index,workIndex,dayIndex;
        final String day,type,token;
        boolean saved,copied,tagged,linkable,natural,moduleSample;
        String source;long visible;
        Row(int index,int workIndex,int dayIndex,String day,String type,String token){
            this.index=index;this.workIndex=workIndex;this.dayIndex=dayIndex;this.day=day;this.type=type;this.token=token;
        }
    }
    private static final class Acc {
        long saved,copied,total;
        final BitSet works=new BitSet(),days=new BitSet();
        void add(Row row){
            total++;if(row.saved)saved++;if(row.copied)copied++;
            if(row.workIndex>=0)works.set(row.workIndex);
            days.set(row.dayIndex);
        }
        PortraitEvidence.Group group(){return group(0);}
        PortraitEvidence.Group group(int action){return measured(action==0?saved:copied);}
        PortraitEvidence.Group measured(long numerator){return new PortraitEvidence.Group(numerator,total,works.cardinality(),days.cardinality());}
    }
    private static final class Samples {
        final List<Row> rows=new ArrayList<>();
        final Map<String,Row> byToken=new HashMap<>();
        final Map<String,Integer> works=new HashMap<>();
        final Map<String,NavigableSet<String>> actionDays=new HashMap<>();
        final boolean hasVisitMetadata;
        int detailCount,taggedCount;
        InteractionSnapshot interactions;
        Samples(SQLiteDatabase db,LocalDate start,LocalDate end,ZoneId zone){
            String[] range={start.toString(),end.toString()};
            Map<String,Integer> days=new HashMap<>();
            Set<String> columns=new HashSet<>();
            try(Cursor c=db.rawQuery("PRAGMA table_info(visits)",null)){while(c.moveToNext())columns.add(c.getString(1));}
            hasVisitMetadata=columns.containsAll(List.of("source","visible_ms","ended","end_reason","started"))
                    &&scalar(db,"SELECT COUNT(*) FROM sqlite_master WHERE type='table' AND name='work_days'")!=0;
            long cutoff=hasTable(db,"source_coverage")
                    ?scalar(db,"SELECT trimmed_before FROM source_coverage WHERE source='events'"):0;
            boolean trimmed=cutoff>=start.atStartOfDay(zone).toInstant().toEpochMilli();
            String sql="SELECT token,work_hash,type,day"+(hasVisitMetadata?",source,visible_ms,ended,end_reason":"")
                    +(columns.contains("is_ad")?",is_ad":",0")+(columns.contains("started")?",started":",0")
                    +" FROM visits WHERE day BETWEEN ? AND ?"+(hasVisitMetadata?" ORDER BY started,token":"");
            try(Cursor c=db.rawQuery(sql,range)){
                while(c.moveToNext()){
                    String work=c.getString(1),day=c.getString(3),token=c.getString(0);
                    Row r=new Row(rows.size(),work==null||work.isEmpty()?-1:works.computeIfAbsent(work,k->works.size()),
                            days.computeIfAbsent(day,k->days.size()),day,c.getString(2),token);
                    if(hasVisitMetadata){
                        r.source=c.getString(4);r.visible=c.getLong(5);
                        r.natural=c.getInt(6)==1&&"selection_changed".equals(c.getString(7));
                    }
                    int adIndex=hasVisitMetadata?8:4;
                    r.moduleSample=c.getInt(adIndex)!=1 && (!trimmed || c.getLong(adIndex+1)>cutoff);
                    rows.add(r);
                    if(token!=null&&!token.isEmpty()){r.linkable=true;byToken.put(token,r);}
                }
            }
            // Linked events belong to the visit day; unlinked events establish observation only, on their own day.
            String filter=" AND a.source='manual' AND ((a.feature='save_media' AND a.stage='entry') OR (a.feature='copy_text' AND a.stage='success'))";
            String actions="SELECT a.token,a.feature,v.day FROM visits v JOIN actions a ON a.token=v.token WHERE v.day BETWEEN ? AND ?"+filter
                    +" UNION ALL SELECT NULL,a.feature,a.day FROM actions a WHERE a.day BETWEEN ? AND ?"+filter
                    +" AND NOT EXISTS (SELECT 1 FROM visits v WHERE v.token=a.token) GROUP BY a.feature,a.day";
            try(Cursor c=db.rawQuery(actions,new String[]{range[0],range[1],range[0],range[1]})){
                while(c.moveToNext()){
                    boolean saved="save_media".equals(c.getString(1));
                    Row r=byToken.get(c.getString(0));
                    if(r!=null&&!r.moduleSample)continue;
                    actionDays.computeIfAbsent(saved?ACTIONS[0]:ACTIONS[1],key->new TreeSet<>()).add(c.getString(2));
                    if(r==null)continue;
                    if(saved)r.saved=true;else r.copied=true;
                }
            }
        }
        PortraitEvidence.ActionCoverage actionCoverage(String action,String from,String until){
            NavigableSet<String> days=actionDays.get(action);
            String first=days==null?null:days.ceiling(from);
            return first!=null&&first.compareTo(until)<=0?PortraitEvidence.ActionCoverage.OBSERVED:PortraitEvidence.ActionCoverage.UNKNOWN;
        }
        List<PortraitEvidence.ActionRate> actionRates(SQLiteDatabase db,String[] range,boolean covered,List<String> limits,ReactionSummary reactions,List<PortraitEvidence.Topic> exposures){
            Map<String,List<Row>> tags=new HashMap<>();
            try(Cursor c=db.rawQuery("SELECT t.topic,t.token FROM visits v JOIN visit_topics t ON t.token=v.token WHERE v.day BETWEEN ? AND ? AND t.topic<>'' GROUP BY t.topic,t.token",range)){
                while(c.moveToNext()){
                    Row r=byToken.get(c.getString(1));if(r==null)continue;
                    r.tagged=true;tags.computeIfAbsent(c.getString(0),k->new ArrayList<>()).add(r);
                }
            }
            for(Row row:rows)if(row.day.compareTo(range[0])>=0){
                detailCount++;
                if(row.tagged)taggedCount++;
            }
            Map<String,Integer> included=new HashMap<>();
            for(var entry:tags.entrySet())for(Row row:entry.getValue())if(row.moduleSample)included.merge(entry.getKey(),1,Integer::sum);
            List<String> topics=new ArrayList<>(included.keySet());
            topics.sort(Comparator.comparingInt((String topic)->included.get(topic)).reversed().thenComparing(topic->topic));
            List<PortraitEvidence.ActionRate> result=new ArrayList<>();
            BitSet members=new BitSet();
            for(String topic:topics.subList(0,Math.min(topics.size(),8))){
                members.clear();for(Row row:tags.get(topic))members.set(row.index);
                Acc yes=new Acc(),no=new Acc();
                for(Row row:rows)if(row.tagged&&row.moduleSample)(members.get(row.index)?yes:no).add(row);
                for(int i=0;i<ACTIONS.length;i++){
                    PortraitEvidence.Group a=yes.group(i),b=no.group(i);
                    boolean eligible=adequate(a)&&adequate(b)&&a.numerator+b.numerator>=PortraitEvidence.MIN_POSITIVES&&covered;
                    result.add(new PortraitEvidence.ActionRate("action:"+topic+":"+ACTIONS[i],topic,ACTIONS[i],
                            i==0?"保存入口":"复制成功",a,b,eligible,limits,range[0],range[1],actionCoverage(ACTIONS[i],range[0],range[1])));
                }
            }
            interactions=new InteractionSnapshot(reactions,rows,tags,exposures);
            for(int i=0;i<Math.min(8,interactions.topics.size());i++){
                InteractionSnapshot.Topic topic=interactions.topics.get(i);
                for(int j=0;j<interactions.metrics.size();j++){
                    if(interactions.metrics.get(j).samples==0)continue;
                    var rate=topic.cell(j);
                    if(rate.withTopic.denominator>0)result.add(rate);
                }
            }
            return result;
        }

        private void reactionHighlights(ReactionSummary reactions,List<PortraitEvidence.ActionRate> rates,
                PortraitMetrics.Candidates choices){
            for(var metric:reactions.metrics){
                if(!metric.comparable || metric.manual.size()<PortraitEvidence.MIN_POSITIVES)continue;
                String action=metric.positive+":success";
                if(rates.stream().anyMatch(r->r.action.equals(action)&&r.eligible&&r.differencePoints!=0))continue;
                Acc all=new Acc();
                BitSet active=new BitSet();
                for(Row row:rows)if(metric.samples.contains(row.token)){
                    all.add(row);
                    if(metric.manual.contains(row.token))active.set(row.dayIndex);
                }
                PortraitEvidence.Group g=all.measured(metric.manual.size());
                if(!adequate(g))continue;
                String body="在 "+g.sampleDays+" 个有记录日中，"+active.cardinality()+" 天有手动"+metric.label
                        +"，共 "+g.numerator+"/"+g.denominator+" 个片段。";
                choices.add(new PortraitEvidence.Observation("behavior:"+action,"action","保留的手动"+metric.label,
                         body,"操作采集覆盖的保留片段","片段",metric.first,metric.last,g.numerator,g.denominator,
                        g.uniqueWorks,action,"visits:"+metric.first+":"+metric.last,
                        List.of(ReactionSummary.RULE,"包含无标签片段，排除已标记广告。只描述本期记录，不推断话题偏好。")),
                        2,active.cardinality(),g.rate);
            }
        }

    }
    static boolean hasTable(SQLiteDatabase db,String table){
        try(Cursor c=db.rawQuery("SELECT 1 FROM sqlite_master WHERE type='table' AND name=?",new String[]{table})){return c.moveToFirst();}
    }
    static final class Gaps {
        final NavigableMap<LocalDate,Set<String>> days=new TreeMap<>();
        LocalDate legacyThrough;
        Gaps(SQLiteDatabase db,ZoneId zone){
            if(hasTable(db,"queue_gaps"))try(Cursor c=db.rawQuery("SELECT day,source FROM queue_gaps",null)){
                while(c.moveToNext())days.computeIfAbsent(LocalDate.parse(c.getString(0)),k->new HashSet<>()).add(c.getString(1));
            }
            if(hasTable(db,"meta"))try(Cursor c=db.rawQuery("SELECT value FROM meta WHERE key='legacy_drop_through'",null)){
                if(c.moveToFirst())legacyThrough=java.time.Instant.ofEpochMilli(c.getLong(0)).atZone(zone).toLocalDate();
            }
        }
        boolean matches(LocalDate from,LocalDate until,Set<String> sources){
            if(from.isAfter(until))return false;
            if(legacyThrough!=null&&!from.isAfter(legacyThrough))return true;
            for(Set<String> day:days.subMap(from,true,until,true).values())
                if(sources==null||!Collections.disjoint(day,sources))return true;
            return false;
        }
        boolean any(LocalDate from,LocalDate until){return matches(from,until,null);}
        boolean affectsViews(LocalDate from,LocalDate until){return matches(from,until,Set.of("history","visit_history"));}
        boolean affectsActions(LocalDate from,LocalDate until){return matches(from,until,Set.of("events","visits","visit_history"));}
    }

    private static long scalar(SQLiteDatabase db,String sql){try(Cursor c=db.rawQuery(sql,null)){return c.moveToFirst()?c.getLong(0):0;}}
    private static PortraitEvidence.Decomposition decompose(SQLiteDatabase db,LocalDate start,LocalDate end,LocalDate today,Gaps gaps,Samples samples,ZoneId zone){
        if(start.equals(end))return PortraitEvidence.Decomposition.empty("单日范围不跨日比较");
        LocalDate last=end.isBefore(today)?end:today.minusDays(1),first=last.minusDays(13),mid=last.minusDays(6);
        if(java.time.temporal.ChronoUnit.DAYS.between(start,end)<6)return PortraitEvidence.Decomposition.empty("所选范围不足7日");
        if(first.isBefore(today.minusDays(29)))return PortraitEvidence.Decomposition.empty("比较超出30天明细保留范围");
        if(start.isAfter(first)&&!start.equals(mid)&&!start.equals(mid.plusDays(1)))return PortraitEvidence.Decomposition.empty("所选范围不能支持相邻两周");
        Map<String,Acc> old=new TreeMap<>(),now=new TreeMap<>();Acc oldTotal=new Acc(),newTotal=new Acc();
        String since=first.toString(),through=last.toString(),split=mid.toString();
        Set<String> knownTypes=Set.of("short_video","long_video","live_photo","image","live");
        for(Row r:samples.rows){
            if(!r.linkable||!r.moduleSample||r.day.compareTo(since)<0||r.day.compareTo(through)>0)continue;
            boolean prev=r.day.compareTo(split)<0;
            String type=knownTypes.contains(r.type)?r.type:"other";
            (prev?old:now).computeIfAbsent(type,k->new Acc()).add(r);
            (prev?oldTotal:newTotal).add(r);
        }
        Set<String> types=new TreeSet<>(old.keySet());types.addAll(now.keySet());boolean common=oldTotal.total>0&&newTotal.total>0&&old.keySet().equals(now.keySet());
        boolean complete=covered(db,first,last,zone);
        List<PortraitEvidence.Term> terms=new ArrayList<>();double composition=0,within=0;
        for(String type:types){PortraitEvidence.Group a=old.getOrDefault(type,new Acc()).group(),b=now.getOrDefault(type,new Acc()).group();double mix=0,inside=0;if(common){double w0=(double)a.denominator/oldTotal.total,w1=(double)b.denominator/newTotal.total;mix=100*(w1-w0)*(b.rate+a.rate)/2;inside=100*(b.rate-a.rate)*(w1+w0)/2;}composition+=mix;within+=inside;terms.add(new PortraitEvidence.Term(type,a,b,mix,inside));}
        boolean enough=adequate(oldTotal.group())&&adequate(newTotal.group())&&oldTotal.saved+newTotal.saved>=PortraitEvidence.MIN_POSITIVES;
        boolean retained=retained(db,first,zone);
        boolean loss=gaps.affectsActions(first,last);
        String previousEnd=mid.minusDays(1).toString();
        var previousCoverage=samples.actionCoverage(ACTIONS[0],since,previousEnd);
        var currentCoverage=samples.actionCoverage(ACTIONS[0],split,through);
        boolean observed=previousCoverage==PortraitEvidence.ActionCoverage.OBSERVED&&currentCoverage==PortraitEvidence.ActionCoverage.OBSERVED;
        boolean available=common&&!loss&&complete&&enough&&retained&&observed;
        String limitation=!common?"两期作品类型缺少共同支持，仅显示原始计数。":loss?"此比较窗可能缺少被队列拒绝的记录，仅并列保留样本。":!complete?"无法确认比较起点采集状态或期间关闭过采集，仅并列保留样本。":!retained?"明细保留水位未知或比较窗包含已裁剪记录，仅并列样本。":!observed?"至少一期缺少保存入口的采集证据，仅并列保留计数。":!enough?"两期保留样本未达到比较门槛，仅并列计数。":"仅对保留片段作描述性分解；历史完整性未知，不代表因果归因。";
        return new PortraitEvidence.Decomposition(since,previousEnd,split,through,available,oldTotal.group(),newTotal.group(),available?composition:null,available?within:null,terms,limitation,previousCoverage,currentCoverage);
    }
}
