package com.douai.module.feature;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.json.JSONException;

/** The preview owns the ordered rows it opened with, even if the host appends another page. */
final class LoadedCommentQuestion {
    record Scope(String query, int media, boolean author, boolean digged, int order, long segment) {
        boolean includes(LoadedCommentIndex.Row row) {
            if (segment == -1) return true;
            if (row.position < 0) return false;
            for (long time : row.times) if (segment == -2 || time == segment) return true;
            return false;
        }

        String label() {
            List<String> parts = new ArrayList<>();
            if (segment >= 0) parts.add(PlaybackBookmarkStore.time(segment));
            if (segment == -2) parts.add("全部片段");
            if (!query.isEmpty()) parts.add("“" + query + "”");
            List<String> kinds = new ArrayList<>();
            if ((media & 1) != 0) kinds.add("图片");
            if ((media & 2) != 0) kinds.add("语音");
            if ((media & 4) != 0) kinds.add("视频");
            if (!kinds.isEmpty()) parts.add(String.join("或", kinds));
            if (author) parts.add("作者发布");
            if (digged) parts.add("作者赞过");
            if (parts.isEmpty()) parts.add("全部已加载评论");
            parts.add(switch (order) {
                case 1 -> "点赞最多";
                case 2 -> "最新";
                case 3 -> "最早";
                default -> "原顺序";
            });
            return String.join(" · ", parts);
        }
    }

    final Scope scope;
    final List<LoadedCommentIndex.Row> candidates;
    final int matched, folded, blank, transcriptOnly, translationOnly;
    final String initialLimit;
    private LoadedCommentSummary selected;

    LoadedCommentQuestion(Scope scope, List<LoadedCommentIndex.Row> displayed) throws JSONException {
        this.scope = scope;
        List<LoadedCommentIndex.Row> rows = new ArrayList<>();
        int collapsed = 0, empty = 0, transcript = 0, translated = 0;
        String query = scope.query.toLowerCase(Locale.ROOT);
        for (LoadedCommentIndex.Row row : displayed) {
            if (!scope.includes(row)) continue;
            if (row.position < 0) collapsed++;
            else if (row.translationHit(query)) translated++;
            else if (row.text.trim().isEmpty()) empty++;
            else if (!query.isEmpty() && !row.text.toLowerCase(Locale.ROOT).contains(query)) transcript++;
            else rows.add(row);
        }
        candidates = Collections.unmodifiableList(rows);
        folded = collapsed;
        blank = empty;
        transcriptOnly = transcript;
        translationOnly = translated;
        matched = rows.size() + folded + blank + transcriptOnly + translationOnly;
        selected = new LoadedCommentSummary(rows);
        int count = selected.sample.size();
        initialLimit = count == rows.size() ? "" : "受单次上限限制，默认只选前 " + count
                + " 条可用正文，其余 " + (rows.size() - count) + " 条可替换勾选。";
    }

    LoadedCommentSummary snapshot() { return selected; }

    Map<Integer, String> aliases() {
        Map<Integer, String> result = new LinkedHashMap<>();
        selected.sample.forEach((alias, row) -> result.put(candidates.indexOf(row), alias));
        return result;
    }

    boolean toggle(int at) throws JSONException {
        List<LoadedCommentIndex.Row> next = new ArrayList<>(selected.sample.size() + 1);
        for (int i = 0; i < candidates.size(); i++) {
            LoadedCommentIndex.Row row = candidates.get(i);
            if (selected.sample.containsValue(row) != (i == at)) next.add(row);
        }
        LoadedCommentSummary replacement = new LoadedCommentSummary(next);
        // Never silently replace another checked row to make room for the new one.
        if (replacement.sample.size() != next.size()) return false;
        selected = replacement;
        return true;
    }

    String coverage() {
        int count = selected.sample.size();
        StringBuilder text = new StringBuilder("命中 ").append(matched).append(" 条，本次发送 ")
                .append(count).append(" 条正文，含编号和格式共 ").append(selected.evidence.length()).append(" 字符。");
        if (folded > 0) text.append("已收起 ").append(folded).append(" 条。");
        if (blank > 0) text.append("无正文 ").append(blank).append(" 条。");
        if (transcriptOnly > 0) text.append("仅转写命中 ").append(transcriptOnly).append(" 条。");
        if (translationOnly > 0) text.append("仅译文命中 ").append(translationOnly).append(" 条。");
        if (count < candidates.size()) text.append("未勾选 ").append(candidates.size() - count).append(" 条。");
        return text.toString();
    }

    boolean stillValid(Scope now, LoadedCommentIndex index) {
        if (!scope.equals(now) || selected.sample.isEmpty()) return false;
        Map<String, LoadedCommentIndex.Row> current = new HashMap<>();
        for (LoadedCommentIndex.Row row : index.find(scope.query, scope.media, scope.author, scope.digged, scope.order)) {
            if (row.position >= 0 && scope.includes(row)) current.put(row.id, row);
        }
        for (LoadedCommentIndex.Row original : selected.sample.values()) {
            LoadedCommentIndex.Row row = current.get(original.id);
            if (row == null || !row.sameBody(original) || !row.root.equals(original.root)) return false;
        }
        return true;
    }
}
