package com.douai.module.feature;

import com.douai.module.feature.LoadedCommentIndex.Row;
import com.douai.module.feature.LoadedCommentThread.Item;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.*;

public class LoadedCommentThreadTest {
    private static Row row(String id, String root, String direct, String author) {
        return new Row(id, root, "评论 " + id, "", Integer.parseInt(id), 0, "99999", null, null,
                null, null, CommentSegments.NONE, direct, author, "");
    }

    @Test public void nestedTargetTakesPriorityAndOnlyAbsentTargetsFallBackToTheRoot() {
        assertEquals("", LoadedCommentThread.direct("1", "0", "0"));
        assertEquals("1", LoadedCommentThread.direct("2", "1", null));
        assertEquals("1", LoadedCommentThread.direct("2", "1", ""));
        assertEquals("1", LoadedCommentThread.direct("2", "1", "0"));
        assertEquals("2", LoadedCommentThread.direct("3", "1", "2"));
        assertEquals("", LoadedCommentThread.direct("3", "1", "3"));
        assertEquals("", LoadedCommentThread.direct("3", "1", "invalid"));
        assertEquals("", LoadedCommentThread.direct("3", "3", null));
    }

    @Test public void selectingAChildShowsTheWholeThreadInContextWithStableSiblingOrder() {
        Row root = row("1", "", "", "楼主");
        Row question = row("2", "1", "1", "小林");
        Row sibling = row("3", "1", "1", "小王");
        Row response = new Row("4", "1", "第一步先预热", "", 4, 0, "654321", true, true, null, null,
                new long[]{2400}, "2", "视频作者", "先准备好");
        Row thanks = row("5", "1", "4", "小林");
        List<Row> loaded = List.of(response, question, sibling, root, thanks, row("8", "", "", "另一楼"));
        List<Item> expected = List.of(new Item(root, 0, ""), new Item(question, 1, "楼主"),
                new Item(response, 2, "小林"), new Item(thanks, 3, "视频作者"), new Item(sibling, 1, "楼主"));
        assertEquals(expected, LoadedCommentThread.build(loaded, "4"));
        assertEquals(expected, LoadedCommentThread.build(loaded, "1"));
    }

    @Test public void crossThreadReferencesDoNotImportOtherCommentsOrMisattributeReplies() {
        Row root = row("1", "", "", "甲");
        Row foreign = row("9", "8", "8", "乙");
        Row conflict = row("2", "1", "9", "丙");
        Row child = row("3", "1", "2", "丁");
        List<Row> loaded = List.of(root, conflict, child, foreign, row("8", "", "", "戊"));
        assertEquals(List.of(new Item(root, 0, ""), new Item(conflict, 1, ""),
                new Item(child, 2, "丙")), LoadedCommentThread.build(loaded, "2"));
        Row wrongRoot = row("7", "9", "9", "己");
        assertEquals(List.of(new Item(wrongRoot, 1, "")),
                LoadedCommentThread.build(List.of(wrongRoot, foreign), "7"));
    }

    @Test public void missingRootPreservesSiblingsAndAnonymousParentUsesDisplayedThreadNumber() {
        Row later = row("4", "1", "3", "丁");
        Row first = row("2", "1", "1", "甲");
        Row anonymous = row("3", "1", "1", "  ");
        assertEquals(List.of(new Item(first, 1, ""), new Item(anonymous, 1, ""),
                        new Item(later, 2, "第 2 条")),
                LoadedCommentThread.build(List.of(later, first, anonymous), "4"));
    }

    @Test public void foldedAndDuplicateRowsDoNotAppearOrServeAsParents() {
        Row root = row("1", "", "", "楼主");
        Row parent = row("2", "1", "1", "甲");
        Row nested = row("3", "1", "2", "乙");
        LoadedCommentIndex index = new LoadedCommentIndex();
        long token = index.open("999", "888");
        index.update(token, List.of(root, parent, nested), false);
        index.update(token, List.of(root, nested), false);
        assertTrue(LoadedCommentThread.build(index.find(""), "2").isEmpty());
        assertEquals(List.of(new Item(root, 0, ""), new Item(nested, 1, "")),
                LoadedCommentThread.build(index.find(""), "3"));
        assertEquals(List.of(new Item(root, 0, ""), new Item(parent, 1, "楼主"), new Item(nested, 2, "甲")),
                LoadedCommentThread.build(List.of(root, parent.folded(), parent, parent, nested, nested), "3"));
        assertTrue(LoadedCommentThread.build(List.of(root), "99").isEmpty());
        assertEquals(List.of(new Item(root, 0, "")), LoadedCommentThread.build(List.of(root), "1"));
    }

    @Test public void corruptCyclesLoseOnlyTheirAmbiguousEdges() {
        Row root = row("1", "", "", "楼主");
        Row a = row("2", "1", "3", "甲");
        Row b = row("3", "1", "2", "乙");
        Row self = row("4", "1", "4", "丙");
        Row child = row("5", "1", "2", "丁");
        assertEquals(List.of(new Item(root, 0, ""), new Item(a, 1, ""), new Item(child, 2, "甲"),
                        new Item(b, 1, ""), new Item(self, 1, "")),
                LoadedCommentThread.build(List.of(child, root, a, b, self), "3"));
    }

    @Test public void deeplyNestedRepliesRetainTheSelectedRowAtThePanelLimit() {
        List<Row> rows = new ArrayList<>();
        rows.add(row("1", "", "", "楼主"));
        for (int n = 2; n <= LoadedCommentIndex.LIMIT; n++) {
            rows.add(row(String.valueOf(n), "1", String.valueOf(n - 1), "第" + n + "人"));
        }
        List<Item> result = LoadedCommentThread.build(rows, "500");
        assertEquals(500, result.size());
        assertEquals(new Item(rows.get(499), 499, "第499人"), result.get(499));
    }
}
