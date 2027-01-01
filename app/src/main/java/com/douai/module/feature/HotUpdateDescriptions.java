package com.douai.module.feature;

import java.util.Locale;

/** Channel names describe the resource family, not the changes in a particular release. */
public final class HotUpdateDescriptions {
    public record Detail(String group, String title, String description, boolean verified) {}

    private static final Detail UNKNOWN = new Detail("其他", "用途待确认",
            "未识别此资源的用途，无法确认它会影响哪些页面。", false);

    private HotUpdateDescriptions() {}

    public static Detail resource(String channel) {
        if (channel == null || channel.isEmpty() || channel.length() > 64) return UNKNOWN;
        // Exact 41.7 channel parameters, Gecko bundle paths and packaged offline resources.
        return switch (channel) {
            case "comment_block_keywords" -> known("评论", "评论关键词屏蔽", "用于管理评论中的屏蔽关键词。");
            case "comment_lynx_2tab" -> known("评论", "评论面板分页", "用于加载评论面板中的扩展标签页及其内容。");
            case "danmu_manager" -> known("弹幕", "弹幕管理", "用于展示弹幕管理页面。");
            case "fe_lynx_main_search" -> known("搜索", "相关搜索", "用于展示与当前搜索词相关的推荐内容。");
            case "fe_lynx_main_search_card_v1" -> known("搜索", "搜索结果卡片", "包含音乐、游戏和影视等搜索结果卡片。");
            case "fe_lynx_main_search_card_v2" -> known("搜索", "搜索结果组合卡片", "包含热点、游戏、用户和本地内容等搜索结果卡片。");
            case "fe_lynx_main_search_transfer_v2" -> known("搜索", "搜索中间页", "包含搜索输入页的排行、历史记录等组件。");
            case "fe_lynx_main_user_card_vertical" -> known("搜索", "搜索用户卡片", "用于展示用户搜索结果中的竖版卡片。");
            case "search_reactlynx_mono" -> known("搜索", "AI 搜索面板", "包含 AI 搜索的提示弹窗、历史记录和技能详情。");
            case "camera_music_search_panel" -> known("搜索", "音乐搜索面板", "用于在拍摄时搜索和选择音乐。");
            case "ec_search_slice_sug" -> known("搜索", "商品搜索建议", "用于展示电商搜索框的输入建议。");
            case "fe_lynx_ecom_normal_search" -> known("搜索", "拍照搜商品", "包含图片裁切、拍照搜索入口和商品结果卡片。");
            case "fe_lynx_ecom_search" -> known("搜索", "电商搜索组件", "用于展示电商搜索相关的功能组件。");
            case "fe_lync_ecom_search_marketing" -> known("搜索", "搜索优惠券", "用于展示电商搜索中的优惠券横幅。");
            case "ecommerce_market_search_aweme" -> known("搜索", "商城搜索购物车", "用于展示商城搜索中的购物车组件。");
            case "ecommerce_crossborder_search_aweme" -> known("搜索", "跨境商品搜索", "用于展示跨境商品搜索中的购物车组件。");
            case "fe_lynx_playlet_bar" -> known("短剧", "短剧底栏", "用于展示短剧视频下方的操作栏。");
            case "playlet_lynx_douyin" -> known("短剧", "短剧选集", "包含短剧选集面板和相关剧集卡片。");
            case "playlet_center_douyin" -> known("短剧", "短剧中心", "包含短剧中心的分类和顶部推荐区域。");
            case "playlet_lynx_rl3_douyin" -> known("短剧", "短剧品牌卡片", "用于展示短剧中的品牌推广卡片。");
            case "ent_fe_playlet" -> known("短剧", "短剧付费列表", "用于展示短剧付费项目列表。");
            case "ent_playlet_member_douyin" -> known("短剧", "短剧会员账单", "用于展示短剧会员的账单与明细。");
            case "miniapp_playlet_douyin" -> known("短剧", "短剧小程序安全中心", "用于展示短剧小程序的安全中心页面。");
            case "im_flame_reactlynx" -> known("私信", "聊天火花与气泡", "包含火花通知、成就弹窗以及聊天气泡和表情设置。");
            case "im_commerce_reactlynx" -> known("私信", "私信与群管理", "包含群升级、群标签、粉丝管理和群聊工具面板。");
            case "im_ai_pet_elf_reactlynx" -> known("私信", "聊天 AI 宠物", "包含宠物设置、邀请、技能和定时任务面板。");
            case "im_growth_lynx" -> known("私信", "聊天助手与安全提示", "包含聊天助手设置、群聊风险提示和安全防护页面。");
            case "mp_lynx_business_im_card" -> known("私信", "商家私信卡片", "用于加载商家私信中的卡片模板。");
            case "mp_lynx_im_marketing_tool" -> known("私信", "私信营销工具", "用于展示私信营销工具列表。");
            case "mp_lynx_im_template_page" -> known("私信", "私信模板页", "用于加载私信模板页面。");
            case "mp_lynx_message_manager_page" -> known("私信", "消息与关键词回复", "包含消息管理、关键词列表和回复编辑页。");
            case "subscribe_message_management_douyin" -> known("私信", "订阅消息管理", "用于展示订阅消息的管理页和授权提示。");
            case "community_live_history_lynx_douyin" -> known("直播", "直播观看记录", "用于展示直播观看历史。");
            case "community_live_notice_lynx_douyin" -> known("直播", "直播预约", "用于展示直播预告的预约面板。");
            case "community_live_drawer_lynx_douyin" -> known("直播", "直播侧栏", "包含直播侧栏的横幅和活动卡片。");
            case "community_live_dynamic_douyin" -> known("直播", "直播公告列表", "用于展示直播动态中的公告列表。");
            case "douyin_lynx_live_dynamic" -> known("直播", "直播动态", "用于展示直播动态页面。");
            case "community_openlive_douyin" -> known("直播", "开播与权限申请", "包含开播权限申请和直播高光授权页面。");
            case "live_announcement_douyin" -> known("直播", "直播预告发布", "用于展示直播预告发布后的结果页面。");
            case "live_virtual_douyin" -> known("直播", "虚拟直播设置", "包含虚拟开播预览和直播间控制面板。");
            case "live_local_life_shelf_components" -> known("直播", "直播团购货架", "包含直播间团购货架、搜索栏和领券提示。");
            case "revenue_pk_hybrid_douyin" -> known("直播", "直播 PK 互动", "包含对战进度、战力展示和组队任务组件。");
            case "revenue_pk_panel_lynx_douyin" -> known("直播", "直播 PK 匹配", "用于展示对战匹配、邀请和相关设置。");
            case "revenue_pk_rule_lynx_douyin" -> known("直播", "直播 PK 规则", "用于展示对战玩法的规则说明。");
            case "revenue_pk_contribution_lynx_douyin" -> known("直播", "直播 PK 投票", "用于展示直播对战中的投票页面。");
            case "revenue_rank_list_douyin" -> known("直播", "直播榜单", "包含直播总榜、小时榜入口和相关服务页面。");
            case "revenue_gift_panel_douyin" -> known("直播", "直播礼物面板", "包含礼物面板、活动横幅和进度展示。");
            case "revenue_interactive_gift_lynx_douyin" -> known("直播", "直播互动礼物", "用于展示礼物特效、连击和嘉宾选择面板。");
            case "revenue_short_touch_lynx_douyin" -> known("直播", "直播红包入口", "包含直播间红包入口和红包动画。");
            case "revenue_link_douyin" -> known("直播", "直播连线", "包含连线控制、多人邀请和远程对战面板。");
            case "linkmic_manage_douyin" -> known("直播", "直播连麦管理", "包含麦位选择、麦位命名和连麦管理界面。");
            case "linkmic_interaction_panel_douyin" -> known("直播", "连麦互动设置", "用于展示连麦互动面板及相关设置。");
            case "revenue_vip_douyin" -> known("直播", "直播会员开通", "用于展示直播会员开通面板。");
            case "revenue_consume_calm_douyin" -> known("直播", "直播消费提醒", "包含直播消费提醒及其设置页面。");
            case "revenue_exchange_douyin" -> known("直播", "直播资产兑换", "用于展示资产、兑换和优惠券列表面板。");
            case "revenue_guest_honor_douyin" -> known("直播", "嘉宾荣誉榜", "包含直播嘉宾贡献榜与荣誉展厅。");
            case "ecom_mall" -> known("电商", "商城首页", "用于加载商城首页的页面模板。");
            case "fe_ecom_center" -> known("电商", "电商中心", "用于展示电商中心首页。");
            case "ecommerce_comment_slice" -> known("电商", "商品评价", "包含商品评价正文、图片、回复和追评组件。");
            case "ecom_buynow_card_template" -> known("电商", "下单页卡片", "包含立即购买页面的地址、优惠券和买家留言组件。");
            case "ecom_cart_card_template" -> known("电商", "购物车卡片", "包含购物车商品、凑单和优惠明细组件。");
            case "ecom_pdp_card_template" -> known("电商", "商品详情卡片", "包含商品标题、价格、品牌和推荐理由等卡片。");
            case "pdp_slice_template" -> known("电商", "商品详情区块", "用于组装商品详情页的各个内容区块。");
            case "ecom_sku_pannel_template" -> known("电商", "商品规格选择", "用于展示商品规格选择面板。");
            case "ecommerce_order_list_component" -> known("电商", "购物订单列表", "包含订单状态、操作按钮、评价入口和空列表提示。");
            case "fe_lynx_commerce_cart" -> known("电商", "购物车与商品服务", "包含购物车相关的优惠券、服务说明及评价组件。");
            case "fe_lynx_commerce_place_order" -> known("电商", "商品下单面板", "用于展示下单时的商品信息与操作区。");
            case "fe_lynx_ecommerce_shop" -> known("电商", "店铺分类", "用于展示商品店铺的分类页面。");
            case "ecommerce_address_aweme" -> known("电商", "收货地址", "用于展示可选收货地址列表。");
            case "ecommerce_shop_subpage_dynamic" -> known("电商", "已关注店铺", "用于展示已关注店铺的子页面。");
            case "ecom_share_product_lynx_card" -> known("电商", "商品分享", "包含商品分享海报、二维码和打开分享时的弹窗。");
            case "ecom_llm_shopping_guide" -> known("电商", "AI 购物助手", "包含导购选品和反馈页面。");
            case "ecom_live_ai_im" -> known("电商", "直播购物咨询", "用于在直播购物咨询中选择订单或商品。");
            case "ecom_live_anchor_manage" -> known("电商", "直播带货管理", "包含主播管理商品的页面和弹窗。");
            case "ecom_live_info_card" -> known("电商", "直播商品信息卡", "用于展示直播带货信息卡片。");
            case "fe_lynx_ecommerce_short_touch_coupon" -> known("电商", "购物领券入口", "包含优惠券入口、小图标和领券弹窗。");
            case "fe_reactlynx_ecommerce_coupon_panel" -> known("电商", "商品优惠券", "用于展示商品优惠券面板。");
            case "fe_reactlynx_ecommerce_service_panel" -> known("电商", "商品服务说明", "用于展示商品服务信息面板。");
            case "fe_reactlynx_ecommerce_images_show_panel" -> known("电商", "商品图片预览", "用于展示商品大图和图片预览面板。");
            case "fe_lynx_shopwindow" -> known("电商", "商品橱窗", "用于加载商品橱窗页面。");
            case "groupon_lynx_detail_components" -> known("本地生活", "团购详情", "包含团购信息、适用门店、预约和付款入口。");
            case "groupon_lynx_confirm_order_page" -> known("本地生活", "团购确认订单", "用于展示团购订单确认页。");
            case "groupon_lynx_detail_takeout_components" -> known("本地生活", "外卖购物车", "用于展示团购外卖的商家购物车组件。");
            case "life_mc_lynx_rate_list_page" -> known("本地生活", "商家评价列表", "包含商家评价列表和评价图片展示。");
            case "poi_lynx_search_address" -> known("本地生活", "地点搜索", "用于展示地址和地点搜索页面。");
            case "poi_lynx_trade_second_pages" -> known("本地生活", "酒店日期选择", "包含酒店预订时使用的日期选择组件。");
            case "life_nearby_nearby_feed_card_immerse" -> known("本地生活", "附近推荐卡片", "用于展示附近内容流中的沉浸式卡片。");
            case "life_nearby_nearby_feed_page_card" -> known("本地生活", "附近页面卡片", "用于加载附近内容流中的页面卡片。");
            case "profile_stable" -> known("个人主页", "个人主页服务", "包含活动中心和我的订阅页面。");
            case "profile_service_order" -> known("个人主页", "个人服务订单", "用于展示个人主页中的服务订单页面。");
            case "relation_lynx_follow_batch_management" -> known("关注与粉丝", "批量管理关注", "用于展示批量管理关注的页面。");
            case "relation_lynx_fanslist_quickarea" -> known("关注与粉丝", "粉丝列表快捷区", "用于展示粉丝列表的快捷操作区域。");
            case "relation_lynx_follow_page_live" -> known("关注与粉丝", "关注页直播", "用于展示关注页面的直播内容。");
            case "relation_lynx_author_lottery" -> known("关注与粉丝", "作者抽奖", "包含创建抽奖、抽奖详情及中奖名单。");
            case "camera_publish_template" -> known("创作", "发布模板", "用于展示作品发布时的模板弹窗。");
            case "fe_lynx_main_creator_center_work_detail" -> known("创作", "创作者作品详情", "用于加载创作者中心的作品详情页。");
            case "studio_edit_control" -> known("创作", "视频编辑控件", "包含创作工具中的编辑控件资源。");
            case "fe_lynx_dislike" -> known("内容推荐", "不感兴趣", "用于展示内容推荐中的不感兴趣弹窗。");
            case "fe_lynx_hot_list" -> known("内容推荐", "热点榜单", "用于加载热点榜单页面。");
            case "fe_reactlynx_hotspot_tab" -> known("内容推荐", "热点频道", "用于展示热点频道主页。");
            case "fe_reactlynx_discovery" -> known("内容推荐", "发现页热榜", "用于展示发现页面的热点榜单。");
            case "fe_lynx_main_long_video_history" -> known("内容推荐", "长视频观看记录", "用于展示长视频观看历史。");
            case "aweme_theater" -> known("内容推荐", "放映厅历史", "包含放映厅的观看历史页面。");
            case "aweme_theater_new" -> known("内容推荐", "放映厅历史新版", "用于展示放映厅新版观看历史页面。");
            default -> infer(channel);
        };
    }

