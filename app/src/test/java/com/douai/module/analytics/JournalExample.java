package com.douai.module.analytics;

import java.io.File;
import java.time.*;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;

/** Synthetic visits feed the same store and queries as the module; no device records are read. */
public final class JournalExample {
    private JournalExample() {}

    public static AnalyticsAiAnalysis.Result interpretation(AnalyticsSnapshot snapshot) throws Exception {
        JSONObject document = new JSONObject(AnalyticsAiAnalysis.document(snapshot, 7, ""));
        JSONArray evidence = document.getJSONArray("selectedEvidence");
        JSONArray discoveries = new JSONArray();
        for (int index = 0; index < evidence.length(); index++) {
            JSONObject fact = evidence.getJSONObject(index);
            String explanation, alternative, question;
            switch (fact.getString("type")) {
                case "topic":
                    explanation = "出现总量接近的话题，可能分别来自日常浏览和集中刷到。";
                    alternative = "热点内容短时增加也会让某个话题集中出现。";
                    question = "哪些内容是你主动找来看的？";
                    break;
                case "types":
                    explanation = "作品形式比较集中，可以再看看不同题材的分布。";
                    alternative = "常用入口展示的内容形式也会影响分布。";
                    question = "改变入口后，看到的作品形式会变吗？";
                    break;
                case "authors":
                    explanation = "重复出现的来源可能让内容看起来很熟悉。";
                    alternative = "同一作者连续发布也可能带来更多接触。";
                    question = "你会主动回访这些作者吗？";
                    break;
                default:
                    explanation = "把总量放回逐日记录中，更容易看出集中出现的变化。";
                    alternative = "短时集中浏览也可能拉高合计次数。";
                    question = "这种情况在平时也常出现吗？";
            }
            discoveries.put(new JSONObject().put("evidenceId", fact.getString("id"))
                    .put("explanation", explanation).put("alternative", alternative).put("question", question));
        }
        JSONObject charts = new JSONObject()
                .put("overview", "浏览记录分布在多个日期，期末的集中浏览对总量影响较大。")
                .put("trend", "近期的高点还不足以说明趋势会持续。")
                .put("types", "内容形式集中，仍可从话题分布观察题材差异。")
                .put("authors", "作者的接触次数接近，无法从中判断你更喜欢谁。")
                .put("topics", "摄影分散在多个日期，赛事集中出现在期末。")
                .put("features", "复制文案有成功记录，后续用途尚不清楚。")
                .put("hours", "早间和晚间都出现了浏览记录，频次相同也可能覆盖不同天数。");
        JSONObject response = new JSONObject().put("version", 2).put("discoveries", discoveries)
                .put("summary", "有些话题经常碰到，有些集中在短时间内出现。下次可以看看，哪些内容是自己主动找来的。")
                .put("charts", charts);
        List<String> available = new ArrayList<>();
        JSONArray keys = document.getJSONArray("chartSources");
        for (int i = 0; i < keys.length(); i++) available.add(keys.getString(i));
        return AnalyticsAiAnalysis.parseResult(PortraitAiStories.normalize(response.toString(), evidence, available));
    }
    public static AnalyticsSnapshot twoWeeks(File directory) {
        return twoWeeks(directory, 7);
    }

    public static AnalyticsSnapshot recognizedTail(File directory) {
        Clock clock = Clock.fixed(Instant.parse("2026-12-03T11:00:00Z"), ZoneId.of("Asia/Shanghai"));
        try (LocalAnalytics store = new LocalAnalytics(directory, clock)) {
            store.setEnabled(true);
            for (int i = 0; i < 26; i++) {
                store.recordView("tail-" + i, "short_video", "author-" + i,
                        String.format(java.util.Locale.ROOT, "作者%02d", i),
                        java.util.List.of("共同话题", String.format(java.util.Locale.ROOT, "话题%02d", i)), false, 2000);
            }
            store.recordView("unknown-work", "unavailable", null, null, java.util.List.of(), false, 0);
            return store.snapshot(7);
        }
    }
    public static AnalyticsSnapshot withInteractions(File directory) {
        return twoWeeks(directory, 7, true);
    }

    public static AnalyticsSnapshot twoWeeks(File directory, int rangeDays) {
        return twoWeeks(directory, rangeDays, false);
    }

