package com.douai.module.analytics;

import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Resolve author and work states before partitioning the original visits by topic or arrival source. */
final class ReactionSummary {
    static final String RULE = "点赞、收藏按作品，关注按作者，以最后确认的操作为准，取消抵消此前状态。评论、回复按发布结果去重，站内分享按一次发送计数。同一片段内同类手动操作在话题对照中只计一次。";
    final Metric likes = new Metric("like", "点赞");
    final Metric collections = new Metric("collect", "收藏");
    final Metric follows = new Metric("follow", "关注");
    final Metric comments = new Metric("comment", "评论");
    final Metric replies = new Metric("reply", "回复");
    final Metric shares = new Metric("share_im", "站内分享");
    final List<Metric> metrics = List.of(likes, collections, follows, comments, replies, shares);
    private final Map<String, Metric> external = new java.util.TreeMap<>();
    private final Metric targets = new Metric("share_target","成功目标");
    private final Metric intents = new Metric("share_out","站外意图");

    static ReactionSummary read(SQLiteDatabase db, LocalDate start, LocalDate end, ZoneId zone,
            PortraitEvidenceQuery.Gaps gaps) {
        ReactionSummary result = new ReactionSummary();
        if (start.isAfter(end) || !PortraitEvidenceQuery.hasTable(db, "source_coverage")) return result;
        long cutoff = -1;
        try (Cursor c = db.rawQuery("SELECT source,status,since,trimmed_before FROM source_coverage "
                + "WHERE source IN ('events','like','collect','follow','comment','share_im','share_out')", null)) {
            while (c.moveToNext()) {
                String key = c.getString(0);
                if ("events".equals(key)) {
                    if (!c.isNull(3)) cutoff = c.getLong(3);
                } else if ("available".equals(c.getString(1))) {
                    if (key.equals("share_out")) result.intents.since = c.getLong(2);
                    if (key.equals("share_im")) result.targets.since = c.getLong(2);
                    for (Metric m : result.metrics) if (m.coverage.equals(key)) m.since = c.getLong(2);
                }
            }
        }
        if (result.intents.since == null && result.metrics.stream().allMatch(m -> m.since == null)) return result;

        boolean hasAdFlag = false, hasAuthor = false;
        try (Cursor c = db.rawQuery("PRAGMA table_info(visits)",null)) {
            while (c.moveToNext()) {
                if ("is_ad".equals(c.getString(1))) hasAdFlag = true;
                if ("author_hash".equals(c.getString(1))) hasAuthor = true;
            }
        }
        String[] range = {start.toString(), end.toString()};
        // Event day can differ from visit day. The callback can arrive after a later request.
        String sql = "SELECT v.token,v.work_hash,v.day,v.started,a.feature,a.source,"
                + (hasAuthor ? "v.author_hash" : "NULL") + " FROM visits v "
                + "LEFT JOIN actions a ON a.token=v.token AND ((a.stage='success' "
                + "AND a.feature IN ('work_like','work_unlike','work_collect','work_uncollect','work_follow',"
                + "'work_unfollow','work_comment','work_reply','work_share_im','work_share_target')) "
                + "OR (a.stage='entry' AND a.feature GLOB 'share_intent_*')) "
                + "WHERE v.day BETWEEN ? AND ? AND v.work_hash<>'' AND v.token<>'' "
                + (hasAdFlag ? "AND COALESCE(v.is_ad,0)<>1 " : "")
                + "ORDER BY a.ts,a.rowid";
        try (Cursor c = db.rawQuery(sql,range)) {
            while (c.moveToNext()) {
                long started = c.getLong(3);
                if (started <= cutoff) continue;
                String token = c.getString(0), day = c.getString(2), feature = c.getString(4);
                String source = c.getString(5);
                if (result.intents.since != null && started >= result.intents.since) {
                    result.intents.include(token,day);
                    String channel = feature == null ? null : externalChannel(feature);
                    if (channel != null) {
                        Metric intent=result.external.computeIfAbsent(feature, k -> new Metric(k,channel));
                        intent.record(c.getString(1),token,true,source);
                        result.intents.record(c.getString(1),token,true,source);
                    }
                }
                if ("work_share_target".equals(feature) && result.shares.since != null && started >= result.shares.since)
                    result.targets.record(c.getString(1),token,true,source);
                for (Metric m : result.metrics) {
                    if (m.since == null || started < m.since) continue;
                    String subject = m == result.follows ? c.getString(6) : c.getString(1);
                    if (subject == null || subject.isEmpty()) continue;
                    m.include(token, day);
                    if (m.positive.equals(feature) || (m.undo != null && m.undo.equals(feature)))
                        m.record(subject, token, m.positive.equals(feature), source);
                }
            }
        }
        for (Metric m : result.metrics) m.finish(db, zone, gaps);
        result.intents.finish(db, zone, gaps);
        return result;
    }

    InteractionSnapshot.Metric targets() { return targets.snapshot(shares); }
    InteractionSnapshot.Metric external() { return intents.snapshot(); }
    List<InteractionSnapshot.Metric> channels() {
        List<InteractionSnapshot.Metric> channels=new ArrayList<>();
        for (Metric channel:external.values()) channels.add(channel.snapshot(intents));
        return List.copyOf(channels);
    }

