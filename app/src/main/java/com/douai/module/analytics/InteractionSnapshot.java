package com.douai.module.analytics;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.douai.module.analytics.PortraitEvidence.ActionCoverage;
import com.douai.module.analytics.PortraitEvidence.ActionRate;
import com.douai.module.analytics.PortraitEvidence.Group;
import com.douai.module.analytics.PortraitEvidenceQuery.Row;

/** Immutable report values; matrix memberships contain local ordinal numbers, never work or visit IDs. */
public final class InteractionSnapshot {
    public final String startDate, endDate;
    public final List<Metric> metrics, externalChannels;
    public final Metric targets, external;
    public final int manualVisits;
    public final List<Topic> topics, exposureTopics;

    public static final class Counts {
        public final int manual, automatic, unknown;

        Counts(int manual, int automatic, int unknown) {
            this.manual=manual;
            this.automatic=automatic;
            this.unknown=unknown;
        }

        public int total() { return manual + automatic + unknown; }

        String describe() { return "手动 " + manual + "、自动 " + automatic + "、来源未知 " + unknown; }
    }

    public static final class Metric {
        public final String id, label, unit, startDate, endDate, reason;
        public final ActionCoverage coverage;
        public final Counts counts, undone;
        public final int manualVisits, manualWorks, samples;
        public final boolean state;

        Metric(String id, String label, String unit, Counts counts, Counts undone,
                int manualVisits, int manualWorks, int samples, String start, String end,
                boolean observed, boolean comparable, boolean state) {
            this.id=id;
            this.label=label;
            this.unit=unit;
            this.counts=counts;
            this.undone=undone;
            this.manualVisits=manualVisits;
            this.manualWorks=manualWorks;
            this.samples=samples;
            this.state=state;
            startDate=start;
            endDate=end;
            coverage=!observed || samples==0 ? ActionCoverage.UNKNOWN
                    : comparable ? ActionCoverage.OBSERVED : ActionCoverage.PARTIAL;
            reason=!observed ? "采集覆盖未知" : samples==0 ? "没有可核对的片段"
                    : comparable ? "" : "覆盖不完整，仅列保留计数";
        }

        public String dates() { return startDate.equals(endDate) ? startDate : startDate+" 至 "+endDate; }

        public String summary() {
            if (coverage==ActionCoverage.UNKNOWN) return label+" · "+reason+"。";
            String suffix=reason.isEmpty()?"":reason+"。";
            if (state) return dates()+" · 手动"+label+" "+manualVisits+"/"+samples+" 段，自动 "
                    +counts.automatic+"、来源未知 "+counts.unknown+"，取消"+label+" "+undone.total()+" 次"
                    +(undone.total()==0?"":"（"+undone.describe()+"）")+"。"+suffix;
            if (id.equals("share_target")) return "站内分享成功目标累计 · "+counts.describe()+"。";
            if (id.equals("share_out") || id.startsWith("share_intent_"))
                return label+" · "+counts.describe()+"。"+suffix;
            return dates()+" · "+label+"成功次数 · "+counts.describe()+"。手动涉及 "+manualWorks
                    +" 部作品，覆盖 "+manualVisits+"/"+samples+" 个片段。"+suffix;
        }

        String action() { return "work_"+id+":success"; }
    }

    public Metric metric(String id) {
        if (targets.id.equals(id)) return targets;
        if (external.id.equals(id)) return external;
        for (Metric metric:metrics) if (metric.id.equals(id)) return metric;
        throw new IllegalArgumentException("Unknown interaction metric");
    }

    public static final class Topic {
        public final String label;
        public final long exposures;
        public final int visits;
        private final int[] members;
        private final List<Column> columns;
        private ActionRate[] initial;

        private Topic(String label, long exposures, int[] members, List<Column> columns) {
            this.label=label;
            this.exposures=exposures;
            this.members=members;
            this.visits=members.length;
            this.columns=columns;
        }

        private void prepare() {
            if (initial!=null) return;
            initial=new ActionRate[columns.size()];
            for(int i=0;i<initial.length;i++)initial[i]=columns.get(i).cell(this);
        }

        public ActionRate cell(int index) { return initial==null?columns.get(index).cell(this):initial[index]; }
    }

    /** Count distinct works and days independently for both groups, including overlapping works. */
    private static final class Column {
        final Metric metric;
        final byte[] flags;
        final int[] works, days, workTotals, dayTotals;
        int total, active, uniqueWorks, uniqueDays;

        Column(Metric metric, ReactionSummary.Metric source, List<Row> rows, int[] works, int[] days) {
            this.metric=metric;
            this.works=works;
            this.days=days;
            flags=new byte[rows.size()];
            workTotals=new int[rows.size()];
            dayTotals=new int[rows.size()];
            for (Row row:rows) {
                if (!row.tagged || !source.samples.contains(row.token)) continue;
                boolean hit=source.manual.contains(row.token);
                flags[row.index]=(byte)(hit?2:1);
                if (hit) active++;
                if (workTotals[row.workIndex]++==0) uniqueWorks++;
                if (dayTotals[row.dayIndex]++==0) uniqueDays++;
                total++;
            }
        }

