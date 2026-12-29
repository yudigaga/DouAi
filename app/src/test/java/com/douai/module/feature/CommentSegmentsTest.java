package com.douai.module.feature;

import static org.junit.Assert.*;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;

public class CommentSegmentsTest {
    private record Comment(List<?> textExtra) { }
    private record Span(int type, int start, int end) { }

    @Test public void onlyMarkedUtf16RangesOfTheOriginalTextBecomeTimes() {
        String text = "9:30 😃00:42 00：42 1:02：03";
        var comment = new Comment(List.of(new Span(1, 0, 4), new Span(18, 7, 12),
                new Span(18, 13, 18), new Span(18, 19, 26)));
        assertArrayEquals(new long[]{42_000, 3_723_000}, CommentSegments.times(comment, text, 3_723_001));
        assertArrayEquals(new long[]{42_000}, CommentSegments.times(comment, text, 3_723_000));
        assertEquals(0, CommentSegments.times(comment, text, 42_000).length);
        assertEquals(0, CommentSegments.times(comment, text, 0).length);
        assertEquals(0, CommentSegments.times(new Object(), text, 4_000_000).length);
        assertEquals(0, CommentSegments.times(new Comment(null), text, 4_000_000).length);
    }

    @Test public void invalidSpansCannotTurnUnrelatedNumbersIntoSeekTargets() {
        var bad = new Comment(Arrays.asList(null, new Object(), new Span(18, -1, 5), new Span(18, 0, 6),
                new Span(18, 1, 1), new Span(18, 5, 0), new Span(1, 0, 5)));
        assertEquals(0, CommentSegments.times(bad, "00:42", 90_000).length);
        for (String text : List.of("0:00", "00:60", "0:60:01", "0:1:2:3", "-1:30", "00:42 后",
                "1::3", "2:03.5", "2147483648:10", "9999999999999999999999999:59:59")) {
            var comment = new Comment(List.of(new Span(18, 0, text.length())));
            assertEquals(text, 0, CommentSegments.times(comment, text, 90_000).length);
        }
    }

    @Test public void parsesBeforeClippingAndIgnoresTranscriptAndCreationTime() {
        String text = "前".repeat(LoadedCommentIndex.TEXT_LIMIT) + "60：05";
        var marked = new Comment(List.of(new Span(18, LoadedCommentIndex.TEXT_LIMIT, text.length())));
        long[] times = CommentSegments.times(marked, text, 3_606_000);
        var row = new LoadedCommentIndex.Row("1", "", text, "01:02", 0, 0, "", null, null, null, 23L, times);
        assertEquals(LoadedCommentIndex.TEXT_LIMIT, row.text.length());
        assertArrayEquals(new long[]{3_605_000}, row.times);
    }

    @Test public void chronologicalGroupsPreserveFilteredOrderAndExcludeCollapsedReplies() {
        var index = new LoadedCommentIndex();
        long token = index.open("11", "21");
        var root = new LoadedCommentIndex.Row("1", "", "镜头", "", 0, 0, "", true, null, 3L, null,
                new long[]{78_000, 42_000, 42_000});
        var child = new LoadedCommentIndex.Row("2", "1", "镜头", "", 1, 0, "", false, null, 6L, null,
                new long[]{42_000, 43_000});
        index.update(token, List.of(root, child), false);
        var byLikes = CommentSegments.group(index.find("镜头", 0, false, false, 1));
        assertEquals(List.of(42_000L, 43_000L, 78_000L), new ArrayList<>(byLikes.keySet()));
        assertEquals(List.of(child, root), byLikes.get(42_000L));
        assertEquals(List.of(root), CommentSegments.group(index.find("", 0, true, false, 0)).get(42_000L));
        index.update(token, List.of(root), false);
        assertEquals(0, index.find("").get(1).times.length);
        assertFalse(CommentSegments.group(index.find("")).containsKey(43_000L));
    }
}