    private static Detail known(String group, String title, String description) {
        return new Detail(group, title, description, true);
    }

    private static Detail infer(String channel) {
        for (int i = 0; i < channel.length(); i++) {
            char c = channel.charAt(i);
            if (!(c >= 'A' && c <= 'Z' || c >= 'a' && c <= 'z' || c >= '0' && c <= '9'
                    || c == '-' || c == '_' || c == '.')) return UNKNOWN;
        }
        String words = "_" + channel.toLowerCase(Locale.ROOT).replace('-', '_').replace('.', '_') + "_";
        if (words.contains("_ecommerce_") || words.contains("_ecom_") || words.contains("_mall_"))
            return inferred("电商", "购物");
        if (words.contains("_playlet_") || words.contains("_short_drama_")) return inferred("短剧", "短剧");
        if (words.contains("_danmu_") || words.contains("_danmaku_")) return inferred("弹幕", "弹幕");
        if (words.contains("_comment_") || words.contains("_comments_")) return inferred("评论", "评论");
        if (words.contains("_search_")) return inferred("搜索", "搜索");
        if (words.contains("_live_photo_")) return UNKNOWN;
        if (words.contains("_webcast_") || words.contains("_live_") || words.contains("_linkmic_"))
            return inferred("直播", "直播");
        if (words.contains("_im_")) return inferred("私信", "私信");
        if (words.contains("_groupon_") || words.contains("_nearby_")) return inferred("本地生活", "本地生活");
        if (words.contains("_profile_")) return inferred("个人主页", "个人主页");
        return UNKNOWN;
    }

    private static Detail inferred(String group, String subject) {
        return new Detail(group, subject + "相关资源", "按频道名推测，可能与" + subject + "有关，具体用途待确认。", false);
    }
}
