package com.douai.module.feature;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class LoadedCommentSummaryTest {
    @Test public void previewCountsTheActualSampleAndDisclosesTruncatedLongComments() throws Exception {
        var rows = new java.util.ArrayList<LoadedCommentIndex.Row>();
        rows.add(new LoadedCommentIndex.Row("1", "", "长".repeat(LoadedCommentIndex.TEXT_LIMIT + 1), "", 0));
        for (int id = 2; id <= 53; id++) {
            rows.add(new LoadedCommentIndex.Row(String.valueOf(id), "1", "正文", "", id));
        }
        LoadedCommentSummary summary = new LoadedCommentSummary(rows);
        String coverage = summary.coverage(rows.size());
        assertTrue(coverage.contains("已查 53 条评论"));
        assertTrue(coverage.contains("其中 50 条正文"));
        assertTrue(coverage.contains("49 条已展开回复"));
        assertTrue(coverage.contains("1 条长评论仅取开头部分"));
    }

    @Test public void modelAnswerRequiresNonemptyTextInsteadOfCoercingJsonValues() throws Exception {
        LoadedCommentSummary summary = new LoadedCommentSummary(java.util.List.of());
        for (String invalid : java.util.List.of("null", "true", "123", "[]", "{}", "\"   \"")) {
            assertThrows(IllegalArgumentException.class, () -> summary.parse("{\"summary\":" + invalid + "}"));
        }
        assertEquals("取景建议", summary.parse("{\"summary\":\"取景建议\"}").getString("summary"));
    }

    @Test public void customPromptsPreserveTheTaskBoundariesAndReferenceContract() {
        assertEquals(LoadedCommentSummary.QUESTION, LoadedCommentSummary.instruction(true, " \n "));
        assertEquals(LoadedCommentSummary.INSTRUCTION, LoadedCommentSummary.instruction(false, ""));
        String summary = LoadedCommentSummary.instruction(false, "列成表格");
        String question = LoadedCommentSummary.instruction(true, "分三点回答");
        assertTrue(summary.contains("列成表格"));
        assertTrue(summary.endsWith(LoadedCommentSummary.INSTRUCTION));
        assertTrue(question.contains("分三点回答"));
        assertTrue(question.endsWith(LoadedCommentSummary.QUESTION));
        assertTrue(summary.contains("references") && question.contains("references"));
    }

    @Test public void summaryFailureMessagesDoNotExposeProviderPayloads() {
        String timeout = LoadedCommentSummary.failureMessage(new java.net.SocketTimeoutException("sensitive"));
        String invalid = LoadedCommentSummary.failureMessage(new org.json.JSONException("sensitive"));
        String network = LoadedCommentSummary.failureMessage(new java.io.IOException("sensitive"));
        assertTrue(timeout.contains("超时"));
        assertTrue(invalid.contains("格式"));
        assertTrue(network.contains("网络"));
        for (String message : java.util.List.of(timeout, invalid, network)) assertFalse(message.contains("sensitive"));
    }

    @Test public void summarySendsOnlyCurrentTextAndResolvesExactReferences() throws Exception {
        LoadedCommentSummary summary = new LoadedCommentSummary(java.util.List.of(
                new LoadedCommentIndex.Row("123", "", "可发送评论", "转写", 0, 1, "111111", null, null, 7L, 20L),
                new LoadedCommentIndex.Row("125", "123", "已收起回复", "", -1),
                new LoadedCommentIndex.Row("126", "123", "正展开回复", "", 2)));
        assertEquals(2, summary.sample.size());
        assertEquals(1, summary.replyCount);
        assertFalse(summary.evidence.contains("111111"));
        assertFalse(summary.evidence.contains("已收起回复"));
        assertFalse(summary.evidence.contains("转写"));
        org.json.JSONArray refs = new org.json.JSONArray()
                .put(new org.json.JSONObject().put("id", "c1").put("quote", "可发送评论"))
                .put(new org.json.JSONObject().put("id", "c2").put("quote", "模型改写"))
                .put(new org.json.JSONObject().put("id", "125").put("quote", "已收起回复"));
        assertEquals(java.util.Map.of("123", "可发送评论"), summary.links(refs));
    }
}
