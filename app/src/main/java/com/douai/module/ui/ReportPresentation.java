package com.douai.module.ui;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.douai.module.analytics.AnalyticsAiAnalysis;
import com.douai.module.analytics.AnalyticsSnapshot;
import com.douai.module.analytics.AnalyticsSnapshot.Rank;
import com.douai.module.analytics.InteractionSnapshot;
import com.douai.module.analytics.LocalAnalytics;
import com.douai.module.BuildConfig;
import com.douai.module.analytics.PortraitEvidence;
import com.douai.module.analytics.PortraitSnapshot;

import java.text.SimpleDateFormat;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Date;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Independent paper layout. It owns no Activity, controls, requests, or on-screen Views. */
final class ReportPresentation {
    static final int LOGICAL_WIDTH = 540;
    enum Kind {
        CARD("精简分享卡", "card"), SUMMARY("本地使用汇总", "summary"),
        WEEK("个人周报", "week"), MONTH("个人月报", "month"), FULL("完整本地分析报告", "report");
        final String title, fileName;
        Kind(String title, String fileName) { this.title = title; this.fileName = fileName; }
    }
    private static final int INK = 0xFF182C3A, MUTED = 0xFF61727E, TEAL = 0xFF087F80;
    private final Context context;
    private final LinearLayout paper;
    private int sectionNumber;

    private static ReportPresentation paper(Context application) {
        Context owner = application.getApplicationContext();
        Configuration configuration = new Configuration(owner.getResources().getConfiguration());
        configuration.densityDpi = 160; configuration.fontScale = 1f;
        configuration.uiMode = (configuration.uiMode & ~Configuration.UI_MODE_NIGHT_MASK) | Configuration.UI_MODE_NIGHT_NO;
        return new ReportPresentation(owner.createConfigurationContext(configuration));
    }

    static LocalDate end(AnalyticsSnapshot data, long generatedAt) {
        return data.portrait.endDate.isEmpty() ? Instant.ofEpochMilli(generatedAt).atZone(ZoneId.systemDefault()).toLocalDate()
                : LocalDate.parse(data.portrait.endDate);
    }

    static LocalDate start(AnalyticsSnapshot data, int days, long generatedAt) {
        return data.portrait.startDate.isEmpty() ? end(data, generatedAt).minusDays((days == 0 ? LocalAnalytics.RETENTION_DAYS : days) - 1L)
                : LocalDate.parse(data.portrait.startDate);
    }

    static String period(AnalyticsSnapshot data, int days, long generatedAt) {
        LocalDate start = start(data, days, generatedAt), end = end(data, generatedAt);
        return start.equals(end) ? start.toString() : start + " 至 " + end;
    }

    static ReportImageExport.Document capture(Context context, Kind kind, AnalyticsSnapshot data, int days,
            long generatedAt, AnalyticsAiAnalysis.Result ai, String model, long analyzedAt) {
        String range = period(data, days, generatedAt);
        View report = switch (kind) {
            case CARD -> new ReportShareCard(paper(context).context, data, days, generatedAt);
            case SUMMARY -> buildSummary(context, data, range, generatedAt);
            case WEEK, MONTH -> {
                if (days != (kind == Kind.WEEK ? 7 : 30)) throw new IllegalArgumentException("请切换到对应的统计范围");
                yield buildPeriod(context, data, kind, range, generatedAt, ai, analyzedAt);
            }
            case FULL -> build(context, data, range, generatedAt, ai, model, range, analyzedAt);
        };
        return ReportImageExport.capture(report, range, false, ReportImageExport.WIDTH, ReportImageExport.PAGE_HEIGHT, LOGICAL_WIDTH);
    }

