package com.douai.module.ui;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.RelativeSizeSpan;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.douai.module.analytics.InteractionSnapshot;
import com.douai.module.analytics.InteractionSnapshot.Metric;
import com.douai.module.analytics.InteractionSnapshot.Topic;
import com.douai.module.analytics.PortraitEvidence;
import com.douai.module.analytics.PortraitEvidence.ActionCoverage;
import com.douai.module.analytics.PortraitEvidence.ActionRate;
import com.douai.module.analytics.PortraitEvidence.Group;

import java.util.List;
import java.util.Locale;
import java.util.function.IntConsumer;

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;

/** The phone keeps selections on the mounted report. The print layout always renders the same snapshot. */
final class InteractionViews {
    private static final String TAG="analytics.interaction.";
    private static final String[] LABELS={"点赞","收藏","关注","评论","回复","站内分享"};
    private static final int PAGE=8;
    private final Context context;
    private final PortraitEvidence evidence;
    private final InteractionSnapshot data;
    private final PortraitReportViews.Host host;
    private final JournalTopicColors colors;
    private final boolean paper,dark,large;
    private final int ink,muted,accent,surface,line;
    private int tab,group,page,selectedRow=-1,selectedColumn=-1,exposureColumn,exposureRow=-1;
    private boolean ratios,asList;
    private String detailId="";
    private LinearLayout view,comparison;

    InteractionViews(Context context, PortraitEvidence evidence, PortraitReportViews.Host host,
                     boolean paper, JournalTopicColors colors) {
        this.context=context;
        this.evidence=evidence;
        this.data=evidence.interactions;
        this.host=host;
        this.colors=colors;
        this.paper=paper;
        dark=!paper && ModuleTheme.isDark(context);
        large=!paper && context.getResources().getConfiguration().fontScale>=1.35f;
        ink=dark?0xfff5f7fb:0xff14243b;
        muted=dark?0xffbac7db:0xff4c6076;
        accent=dark?0xff9ec7ff:0xff1d527b;
        surface=dark?0xff253447:0xffedf3f9;
        line=dark?0xff425267:0xffdfe6ee;
    }

    void render(LinearLayout parent) {
        if (paper) { print(parent); return; }
        if (data.startDate.isEmpty()) {
            label(parent,"—  所选范围没有可核对的互动片段。",14,muted,false);
            return;
        }
        LinearLayout buttons=row(parent);
        view=column(parent);
        controls(buttons,"tab",new String[]{"我的操作","来源明细","话题对照"},tab,index->{
            tab=index;
            show();
        });
        show();
    }

    private void show() {
        view.removeAllViews();
        if (!data.startDate.isEmpty()) {
            String date=dates(data.startDate,data.endDate);
            String caption=date+(tab==0?"  ·  手动互动 "+data.manualVisits+" 段":"");
            if(partialCoverage())caption+="\n* 覆盖不完整，仅列保留计数。";
            label(view,caption,12,muted,false);
        }
        if (tab==0) manual();
        else if (tab==1) sources();
        else matrix();
    }

    private void manual() {
        detailId="";
        strip("仍保留",0,3);
        strip("已发布",3,5);
        LinearLayout share=group("站内分享");
        tile(share,data.metric("share_im"),"发送");
        tile(share,data.targets,"成功目标");
        LinearLayout outside=group("站外意图");
        tile(outside,data.external,"渠道选择");
        if (!data.externalChannels.isEmpty()) {
            TextView channels=label(outside,"渠道明细  ›",13,accent,true);
            channels.setGravity(Gravity.CENTER);
            press(channels,"channels",()->detail(data.external));
        }
        LinearLayout details=column(view);
        details.setTag(TAG+"manual.detail");
        label(view,"点数字查看来源、撤销和采集范围。站内仅确认服务端接受，站外仅记录渠道选择。",12,muted,false);
    }

    private void strip(String name,int first,int last) {
        LinearLayout section=group(name);
        for(int i=first;i<last;i++)tile(section,data.metrics.get(i),LABELS[i]);
    }

    private LinearLayout group(String name) {
        rule(view);
        LinearLayout group=large?column(view):row(view);
        TextView title=label(group,name,13,muted,true);
        if(!large)title.setLayoutParams(new LinearLayout.LayoutParams(dp(64),WRAP_CONTENT));
        return group;
    }

