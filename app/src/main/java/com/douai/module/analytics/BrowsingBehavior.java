package com.douai.module.analytics;

import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.NavigableSet;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/** One row per retained visible interval, even for multi-tag works and repeated actions. */
public final class BrowsingBehavior {
    private static final long SESSION_GAP = 2 * LocalAnalytics.HEARTBEAT_MILLIS;
    public final String startDate, endDate;
    public final int visits, sessions, incompleteIntervals, manual, automatic, system, unknown;
    public final int actionVisits, saved, copied;
    public final boolean hasReactionSamples;
    public final long visibleMillis;
    public final List<String> details, reactionDetails, timingDetails, moduleDetails;

    private BrowsingBehavior(Summary s, ReactionSummary reactions) {
        startDate = s.all.first;
        endDate = s.all.last;
        visits = s.all.count;
        sessions = s.sessions;
        incompleteIntervals = s.incomplete;
        manual = s.manual;
        automatic = s.automatic;
        system = s.system;
        unknown = visits - manual - automatic - system;
        visibleMillis = s.visibleMillis;
        actionVisits = s.actions.count;
        saved = s.actions.saved;
        copied = s.actions.copied;
        hasReactionSamples = reactions.hasSamples();
        reactionDetails = visits == 0 ? List.of() : reactions.describe();
        timingDetails = visits == 0 ? List.of() : List.copyOf(timing(s));
        moduleDetails = visits == 0 ? List.of() : List.copyOf(modules(s));
        List<String> all = new ArrayList<>(timingDetails);
        all.addAll(reactionDetails);
        all.addAll(moduleDetails);
        details = List.copyOf(all);
    }

    static BrowsingBehavior empty() { return new BrowsingBehavior(new Summary(),new ReactionSummary()); }

    static BrowsingBehavior read(SQLiteDatabase db, LocalDate first, LocalDate last, ZoneId zone) {
        var gaps = new PortraitEvidenceQuery.Gaps(db,zone);
        return read(db,first,last,zone,gaps,ReactionSummary.read(db,first,last,zone,gaps));
    }

    static BrowsingBehavior read(SQLiteDatabase db, LocalDate first, LocalDate last, ZoneId zone,
            PortraitEvidenceQuery.Gaps gaps, ReactionSummary reactions) {
        // Older snapshots have no duration/image classification.
        boolean hasAdFlag=false;
        try (Cursor c = db.rawQuery("PRAGMA table_info(visits)", null)) {
            boolean classified = false;
            while (c.moveToNext()) {
                if ("duration_band".equals(c.getString(1))) classified = true;
                if ("is_ad".equals(c.getString(1))) hasAdFlag = true;
            }
            if (!classified) return empty();
        }
        Summary s = new Summary();
        String[] range = {first.toString(), last.toString()};
        long from = first.atStartOfDay(zone).toInstant().toEpochMilli();
        long until = last.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli();
        NavigableSet<Long> stops = new TreeSet<>();
        try (Cursor c = db.rawQuery("SELECT ts FROM collection_boundaries WHERE enabled=0 AND ts>=? AND ts<?",
                new String[]{Long.toString(from), Long.toString(until)})) {
            while (c.moveToNext()) stops.add(c.getLong(0));
        }
        if (!stops.isEmpty()) s.gaps.add("期间有停采");
        if (gaps.affectsActions(first, last) || gaps.matches(first, last, Set.of("dwell")))
            s.gaps.add("部分片段或操作写入缺失");
        long eventCutoff = -1;
        try (Cursor c = db.rawQuery("SELECT source, trimmed_before FROM source_coverage "
                + "WHERE source IN ('visits','events') AND trimmed_before>=?", new String[]{Long.toString(from)})) {
            while (c.moveToNext()) {
                if ("events".equals(c.getString(0))) {
                    eventCutoff = c.getLong(1);
                    s.gaps.add("操作明细已裁剪");
                } else s.gaps.add("早期片段已裁剪");
            }
        }
        // Count by the visit day. An action after midnight still belongs to the original visit.
        String sql = "SELECT v.day,v.started,v.visible_ms,v.ended,v.end_reason,v.source,v.type,v.duration_band,v.image_band,"
                + "EXISTS(SELECT 1 FROM actions a WHERE a.token=v.token AND a.source='manual' AND a.feature='save_media' AND a.stage='entry'),"
                + "EXISTS(SELECT 1 FROM actions a WHERE a.token=v.token AND a.source='manual' AND a.feature='copy_text' AND a.stage='success'),v.token"
                + (hasAdFlag?",v.is_ad":",0")
                + " FROM visits v WHERE v.day BETWEEN ? AND ? ORDER BY v.started,v.rowid";
        boolean previousSwitched = false;
        long previousStart = 0, previousVisibleEnd = 0;
        try (Cursor c = db.rawQuery(sql, range)) {
            while (c.moveToNext()) {
                String day = c.getString(0);
                long started = c.getLong(1), visible = c.getLong(2);
                long gap = started - previousVisibleEnd;
                Long stopped = stops.ceiling(previousStart);
                if (!previousSwitched || gap < 0 || gap > SESSION_GAP || (stopped != null && stopped <= started))
                    s.sessions++;
                previousSwitched = c.getInt(3) == 1 && "selection_changed".equals(c.getString(4));
                previousStart = started;
                previousVisibleEnd = started + visible;
                s.visibleMillis += visible;
                if (visible < LocalAnalytics.HEARTBEAT_MILLIS) s.incomplete++;
                String source = c.getString(5);
                switch (source) {
                    case "manual": s.manual++; break;
                    case "automatic": s.automatic++; break;
                    case "system": s.system++; break;
                }
                boolean saved = c.getInt(9) == 1, copied = c.getInt(10) == 1;
                s.all.add(day, saved, copied);
                if (started <= eventCutoff || c.getInt(12)==1) continue;
                s.actions.add(day, saved, copied);
                if (!"manual".equals(source) && !"automatic".equals(source)) continue;
                String type = c.getString(6);
                String band = band(type, c.getString(7), c.getString(8));
                if (band == null) continue;
                String key = LocalAnalytics.typeLabel(type) + " · " + band + ("manual".equals(source) ? " · 手动到达" : " · 自动到达");
                Group group=s.groups.computeIfAbsent(key, unused -> new Group());
                group.add(day, saved, copied);
                group.reactions(c.getString(11),reactions);
            }
        }
        return new BrowsingBehavior(s,reactions);
    }