    /** Build from numeric series and known type labels only, including for imported snapshots. */
    static LinearLayout buildSummary(Context application, AnalyticsSnapshot data, String range, long generatedAt) {
        ReportPresentation report = paper(application);
        report.paper.setTag(Kind.SUMMARY);
        report.paper.addView(report.text("本地使用汇总", 26, INK, true), wrap());
        if (!data.portrait.startDate.isEmpty() && !data.portrait.endDate.isEmpty())
            range = period(data, 0, generatedAt);
        report.small(report.paper, range + "  ·  生成于 " + date(generatedAt, "yyyy-MM-dd"));
        report.metrics(data);
        LinearLayout trend = report.section("浏览趋势", "本地统计 · 刷到次数");
        if (data.totalViews == 0 || data.trend.isEmpty()) report.body(trend, "暂无浏览记录。");
        else if (data.portrait.browseDays == 1 || data.trend.size() == 1)
            report.body(trend, "记录集中在 1 个浏览日，共 " + number(data.totalViews) + " 次。");
        else trend.addView(new Trend(report.context, data), new LinearLayout.LayoutParams(-1, 150));
        report.small(trend, "刷到次数包括再次遇见同一作品。记录空白可能来自采集缺失。");
        List<Rank> types = new ArrayList<>();
        List<String> knownTypes = List.of(LocalAnalytics.typeLabel("short_video"), LocalAnalytics.typeLabel("long_video"),
                LocalAnalytics.typeLabel("live_photo"), LocalAnalytics.typeLabel("image"), LocalAnalytics.typeLabel("live"));
        long other = 0;
        for (Rank rank : data.types) {
            if (knownTypes.contains(rank.label)) types.add(rank);
            else other += rank.count;
        }
        if (other > 0) types.add(new Rank(LocalAnalytics.typeLabel("unknown"), other));
        types.sort((left, right) -> Long.compare(right.count, left.count));
        report.ranking("作品类型", types, "暂无作品类型记录。");
        report.hours(data);
        return report.paper;
    }

    static String excerpt(AnalyticsAiAnalysis.Result ai) {
        if (ai == null || !ai.hasAiText()) return "";
        if (ai.hasSummary() && ai.hasSection("portrait")) return ai.portrait;
        if (ai.hasSection("overview")) return ai.overview;
        if (ai.hasSection("contrasts")) return ai.contrasts;
        for (String key : List.of("topics", "hours", "features", "authors", "types", "trend", "questions")) {
            if (ai.hasSection(key)) return switch (key) {
                case "topics" -> ai.topics;
                case "hours" -> ai.hours;
                case "features" -> ai.features;
                case "authors" -> ai.authors;
                case "types" -> ai.types;
                case "trend" -> ai.trend;
                default -> ai.questions;
            };
        }
        return "";
    }

    static LinearLayout buildPeriod(Context context, AnalyticsSnapshot data, Kind kind, String range,
                                    long generatedAt, AnalyticsAiAnalysis.Result ai, long analyzedAt) {
        ReportPresentation report = paper(context);
        report.paper.setTag(kind);
        LinearLayout mast = report.column();
        mast.setPadding(18, 16, 18, 18);
        mast.setBackground(background(ReportShareCard.NAVY, 0, 14));
        mast.addView(report.text(kind.title, 25, Color.WHITE, true), wrap());
        mast.addView(report.text((kind == Kind.WEEK ? "近 7 天" : "近 30 天") + "  ·  " + range,
                14, 0xFFBDD8FC, false), wrap());
        report.paper.addView(mast, wrap());
        report.metrics(data);
        LinearLayout discoveries = report.section("本期发现", "含今天的记录");
        if (data.portrait.evidence.observations.isEmpty()) {
            report.body(discoveries, data.totalViews == 0 ? "本期没有可核对的浏览数据。" :
                    "有浏览记录的日期共 " + data.portrait.browseDays + " 天，样本尚不足以判断持续变化。");
        } else for (PortraitEvidence.Observation item : data.portrait.evidence.observations) {
            report.aiText(discoveries, item.title, item.body);
        }
        if (!data.topics.isEmpty() && data.portrait.evidence.observations.stream().noneMatch(o -> "topic".equals(o.type))) {
            var colors = new JournalTopicColors(data.portrait.evidence, data.portrait.topicTiles, data.portrait.comparison);
            Rank topic = data.topics.get(0);
            TextView line = report.text("常见话题　" + colors.marker(topic.label) + " " + topic.label + " · "
                    + number(topic.count) + " 次标签出现", 13, colors.color(topic.label, false), true);
            line.setPadding(0, 10, 0, 2);
            discoveries.addView(line, wrap());
        }
        if (!data.authors.isEmpty() && data.portrait.evidence.observations.stream().noneMatch(o -> "authors".equals(o.type)))
            report.body(discoveries, "常见作者　" + data.authors.get(0).label + " · "
                + number(data.authors.get(0).count) + " 次接触");
        String excerpt = excerpt(ai);
        if (!excerpt.isEmpty()) report.aiText(discoveries, "本期 AI 解读节选  ·  " + date(analyzedAt, "yyyy-MM-dd HH:mm"), excerpt);
        if (data.portrait.browseDays > 1 && !data.trend.isEmpty()) {
            LinearLayout trend = report.column();
            trend.setTag("report.keepTogether");
            report.small(trend, "每日刷到次数  ·  " + range);
            trend.addView(new Trend(report.context, data), new LinearLayout.LayoutParams(-1, 122));
            discoveries.addView(trend, wrap());
        }
        report.participation(data.portrait.evidence);
        report.changes(data.portrait.comparison);
        report.small(report.paper, "生成于 " + date(generatedAt, "yyyy-MM-dd HH:mm")
                + "  ·  仅统计本机保留的记录。刷到次数含重复接触，无法推算实际观看时长。");
        return report.paper;
    }

