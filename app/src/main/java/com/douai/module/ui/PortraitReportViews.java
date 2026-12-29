package com.douai.module.ui;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Picture;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.MotionEvent;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.douai.module.R;
import com.douai.module.analytics.AnalyticsSnapshot.Rank;
import com.douai.module.analytics.LocalAnalytics;
import com.douai.module.analytics.PortraitSnapshot;
import com.douai.module.analytics.RhythmEvidence;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.IntConsumer;

/** All geometry and summaries are local; AI text is attached by the owning dialog. */
final class PortraitReportViews {
    private static final int TEXT = 0xFF1F272D, MUTED = 0xFF69737A, ACCENT = 0xFF008579;
    private static final int TAIL_PAGE_SIZE = 16;
    private static final int[] COLORS = {0xFF254763, 0xFFA74429, 0xFF5F5180, 0xFF286361,
            0xFF85522C, 0xFF435B78, 0xFF87405E, 0xFF58603F, 0xFF586168};
    interface Host {
        LinearLayout section(String title);
        default LinearLayout section(String key, String title) { return section(title); }
        void analysis(LinearLayout section, String key);
        default void question(LinearLayout section, String title, String fact) {}
        default String explanation(String evidenceId) { return ""; }
        default Button button(Context context) { return new Button(context); }
        default View controlView(View control) { return control; }
    }
    private final Context context;
    private final PortraitSnapshot data;
    private final Host host;
    private final boolean paper;
    private final JournalTopicColors topicColors;
    PortraitReportViews(Context context, PortraitSnapshot data, Host host) {
        this(context, data, host, false);
    }
    private PortraitReportViews(Context context, PortraitSnapshot data, Host host, boolean paper) {
        this.context = context; this.data = data; this.host = host;
        this.paper = paper;
        topicColors = new JournalTopicColors(data.evidence, data.topicTiles, data.comparison);
    }

    void page(String page) {
        PortraitStoryViews stories=new PortraitStoryViews(context,data.evidence,host,paper,topicColors);
        switch (page) {
            case "overview" -> stories.overview();
            case "interest" -> interest(stories);
            case "rhythm" -> timing(stories);
            case "actions" -> stories.actions(host.section("features","互动记录"));
            case "changes" -> changes(stories);
            default -> throw new IllegalArgumentException(page);
        }
    }

    private void interest(PortraitStoryViews stories) {
        LinearLayout topics=host.section("topics","常见话题");
        if (data.topicCount<=2 || largeType()) {
            rankRows(topics,data.topicTiles,data.topicTail,"topics",true);
            if (data.topicOccurrences>0) add(topics,"共 "+number(data.topicOccurrences)+" 次标签出现，同一作品可以有多个话题。",13,MUTED,false);
        } else topics(topics,true);
        stories.exposure(topics);
        if (data.browseDays>1 && !data.evidence.topics.isEmpty()) stories.content(topics);
        else host.analysis(topics,"topics");

        LinearLayout types=host.section("types","作品类型");
        List<Rank> distribution=typeCounts();
        rankRows(types,distribution,List.of(),"types",false);
        if (data.browseDays>=3 && distribution.size()>1 && !largeType())
            fold(types,"逐期构成","analytics.interest.types.history",this::typeHistory);
        host.analysis(types,"types");

        LinearLayout authors=host.section("authors","作者接触");
        if (data.authorCount<=4 || largeType()) {
            rankRows(authors,data.authorPareto,data.authorTail,"authors",false);
            long known=total(data.authorPareto);
            if (known>0) disclosure(authors,"作者集中度  ›","首位作者占 "+number(data.authorPareto.get(0).count)
                    +"/"+number(known)+" 次（"+pct(data.topAuthorShare)+"），分母只含已识别作者。","analytics.interest.concentration");
            host.analysis(authors,"authors");
        } else authors(authors,true);
    }

    private boolean largeType() { return !paper && context.getResources().getConfiguration().fontScale>=1.45f; }

    private List<Rank> typeCounts() {
        Map<String,Long> counts=new LinkedHashMap<>();
        for(var day:data.days) day.types.forEach((label,n)->counts.merge(label,n,Long::sum));
        List<Rank> rows=new ArrayList<>();
        counts.forEach((label,count)->rows.add(new Rank(label,count)));
        rows.sort(java.util.Comparator.comparingLong((Rank r)->r.count).reversed().thenComparing(r->r.label));
        return rows;
    }

    private void rankRows(LinearLayout parent,List<Rank> rows,List<Rank> tail,String key,boolean tags) {
        long denominator=total(rows);
        if (denominator==0) {
            add(parent,"—  本期没有可识别的"+switch (key){case "topics"->"话题";case "authors"->"作者";default->"作品类型";},14,MUTED,false);
            return;
        }
        LinearLayout group=column(parent);
        group.setTag("analytics.interest."+key+".bars");
        for(int i=0;i<rows.size();i++){
            Rank item=rows.get(i);
            if(i==rows.size()-1 && !tail.isEmpty()){
                rankTail(group,item.count,tail,tailLabel(tail),tags?"topic-tail":"author-tail");
                continue;
            }
            boolean unknownType="types".equals(key) && LocalAnalytics.typeLabel("unknown").equals(item.label);
            String label=(tags?topicColors.marker(item.label)+"  ":"")+item.label;
            int color=tags?topicColors.color(item.label,!paper && ModuleTheme.isDark(context)):COLORS[i%COLORS.length];
            long n=item.count;
            LinearLayout row=column(group);
            if(paper)row.setTag("report.keepTogether");
            add(row,(unknownType?"未识别作品类型 · "+number(n)+" 次浏览":label+"   "+number(n)+" 次")
                    +" · "+pct((double)n/denominator),paper?13:15,TEXT,true);
            View bar=new View(context){
                final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
                @Override protected void onDraw(Canvas canvas){
                    float r=getHeight()/2f;
                    paint.setColor(!paper && ModuleTheme.isDark(context)?0xff394451:0xffe9edf2);
                    canvas.drawRoundRect(0,0,getWidth(),getHeight(),r,r,paint);
                    paint.setColor(color);
                    canvas.drawRoundRect(0,0,(float)((double)n/denominator*getWidth()),getHeight(),r,r,paint);
                }
            };
            LinearLayout.LayoutParams params=new LinearLayout.LayoutParams(-1,dp(paper?4:7));
            params.bottomMargin=dp(paper?2:9);
            row.addView(bar,params);
        }
    }

    private LinearLayout column(LinearLayout parent) {
        LinearLayout group=new LinearLayout(context);
        group.setOrientation(LinearLayout.VERTICAL);
        parent.addView(group,-1,-2);
        return group;
    }

    private void fold(LinearLayout parent,String title,String tag,Consumer<LinearLayout> build) {
        Button control=rankTailButton(title+"  ›",tag);
        parent.addView(host.controlView(control),-1,-2);
        LinearLayout body=column(parent);
        body.setVisibility(View.GONE);
        control.setOnClickListener(v->{
            boolean show=body.getVisibility()!=View.VISIBLE;
            if(show && body.getChildCount()==0){build.accept(body);ModuleTheme.bind(body);}
            body.setVisibility(show?View.VISIBLE:View.GONE);
            control.setText(android.text.TextUtils.concat(title,show?"  ⌃":"  ›"));
            control.setContentDescription(title+(show?"，已展开":"，已收起"));
        });
    }
    /** A fresh, noninteractive report tree; never shares a View with the dialog. */
    static void appendPaper(Context context, PortraitSnapshot data, Host host) {
        PortraitReportViews report = new PortraitReportViews(context, data, host, true);
        if (data.evidence != null && data.evidence.hasStories()) {
            report.journal();
            return;
        }
        report.overview();
        if (!data.days.isEmpty()) { report.calendar(); report.typeBands(); }
        if (!data.topicTiles.isEmpty() || data.topicCount > 0) report.topics();
        if (!data.authorPareto.isEmpty() || data.authorCount > 0) report.authors();
        if (report.hasTimedViews()) report.rhythm();
        if (data.comparison != null && !data.comparison.currentStart.isEmpty()) report.comparison();
        if (!data.featureSources.isEmpty() || !data.topicHours.isEmpty() || !data.typeActions.isEmpty()
                || data.capturedVisits > 0 || data.finishedVisits > 0 || data.visibleMillis > 0) report.associations();
    }