    List<String> describe() {
        if (intents.since == null && metrics.stream().allMatch(m -> m.since == null))
            return List.of("作品互动的采集覆盖未知。");
        List<String> lines = new ArrayList<>();
        for (Metric m : metrics) {
            if (m.since != null || m == likes || m == collections) lines.add(m.snapshot().summary());
        }
        if (!shares.samples.isEmpty()) {
            lines.add(targets().summary()+"多人同发合计一次分享，按目标单列成功数。仅确认服务端接受，无法判断对方是否收到或阅读。");
        }
        if (!intents.samples.isEmpty()) {
            lines.add("站外分享意图 · "+external().summary()+"仅记录所选渠道，不能确认复制或发送成功，不计入站内分享。");
            for(var channel:channels())lines.add(channel.summary());
        }
        lines.add(RULE + "各自的分母仅含开始采集后仍有操作明细覆盖的片段，排除已标记的广告。自动和来源未知的操作单列。");
        return List.copyOf(lines);
    }

    boolean hasSamples() {
        return !external.isEmpty() || metrics.stream().anyMatch(m -> !m.samples.isEmpty());
    }

    private static String externalChannel(String key) {
        return switch (key) {
            case "share_intent_weixin" -> "微信好友";
            case "share_intent_weixin_moments" -> "朋友圈";
            case "share_intent_qq" -> "QQ 好友";
            case "share_intent_qzone" -> "QQ 空间";
            case "share_intent_weibo" -> "微博";
            case "share_intent_copy" -> "复制链接";
            case "share_intent_token" -> "复制口令";
            default -> null;
        };
    }

    private static final class Counts {
        int manual, automatic, unknown;
        void add(String source) {
            if ("manual".equals(source)) manual++;
            else if ("automatic".equals(source)) automatic++;
            else unknown++;
        }
    }

    private static final class Change {
        final String token, source;
        final boolean positive;
        Change(String token, String source, boolean positive) {
            this.token=token;this.source=source;this.positive=positive;
        }
    }

    static final class Metric {
        final String id, label, positive, undo, coverage;
        private final Counts events = new Counts();
        private final Set<String> manualWorks = new HashSet<>();
        final Set<String> samples = new HashSet<>(), manual = new HashSet<>();
        private final Map<String,Change> latest = new HashMap<>();
        private Long since;
        String first = "", last = "";
        private int automatic, unknown, cancellations, automaticUndos, unknownUndos;
        boolean comparable;

        Metric(String key, String label) {
            id = key;
            this.label = label;
            positive = "work_" + key;
            undo = switch (key) {
                case "like","collect","follow" -> "work_un" + key;
                default -> null;
            };
            coverage = key.equals("reply") ? "comment" : key;
        }

        private void include(String token, String day) {
            if (!samples.add(token)) return;
            if (first.isEmpty() || first.compareTo(day) > 0) first=day;
            if (last.compareTo(day) < 0) last=day;
        }

        private void record(String work, String token, boolean positive, String source) {
            if (undo == null) {
                events.add(source);
                if ("manual".equals(source)) { manual.add(token); manualWorks.add(work); }
                return;
            }
            Change previous = latest.put(work, new Change(token, source, positive));
            if (!positive && (previous == null || previous.positive)) {
                cancellations++;
                if ("automatic".equals(source)) automaticUndos++;
                else if (!"manual".equals(source)) unknownUndos++;
            }
        }

        private void finish(SQLiteDatabase db, ZoneId zone, PortraitEvidenceQuery.Gaps gaps) {
            if (samples.isEmpty()) return;
            for (Change change : latest.values()) if (change.positive) {
                if ("manual".equals(change.source)) manual.add(change.token);
                else if ("automatic".equals(change.source)) automatic++;
                else unknown++;
            }
            latest.clear();
            LocalDate from=LocalDate.parse(first), through=LocalDate.parse(last);
            comparable=PortraitEvidenceQuery.covered(db,from,through,zone) && !gaps.affectsActions(from,through);
        }

        InteractionSnapshot.Metric snapshot() { return snapshot(this); }

        private InteractionSnapshot.Metric snapshot(Metric window) {
            var counts=undo==null ? new InteractionSnapshot.Counts(events.manual,events.automatic,events.unknown)
                    : new InteractionSnapshot.Counts(manual.size(),automatic,unknown);
            var undone=new InteractionSnapshot.Counts(cancellations-automaticUndos-unknownUndos,automaticUndos,unknownUndos);
            String unit=switch(id){
                case "like","collect" -> "部";
                case "follow" -> "人";
                case "comment","reply" -> "条";
                case "share_target" -> "个";
                default -> "次";
            };
            return new InteractionSnapshot.Metric(id,label,unit,counts,undone,manual.size(),
                    undo==null?manualWorks.size():manual.size(),window.samples.size(),
                    window.first,window.last,window.since!=null,window.comparable,undo!=null);
        }
    }
}