    private void participation(PortraitEvidence evidence) {
        InteractionSnapshot interactions = evidence.interactions;
        LinearLayout area = section("手动参与", "保留片段内的操作");
        var modules = evidence.behavior;
        if (modules.actionVisits > 0 && (modules.saved > 0 || modules.copied > 0)) {
            body(area, "进入保存 " + modules.saved + "/" + modules.actionVisits + " 段　·　复制文案成功 "
                    + modules.copied + "/" + modules.actionVisits + " 段");
            small(area, modules.startDate + " 至 " + modules.endDate + "　·　进入保存不代表已保存。");
        }
        if (interactions.startDate.isEmpty()) {
            body(area, "本期暂无可核对的点赞、收藏、关注、发布与分享明细。");
            return;
        }
        List<InteractionSnapshot.Metric> metrics = new ArrayList<>(interactions.metrics);
        metrics.add(interactions.targets);
        metrics.add(interactions.external);
        for (InteractionSnapshot.Metric metric : metrics) {
            String details = metric.coverage == PortraitEvidence.ActionCoverage.UNKNOWN ? metric.reason : metric.dates();
            if (metric.coverage == PortraitEvidence.ActionCoverage.PARTIAL) details += " · 覆盖不完整";
            String count = metric.coverage == PortraitEvidence.ActionCoverage.UNKNOWN ? "—"
                    : number(metric.counts.manual) + " " + metric.unit;
            LinearLayout row = row(area);
            row.addView(text(metric.label, 13, INK, true), new LinearLayout.LayoutParams(111, -2));
            row.addView(text(count, 14, TEAL, true), new LinearLayout.LayoutParams(93, -2));
            row.addView(text(details, 11, MUTED, false), new LinearLayout.LayoutParams(0, -2, 1));
        }
        small(area, "点赞、收藏和关注按仍保留的状态计数。评论与回复按成功发布计数。站内多人同发计一次，成功目标数单列；站外渠道仅记录选择意图。");
    }

    private void changes(PortraitSnapshot.Comparison change) {
        LinearLayout area = section("前后变化", "截至昨天的完整自然日");
        if (change == null || change.currentStart.isEmpty() || change.previousStart.isEmpty()) {
            body(area, "暂时没有可对照的两个区间。");
            return;
        }
        body(area, "前期　" + change.previousStart + " 至 " + change.previousEnd
                + "\n本期　" + change.currentStart + " 至 " + change.currentEnd);
        comparison(area, "浏览次数", change.previousViews, change.currentViews,
                change.previousViewsComplete, change.currentViewsComplete);
        comparison(area, "功能触发", change.previousFeatures, change.currentFeatures,
                change.previousFeaturesComplete, change.currentFeaturesComplete);
        if (!change.currentComplete || !change.previousComplete)
            small(area, "覆盖不完整的指标仅列保留计数，不推断升降。");
    }

    private void comparison(LinearLayout area, String label, long previous, long current,
                            boolean previousComplete, boolean currentComplete) {
        long delta = current - previous;
        boolean comparable = previousComplete && currentComplete;
        String before = previous == 0 && !previousComplete ? "—" : number(previous);
        String now = current == 0 && !currentComplete ? "—" : number(current);
        LinearLayout row = row(area);
        row.addView(text(label, 14, INK, true), new LinearLayout.LayoutParams(110, -2));
        row.addView(text(before + "   →   " + now, 14, INK, false), new LinearLayout.LayoutParams(0, -2, 1));
        row.addView(text(!comparable ? "覆盖不完整" : delta == 0 ? "持平" :
                (delta > 0 ? "增加 " : "减少 ") + number(Math.abs(delta)) + " 次", 13, TEAL, true));
    }