    /** Keep chapter order and measured series identical on the phone and on paper. */
    void journal() {
        PortraitStoryViews stories = new PortraitStoryViews(context, data.evidence, host, paper, topicColors);
        stories.overview();
        if (paper && data.browseDays==1) {
            LinearLayout brief=host.section("当天接触与时段");
            compact(brief,"话题",data.topicTiles,data.topicTail);
            compact(brief,"作者",data.authorPareto,data.authorTail);
            compact(brief,"类型",typeCounts());
            compactHours(brief);
            add(brief,"仅有 1 个浏览日，暂时无法比较趋势。"
                    +(data.comparison!=null && !data.comparison.previousStart.isEmpty() && !data.comparison.previousViewsComplete
                    && data.comparison.previousTopics.isEmpty()?"前期覆盖不足，暂无可比的话题记录。":""),13,MUTED,false);
            LinearLayout actions=host.section("刷到之后，你做了什么");
            stories.actions(actions);
            stories.rhythmDetails(actions);
            stories.coverage(actions);
            return;
        }
        LinearLayout content = host.section("你的内容版图");
        if (!data.topicTiles.isEmpty()) { heading(content, "话题面积 · 标签出现次数"); topics(content, true); }
        if (!data.authorPareto.isEmpty()) { heading(content, "接触来源 · 作者累计占比"); authors(content, true); }
        long unrecognizedTypes = 0;
        for (PortraitSnapshot.Day day : data.days) {
            unrecognizedTypes += day.types.getOrDefault(LocalAnalytics.typeLabel("unknown"), 0L);
        }
        if (unrecognizedTypes > 0) {
            add(content, "未识别作品类型 · " + number(unrecognizedTypes) + " 次浏览", 13, MUTED, false);
        }
        stories.content(content);
        LinearLayout clock = host.section("一天里的节奏");
        rhythm(clock, true);
        if (hasTimedViews()) JournalComparisons.rhythm(context, clock, data, paper);
        stories.rhythmDetails(clock);
        LinearLayout actions = host.section("刷到之后，你做了什么");
        stories.actions(actions);
        if (!data.startDate.equals(data.endDate)) {
            LinearLayout changes = host.section("最近为什么变了");
            JournalComparisons.ranks(context, changes, data.comparison, paper, topicColors);
            stories.changes(changes);
        } else if (paper) {
            stories.coverage(actions);
        }
    }

    private void compact(LinearLayout parent,String title,List<Rank> ranks){
        compact(parent,title,ranks,List.of());
    }

    private void compact(LinearLayout parent,String title,List<Rank> ranks,List<Rank> tail){
        StringBuilder names=new StringBuilder();
        for(int i=0;i<ranks.size();i++){
            Rank rank=ranks.get(i);
            if(names.length()>0)names.append("   ·   ");
            if(!tail.isEmpty() && i==ranks.size()-1)
                names.append(tailLabel(tail)).append(" · ").append(number(rank.count)).append(" 次");
            else if("类型".equals(title) && LocalAnalytics.typeLabel("unknown").equals(rank.label))
                names.append("未识别作品类型 · ").append(number(rank.count)).append(" 次浏览");
            else names.append(rank.label).append(" ").append(number(rank.count)).append(" 次");
        }
        if(names.length()>0)add(parent,title+"    "+names,13,TEXT,false);
    }

    private void changes(PortraitStoryViews stories){
        var period=data.comparison;
        LinearLayout trend=host.section("trend","两期浏览");
        boolean hasPeriod=period!=null && !period.currentStart.isEmpty();
        if (!hasPeriod || data.browseDays<2) {
            add(trend,data.browseDays==1?"仅有 1 个浏览日，暂时无法比较趋势。":"缺少两个可比的完整时段。",15,TEXT,true);
            for(var day:data.days)if(day.views>0)add(trend,day.date+"  ·  "+number(day.views)+" 次浏览",14,MUTED,false);
        } else {
            periodRow(trend,"前期",period.previousStart,period.previousEnd,period.previousViews,
                    period.previousFeatures,period.previousViewsComplete,period.previousFeaturesComplete);
            periodRow(trend,"本期",period.currentStart,period.currentEnd,period.currentViews,
                    period.currentFeatures,period.currentViewsComplete,period.currentFeaturesComplete);
            String missing=period.currentComplete ? (period.previousComplete?"":"前期")
                    : (period.previousComplete?"本期":"两期");
            if(!missing.isEmpty())add(trend,missing+"覆盖不完整，仅列保留计数。",13,MUTED,false);
            disclosure(trend,"统计依据  ›",period.limitation,"analytics.changes.coverage");
        }
        host.analysis(trend,"trend");
        LinearLayout changes=host.section("changes","话题与作者变化");
        if (hasPeriod && data.browseDays>=2) {
            if(period.topicChanges.isEmpty() && period.authorChanges.isEmpty()) {
                topicChanges(changes,period);
                if (!period.previousAuthors.isEmpty() || !period.currentAuthors.isEmpty()) {
                    heading(changes,"作者排行");
                    compact(changes,"前期",period.previousAuthors);
                    compact(changes,"本期",period.currentAuthors);
                    add(changes,"仅有摘要，未列入排行的作者缺少可核对的名次。",13,MUTED,false);
                }
            } else JournalComparisons.movements(context,changes,period,paper,topicColors,host);
            stories.changes(changes);
        } else add(changes,"两期都有可用记录后，可查看名次和份额变化。",14,MUTED,false);
        host.analysis(changes,"changes");
    }

    private void periodRow(LinearLayout group,String title,String start,String end,long views,long features,
                           boolean viewsComplete,boolean featuresComplete) {
        add(group,title+"  "+start+" 至 "+end,13,MUTED,false);
        String totals=periodCount(views,viewsComplete)+"浏览"+(largeType()?"\n":"   ·   ")
                +periodCount(features,featuresComplete)+"功能触发";
        add(group,totals,17,TEXT,true).setPadding(0,0,0,dp(10));
    }

    private static String periodCount(long count,boolean complete) {
        return count==0 && !complete?"—  ":number(count)+" 次";
    }

    private long[] localHours(){
        long[] hours=new long[24];
        for(long[] weekday:data.weekdayHours)for(int i=0;i<24;i++) hours[i]+=weekday[i];
        return hours;
    }

    private void compactHours(LinearLayout parent){
        StringBuilder hours=new StringBuilder();
        for(var d:data.days)if(d.views>0)hours.append(d.date).append(" · 本地时间");
        long[] groups=localHours();
        for(int h=0;h<24;h++)if(groups[h]>0)hours.append("   ").append(h).append(" 时 ").append(number(groups[h])).append(" 次");
        if(hours.length()>0)add(parent,hours.toString(),13,MUTED,false);
    }

