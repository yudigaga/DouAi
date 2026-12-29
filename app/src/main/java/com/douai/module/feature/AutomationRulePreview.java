package com.douai.module.feature;

import android.content.ContentValues;

import com.douai.module.config.AiModelSettings;
import com.douai.module.config.AutomationHistoryStore;
import com.douai.module.config.AutomationMessageSettings;
import com.douai.module.config.LocalOptions;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Evaluates hypothetical input against saved settings and the current account's read-only quota. */
public final class AutomationRulePreview {
    private AutomationRulePreview() { }

    public enum Channel {
        PRIVATE("私聊"), GROUP("群聊"), COMMENT_REPLY("评论回复"), DANMAKU_REPLY("弹幕回复"), VIDEO("作品评论");
        private final String label;
        Channel(String label) { this.label = label; }
        @Override public String toString() { return label; }
    }

    public enum Relationship {
        UNKNOWN("关系未知"), FOLLOWING("我关注"), FOLLOWER("关注我"), MUTUAL("互相关注"), STRANGER("互未关注");
        private final String label;
        Relationship(String label) { this.label = label; }
        @Override public String toString() { return label; }

        AutomationScopePolicy.Relation policyValue() {
            return new AutomationScopePolicy.Relation(this != UNKNOWN,
                    this == FOLLOWING || this == MUTUAL, this == FOLLOWER || this == MUTUAL, this == STRANGER);
        }
    }

