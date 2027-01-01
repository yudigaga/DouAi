package com.douai.module.feature;

import org.junit.Test;

import static org.junit.Assert.*;

public final class HotUpdateDescriptionsTest {
    @Test public void verifiedGeckoChannelsDescribeSpecificPages() {
        check("comment_block_keywords", "评论", "屏蔽关键词");
        check("comment_lynx_2tab", "评论", "扩展标签页");
        check("danmu_manager", "弹幕", "弹幕管理");
        check("fe_lynx_main_search_card_v2", "搜索", "搜索结果");
        check("playlet_lynx_douyin", "短剧", "选集");
        check("im_flame_reactlynx", "私信", "火花");
        check("community_live_history_lynx_douyin", "直播", "观看历史");
        check("revenue_gift_panel_douyin", "直播", "礼物");
        check("ecommerce_comment_slice", "电商", "商品评价");
        check("ecom_sku_pannel_template", "电商", "商品规格");
        check("groupon_lynx_detail_components", "本地生活", "团购");
        check("aweme_theater", "内容推荐", "放映厅");
    }

    @Test public void onlyExactChannelNamesAreVerified() {
        for (String name : new String[]{"FE_LYNX_MAIN_SEARCH", "future-comment-launch", "im.assistant",
                "ecommerce_comment_experiment", "new_playlet_channel", "future_short_drama_panel"}) {
            HotUpdateDescriptions.Detail result = HotUpdateDescriptions.resource(name);
            assertFalse(name, result.verified());
            assertTrue(name, result.description().contains("按频道名推测"));
        }
        assertEquals("电商", HotUpdateDescriptions.resource("ecommerce_comment_experiment").group());
        assertEquals("私信", HotUpdateDescriptions.resource("im.assistant").group());
    }

    @Test public void malformedChannelsAndAccidentalSubstringsStayUnknown() {
        for (String name : new String[]{null, "", "timing", "research", "delivery", "live_photo_filters",
                "book_commentary", "alpha", "resource://host/search?token=hidden", "im_" + "x".repeat(62)}) {
            HotUpdateDescriptions.Detail result = HotUpdateDescriptions.resource(name);
            assertFalse(name, result.verified());
            assertEquals("用途待确认", result.title());
            assertFalse(result.description().contains("hidden"));
        }
    }

    private static void check(String name, String group, String phrase) {
        HotUpdateDescriptions.Detail result = HotUpdateDescriptions.resource(name);
        assertTrue(name, result.verified());
        assertEquals(name, group, result.group());
        assertTrue(name, result.description().contains(phrase));
    }
}
