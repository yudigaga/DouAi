package com.douai.module.feature;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class LoadedCommentSummaryTest {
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