    public static String evaluate(LocalOptions options, AutomationRateLimiter limiter, long account, Channel channel,
                                  String senderUid, String senderName, String content, String title,
                                  String conversationId, boolean mentioned, Relationship relationship) {
        boolean comment = channel == Channel.VIDEO;
        String kind = comment ? AutomationHistoryStore.COMMENT : AutomationHistoryStore.REPLY;
        if (!options.enabled(comment ? "native_auto_comment" : "native_auto_reply")) return "跳过 · 功能已关闭";
        if (channel == Channel.PRIVATE && !options.enabled("reply_private_chats", true)) return "跳过 · 私聊回复已关闭";
        if (channel == Channel.GROUP && !options.enabled("reply_group_chats", false)) return "跳过 · 群聊回复已关闭";
        if (channel == Channel.COMMENT_REPLY && !options.enabled(LocalOptions.COMMENT_REPLY_ENABLED)) return "跳过 · 评论回复已关闭";
        if (channel == Channel.DANMAKU_REPLY) {
            if (!AutomationMessageSettings.canConfigureDanmakuReplies()) return "跳过 · 当前版本未适配弹幕回复";
            if (!options.enabled(LocalOptions.DANMAKU_REPLY_ENABLED)) return "跳过 · 弹幕回复已关闭";
        }
        if (!comment && content.isEmpty()) return "跳过 · 示例消息为空";
        if (channel == Channel.GROUP) {
            long sender = numericUid(senderUid);
            if (sender <= 0 || conversationId.isEmpty()) return "待核实 · 请填写有效的成员 UID 和群会话 ID";
            if ("mentions".equals(options.text("reply_group_mode", "all")) && account <= 0)
                return "待核实 · 登录后才能模拟 @当前账号";
            ContentValues simulated = new ContentValues();
            simulated.put("ext", "{\"s:mentioned_users\":\"" + (mentioned ? account : "") + "\"}");
            if (!GroupReplyPolicy.allows(simulated, account, conversationId, sender, senderName, options))
                return "跳过 · 群范围或成员触发条件不匹配";
        } else if (channel == Channel.PRIVATE || comment) {
            AutomationScopePolicy.Decision identity = AutomationScopePolicy.check(kind,
                    ContentScopePolicy.identityOptions(kind, options), senderUid, senderName, "", "", relationship.policyValue());
            if (identity == AutomationScopePolicy.Decision.UNKNOWN_RELATION) return "待核实 · 规则需要作者或发送者关系";
            if (identity == AutomationScopePolicy.Decision.REJECT) return "跳过 · 作者或发送者不在允许范围";
        }
        String keyword = "";
        if (comment || channel == Channel.PRIVATE) {
            String filter = ContentScopePolicy.filterMode(kind, options);
            if (!ContentScopePolicy.OFF.equals(filter)) {
                String caption = !comment && !title.isEmpty() ? content + "\n" + title : content;
                keyword = AutomationScopePolicy.firstKeyword(ContentScopePolicy.keywords(kind, options),
                        ContentScopePolicy.fields(kind, options), senderName, caption, comment ? title : "");
                if (ContentScopePolicy.INCLUDE.equals(filter) && keyword.isEmpty()) return "跳过 · 未命中包含词";
                if (ContentScopePolicy.EXCLUDE.equals(filter) && !keyword.isEmpty()) return "跳过 · 命中排除词「" + keyword + "」";
                if (!ContentScopePolicy.INCLUDE.equals(filter) && !ContentScopePolicy.EXCLUDE.equals(filter))
                    return "跳过 · 内容筛选配置无效";
            }
        }
        if (!comment && account > 0 && account == numericUid(senderUid)) return "跳过 · 当前账号自己的消息";
        if (account <= 0) return "待核实 · 登录后才能核对额度及间隔";
        if (senderUid.isEmpty() && options.integer(kind + "_user_cooldown_minutes", 0) > 0)
            return "待核实 · 填写目标 UID 才能检查发送间隔";
        if (!limiter.canSend(kind, account, senderUid, options)) return "跳过 · 当前额度、发送间隔或计数状态不允许发送";
        try {
            String mode = options.text(kind + "_mode", comment ? "ai" : "fixed");
            String result;
            String body = null;
            switch (mode) {
                case "ai":
                    AiModelSettings.readForAutomation(options, kind).selected();
                    result = "已选模型，试运行仅检查配置";
                    break;
                case "fixed":
                    body = options.text(comment ? "auto_comment_text" : "auto_message_text", "").trim();
                    if (body.isEmpty()) return "跳过 · 固定内容为空";
                    result = "固定内容";
                    break;
                case "keyword":
                    JSONObject rule = ReplyPolicy.firstMatchingRule(content, new JSONArray(options.text("reply_keywords", "[]")));
                    if (rule == null || rule.optString("reply", "").trim().isEmpty()) return "跳过 · 无匹配且有回复内容的首条规则";
                    body = rule.optString("reply", "");
                    result = "首条回复规则「" + rule.optString("keyword", "").trim() + "」";
                    break;
                case "random":
                    if (new JSONArray(options.text("reply_random", "[]")).length() == 0) return "跳过 · 随机回复空列表";
                    result = "随机回复列表已配置";
                    break;
                default:
                    return "跳过 · 回复或评论模式无效";
            }
            if (channel == Channel.DANMAKU_REPLY && body != null) {
                String normalized = NativeDanmakuReplySender.body(body);
                if (normalized.isEmpty()) return "跳过 · 弹幕正文为空";
                if (normalized.length() > NativeDanmakuReplySender.MAX_LENGTH) return "跳过 · 弹幕正文超过 30 个字符";
            }
            boolean confirm = options.enabled(comment
                    ? AutomationMessageSettings.COMMENT_CONFIRM : AutomationMessageSettings.REPLY_CONFIRM);
            String delivery = confirm ? options.enabled(kind + "_tip")
                    ? "\n生成后需要在悬浮提示中手动确认。" : "\n悬浮提示关闭，确认模式下会取消发送。"
                    : "";
            return "通过示例规则 · " + result + (keyword.isEmpty() ? "" : "，命中筛选词「" + keyword + "」")
                    + delivery + "\n真实任务仍需核对抖音事件、去重和目标状态。";
        } catch (JSONException | IllegalArgumentException | IllegalStateException invalid) {
            return "待核实 · 模型或回复规则配置无效";
        }
    }

    public static long numericUid(String value) {
        try { return Long.parseLong(value); }
        catch (NumberFormatException invalid) { return 0; }
    }
}