    private LinearLayout row(LinearLayout parent) {
        LinearLayout row = new LinearLayout(context);
        row.setTag("report.keepTogether");
        row.setPadding(0, 9, 0, 6);
        row.setGravity(Gravity.CENTER_VERTICAL);
        parent.addView(row, wrap());
        return row;
    }

    static LinearLayout build(Context application, AnalyticsSnapshot data, String range, long generatedAt,
            AnalyticsAiAnalysis.Result ai, String model, String analyzedRange, long analyzedAt) {
        ReportPresentation report = paper(application);
        boolean journal = data.portrait.evidence.hasStories();
        if (!journal) report.cover(range, generatedAt);
        if (journal) report.small(report.paper, range + "  ·  生成于 " + date(generatedAt, "yyyy-MM-dd HH:mm"));
        report.metrics(data);
        LinearLayout scope = report.section("记录概览", "已记录事件");
        report.period(scope, data.portrait);
        report.body(scope, "刷到次数包括再次遇见同一作品；独立作品按标识去重。模块功能次数按已接入的触发统计。");
        if (data.advertisementViews > 0) report.body(scope, "其中广告接触 " + number(data.advertisementViews) + " 次。");
        if (!journal && data.totalViews == 0 && data.totalFeatureUses == 0) report.body(scope, "当前范围暂无保留记录。空白不代表没有使用。");
        report.portrait(data);
        if (!journal && data.portrait.days.isEmpty()) {
            LinearLayout trend = report.section("浏览趋势", "本地统计 · 按日期汇总");
            if (data.trend.isEmpty()) report.body(trend, "暂无趋势记录。");
            else {
                trend.addView(new Trend(report.context, data), new LinearLayout.LayoutParams(-1, 150));
                for (AnalyticsSnapshot.Bucket point : data.trend) report.small(trend, point.label + "  ·  " + number(point.count) + " 次");
            }
            LinearLayout types = report.ranking("作品类型", data.types, "暂无作品类型记录。");
            report.small(types, "Live 指实况照片，混合图集中含实况照片时计为一次实况图集。长视频时长 ≥ 5 分钟。无法识别作品类型的记录单独统计。直播卡片只记录刷到次数。");
            report.hours(data);
        }
        if (!coveredBy(data.authors, data.portrait.authorPareto, data.portrait.authorTail))
            report.ranking("作者排行", data.authors, "暂无可识别作者。");
        if (!coveredBy(data.topics, data.portrait.topicTiles, data.portrait.topicTail))
            report.ranking("话题排行", data.topics, "暂无可识别话题。");
        report.ranking("模块功能排行", data.features, "暂无模块功能记录。");
        LinearLayout recent = report.section("最近记录", "本地统计 · 逐条记录摘要");
        if (data.recent.isEmpty()) report.body(recent, "暂无最近记录。");
        for (AnalyticsSnapshot.Recent item : data.recent) {
            LinearLayout row = report.row(recent);
            row.addView(report.text(date(item.timestamp, "MM-dd HH:mm") + "　"
                    + ("feature".equals(item.kind) ? "功能" : "浏览"), 12, MUTED, false), new LinearLayout.LayoutParams(134, -2));
            row.addView(report.text(item.label, 13, INK, false), new LinearLayout.LayoutParams(0, -2, 1));
        }
        LinearLayout history = report.section("使用历程", "本地统计 · 保留记录范围");
        history.setTag("report.keepTogether");
        report.body(history, "活跃 " + number(data.activeDays) + " 天  /  当前连续 " + number(data.currentStreak) + " 天");
        report.small(history, data.firstSeen > 0 ? "首次保留记录：" + date(data.firstSeen, "yyyy-MM-dd HH:mm") : "暂无首次记录时间。");
        report.small(history, "活跃天数与连续天数基于所选范围内保留的记录；空白日期可能是采集关闭或未覆盖。连续活跃允许今天尚未产生记录。首次记录从上次清空后计算，可早于 365 天。");
        report.analysis(ai, model, analyzedRange, analyzedAt);
        LinearLayout boundary = report.section("来源与阅读边界", "关于这份报告");
        report.body(boundary, "仅统计本机开启采集后可核对的记录。浏览次数不能说明观看时长，功能触发也不能证明完成。接触内容、自动行为和主动选择分开统计。");
        if (ai != null && ai.hasAiText()) report.small(boundary, "AI 解读来自上述统计快照，可能引用使用者的自述，仅供参考。");
        return report.paper;
    }

