package com.douai.module.feature;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class LoadedCommentQuestionTest {
    private static final LoadedCommentQuestion.Scope ALL =
            new LoadedCommentQuestion.Scope("", 0, false, false, 0, -1);

    @Test public void translationOnlyMatchesAreCountedButNeverAddedToEitherModelEvidence() throws Exception {
        var index = new LoadedCommentIndex();
        long token = index.open("1","2");
        var translated = new LoadedCommentIndex.Row("21","20","Shadow detail","",1,0,"9",false,false,null,null,
                CommentSegments.NONE,"20","昵称","暗部译文");
        index.update(token,List.of(row(20,"暗部原文"),translated),false);
        var scope = new LoadedCommentQuestion.Scope("暗部",0,false,false,0,-1);
        var question = new LoadedCommentQuestion(scope,index.find("暗部"));
        assertEquals(2,question.matched);
        assertEquals(1,question.translationOnly);
        assertTrue(question.coverage().contains("仅译文命中 1 条"));
        assertEquals(1,question.snapshot().sample.size());
        assertTrue(question.snapshot().evidence.contains("暗部原文"));
        assertFalse(question.snapshot().evidence.contains("Shadow detail"));
        assertFalse(question.snapshot().evidence.contains("暗部译文"));
        var summary = new LoadedCommentSummary(index.find(""));
        assertTrue(summary.evidence.contains("Shadow detail"));
        assertFalse(summary.evidence.contains("暗部译文"));
        assertFalse(summary.evidence.contains("昵称"));
    }

    private static LoadedCommentIndex.Row row(int id, String text, long... times) {
        return new LoadedCommentIndex.Row(String.valueOf(id), "", text, "仅转写内容", id, 1, "552266", true, true,
                (long) id, 456789L, times);
    }

    @Test public void onlyTheCheckedMatchingBodiesAreSentInDisplayOrder() throws Exception {
        LoadedCommentIndex index = new LoadedCommentIndex();
        long token = index.open("18", "36");
        index.update(token, List.of(row(1, "参数 A"), row(2, "参数 B"), row(3, "参数 C"),
                row(4, "其他说明"), new LoadedCommentIndex.Row("5", "", "参数 D", "", 5)), false);
        var scope = new LoadedCommentQuestion.Scope("参数", 1, true, true, 1, -1);
        var question = new LoadedCommentQuestion(scope, index.find("参数", 1, true, true, 1));
        assertTrue(question.toggle(1));
        assertEquals(Map.of(0, "c1", 2, "c2"), question.aliases());
        assertTrue(question.stillValid(scope, index));
        JSONArray rows = new JSONArray(question.snapshot().evidence);
        assertEquals(2, rows.length());
        assertEquals(2, rows.getJSONObject(0).length());
        assertEquals("参数 C", rows.getJSONObject(0).getString("text"));
        assertEquals("c1", rows.getJSONObject(0).getString("id"));
        assertEquals("参数 A", rows.getJSONObject(1).getString("text"));
        assertEquals("c2", rows.getJSONObject(1).getString("id"));
        assertFalse(question.stillValid(ALL, index));
        assertEquals(Map.of("1", "参数 A"), question.snapshot().links(new JSONArray()
                .put(new JSONObject().put("id", "c1").put("quote", "参数 A"))
                .put(new JSONObject().put("id", "c2").put("quote", "参数 A"))));
    }

    @Test public void collapsedAndTranscriptOnlyMatchesAreAccountedForWithoutSendingTheirText() throws Exception {
        var scope = new LoadedCommentQuestion.Scope("参数", 0, false, false, 0, -1);
        var question = new LoadedCommentQuestion(scope, List.of(
                row(1, "参数 A"), new LoadedCommentIndex.Row("2", "1", "参数 B", "", -1),
                new LoadedCommentIndex.Row("3", "1", "", "参数 C", 2),
                new LoadedCommentIndex.Row("4", "", "无关内容", "参数 D", 3)));
        assertEquals(4, question.matched);
        assertEquals(1, question.folded);
        assertEquals(1, question.blank);
        assertEquals(1, question.transcriptOnly);
        assertEquals(1, question.candidates.size());
        assertEquals("参数 A", new JSONArray(question.snapshot().evidence).getJSONObject(0).getString("text"));
    }

    @Test public void laterPagesDoNotChangeThePreviewAndChangesToSelectedCommentsInvalidateIt() throws Exception {
        LoadedCommentIndex index = new LoadedCommentIndex();
        long token = index.open("18", "36");
        var root = row(1, "根评论");
        var reply = new LoadedCommentIndex.Row("2", "1", "原回复", "", 1);
        index.update(token, List.of(root, reply), false);
        var question = new LoadedCommentQuestion(ALL, index.find(""));
        assertTrue(question.toggle(0));
        String preview = question.snapshot().evidence;
        index.update(token, List.of(root, row(3, "新页"), reply), false);
        assertTrue(question.stillValid(ALL, index));
        assertEquals(preview, question.snapshot().evidence);
        index.update(token, List.of(root, new LoadedCommentIndex.Row("2", "1", "新回复", "", 1)), false);
        assertFalse(question.stillValid(ALL, index));
        index.update(token, List.of(root), false);
        assertFalse(question.stillValid(ALL, index));
        index.update(token, List.of(), false);
        assertFalse(question.stillValid(ALL, index));
    }

    @Test public void segmentScopeUsesOnlyTaggedVisibleRowsAndRechecksMembership() throws Exception {
        LoadedCommentIndex index = new LoadedCommentIndex();
        long token = index.open("18", "36");
        var scope = new LoadedCommentQuestion.Scope("", 0, false, false, 0, 42000);
        index.update(token, List.of(row(1, "甲", 42000, 54000), row(2, "乙", 54000), row(3, "丙")), false);
        var question = new LoadedCommentQuestion(scope, index.find(""));
        assertEquals(1, question.matched);
        assertEquals("1", question.snapshot().sample.get("c1").id);
        assertTrue(question.stillValid(scope, index));
        var segments = new LoadedCommentQuestion.Scope("", 0, false, false, 0, -2);
        assertEquals(2, new LoadedCommentQuestion(segments, index.find("")).matched);
        assertFalse(question.stillValid(segments, index));
        index.update(token, List.of(row(1, "甲", 54000)), false);
        assertFalse(question.stillValid(scope, index));
    }

    @Test public void longBodyPreviewKeepsWholeEmojiAndDetectsEditsBeyondTheExcerpt() throws Exception {
        var index = new LoadedCommentIndex();
        long token = index.open("18", "36");
        String prefix = "字".repeat(LoadedCommentIndex.TEXT_LIMIT - 1);
        String original = prefix + "🌄上午";
        index.update(token, List.of(row(1, original)), false);
        var question = new LoadedCommentQuestion(ALL, index.find(""));
        assertTrue(question.candidates.get(0).clipped());
        assertEquals(prefix, new JSONArray(question.snapshot().evidence).getJSONObject(0).getString("text"));
        index.update(token, List.of(row(1, original)), false);
        assertTrue(question.stillValid(ALL, index));
        index.update(token, List.of(row(1, prefix + "🌄下午")), false);
        assertFalse(question.stillValid(ALL, index));
        index.update(token, List.of(row(1, prefix)), false);
        assertFalse(question.stillValid(ALL, index));
        assertFalse(index.find("").get(0).clipped());
    }

    @Test public void limitsDoNotSilentlyChangeOtherSelections() throws Exception {
        List<LoadedCommentIndex.Row> rows = new ArrayList<>();
        for (int i = 1; i <= 51; i++) rows.add(row(i, "正文 " + i));
        var question = new LoadedCommentQuestion(ALL, rows);
        assertEquals(50, question.aliases().size());
        assertFalse(question.initialLimit.isEmpty());
        assertFalse(question.toggle(50));
        assertEquals("50", question.snapshot().sample.get("c50").id);
        assertTrue(question.toggle(0));
        assertEquals(49, question.aliases().size());
        assertFalse(question.aliases().containsKey(50));
        assertTrue(question.toggle(50));
        assertEquals("51", question.snapshot().sample.get("c50").id);
        rows.clear();
        for (int i = 1; i <= 25; i++) rows.add(row(i, "\"".repeat(1000)));
        question = new LoadedCommentQuestion(ALL, rows);
        assertEquals(5, question.aliases().size());
        assertTrue(question.snapshot().evidence.length() <= 12000);
        assertFalse(question.toggle(5));
    }
}