    private void tile(LinearLayout parent,Metric metric,String title) {
        String value=manualNumber(metric);
        SpannableStringBuilder text=new SpannableStringBuilder(value);
        if(known(metric)) {
            int length=text.length();
            text.append(" ").append(metric.unit);
            if(metric.coverage==ActionCoverage.PARTIAL)text.append("*");
            text.setSpan(new RelativeSizeSpan(.65f),length,text.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        int at=text.length();
        text.append(large?"   ":"\n").append(title);
        text.setSpan(new RelativeSizeSpan(.62f),at,text.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        TextView button=label(parent,text,20,ink,true);
        button.setGravity(large?Gravity.START|Gravity.CENTER_VERTICAL:Gravity.CENTER);
        press(button,"manual."+metric.id,()->detail(metric));
        button.setContentDescription(title+"，手动"+value+metric.unit+"，"+metric.dates()+"，"+metric.reason+"，查看依据");
    }

    private void detail(Metric m) {
        LinearLayout box=view.findViewWithTag(TAG+"manual.detail");
        if(box==null)return;
        boolean close=m.id.equals(detailId);
        box.removeAllViews();
        detailId=close?"":m.id;
        box.setVisibility(close?View.GONE:View.VISIBLE);
        if(close)return;
        shade(box);
        label(box,m.label+"  ·  "+(m.dates().isEmpty()?m.reason:m.dates()),15,ink,true);
        if(!known(m))return;
        StringBuilder fact=new StringBuilder(m.summary());
        if(m==data.external || m==data.targets)fact.insert(0,m.dates()+"  ");
        if(m==data.external)fact.append("仅表示选择渠道，未确认送达。");
        else if(m==data.targets)fact.append("按成功目标计数。多人同发可对应一次发送。");
        else if(m.state)fact.append("同一"+(m.id.equals("follow")?"作者":"作品")+"只保留最后确认的状态。");
        label(box,fact.toString(),14,ink,false);
        if(m==data.external)for(Metric channel:data.externalChannels)label(box,channel.summary(),13,muted,false);
        host.question(box,m.label,fact.toString());
    }

    private void sources() {
        sourceGroup("当前保留",data.metrics.subList(0,3),false);
        sourceGroup("确认成功",List.of(data.metric("comment"),data.metric("reply"),data.metric("share_im"),data.targets),false);
        sourceGroup("已撤销",data.metrics.subList(0,3),true);
        sourceGroup("站外渠道选择",List.of(data.external),false);
        for(Metric channel:data.externalChannels)source(channel,false);
        label(view,"撤销按确认次数统计。多人同发只计一次站内分享，成功目标独立计数。站外渠道选择不代表已发送。",13,muted,false);
    }

    private void sourceGroup(String title,List<Metric> metrics,boolean undo) {
        if(large)label(view,title,16,ink,true);
        else {
            LinearLayout h=row(view);
            for(String name:new String[]{title,"手动","自动","未知"}) {
                TextView titleView=label(h,name,12,muted,true);
                if(name.equals(title))titleView.setLayoutParams(new LinearLayout.LayoutParams(0,WRAP_CONTENT,1.9f));
                else titleView.setGravity(Gravity.END);
            }
        }
        for(Metric m:metrics)source(m,undo);
    }

    private void source(Metric m,boolean undo) {
        LinearLayout r=large?column(view):row(view);
        String name=(undo?"取消":"")+m.label;
        String unit=undo?"次":m.unit;
        var counts=undo?m.undone:m.counts;
        TextView title=label(r,name+" · "+unit+(m.coverage==ActionCoverage.PARTIAL?" *":""),14,ink,false);
        if(!large)title.setLayoutParams(new LinearLayout.LayoutParams(0,WRAP_CONTENT,1.9f));
        int[] values={counts.manual,counts.automatic,counts.unknown};
        String[] labels={"手动","自动","未知"};
        for(int i=0;i<3;i++){
            String number=known(m)?String.valueOf(values[i]):"—";
            TextView cell=label(r,(large?labels[i]+"   ":"")+number,16,i==0?ink:muted,i==0);
            cell.setGravity(large?Gravity.START:Gravity.END);
            cell.setTag(TAG+"sources."+(undo?"undo.":"")+m.id+"."+i);
            cell.setContentDescription(name+"，"+labels[i]+" "+number+unit+"，"+m.dates()+" "+m.reason);
        }
        LinearLayout box=column(view);
        r.setMinimumHeight(dp(48));
        r.setOnClickListener(v->{
            if(box.getChildCount()>0){box.removeAllViews();return;}
            label(box,m.summary(),13,muted,false);
        });
        if(m.coverage==ActionCoverage.UNKNOWN)label(view,m.reason,12,muted,false);
        rule(view);
    }

    private void matrix() {
        if(data.topics.isEmpty()){
            label(view,"没有可关联的带标签片段，暂时无法比较。",14,muted,false);
            return;
        }
        controls(row(view),"group",new String[]{"保留状态","发布与分享"},group,index->{group=index;show();});
        LinearLayout options=row(view);
        controls(options,"unit",new String[]{"片段数","比例"},ratios?1:0,index->{ratios=index==1;show();});
        if(!large){
            TextView switcher=label(options,asList?"用矩阵":"用列表",13,accent,true);
            switcher.setGravity(Gravity.CENTER);
            press(switcher,"mode",()->{asList=!asList;show();});
        }
        label(view,"仅手动操作 · 同一片段同一动作只计一次。— 表示无可用分母。",12,muted,false);
        int offset=group*3,from=page*PAGE,to=Math.min(data.topics.size(),from+PAGE);
        if(!asList&&!large){
            LinearLayout h=row(view);
            topicTitle(h,"话题",false);
            for(int col=offset;col<offset+3;col++){
                TextView label=label(h,col==5?"站内分享":LABELS[col],12,muted,true);
                label.setGravity(Gravity.CENTER);
            }
        }
        int[] maximum=new int[6];
        for(int i=from;i<to;i++)for(int col=offset;col<offset+3;col++)
            maximum[col]=Math.max(maximum[col],(int)data.topics.get(i).cell(col).withTopic.numerator);
        for(int index=from;index<to;index++){
            Topic topic=data.topics.get(index);
            boolean list=asList||large;
            LinearLayout line=list?column(view):row(view);
            topicTitle(line,topic.label,true);
            LinearLayout box=column(view);
            for(int col=offset;col<offset+3;col++){
                ActionRate rate=topic.cell(col);
                Group g=rate.withTopic;
                boolean valid=g.denominator>0;
                boolean partial=rate.actionCoverage==ActionCoverage.PARTIAL;
                String value=!valid?"—":ratios&&!partial?percent(g.rate):Long.toString(g.numerator)+(partial?"*":"");
                int c=col,r=index;
                boolean active=index==selectedRow&&col==selectedColumn;
                String visible=list?LABELS[col]+"    "+value+(valid?"    "+g.numerator+"/"+g.denominator+" 段":""):value;
                TextView cell=label(line,(active?"✓ ":"")+visible,14,ink,true);
                cell.setGravity(list?Gravity.CENTER_VERTICAL|Gravity.START:Gravity.CENTER);
                float intensity=!valid||partial?0:ratios?g.rate.floatValue():g.numerator/(float)Math.max(1,maximum[col]);
                cell.setBackground(background(blend(surface,accent,Math.min(.33f,.33f*intensity)),active));
                cell.setPadding(dp(list ? 10 : 4), dp(6), dp(list ? 10 : 4), dp(6));
                cell.setSelected(active);
                press(cell,"cell."+index+"."+col,()->{
                    selectedRow=active?-1:r;selectedColumn=active?-1:c;
                    show();
                    View selected=view.findViewWithTag(TAG+"cell."+r+"."+c);
                    if(selected!=null)selected.requestFocus();
                });
                cell.setContentDescription(topic.label+"，手动"+LABELS[col]+"，"+number(g,rate)+"，"+data.metrics.get(col).reason);
                if(active)cellDetail(box,rate);
            }
            rule(view);
        }
        label(view,"多标签可在多行命中，不能直接加总。",12,muted,false);
        if(data.topics.size()>PAGE){
            LinearLayout paging=row(view);
            TextView prev=label(paging,"上一页",14,accent,true);
            press(prev,"previous",()->{page--;show();});prev.setEnabled(from>0);
            label(paging,(page+1)+" / "+((data.topics.size()+PAGE-1)/PAGE),13,muted,false).setGravity(Gravity.CENTER);
            TextView next=label(paging,"下一页",14,accent,true);
            press(next,"next",()->{page++;show();});next.setEnabled(to<data.topics.size());
        }
    }

    private void cellDetail(LinearLayout box,ActionRate rate){
        shade(box);
        String title=rate.topic+" · "+rate.label;
        label(box,title,16,ink,true);
        String period=dates(rate.startDate,rate.endDate);
        String comparison="带此话题 "+number(rate.withTopic,rate)+"\n其他已识别话题 "+number(rate.withoutTopic,rate);
        String difference=rate.eligible&&rate.differencePoints!=null
                ?"相差 "+PortraitStoryViews.points(rate.differencePoints):"样本或覆盖不足，仅列已有记录。";
        if(!period.isEmpty())label(box,period,13,muted,false);
        label(box,comparison,14,ink,false);
        label(box,difference,14,rate.eligible?accent:muted,true);
        String limits=String.join("\n",rate.coverage);
        label(box,limits,12,muted,false);
        for(int i=0;i<evidence.observations.size();i++){
            if(!rate.id.equals(evidence.observations.get(i).id))continue;
            String prose=host.explanation(rate.id);
            TextView interpretation=label(box,prose.isEmpty()?"":"关联发现的 AI 解读 · "+prose,14,ink,false);
            interpretation.setTag((this.comparison==null?"analytics.interaction.explanation.":"analytics.exposure.explanation.")+i);
            if(prose.isEmpty())interpretation.setVisibility(View.GONE);
            break;
        }
        host.question(box,title,period+"\n"+comparison+"\n"+difference+"\n"+limits);
    }

    private static String number(Group g,ActionRate rate){
        if(g.denominator==0)return "— 无可核对片段";
        return g.numerator+"/"+g.denominator+" 段"+(rate.actionCoverage==ActionCoverage.OBSERVED?" · "+percent(g.rate):"");
    }

    private void topicTitle(LinearLayout parent,String name,boolean actual){
        TextView title=label(parent,actual?colors.marker(name)+" "+name:name,13,actual?colors.color(name,dark):muted,true);
        if(parent.getOrientation()==LinearLayout.HORIZONTAL)
            title.setLayoutParams(new LinearLayout.LayoutParams(0,WRAP_CONTENT,1.5f));
    }

    void exposure(LinearLayout parent) {
        if(data.exposureTopics.isEmpty())return;
        for(int i=0;i<data.metrics.size();i++)if(data.metrics.get(i).manualVisits>0){exposureColumn=i;break;}
        label(parent,"话题接触与手动互动",17,ink,true);
        comparison=column(parent);
        showExposure();
    }

    private void showExposure() {
        comparison.removeAllViews();
        if(!paper)for(int offset:new int[]{0,3}){
            int start=offset;
            controls(row(comparison),"exposure."+offset,new String[]{LABELS[offset],LABELS[offset+1],LABELS[offset+2]},
                    exposureColumn-offset,index->{exposureColumn=start+index;exposureRow=-1;showExposure();});
        }
        Metric metric=data.metrics.get(exposureColumn);
        label(comparison,"标签出现  "+dates(evidence.startDate,evidence.endDate),12,muted,false);
        label(comparison,"手动"+metric.label+"  "+(known(metric)?metric.dates():metric.reason),12,muted,false);
        long peak=Math.max(1,data.exposureTopics.get(0).exposures);
        for(int i=0;i<data.exposureTopics.size();i++){
            Topic topic=data.exposureTopics.get(i);
            ActionRate rate=topic.cell(exposureColumn);
            LinearLayout block=column(comparison);
            Group g=rate.withTopic;
            String amount=number(g,rate);
            TextView title=label(block,colors.marker(topic.label)+" "+topic.label,15,colors.color(topic.label,dark),true);
            String hint="手动"+metric.label+"  "+amount;
            if(!paper){
                LinearLayout pair=large?column(block):row(block);
                LinearLayout exposure=column(pair),participation=column(pair);
                if(!large){
                    exposure.setLayoutParams(new LinearLayout.LayoutParams(0,WRAP_CONTENT,1));
                    participation.setLayoutParams(new LinearLayout.LayoutParams(0,WRAP_CONTENT,1));
                    exposure.setPadding(0,0,dp(6),0);
                    participation.setPadding(dp(6),0,0,0);
                }
                label(exposure,"标签出现 "+topic.exposures+" 次",13,ink,false);
                stripBar(exposure,(double)topic.exposures/peak,colors.color(topic.label,dark));
                label(participation,g.rate==null?"互动 —":amount,13,ink,false);
                if(g.rate!=null && rate.actionCoverage==ActionCoverage.OBSERVED)stripBar(participation,g.rate,accent);
                final int index=i;
                block.setTag(TAG+"exposure.row."+i);
                block.setMinimumHeight(dp(48));
                block.setContentDescription(title.getText()+"，标签出现 "+topic.exposures+" 次，"+hint+"，查看依据");
                block.setOnClickListener(v->{exposureRow=exposureRow==index?-1:index;showExposure();});
                if(exposureRow==i)cellDetail(column(comparison),rate);
            }
        }
        label(comparison,"话题条以首位出现次数为满格，互动条以该动作有效片段的 100% 为满格。",12,muted,false);
    }

    private void stripBar(LinearLayout parent,double share,int color){
        LinearLayout track=row(parent);
        track.setBackgroundColor(surface);
        track.setWeightSum(1);
        track.addView(new View(context),new LinearLayout.LayoutParams(0,dp(5),(float)Math.max(0,Math.min(1,share))));
        track.getChildAt(0).setBackgroundColor(color);
        ModuleTheme.preserveColors(track);
        ((LinearLayout.LayoutParams)track.getLayoutParams()).bottomMargin=dp(6);
    }

    private boolean partialCoverage() {
        return data.metrics.stream().anyMatch(m->m.coverage==ActionCoverage.PARTIAL)
                ||data.external.coverage==ActionCoverage.PARTIAL;
    }

    private void print(LinearLayout parent) {
        if(data.startDate.isEmpty()){
            label(parent,"所选日期没有可核对的互动明细。",12,muted,false);
            return;
        }
        label(parent,"作品互动  "+dates(data.startDate,data.endDate)+" · "+data.manualVisits+" 个手动互动片段",
                15,ink,true).setTag("report.keepWithNext");
        if(partialCoverage())label(parent,"* 覆盖不完整，仅列保留计数。",12,muted,false)
                .setTag("report.keepWithNext");
        for(Metric metric:data.metrics)printMetric(parent,metric);
        printMetric(parent,data.targets);
        printMetric(parent,data.external);
        for(Metric channel:data.externalChannels)printMetric(parent,channel);
        label(parent,"保留状态按作品或作者去重，撤销单列。评论和回复按条，站内按发送次数与服务端接受目标数分别列出，站外仅为渠道选择。",12,muted,false);
        if(data.topics.isEmpty())return;
        label(parent,"手动操作片段  ·  命中数 / 有效片段",14,ink,true).setTag("report.keepWithNext");
        LinearLayout table=column(parent);
        table.setTag("report.keepTogether");
        LinearLayout header=row(table);
        header.setTag("report.keepWithNext");
        header.setBackgroundColor(surface);
        label(header,"话题",12,ink,true).setLayoutParams(new LinearLayout.LayoutParams(0,WRAP_CONTENT,1.65f));
        for(String title:LABELS) label(header,title,12,ink,true).setGravity(Gravity.CENTER);
        for(int i=0;i<Math.min(8,data.topics.size());i++){
            Topic topic=data.topics.get(i);
            LinearLayout line=row(table);
            line.setTag("report.keepTogether");
            TextView name=label(line,topic.label,12,ink,true);
            name.setTag(TAG+"paper.row."+i);
            name.setLayoutParams(new LinearLayout.LayoutParams(0,WRAP_CONTENT,1.65f));
            for(int c=0;c<LABELS.length;c++){
                Group group=topic.cell(c).withTopic;
                String value=group.denominator==0?"—":group.numerator+"/"+group.denominator;
                TextView cell=label(line,value,12,ink,false);
                cell.setGravity(Gravity.CENTER);
                if(group.numerator>0)cell.setBackgroundColor(surface);
            }
            rule(table);
        }
        label(parent,"同一片段同类操作只计一次，多标签可在多行命中。— 表示缺少可核对片段。"
                +(data.topics.size()>8?"已列片段数最多的 8 个话题，其他话题可在互动页查看。":""),12,muted,false);
    }

    private void printMetric(LinearLayout parent,Metric m) {
        StringBuilder out=new StringBuilder(m.label).append("  ");
        if(!known(m))out.append("— ").append(m.reason);
        else {
            out.append("手动 ").append(m.counts.manual).append(" ").append(m.unit).append(" · 自动 ").append(m.counts.automatic)
                    .append(" · 未知 ").append(m.counts.unknown);
            if(m.state){
                out.append(" · 取消 ").append(m.undone.total()).append(" 次");
                if(m.undone.total()>0)out.append("（手动 ").append(m.undone.manual).append("、自动 ")
                        .append(m.undone.automatic).append("、未知 ").append(m.undone.unknown).append("）");
            }
            if(!m.id.startsWith("share_intent_")){
                out.append(" · 手动 ").append(m.manualVisits).append("/").append(m.samples).append(" 段");
                if(!m.state)out.append(" · ").append(m.manualWorks).append(" 部作品");
            }
            if(!m.startDate.equals(data.startDate)||!m.endDate.equals(data.endDate))out.append(" · ").append(m.dates());
            if(m.coverage==ActionCoverage.PARTIAL)out.append(" *");
        }
        label(parent,out,12,ink,false).setTag(TAG+"paper."+m.id);
    }

    private void controls(LinearLayout bar,String key,String[] names,int active,IntConsumer changed){
        bar.setBackground(background(surface,false));
        bar.setPadding(dp(2),dp(2),dp(2),dp(2));
        for(int i=0;i<names.length;i++){
            TextView button=label(bar,names[i],14,muted,false);
            button.setGravity(Gravity.CENTER);
            final int index=i;
            press(button,key+"."+i,()->{
                selected(bar,index,names.length);
                changed.accept(index);
            });
        }
        selected(bar,active,names.length);
    }

    private void selected(LinearLayout bar,int position,int count){
        for(int i=0;i<count;i++){
            TextView control=(TextView)bar.getChildAt(i);
            boolean selected=i==position;
            control.setSelected(selected);
            control.setTypeface(Typeface.DEFAULT,selected?Typeface.BOLD:Typeface.NORMAL);
            control.setTextColor(selected?ink:muted);
            control.setBackground(selected?background(dark?0xff3a506c:Color.WHITE,true):null);
        }
    }

    private void shade(LinearLayout box) {
        box.setBackground(background(surface,false));
        box.setPadding(dp(10),dp(6),dp(10),dp(6));
    }

    private GradientDrawable background(int color,boolean active) {
        GradientDrawable shape=new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(dp(12));
        if(active)shape.setStroke(dp(1),accent);
        return shape;
    }

    private static int blend(int a,int b,float ratio) {
        return Color.rgb((int)(Color.red(a)*(1-ratio)+Color.red(b)*ratio),
                (int)(Color.green(a)*(1-ratio)+Color.green(b)*ratio),
                (int)(Color.blue(a)*(1-ratio)+Color.blue(b)*ratio));
    }

    private void rule(LinearLayout parent){
        View separator=new View(context);
        separator.setBackgroundColor(line);
        ModuleTheme.preserveColors(separator);
        parent.addView(separator,new LinearLayout.LayoutParams(MATCH_PARENT,1));
    }

    private LinearLayout row(LinearLayout parent) {
        LinearLayout row=new LinearLayout(context);
        row.setGravity(Gravity.CENTER_VERTICAL);
        parent.addView(row,new LinearLayout.LayoutParams(MATCH_PARENT,WRAP_CONTENT));
        return row;
    }

    private LinearLayout column(LinearLayout parent) {
        LinearLayout child=row(parent);
        child.setOrientation(LinearLayout.VERTICAL);
        return child;
    }

    private TextView label(LinearLayout parent,CharSequence text,int size,int color,boolean strong) {
        TextView v=new TextView(context);
        v.setText(text);
        v.setTextSize(size);
        v.setTextColor(color);
        v.setIncludeFontPadding(false);
        v.setTypeface(Typeface.DEFAULT,strong?Typeface.BOLD:Typeface.NORMAL);
        v.setPadding(dp(2),dp(paper?2:4),dp(2),dp(paper?2:4));
        v.setLineSpacing(dp(1),1f);
        v.setFontFeatureSettings("tnum");
        ModuleTheme.preserveColors(v);
        parent.addView(v,parent.getOrientation()==LinearLayout.HORIZONTAL
                ?new LinearLayout.LayoutParams(0,WRAP_CONTENT,1):new LinearLayout.LayoutParams(MATCH_PARENT,WRAP_CONTENT));
        return v;
    }

    private void press(TextView control,String name,Runnable action) {
        control.setMinHeight(dp(48));
        control.setFocusable(true);
        control.setTag(TAG+name);
        control.setOnClickListener(v->action.run());
    }

    private int dp(float value){return Math.round(context.getResources().getDisplayMetrics().density*value);}
    private static String dates(String start,String end){return start.equals(end)?start:start+" 至 "+end;}
    private static boolean known(Metric metric){return metric.coverage!=ActionCoverage.UNKNOWN;}
    private static String manualNumber(Metric metric){return known(metric)?String.valueOf(metric.counts.manual):"—";}
    private static String percent(double value){return String.format(Locale.ROOT,"%.1f%%",value*100);}
}
