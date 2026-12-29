package com.douai.module.feature;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class CommentSegments {
    static final long[] NONE = new long[0];
    static final int TIME_TYPE = 18;
    private static final Pattern TIME = Pattern.compile("([0-9]{1,9})[:：](?:([0-5]?[0-9])[:：])?([0-5]?[0-9])");

    private CommentSegments() { }

    static long[] times(Object comment, String originalText, long durationMs) {
        if (durationMs <= 0 || originalText == null || originalText.isEmpty()
                || !(HostTargets.read(comment, "textExtra") instanceof List<?> spans)) return NONE;
        LinkedHashSet<Long> valid = null;
        for (Object span : spans) {
            if (!Integer.valueOf(TIME_TYPE).equals(HostTargets.read(span, "type"))
                    || !(HostTargets.read(span, "start") instanceof Integer start)
                    || !(HostTargets.read(span, "end") instanceof Integer end)
                    || start < 0 || end <= start || end > originalText.length()) continue;
            // Host span offsets refer to the original UTF-16 text, before the search index clips it.
            Matcher time = TIME.matcher(originalText).region(start, end);
            if (!time.matches()) continue;
            long minutes = Long.parseLong(time.group(1));
            if (time.group(2) != null) minutes = minutes * 60 + Integer.parseInt(time.group(2));
            long millis = (minutes * 60 + Integer.parseInt(time.group(3))) * 1000;
            if (millis <= 0 || millis >= durationMs) continue;
            if (valid == null) valid = new LinkedHashSet<>();
            valid.add(millis);
        }
        if (valid == null) return NONE;
        long[] result = new long[valid.size()];
        int i = 0;
        for (long millis : valid) result[i++] = millis;
        return result;
    }

    static SortedMap<Long, List<LoadedCommentIndex.Row>> group(List<LoadedCommentIndex.Row> matches) {
        Map<Long, LinkedHashMap<String, LoadedCommentIndex.Row>> byTime = new HashMap<>();
        for (LoadedCommentIndex.Row row : matches) {
            if (row.position < 0) continue;
            for (long millis : row.times) {
                byTime.computeIfAbsent(millis, ignored -> new LinkedHashMap<>()).putIfAbsent(row.id, row);
            }
        }
        SortedMap<Long, List<LoadedCommentIndex.Row>> groups = new TreeMap<>();
        byTime.forEach((time, rows) -> groups.put(time, new ArrayList<>(rows.values())));
        return groups;
    }
}
