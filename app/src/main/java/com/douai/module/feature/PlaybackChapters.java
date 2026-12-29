package com.douai.module.feature;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Chapter points carry text only. Their navigation target is the containing chapter's start. */
final class PlaybackChapters {
    record Promotion(long startMs, long endMs, boolean hasNext) { }

    record Entry(int number, String heading, String excerpt, boolean point, PlaybackReadingText.Line line,
                 Promotion promotion) {
        String source() {
            return point ? "章节要点" : excerpt.isEmpty() ? "章节标题" : "章节详情";
        }

        String noteTitle() {
            return source() + " · " + (heading.isEmpty() ? "第 " + number + " 章" : heading);
        }
    }

    private PlaybackChapters() { }

    private static List<Object> source(Object aweme) {
        List<Object> result = new ArrayList<>();
        if (!(HostTargets.invoke(aweme, "getMoreChapterList") instanceof Iterable<?> chapters)) return result;
        for (Object chapter : chapters) {
            if (chapter == null) continue;
            result.add(chapter);
            // Keep one extra chapter so the display limit cannot be mistaken for the end of the work.
            if (result.size() > 500) break;
        }
        return result;
    }

    static List<Entry> read(Object aweme, boolean modern) {
        List<Entry> entries = new ArrayList<>();
        List<Object> chapters = source(aweme);
        long duration = modern ? duration(aweme) : 0;
        Promotion[] ranges = modern ? promotions(aweme, chapters, duration) : null;
        for (int i = 0; i < chapters.size() && i < 500; i++) {
            Object chapter = chapters.get(i);
            Promotion range = ranges == null ? null : ranges[i];
            long start = HostTargets.read(chapter, "timestamp") instanceof Integer time ? time : -1;
            if (start < 0 || duration > 0 && start >= duration) start = -1;
            String heading = combine(text(chapter, "desc"), text(chapter, "keyWord"), " · ");
            String detail = modern ? text(chapter, "detail") : "";
            String body = combine(heading, detail, "\n");
            if (!body.isEmpty()) {
                entries.add(new Entry(i + 1, heading, detail, false, new PlaybackReadingText.Line(start, body), range));
            }
            if (modern && HostTargets.read(chapter, "points") instanceof Iterable<?> points) {
                for (Object point : points) {
                    String excerpt = combine(text(point, "desc"), text(point, "detail"), "\n");
                    if (!excerpt.isEmpty()) {
                        entries.add(new Entry(i + 1, heading, excerpt, true, new PlaybackReadingText.Line(start, excerpt), range));
                    }
                }
            }
            // An entirely untitled marked run still has a valid range, but no text row to attach it to.
            if (range != null && (i + 1 == ranges.length || !range.equals(ranges[i + 1]))
                    && (entries.isEmpty() || !range.equals(entries.get(entries.size() - 1).promotion()))) {
                entries.add(new Entry(i + 1, "", "", false, new PlaybackReadingText.Line(start, ""), range));
            }
        }
        return entries;
    }

    static long duration(Object aweme) {
        Object video = HostTargets.invoke(aweme, "getVideo");
        return HostTargets.read(video, "x") instanceof Integer length && length > 0 ? length
                : HostTargets.read(aweme, "duration") instanceof Integer total ? total : 0;
    }

    private static Promotion[] promotions(Object aweme, List<Object> chapters, long duration) {
        int size = chapters.size();
        if (size == 0 || size > 500) return null;
        Object data = HostTargets.read(aweme, "chapterData");
        if (!(HostTargets.read(data, "adChapterIndexList") instanceof List<?> markers) || markers.isEmpty()) return null;
        Set<Integer> marked = new HashSet<>();
        for (Object index : markers) if (index instanceof Integer value && value >= 0) marked.add(value);
        if (marked.isEmpty()) return null;
        long[] starts = new long[size + 1];
        starts[size] = duration;
        boolean[] promoted = new boolean[size];
        // Only server chapters consume a zero-based marker, including those without a visible title.
        int server = 0;
        for (int i = 0; i < size; i++) {
            Object chapter = chapters.get(i);
            if (!(HostTargets.read(chapter, "addByClient") instanceof Boolean client)
                    || !(HostTargets.read(chapter, "timestamp") instanceof Integer start)
                    || start < 0 || start >= duration || i > 0 && start <= starts[i - 1]) return null;
            starts[i] = start;
            if (!client) promoted[i] = marked.contains(server++);
        }
        Promotion[] ranges = new Promotion[size];
        for (int i = 0; i < size;) {
            if (!promoted[i]) { i++; continue; }
            int first = i;
            while (i < size && promoted[i]) i++;
            Arrays.fill(ranges, first, i, new Promotion(starts[first], starts[i], i < size));
        }
        return ranges;
    }

    static boolean canNavigate(Object aweme, Entry entry) {
        if (entry.promotion == null || !entry.promotion.hasNext()) return false;
        Promotion[] ranges = promotions(aweme, source(aweme), duration(aweme));
        return ranges != null && entry.number <= ranges.length && entry.promotion.equals(ranges[entry.number - 1]);
    }

    static boolean sameStart(Object aweme, Entry entry) {
        List<Object> chapters = source(aweme);
        if (entry.number < 1 || entry.number > chapters.size()) return false;
        Object value = HostTargets.read(chapters.get(entry.number - 1), "timestamp");
        long total = duration(aweme);
        return value instanceof Integer start && start >= 0 && start == entry.line.millis
                && (total <= 0 || start < total);
    }

    private static String text(Object item, String field) {
        return HostTargets.read(item, field) instanceof String value ? value.trim() : "";
    }

    private static String combine(String first, String second, String separator) {
        if (first.isEmpty()) return second;
        if (second.isEmpty() || first.equals(second)) return first;
        return first + separator + second;
    }
}
