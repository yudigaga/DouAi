package com.douai.module.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.douai.module.analytics.AnalyticsSnapshot.Rank;
import com.douai.module.analytics.PortraitSnapshot;
import com.douai.module.analytics.PortraitSnapshot.Movement;
import com.douai.module.analytics.PortraitSnapshot.Ranked;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;

/** Shared, labelled comparisons for one frozen phone/print edition. */
final class JournalComparisons {
    private static final int INK = 0xff21344a, MUTED = 0xff536471;
    private static final int[] SERIES = {0xffbd482d, 0xff28638a, 0xff7854a4, 0xff247563};
    private static final int[] NIGHT_SERIES = {0xffff9675,0xff86cced,0xffddb6ff,0xff7de1c9};
    private JournalComparisons() {}
    private static int tint(Context c, boolean paper, int color) {
        if (paper || !ModuleTheme.isDark(c)) return color;
        if (color == INK) return 0xffeef2f8;
        if (color == MUTED) return 0xffc1c9d3;
        for (int i=0;i<SERIES.length;i++) if (color==SERIES[i]) return NIGHT_SERIES[i];
        return color;
    }

    static void rhythm(Context c, LinearLayout parent, PortraitSnapshot data, boolean paper) {
        long[][] hours=data.weekdayHours;
        int[] days=new int[2];
        boolean[] intact={true,true};
        for(var day:data.days)if(day.views>0) {
            int g=java.time.LocalDate.parse(day.date).getDayOfWeek().getValue()<=5?0:1;
            days[g]++;
            intact[g]&=data.evidence.rhythm.completeDay(day.date);
        }
        parent = figure(c,parent,paper);
        long[][] groups = new long[2][24];
        long[] totals = new long[2];
        for (int d = 0; d < 7; d++) for (int h = 0; h < 24; h++) {
            int g = d < 5 ? 0 : 1;
            groups[g][h] += hours[d][h]; totals[g] += hours[d][h];
        }
        label(c,parent,"工作日与周末 · 24 小时",18,INK,paper,true);
        if (totals[0] == 0 && totals[1] == 0) {
            label(c,parent,"所选时段没有浏览记录。",14,MUTED,paper,false); return;
        }
        label(c,parent,"按当地时间计算每小时日均次数。仅计有浏览记录的日期。",13,MUTED,paper,false);
        String[] names = {"工作日","周末"};
        double max=0;
        StringBuilder accessible = new StringBuilder("各组每个浏览日的平均次数。");
        for (int g=0;g<2;g++) {
            if (totals[g]==0 || days[g]==0) { label(c,parent,names[g]+"：无浏览样本",14,MUTED,paper,false); continue; }
            int peak=0;
            for (int h=0;h<24;h++) {
                if (groups[g][h]>groups[g][peak]) peak=h;
                max=Math.max(max, (double)groups[g][h]/days[g]);
                accessible.append(names[g]).append(h).append("时 ");
                if(groups[g][h]==0 && !intact[g])accessible.append("覆盖不完整");
                else accessible.append(groups[g][h]).append(" 次/").append(days[g]).append(" 天");
                accessible.append("；");
            }
            label(c,parent,String.format(Locale.ROOT,"%s %d 天 · 日均 %.1f 次\n%02d 时峰值占本组 %d/%d 次（%.1f%%）",
                    (g==0?"● ":"○ ")+names[g],days[g],(double)totals[g]/days[g],peak,groups[g][peak],totals[g],100.0*groups[g][peak]/totals[g]),14,SERIES[g],paper,true);
        }
        final double top=Math.max(.1,Math.ceil(max*10-1e-9)/10);
        Plot plot=new Plot(c,paper) {
            @Override protected void onDraw(Canvas cv) {
                float l=dp(42),r=getWidth()-dp(14),t=dp(16),b=getHeight()-dp(26);
                if(r<=l || b<=t) return;
                for(int i=0;i<=2;i++) {
                    float y=b-(b-t)*i/2;
                    line(cv,l,y,r,y,grid(),1); word(cv,String.format(Locale.ROOT,"%.1f",top*i/2),l-dp(5),y+dp(4),Paint.Align.RIGHT);
                }
                for(int h:new int[]{0,6,12,18,23}) word(cv,h+"时",l+(r-l)*h/23,b+dp(18),Paint.Align.CENTER);
                for(int g=0;g<2;g++) {
                    if(totals[g]==0 || days[g]==0) continue;
                    float px=0,py=0;boolean connected=false;
                    for(int h=0;h<24;h++) {
                        if(!intact[g] && groups[g][h]==0){connected=false;continue;}
                        float x=l+(r-l)*h/23, y=b-(b-t)*(float)(groups[g][h]/(days[g]*top));
                        if(connected) line(cv,px,py,x,y,series(g),g==0?2.5f:1.5f);
                        if(h%3==0 || groups[g][h]>0) dot(cv,x,y,series(g),g>0);
                        px=x;py=y;connected=true;
                    }
                }
            }
        };
        mount(c,parent,plot,"analytics.journal.hour-profiles",accessible.toString(),146);
    }