    private void timing(PortraitStoryViews stories){
        LinearLayout card=host.section("hours","浏览时段");
        if (!hasTimedViews()){
            add(card,"—  这个时间范围没有可用的分时浏览记录。",14,MUTED,false);
        } else {
            long[] hours=localHours();
            int peak=0, occupied=0;
            for(int i=0;i<24;i++){
                if(hours[i]>hours[peak])peak=i;
                for(long[] day:data.weekdayHours)if(day[i]>0)occupied++;
            }
            List<String> peaks=new ArrayList<>();
            for(int h=0;h<24;h++)if(hours[h]==hours[peak])peaks.add(String.valueOf(h));
            String times=peaks.size()==1?peak+" 时":peaks.size()==2?String.join("、",peaks)+" 时":peak+" 时等 "+peaks.size()+" 个时段";
            add(card,times+"   "+(peaks.size()>1?"各 ":"")+number(hours[peak])+" 次",peaks.size()==1?28:21,TEXT,true);
            if(data.browseDays==1){
                for(var d:data.days)if(d.views>0)add(card,d.date+" · 仅 1 个浏览日 · 本地时间",13,MUTED,false);
            } else add(card,data.startDate+" 至 "+data.endDate+" · 本地时间",13,MUTED,false);
            boolean grid=data.browseDays>=3 && occupied>=6 && !largeType();
            if(grid) {
                add(card,"有色格为浏览次数，浅底为已覆盖的 0 次。空心格缺少覆盖。",13,MUTED,false);
                RhythmChart heat=new RhythmChart(context,data.weekdayHours,ignored->{});
                heat.evidence=data.evidence.rhythm;
                chart(card,heat,"rhythm",220);
                LinearLayout detail=column(card);
                detail.setTag("analytics.rhythm.selected");
                heat.onIndex=index->hourDetail(detail,index);
                int busiest=0;
                for(int i=1;i<168;i++)if(data.weekdayHours[i/24][i%24]>data.weekdayHours[busiest/24][busiest%24])busiest=i;
                heat.chosen=busiest;
                hourDetail(detail,busiest);
                fold(card,"星期与小时明细","analytics.rhythm.list",body ->
                        listCells(body,168,"cell",this::hourLabel,detail,index->{
                            heat.chosen=index;
                            heat.invalidate();
                            hourDetail(detail,index);
                        }));
            } else {
                if (occupied>0) hourRows(card,hours);
                if(data.browseDays>=2) {
                    LinearLayout detail=column(card);
                    fold(card,"星期与小时明细","analytics.rhythm.list",body ->
                            listCells(body,168,"cell",this::hourLabel,detail,index->hourDetail(detail,index)));
                }
            }
            if(data.browseDays>=2) {
                if(largeType()) dailyMeans(card);
                else JournalComparisons.rhythm(context,card,data,false);
                heading(card,"活跃日历");
                int from=Math.max(0,data.days.size()-84);
                CalendarChart calendar=new CalendarChart(context,data.days.subList(from,data.days.size()),ignored->{});
                calendar.evidence=data.evidence.rhythm;
                if(!largeType())chart(card,calendar,"calendar",Math.max(95,40+((data.days.size()-from+12)/7)*22));
                LinearLayout detail=column(card);
                detail.setTag("analytics.calendar.selected");
                calendar.onIndex=index->dateDetail(detail,from+index);
                if(from>0 && !largeType())add(card,"图中显示最近 84 天，其他日期可在下方查看。",13,MUTED,false);
                fold(card,"全部日期明细","analytics.calendar.list",body ->
                        listCells(body,data.days.size(),"date",i->dayLabel(data.days.get(i),data.evidence.rhythm),detail,index->{
                            calendar.chosen=index<from?-1:index-from;
                            calendar.invalidate();
                            dateDetail(detail,index);
                        }));
            } else dailyMeans(card);
        }
        host.analysis(card,"hours");
        LinearLayout behavior=host.section("associations","连续浏览与重逢");
        stories.rhythmDetails(behavior);
        if(data.evidence.behavior.timingDetails.isEmpty()){
            if(data.capturedVisits>0)add(behavior,"可见片段 "+number(data.capturedVisits)+" 段 · 采样停留 "
                    +duration(data.visibleMillis)+"。",14,TEXT,true);
            else add(behavior,"—  没有可用的可见片段明细。",14,MUTED,false);
            if(!data.topicHours.isEmpty())joint(behavior,data.topicHours,"topicHours");
            if(!data.typeActions.isEmpty())joint(behavior,data.typeActions,"typeActions");
        }
        host.analysis(behavior,"associations");
    }

    private void dailyMeans(LinearLayout target){
        long[] views=new long[2];int[] days=new int[2];
        for(var day:data.days)if(day.views>0){
            int index=LocalDate.parse(day.date).getDayOfWeek().getValue()>=6?1:0;
            days[index]++;views[index]+=day.views;
        }
        for(int i=0;i<2;i++)add(target,(i==0?"工作日":"周末")+"  "+(days[i]==0?"—  无浏览日":
                days[i]+" 天 · 日均 "+String.format(Locale.ROOT,"%.1f",(double)views[i]/days[i])+" 次"),14,TEXT,false);
    }

    private void hourRows(LinearLayout parent,long[] hours){
        long max=1;for(long count:hours)max=Math.max(max,count);
        LinearLayout list=column(parent);
        LinearLayout detail=new LinearLayout(context);
        detail.setOrientation(LinearLayout.VERTICAL);
        for(int i=0;i<24;i++)if(hours[i]>0){
            int hour=i;
            TextView line=add(list,i+" 时     "+number(hours[i])+" 次   ›",15,TEXT,true);
            line.setMinHeight(dp(48));line.setGravity(android.view.Gravity.CENTER_VERTICAL);
            line.setFocusable(true);
            line.setTag("analytics.rhythm.hour."+i);
            line.setContentDescription(line.getText());
            android.graphics.drawable.GradientDrawable color=new android.graphics.drawable.GradientDrawable();
            color.setColor(ModuleTheme.isDark(context)?0xff2b4756:0xffdaecfa);
            color.setCornerRadius(dp(6));
            android.graphics.drawable.ClipDrawable bar=new android.graphics.drawable.ClipDrawable(color,
                    android.view.Gravity.START,android.graphics.drawable.ClipDrawable.HORIZONTAL);
            bar.setLevel((int)(10000d*hours[i]/max));
            line.setBackground(bar);
            line.setPadding(dp(10),dp(6),dp(8),dp(6));
            LinearLayout.LayoutParams params=(LinearLayout.LayoutParams)line.getLayoutParams();
            params.bottomMargin=dp(5);
            line.setOnClickListener(v->{
                list.removeView(detail);
                for(int j=0;j<list.getChildCount();j++){
                    TextView row=(TextView)list.getChildAt(j);
                    row.setSelected(row==v);
                    row.setText(android.text.TextUtils.concat(row==v?"✓   ":"",row.getContentDescription()));
                }
                list.addView(detail,list.indexOfChild(v)+1,new LinearLayout.LayoutParams(-1,-2));
                showCell(detail,hour+" 时 · "+number(hours[hour])+" 次浏览",data.evidence.rhythm.hour(hour));
            });
        }
    }

    private String hourLabel(int index){
        int day=index/24,hour=index%24;
        long count=data.weekdayHours[day][hour];
        return "周"+"一二三四五六日".charAt(day)+" "+hour+" 时 · "
                +(count==0&&!data.evidence.rhythm.completeWeekday(day)?"— 覆盖不完整":number(count)+" 次浏览");
    }
    private void hourDetail(LinearLayout detail,int index){
        showCell(detail,hourLabel(index),data.evidence.rhythm.cell(index/24,index%24));
    }
    private static String dayLabel(PortraitSnapshot.Day day,RhythmEvidence facts){
        String n=day.views==0 && !facts.completeDay(day.date)?"— 覆盖不完整":number(day.views)+" 次浏览";
        return day.date+" · "+n+" · 功能 "+number(day.features)+" 次";
    }
    private void dateDetail(LinearLayout detail,int index){
        var d=data.days.get(index);
        showCell(detail,dayLabel(d,data.evidence.rhythm),data.evidence.rhythm.day(d.date));
    }

    private void showCell(LinearLayout detail,String title,RhythmEvidence.Cell cell){
        detail.removeAllViews();
        TextView selected=add(detail,title,16,TEXT,true);
        selected.setTag("analytics.calendar.selected".equals(detail.getTag())
                ?"analytics.portrait.calendar.selection":"analytics.portrait.rhythm.selection");
        selected.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        if(cell==null){
            add(detail,"—  该时段没有保留可关联的片段明细。",13,MUTED,false);
            ModuleTheme.bind(detail);
            return;
        }
        String range=cell.first.equals(cell.last)?cell.first:cell.first+" 至 "+cell.last;
        StringBuilder fact=new StringBuilder("片段明细 ").append(range).append(" · ").append(cell.visits).append(" 段");
        if(data.evidence.rhythm.detailGap)fact.append(" · 覆盖不完整");
        fact.append("\n").append(counts(cell.types,cell.types.size(),"段"));
        if(!cell.topics.isEmpty())fact.append("\n标签出现  ").append(counts(cell.topics,4,"次"));
        if(cell.actions.isEmpty()) fact.append("\n手动互动 — 缺少可核对的动作记录");
        else{
            if(cell.manualVisits==0 && cell.actions.values().stream().anyMatch(row->!row.covered))
                fact.append("\n未见手动互动记录，部分动作覆盖不完整。");
            else fact.append("\n手动互动 ").append(cell.manualVisits).append(" 段，各动作按其有效片段计数");
            for(var row:cell.actions.values()){
                fact.append("\n").append(row.label).append("  ")
                        .append(!row.covered && row.manual==0?"—":row.manual).append('/').append(row.samples)
                        .append(" 段").append(row.covered?"":" · 覆盖不完整");
                if(!row.first.equals(cell.first) || !row.last.equals(cell.last)) {
                    fact.append(" · ").append(row.first);
                    if(!row.first.equals(row.last))fact.append(" 至 ").append(row.last);
                }
            }
        }
        add(detail,fact.toString(),14,MUTED,false);
        if(cell.topics.size()>4) {
            List<Rank> tail=cell.topics.subList(4,cell.topics.size());
            rankTail(detail,total(tail),tail,"其余 "+tail.size()+" 个话题","time-topics");
        }
        host.question(detail,title,"浏览范围 "+data.startDate+" 至 "+data.endDate+" · 本地时间\n"+title+"\n"+fact);
        ModuleTheme.bind(detail);
    }