    private List<String> timing(Summary s) {
        List<String> rows = new ArrayList<>();
        rows.add("可见样本 " + s.all.dates() + " · " + visits + " 个片段，累计采样 "
                + String.format(Locale.ROOT, "%.1f", visibleMillis / 1000d) + " 秒，估计连续浏览 " + sessions + " 段。");
        rows.add("只有上个片段因切页结束，且下一片段距上次可见采样不超过 1.5 秒，才合并为同一段。停采、失焦、后台及未结束片段会断开。时段按片段开始时间归类。");
        rows.add("不足一个 750 毫秒采样间隔的片段有 " + incompleteIntervals + "/" + visits + "（"
                + PortraitMetrics.percent((double) incompleteIntervals / visits) + "），不能据此判断瞬间划走。");
        rows.add("到达来源 · 手动 " + manual + "，自动 " + automatic + "，恢复或系统 " + system + "，未知 " + unknown + "。");
        if (!s.gaps.isEmpty()) rows.add(String.join("，", s.gaps) + "。只统计保留样本，连续浏览段可能不完整。");
        return rows;
    }

    private List<String> modules(Summary s) {
        List<String> rows=new ArrayList<>();
        if (s.actions.count == 0) {
            rows.add("没有与保留操作明细同窗的片段。");
            return rows;
        }
        rows.add("主动操作 " + s.actions.dates() + " · " + s.actions.description()
                + "。同片段同动作只计一次。保存入口不能证明已保存，未记录到动作也可能是采集未覆盖。");
        if (!s.groups.isEmpty()) {
            rows.add("能确认手动或自动到达的同类作品，按时长或图片数分组。展示片段最多的 " + Math.min(6, s.groups.size()) + " 组。");
            s.groups.entrySet().stream()
                    .sorted(Comparator.<Map.Entry<String, Group>>comparingInt(e -> e.getValue().count).reversed()
                            .thenComparing(Map.Entry::getKey))
                    .limit(6).forEach(e -> rows.add(e.getKey() + " · " + e.getValue().dates() + " · " + e.getValue().description()));
        }
        return rows;
    }

    private static final class Summary {
        int sessions, incomplete, manual, automatic, system;
        long visibleMillis;
        final Group all = new Group(), actions = new Group();
        final Map<String, Group> groups = new TreeMap<>();
        final List<String> gaps = new ArrayList<>();
    }

    private static final class Group {
        String first = "", last = "";
        int count, saved, copied;
        final Map<String, int[]> interactions = new java.util.LinkedHashMap<>();
        void add(String day, boolean save, boolean copy) {
            if (count++ == 0) first = day;
            last = day;
            if (save) saved++;
            if (copy) copied++;
        }
        void reactions(String token,ReactionSummary data) {
            for (ReactionSummary.Metric metric : data.metrics) {
                if (!metric.samples.contains(token)) continue;
                int[] totals = interactions.computeIfAbsent(metric.label, unused -> new int[2]);
                totals[1]++;
                if (metric.manual.contains(token)) totals[0]++;
            }
        }
        String dates() { return first.equals(last) ? first : first + " 至 " + last; }
        String description() {
            StringBuilder out = new StringBuilder("保存入口 ").append(saved).append('/').append(count)
                    .append("，复制文案成功 ").append(copied).append('/').append(count).append(" 个片段");
            interactions.forEach((label, pair) -> out.append("，手动").append(label).append(' ')
                    .append(pair[0]).append('/').append(pair[1]));
            return out.toString();
        }
    }

    private static String band(String type, String duration, String images) {
        if ("short_video".equals(type) || "long_video".equals(type)) {
            if (duration == null) return null;
            return switch (duration) {
                case "under_15s" -> "不足 15 秒";
                case "15_59s" -> "15–59 秒";
                case "1_5m" -> "1 至不足 5 分钟";
                case "5m_plus" -> "5 分钟及以上";
                default -> null;
            };
        }
        if ("image".equals(type) || "live_photo".equals(type)) {
            if (images == null) return null;
            return switch (images) {
                case "1" -> "1 张";
                case "2_5" -> "2–5 张";
                case "6_10" -> "6–10 张";
                case "11_plus" -> "11 张及以上";
                default -> null;
            };
        }
        return null;
    }
}