    static void ranks(Context c, LinearLayout parent, PortraitSnapshot.Comparison window, boolean paper, JournalTopicColors colors) {
        if (window!=null && !window.topicChanges.isEmpty()) {
            label(c,parent,"前期 "+window.previousStart+" — "+window.previousEnd+"\n本期 "+window.currentStart+" — "+window.currentEnd,13,MUTED,paper,false);
            movements(c,parent,window,paper,colors,null);
            return;
        }
        parent = figure(c,parent,paper);
        label(c,parent,"话题名次 · 前期到本期",18,INK,paper,true);
        if(window==null || window.previousStart.isEmpty()) {label(c,parent,"缺少可比较的前期。",14,MUTED,paper,false);return;}
        label(c,parent,"前期 "+window.previousStart+" — "+window.previousEnd+"\n本期 "+window.currentStart+" — "+window.currentEnd,13,MUTED,paper,false);
        List<Rank> before=named(window.previousTopics),after=named(window.currentTopics);
        if (before.isEmpty() || after.isEmpty()) {
            List<String> gaps = new ArrayList<>();
            if (before.isEmpty()) gaps.add(window.previousViewsComplete ? "前期没有保留可识别的话题" : "前期覆盖不足，暂无可比的话题记录");
            if (after.isEmpty()) gaps.add("本期没有保留可识别的话题");
            label(c,parent,String.join("。",gaps)+"。当前无法比较名次。",14,MUTED,paper,false);
            return;
        }
        LinkedHashSet<String> keys=new LinkedHashSet<>();
        for(int i=0;i<Math.min(2,before.size());i++)keys.add(before.get(i).label);
        for(int i=0;i<Math.min(2,after.size());i++)keys.add(after.get(i).label);
        List<String> names=new ArrayList<>(keys);
        int[][] positions=new int[names.size()][2];
        int[] inks=new int[names.size()];
        String[] symbols={"●","■","◆","▲"};
        int ceiling=2;
        StringBuilder desc=new StringBuilder("左为前期，右为本期。");
        for(int i=0;i<names.size();i++) {
            String name=names.get(i);
            int a=position(before,name),b=position(after,name);
            positions[i][0]=a; positions[i][1]=b; ceiling=Math.max(ceiling,Math.max(a,b));
            String row=name+"   "+rankValue(before,name,a)+"  →  "+rankValue(after,name,b);
            inks[i]=colors.color(name,!paper && ModuleTheme.isDark(c));
            label(c,parent,symbols[i]+"  "+row,14,inks[i],paper,true);desc.append(row).append('；');
        }
        final int max=ceiling;
        Plot plot=new Plot(c,paper) {
            @Override protected void onDraw(Canvas cv) {
                float l=dp(50),r=getWidth()-dp(32),t=dp(20),b=getHeight()-dp(26);
                if(r<=l || b<=t) return;
                for(int idx=1;idx<=max;idx++) {
                    float y=t+(b-t)*(idx-1)/(max-1);
                    line(cv,l,y,r,y,grid(),1);word(cv,"#"+idx,l-dp(6),y+dp(4),Paint.Align.RIGHT);
                }
                for(int i=0;i<positions.length;i++) {
                    int a=positions[i][0],z=positions[i][1];
                    float y1=t+(b-t)*(a-1)/(max-1),y2=t+(b-t)*(z-1)/(max-1);
                    if(window.previousViewsComplete && window.currentViewsComplete && a>0 && z>0)
                        line(cv,l+dp(tieInset(positions,i,0)),y1,r-dp(tieInset(positions,i,1)),y2,inks[i],2);
                }
                for(int i=0;i<positions.length;i++) for(int side=0;side<2;side++) {
                    int rank=positions[i][side];
                    if(rank<=0)continue;
                    float inset=dp(tieInset(positions,i,side));
                    marker(cv,side==0?l+inset:r-inset,t+(b-t)*(rank-1)/(max-1),inks[i],i);
                }
                word(cv,"前期",l,b+dp(18),Paint.Align.CENTER);word(cv,"本期",r,b+dp(18),Paint.Align.CENTER);
            }
        };
        mount(c,parent,plot,"analytics.journal.rank-lines",desc.toString(),Math.max(122,42+23*max));
        label(c,parent,"按出现次数排名，同次数并列；未入摘要不等于零。"+(!window.previousViewsComplete || !window.currentViewsComplete?"浏览覆盖不足，只并列保留记录。":""),13,MUTED,paper,false);
    }

