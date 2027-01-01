package com.douai.module.feature;

import com.douai.module.config.HotUpdatePolicy;
import com.douai.module.feature.HotUpdateDescriptions.Detail;

import java.util.Set;

public record HotUpdateItem(String id, String series, String label, long seen, boolean allowed, String reason, long local) {
    static final Set<String> REASONS = Set.of("", "LAZY_UPDATE", "OCCASION_UPDATE", "LOW_STORAGE", "HOST");

    public String kind() { return id.substring(0, id.indexOf(':')); }
    public boolean tab() { return id.startsWith("home:"); }

    public boolean accepted(HotUpdatePolicy policy) {
        return tab() ? policy.showTab(id) : policy.accepts(kind(), id, series);
    }

    public String status() {
        if (seen == 0) return "历史记录";
        if (tab()) return allowed ? "上次保留" : "上次隐藏";
        return switch (reason) {
            case "LAZY_UPDATE" -> "抖音暂缓，按需下载";
            case "OCCASION_UPDATE" -> "抖音等待下载时机";
            case "LOW_STORAGE" -> "抖音因空间不足暂缓";
            case "HOST" -> "抖音未放行";
            default -> allowed ? "上次放行" : "上次屏蔽";
        };
    }

    public Detail detail() {
        if (tab()) {
            int split = label.indexOf(" · ");
            String title = split < 0 ? label : label.substring(0, split);
            String what = split < 0 ? "" : switch (label.substring(split + 3)) {
                case "homepage_playlet_stream" -> "上下滑动浏览短剧。";
                case "homepage_playlet_cinema" -> "在短剧剧场选剧和追剧。";
                case "homepage_theater" -> "从放映厅进入影视内容。";
                case "homepage_hot" -> "浏览热门内容。";
                case "homepage_nearby" -> "浏览同城内容。";
                default -> "";
            };
            return new Detail("首页栏目", title, what + "控制首页顶部的栏目入口，保留抖音的栏目配置。", true);
        }
        if (kind().equals(HotUpdatePolicy.PATCH)) {
            int number = label.lastIndexOf(" #");
            String title = number < 1 ? label : label.substring(0, number);
            return new Detail("代码补丁", "补丁".equals(title) ? "用途待确认" : title,
                    "抖音下发的代码修复包。名称来自补丁信息，未提供包内各项改动说明，只能整包选择。", false);
        }
        int version = label.indexOf(" · v");
        return HotUpdateDescriptions.resource(version < 0 ? label : label.substring(0, version));
    }
}