    private static String counts(List<Rank> rows,int max,String unit){
        StringBuilder out=new StringBuilder();
        for(int i=0;i<Math.min(rows.size(),max);i++){
            if(i!=0)out.append("   ·   ");
            Rank item=rows.get(i); out.append(item.label).append(' ').append(number(item.count)).append(' ').append(unit);
        }
        return out.toString();
    }

    private void listCells(LinearLayout parent,int count,String key,java.util.function.IntFunction<String> name,
                           LinearLayout detail,IntConsumer select){
        LinearLayout rows=column(parent);
        int[] start={0};
        Button previous=rankTailButton("上一页","analytics.rhythm."+key+".previous");
        Button more=rankTailButton("下一页","analytics.rhythm."+key+".next");
        TextView page=add(parent,"",13,MUTED,false);
        if(count>12){
            LinearLayout nav=new LinearLayout(context);parent.addView(nav,-1,-2);
            nav.addView(host.controlView(previous),new LinearLayout.LayoutParams(0,-2,1));
            nav.addView(host.controlView(more),new LinearLayout.LayoutParams(0,-2,1));
        }
        Runnable render=()->{
            rows.removeAllViews();
            int end=Math.min(count,start[0]+12);
            for(int i=start[0];i<end;i++){
                int index=i;
                TextView row=add(rows,name.apply(i),14,TEXT,false);
                row.setMinHeight(dp(48));row.setGravity(android.view.Gravity.CENTER_VERTICAL);
                row.setTag("analytics.rhythm."+key+"."+i);
                row.setFocusable(true);
                row.setOnClickListener(v->{
                    for(int n=0;n<rows.getChildCount();n++){
                        TextView other=(TextView) rows.getChildAt(n);
                        other.setSelected(other==v);
                        other.setText(android.text.TextUtils.concat(other==v?"✓  ":"",name.apply(start[0]+n)));
                    }
                    select.accept(index);
                    detail.post(()->{
                        if(detail.isShown()) detail.requestRectangleOnScreen(new android.graphics.Rect(0,0,
                                detail.getWidth(),Math.min(detail.getHeight(),dp(210))),false);
                    });
                });
            }
            page.setText(String.format(Locale.CHINA,"%d–%d / %d",start[0]+1,end,count));
            previous.setEnabled(start[0]>0); more.setEnabled(end<count);
            ModuleTheme.bind(rows);
        };
        previous.setOnClickListener(v->{start[0]=Math.max(0,start[0]-12);render.run();});
        more.setOnClickListener(v->{if(start[0]+12<count)start[0]+=12;render.run();});
        render.run();
    }

    void overview() {
        LinearLayout card = host.section("这段时间的你");
        card.setTag("analytics.portrait.overview");
        add(card, "由本地行为记录拼出的阶段侧写", 13, MUTED, false);
        add(card, data.evidenceLevel + " · " + data.startDate + " — " + data.endDate, 13, MUTED, false);
        if (data.insights.isEmpty()) {
            add(card, "还没有足够的记录来描述你。继续使用后，内容、节奏与工具习惯会逐渐清晰。", 14, TEXT, false);
        }
        for (PortraitSnapshot.Insight insight : data.insights) {
            heading(card, insight.title);
            add(card, insight.body, 14, TEXT, false);
            disclosure(card, "查看依据与边界", insight.evidence + "\n" + insight.limitations,
                    "analytics.portrait.evidence." + insight.id);
        }
        disclosure(card, "这份侧写知道什么、还不知道什么", String.join("\n\n", data.coverage)
                + "\n\n刷到描述内容接触，不能单独证明喜欢。记录空白不等于没有使用；自动触发不能当作主动选择。"
                + "\n这不是心理测评，不推断职业、健康、政治或稳定人格。", "analytics.portrait.coverage");
        host.analysis(card, "portrait");
    }

    void charts() {
        calendar(); typeBands(); topics(); authors(); rhythm(); comparison(); associations();
    }

    private void calendar() {
        LinearLayout card = host.section("浏览足迹 · 日期热力图");
        List<PortraitSnapshot.Day> shown = data.days.subList(Math.max(0, data.days.size() - 84), data.days.size());
        TextView selected = add(card, paper ? "按日期排列的本地浏览记录" : "点选日期，查看那一天的浏览与功能次数", 13, MUTED, false);
        selected.setTag("analytics.portrait.calendar.selection");
        chart(card, new CalendarChart(context, shown, value -> select(selected, value)),
                "calendar", Math.max(108, 38 + (int) Math.ceil((shown.size() + 6) / 7.0) * 22));
        add(card, "色彩表示浏览次数；空心格表示无保留事件，可能是采集关闭或未覆盖。"
                + (data.days.size() > 84 ? "当前展示范围内最近 84 天。" : ""), 13, MUTED, false);
        host.analysis(card, "trend");
    }

    private void typeBands() {
        LinearLayout card = host.section("内容构成 · 随时间变化");
        typeHistory(card);
        host.analysis(card, "types");
    }
    private void typeHistory(LinearLayout card) {
        List<Band> bands = new ArrayList<>();
        Map<String, Integer> colors = new LinkedHashMap<>();
        int step = Math.max(1, (int) Math.ceil(data.days.size() / 6.0));
        for (int start = 0; start < data.days.size(); start += step) {
            int end = Math.min(start + step, data.days.size());
            Map<String, Long> counts = new LinkedHashMap<>();
            for (int index = start; index < end; index++) {
                for (Map.Entry<String, Long> type : data.days.get(index).types.entrySet()) {
                    String label = type.getKey().equals(LocalAnalytics.typeLabel("unknown"))
                            ? "未识别作品类型" : type.getKey();
                    counts.merge(label, type.getValue(), Long::sum);
                    if (!colors.containsKey(label)) colors.put(label, COLORS[colors.size() % COLORS.length]);
                }
            }
            String from = shortDate(data.days.get(start).date), to = shortDate(data.days.get(end - 1).date);
            bands.add(new Band(from.equals(to) ? from : from + "—" + to, counts));
        }
        TextView selected = add(card, paper ? "每行归一为 100%，色带表示该时段的内容构成" : "每行归一为 100%，点选色带查看原始次数", 13, MUTED, false);
        selected.setTag("analytics.portrait.types.selection");
        chart(card, new TypeChart(context, bands, colors, value -> select(selected, value)),
                "types", Math.max(76, bands.size() * 52));
        for (Map.Entry<String, Integer> item : colors.entrySet()) legend(card, item.getKey(), item.getValue());
        add(card, "比较的是已记录内容构成；空行表示缺少记录。Live 为实况照片；视频时长 ≥ 5 分钟计为长视频。", 13, MUTED, false);
    }

    private void topics() {
        topics(host.section(paper ? "话题排行 · 你的内容地图" : "你的内容世界 · 话题地图"), false);
    }
    private void topics(LinearLayout card, boolean journal) {
        if (data.topicTiles.isEmpty()) add(card, "暂无可识别话题，不能据此判断兴趣是否广泛。", 14, MUTED, false);
        else {
            LinearLayout figure = paperFigure(card);
            TextView selected = add(figure, paper ? "面积代表话题出现次数，图下列出主要话题和其余话题的汇总" : "面积代表话题出现次数，点选色块查看完整名称", 13, MUTED, false);
            selected.setTag(journal ? "analytics.journal.topics.selection" : "analytics.portrait.topics.selection");
            String tail = tailLabel(data.topicTail);
            chart(figure, new TopicChart(context, data.topicTiles, topicColors, tail, value -> select(selected, value)), journal ? "journal.topics" : "topics", 175);
            for (int index = 0; index < data.topicTiles.size(); index++) {
                Rank rank = data.topicTiles.get(index);
                if (tail != null && index == data.topicTiles.size() - 1) {
                    rankTail(card, rank.count, data.topicTail, tail, "topic-tail");
                    continue;
                }
                legend(index == 0 ? figure : card, topicColors.marker(rank.label)+"  "+rank.label + " · " + number(rank.count) + " 次",
                        topicColors.color(rank.label, !paper && ModuleTheme.isDark(context)));
            }
        }
        add(card, "识别到 " + number(data.topicCount) + " 个话题，共 " + number(data.topicOccurrences)
                + " 次标签出现。一个作品可能有多个话题；标签不是独立作品，也不是使用者自述兴趣。", 13, MUTED, false);
        if (!journal) host.analysis(card, "topics");
    }