    static void movements(Context c,LinearLayout parent,PortraitSnapshot.Comparison window,boolean paper,
                          JournalTopicColors colors,PortraitReportViews.Host host) {
        boolean comparable=window.currentViewsComplete && window.previousViewsComplete;
        if(window.topicChanges.isEmpty() && window.authorChanges.isEmpty()) {
            label(c,parent,"—  两期没有可识别的话题或作者。",14,MUTED,paper,false);
            return;
        }
        if(!comparable) label(c,parent,"覆盖不完整。保留实际计数，暂不计算份额变化。",14,MUTED,paper,true);
        else label(c,parent,"从前期到本期，同次数并列。左侧表示份额减少，右侧表示增加，单位为百分点。",13,MUTED,paper,false);
        if(comparable && (paper || c.getResources().getConfiguration().fontScale<1.45f)) {
            rankLines(c,parent,window.topicChanges,paper,colors);
        }
        appendMovements(c,parent,window.topicChanges,true,paper,colors,host);
        appendMovements(c,parent,window.authorChanges,false,paper,colors,host);
    }

    private static String endpoint(Ranked side) {
        if(side.total==0)return side.covered?"— 无有效分母":"— 覆盖不足";
        if(side.rank==0)return side.covered?"未见记录 · 0/"+side.total:"— 覆盖不足";
        return (side.tied?"并列":"")+"#"+side.rank+"  "+side.count+"/"+side.total
                +String.format(Locale.ROOT,"（%.1f%%）",100*side.share())+" · "+side.days+" 天";
    }

    private static void appendMovements(Context c,LinearLayout parent,List<Movement> rows,boolean topics,
                                        boolean paper,JournalTopicColors colors,PortraitReportViews.Host host) {
        if(rows.isEmpty())return;
        label(c,parent,topics?"话题 · 按标签出现次数":"作者 · 按已识别作者浏览次数",16,INK,paper,true);
        double max=.1;
        for(var row:rows) if(row.differencePoints!=null) max=Math.max(max,Math.abs(row.differencePoints));
        final double scale=max;
        int limit=paper||host==null?rows.size():Math.min(rows.size(),3);
        for(int i=0;i<limit;i++) movement(c,parent,rows.get(i),topics,paper,colors,scale);
        if(limit<rows.size()){
            var button=host.button(c);
            String title="其他 "+(rows.size()-limit)+(topics?" 个话题":" 位作者");
            button.setText(android.text.TextUtils.concat(title,"  ›"));
            button.setTag("analytics.changes."+(topics?"topics":"authors")+".more");
            button.setMinHeight(Math.round(48*c.getResources().getDisplayMetrics().density));
            parent.addView(host.controlView(button),-1,-2);
            LinearLayout rest=new LinearLayout(c);rest.setOrientation(LinearLayout.VERTICAL);
            rest.setVisibility(View.GONE);parent.addView(rest,-1,-2);
            button.setOnClickListener(v->{
                if(rest.getChildCount()==0){
                    for(int j=limit;j<rows.size();j++)movement(c,rest,rows.get(j),topics,false,colors,scale);
                    ModuleTheme.bind(rest);
                }
                boolean show=rest.getVisibility()==View.GONE;
                rest.setVisibility(show?View.VISIBLE:View.GONE);
                button.setText(show?"收起"+title:title+"  ›");
            });
        }
    }