    private static AnalyticsSnapshot twoWeeks(File directory, int rangeDays, boolean interactions) {
        class Time extends Clock {
            final ZoneId zone = ZoneId.of("Asia/Shanghai");
            Instant value = LocalDate.of(2026,10,26).atStartOfDay(zone).toInstant();
            public ZoneId getZone(){return zone;}
            public Clock withZone(ZoneId z){return Clock.fixed(value,z);}
            public Instant instant(){return value;}
        }
        Time clock = new Time();
        try(LocalAnalytics store = new LocalAnalytics(directory,clock)) {
            store.setEnabled(true);
            if (interactions) for (String action : List.of("like","collect","comment","follow","share_im","share_out"))
                store.reactionAvailable(action);
            int expectedTotal=0,expectedWindow=0,acceptedTokens=0;
            int windowStart=rangeDays<=0?0:Math.max(0,14-Math.min(rangeDays,14));
            for(int i=0;i<14;i++) {
                LocalDate day=LocalDate.of(2026,10,26).plusDays(i);
                clock.value=day.atTime(i==13?21:8,0).atZone(clock.zone).toInstant();
                int count=i<7?3:i==13?12:2;
                expectedTotal+=count;
                if(i>=windowStart)expectedWindow+=count;
                for(int j=0;j<count;j++) {
                    String tag=i<7?(j==2?"摄影":"旅行"):(i==13?"赛事":"摄影");
                    String id="fixture-work-"+i+"-"+j;
                    String token=store.beginVisit(store.generation(),id,"short_video","author-"+(j%2),
                        j%2==0?"秋水":"远山",java.util.List.of(tag),false,35000,"manual");
                    if(token!=null)acceptedTokens++;
                    if(j==0)store.recordAction(store.generation(),token,id,"copy_text","复制文案","manual","success");
                    if (interactions && i >= 7) {
                        if (i == 7 && j == 0) {
                            store.beginReaction(id,"like",true,"manual").success(id);
                            store.beginFollow(id,"author-0",true,"manual",false).success(id);
                            store.beginReaction(id,"collect",true,"manual").success(id);
                        }
                        if (i == 8) store.beginPublication(id,j==1,"manual").success(id,"synthetic-"+j);
                        if (i == 9 && j == 0) for (int t=0;t<3;t++)
                            store.beginImShare(id,"manual","synthetic-session").success(id,"target-"+t);
                        if (i == 10) store.externalShareIntent(id,"weixin","manual");
                        if (i == 13 && j == 1) store.externalShareIntent(id,"copy","manual");
                        if (i == 13 && j < 2) store.beginReaction(id,"like",true,j==0?"manual":"automatic").success(id);
                    }
                    store.finishVisit(token,3000,"selection_changed");
                }
            }
            AnalyticsSnapshot snapshot;
            try { snapshot=store.snapshot(rangeDays); }
            catch(RuntimeException failure) {
                throw fixtureFailure("snapshot threw "+failure.getClass().getName()+": "+failure.getMessage(),
                        directory,store,clock,expectedTotal,expectedWindow,acceptedTokens,null,failure);
            }
            if(!store.isEnabled() || acceptedTokens!=expectedTotal || snapshot.totalViews!=expectedWindow
                    || snapshot.portrait.capturedVisits!=expectedWindow || snapshot.portrait.finishedVisits!=expectedWindow)
                throw fixtureFailure("snapshot counts did not match the seed",directory,store,clock,
                        expectedTotal,expectedWindow,acceptedTokens,snapshot,null);
            return snapshot;
        }
    }
    private static IllegalStateException fixtureFailure(String reason,File directory,LocalAnalytics store,
            Clock clock,int expectedTotal,int expectedWindow,int acceptedTokens,AnalyticsSnapshot snapshot,Throwable cause) {
        String result=snapshot==null?"<none>":"views="+snapshot.totalViews+", captured="
                +snapshot.portrait.capturedVisits+", finished="+snapshot.portrait.finishedVisits;
        String message="Synthetic journal fixture failed: "+reason+", expected_total="+expectedTotal
                +", expected_window="+expectedWindow+", visit_tokens="+acceptedTokens+", result="+result
                +", enabled="+store.isEnabled()+", transactions="+store.writeTransactionCount()
                +", database_exists="+new File(directory,"usage.db").isFile()
                +", interrupted="+Thread.currentThread().isInterrupted()+", clock_date="
                +clock.instant().atZone(clock.getZone()).toLocalDate()+", zone="+clock.getZone()
                +", causes="+causeChain(cause);
        return cause==null?new IllegalStateException(message):new IllegalStateException(message,cause);
    }
    private static String causeChain(Throwable failure) {
        StringBuilder result=new StringBuilder();
        for(Throwable cause=failure;cause!=null;cause=cause.getCause()) {
            if(result.length()>0)result.append(" <- ");
            result.append(cause.getClass().getName()).append(": ").append(cause.getMessage());
        }
        return result.length()==0?"<none>":result.toString();
    }
}