    private void authors() {
        authors(host.section(paper ? "作者排行 · 接触来源曲线" : "接触来源 · 作者集中曲线"), false);
    }
    private void authors(LinearLayout card, boolean journal) {
        if (data.authorPareto.isEmpty()) add(card, "暂无可识别作者，暂不能描述接触来源。", 14, MUTED, false);
        else {
            LinearLayout figure = paperFigure(card);
            TextView selected = add(figure, "按出现次数排序，曲线表示累计占比", 13, MUTED, false);
            selected.setTag(journal ? "analytics.journal.authors.selection" : "analytics.portrait.authors.selection");
            String tail = tailLabel(data.authorTail);
            chart(figure, new AuthorChart(context, data.authorPareto, tail, value -> select(selected, value)), journal ? "journal.authors" : "authors", 165);
            for (int index = 0; index < data.authorPareto.size(); index++) {
                Rank rank = data.authorPareto.get(index);
                if (tail != null && index == data.authorPareto.size() - 1) {
                    rankTail(card, rank.count, data.authorTail, tail, "author-tail");
                    continue;
                }
                add(index == 0 ? figure : card, (index + 1) + "  " + rank.label + " · " + number(rank.count) + " 次", 13, MUTED, false);
            }
        }
        add(card, "共接触 " + number(data.authorCount) + " 位可识别作者。跨日再次遇见的作品占比 "
                + pct(data.crossDayRepeatShare) + "。反复刷到可能来自推荐，不等于主动关注或重看。", 13, MUTED, false);
        host.analysis(card, "authors");
    }

    private void rhythm() {
        rhythm(host.section("一周节奏 · 星期 × 小时"), false);
    }
    private void rhythm(LinearLayout card, boolean journal) {
        if (!hasTimedViews()) {
            add(card, "此区间没有可用的分时浏览记录，无法计算夜间或周末占比。", 13, MUTED, false);
            host.analysis(card, "hours");
            return;
        }
        TextView selected = add(card, paper ? "颜色深浅表示各星期、小时的记录次数" : "点选格子查看次数；辅助功能点击可依次查看", 13, MUTED, false);
        selected.setTag(journal ? "analytics.journal.rhythm.selection" : "analytics.portrait.rhythm.selection");
        RhythmChart chart=new RhythmChart(context,data.weekdayHours,value->select(selected,value));
        chart.evidence=data.evidence.rhythm;
        chart(card,chart,journal ? "journal.rhythm" : "rhythm",220);
        add(card, "按事件发生时的本地时间统计。夜间（0—5 时）占 " + pct(data.nightShare)
                + "，周末占 " + pct(data.weekendShare)
                + "。空心格缺少覆盖，浅底为已覆盖的零次记录。", 13, MUTED, false);
        host.analysis(card, "hours");
    }

    private boolean hasTimedViews() {
        for (long[] day : data.weekdayHours) for (long count : day) if (count > 0) return true;
        return false;
    }

    private void comparison() {
        if (data.startDate.equals(data.endDate)) return;
        LinearLayout card = host.section("最近的变化 · 与自己对照");
        PortraitSnapshot.Comparison comparison = data.comparison;
        if (comparison == null) { add(card, "暂无可比较的前一时段。", 14, MUTED, false); return; }
        add(card, "本期 " + comparison.currentStart + " — " + comparison.currentEnd
                + "\n前期 " + comparison.previousStart + " — " + comparison.previousEnd, 13, MUTED, false);
        if (!comparison.currentComplete || !comparison.previousComplete) {
            add(card, "记录覆盖尚不完整，暂不判断上升或下降。", 14, TEXT, true);
        }
        TextView selected = add(card, "灰点为前期，蓝点为本期；每项使用独立刻度", 13, MUTED, false);
        selected.setTag("analytics.portrait.comparison.selection");
        chart(card, new CompareChart(context, comparison, value -> select(selected, value)), "comparison", 155);
        add(card, comparison.limitation, 13, MUTED, false);
        topicChanges(card, comparison);
        if (data.weekComparison != null) periodEvidence(card, "最近 7 天", data.weekComparison);
        if (data.monthComparison != null) periodEvidence(card, "最近 30 天", data.monthComparison);
        host.analysis(card, "changes");
    }

    private void topicChanges(LinearLayout card, PortraitSnapshot.Comparison comparison) {
        heading(card, "话题迁移 · 前期 → 本期");
        List<Rank> current = namedTopics(comparison.currentTopics);
        List<Rank> previous = namedTopics(comparison.previousTopics);
        if (current.isEmpty() || previous.isEmpty()) {
            String missing = current.isEmpty() && previous.isEmpty() ? "两期" : current.isEmpty() ? "本期" : "前期";
            TextView empty = add(card, missing + "缺少可比话题记录，暂不判断主题变化。采集空白或未识别话题不代表没有兴趣。", 13, MUTED, false);
            empty.setTag("analytics.portrait.comparison.topics.empty");
            return;
        }
        List<String> labels = new ArrayList<>();
        for (int index = 0; index < Math.min(3, current.size()); index++) labels.add(current.get(index).label);
        for (int index = 0; index < Math.min(3, previous.size()) && labels.size() < 5; index++) {
            String label = previous.get(index).label;
            if (!labels.contains(label)) labels.add(label);
        }
        for (int index = 0; index < labels.size(); index++) {
            String name = labels.get(index);
            TextView row = add(card, name + "\n" + rankDescription(previous, name) + "  →  "
                    + rankDescription(current, name), 13, MUTED, false);
            row.setTag("analytics.portrait.comparison.topics.row." + index);
        }
        add(card, "展示两个已结束时段的名次和记录次数。未入摘要不等于零，榜单变化不直接代表兴趣改变。", 13, MUTED, false);
    }

    private static List<Rank> namedTopics(List<Rank> ranks) {
        List<Rank> result = new ArrayList<>();
        for (Rank rank : ranks) if (!rank.label.startsWith("其他（")) result.add(rank);
        return result;
    }

    private static String rankDescription(List<Rank> ranks, String name) {
        for (int index = 0; index < ranks.size(); index++) if (ranks.get(index).label.equals(name)) {
            return "第 " + (index + 1) + " · " + number(ranks.get(index).count) + " 次";
        }
        return "未列入摘要";
    }

    private void periodEvidence(LinearLayout card, String label, PortraitSnapshot.Comparison item) {
        disclosure(card, label + "对照依据", "本期 " + item.currentStart + " — " + item.currentEnd + "："
                + number(item.currentViews) + " 次浏览，" + number(item.currentFeatures) + " 次功能触发。"
                + "\n前期 " + item.previousStart + " — " + item.previousEnd + "：" + number(item.previousViews)
                + " 次浏览，" + number(item.previousFeatures) + " 次功能触发。\n" + item.limitation,
                "analytics.portrait.period." + label);
    }

    private void associations() {
        LinearLayout card = host.section("从接触到行动 · 关联线索");
        if (!data.featureSources.isEmpty()) {
            heading(card, "功能触发来源");
            for (Rank source : data.featureSources) add(card, source.label + " · " + number(source.count) + " 次", 13, MUTED, false);
        }
        if (!data.evidence.behavior.details.isEmpty()) {
            var behavior=data.evidence.behavior;
            add(card,"保留片段从 "+behavior.startDate+" 至 "+behavior.endDate+"，共 "+number(behavior.visits)
                    +" 段。以下时段和操作均按片段开始日归类。",13,MUTED,false);
        }
        if (data.topicHours.isEmpty() && data.typeActions.isEmpty()) {
            add(card, "尚无可关联的记录。不能把独立的夜间次数、话题次数与保存次数拼成同一次行为。", 14, MUTED, false);
        }
        if (!data.topicHours.isEmpty()) {
            heading(card, "同一次接触中的话题与时段");
            joint(card, data.topicHours, "topicHours");
            add(card, "时段指可见片段开始的小时；每段可含多个话题。这里不是停留时长分布。", 13, MUTED, false);
        }
        if (!data.typeActions.isEmpty()) {
            heading(card, "同一次接触中的内容与动作");
            joint(card, data.typeActions, "typeActions");
        }
        add(card, "可见片段 " + number(data.capturedVisits) + " 段；已结束 " + number(data.finishedVisits)
                + " 段，确认可见停留合计 " + duration(data.visibleMillis) + "。停留不等于完整观看或喜欢；自动行为单独标注。", 13, MUTED, false);
        host.analysis(card, "associations");
    }