    private static void movement(Context c,LinearLayout parent,Movement row,boolean topic,boolean paper,
                                 JournalTopicColors colors,double scale) {
        LinearLayout group=figure(c,parent,paper);
        int color=topic?colors.color(row.label,!paper && ModuleTheme.isDark(c)):tint(c,paper,SERIES[1]);
        String title=(topic?colors.marker(row.label)+"  ":"")+row.label+(row.newInPeriod?" · 本期新出现":"");
        if(row.differencePoints!=null)
            title+=String.format(Locale.ROOT,"   %+.1f 个百分点",row.differencePoints);
        label(c,group,title,paper?13:15,color,paper,true);
        String body="前期 "+endpoint(row.previous)+"\n本期 "+endpoint(row.current);
        label(c,group,body,13,MUTED,paper,false);
        if(row.differencePoints==null)return;
        Plot bar=new Plot(c,paper){
            @Override protected void onDraw(Canvas cv){
                float half=getWidth()/2f,y=getHeight()/2f;
                line(cv,0,y,getWidth(),y,grid(),1);
                line(cv,half,y,half+half*(float)(row.differencePoints/scale),y,color,6);
                line(cv,half,0,half,getHeight(),tint(c,paper,MUTED),1);
            }
        };
        mount(c,group,bar,"analytics.changes.share",title+" · "+body,14);
    }