        ActionRate cell(Topic topic) {
            int numerator=0,denominator=0,otherWorks=uniqueWorks,otherDays=uniqueDays;
            Map<Integer,Integer> theseWorks=new HashMap<>(),theseDays=new HashMap<>();
            for (int index:topic.members) {
                if (flags[index]==0) continue;
                if (flags[index]==2) numerator++;
                denominator++;
                int work=works[index],day=days[index];
                if (theseWorks.merge(work,1,Integer::sum)==workTotals[work]) otherWorks--;
                if (theseDays.merge(day,1,Integer::sum)==dayTotals[day]) otherDays--;
            }
            Group yes=new Group(numerator,denominator,theseWorks.size(),theseDays.size());
            Group no=new Group(active-numerator,total-denominator,otherWorks,otherDays);
            boolean eligible=PortraitEvidenceQuery.adequate(yes) && PortraitEvidenceQuery.adequate(no)
                    && active>=PortraitEvidence.MIN_POSITIVES;
            List<String> limits=new ArrayList<>();
            limits.add(ReactionSummary.RULE);
            limits.add("只计该项有效期内有标签的保留片段，排除已标记广告。多标签片段可在多行出现。");
            if (!metric.reason.isEmpty()) limits.add(metric.reason+"。");
            else if (denominator==0) limits.add("该话题没有可核对的片段。");
            String action=metric.action();
            return new ActionRate("action:"+topic.label+":"+action,topic.label,action,"手动"+metric.label,
                    yes,no,eligible,limits,metric.startDate,metric.endDate,metric.coverage);
        }
    }

    static InteractionSnapshot empty() {
        return new InteractionSnapshot(new ReactionSummary(),List.of(),Map.of(),List.of());
    }

    InteractionSnapshot(ReactionSummary source, List<Row> rows, Map<String,List<Row>> tags,
            List<PortraitEvidence.Topic> exposures) {
        List<Metric> items=new ArrayList<>();
        List<Column> columns=new ArrayList<>();
        int[] works=new int[rows.size()],days=new int[rows.size()];
        for (Row row:rows) {
            works[row.index]=row.workIndex;
            days[row.index]=row.dayIndex;
        }
        String first="",last="";
        Set<String> acted=new HashSet<>();
        for (ReactionSummary.Metric reaction:source.metrics) {
            Metric metric=reaction.snapshot();
            items.add(metric);
            columns.add(new Column(metric,reaction,rows,works,days));
            acted.addAll(reaction.manual);
            if (!metric.startDate.isEmpty() && (first.isEmpty() || first.compareTo(metric.startDate)>0)) first=metric.startDate;
            if (last.compareTo(metric.endDate)<0) last=metric.endDate;
        }
        metrics=List.copyOf(items);
        manualVisits=acted.size();
        targets=source.targets();
        external=source.external();
        externalChannels=source.channels();
        startDate=first.isEmpty() || !external.startDate.isEmpty() && first.compareTo(external.startDate)>0 ? external.startDate : first;
        endDate=last.compareTo(external.endDate)<0 ? external.endDate : last;
        Map<String,Long> totals=new LinkedHashMap<>();
        for (var t:exposures) totals.put(t.label,t.total);
        List<Topic> matrix=new ArrayList<>();
        Map<String,Topic> byName=new HashMap<>();
        for (var entry:tags.entrySet()) {
            int[] members=entry.getValue().stream().mapToInt(r->r.index)
                    .filter(i->covered(columns,i)).toArray();
            if (members.length==0) continue;
            String name=entry.getKey();
            Topic topic=new Topic(name,totals.getOrDefault(name,0L),members,columns);
            matrix.add(topic);
            byName.put(name,topic);
        }
        matrix.sort(Comparator.comparingInt((Topic t)->t.visits).reversed().thenComparing(t->t.label));
        // Prepare both first pages on the reader thread. The tail keeps only dense ordinal memberships.
        for(int i=0;i<Math.min(8,matrix.size());i++)matrix.get(i).prepare();
        topics=List.copyOf(matrix);
        List<Topic> comparison=new ArrayList<>();
        for (var entry:totals.entrySet()) {
            Topic topic=byName.get(entry.getKey());
            comparison.add(topic!=null?topic:new Topic(entry.getKey(),entry.getValue(),new int[0],columns));
            comparison.get(comparison.size()-1).prepare();
            if (comparison.size()==8) break;
        }
        exposureTopics=List.copyOf(comparison);
    }

    private static boolean covered(List<Column> columns,int row) {
        for (Column column:columns) if (column.flags[row]!=0) return true;
        return false;
    }
}