    private void joint(LinearLayout card, List<PortraitSnapshot.Joint> joints, String key) {
        int count = Math.min(8, joints.size());
        for (int index = 0; index < count; index++) {
            PortraitSnapshot.Joint item = joints.get(index);
            TextView row = add(card, item.left + "  →  " + item.right + "\n" + number(item.count) + " 次关联", 13, TEXT, false);
            row.setTag("analytics.portrait." + key + "." + index);
        }
    }

    private LinearLayout paperFigure(LinearLayout card) {
        if (!paper) return card;
        LinearLayout figure = new LinearLayout(context); figure.setOrientation(LinearLayout.VERTICAL);
        figure.setTag("report.keepTogether"); card.addView(figure, -1, -2); return figure;
    }
    private void legend(LinearLayout card, String text, int color) {
        LinearLayout row = new LinearLayout(context);
        row.setGravity(android.view.Gravity.CENTER_VERTICAL);
        View swatch = new View(context); swatch.setBackgroundColor(color);
        ModuleTheme.preserveColors(swatch);
        row.addView(swatch, new LinearLayout.LayoutParams(dp(10), dp(10)));
        TextView label = new TextView(context); label.setText(text); label.setTextSize(13); label.setTextColor(TEXT);
        label.setIncludeFontPadding(false);
        label.setPadding(dp(8), dp(5), 0, dp(5));
        row.addView(label, new LinearLayout.LayoutParams(0, -2, 1));
        card.addView(row, new LinearLayout.LayoutParams(-1, -2));
    }
    private void chart(LinearLayout parent, View view, String key, int height) {
        if (paper && view instanceof Chart) {
            ((Chart) view).paper = true;
            view.setClickable(false); view.setFocusable(false);
        }
        view.setTag("analytics.portrait." + key + ".chart");
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, dp(height));
        params.topMargin = dp(8);
        params.bottomMargin = dp(4);
        parent.addView(view, params);
    }
    private void heading(LinearLayout parent, String value) {
        TextView text = add(parent, value, 16, TEXT, true);
        if (paper) text.setTag("report.keepWithNext");
        text.setPadding(0, dp(12), 0, dp(4));
    }
    private TextView add(LinearLayout parent, String value, int size, int color, boolean bold) {
        TextView text = new TextView(context); text.setText(value); text.setTextSize(size); text.setTextColor(color);
        text.setIncludeFontPadding(false);
        text.setPadding(0, dp(4), 0, dp(4)); text.setLineSpacing(dp(2), 1);
        if (bold) text.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        parent.addView(text, new LinearLayout.LayoutParams(-1, -2)); return text;
    }
    private void disclosure(LinearLayout card, String label, String content, String tag) {
        if (paper) {
            heading(card, label.replace("查看", ""));
            TextView evidence = add(card, content, 13, MUTED, false);
            evidence.setTag(tag + ".text");
            return;
        }
        Button button = host.button(context); button.setText(label); button.setTextSize(14); button.setTextColor(ACCENT);
        button.setAllCaps(false); button.setMinHeight(dp(48)); button.setMinimumHeight(dp(48));
        button.setPadding(dp(12), dp(8), dp(12), dp(8)); button.setBackgroundColor(Color.TRANSPARENT); button.setTag(tag);
        card.addView(host.controlView(button), new LinearLayout.LayoutParams(-1, -2));
        TextView evidence = add(card, content, 13, MUTED, false); evidence.setVisibility(View.GONE);
        evidence.setTag(tag + ".text"); evidence.setTextIsSelectable(true);
        button.setContentDescription(label + "，已收起");
        button.setOnClickListener(view -> {
            boolean expand = evidence.getVisibility() != View.VISIBLE;
            evidence.setVisibility(expand ? View.VISIBLE : View.GONE);
            button.setContentDescription(label + (expand ? "，已展开" : "，已收起"));
        });
    }

    private static String tailLabel(List<Rank> tail) {
        return tail.isEmpty() ? null : "其余 " + number(tail.size()) + " 类";
    }

    private void rankTail(LinearLayout parent, long count, List<Rank> items, String title, String key) {
        String summary = title + " · " + number(count) + " 次";
        if (paper) {
            add(parent, summary, 13, MUTED, false);
            return;
        }
        String tag = "analytics.portrait." + key;
        Button toggle = rankTailButton(ModuleUiStrings.get(context, R.string.analytics_tail_expand, "展开%1$s", summary),
                tag + ".toggle");
        parent.addView(host.controlView(toggle), new LinearLayout.LayoutParams(-1, -2));
        LinearLayout detail = new LinearLayout(context);
        detail.setOrientation(LinearLayout.VERTICAL);
        detail.setVisibility(View.GONE);
        parent.addView(detail, -1, -2);
        toggle.setOnClickListener(view -> {
            boolean open = detail.getVisibility() != View.VISIBLE;
            if (open && detail.getChildCount() == 0) populateRankTail(detail, items, tag);
            detail.setVisibility(open ? View.VISIBLE : View.GONE);
            toggle.setText(ModuleUiStrings.get(context, open ? R.string.analytics_tail_collapse : R.string.analytics_tail_expand,
                    open ? "收起%1$s" : "展开%1$s", summary));
        });
    }

    private void populateRankTail(LinearLayout detail, List<Rank> items, String tag) {
        LinearLayout rows = new LinearLayout(context);
        rows.setOrientation(LinearLayout.VERTICAL);
        rows.setTag(tag + ".rows");
        detail.addView(rows, -1, -2);
        if (items.size() <= TAIL_PAGE_SIZE) {
            renderRankTail(rows, items, 0, items.size());
            return;
        }
        TextView range = add(detail, "", 13, MUTED, false);
        LinearLayout pager = new LinearLayout(context);
        Button previous = rankTailButton("上一页", tag + ".previous");
        Button next = rankTailButton("下一页", tag + ".next");
        pager.addView(host.controlView(previous), new LinearLayout.LayoutParams(0, -2, 1));
        pager.addView(host.controlView(next), new LinearLayout.LayoutParams(0, -2, 1));
        detail.addView(pager, -1, -2);
        int[] start = {0};
        Runnable showPage = () -> {
            int end = Math.min(items.size(), start[0] + TAIL_PAGE_SIZE);
            renderRankTail(rows, items, start[0], end);
            range.setText(ModuleUiStrings.get(context, R.string.analytics_tail_page, "第 %1$s–%2$s 项，共 %3$s 项",
                    number(start[0] + 1), number(end), number(items.size())));
            previous.setEnabled(start[0] > 0);
            next.setEnabled(end < items.size());
        };
        previous.setOnClickListener(view -> {
            start[0] = Math.max(0, start[0] - TAIL_PAGE_SIZE);
            showPage.run();
        });
        next.setOnClickListener(view -> {
            if (start[0] + TAIL_PAGE_SIZE < items.size()) start[0] += TAIL_PAGE_SIZE;
            showPage.run();
        });
        showPage.run();
    }

    private void renderRankTail(LinearLayout rows, List<Rank> items, int start, int end) {
        rows.removeAllViews();
        for (int i = start; i < end; i++) {
            Rank item = items.get(i);
            add(rows, item.label + " · " + number(item.count) + " 次", 13, TEXT, false);
        }
    }

    private Button rankTailButton(String title, String tag) {
        Button button = host.button(context);
        button.setText(title);
        button.setTextSize(14);
        button.setTextColor(ACCENT);
        button.setAllCaps(false);
        button.setMinHeight(dp(48));
        button.setMinimumHeight(dp(48));
        button.setTag(tag);
        return button;
    }
    private static void select(TextView label, String value) { label.setText(value); label.announceForAccessibility(value); }
    private int dp(float value) { return Math.round(value * context.getResources().getDisplayMetrics().density); }
    private static String number(long value) { return String.format(Locale.US, "%,d", value); }
    private static String pct(double value) { return String.format(Locale.ROOT, "%.1f%%", value * 100); }
    private static String shortDate(String value) { return value.length() >= 10 ? value.substring(5).replace('-', '/') : value; }
    private static String duration(long millis) { return millis < 60_000 ? (millis / 1000) + " 秒" : (millis / 60_000) + " 分钟"; }
    private static long total(List<Rank> ranks) { long total = 0; for (Rank rank : ranks) total += rank.count; return total; }

    private static final class Band {
        final String label; final Map<String, Long> counts;
        Band(String label, Map<String, Long> counts) { this.label = label; this.counts = counts; }
    }
    private static final class Hit {
        final RectF rect; final String label;
        Hit(RectF rect, String label) { this.rect = rect; this.label = label; }
    }
    private abstract static class Chart extends View {
        boolean paper;
        IntConsumer onIndex;
        RhythmEvidence evidence;
        final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        final List<Hit> hits = new ArrayList<>(); final Consumer<String> selection;
        int chosen = -1; float downX, downY;
        private Picture drawing;
        private int drawingWidth, drawingHeight;
        private float drawingDensity, drawingFontScale;
        private boolean drawingDark;

        // Data is immutable for this chart. Cache geometry, labels and accessibility hit targets
        // across selection redraws; record again on size, density, font scale or theme changes.
        @Override protected final void onDraw(Canvas canvas) {
            float density = getResources().getDisplayMetrics().density;
            float fontScale = getResources().getDisplayMetrics().scaledDensity;
            boolean dark = !paper && ModuleTheme.isDark(getContext());
            if (getWidth() <= 0 || getHeight() <= 0) return;
            if (drawing == null || drawingWidth != getWidth() || drawingHeight != getHeight()
                    || drawingDensity != density || drawingFontScale != fontScale || drawingDark != dark) {
                recordChart(density, fontScale, dark);
            }
            canvas.drawPicture(drawing);
            selection(canvas);
        }

        private void recordChart(float density, float fontScale, boolean dark) {
            Picture next = new Picture();
            Canvas recorded = next.beginRecording(getWidth(), getHeight());
            try { drawChart(recorded); }
            finally { next.endRecording(); }
            drawingWidth = getWidth(); drawingHeight = getHeight();
            drawingDensity = density; drawingFontScale = fontScale; drawingDark = dark;
            drawing = next;
        }

        abstract void drawChart(Canvas canvas);

        @Override protected void onDetachedFromWindow() {
            drawing = null;
            super.onDetachedFromWindow();
        }
        Chart(Context context, Consumer<String> selection) {
            super(context); this.selection = selection; setClickable(true); setFocusable(true);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
        }
        float d(float value) { return value * getResources().getDisplayMetrics().density; }
        int color(int value) { return paper ? value : ModuleTheme.color(getContext(), value); }
        void label(Canvas canvas, String text, float x, float y, int color, float size, Paint.Align align) {
            paint.setStyle(Paint.Style.FILL); paint.setColor(color == Color.WHITE ? Color.WHITE : color(color)); paint.setTextAlign(align);
            paint.setTypeface(Typeface.DEFAULT); paint.setTextSize(size * getResources().getDisplayMetrics().scaledDensity);
            canvas.drawText(text, x, y, paint);
        }
        void box(Canvas canvas, RectF bounds, int color) { paint.setStyle(Paint.Style.FILL); paint.setColor(color); canvas.drawRoundRect(bounds, d(3), d(3), paint); }
        void hit(RectF bounds, String label) { hits.add(new Hit(new RectF(bounds), label)); }
        void describe(String title) {
            if(onIndex!=null){
                setContentDescription(title+" · 本地时间。点击依次查看，下方明细可按列表选择。");
                return;
            }
            StringBuilder text = new StringBuilder(title).append("。点击选择，辅助功能点击依次查看。");
            for (Hit hit : hits) text.append(hit.label).append("；");
            setContentDescription(text.toString());
        }
        void selection(Canvas canvas) {
            if (chosen < 0 || chosen >= hits.size()) return;
            paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(d(2)); paint.setColor(color(TEXT));
            canvas.drawRoundRect(hits.get(chosen).rect, d(3), d(3), paint); paint.setStyle(Paint.Style.FILL);
        }
        @Override public boolean performClick() {
            super.performClick(); if (hits.isEmpty()) return false;
            choose((chosen+1)%hits.size());
            return true;
        }
        private void choose(int index) {
            chosen=index;
            selection.accept(hits.get(chosen).label);
            if(onIndex!=null)onIndex.accept(index);
            invalidate();
        }
        @Override public boolean onTouchEvent(MotionEvent event) {
            if (event.getActionMasked() == MotionEvent.ACTION_DOWN) { downX = event.getX(); downY = event.getY(); return true; }
            if (event.getActionMasked() == MotionEvent.ACTION_UP) {
                if (Math.abs(downX - event.getX()) + Math.abs(downY - event.getY()) < d(16)) {
                    for (int index = 0; index < hits.size(); index++) if (hits.get(index).rect.contains(event.getX(), event.getY())) {
                        choose(index); super.performClick(); break;
                    }
                }
                return true;
            }
            return event.getActionMasked() != MotionEvent.ACTION_CANCEL;
        }
        @Override protected void onConfigurationChanged(Configuration config) { super.onConfigurationChanged(config); invalidate(); }
        int intensity(long value, long max) {
            if (value <= 0) return color(0xFFEEEFF3);
            float strength = .18f + .82f * (float) Math.sqrt(value / (double) Math.max(1, max));
            int background = !paper && ModuleTheme.isDark(getContext()) ? 0xFF252B31 : 0xFFEAF4FE;
            return Color.rgb(Math.round(Color.red(background) * (1 - strength) + 22 * strength),
                    Math.round(Color.green(background) * (1 - strength) + 131 * strength),
                    Math.round(Color.blue(background) * (1 - strength) + 238 * strength));
        }
    }

    private static final class CalendarChart extends Chart {
        final List<PortraitSnapshot.Day> days;
        CalendarChart(Context context, List<PortraitSnapshot.Day> days, Consumer<String> selection) { super(context, selection); this.days = days; }
        @Override void drawChart(Canvas canvas) {
            hits.clear(); String[] labels = {"一", "二", "三", "四", "五", "六", "日"};
            float cell = getWidth() / 7f; long max = 1; for (PortraitSnapshot.Day day : days) max = Math.max(max, day.views);
            for (int column = 0; column < 7; column++) label(canvas, labels[column], (column + .5f) * cell, d(15), MUTED, 11, Paint.Align.CENTER);
            int offset = days.isEmpty() ? 0 : LocalDate.parse(days.get(0).date).getDayOfWeek().getValue() - 1;
            for (int index = 0; index < days.size(); index++) {
                PortraitSnapshot.Day day = days.get(index); int slot = index + offset;
                float x = slot % 7 * cell, y = d(26 + slot / 7 * 22);
                RectF bounds = new RectF(x + d(3), y, x + cell - d(3), y + d(18));
                boolean missing=day.views==0 && (evidence==null?day.features==0:!evidence.completeDay(day.date));
                if(!missing)box(canvas, bounds, intensity(day.views, max));
                if (missing) {
                    paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(d(1)); paint.setColor(color(0xFFE2E7E8)); canvas.drawRoundRect(bounds, d(3), d(3), paint);
                }
                label(canvas, day.date.substring(8), x + cell / 2, y + d(13), day.views > max / 2 ? Color.WHITE : TEXT, 10, Paint.Align.CENTER);
                hit(bounds, evidence==null?day.date+" · 浏览 "+number(day.views)+" 次 · 功能 "+number(day.features)+" 次"
                        + (missing?" · 无保留事件，使用情况未知":""):dayLabel(day,evidence));
            }
            describe("日期热力图");
        }
    }

    private static final class RhythmChart extends Chart {
        final long[][] values;
        RhythmChart(Context context, long[][] values, Consumer<String> selection) { super(context, selection); this.values = values; }
        @Override void drawChart(Canvas canvas) {
            hits.clear(); long max = 1; for (long[] day : values) for (long count : day) max = Math.max(max, count);
            String[] weekdays = {"周一", "周二", "周三", "周四", "周五", "周六", "周日"};
            float left = d(29), unit = Math.max(1, getWidth() - left) / 24;
            for (int day = 0; day < 7; day++) {
                label(canvas, weekdays[day], 0, d(41 + day * 25), MUTED, 10, Paint.Align.LEFT);
                for (int hour = 0; hour < 24; hour++) {
                    long count = day < values.length && hour < values[day].length ? values[day][hour] : 0;
                    RectF bounds = new RectF(left + hour * unit + d(.6f), d(27 + day * 25), left + (hour + 1) * unit - d(.6f), d(47 + day * 25));
                    boolean missing=count==0 && (evidence==null || !evidence.completeWeekday(day));
                    if (missing) {
                        paint.setStyle(Paint.Style.STROKE);
                        paint.setStrokeWidth(d(.8f));
                        paint.setColor(color(0xFFD5DDE3));
                        canvas.drawRoundRect(bounds,d(2),d(2),paint);
                    } else box(canvas, bounds, intensity(count,max));
                    hit(bounds, weekdays[day] + " " + hour + " 时 · "
                            + (missing ? "无保留浏览记录，覆盖未知" : number(count) + " 次浏览记录"));
                }
            }
            for (int hour = 0; hour < 24; hour += 6) label(canvas, hour + "时", left + hour * unit, d(15), MUTED, 10, Paint.Align.LEFT);
            describe("星期与小时热力图");
        }
    }

    private static final class TypeChart extends Chart {
        final List<Band> bands; final Map<String, Integer> colors;
        TypeChart(Context context, List<Band> bands, Map<String, Integer> colors, Consumer<String> selection) { super(context, selection); this.bands = bands; this.colors = colors; }
        @Override void drawChart(Canvas canvas) {
            hits.clear();
            for (int index = 0; index < bands.size(); index++) {
                Band band = bands.get(index); long total = 0; for (long count : band.counts.values()) total += count;
                float y = d(index * 52 + 17);
                label(canvas, band.label + " · " + number(total) + " 次", 0, y, MUTED, 11, Paint.Align.LEFT);
                box(canvas, new RectF(0, y + d(6), getWidth(), y + d(24)), color(0xFFEEEFF3));
                float x = 0;
                for (Map.Entry<String, Long> item : band.counts.entrySet()) {
                    if (item.getValue() <= 0 || total <= 0) continue;
                    float next = x + getWidth() * item.getValue() / (float) total;
                    RectF bounds = new RectF(x, y + d(6), next, y + d(24)); box(canvas, bounds, colors.get(item.getKey()));
                    hit(bounds, band.label + " · " + item.getKey() + " " + number(item.getValue()) + " 次 · " + pct(item.getValue() / (double) total)); x = next;
                }
            }
            describe("内容构成百分比色带");
        }
    }

    private static final class TopicChart extends Chart {
        final List<Rank> ranks;
        final JournalTopicColors colors;
        final String tail;
        TopicChart(Context context, List<Rank> ranks, JournalTopicColors colors, String tail, Consumer<String> selection) {
            super(context, selection); this.ranks = ranks; this.colors = colors; this.tail = tail;
        }
        @Override void drawChart(Canvas canvas) {
            hits.clear(); long remaining = total(ranks); RectF available = new RectF(0, d(6), getWidth(), getHeight() - d(6));
            for (int index = 0; index < ranks.size(); index++) {
                Rank rank = ranks.get(index); if (rank.count <= 0 || remaining <= 0) continue;
                RectF tile = new RectF(available); float fraction = rank.count / (float) remaining;
                if (available.width() >= available.height()) { tile.right = tile.left + available.width() * fraction; available.left = tile.right; }
                else { tile.bottom = tile.top + available.height() * fraction; available.top = tile.bottom; }
                remaining -= rank.count; RectF paintBounds = new RectF(tile); paintBounds.inset(d(1.5f), d(1.5f));
                boolean dark = !paper && ModuleTheme.isDark(getContext());
                int tileInk = dark ? 0xFF14243B : Color.WHITE;
                if (paintBounds.width() > 0 && paintBounds.height() > 0) box(canvas, paintBounds, colors.color(rank.label, dark));
                canvas.save(); canvas.clipRect(tile);
                paint.setTextSize(11 * getResources().getDisplayMetrics().scaledDensity);
                String name = tail != null && index == ranks.size() - 1 ? tail : colors.marker(rank.label)+" "+rank.label;
                String label = name; while (label.length() > 1 && paint.measureText(label) > tile.width() - d(10)) label = label.substring(0, label.length() - 1);
                if (!label.equals(name) && label.length() > 1) label = label.substring(0, label.length() - 1) + "…";
                if (tile.width() > d(28) && tile.height() > d(24)) label(canvas, label, tile.centerX(), tile.centerY(), tileInk, 11, Paint.Align.CENTER);
                if (tile.height() > d(46) && tile.width() > d(34)) label(canvas, number(rank.count), tile.centerX(), tile.centerY() + d(16), tileInk, 11, Paint.Align.CENTER);
                canvas.restore(); hit(tile, name + " · " + number(rank.count) + " 次标签出现");
            }
            describe("话题矩形树图");
        }
    }

    private static final class AuthorChart extends Chart {
        final List<Rank> ranks;
        final String tail;
        AuthorChart(Context context, List<Rank> ranks, String tail, Consumer<String> selection) {
            super(context, selection); this.ranks = ranks; this.tail = tail;
        }
        @Override void drawChart(Canvas canvas) {
            hits.clear();
            long total = total(ranks), accumulated = 0;
            paint.setTypeface(Typeface.DEFAULT);
            paint.setTextSize(10 * getResources().getDisplayMetrics().scaledDensity);
            float left = Math.max(d(34), paint.measureText("100%") + d(6));
            float right = getWidth() - Math.max(d(10), paint.measureText("其余") / 2 + d(2));
            float bottom = getHeight() - d(28), top = d(22);
            float width = right - left, lastX = left, lastY = bottom;
            for (int line = 0; line <= 2; line++) {
                float y = bottom - (bottom - top) * line / 2;
                paint.setColor(color(0xFFE2E7E8)); paint.setStrokeWidth(d(1)); canvas.drawLine(left, y, right, y, paint);
                label(canvas, line * 50 + "%", left - d(4), y + d(4), MUTED, 10, Paint.Align.RIGHT);
            }
            for (int index = 0; index < ranks.size(); index++) {
                Rank rank = ranks.get(index); accumulated += rank.count;
                float x = left + width * (index + 1) / Math.max(1, ranks.size()), y = bottom - (bottom - top) * accumulated / Math.max(1, total);
                paint.setColor(COLORS[0]); paint.setStrokeWidth(d(2.5f)); canvas.drawLine(lastX, lastY, x, y, paint); canvas.drawCircle(x, y, d(4), paint);
                boolean lastIsTail = index == ranks.size() - 1 && tail != null;
                label(canvas, (lastIsTail || index == 8 && rank.label.startsWith("其他（")) ? "其余" : String.valueOf(index + 1), x, bottom + d(18), MUTED, 10, Paint.Align.CENTER);
                hit(new RectF(x - d(10), top, x + d(10), bottom), (lastIsTail ? tail : rank.label) + " · " + number(rank.count) + " 次 · 累计 " + pct(accumulated / (double) Math.max(1, total)));
                lastX = x; lastY = y;
            }
            describe("作者累计占比，其他作者为合并分组");
        }
    }

    private static final class CompareChart extends Chart {
        final PortraitSnapshot.Comparison data;
        CompareChart(Context context, PortraitSnapshot.Comparison data, Consumer<String> selection) { super(context, selection); this.data = data; }
        @Override void drawChart(Canvas canvas) {
            hits.clear(); String[] labels = {"浏览次数", "功能触发"};
            long[] current = {data.currentViews, data.currentFeatures}, previous = {data.previousViews, data.previousFeatures};
            for (int index = 0; index < 2; index++) {
                float y = d(20 + index * 76), left = d(8), right = getWidth() - d(8);
                label(canvas, labels[index] + " · 前期 " + number(previous[index]) + " / 本期 " + number(current[index]), 0, y, MUTED, 11, Paint.Align.LEFT);
                long max = Math.max(1, Math.max(current[index], previous[index]));
                float oldX = left + (right - left) * previous[index] / max, newX = left + (right - left) * current[index] / max;
                paint.setStrokeWidth(d(3)); paint.setColor(color(0xFFE2E7E8)); canvas.drawLine(left, y + d(23), right, y + d(23), paint);
                paint.setColor(COLORS[0]); canvas.drawLine(oldX, y + d(23), newX, y + d(23), paint);
                paint.setColor(COLORS[5]); canvas.drawCircle(oldX, y + d(23), d(6), paint);
                paint.setColor(COLORS[0]); canvas.drawCircle(newX, y + d(23), d(4), paint);
                hit(new RectF(0, y - d(14), getWidth(), y + d(40)), labels[index] + " · 前期 " + number(previous[index]) + " · 本期 " + number(current[index])
                        + (!data.currentComplete || !data.previousComplete ? " · 覆盖不完整，不能判定趋势" : ""));
            }
            describe("前后期对照点图，每行独立刻度");
        }
    }
}