    private static void rankLines(Context c,LinearLayout parent,List<Movement> rows,boolean paper,JournalTopicColors colors){
        List<Movement> traces=new ArrayList<>();
        for(var row:rows)if(row.previous.rank>0 && row.current.rank>0 && row.differencePoints!=null){
            traces.add(row);
            if(traces.size()==4)break;
        }
        if(traces.size()<2)return;
        LinearLayout group=figure(c,parent,paper);
        label(c,group,"话题名次 · 前期到本期",17,INK,paper,true);
        var ranks=new java.util.TreeSet<Integer>();
        int[][] positions=new int[traces.size()][2];
        StringBuilder description=new StringBuilder("按全量排名标注，纵轴仅列所示名次。");
        for(int i=0;i<traces.size();i++){
            var row=traces.get(i);
            positions[i][0]=row.previous.rank; positions[i][1]=row.current.rank;
            ranks.add(row.previous.rank);ranks.add(row.current.rank);
            String name=colors.marker(row.label)+"  "+row.label+"   #"+row.previous.rank+" → #"+row.current.rank;
            description.append(name).append("。");
            label(c,group,name,13,colors.color(row.label,!paper && ModuleTheme.isDark(c)),paper,true);
        }
        List<Integer> ordinals=new ArrayList<>(ranks);
        Plot graph=new Plot(c,paper){
            @Override protected void onDraw(Canvas cv){
                float left=dp(61),right=getWidth()-dp(29),top=dp(20),bottom=getHeight()-dp(27);
                if(right<=left || bottom<=top)return;
                float step=(bottom-top)/Math.max(1,ordinals.size()-1);
                for(int j=0;j<ordinals.size();j++){
                    float y=top+j*step;
                    line(cv,left,y,right,y,grid(),1);
                    word(cv,"#"+ordinals.get(j),left-dp(6),y+dp(4),Paint.Align.RIGHT);
                }
                for(int j=0;j<positions.length;j++){
                    float x1=left+dp(tieInset(positions,j,0)),x2=right-dp(tieInset(positions,j,1));
                    float y1=top+ordinals.indexOf(positions[j][0])*step,y2=top+ordinals.indexOf(positions[j][1])*step;
                    String key=traces.get(j).label;
                    int color=colors.color(key,dark());
                    line(cv,x1,y1,x2,y2,color,2);
                    marker(cv,x1,y1,color,colors.shape(key));marker(cv,x2,y2,color,colors.shape(key));
                }
                word(cv,"前期",left,bottom+dp(19),Paint.Align.CENTER);word(cv,"本期",right,bottom+dp(19),Paint.Align.CENTER);
            }
        };
        mount(c,group,graph,"analytics.journal.rank-lines",description.toString(),Math.max(112,46+23*ordinals.size()));
        label(c,group,"纵轴只列所示名次，完整计数见下方。",13,MUTED,paper,false);
    }
    // Move only along the time axis: tied endpoints keep exactly the same rank ordinate.
    private static int tieInset(int[][] ranks,int row,int side) {
        int inset=0;
        boolean joined=ranks[row][1-side]>0;
        for(int i=0;i<ranks.length;i++)if(ranks[i][side]==ranks[row][side]){
            boolean otherJoined=ranks[i][1-side]>0;
            // Keep unpaired dots beyond the line ends so a nearby line cannot imply a migration.
            if((joined && !otherJoined) || (joined==otherJoined && i<row))inset+=12;
        }
        return inset;
    }
    private static LinearLayout figure(Context c,LinearLayout parent,boolean paper) {
        if(!paper)return parent;
        LinearLayout group=new LinearLayout(c);group.setOrientation(LinearLayout.VERTICAL);
        group.setTag("report.keepTogether");parent.addView(group,-1,-2);
        return group;
    }
    private static List<Rank> named(List<Rank> ranks) {
        List<Rank> result=new ArrayList<>();
        for(int i=0;i<ranks.size();i++) {
            Rank r=ranks.get(i);
            if(i==8 && r.label.matches("其他（[0-9]+ 类）")) continue;
            result.add(r);
        }
        return result;
    }
    static int position(List<Rank> ranks,String name) {
        for(Rank r:ranks) if(r.label.equals(name)) {
            int pos=1;for(Rank x:ranks)if(x.count>r.count)pos++;return pos;
        }
        return 0;
    }
    private static String rankValue(List<Rank> ranks,String name,int pos) {
        for(Rank r:ranks)if(r.label.equals(name))return "#"+pos+"（"+r.count+" 次）";
        return "未入摘要";
    }
    private static void label(Context c,LinearLayout parent,String content,int sp,int color,boolean paper,boolean medium) {
        TextView t=new TextView(c);t.setText(content);t.setTextSize(sp);t.setTextColor(tint(c,paper,color));
        if(medium)t.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        t.setTextIsSelectable(true);int y=(int)(c.getResources().getDisplayMetrics().density*4);t.setPadding(0,y,0,y);parent.addView(t,-1,-2);
    }
    private static void mount(Context c,LinearLayout parent,View plot,String tag,String desc,int height) {
        plot.setTag(tag);plot.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);plot.setContentDescription(desc);
        parent.addView(plot,-1,Math.round(c.getResources().getDisplayMetrics().density*height));
    }
    private abstract static class Plot extends View {
        final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);final boolean paper;
        final android.graphics.Path shape=new android.graphics.Path();
        Plot(Context c,boolean paper){super(c);this.paper=paper;}
        float dp(float v){return v*getResources().getDisplayMetrics().density;}
        boolean dark(){return !paper && ModuleTheme.isDark(getContext());}
        int series(int i){return tint(getContext(),paper,SERIES[i]);}
        int grid(){return dark()?0xff46535d:0xffd7dde0;}
        void word(Canvas c,String s,float x,float y,Paint.Align align){p.setStyle(Paint.Style.FILL);p.setColor(dark()?0xffe3e9eb:MUTED);p.setTextAlign(align);p.setTextSize(dp(11));c.drawText(s,x,y,p);}
        void line(Canvas c,float x,float y,float xx,float yy,int color,float weight){p.setColor(color);p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(dp(weight));c.drawLine(x,y,xx,yy,p);}
        void dot(Canvas c,float x,float y,int color,boolean ring){p.setColor(color);p.setStyle(ring?Paint.Style.STROKE:Paint.Style.FILL);p.setStrokeWidth(dp(2));c.drawCircle(x,y,dp(ring?4:3),p);}
        void marker(Canvas c,float x,float y,int color,int kind) {
            float size=dp(4);p.setColor(color);p.setStyle(Paint.Style.FILL);
            if(kind==0){c.drawCircle(x,y,size,p);return;}
            if(kind==1){c.drawRect(x-size,y-size,x+size,y+size,p);return;}
            shape.reset();shape.moveTo(x,y-size);
            if(kind==2){shape.lineTo(x+size,y);shape.lineTo(x,y+size);shape.lineTo(x-size,y);}
            else{shape.lineTo(x+size,y+size);shape.lineTo(x-size,y+size);}
            shape.close();c.drawPath(shape,p);
        }
    }
}