    private void hours(AnalyticsSnapshot data) {
        LinearLayout hours = section("一天中的接触时段", "本地统计 · 当地时间");
        long maximum = maximum(data.hours);
        for (int hour = 0; hour < data.hours.length; hour++) {
            if (data.hours[hour] > 0) bar(hours, String.format(Locale.ROOT, "%02d:00—%02d:00", hour, (hour + 1) % 24),
                    data.hours[hour], maximum);
        }
        if (data.totalViews == 0) body(hours, "暂无时段记录。");
        small(hours, "按事件发生时的本地时间计数，不代表睡眠、实际观看时长或生活作息。");
    }

    private void portrait(AnalyticsSnapshot data) {
        PortraitReportViews.appendPaper(context, data.portrait, new PortraitReportViews.Host() {
            @Override public LinearLayout section(String title) {
                if ("这段时间的发现".equals(title)) {
                    LinearLayout cover = column();
                    paper.addView(cover, wrap());
                    return cover;
                }
                return ReportPresentation.this.section(title, "本地数据");
            }
            @Override public void analysis(LinearLayout section, String key) { /* Render once in the AI chapter. */ }
        });
    }

    private ReportPresentation(Context context) {
        this.context = context; paper = column(); paper.setTag(Kind.FULL);
        paper.setBackgroundColor(0xFFFFFFFF); paper.setPadding(30, 24, 30, 24);
        paper.setLayoutParams(new LinearLayout.LayoutParams(LOGICAL_WIDTH, -2));
    }

    private void period(LinearLayout scope, PortraitSnapshot portrait) {
        if (!portrait.startDate.isEmpty() && !portrait.endDate.isEmpty()) {
            small(scope, "统计区间  " + portrait.startDate + " — " + portrait.endDate);
            String first = null, last = null;
            for (PortraitSnapshot.Day day : portrait.days) {
                if (day.views == 0 && day.features == 0) continue;
                if (first == null || day.date.compareTo(first) < 0) first = day.date;
                if (last == null || day.date.compareTo(last) > 0) last = day.date;
            }
            if (first != null) small(scope, "区间内有浏览或功能记录的首末日期  " + first + " — " + last);
        }
        small(scope, "生成报告的模块版本  DouAi " + BuildConfig.VERSION_NAME + "（" + BuildConfig.VERSION_CODE + "）");
    }

    private void cover(String range, long generatedAt) {
        TextView title = text("我的本地使用报告", 29, INK, true);
        title.setPadding(0, 6, 0, 4); paper.addView(title, wrap());
        small(paper, range + "　·　报告生成  " + date(generatedAt, "yyyy-MM-dd HH:mm"));
    }

    private void metrics(AnalyticsSnapshot data) {
        LinearLayout grid = new LinearLayout(context);
        grid.setTag("report.keepTogether");
        grid.setBackground(background(0xFFEEF4F9, 0, 12));
        LinearLayout.LayoutParams margin = wrap(); margin.topMargin = 14; paper.addView(grid, margin);
        String[] labels = {"浏览接触", "独立作品", "功能触发", "活跃天数"};
        long[] values = {data.totalViews, data.uniqueWorks, data.totalFeatureUses, data.activeDays};
        for (int index = 0; index < labels.length; index++) {
            LinearLayout card = column(); card.setPadding(12, 10, 8, 10);
            card.addView(text(labels[index], 12, MUTED, false), wrap());
            TextView value = text(number(values[index]), 24, INK, true);
            float measured = value.getPaint().measureText(value.getText().toString());
            if (measured > 98) value.setTextSize(24 * 98f / measured);
            value.setPadding(0, 3, 0, 0);
            card.addView(value, wrap());
            grid.addView(card, new LinearLayout.LayoutParams(0, -2, 1));
        }
    }

    private LinearLayout section(String title, String source) {
        LinearLayout block = column(); LinearLayout.LayoutParams params = wrap(); params.topMargin = 16;
        paper.addView(block, params);
        LinearLayout heading = new LinearLayout(context);
        heading.setTag("report.keepWithNext");
        heading.setGravity(Gravity.CENTER_VERTICAL);
        TextView index = text(String.format(Locale.ROOT, "%02d", ++sectionNumber), 13, TEAL, true);
        heading.addView(index, new LinearLayout.LayoutParams(28, -2));
        TextView name = text(title, 18, INK, true); name.setPadding(0, 4, 6, 4);
        heading.addView(name, new LinearLayout.LayoutParams(0, -2, 1));
        heading.addView(text(source, 11, MUTED, false), new LinearLayout.LayoutParams(-2, -2));
        block.addView(heading, wrap());
        return block;
    }

    private LinearLayout ranking(String title, List<Rank> entries, String empty) {
        LinearLayout block = section(title, "本地统计 · 前 10 项");
        if (entries.isEmpty()) { body(block, empty); return block; }
        long max = 1; for (Rank rank : entries) max = Math.max(max, rank.count);
        for (int index = 0; index < Math.min(10, entries.size()); index++) {
            Rank rank = entries.get(index); bar(block, (index + 1) + "  " + rank.label, rank.count, max);
        }
        return block;
    }

    private void bar(LinearLayout block, String label, long count, long max) {
        LinearLayout figure = column();
        figure.setTag("report.keepTogether");
        block.addView(figure, wrap());
        LinearLayout row = new LinearLayout(context); row.setGravity(Gravity.TOP); row.setPadding(0, 12, 0, 5);
        row.addView(text(label, 13, INK, false), new LinearLayout.LayoutParams(0, -2, 1));
        TextView value = text(number(count), 13, MUTED, true); value.setPadding(10, 0, 0, 0); row.addView(value, new LinearLayout.LayoutParams(-2, -2));
        figure.addView(row, wrap());
        View chart = new View(context) {
            final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
            @Override protected void onDraw(Canvas canvas) {
                paint.setColor(0xFFEEF3F5); canvas.drawRoundRect(0, 0, getWidth(), 4, 2, 2, paint);
                paint.setColor(TEAL); canvas.drawRoundRect(0, 0, getWidth() * count / Math.max(1f, max), 4, 2, 2, paint);
            }
        };
        figure.addView(chart, new LinearLayout.LayoutParams(-1, 5));
    }

    private void analysis(AnalyticsAiAnalysis.Result ai, String model, String range, long at) {
        if (ai != null && !ai.hasAiText()) {
            small(paper, "本次报告仅含本地依据，模型未提供可核对的补充解读。");
            return;
        }
        if (ai == null) { small(paper, "本期尚无 AI 分析结果。"); return; }
        LinearLayout section = section(ai.statusLabel(), "本次分析");
        small(section, range + "  ·  " + model + "\n分析生成  " + date(at, "yyyy-MM-dd HH:mm") + "\n以下仅属于当时请求的统计快照，仅供参考。");
        if (ai.hasSummary() && ai.hasSection("portrait")) aiText(section, ai.portraitTitle, ai.portrait);
        if (ai.hasSection("contrasts")) aiText(section, "前后对照", ai.contrasts);
        if (ai.hasSection("questions")) aiText(section, "待确认的问题", ai.questions);
        String[] keys = {"overview", "trend", "types", "authors", "topics", "features", "hours"};
        String[] titles = {"整体观察", "浏览趋势", "内容构成", "作者接触", "话题接触", "功能使用", "时段节奏"};
        String[] values = {ai.overview, ai.trend, ai.types, ai.authors, ai.topics, ai.features, ai.hours};
        List<String> chartOnly = new ArrayList<>();
        for (int index = 0; index < titles.length; index++) {
            if (!ai.hasSection(keys[index])) chartOnly.add(titles[index]);
            else aiText(section, titles[index], values[index]);
        }
        if (!chartOnly.isEmpty()) small(section, String.join("、", chartOnly) + "的本地依据与覆盖限制见对应图表。");
    }
    private void aiText(LinearLayout section, String title, String value) {
        TextView heading = text(title, 15, TEAL, true); heading.setTag("report.keepWithNext");
        heading.setPadding(0, 16, 0, 3); section.addView(heading, wrap());
        body(section, value);
    }
    private void body(LinearLayout parent, String value) { TextView t = text(value, 13, INK, false); t.setPadding(0, 10, 0, 2); parent.addView(t, wrap()); }
    private void small(LinearLayout parent, String value) { TextView t = text(value, 11, MUTED, false); t.setPadding(0, 9, 0, 2); parent.addView(t, wrap()); }
    private TextView text(String value, int size, int color, boolean bold) {
        TextView text = new TextView(context); text.setText(value); text.setTextSize(size); text.setTextColor(color);
        text.setIncludeFontPadding(false); text.setLineSpacing(3, 1.08f);
        text.setTypeface(Typeface.create(bold ? "sans-serif-medium" : "sans-serif", Typeface.NORMAL));
        return text;
    }
    private LinearLayout column() { LinearLayout column = new LinearLayout(context); column.setOrientation(LinearLayout.VERTICAL); return column; }
    private static LinearLayout.LayoutParams wrap() { return new LinearLayout.LayoutParams(-1, -2); }
    private static GradientDrawable background(int color, int stroke, int radius) {
        GradientDrawable background = new GradientDrawable(); background.setColor(color); background.setCornerRadius(radius);
        if (stroke != 0) background.setStroke(1, stroke); return background;
    }
    private static String number(long value) { return String.format(Locale.US, "%,d", value); }
    private static long maximum(long[] values) { long maximum = 1; for (long value : values) maximum = Math.max(maximum, value); return maximum; }
    private static boolean coveredBy(List<Rank> ranks, List<Rank> shown, List<Rank> recognizedTail) {
        if (ranks.isEmpty()) return false;
        for (int i = 0; i < Math.min(10, ranks.size()); i++) {
            Rank rank = ranks.get(i);
            if (!containsRank(shown, rank) && !containsRank(recognizedTail, rank)) return false;
        }
        return true;
    }

    private static boolean containsRank(List<Rank> ranks, Rank target) {
        for (Rank rank : ranks) if (target.label.equals(rank.label) && target.count == rank.count) return true;
        return false;
    }
    private static String date(long value, String format) { return new SimpleDateFormat(format, Locale.getDefault()).format(new Date(value)); }

    private static final class Trend extends View {
        private final List<AnalyticsSnapshot.Bucket> points;
        private final boolean[] observed;
        private final String from, through;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path line = new Path();
        Trend(Context context, AnalyticsSnapshot data) {
            super(context);
            this.points = data.trend;
            observed = new boolean[points.size()];
            var days = data.portrait.days;
            for (int i = 0; i < observed.length; i++)
                observed[i] = points.get(i).count > 0 || (days.size() == points.size()
                        && data.portrait.evidence.rhythm.completeDay(days.get(i).date));
            from = data.portrait.startDate.isEmpty() ? "期初" : LocalDate.parse(data.portrait.startDate).toString();
            through = data.portrait.endDate.isEmpty() ? "期末" : LocalDate.parse(data.portrait.endDate).toString();
        }
        @Override protected void onDraw(Canvas canvas) {
            float left = 58, top = 16, bottom = getHeight() - 22, width = getWidth() - left - 10;
            long max = 1; for (AnalyticsSnapshot.Bucket point : points) max = Math.max(max, point.count);
            paint.setStrokeWidth(1); paint.setColor(0xFFE2EBEF);
            for (int line = 0; line < 4; line++) { float y = top + (bottom - top) * line / 3; canvas.drawLine(left, y, left + width, y, paint); }
            paint.setTextSize(12);
            paint.setColor(MUTED);
            paint.setTextAlign(Paint.Align.RIGHT);
            canvas.drawText(number(max), left - 8, top + 4, paint);
            canvas.drawText("0", left - 8, bottom + 4, paint);
            canvas.drawText(through, left + width, bottom + 17, paint);
            paint.setTextAlign(Paint.Align.LEFT);
            canvas.drawText(from, left, bottom + 17, paint);
            line.reset();
            if (points.size() == 1) {
                paint.setColor(TEAL);
                canvas.drawCircle(left + width / 2, bottom - (bottom - top) * points.get(0).count / max, 4, paint);
                return;
            }
            for (int i = 0; i < points.size(); i++) {
                float x = left + width * i / Math.max(1, points.size() - 1), y = bottom - (bottom - top) * points.get(i).count / max;
                if (!observed[i]) continue;
                if (i == 0 || !observed[i - 1]) line.moveTo(x, y); else line.lineTo(x, y);
                paint.setColor(points.get(i).count == max ? 0xFFD05C35 : TEAL);
                canvas.drawCircle(x, y, points.get(i).count == max ? 4 : 2.5f, paint);
            }
            paint.setColor(TEAL); paint.setStrokeWidth(2.5f); paint.setStyle(Paint.Style.STROKE); canvas.drawPath(line, paint); paint.setStyle(Paint.Style.FILL);
        }
    }
}
