package com.douai.module.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.Context;
import android.content.ContextWrapper;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

import com.douai.module.ai.skills.AiSkills;
import com.douai.module.config.AiModelConfig;
import com.douai.module.config.AiModelSettings;
import com.douai.module.config.AiProviderPresets;
import com.douai.module.config.FeatureSettings;
import com.douai.module.config.ConfigurationCatalog;
import com.douai.module.config.SettingsStore;
import com.douai.module.config.SettingsScenes;
import com.douai.module.config.LocalOptions;
import com.douai.module.config.VideoCropSettings;
import com.douai.module.scan.HostAdaptation;
import com.douai.module.config.LiquidGlassSettings;
import com.douai.module.config.HomeUiCustomizationSettings;
import com.douai.module.config.CommentAiSettings;
import com.douai.module.config.LoadedCommentAiSettings;
import com.douai.module.config.SidebarSettings;
import com.douai.module.config.PlaybackSpeedPresets;
import com.douai.module.config.ThirdPartyDownloadSettings;
import com.douai.module.diagnostics.DouAiLog;
import com.douai.module.feature.AuthorSpeedRules;
import com.douai.module.feature.CommentAiAnalysisHook;
import com.douai.module.feature.FeedFilterPolicy;
import com.douai.module.feature.FeedFilterPreview;
import com.douai.module.feature.FilteredWorks;
import com.douai.module.feature.FeedGestureToolsHook;
import com.douai.module.feature.FollowListSnapshot;
import com.douai.module.feature.HomeSidebarGestureHook;
import com.douai.module.feature.HomeSidebarModuleHook;
import com.douai.module.feature.HostDouyinSearch;
import com.douai.module.feature.LiquidGlassController;
import com.douai.module.feature.ProfileListEntry;
import com.douai.module.feature.NativeFollowLists;
import com.douai.module.feature.NativeMessagingHooks;
import com.douai.module.ui.miuix.HostComposeEnvironment;
import com.douai.module.ui.miuix.MiuixComponentHidePage;
import com.douai.module.ui.miuix.MiuixDialogBuilder;
import com.douai.module.ui.miuix.MiuixFormControls;
import com.douai.module.ui.miuix.MiuixExtraControls;
import com.douai.module.ui.miuix.MiuixSettingsViews;
import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/** Shared settings behavior with Miuix host UI and a native recovery UI. */
public final class ModuleSettingsScreen {
    private static final String FAVORITES_KEY = "settings_favorites";
    private static final int TEXT = Color.rgb(31, 39, 45);
    private static final int MUTED = Color.rgb(105, 115, 122);
    private static final int ACCENT = Color.rgb(0, 151, 136);
    private static final int LINE = Color.rgb(226, 231, 232);

    private final Context context;
    private final SettingsStore repository;
    private final Runnable onClose;
    private final Consumer<String> analyticsDiagnostics;
    private FeatureSettings settings;
    private LinearLayout content;
    private TextView scanTitle;
    private TextView scanDetail;
    private View scanMark;
    private TextView syncTitle;
    private TextView syncDetail;
    private View syncMark;
    private ComponentHideSettingsPage componentHidePage;
    private Dialog categoryDialog;
    private HostDownloadDirectoryPicker downloadDirectoryPicker;
    private AutomationMessageSettingsPage automationMessagePage;
    private HomeIconSettingsDialog homeIconSettingsPage;
    private final List<Dialog> optionDialogs = new ArrayList<>();
    private final java.util.Map<Dialog, Runnable> optionDismissActions = new java.util.HashMap<>();
    private final List<EnabledControl> feedFilterControls = new ArrayList<>();
    private final List<CategoryRow> categoryRows = new ArrayList<>();
    private MiuixSettingsViews.Home miuixHome;
    private MiuixComponentHidePage miuixComponentHidePage;
    private Context miuixRowContext;
    private LinearLayout featureSearchResults;
    private LinearLayout categoryList;
    private ScrollView nativeHome;
    private boolean closed;
    private ScrollView categoryScroll;
    private ScrollView searchFocusHost;
    private View focusedSearchTarget;
    private Drawable focusedSearchForeground;
    private boolean focusedSearchActivated;
    private Runnable searchFocusAction, searchFocusClear;
    private View.OnLayoutChangeListener searchFocusLayout;
    private long searchFocusGeneration;
    private static final SearchEntry[] FEATURE_SEARCH = {
            new SearchEntry("glass-theme", "液态玻璃", "界面相关 > 界面主题", "主题 原版", SearchDestination.GESTURES, "settings.option.界面主题"),
            new SearchEntry("gravity", "重力感应", "界面相关 > 重力感应", "重力感应 倾斜", SearchDestination.GESTURES, "settings.toggle.重力感应"),
            new SearchEntry("video-crop", "视频裁剪设置", "界面相关 > 隐藏上下黑边", "裁剪 裁切 去黑边 横屏 竖屏", SearchDestination.GESTURES, "settings.option.视频裁剪设置"),
            new SearchEntry("home-icons", "首页图标", "界面相关 > 首页图标", "WebP 静态 图标 替换 导入 恢复 点赞 收藏 评论 分享 上导航 下导航", SearchDestination.GESTURES, "settings.option.首页图标"),
            new SearchEntry("navigation-labels", "隐藏导航文字", "界面相关 > 隐藏导航文字", "上导航 下导航 文字 图标 胶囊", SearchDestination.GESTURES, "settings.toggle.隐藏导航文字"),
            new SearchEntry("ai", "AI 模型与接口", "扩展功能 > AI 模型设置", "模型 API Key 密钥 提示词 OpenAI Claude Gemini DeepSeek 流式 推理", SearchDestination.AI),
            new SearchEntry("manual-ai-search", "允许 AI 使用抖音搜索", "扩展功能 > AI 模型设置", "AI 搜索 抖音搜索 联网 工具调用", SearchDestination.AI),
            new SearchEntry("speech", "文本转语音与 MiniMax", "扩展功能 > 文本转语音设置", "TTS MiniMax 语音 音色 合成 语速 音量 音调 发音字典", SearchDestination.SPEECH),
            new SearchEntry("download-mode", "下载方式", "下载相关 > 下载方式", "下载 官方 第三方 解析 API", SearchDestination.DOWNLOAD, "settings.option.下载方式"),
            new SearchEntry("download-directory", "保存位置", "下载相关 > 保存位置", "下载 保存目录 保存路径 文件夹 SAF", SearchDestination.DOWNLOAD, "settings.option.保存位置"),
            new SearchEntry("download-name", "文件名模板", "下载相关 > 文件名模板", "下载 文件名 命名 模板", SearchDestination.DOWNLOAD, "settings.option.文件名模板"),
            new SearchEntry("download-watermark", "无水印下载", "下载相关 > 无水印下载图集或者视频", "下载 去水印 无水印 视频 图集", SearchDestination.DOWNLOAD, "settings.toggle.无水印下载图集或者视频"),
            new SearchEntry("auto-comment", "自动评论", "自动评论 > 评论内容与作品范围", "AI 自动评论 生成 评论提示词 作品范围 每日限制", SearchDestination.AUTO_COMMENT),
            new SearchEntry("auto-reply", "私信自动回复", "自动回复 > 私聊与群聊", "私信 私聊 群聊 自动回复 回复提示词 接收范围 每日限制", SearchDestination.AUTO_REPLY),
            new SearchEntry("comment-reply", "评论回复", "自动回复 > 接收评论回复", "评论回复 楼中楼 回复评论 接收评论", SearchDestination.AUTO_REPLY),
            new SearchEntry("danmaku-reply", "弹幕回复", "自动回复 > 接收弹幕回复", "视频弹幕 回复弹幕 接收弹幕 弹幕自动回复", SearchDestination.AUTO_REPLY, "settings.toggle.接收弹幕回复"),
            new SearchEntry("backup", "配置备份与恢复", "扩展功能 > 配置备份", "数据备份 导出配置 导入配置 恢复 迁移 密钥", SearchDestination.BACKUP),
            new SearchEntry("settings-scenes", "配置方案", "扩展功能 > 配置方案", "日常 沉浸 轻量 临时停用 暂停 恢复 设置撤回", SearchDestination.EXTENSION, "settings.option.配置方案"),
            new SearchEntry("debug-logs", "调试与日志", "关于 > 调试与日志", "调试 debug 日志 log LSPosed 详细 简要 JSON 刷新 清空 复制 导出", SearchDestination.DEBUG_LOGS),
            new SearchEntry("speed", "自动倍速与自动播放", "自动播放 > 倍速数值", "倍速 播放速度 自动滑动 智能滑动 暂停评论", SearchDestination.AUTOPLAY),
            new SearchEntry("module-only-speed", "仅模块控制倍速", "自动播放 > 仅模块控制倍速", "倍速 独占 模块控制 官方倍速 长按 手动优先 1x 4x", SearchDestination.AUTOPLAY,
                    "settings.toggle.仅模块控制倍速"),
            new SearchEntry("resume-playback", "断点续播", "自动播放 > 断点续播", "继续播放 恢复进度", SearchDestination.AUTOPLAY, "settings.option.断点续播"),
            new SearchEntry("author-speed", "作者独立倍速", "自动播放 > 作者独立倍速", "作者倍速 作者速度", SearchDestination.AUTOPLAY, "settings.toggle.作者独立倍速"),
            new SearchEntry("video-quality", "锁定最高画质", "自动播放 > 锁定最高画质", "画质 清晰度 最高画质 自动 高清 超清 分辨率 1080 2K 4K", SearchDestination.AUTOPLAY,
                    "settings.toggle.锁定最高画质"),
            new SearchEntry("interaction", "互动自动化", "自动播放 > 互动自动化", "自动点赞 自动关注 停止自动化", SearchDestination.INTERACTION),
            new SearchEntry("feed-filter", "视频筛选", "视频筛选 > 过滤总开关", "过滤 广告 直播 图集 关键词 时长 低赞 最低点赞数 新作品点赞宽限 新作品过滤宽限 误筛找回 推荐商家 商品卡 购物卡 热点榜单 已看 去重 重复", SearchDestination.FILTER),
            new SearchEntry("feed-filter-preview", "筛选预览", "视频筛选 > 筛选预览", "筛选记录 过滤原因 命中规则 整页筛空 最近被筛掉", SearchDestination.FILTER, "settings.option.筛选预览"),
            new SearchEntry("component-hide", "组件隐藏", "组件隐藏 > 隐藏与透明度", "界面 隐藏 透明度 自定义控件 暂停显示", SearchDestination.COMPONENT_HIDE),
            new SearchEntry("streak", "自动续火花", "自动续火花 > 选择用户", "续火花 好友 定时 结果未知 重试", SearchDestination.STREAK),
            new SearchEntry("message-recall", "消息防撤回", "消息管理 > 消息防撤回", "私信 防撤回 撤回背景 消息记录", SearchDestination.MESSAGE),
            new SearchEntry("gestures", "长按与双击手势", "界面相关 > 长按事件与双击事件", "手势 长按 双击 悬浮条 工具栏", SearchDestination.GESTURES),
            new SearchEntry("immersive", "沉浸式全屏", "界面相关 > 沉浸式全屏", "隐藏 状态栏 导航栏 系统栏 沉浸 全屏", SearchDestination.GESTURES, "settings.option.沉浸式全屏"),
            new SearchEntry("refresh-confirm", "首页刷新确认", "界面相关 > 首页刷新确认", "刷新 双击首页 防误触", SearchDestination.GESTURES, "settings.toggle.首页刷新确认"),
            new SearchEntry("hot-updates", "热更新", "基本功能 > 热更新", "热修复 补丁 动态资源 首页栏目 同步 屏蔽 白名单 推送明细 频道 功能 资源更新 Reparo Gecko", SearchDestination.BASIC, "settings.option.热更新"),
            new SearchEntry("update-dialog", "去除更新弹窗", "基本功能 > 去除更新弹窗", "更新 升级 弹窗 提醒", SearchDestination.BASIC, "settings.toggle.去除更新弹窗"),
            new SearchEntry("comment-tools", "评论工具", "评论相关 > 长按操作", "复制评论 评论图片 复制源数据 查看评论数据 评论解析 JSON 语音摘要 彩色评论 后缀 替换语音", SearchDestination.COMMENT),
            new SearchEntry("comment-transcript", "语音转写", "评论相关 > 查看和复制语音转写", "评论转写 语音转文字", SearchDestination.COMMENT, "settings.toggle.查看和复制语音转写"),
            new SearchEntry("comment-search", "查找评论", "评论相关 > 在已加载评论中查找", "查评论 搜索评论", SearchDestination.COMMENT, "settings.toggle.在已加载评论中查找"),
            new SearchEntry("comment-voice-file", "评论语音文件", "评论相关 > 评论语音文件", "替换语音 音频 文件路径 选择文件", SearchDestination.COMMENT, "settings.option.评论语音文件"),
            new SearchEntry("message-voice-file", "私聊语音文件", "消息管理 > 私聊语音文件", "私信 替换语音 音频 文件路径 选择文件", SearchDestination.MESSAGE, "settings.option.私聊语音文件"),
            new SearchEntry("comment-speech", "评论转语音", "评论相关 > 评论转语音", "语音 TTS # 单击发送 评论", SearchDestination.COMMENT, "settings.option.评论转语音"),
            new SearchEntry("hash-long-press-voice", "#长按发送转语音（全局）", "评论相关 > #长按发送转语音（全局）", "语音 TTS #长按 长按发送 全局 私信 群聊 评论", SearchDestination.COMMENT, "settings.toggle.#长按发送转语音（全局）"),
            new SearchEntry("comment-ai", "接管评论 AI 解析", "评论相关 > 作品 AI 解析", "AI 解析 接管 评论区 AI 解析 作品分析", SearchDestination.COMMENT, "settings.toggle.接管评论 AI 解析"),
            new SearchEntry("comment-ai-model", "评论解析模型", "评论相关 > 作品 AI 解析", "作品解析模型 评论 AI 模型", SearchDestination.COMMENT, "settings.option.评论解析模型"),
            new SearchEntry("comment-ai-prompt", "作品解析提示词", "评论相关 > 作品 AI 解析", "评论解析提示词", SearchDestination.COMMENT, "settings.option.作品解析提示词"),
            new SearchEntry("loaded-comment-model", "评论总结与提问模型", "评论相关 > 评论总结与提问", "评论 AI 模型 总结已加载评论 问这些评论 精准 AI 提问", SearchDestination.COMMENT, "settings.option.评论总结与提问模型"),
            new SearchEntry("loaded-comment-summary-prompt", "评论总结提示词", "评论相关 > 评论总结与提问", "总结已加载评论", SearchDestination.COMMENT, "settings.option.评论总结提示词"),
            new SearchEntry("loaded-comment-question-prompt", "评论提问提示词", "评论相关 > 评论总结与提问", "问这些评论 精准 AI 提问", SearchDestination.COMMENT, "settings.option.评论提问提示词"),
            new SearchEntry("sidebar", "首页右滑侧边栏与模块快捷入口", "界面相关 > 首页右滑打开侧边栏", "侧边栏 右滑 商城 常用功能 评论历史 回复历史 快捷入口", SearchDestination.GESTURES, "settings.toggle.首页右滑打开侧边栏")
    };

    public ModuleSettingsScreen(Context context, SettingsStore repository) {
        this(context, repository, null);
    }

    public ModuleSettingsScreen(Context context, SettingsStore repository, Runnable onClose) {
        this(context, repository, onClose, null);
    }

    public ModuleSettingsScreen(Context context, SettingsStore repository, Runnable onClose,
                                Consumer<String> analyticsDiagnostics) {
        this.context = ModuleTheme.themedContext(context);
        this.repository = repository;
        this.onClose = onClose;
        this.analyticsDiagnostics = analyticsDiagnostics;
        this.settings = repository.load();
    }

    /** Opens catalog-owned viewing/configuration destinations without executing an automation action. */
    public void openSidebarEntry(String id) {
        if (closed || !repository.isInHost() || SidebarSettings.find(id) == null) return;
        dismissChildPages();
        switch (id) {
            case "module": break;
            case "comment_history": showAutomationHistory(com.douai.module.config.AutomationHistoryStore.COMMENT); break;
            case "reply_history": showAutomationHistory(com.douai.module.config.AutomationHistoryStore.REPLY); break;
            case "ai_chat": showAiChat(AiSkills.Entry.WORK); break;
            case "download_tasks": {
                DownloadTasksDialog page = new DownloadTasksDialog(context, miuixHome != null);
                showOptionDialog(page.dialog(), page::close); break;
            }
            case "analytics": showLocalAnalytics(); break;
            case "ai_models": showAiModelSettings(); break;
            case "speech": showSpeechSettings(); break;
            case "auto_comment": openCategory(Category.AUTO_COMMENT); break;
            case "auto_reply": openCategory(Category.AUTO_REPLY); break;
            case "automation": showAutomationSettings(); break;
            case "streak": openCategory(Category.STREAK); break;
            case "feed_filter": openCategory(Category.FILTER); break;
            case "component_hide": openCategory(Category.COMPONENT_HIDE); break;
            case "autoplay": openCategory(Category.AUTOPLAY); break;
            case "gestures": openCategory(Category.INTERFACE); break;
            case "comment_tools": openCategory(Category.COMMENT); break;
            case "message_management": openCategory(Category.MESSAGE); break;
            case "download_settings": openCategory(Category.DOWNLOAD); break;
            case "backup": showConfigBackup(); break;
            case "debug_logs": showDebugLogs(); break;
            case "help": showOptionDialog(new HelpDialog(context, miuixHome != null).dialog()); break;
            case "about": openCategory(Category.ABOUT); break;
            default: break;
        }
    }

    private void showAutomationHistory(String kind) {
        AutomationHistoryDialog page = new AutomationHistoryDialog(context, kind, miuixHome != null);
        showOptionDialog(page.dialog(), page::closeDetails);
    }

    public View createView() {
        if (miuixHome != null) {
            miuixHome.close();
            miuixHome = null;
        }
        ScrollView scroll = new ScrollView(context);
        nativeHome = scroll;
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(Color.rgb(248, 250, 250));
        scroll.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View view) { }
            @Override public void onViewDetachedFromWindow(View view) {
                dismissChildPages();
            }
        });

        content = new LinearLayout(context);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(20), dp(24), dp(20), dp(32));
        scroll.addView(content, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        addTitle("DouAi", "抖音 40.6.0 / 40.8.0 / 41.0.0 / 41.3.0 / 41.7.0");
        addScanStatus(ScanStatus.pending());
        if (!repository.isInHost()) {
            addFrameworkSyncStatus();
            addOption("关于", "", "DouAi " + com.douai.module.BuildConfig.VERSION_NAME, true,
                    () -> openCategory(Category.ABOUT));
            ModuleTheme.bind(scroll);
            return scroll;
        }
        addCategorySearch();
        addCategoryList();
        ModuleTheme.bind(scroll);
        return scroll;
    }

    public View createMiuixView() {
        Activity activity = findOwnerActivity(context);
        if (activity == null || !repository.isInHost()) return createView();
        Category[] categories = Category.values();
        String[] titles = new String[categories.length];
        int[] counts = new int[categories.length];
        for (int index = 0; index < categories.length; index++) {
            titles[index] = categories[index].title;
            counts[index] = categories[index].itemCount;
        }
        miuixHome = new MiuixSettingsViews.Home(activity, titles, counts,
                index -> openCategory(categories[index]), () -> { if (onClose != null) onClose.run(); });
        String[] searchTerms = new String[categories.length];
        for (int index = 0; index < categories.length; index++) searchTerms[index] = categories[index].searchText();
        miuixHome.setSearchTerms(searchTerms);
        int[] categoryOrder = new int[HOME_CATEGORY_ORDER.length];
        for (int index = 0; index < HOME_CATEGORY_ORDER.length; index++) {
            categoryOrder[index] = HOME_CATEGORY_ORDER[index].ordinal();
        }
        miuixHome.setCategoryOrder(categoryOrder);
        String[] ids = new String[FEATURE_SEARCH.length], featureTitles = new String[FEATURE_SEARCH.length];
        String[] paths = new String[FEATURE_SEARCH.length], terms = new String[FEATURE_SEARCH.length];
        for (int index = 0; index < FEATURE_SEARCH.length; index++) {
            SearchEntry entry = FEATURE_SEARCH[index];
            ids[index] = entry.id;
            featureTitles[index] = entry.title;
            paths[index] = entry.path;
            terms[index] = entry.searchText();
        }
        miuixHome.setFeatureSearch(ids, featureTitles, paths, terms, this::openFeatureSearch);
        miuixHome.setFeatureFavorites(favoriteIds().toArray(new String[0]), this::toggleFavorite);
        View home = miuixHome.getView();
        home.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View view) { }
            @Override public void onViewDetachedFromWindow(View view) {
                dismissChildPages();
                miuixHome.close();
            }
        });
        return home;
    }

    public void bindMiuixBackNavigation(Dialog dialog) {
        if (miuixHome != null) miuixHome.bindBackNavigation(dialog);
    }

    private void addCategorySearch() {
        EditText search = new EditText(context);
        search.setSingleLine(true);
        search.setTextSize(15);
        search.setHint("搜索功能");
        search.setContentDescription("搜索设置分类和功能");
        search.setTag("settings.search");
        search.setPadding(dp(16), dp(8), dp(16), dp(8));
        search.setBackground(makeRounded(Color.rgb(238, 239, 243), LINE, dp(24)));
        LinearLayout.LayoutParams params = matchWrap();
        params.topMargin = dp(18);
        content.addView(search, params);
        featureSearchResults = new LinearLayout(context);
        featureSearchResults.setOrientation(LinearLayout.VERTICAL);
        featureSearchResults.setTag("settings.search.results");
        featureSearchResults.setVisibility(View.GONE);
        content.addView(featureSearchResults, matchWrap());
        showFeatureSearch("");
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                String query = s.toString().trim().toLowerCase(java.util.Locale.ROOT);
                renderCategoryList(query);
                showFeatureSearch(query);
            }
            @Override public void afterTextChanged(Editable s) { }
        });
    }

    private void showFeatureSearch(String query) {
        featureSearchResults.removeAllViews();
        java.util.Set<String> favorites = favoriteIds();
        boolean showingFavorites = query.isEmpty();
        featureSearchResults.setVisibility(showingFavorites && favorites.isEmpty() ? View.GONE : View.VISIBLE);
        if (showingFavorites) {
            if (favorites.isEmpty()) return;
            TextView title = text("常用设置", 13, MUTED, true);
            title.setPadding(dp(16), dp(12), dp(16), dp(3));
            featureSearchResults.addView(title, matchWrap());
            for (String id : favorites) addSearchRow(query, id, featureIndex(id), true);
            return;
        }
        for (int index = 0; index < FEATURE_SEARCH.length; index++) {
            SearchEntry entry = FEATURE_SEARCH[index];
            if (!entry.searchText().toLowerCase(java.util.Locale.ROOT).contains(query)) continue;
            addSearchRow(query, entry.id, index, favorites.contains(entry.id));
        }
    }

    private void addSearchRow(String query, String id, int index, boolean favorite) {
        SearchEntry entry = index < 0 ? null : FEATURE_SEARCH[index];
        String title = entry == null ? "设置已移除" : entry.title;
        String path = entry == null ? id : entry.path;
        LinearLayout row = new LinearLayout(context);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setTag(query.isEmpty() ? "settings.favorite.result." + id : "settings.search.result." + id);
        row.setContentDescription(title + "，" + path);
        row.setPadding(dp(16), 0, dp(5), 0);
        if (entry != null) {
            row.setFocusable(true);
            row.setOnClickListener(ignored -> openFeatureSearch(index));
        }
        TextView labels = text(title + "\n" + path, 15, TEXT, false);
        labels.setPadding(0, dp(12), 0, dp(12));
        row.addView(labels, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        TextView star = text(favorite ? "★" : "☆", 23, ACCENT, false);
        star.setGravity(Gravity.CENTER);
        star.setTag("settings.favorite.toggle." + id);
        star.setContentDescription((favorite ? "取消收藏" : "收藏") + title);
        star.setFocusable(true);
        star.setOnClickListener(ignored -> {
            toggleFavorite(id);
            showFeatureSearch(query);
        });
        row.addView(star, new LinearLayout.LayoutParams(dp(48), dp(48)));
        featureSearchResults.addView(row, matchWrap());
    }

    private static int featureIndex(String id) {
        for (int index = 0; index < FEATURE_SEARCH.length; index++) {
            if (FEATURE_SEARCH[index].id.equals(id)) return index;
        }
        return -1;
    }

    private java.util.LinkedHashSet<String> favoriteIds() {
        java.util.LinkedHashSet<String> ids = new java.util.LinkedHashSet<>();
        String saved = repository.getString(FAVORITES_KEY, "");
        for (String id : saved.split(",")) {
            if (id.matches("[a-z0-9-]{1,48}")) ids.add(id);
        }
        return ids;
    }

    private void toggleFavorite(String id) {
        java.util.LinkedHashSet<String> ids = favoriteIds();
        if (!ids.remove(id) && featureIndex(id) >= 0) ids.add(id);
        repository.putString(FAVORITES_KEY, String.join(",", ids));
        if (miuixHome != null) miuixHome.setFeatureFavorites(ids.toArray(new String[0]), this::toggleFavorite);
    }

    private void openFeatureSearch(int index) {
        if (closed || index < 0 || index >= FEATURE_SEARCH.length) return;
        SearchEntry entry = FEATURE_SEARCH[index];
        dismissChildPages();
        switch (entry.destination) {
            case AI: showAiModelSettings(); break;
            case SPEECH: showSpeechSettings(); break;
            case BACKUP: showConfigBackup(); break;
            case DEBUG_LOGS: showDebugLogs(); break;
            case INTERACTION: showAutomationSettings(); break;
            default:
                openCategory(entry.destination.category);
                if (entry.targetTag != null) focusSearchTarget(entry);
                break;
        }
    }

    /** Search can focus a prerequisite without changing the saved selection. */
    private void focusSearchTarget(SearchEntry entry) {
        clearSearchFocus();
        final Dialog dialog = categoryDialog;
        final ScrollView scroll = categoryScroll;
        if (dialog == null || scroll == null || !dialog.isShowing()) return;
        View target = scroll.findViewWithTag(entry.targetTag);
        String targetId = entry.id;
        String feature = null;
        String hint = null;
        String prerequisite = null;
        HostAdaptation.Profile profile = HostAdaptation.currentProfile();
        switch (entry.id) {
            case "video-crop":
                feature = VideoCropSettings.ENABLED;
                if (target == null || !repository.getBoolean(VideoCropSettings.ENABLED, false)) {
                    hint = target == null ? "当前版本仅显示“隐藏上下黑边”，未适配分方向裁剪。"
                            : "请先开启“隐藏上下黑边”，再选择视频裁剪设置。";
                    target = scroll.findViewWithTag("settings.toggle.隐藏上下黑边");
                    targetId = "hide-black-edges";
                }
                break;
            case "glass-theme":
            case "gravity":
                feature = "liquid_glass";
                boolean supportsGlass = LiquidGlassController.supports(profile);
                if (!supportsGlass || ("gravity".equals(entry.id) && !themeSettings().enabled)) {
                    hint = supportsGlass ? "请先在“界面主题”中选择“液态玻璃”，再开启重力感应。"
                            : "当前版本未适配液态玻璃和重力感应。";
                    target = scroll.findViewWithTag("settings.option.界面主题");
                    targetId = "glass-theme";
                }
                break;
            case "resume-playback":
                feature = "resume_playback";
                if (!FeedGestureToolsHook.supportsResumePlayback(profile))
                    hint = "当前版本未适配“" + entry.title + "”。";
                break;
            case "author-speed":
                feature = "author_speed";
                if (!AuthorSpeedRules.supports(profile)) hint = "当前版本未适配“" + entry.title + "”。";
                break;
            case "comment-ai":
            case "comment-ai-model":
            case "comment-ai-prompt":
                feature = "comment_ai";
                if (!CommentAiAnalysisHook.supportsHost(HostAdaptation.TARGET_PACKAGE, profile))
                    hint = "当前版本未适配作品 AI 解析接管。";
                break;
            case "comment-transcript":
            case "comment-search":
                feature = "comment_tools";
                boolean available = "comment-search".equals(entry.id)
                        ? com.douai.module.feature.LoadedCommentSearchHook.supportsLoadedSearch(profile)
                        : com.douai.module.feature.LoadedCommentSearchHook.supportsTranscript(profile);
                if (!available) {
                    hint = "当前版本未适配“" + entry.title + "”。其他评论工具见“长按操作”。";
                    target = scroll.findViewWithTag("settings.option.长按操作");
                    targetId = "comment-tools";
                }
                break;
            case "download-name":
                if (target != null && !repository.getBoolean("download_custom_name", false)) {
                    prerequisite = "自定义文件名";
                    targetId = "download-custom-name";
                }
                break;
            case "comment-voice-file":
                if (!repository.getBoolean("comment_voice_replace", false)) {
                    prerequisite = "替换语音文件";
                    targetId = "comment-voice-replace";
                }
                break;
            case "message-voice-file":
                if (!repository.getBoolean("dm_voice_replace", false)) {
                    prerequisite = "替换私聊语音";
                    targetId = "message-voice-replace";
                }
                break;
        }
        if (prerequisite != null) {
            target = scroll.findViewWithTag("settings.toggle." + prerequisite);
            toast("请先开启“" + prerequisite + "”，再设置" + entry.title + "。");
        }
        if (feature != null) {
            if (profile == null) toast("尚未识别抖音版本，适配状态未知。");
            else if (hint != null) toast(hint);
            else {
                String state = DouAiLog.hookState(feature);
                if ("installation_failed".equals(state)) toast("此功能的 Hook 安装失败，请查看模块应用中的扫描诊断。");
                else if (!"installed".equals(state)) toast("此功能的 Hook 安装状态尚未确认。");
            }
        }
        if (target == null && entry.destination == SearchDestination.DOWNLOAD) {
            target = scroll.findViewWithTag("settings.option.下载方式");
            targetId = "download-mode";
            toast("此设置属于官方下载；当前使用第三方下载，可在下载方式中切换。");
        }
        if (target == null) return;
        // Native switches tag their inner control; Compose rows tag the outer view.
        if (target instanceof Switch && target.getParent() instanceof View) target = (View) target.getParent();
        final View selected = target;
        final long generation = searchFocusGeneration;
        selected.setTag(com.douai.module.R.id.settings_search_target, "settings.target." + targetId);
        searchFocusHost = scroll;
        searchFocusClear = () -> { if (generation == searchFocusGeneration) clearSearchFocus(); };
        searchFocusAction = () -> {
            if (closed || generation != searchFocusGeneration || categoryDialog != dialog
                    || !dialog.isShowing() || !selected.isAttachedToWindow()) return;
            if (scroll.getHeight() == 0 || selected.getHeight() == 0) return;
            if (searchFocusLayout != null) scroll.removeOnLayoutChangeListener(searchFocusLayout);
            searchFocusLayout = null;
            scroll.removeCallbacks(searchFocusAction);
            Rect bounds = new Rect();
            selected.getDrawingRect(bounds);
            scroll.offsetDescendantRectToMyCoords(selected, bounds);
            scroll.scrollTo(0, Math.max(0, bounds.top - dp(12)));
            focusedSearchTarget = selected;
            focusedSearchForeground = selected.getForeground();
            focusedSearchActivated = selected.isActivated();
            selected.setActivated(true);
            selected.setForeground(makeRounded(Color.TRANSPARENT, ACCENT, dp(8)));
            selected.announceForAccessibility(entry.title);
            scroll.postDelayed(searchFocusClear, 1800L);
        };
        searchFocusLayout = (view, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
            if (searchFocusAction != null) scroll.post(searchFocusAction);
        };
        scroll.addOnLayoutChangeListener(searchFocusLayout);
        scroll.post(searchFocusAction);
    }

    private void clearSearchFocus() {
        searchFocusGeneration++;
        if (searchFocusHost != null) {
            if (searchFocusAction != null) searchFocusHost.removeCallbacks(searchFocusAction);
            if (searchFocusClear != null) searchFocusHost.removeCallbacks(searchFocusClear);
            if (searchFocusLayout != null) searchFocusHost.removeOnLayoutChangeListener(searchFocusLayout);
        }
        if (focusedSearchTarget != null) {
            focusedSearchTarget.setForeground(focusedSearchForeground);
            focusedSearchTarget.setActivated(focusedSearchActivated);
        }
        searchFocusHost = null;
        focusedSearchTarget = null;
        focusedSearchForeground = null;
        searchFocusAction = null;
        searchFocusClear = null;
        searchFocusLayout = null;
    }

    private void addCategoryList() {
        categoryList = new LinearLayout(context);
        categoryList.setOrientation(LinearLayout.VERTICAL);
        categoryList.setBackground(makeRounded(Color.WHITE, LINE, dp(8)));
        LinearLayout.LayoutParams listParams = matchWrap();
        listParams.topMargin = dp(14);
        content.addView(categoryList, listParams);
        if (featureSearchResults != null) {
            content.removeView(featureSearchResults);
            content.addView(featureSearchResults, matchWrap());
        }
        categoryRows.clear();
        for (Category category : Category.values()) {
            LinearLayout row = new LinearLayout(context);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(16), dp(15), dp(14), dp(15));
            row.setMinimumHeight(dp(58));
            TextView title = text(category.title, 16, TEXT, true);
            row.addView(title, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            TextView count = text(category.itemCount < 0 ? "" : category.itemCount == 0 ? "未适配" : category.itemCount + "项",
                    13, MUTED, false);
            if (category.itemCount < 0) count.setVisibility(View.GONE);
            count.setGravity(Gravity.CENTER);
            count.setPadding(dp(10), dp(4), dp(10), dp(4));
            count.setBackground(makeRounded(Color.rgb(242, 243, 247),
                    Color.rgb(242, 243, 247), dp(16)));
            row.addView(count, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            TextView arrow = text("›", 24, MUTED, false);
            arrow.setGravity(Gravity.CENTER);
            row.addView(arrow, new LinearLayout.LayoutParams(dp(32), dp(32)));
            row.setFocusable(true);
            row.setContentDescription(category.title);
            row.setTag("settings.category." + category.name());
            row.setOnClickListener(ignored -> openCategory(category));
            categoryRows.add(new CategoryRow(category, row));
        }
        renderCategoryList("");
    }

    private void renderCategoryList(String query) {
        categoryList.removeAllViews();
        if (query.isEmpty()) {
            for (CategoryRow row : categoryRows) row.view.setVisibility(View.VISIBLE);
            for (int index = 0; index < HOME_CATEGORY_ORDER.length; index++) {
                categoryList.addView(categoryRows.get(HOME_CATEGORY_ORDER[index].ordinal()).view, matchWrap());
                if (index + 1 < HOME_CATEGORY_ORDER.length) addDividerTo(categoryList);
            }
        } else {
            boolean first = true;
            for (CategoryRow row : categoryRows) {
                boolean matches = row.category.searchText().toLowerCase(java.util.Locale.ROOT).contains(query);
                row.view.setVisibility(matches ? View.VISIBLE : View.GONE);
                if (matches && !first) addDividerTo(categoryList);
                categoryList.addView(row.view, matchWrap());
                if (matches) first = false;
            }
        }
        ModuleTheme.bind(nativeHome);
    }

    private void openCategory(Category category) {
        if (closed || category == null) return;
        settings = repository.load();
        if (category == Category.ABOUT) {
            showOptionDialog(AboutDialog.create(context, miuixHome != null, this::showOptionDialog, repository));
            return;
        }
        if (category == Category.COMPONENT_HIDE) {
            if (miuixHome != null) {
                if (miuixComponentHidePage == null) {
                    miuixComponentHidePage = new MiuixComponentHidePage(context, repository);
                }
                miuixComponentHidePage.show();
                return;
            }
            if (componentHidePage != null && componentHidePage.isShowing()) return;
            componentHidePage = new ComponentHideSettingsPage(context, repository);
            componentHidePage.show();
            return;
        }
        if (categoryDialog != null && categoryDialog.isShowing()) return;
        Dialog dialog = new Dialog(context, ModuleTheme.dialogTheme(context));
        Activity owner = findOwnerActivity(context);
        if (owner == null || owner.isFinishing() || owner.isDestroyed()) return;
        dialog.setOwnerActivity(owner);
        dialog.setCanceledOnTouchOutside(true);
        HostComposeEnvironment session = miuixHome == null ? null
                : new HostComposeEnvironment(owner, dialog::dismiss);
        dialog.setOnDismissListener(ignored -> {
            if (categoryDialog == dialog) closeAutomationMessagePage();
            if (session != null) session.close();
            if (categoryDialog == dialog) {
                clearSearchFocus();
                categoryScroll = null;
                dismissOptionDialogs();
                closeDownloadDirectoryPicker();
                categoryDialog = null;
            }
        });
        ScrollView scroll = new ScrollView(context);
        scroll.setFillViewport(true);
        scroll.setClipToPadding(false);
        scroll.setBackgroundColor(Color.TRANSPARENT);
        LinearLayout categoryContent = new LinearLayout(context);
        categoryContent.setOrientation(LinearLayout.VERTICAL);
        categoryContent.setPadding(dp(12), dp(4), dp(12), dp(12));
        categoryContent.setBackgroundColor(Color.TRANSPARENT);
        feedFilterControls.clear();
        miuixRowContext = session == null ? null : session.context();
        try {
            if (category == Category.AUTO_REPLY || category == Category.AUTO_COMMENT) {
                closeAutomationMessagePage();
                automationMessagePage = new AutomationMessageSettingsPage(context, repository, miuixHome != null,
                        rowContext(), miuixHome == null ? null : miuixHome.getView().getContext(), categoryContent,
                        category == Category.AUTO_REPLY ? "reply" : "comment", this::showOptionDialog,
                        this::showAiModelSettings, () -> settings = repository.load());
            } else {
                LinearLayout oldContent = content;
                content = categoryContent;
                try { buildCategoryControls(category); } finally { content = oldContent; }
            }
        } finally {
            miuixRowContext = null;
        }
        scroll.addView(categoryContent, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        if (session != null) {
            dialog.setContentView(MiuixSettingsViews.categoryPage(
                    session, category.title, scroll, dialog::dismiss));
        } else {
            LinearLayout panel = new LinearLayout(context);
            panel.setOrientation(LinearLayout.VERTICAL);
            panel.setPadding(dp(12), 0, dp(12), dp(12));
            panel.setBackground(makeRounded(Color.rgb(245, 246, 249), LINE, dp(8)));
            panel.addView(createCategoryHeader(category), new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(58)));
            panel.addView(scroll, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
            ModuleTheme.bind(panel);
            dialog.setContentView(panel);
        }
        categoryDialog = dialog;
        categoryScroll = scroll;
        try {
            dialog.show();
            if (session != null) session.bindBackNavigation(dialog);
            Window window = dialog.getWindow();
            if (window != null) {
                window.setBackgroundDrawableResource(android.R.color.transparent);
            }
            HostDialogBounds.install(owner, dialog, false);
        } catch (RuntimeException failure) {
            closeAutomationMessagePage();
            if (session != null) session.close();
            categoryDialog = null;
            categoryScroll = null;
        }
    }

    private View createCategoryHeader(Category category) {
        LinearLayout header = new LinearLayout(context);
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView back = text("‹ 根目录", 16, Color.rgb(0, 133, 225), false);
        back.setContentDescription("返回设置分类");
        back.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        back.setOnClickListener(ignored -> {
            if (categoryDialog != null) categoryDialog.dismiss();
        });
        header.addView(back, new LinearLayout.LayoutParams(dp(72), dp(48)));
        TextView title = text(category.title, 20, TEXT, true);
        title.setGravity(Gravity.CENTER);
        title.setMaxLines(1);
        title.setAutoSizeTextTypeUniformWithConfiguration(14, 20, 1, android.util.TypedValue.COMPLEX_UNIT_SP);
        header.addView(title, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.MATCH_PARENT, 1));
        header.addView(new View(context), new LinearLayout.LayoutParams(dp(72), 1));
        return header;
    }

    private void buildCategoryControls(Category category) {
        switch (category) {
            case BASIC:
                addLocalSwitch("去除启动和闪屏广告", "", "remove_splash_ads");
                addLocalSwitch("去除更新弹窗", "", "remove_update_dialog");
                addHotUpdates();
                addLocalSwitch("去除青少年弹窗", "", "remove_teen_dialog");
                break;
            case INTERFACE:
                addThemeSettings();
                addLocalSwitch("悬浮条", "", "toolbar_enabled");
                addLocalSwitch("隐藏拍摄+号图标", "", "hide_camera_plus");
                addVideoCropSettings();
                addLocalSwitch("禁用双击点赞", "", "disable_double_tap_like");
                addLocalSwitch("不允许系统跳过已隐藏视频", "", "prevent_skip_hidden");
                addLocalSwitch("不允许中途插入视频", "", "prevent_insert_video");
                addNativeLongPressSwitch("拦截长按倍数启用场景", "block_long_press_speed");
                addNativeLongPressSwitch("拦截系统长按手势", LocalOptions.INTERCEPT_NATIVE_LONG_PRESS);
                addOption("长按事件", "", null, true, () -> showGestureSettings("长按事件", "long_press"));
                addOption("双击事件", "", null, true, () -> showGestureSettings("双击事件", "double_tap"));
                addOption("沉浸式全屏", "", null, true, this::showSystemBarSettings);
                addSwitch("首页刷新确认", "",
                        repository.getBoolean("confirm_refresh", false), true,
                        value -> repository.putBoolean("confirm_refresh", value));
                if (FeedGestureToolsHook.supportsFeedAction(HostAdaptation.currentProfile(), "recent_feed")) {
                    addLocalSwitch("刚刚刷过", "本次使用保留最近 20 条推荐视频。可添加到侧边栏，或将手势设为“上一条”。",
                            LocalOptions.RECENT_FEED);
                }
                addSidebarSettings();
                break;
            case FILTER:
                buildFeedFilters();
                break;
            case DOWNLOAD:
                buildDownloadControls();
                break;
            case AUTOPLAY:
                addDependentSwitch("自动滑动到下一个视频", "",
                        repository.getBoolean("auto_play", false),
                        value -> repository.putBoolean("auto_play", value), () -> {
                            addLocalSwitch("打开评论时,不滑动视频", "", "pause_auto_on_comments");
                            addSwitch("滑动智能判断上下", "",
                                    repository.getBoolean("smart_swipe", true), true,
                                    value -> repository.putBoolean("smart_swipe", value));
                        });
                buildPlaybackSpeedControls();
                if (FeedGestureToolsHook.supportsResumePlayback(HostAdaptation.currentProfile())) {
                    addSectionLabel("断点续播 · " + hookSummary("resume_playback"));
                    addChoiceOption("断点续播", "resume_playback_mode", new String[]{"关闭", "提示恢复", "自动恢复"},
                            new String[]{"off", "prompt", "auto"}, "off");
                } else {
                    addSectionLabel("断点续播 · " + featureSummary("resume_playback", false, "抖音 41.0.0 / 41.3.0 / 41.7.0"));
                }
                if (AuthorSpeedRules.supports(HostAdaptation.currentProfile())) {
                    addLocalSwitch("作者独立倍速", hookSummary("author_speed"), "author_speed_enabled");
                } else {
                    addSectionLabel("作者独立倍速 · " + featureSummary("author_speed", false, "抖音 41.0.0 / 41.3.0 / 41.7.0"));
                }
                addLocalSwitch("锁定最高画质", "", LocalOptions.LOCK_HIGHEST_VIDEO_QUALITY);
                addOption("互动自动化", "", null, true, this::showAutomationSettings);
                break;
            case COMMENT:
                addDependentSwitch("评论自动添加后缀", "", repository.getBoolean("comment_append_suffix", false),
                        value -> repository.putBoolean("comment_append_suffix", value),
                        () -> addEditableOption("后缀内容", "", repository.getString("comment_suffix", ""),
                                false, true, false, value -> repository.putString("comment_suffix", value)));
                addDependentSwitch("替换语音文件", "", repository.getBoolean("comment_voice_replace", false),
                        value -> repository.putBoolean("comment_voice_replace", value),
                        () -> addAudioPathOption("评论语音文件", "comment_voice_path"));
                addOption("评论转语音", "", null, true, this::showCommentSpeechSettings);
                addOption("文本转语音设置", "", null, true, this::showSpeechSettings);
                addLocalSwitch("#长按发送转语音（全局）", "", "hash_long_press_voice");
                addCommentLongPressOption();
                addDependentSwitch("彩色评论", "", repository.getBoolean("colored_comment", false),
                        value -> repository.putBoolean("colored_comment", value),
                        () -> addChoiceOption("彩色评论类型", "colored_comment_type", new String[]{"类型 0", "类型 33"},
                                new String[]{"0", "33"}, "0"));
                addCommentAiSettings();
                break;
            case STREAK:
                addDependentSwitch("自动续火花", "",
                        repository.getBoolean("streak_enabled", false), value -> {
                            repository.putBoolean("streak_enabled", value);
                            if (value) update(s -> withAutomation(s, true, null, null, null, null));
                        }, () -> {
                            java.util.function.Supplier<String> selectionPreview = () -> {
                                int count = com.douai.module.feature.ReplyPolicy.targets(
                                        repository.getString("streak_targets", "")).size();
                                return count == 0 ? "未选择" : "已选择 " + count + " 人";
                            };
                            OptionRow[] targets = new OptionRow[1];
                            targets[0] = addOption("选择用户", "", selectionPreview.get(), true,
                                    () -> showTargetSelection("选择用户", "streak_targets",
                                            () -> targets[0].setValue(selectionPreview.get())));
                            LinearLayout fixedContent = addDependentControls(
                                    repository.getString("streak_content_api", "").trim().isEmpty(),
                                    () -> addEditableOption("续火花内容", "", repository.getString("streak_content", ""),
                                            false, true, false, value -> repository.putString("streak_content", value)));
                            addLocalSwitch("续火花成功弹出Tip", "", "streak_tip");
                            addOption("续火花限制时间", "", null, true, this::showStreakWindow);
                            addEditableOption("内容Api", "",
                                    repository.getString("streak_content_api", ""), false, true, false, value -> {
                                        repository.putString("streak_content_api", value);
                                        fixedContent.setVisibility(value.trim().isEmpty() ? View.VISIBLE : View.GONE);
                                    });
                        });
                addOption("重试结果未知的续火花", "", null, true,
                        this::confirmUnknownStreakRetry);
                addOption("清空续火花记录", "", null, true, () -> {
                    repository.putString("streak_reset_token", Long.toString(System.currentTimeMillis()));
                    android.widget.Toast.makeText(context, "续火花记录已清空", android.widget.Toast.LENGTH_SHORT).show();
                });
                break;
            case MESSAGE:
                if (HostAdaptation.currentProfile() == HostAdaptation.PROFILE_417) {
                    addLocalSwitch("分享前提醒", "本次使用期间，在今天已分享过该作品的好友头像上显示“今天发过”。不影响再次分享。",
                            LocalOptions.SHARE_REMINDER);
                }
                addDependentSwitch("消息防撤回", "", repository.getBoolean("prevent_message_recall", false),
                        value -> repository.putBoolean("prevent_message_recall", value), () -> {
                            addSwitch("自己撤回的消息", "", repository.getBoolean("recall_self", true), true,
                                    value -> repository.putBoolean("recall_self", value));
                            addSwitch("对方撤回的消息", "", repository.getBoolean("recall_other", true), true,
                                    value -> repository.putBoolean("recall_other", value));
                            addColorOption();
                        });
                addDependentSwitch("替换私聊语音", "", repository.getBoolean("dm_voice_replace", false),
                        value -> repository.putBoolean("dm_voice_replace", value),
                        () -> addAudioPathOption("私聊语音文件", "dm_voice_path"));
                addLocalSwitch("自动文本转语音",
                        "", "dm_tts");
                addOption("文本转语音设置", "", null, true, this::showSpeechSettings);
                break;
            case SPOOF:
                addDependentSwitch("个人资料数量伪装", "", repository.getBoolean("spoof_profile", false),
                        value -> repository.putBoolean("spoof_profile", value), () -> {
                            addProfileCount("获赞数量", "profile_like_count");
                            addProfileCount("关注数量", "profile_following_count");
                            addProfileCount("粉丝数量", "profile_follower_count");
                            addProfileCount("互关数量", "profile_mutual_count");
                        });
                addOption("版本信息", "", null, true, this::showVersionSettings);
                break;
            case EXTENSION:
                addOption("AI 模型设置", "", null, true, this::showAiModelSettings);
                addOption("AI Skills", "", null, true, this::showAiSkillSettings);
                addOption("在线 MCP", "", null, true, this::showMcpSettings);
                addOption("子代理", "", null, true, this::showAiSubAgentSettings);
                addOption("文本转语音设置", "", null, true, this::showSpeechSettings);
                addOption("配置备份", "", null, true, this::showConfigBackup);
                addOption("配置方案", "", null, true, this::showConfigScenes);
                break;
            case ABOUT:
            case COMPONENT_HIDE:
                break;
        }
    }

    private void showLocalAnalytics() {
        LocalAnalyticsDialog page = new LocalAnalyticsDialog(context, repository, miuixHome != null,
                analyticsDiagnostics);
        showOptionDialog(page.dialog(), page::close);
    }

    private String sidebarSelectionPreview() {
        int count = SidebarSettings.selected(repository).size();
        return count == 0 ? "不显示模块入口" : "已选择 " + count + " 项";
    }

    private void showSidebarSelection(OptionRow preview) {
        java.util.List<SidebarSettings.Entry> entries = SidebarSettings.availableEntries();
        String[] labels = new String[entries.size()];
        boolean[] checked = new boolean[labels.length];
        java.util.Set<String> selected = new java.util.HashSet<>();
        for (SidebarSettings.Entry entry : SidebarSettings.selected(repository)) selected.add(entry.id);
        for (int index = 0; index < labels.length; index++) {
            SidebarSettings.Entry entry = entries.get(index);
            labels[index] = entry.title;
            checked[index] = selected.contains(entry.id);
        }
        showOptionDialog(new MiuixDialogBuilder(context, miuixHome != null).setTitle("侧边栏显示项")
                .setMultiChoiceItems(labels, checked, (ignored, which, value) -> checked[which] = value)
                .setNegativeButton("取消", null).setPositiveButton("保存", (ignored, which) -> {
                    java.util.List<String> ids = new java.util.ArrayList<>();
                    for (int index = 0; index < checked.length; index++) if (checked[index]) ids.add(entries.get(index).id);
                    repository.putString(SidebarSettings.ITEMS, SidebarSettings.serializeSelection(repository, ids));
                    preview.setValue(sidebarSelectionPreview());
                }).create());
    }

    private void showSidebarCommonSelection() {
        java.util.List<SidebarSettings.Entry> entries=SidebarSettings.commonEntries();
        if(entries.isEmpty()){toast("请先打开抖音侧边栏，再从抖音内设置选择常用功能");return;}
        String prior=repository.getString(SidebarSettings.COMMON_ITEMS,"*");
        String[] labels=new String[entries.size()];boolean[] checked=new boolean[entries.size()];
        for(int i=0;i<entries.size();i++){labels[i]=entries.get(i).title;checked[i]=SidebarSettings.commonVisible(prior,entries.get(i).id);}
        showOptionDialog(new MiuixDialogBuilder(context,miuixHome!=null).setTitle("常用功能显示项")
                .setMultiChoiceItems(labels,checked,(ignored,index,value)->checked[index]=value)
                .setNegativeButton("取消",null).setPositiveButton("保存",(ignored,which)->{
                    java.util.List<String> selected=new java.util.ArrayList<>();
                    for(int i=0;i<checked.length;i++)if(checked[i])selected.add(entries.get(i).id);
                    repository.putString(SidebarSettings.COMMON_ITEMS,SidebarSettings.serializeCommonSelection(prior,selected));
                }).create());
    }

    private void showConfigBackup() {
        ConfigTransferDialog page = new ConfigTransferDialog(context, repository, miuixHome != null,
                () -> settings = repository.load());
        showOptionDialog(page.dialog(), page::close);
    }

    private void showConfigScenes() {
        LinearLayout previous = content;
        LinearLayout panel = form();
        content = panel;
        OptionRow[] undo = new OptionRow[1];
        for (SettingsScenes.Preset preset : SettingsScenes.Preset.values()) {
            addOption(preset.title, "", null, true, () -> showScenePreview("应用" + preset.title + "方案",
                    () -> SettingsScenes.previewPreset(repository, preset), () -> undo[0].setEnabled(true)));
        }
        undo[0] = addOption("撤回上次方案", "", null, SettingsScenes.canUndo(repository),
                () -> showScenePreview("撤回上次方案", () -> SettingsScenes.previewUndo(repository),
                        () -> undo[0].setEnabled(false)));
        addSectionLabel("临时停用");
        for (SettingsScenes.Scope scope : SettingsScenes.Scope.values()) {
            OptionRow[] row = new OptionRow[1];
            row[0] = addOption(scope.title, "", sceneScopeValue(scope), true, () -> {
                boolean paused = SettingsScenes.isPaused(repository, scope);
                showScenePreview((paused ? "恢复" : "临时停用") + scope.title,
                        () -> SettingsScenes.previewPauseOrResume(repository, scope),
                        () -> row[0].setValue(sceneScopeValue(scope)));
            });
        }
        content = previous;
        showOptionDialog(new MiuixDialogBuilder(context, miuixHome != null).setTitle("配置方案")
                .setView(scrolling(panel)).setNegativeButton("返回", null).create());
    }

    private String sceneScopeValue(SettingsScenes.Scope scope) {
        return SettingsScenes.isPaused(repository, scope) ? "已停用 · 点击恢复" : "点击查看可暂停的设置";
    }

    private void showScenePreview(String title, java.util.function.Supplier<SettingsScenes.Preview> prepare,
                                  Runnable applied) {
        SettingsScenes.Preview preview;
        try {
            preview = prepare.get();
        } catch (RuntimeException failure) {
            toast(safeError(failure));
            return;
        }
        String detail = preview.changes.isEmpty() ? "没有需要修改的设置。" : preview.changes;
        if (preview.preserved > 0) detail += "\n已保留后来修改的 " + preview.preserved + " 项设置。";
        if (preview.hasChanges()) detail += "\n设置保存后由当前抖音进程应用。";
        AlertDialog.Builder builder = new MiuixDialogBuilder(context, miuixHome != null)
                .setTitle(title).setMessage(detail).setNegativeButton("返回", null);
        if (preview.hasChanges()) builder.setPositiveButton("确认", (dialog, which) ->
                java.util.concurrent.CompletableFuture.runAsync(() -> preview.apply(repository))
                        .whenComplete((ignored, failure) -> {
                            Activity owner = findOwnerActivity(context);
                            if (owner == null) return;
                            owner.runOnUiThread(() -> {
                                if (closed || owner.isDestroyed()) return;
                                if (failure != null) {
                                    Throwable cause = failure.getCause() == null ? failure : failure.getCause();
                                    toast(safeError(cause));
                                } else {
                                    settings = repository.load();
                                    applied.run();
                                    toast("设置已保存");
                                }
                            });
                        }));
        showOptionDialog(builder.create());
    }

    private void showDebugLogs() {
        DebugLogDialog page = new DebugLogDialog(context, repository, miuixHome != null);
        showOptionDialog(page.dialog(), page::close);
    }

    private void showCommentSpeechSettings() {
        LinearLayout previous = content;
        LinearLayout panel = form();
        content = panel;
        try {
            addLocalSwitch("评论自动文本转语音", "", "comment_tts");
        } finally { content = previous; }
        showOptionDialog(new MiuixDialogBuilder(context, miuixHome != null).setTitle("评论转语音")
                .setView(scrolling(panel)).setPositiveButton("完成", null).create());
    }

    private void buildDownloadControls() {
        ToggleControl master = addSwitch("启用下载菜单", "",
                settings.downloadEnabled, true, false, value -> update(s -> copy(s, value, null)));
        LinearLayout selectedControls = new LinearLayout(context);
        selectedControls.setOrientation(LinearLayout.VERTICAL);
        Context composeContext = miuixRowContext;
        Runnable refresh = () -> {
            LinearLayout previous = content;
            Context previousRowContext = miuixRowContext;
            content = selectedControls;
            miuixRowContext = composeContext;
            selectedControls.removeAllViews();
            try {
                if (ThirdPartyDownloadSettings.THIRD_PARTY.equals(repository.getString(
                        ThirdPartyDownloadSettings.METHOD, ConfigurationCatalog.DOWNLOAD_METHOD_DEFAULT))) {
                    buildThirdPartyDownloadControls(master);
                } else {
                    buildOfficialDownloadControls(master);
                }
            } finally {
                content = previous;
                miuixRowContext = previousRowContext;
            }
        };
        addChoiceOption("下载方式", ThirdPartyDownloadSettings.METHOD,
                new String[]{"官方下载", "第三方下载"},
                new String[]{"official", ThirdPartyDownloadSettings.THIRD_PARTY}, "official", refresh);
        OptionRow[] directory = new OptionRow[1];
        directory[0] = addOption("保存位置", "", HostDownloadDirectoryPicker.displayName(
                repository.getString(HostDownloadDirectoryPicker.SETTINGS_KEY, "")), true,
                () -> showDownloadDirectory(directory[0]));
        content.addView(selectedControls, matchWrap());
        refresh.run();
    }

    private void showDownloadDirectory(OptionRow row) {
        showOptionDialog(new MiuixDialogBuilder(context, miuixHome != null).setTitle("保存位置")
                .setItems(new String[]{"选择文件夹", "恢复默认位置"}, (dialog, which) -> {
                    if (which == 1) {
                        repository.putString(HostDownloadDirectoryPicker.SETTINGS_KEY, "");
                        row.setValue("默认位置");
                        return;
                    }
                    closeDownloadDirectoryPicker();
                    String configured = repository.getString(HostDownloadDirectoryPicker.SETTINGS_KEY, "");
                    downloadDirectoryPicker = HostDownloadDirectoryPicker.launch(findOwnerActivity(context),
                            configured.isEmpty() ? null : android.net.Uri.parse(configured), uri -> {
                                downloadDirectoryPicker = null;
                                if (uri == null) return;
                                repository.putString(HostDownloadDirectoryPicker.SETTINGS_KEY, uri.toString());
                                row.setValue(HostDownloadDirectoryPicker.displayName(uri.toString()));
                            }, this::toast);
                    if (downloadDirectoryPicker == null) toast("无法打开系统文件夹选择器");
                }).setNegativeButton("取消", null).create());
    }

    private void closeDownloadDirectoryPicker() {
        if (downloadDirectoryPicker != null) downloadDirectoryPicker.close();
        downloadDirectoryPicker = null;
    }

    private void buildOfficialDownloadControls(ToggleControl master) {
        addSwitch("直接保存全部媒体", "",
                repository.getBoolean(LocalOptions.OFFICIAL_DOWNLOAD_DIRECT, false), true, value -> {
                    if (value) master.setChecked(true);
                    repository.putBoolean(LocalOptions.OFFICIAL_DOWNLOAD_DIRECT, value);
                });
        addDependentSwitch("自定义文件名", "",
                repository.getBoolean("download_custom_name", false), value -> {
                    if (value) master.setChecked(true);
                    repository.putBoolean("download_custom_name", value);
                }, () -> addEditableOption("文件名模板", "",
                        repository.getString("download_name_template", ConfigurationCatalog.DOWNLOAD_NAME_DEFAULT),
                        false, true, false, value -> repository.putString("download_name_template", value)));
        addSwitch("去除下载限制", "",
                repository.getBoolean("remove_download_limits", false), true, value -> {
                    if (value) master.setChecked(true);
                    repository.putBoolean("remove_download_limits", value);
                });
        addSwitch("无水印下载图集或者视频",
                "",
                settings.removeWatermark, true, value -> update(s -> copy(s, null, value)));
    }

    private void buildThirdPartyDownloadControls(ToggleControl master) {
        addSwitch("直接保存全部媒体", "",
                repository.getBoolean(ThirdPartyDownloadSettings.DIRECT, false), true, value -> {
                    if (value) master.setChecked(true);
                    repository.putBoolean(ThirdPartyDownloadSettings.DIRECT, value);
                });
        ThirdPartyDownloadEditor editor = new ThirdPartyDownloadEditor(
                rowContext() == null ? context : rowContext(), repository,
                miuixHome != null, this::showOptionDialog);
        OptionRow[] request = new OptionRow[1];
        OptionRow[] parameters = new OptionRow[1];
        Runnable requestChanged = () -> {
            request[0].setValue(editor.valuePreview(ThirdPartyDownloadSettings.GET_TEMPLATE,
                    ThirdPartyDownloadSettings.DEFAULT_GET_TEMPLATE, false));
            parameters[0].setValue(editor.parametersPreview());
        };
        request[0] = addOption("GET 请求", "", editor.valuePreview(ThirdPartyDownloadSettings.GET_TEMPLATE,
                ThirdPartyDownloadSettings.DEFAULT_GET_TEMPLATE, false), true,
                () -> editor.editValue("GET 请求", ThirdPartyDownloadSettings.GET_TEMPLATE,
                        ThirdPartyDownloadSettings.DEFAULT_GET_TEMPLATE, false, requestChanged));
        parameters[0] = addOption("请求参数", "", editor.parametersPreview(), true,
                () -> editor.editParameters(requestChanged));
        LinearLayout signatureControls = new LinearLayout(context);
        signatureControls.setOrientation(LinearLayout.VERTICAL);
        Context composeContext = miuixRowContext;
        Runnable refreshSignature = () -> {
            LinearLayout previous = content;
            Context previousRowContext = miuixRowContext;
            content = signatureControls;
            miuixRowContext = composeContext;
            signatureControls.removeAllViews();
            try {
                if (ThirdPartyDownloadSettings.SIGNATURE_MD5.equals(editor.signatureMode())) {
                    addThirdPartyValue(editor, "签名密钥", ThirdPartyDownloadSettings.APP_SECRET, "", true);
                    addThirdPartyValue(editor, "签名请求头", ThirdPartyDownloadSettings.SIGNATURE_HEADER, "Sign", false);
                }
            } finally {
                content = previous;
                miuixRowContext = previousRowContext;
            }
        };
        OptionRow[] signature = new OptionRow[1];
        signature[0] = addOption("签名方式", "", editor.signaturePreview(), true,
                () -> editor.chooseSignature(() -> {
                    signature[0].setValue(editor.signaturePreview());
                    requestChanged.run();
                    refreshSignature.run();
                }));
        content.addView(signatureControls, matchWrap());
        refreshSignature.run();
        addThirdPartyValue(editor, "请求头", ThirdPartyDownloadSettings.HEADERS, "{}", false);
        OptionRow[] sample = new OptionRow[1];
        sample[0] = addOption("响应样本", "", editor.samplePreview(), true,
                () -> editor.editSample(() -> sample[0].setValue(editor.samplePreview())));
        OptionRow[] fields = new OptionRow[1];
        fields[0] = addOption("下载字段", "", editor.fieldsPreview(false), true,
                () -> editor.chooseDownloadFields(() -> fields[0].setValue(editor.fieldsPreview(false))));
        OptionRow[] names = new OptionRow[1];
        names[0] = addOption("文件命名字段", "", editor.fieldsPreview(true), true,
                () -> editor.chooseNamingFields(() -> names[0].setValue(editor.fieldsPreview(true))));
        addOption("测试 GET", "", null, true,
                () -> editor.testGet(() -> sample[0].setValue(editor.samplePreview())));
    }

    private void addThirdPartyValue(ThirdPartyDownloadEditor editor, String title,
                                    String key, String fallback, boolean secret) {
        OptionRow[] preview = new OptionRow[1];
        preview[0] = addOption(title, "", editor.valuePreview(key, fallback, secret), true,
                () -> editor.editValue(title, key, fallback, secret,
                        () -> preview[0].setValue(editor.valuePreview(key, fallback, secret))));
    }

    private void buildFeedFilters() {
        addDependentSwitch("过滤总开关", "", settings.feedFilterEnabled, value -> {
            update(s -> withFeedEnabled(s, value));
            setFeedFilterControlsEnabled(value);
        }, () -> {
            addSwitch("整页筛空时保留原列表", "",
                    repository.getBoolean("filter_interrupt", true), settings.feedFilterEnabled, true,
                    value -> repository.putBoolean("filter_interrupt", value));
            if (HostAdaptation.is413Or417()) {
                addSwitch("误筛找回", "在筛选预览中查看本次被筛掉的最近 20 条普通视频。关闭后清空。",
                        repository.getBoolean(LocalOptions.FILTER_RECOVERY, false), settings.feedFilterEnabled, true,
                        value -> repository.putBoolean(LocalOptions.FILTER_RECOVERY, value));
            }
            if (reading41()) {
                addSwitch("减少已看作品", "", repository.getBoolean("hide_seen_works", false),
                        settings.feedFilterEnabled, true, value -> repository.putBoolean("hide_seen_works", value));
                addSwitch("作者和配乐临时过滤", "", repository.getBoolean("temporary_feed_rules_enabled", false),
                        settings.feedFilterEnabled, true, value -> repository.putBoolean("temporary_feed_rules_enabled", value));
                OptionRow[] days = new OptionRow[1];
                days[0] = addOption("已看记录保留天数", "", repository.getString("seen_work_days", "3") + " 天", true, () ->
                        new MiuixDialogBuilder(context, true).setTitle("已看记录保留天数")
                                .setItems(new String[]{"1 天", "3 天", "7 天"}, (dialog, which) -> {
                                    String value = new String[]{"1","3","7"}[which];
                                    repository.putString("seen_work_days", value);
                                    days[0].setValue(value + " 天");
                                }).setNegativeButton("取消", null).show());
            }
            addSwitch("去广告开关", "", settings.hideAds, settings.feedFilterEnabled,
                    true, value -> update(s -> withFilter(s, value, Filter.AD)));
            addSwitch("去直播开关", "", settings.hideLives, settings.feedFilterEnabled,
                    true, value -> update(s -> withFilter(s, value, Filter.LIVE)));
            addSwitch("去推荐卡片开关", "", settings.hideRecommendationCards,
                    settings.feedFilterEnabled, true, value -> update(s -> withFilter(s, value, Filter.CARD)));
            addSwitch("去推荐商家开关", "", settings.hideRecommendationMerchants,
                    settings.feedFilterEnabled, true,
                    value -> update(s -> withRecommendationMerchants(s, value)));
            addSwitch("去商品/购物卡片开关", "",
                    repository.getBoolean("hide_product_cards", false), settings.feedFilterEnabled, true,
                    value -> repository.putBoolean("hide_product_cards", value));
            addSwitch("去热点榜单卡开关", "",
                    repository.getBoolean("hide_hotspot_rank_cards", false), settings.feedFilterEnabled, true,
                    value -> repository.putBoolean("hide_hotspot_rank_cards", value));
            addSwitch("去小游戏开关", "",
                    repository.getBoolean("hide_mini_games", false), settings.feedFilterEnabled, true,
                    value -> repository.putBoolean("hide_mini_games", value));
            addDependentSwitch("去长视频开关", "",
                    repository.getBoolean("hide_long_videos", false), settings.feedFilterEnabled, true,
                    value -> repository.putBoolean("hide_long_videos", value),
                    () -> addEditableOption("最长时长（秒）", "",
                            repository.getString("maximum_duration_seconds", "120"), true,
                            settings.feedFilterEnabled, true,
                            value -> repository.putString("maximum_duration_seconds", value)));
            LinearLayout[] grace = new LinearLayout[1];
            addEditableOption("最低点赞数（0不限制）", "", settings.minimumLikesEnabled
                            ? Integer.toString(settings.minimumLikeCount) : "0",
                    true, settings.feedFilterEnabled, true, value -> {
                        int count = parseNonNegative(value);
                        update(s -> withLikes(withFilter(s, count > 0, Filter.LIKES), count));
                        if (grace[0] != null) grace[0].setVisibility(count > 0 ? View.VISIBLE : View.GONE);
                    });
            if (HostAdaptation.is413Or417()) {
                grace[0] = addDependentControls(settings.minimumLikesEnabled && settings.minimumLikeCount > 0,
                        () -> addChoiceOption("新作品点赞宽限", LocalOptions.MINIMUM_LIKES_GRACE_HOURS,
                                new String[]{"关闭", "发布后 6 小时", "发布后 24 小时"}, new String[]{"0", "6", "24"}, "0"));
            }
            addSwitch("去图集开关", "", settings.hideImagePosts,
                    settings.feedFilterEnabled, true,
                    value -> update(s -> withFilter(s, value, Filter.IMAGE)));
            addEditableOption("屏蔽关键词", "",
                    settings.keyword, false, settings.feedFilterEnabled, true,
                    value -> update(s -> withKeyword(withFilter(s, !value.trim().isEmpty(), Filter.KEYWORD), value)));
            addDependentSwitch("过滤短视频", "", settings.minimumDurationEnabled,
                    settings.feedFilterEnabled, true,
                    value -> update(s -> withFilter(s, value, Filter.DURATION)),
                    () -> addEditableOption("最短时长（秒）", "", Integer.toString(settings.minimumDurationSeconds),
                            true, settings.feedFilterEnabled, true,
                            value -> update(s -> withDuration(s, parseNonNegative(value)))));
        });
        setFeedFilterControlsEnabled(settings.feedFilterEnabled);
        addOption("筛选预览", "查看本次打开抖音后主推荐列表命中的过滤规则。", null, true,
                this::showFeedFilterPreview);
        if (reading41()) addOption("清空已看记录", "", null, true, () ->
                new MiuixDialogBuilder(context, true).setTitle("清空当前账号已看记录？")
                        .setMessage("书签和本地分析数据会保留。")
                        .setNegativeButton("取消", null).setPositiveButton("清空", (dialog, which) ->
                                com.douai.module.feature.SeenWorkHook.clearCurrentAccount(context,
                                        ok -> android.widget.Toast.makeText(context, ok ? "已清空" : "未能清空，请确认账号并重试", android.widget.Toast.LENGTH_SHORT).show())).show());
    }

    private void showFeedFilterPreview() {
        NativeFollowLists.currentAccountUid();
        long accountEpoch = FollowListSnapshot.current().accountEpoch;
        List<FeedFilterPreview.Batch> batches = FeedFilterPreview.recentBatches();
        LinearLayout panel = form();
        TextView note = text("主推荐列表最近命中的规则和条目数。", 13, MUTED, false);
        panel.addView(note, matchWrap());
        if (batches.isEmpty()) {
            panel.addView(text("暂无命中记录", 15, TEXT, false), matchWrap());
        }
        for (FeedFilterPreview.Batch batch : batches) {
            String result = batch.retainedByEmptyGuard ? "整页筛空后保留" : "已从推荐列表过滤";
            TextView title = text(result, 15, TEXT, true);
            title.setPadding(0, dp(14), 0, dp(4));
            panel.addView(title, matchWrap());
            for (java.util.Map.Entry<FeedFilterPolicy.Reason, Integer> match : batch.ruleMatches.entrySet()) {
                panel.addView(text(feedFilterReasonLabel(match.getKey()) + " · " + match.getValue() + " 条",
                        14, MUTED, false), matchWrap());
            }
        }
        AlertDialog.Builder preview = new MiuixDialogBuilder(context, miuixHome != null).setTitle("筛选预览")
                .setView(scrolling(panel)).setNegativeButton("返回", null);
        if (HostAdaptation.is413Or417() && settings.feedFilterEnabled
                && repository.getBoolean(LocalOptions.FILTER_RECOVERY, false)) {
            preview.setNeutralButton("最近被筛掉", (d, w) -> {
                if (accountEpoch == FollowListSnapshot.current().accountEpoch)
                    FilteredWorks.show(findOwnerActivity(context), ModuleSettingsScreen::feedFilterReasonLabel);
            });
        }
        AlertDialog dialog = preview.create();
        AutoCloseable accountListener = NativeFollowLists.listen(() -> {
            if (FollowListSnapshot.current().accountEpoch != accountEpoch) dialog.dismiss();
        });
        showOptionDialog(dialog, () -> {
            try {
                accountListener.close();
            } catch (Exception failure) {
                DouAiLog.failure("feed_filter", "preview_close", failure);
            }
        });
    }

    private static String feedFilterReasonLabel(FeedFilterPolicy.Reason reason) {
        switch (reason) {
            case ADVERTISEMENT: return "广告";
            case LIVE: return "直播";
            case IMAGE_POST: return "图集";
            case RECOMMENDATION_CARD: return "推荐卡片";
            case RECOMMENDATION_MERCHANT: return "推荐商家";
            case KEYWORD: return "屏蔽关键词";
            case MINIMUM_DURATION: return "过短视频";
            case MINIMUM_LIKES: return "低于最低点赞数";
            case PRODUCT_CARD: return "商品或购物卡片";
            case HOTSPOT_RANK_CARD: return "热点榜单";
            case MINI_GAME: return "小游戏";
            case LONG_VIDEO: return "长视频";
            default: return "其他过滤规则";
        }
    }

    private void showProfileSelection(String title, java.util.Map<String, ProfileListEntry> available,
                                      java.util.Set<String> selected, java.util.function.Consumer<java.util.Set<String>> saved) {
        java.util.Map<String, ProfileListEntry> entries = new java.util.LinkedHashMap<>(available);
        for (String uid : selected) if (!entries.containsKey(uid)) {
            entries.put(uid, "选择群成员".equals(title) && !uid.matches("[1-9][0-9]{0,19}")
                    ? ProfileListEntry.named(uid) : NativeFollowLists.findMember(uid));
        }
        MemberListView list = new MemberListView(miuixHome != null ? rowContext() : context, miuixHome != null,
                new ArrayList<>(entries.values()), selected, true, true);
        MiuixDialogBuilder builder = new MiuixDialogBuilder(context, miuixHome != null);
        builder.setTitle(title).setCustomTitle(list.createTitleView(title)).setView(list).setNegativeButton("取消", null)
                .setNeutralButton("刷新", null).setPositiveButton("保存", (dialog, which) -> saved.accept(list.selected()));
        AlertDialog picker = builder.create();
        showOptionDialog(picker, list::close);
        if (picker.isShowing()) list.bindRefreshButton(picker.getButton(AlertDialog.BUTTON_NEUTRAL));
    }

    private void addUnavailable(String detail) {
        TextView notice = text(detail, 14, MUTED, false);
        notice.setPadding(dp(8), dp(18), dp(8), dp(18));
        content.addView(notice, matchWrap());
    }

    private void addUnavailableSwitch(String title, String summary) {
        addSwitch(title, summary, false, false, value -> { });
    }

    private String hookSummary(String feature) {
        switch (DouAiLog.hookState(feature)) {
            case "installed": return "已接入，使用效果待验证。";
            case "installation_failed": return "接入失败，请查看模块应用中的扫描诊断。";
            default: return "接入状态尚未确认。";
        }
    }

    private String featureSummary(String feature, boolean supported, String supportedVersions) {
        if (HostAdaptation.currentProfile() == null) return "等待识别抖音版本。";
        return supported ? hookSummary(feature) : "当前版本未适配。支持" + supportedVersions + "。";
    }

    private void addSidebarSettings() {
        HostAdaptation.Profile profile = HostAdaptation.currentProfile();
        boolean supported = HomeSidebarGestureHook.supports(profile) && HomeSidebarModuleHook.supports(profile);
        String summary = featureSummary("home_sidebar", supported, "抖音 41.0.0、41.3.0 和 41.7.0");
        boolean enabled = repository.getBoolean(SidebarSettings.ENABLED, false);
        if (profile != null && !supported) {
            addSwitch("首页右滑打开侧边栏", summary, enabled, false, value -> { });
            return;
        }
        addDependentSwitch("首页右滑打开侧边栏", profile == null ? "" : summary, enabled,
                value -> repository.putBoolean(SidebarSettings.ENABLED, value), () -> {
                    addDependentSwitch("侧边栏显示项", "", repository.getBoolean(SidebarSettings.ITEMS_ENABLED, true),
                            value -> repository.putBoolean(SidebarSettings.ITEMS_ENABLED, value), () -> {
                                OptionRow[] sidebarItems = new OptionRow[1];
                                sidebarItems[0] = addOption("选择模块显示项", "", sidebarSelectionPreview(), true,
                                        () -> showSidebarSelection(sidebarItems[0]));
                                addDependentSwitch("保留常用功能", "", repository.getBoolean(SidebarSettings.KEEP_COMMON, false),
                                        value -> repository.putBoolean(SidebarSettings.KEEP_COMMON, value),
                                        () -> addOption("常用功能显示项", "", null, true, this::showSidebarCommonSelection));
                            });
                });
    }

    private void addThemeSettings() {
        LiquidGlassSettings theme = themeSettings();
        HostAdaptation.Profile profile = HostAdaptation.currentProfile();
        boolean supported = LiquidGlassController.supports(profile);
        boolean themeCanApply = profile == null || supported;
        String[] labels = {"原版", "液态玻璃"};
        String[] values = {LiquidGlassSettings.ORIGINAL, LiquidGlassSettings.LIQUID_GLASS};
        ToggleControl[] gravity = new ToggleControl[1];
        ToggleControl[] hideLabels = new ToggleControl[1];
        OptionRow[] icons = new OptionRow[1];
        OptionRow[] choice = new OptionRow[1];
        choice[0] = addOption("界面主题", featureSummary("liquid_glass", supported, "抖音 41.0.0、41.3.0 和 41.7.0"),
                labels[theme.enabled ? 1 : 0], true, () ->
                showOptionDialog(new MiuixDialogBuilder(context, miuixHome != null).setTitle("界面主题")
                        .setSingleChoiceItems(themeCanApply ? labels : new String[]{labels[0]},
                                themeCanApply && themeSettings().enabled ? 1 : themeSettings().enabled ? -1 : 0,
                                (dialog, which) -> {
                            repository.putString(LiquidGlassSettings.STYLE, values[which]);
                            choice[0].setValue(labels[which]);
                            gravity[0].setEnabled(which == 1);
                            hideLabels[0].setEnabled(which == 1);
                            icons[0].setEnabled(which == 1);
                            dialog.dismiss();
                        }).setNegativeButton("取消", null).create()));
        gravity[0] = addSwitch("重力感应", "", theme.gravity, theme.enabled && themeCanApply, false, value -> {
            if (themeCanApply && themeSettings().enabled) repository.putBoolean(LiquidGlassSettings.GRAVITY, value);
        });
        boolean hidden;
        try { hidden=repository.getBoolean(HomeUiCustomizationSettings.HIDE_LABELS,false); }
        catch (ClassCastException ignored) { hidden=false; }
        hideLabels[0]=addSwitch("隐藏导航文字", "无图标的位置保留文字", hidden, theme.enabled && themeCanApply, false, value -> {
            if (themeCanApply && themeSettings().enabled) repository.putBoolean(HomeUiCustomizationSettings.HIDE_LABELS, value);
        });
        icons[0]=addOption("首页图标", "", "SVG / WebP · 单项导入与恢复",theme.enabled,()->{
            if(!themeCanApply || !themeSettings().enabled)return;
            if(homeIconSettingsPage!=null)homeIconSettingsPage.close();
            HomeIconSettingsDialog page=new HomeIconSettingsDialog(context,repository,miuixHome!=null,this::showOptionDialog);
            homeIconSettingsPage=page;
            showOptionDialog(page.dialog(),()->{page.close();if(homeIconSettingsPage==page)homeIconSettingsPage=null;});
        });
        icons[0].setEnabled(theme.enabled && themeCanApply);
    }

    private LiquidGlassSettings themeSettings() {
        String style;
        boolean gravity;
        try { style = repository.getString(LiquidGlassSettings.STYLE, LiquidGlassSettings.ORIGINAL); }
        catch (ClassCastException ignored) { style = LiquidGlassSettings.ORIGINAL; }
        try { gravity = repository.getBoolean(LiquidGlassSettings.GRAVITY, true); }
        catch (ClassCastException ignored) { gravity = false; }
        return LiquidGlassSettings.read(new LocalOptions(java.util.Map.of(
                LiquidGlassSettings.STYLE, style, LiquidGlassSettings.GRAVITY, gravity)));
    }

    private void addHotUpdates() {
        OptionRow[] row = new OptionRow[1];
        row[0] = addOption("热更新", "查看推送明细，按功能或版本选择接收", HotUpdateSettingsDialog.summary(repository),
                true, () -> HotUpdateSettingsDialog.show(context, repository, miuixHome != null,
                        this::showOptionDialog, row[0]::setValue));
    }

    private void addLocalSwitch(String title, String summary, String key) {
        addSwitch(title, summary, repository.getBoolean(key, false), true,
                value -> repository.putBoolean(key, value));
    }

    private void addVideoCropSettings() {
        HostAdaptation.Profile profile = HostAdaptation.currentProfile();
        if (profile != HostAdaptation.PROFILE_410 && !HostAdaptation.is413Or417(profile)) {
            addLocalSwitch("隐藏上下黑边", "", VideoCropSettings.ENABLED);
            return;
        }
        addDependentSwitch("隐藏上下黑边", "", repository.getBoolean(VideoCropSettings.ENABLED, false),
                value -> repository.putBoolean(VideoCropSettings.ENABLED, value),
                () -> addOption("视频裁剪设置", "", null, true, this::showVideoCropSettings));
    }

    private void showVideoCropSettings() {
        LinearLayout previous = content;
        LinearLayout panel = form();
        content = panel;
        try {
            content.addView(text("按原视频宽高区分方向，方形归入竖屏。百分比为单侧裁剪量，选“不裁剪”可关闭该方向的画面裁剪。", 13, MUTED, false),
                    matchWrap());
            addCropDirection("竖屏视频", VideoCropSettings.PORTRAIT_MODE);
            addCropDirection("横屏视频", VideoCropSettings.LANDSCAPE_MODE);
        } finally {
            content = previous;
        }
        showOptionDialog(new MiuixDialogBuilder(context, miuixHome != null).setTitle("视频裁剪设置")
                .setView(scrolling(panel)).setNegativeButton("返回", null).create());
    }

    private void addCropDirection(String title, String key) {
        String[] modes = {VideoCropSettings.Mode.OFF.id, VideoCropSettings.Mode.AUTO.id,
                VideoCropSettings.Mode.CROP_10.id, VideoCropSettings.Mode.CROP_12_5.id};
        addChoiceOption(title, key, new String[]{"不裁剪", "自适应", "10%", "12.5%"}, modes, VideoCropSettings.Mode.AUTO.id,
                null, value -> VideoCropSettings.Mode.read(value).id);
    }

    private void addDependentSwitch(String title, String summary, boolean checked,
                                    ValueListener listener, Runnable children) {
        addDependentSwitch(title, summary, checked, true, false, listener, children);
    }

    private void addDependentSwitch(String title, String summary, boolean checked,
                                    boolean enabled, boolean feedControl,
                                    ValueListener listener, Runnable children) {
        LinearLayout[] controls = new LinearLayout[1];
        addSwitch(title, summary, checked, enabled, feedControl, value -> {
            listener.onValue(value);
            if (controls[0] != null) controls[0].setVisibility(value ? View.VISIBLE : View.GONE);
        });
        controls[0] = addDependentControls(checked, children);
    }

    private LinearLayout addDependentControls(boolean visible, Runnable children) {
        LinearLayout previous = content;
        LinearLayout controls = new LinearLayout(context);
        controls.setOrientation(LinearLayout.VERTICAL);
        content = controls;
        try { children.run(); }
        finally { content = previous; }
        controls.setVisibility(visible ? View.VISIBLE : View.GONE);
        previous.addView(controls, matchWrap());
        return controls;
    }

    private void buildPlaybackSpeedControls() {
        ToggleControl[] automatic = new ToggleControl[1];
        Runnable refresh = () -> {
            boolean moduleOnly = repository.getBoolean(LocalOptions.MODULE_ONLY_SPEED, false);
            automatic[0].setEnabled(!moduleOnly);
            automatic[0].setSummary(moduleOnly ? "仅模块模式优先" : "");
        };
        addSwitch("仅模块控制倍速", "",
                repository.getBoolean(LocalOptions.MODULE_ONLY_SPEED, false), true, value -> {
                    repository.putBoolean(LocalOptions.MODULE_ONLY_SPEED, value);
                    refresh.run();
                });
        automatic[0] = addSwitch("自动倍速播放", "", repository.getBoolean("auto_speed", false), true,
                false, value -> {
                    if (!repository.getBoolean(LocalOptions.MODULE_ONLY_SPEED, false)) {
                        repository.putBoolean("auto_speed", value);
                    }
                });
        addChoiceOption("倍速数值", ConfigurationCatalog.PLAYBACK_SPEED, PlaybackSpeedPresets.labels(),
                PlaybackSpeedPresets.values(), PlaybackSpeedPresets.DEFAULT, null,
                ModuleSettingsScreen::effectivePlaybackSpeed);
        refresh.run();
    }

    private void addNativeLongPressSwitch(String title, String key) {
        boolean moduleOnly = repository.getBoolean(LocalOptions.MODULE_ONLY_SPEED, false);
        addSwitch(title, moduleOnly ? "由仅模块控制倍速启用" : "",
                moduleOnly || repository.getBoolean(key, false), !moduleOnly,
                value -> {
                    if (!repository.getBoolean(LocalOptions.MODULE_ONLY_SPEED, false)) repository.putBoolean(key, value);
                });
    }

    private void addProfileCount(String title, String key) {
        addEditableOption(title, "", repository.getString(key, ""),
                true, true, false, value -> repository.putString(key, value));
    }

    private void addColorOption() {
        String value = repository.getString("recall_background", "#2051BA55");
        OptionRow[] colorRow = new OptionRow[1];
        OptionRow row = addOption("撤回的背景色", "", null, true, () -> {
            LinearLayout form = form();
            LinearLayout colors = new LinearLayout(context);
            for (String color : new String[]{"#2051BA55", "#2066A3FF", "#20F6C344", "#20F06A7D", "#00000000"}) {
                View swatch = new View(context);
                swatch.setBackground(makeCircle(Color.parseColor(color)));
                ModuleTheme.preserveColors(swatch);
                swatch.setContentDescription(color);
                swatch.setTooltipText(color);
                LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, dp(40), 1);
                params.rightMargin = colors.getChildCount() < 4 ? dp(8) : 0;
                colors.addView(swatch, params);
            }
            form.addView(colors, matchWrap());
            EditText input = formInput(form, "颜色值", repository.getString("recall_background", "#2051BA55"), false);
            for (int index = 0; index < colors.getChildCount(); index++) {
                View swatch = colors.getChildAt(index);
                String color = swatch.getContentDescription().toString();
                swatch.setOnClickListener(ignored -> input.setText(color));
            }
            AlertDialog editor = new MiuixDialogBuilder(context, miuixHome != null).setTitle("撤回的背景色").setView(form)
                    .setNegativeButton("取消", null).setPositiveButton("保存", null).create();
            showOptionDialog(editor);
            editor.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(ignored -> {
                if (closed || !editor.isShowing()) return;
                String candidate = input.getText().toString().trim();
                try {
                    int color = Color.parseColor(candidate);
                    repository.putString("recall_background", candidate);
                    colorRow[0].setColor(color);
                    editor.dismiss();
                } catch (IllegalArgumentException failure) {
                    input.setError("颜色值无效");
                }
            });
        });
        colorRow[0] = row;
        try { row.setColor(Color.parseColor(value)); }
        catch (IllegalArgumentException ignored) { row.setColor(Color.parseColor("#2051BA55")); }
    }

    private void addCommentLongPressOption() {
        if (com.douai.module.feature.LoadedCommentSearchHook.supportsTranscript(HostAdaptation.currentProfile())) {
            addLocalSwitch("查看和复制语音转写", "", "comment_transcript_enabled");
        }
        if (com.douai.module.feature.LoadedCommentSearchHook.supportsLoadedSearch(HostAdaptation.currentProfile())) {
            addLocalSwitch("在已加载评论中查找", reading41() ? "" : "适用于原生和 KMP 评论面板",
                    "loaded_comment_search_enabled");
        }
        String[] labels = {"复制评论", "保存评论图片", "复制源数据"};
        String[] keys = {"copy_comment_text", "comment_media_tools", "copy_source_data"};
        java.util.function.Supplier<String> selection = () -> {
            List<String> selected = new ArrayList<>();
            for (int index = 0; index < keys.length; index++) {
                if (repository.getBoolean(keys[index], false)) selected.add(labels[index]);
            }
            return selected.isEmpty() ? "未启用" : String.join("、", selected);
        };
        OptionRow[] row = new OptionRow[1];
        row[0] = addOption("长按操作", "", selection.get(), true, () -> {
            boolean[] enabled = new boolean[keys.length];
            for (int index = 0; index < keys.length; index++) {
                enabled[index] = repository.getBoolean(keys[index], false);
            }
            AlertDialog choices = new MiuixDialogBuilder(context, miuixHome != null).setTitle("长按操作")
                    .setMultiChoiceItems(labels, enabled, (dialog, which, value) -> {
                        enabled[which] = value;
                    })
                    .setNegativeButton("取消", null)
                    .setPositiveButton("保存", (dialog, which) -> {
                        if (closed || !((Dialog) dialog).isShowing()) return;
                        for (int index = 0; index < keys.length; index++) repository.putBoolean(keys[index], enabled[index]);
                    }).create();
            showOptionDialog(choices, () -> row[0].setValue(selection.get()));
        });
    }

    private void addUnavailableOption(String title, String summary) {
        View row = addOption(title, summary, null, false, () -> { }).view;
        row.setAlpha(0.65f);
        row.setContentDescription(title + "（未适配）");
    }

    private void addCommentAiSettings() {
        HostAdaptation.Profile profile = HostAdaptation.currentProfile();
        boolean commentSupported = CommentAiAnalysisHook.supportsHost(HostAdaptation.TARGET_PACKAGE, profile);
        String commentSummary = featureSummary("comment_ai", commentSupported, "抖音 41.0.0、41.7.0");
        AiModelSettings models = aiSettings();
        addSectionLabel("作品 AI 解析 · " + commentSummary);
        addSwitch("接管评论 AI 解析", "", repository.getBoolean(CommentAiSettings.TAKEOVER, false),
                commentSupported, value -> {
                    if (commentSupported) repository.putBoolean(CommentAiSettings.TAKEOVER, value);
                });
        addCommentModel("评论解析模型", CommentAiSettings.MODEL_ID, models, commentSupported);
        addAiTaskPrompt("作品解析提示词", CommentAiSettings.PROMPT, commentSupported);
        addSectionLabel("评论总结与提问");
        addCommentModel("评论总结与提问模型", LoadedCommentAiSettings.MODEL_ID, models, true);
        addAiTaskPrompt("评论总结提示词", LoadedCommentAiSettings.SUMMARY_PROMPT, true);
        addAiTaskPrompt("评论提问提示词", LoadedCommentAiSettings.QUESTION_PROMPT, true);
    }

    private void showAiModelSettings() {
        LinearLayout previous = content;
        LinearLayout panel = new LinearLayout(context);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(16), dp(8), dp(16), dp(8));
        content = panel;
        addOption("添加模型配置", "", null, true, this::showAiPresetPicker);
        addOption("测试当前配置", "", null, true, () -> showAiChat(null));
        HostAdaptation.Profile profile = HostAdaptation.currentProfile();
        boolean searchSupported = HostDouyinSearch.supports(profile);
        addSwitch("允许 AI 使用抖音搜索", featureSummary("manual_ai_search", searchSupported, "抖音 41.0.0、41.3.0 和 41.7.0"),
                repository.getBoolean(CommentAiSettings.SEARCH, false), searchSupported, value -> {
                    if (searchSupported) repository.putBoolean(CommentAiSettings.SEARCH, value);
                });
        addOption("模型用量", "", null, true,
                () -> com.douai.module.ui.ModelUsageDialog.show(context, miuixHome != null));
        addSectionLabel("已配置模型");
        AiModelSettings settings = aiSettings();
        if (settings.configs.isEmpty()) addUnavailable("尚未配置");
        for (AiModelConfig config : settings.configs) {
            LinearLayout row = new LinearLayout(context);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(8), dp(4), dp(4), dp(4));
            if (miuixHome != null) row.setOrientation(LinearLayout.VERTICAL);
            TextView title = text(config.name, 15, TEXT, true);
            title.setTag("ai.profile." + config.id);
            TextView summary = text((config.modelName.isEmpty() ? "未选择模型" : config.modelName)
                    + " · " + protocolName(config.protocol), 12, MUTED, false);
            LinearLayout details = new LinearLayout(context);
            details.setOrientation(LinearLayout.VERTICAL);
            details.setTag("ai.edit." + config.id);
            details.addView(title, matchWrap());
            details.addView(summary, matchWrap());
            details.setOnClickListener(ignored -> showAiModelEditor(config));
            View modelDetails = details;
            if (miuixHome != null) {
                modelDetails = new MiuixSettingsViews.Option(rowContext(), config.name,
                        summary.getText().toString(), null, true, () -> showAiModelEditor(config)).getView();
                modelDetails.setTag("ai.edit." + config.id);
            }
            row.addView(modelDetails, miuixHome == null
                    ? new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1)
                    : matchWrap());
            content.addView(row, matchWrap());
            addDivider();
        }
        content = previous;
        ScrollView scroll = new ScrollView(context);
        scroll.addView(panel);
        showOptionDialog(new MiuixDialogBuilder(context, miuixHome != null).setTitle("AI 模型设置")
                .setView(scroll).setNegativeButton("返回", null).create());
    }

    private String commentModelLabel(AiModelSettings models, String key) {
        String binding = repository.getString(key, "");
        String id = binding.isEmpty() ? models.activeId : binding;
        for (AiModelConfig model : models.configs) if (model.id.equals(id))
            return (binding.isEmpty() ? "跟随全局 · " : "") + model.name;
        return binding.isEmpty() ? "跟随全局（未选择模型）" : "所选模型已不存在，请重新选择";
    }

    private void addCommentModel(String title, String key, AiModelSettings models, boolean supported) {
        OptionRow[] row = new OptionRow[1];
        row[0] = addOption(title, "", commentModelLabel(models, key), supported, () -> {
            AiModelSettings current = aiSettings();
            String binding = repository.getString(key, "");
            String[] labels = new String[current.configs.size() + 1];
            labels[0] = "跟随全局模型";
            int selected = binding.isEmpty() ? 0 : -1;
            for (int i = 0; i < current.configs.size(); i++) {
                AiModelConfig model = current.configs.get(i);
                labels[i + 1] = model.name + " · " + model.modelName;
                if (model.id.equals(binding)) selected = i + 1;
            }
            showOptionDialog(new MiuixDialogBuilder(context, miuixHome != null).setTitle(title)
                    .setSingleChoiceItems(labels, selected, (dialog, which) -> {
                        String id = which == 0 ? "" : current.configs.get(which - 1).id;
                        try {
                            if (!id.isEmpty()) AiModelSettings.read(repository).activate(id);
                            repository.putString(key, id);
                            row[0].setValue(commentModelLabel(aiSettings(), key));
                            dialog.dismiss();
                        } catch (IllegalArgumentException | IllegalStateException invalid) {
                            toast("所选模型不可用，请检查配置");
                        }
                    }).setNegativeButton("取消", null).create());
        });
    }

    private void addAiTaskPrompt(String title, String key, boolean supported) {
        OptionRow[] row = new OptionRow[1];
        String label = repository.getString(key, "").trim().isEmpty() ? "默认" : "已自定义";
        row[0] = addOption(title, "", label, supported, () -> showOptionDialog(
                new PromptEditorDialog(context, title, repository.getString(key, ""), value -> {
                    boolean reset = value.trim().isEmpty();
                    repository.putString(key, reset ? "" : value);
                    row[0].setValue(reset ? "默认" : "已自定义");
                }, miuixHome != null)));
    }

    private AiModelSettings aiSettings() {
        try { return AiModelSettings.read(repository); }
        catch (RuntimeException failure) {
            toast("模型配置无法读取：" + failure.getMessage());
            return new AiModelSettings(java.util.Collections.emptyList(), "");
        }
    }

    private void saveAiSettings(AiModelSettings settings) {
        settings.save(repository);
    }

    private void showAiPresetPicker() {
        String[] labels = new String[AiProviderPresets.ALL.size()];
        for (int i = 0; i < labels.length; i++) labels[i] = AiProviderPresets.ALL.get(i).name;
        showOptionDialog(new MiuixDialogBuilder(context, miuixHome != null).setTitle("选择供应商")
                .setItems(labels, (dialog, index) -> {
                    AiProviderPresets.Preset preset = AiProviderPresets.ALL.get(index);
                    try {
                        JSONObject json = new JSONObject().put("id", java.util.UUID.randomUUID().toString())
                                .put("name", preset.name).put("provider", preset.id)
                                .put("protocol", preset.protocol).put("apiEndpoint", preset.apiEndpoint);
                        AiModelConfig draft = AiModelConfig.fromJson(json);
                        new android.os.Handler(android.os.Looper.getMainLooper()).post(
                                () -> showAiModelEditor(draft));
                    } catch (org.json.JSONException failure) { toast("无法创建模型配置"); }
                }).setNegativeButton("取消", null).create());
    }

    private EditText formInput(LinearLayout parent, String label, String value, boolean secret) {
        TextView heading = text(label, 14, TEXT, false);
        LinearLayout.LayoutParams headingParams = matchWrap();
        headingParams.topMargin = dp(10);
        parent.addView(heading, headingParams);
        EditText input = miuixHome == null ? new EditText(context)
                : MiuixFormControls.input(context, label, value, secret);
        input.setContentDescription(label);
        input.setText(value);
        input.setTextSize(14);
        input.setMaxLines(secret ? 1 : 4);
        input.setInputType(InputType.TYPE_CLASS_TEXT | (secret
                ? InputType.TYPE_TEXT_VARIATION_PASSWORD : InputType.TYPE_TEXT_FLAG_MULTI_LINE));
        input.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(4000)});
        parent.addView(MiuixFormControls.viewFor(input), matchWrap());
        return input;
    }

    private LinearLayout form() {
        LinearLayout form = new LinearLayout(context);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(20), dp(4), dp(20), dp(8));
        return form;
    }

    private ScrollView scrolling(View child) {
        ScrollView scroll = new ScrollView(context);
        scroll.addView(child);
        return scroll;
    }

    private void showAiModelEditor(AiModelConfig original) {
        AiModelEditor editor = new AiModelEditor(context, repository, original,
                miuixHome != null, this::showAiModelSettings);
        editor.show(this::showOptionDialog);
    }

    private static String protocolName(String protocol) {
        for (int i = 0; i < AiModelConfig.PROTOCOLS.length; i++) {
            if (AiModelConfig.PROTOCOLS[i].equals(protocol)) return AiModelConfig.PROTOCOL_LABELS[i];
        }
        return AiModelConfig.PROTOCOL_LABELS[0];
    }

    private static String safeError(Throwable failure) {
        String message = failure.getMessage();
        if (message == null) return failure.getClass().getSimpleName();
        return message.length() > 220 ? message.substring(0, 220) : message;
    }

    private void toast(String message) {
        android.widget.Toast.makeText(context, message == null ? "操作失败" : message,
                android.widget.Toast.LENGTH_SHORT).show();
    }

    private void showAiSkillSettings() {
        try {
            AiSkillSettingsDialog page = new AiSkillSettingsDialog(context, repository, miuixHome != null, this::showOptionDialog);
            showOptionDialog(page.dialog(), page::close);
        } catch (RuntimeException unavailable) {
            toast("无法打开 AI Skills 设置");
        }
    }

    private void showMcpSettings() {
        try {
            McpSettingsDialog page = new McpSettingsDialog(context, miuixHome != null, this::showOptionDialog);
            showOptionDialog(page.dialog(), page::close);
        } catch (RuntimeException unavailable) {
            toast("无法打开在线 MCP 设置");
        }
    }

    private void showAiSubAgentSettings() {
        try {
            AiSubAgentSettingsDialog page = new AiSubAgentSettingsDialog(context, repository, miuixHome != null);
            showOptionDialog(page.dialog());
        } catch (RuntimeException unavailable) {
            toast("无法打开子代理设置");
        }
    }

    private void showAiChat(AiSkills.Entry skillsEntry) {
        try {
            AiTestChatDialog dialog = new AiTestChatDialog(context, aiSettings().selected(), miuixHome != null,
                    false, null, AiConversationDialog.manualSearch(context, repository));
            if (skillsEntry != null) dialog.enableSkills(skillsEntry, repository);
            showOptionDialog(dialog);
        } catch (RuntimeException failure) { toast(safeError(failure)); }
    }

    private void addChoiceOption(String title, String key, String[] labels, String[] values, String fallback) {
        addChoiceOption(title, key, labels, values, fallback, null);
    }

    private void addChoiceOption(String title, String key, String[] labels, String[] values, String fallback, Runnable changed) {
        addChoiceOption(title, key, labels, values, fallback, changed, value -> value);
    }

    private void addChoiceOption(String title, String key, String[] labels, String[] values, String fallback,
                                 Runnable changed, java.util.function.UnaryOperator<String> effectiveValue) {
        String selected = effectiveValue.apply(repository.getString(key, fallback));
        int initial = java.util.Arrays.asList(values).indexOf(selected);
        int selectedIndex = Math.max(0, initial);
        OptionRow[] preview = new OptionRow[1];
        OptionRow row = addOption(title, "", labels[selectedIndex], true, () -> {
            int current = Math.max(0, java.util.Arrays.asList(values).indexOf(
                    effectiveValue.apply(repository.getString(key, fallback))));
            showOptionDialog(new MiuixDialogBuilder(context, miuixHome != null).setTitle(title)
                    .setSingleChoiceItems(labels, current, (dialog, which) -> {
                        repository.putString(key, values[which]);
                        preview[0].setValue(labels[which]);
                        dialog.dismiss();
                        if (changed != null) changed.run();
                    }).setNegativeButton("取消", null).create());
        });
        preview[0] = row;
    }

    private void withNativeContacts(boolean includeMembers, Runnable showSelection) {
        if (closed) return;
        java.util.concurrent.atomic.AtomicBoolean waiting = new java.util.concurrent.atomic.AtomicBoolean(true);
        AutoCloseable[] request = new AutoCloseable[1];
        AlertDialog progress = new MiuixDialogBuilder(context, miuixHome != null).setTitle("读取会话名单")
                .setMessage(includeMembers ? "正在读取群成员，请稍候…" : "正在读取会话，请稍候…")
                .setNegativeButton("取消", null).create();
        showOptionDialog(progress, () -> {
            if (waiting.getAndSet(false) && request[0] != null) {
                try { request[0].close(); } catch (Exception ignored) { }
            }
        });
        request[0] = NativeMessagingHooks.loadContacts(includeMembers, success -> {
            if (!waiting.getAndSet(false) || closed) return;
            progress.dismiss();
            if (success) showSelection.run();
            else showOptionDialog(new MiuixDialogBuilder(context, miuixHome != null).setTitle("会话名单暂不可用")
                    .setMessage("读取失败或登录账号已变化，请稍后重新打开。也可以继续查看已读取的名单。")
                    .setPositiveButton("继续选择", (dialog, which) -> { if (!closed) showSelection.run(); })
                    .setNegativeButton("返回", null).create());
        });
    }

    private void showTargetSelection(String title, String key, Runnable onSaved) {
        withNativeContacts(false, () -> withFollowing(complete -> showTargetSelectionLoaded(title, key, onSaved)));
    }

    private void withFollowing(java.util.function.Consumer<Boolean> showSelection) {
        if (closed) return;
        java.util.concurrent.atomic.AtomicBoolean waiting = new java.util.concurrent.atomic.AtomicBoolean(true);
        AutoCloseable[] request = new AutoCloseable[1];
        AlertDialog progress = new MiuixDialogBuilder(context, miuixHome != null).setTitle("读取关注名单")
                .setMessage("正在分页读取我关注的用户，请稍候…").setNegativeButton("取消", null).create();
        showOptionDialog(progress, () -> {
            if (waiting.getAndSet(false) && request[0] != null) {
                try { request[0].close(); } catch (Exception ignored) { }
            }
        });
        request[0] = NativeFollowLists.loadFollowing(complete -> {
            if (!waiting.getAndSet(false) || closed) return;
            progress.dismiss();
            showSelection.accept(complete);
        });
    }

    private void showTargetSelectionLoaded(String title, String key, Runnable onSaved) {
        java.util.Map<String, ProfileListEntry> users = new java.util.LinkedHashMap<>(NativeMessagingHooks.availableContactProfiles());
        for (com.douai.module.feature.FollowListSnapshot.Kind kind : com.douai.module.feature.FollowListSnapshot.Kind.values()) {
            NativeFollowLists.memberDetails(kind).forEach((uid, profile) ->
                    users.merge(uid, profile, (existing, incoming) -> incoming.withFallback(existing)));
        }
        java.util.Set<String> selected = com.douai.module.feature.ReplyPolicy.targets(repository.getString(key, ""));
        showProfileSelection(title, users, selected, next -> {
            repository.putString(key, String.join(",", next));
            onSaved.run();
        });
    }

    private void showStreakWindow() {
        LinearLayout form = form();
        EditText start = formInput(form, "开始时间", repository.getString("streak_start", ""), false);
        EditText end = formInput(form, "结束时间", repository.getString("streak_end", ""), false);
        AlertDialog dialog = new MiuixDialogBuilder(context, miuixHome != null).setTitle("续火花限制时间").setView(form)
                .setNegativeButton("取消", null).setPositiveButton("保存", null).create();
        showOptionDialog(dialog);
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(ignored -> {
            String first = start.getText().toString().trim();
            String last = end.getText().toString().trim();
            try {
                if (!first.isEmpty() || !last.isEmpty()) {
                    java.time.LocalTime.parse(first);
                    java.time.LocalTime.parse(last);
                }
                repository.putString("streak_start", first);
                repository.putString("streak_end", last);
                dialog.dismiss();
            } catch (java.time.format.DateTimeParseException failure) { start.setError("时间格式应为 HH:mm"); }
        });
    }

    private void confirmUnknownStreakRetry() {
        Dialog dialog = new MiuixDialogBuilder(context, miuixHome != null)
                .setTitle("重试结果未知的续火花")
                .setMessage("上次发送可能已经到达对方，只是没有收到确认。继续重试可能会重复发送。")
                .setNegativeButton("取消", null)
                .setPositiveButton("仍然重试", (ignored, which) -> repository.putString(
                        "streak_retry_unknown_token", java.util.UUID.randomUUID().toString()))
                .create();
        showOptionDialog(dialog);
    }

    private void addAudioPathOption(String title, String key) {
        OptionRow[] row = new OptionRow[1];
        row[0] = addOption(title, "", repository.getString(key, ""), true,
                () -> showAudioPathEditor(title, key, () -> {
                    String value = repository.getString(key, "");
                    row[0].setValue(value.isEmpty() ? "未设置" : value);
                }));
    }

    private void showAudioPathEditor(String title, String key, Runnable onSaved) {
        if (closed) return;
        LinearLayout form = form();
        EditText path = formInput(form, "文件路径", repository.getString(key, ""), false);
        List<String> importedPaths = new ArrayList<>();
        boolean[] importing = {false};
        HostImagePicker[] picker = new HostImagePicker[1];
        Button pick = formButton();
        pick.setText("选择音频文件");
        AlertDialog editor = new MiuixDialogBuilder(context, miuixHome != null).setTitle(title).setView(form)
                .setNegativeButton("取消", null).setPositiveButton("保存", null).create();
        pick.setOnClickListener(ignored -> {
            if (!editor.isShowing() || closed || importing[0]) return;
            importing[0] = true;
            pick.setEnabled(false);
            pick.setText("正在导入音频…");
            editor.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(false);
            picker[0] = HostAudioPicker.launch(findOwnerActivity(context), imported -> {
                importing[0] = false;
                if (!editor.isShowing() || closed) {
                    if (imported != null) deleteImportedAudio(imported);
                    return;
                }
                pick.setEnabled(true);
                pick.setText("选择音频文件");
                editor.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(true);
                if (imported == null) return;
                importedPaths.add(imported);
                path.setText(imported);
            });
            if (picker[0] == null) {
                importing[0] = false;
                pick.setEnabled(true);
                pick.setText("选择音频文件");
                editor.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(true);
                android.widget.Toast.makeText(context, "文件选择器不可用，可填写可读取的音频路径", android.widget.Toast.LENGTH_SHORT).show();
            }
        });
        form.addView(MiuixFormControls.viewFor(pick), matchWrap());
        showOptionDialog(editor, () -> {
            if (picker[0] != null) picker[0].close();
            String saved = repository.getString(key, "");
            for (String imported : importedPaths) if (!imported.equals(saved)) deleteImportedAudio(imported);
        });
        editor.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(ignored -> {
            if (closed || !editor.isShowing() || importing[0]) return;
            repository.putString(key, path.getText().toString().trim());
            onSaved.run();
            editor.dismiss();
        });
    }

    private static void deleteImportedAudio(String path) {
        try { java.nio.file.Files.deleteIfExists(java.nio.file.Paths.get(path)); }
        catch (java.io.IOException | RuntimeException ignored) { }
    }

    private void showSpeechSettings() {
        SpeechSettingsDialog page = new SpeechSettingsDialog(context, repository, miuixHome != null, this::showOptionDialog);
        showOptionDialog(page.dialog(), page::close);
    }

    private void showGestureSettings(String title, String prefix) {
        List<String> allActions = java.util.Arrays.asList(FeedGestureToolsHook.ACTION_IDS);
        HostAdaptation.Profile profile = HostAdaptation.currentProfile();
        List<String> availableActions = new ArrayList<>();
        for (String action : allActions) {
            if (FeedGestureToolsHook.supportsGestureAction(profile, prefix, action)) availableActions.add(action);
        }
        String[] actionLabels = availableActions.stream()
                .map(action -> FeedGestureToolsHook.ACTION_LABELS[allActions.indexOf(action)]).toArray(String[]::new);
        if (miuixHome != null) {
            String[] initial = new String[9];
            for (int region = 0; region < initial.length; region++) {
                String action = FeedGestureToolsHook.regionAction(gestureOptions(prefix), prefix, region);
                int index = Math.max(0, java.util.Arrays.asList(FeedGestureToolsHook.ACTION_IDS).indexOf(action));
                initial[region] = FeedGestureToolsHook.ACTION_LABELS[index];
            }
            MiuixExtraControls.GestureGrid[] grid = new MiuixExtraControls.GestureGrid[1];
            grid[0] = MiuixExtraControls.gestureGrid(rowContext(), prefix, initial, region -> {
                String key = prefix + "_" + FeedGestureToolsHook.REGION_IDS[region];
                String action = FeedGestureToolsHook.regionAction(gestureOptions(prefix), prefix, region);
                int selected = Math.max(0, availableActions.indexOf(action));
                showOptionDialog(new MiuixDialogBuilder(context, true)
                        .setTitle(title + " · " + FeedGestureToolsHook.REGION_LABELS[region])
                        .setSingleChoiceItems(actionLabels, selected, (dialog, which) -> {
                            repository.putString(key, availableActions.get(which));
                            grid[0].setAction(region, actionLabels[which]);
                            dialog.dismiss();
                        }).setNegativeButton("取消", null).create());
            });
            showOptionDialog(new MiuixDialogBuilder(context, true).setTitle(title).setView(scrolling(grid[0].getView()))
                    .setNegativeButton("返回", null).create());
            return;
        }
        LinearLayout panel = form();
        panel.setPadding(dp(12), dp(8), dp(12), dp(8));
        LinearLayout grid = new LinearLayout(context);
        grid.setOrientation(LinearLayout.VERTICAL);
        grid.setTag("settings.gesture.grid." + prefix);
        int cellHeight = dp(Math.round(96 * Math.max(1f,
                context.getResources().getConfiguration().fontScale)));
        for (int row = 0; row < 3; row++) {
            LinearLayout cells = new LinearLayout(context);
            cells.setOrientation(LinearLayout.HORIZONTAL);
            for (int column = 0; column < 3; column++) {
                int region = row * 3 + column;
                String key = prefix + "_" + FeedGestureToolsHook.REGION_IDS[region];
                String label = FeedGestureToolsHook.REGION_LABELS[region];
                LinearLayout cell = new LinearLayout(context);
                cell.setOrientation(LinearLayout.VERTICAL);
                cell.setGravity(Gravity.CENTER);
                cell.setPadding(dp(4), dp(8), dp(4), dp(8));
                cell.setBackground(makeRounded(Color.WHITE, LINE, dp(5)));
                cell.setTag("settings.gesture." + key);
                cell.setFocusable(true);
                TextView name = text(label, 14, TEXT, true);
                name.setGravity(Gravity.CENTER);
                cell.addView(name, matchWrap());
                TextView value = text("", 13, MUTED, false);
                value.setGravity(Gravity.CENTER);
                value.setTag("settings.gesture.value." + key);
                LinearLayout.LayoutParams valueParams = matchWrap();
                valueParams.topMargin = dp(5);
                cell.addView(value, valueParams);
                updateGestureCell(cell, value, label, prefix, region);
                cell.setOnClickListener(ignored -> {
                    String action = FeedGestureToolsHook.regionAction(gestureOptions(prefix), prefix, region);
                    int current = Math.max(0, availableActions.indexOf(action));
                    showOptionDialog(new MiuixDialogBuilder(context, miuixHome != null).setTitle(title + " · " + label)
                            .setSingleChoiceItems(actionLabels, current,
                                    (dialog, which) -> {
                                        repository.putString(key, availableActions.get(which));
                                        updateGestureCell(cell, value, label, prefix, region);
                                        dialog.dismiss();
                                    }).setNegativeButton("取消", null).create());
                });
                LinearLayout.LayoutParams cellParams = new LinearLayout.LayoutParams(0, cellHeight, 1);
                if (column != 2) cellParams.rightMargin = dp(6);
                cells.addView(cell, cellParams);
            }
            LinearLayout.LayoutParams rowParams = matchWrap();
            if (row != 2) rowParams.bottomMargin = dp(6);
            grid.addView(cells, rowParams);
        }
        panel.addView(grid, matchWrap());
        showOptionDialog(new MiuixDialogBuilder(context, miuixHome != null).setTitle(title).setView(scrolling(panel))
                .setNegativeButton("返回", null).create());
    }

    private LocalOptions gestureOptions(String prefix) {
        java.util.Map<String, Object> values = new java.util.HashMap<>();
        List<String> suffixes = new ArrayList<>(java.util.Arrays.asList(FeedGestureToolsHook.REGION_IDS));
        java.util.Collections.addAll(suffixes, "left", "center", "right", "action");
        for (String suffix : suffixes) {
            String key = prefix + "_" + suffix;
            String value = repository.getString(key, null);
            if (value != null) values.put(key, value);
        }
        return new LocalOptions(values);
    }

    private void updateGestureCell(View cell, TextView preview, String label, String prefix, int region) {
        String action = FeedGestureToolsHook.regionAction(gestureOptions(prefix), prefix, region);
        int index = Math.max(0, java.util.Arrays.asList(FeedGestureToolsHook.ACTION_IDS).indexOf(action));
        String value = FeedGestureToolsHook.ACTION_LABELS[index];
        preview.setText(value);
        cell.setContentDescription(label + "，" + value);
    }

    private void addSectionLabel(String title) {
        TextView label = text(title, 13, MUTED, false);
        label.setPadding(0, dp(18), 0, dp(8));
        content.addView(label, matchWrap());
    }

    private void showAutomationSettings() {
        AutomationSettingsDialog automation = new AutomationSettingsDialog(context, repository, miuixHome != null,
                () -> settings = repository.load());
        showOptionDialog(automation.dialog(), automation::close);
    }

    private void showSystemBarSettings() {
        LinearLayout previous = content;
        LinearLayout panel = form();
        content = panel;
        addSwitch("隐藏状态栏", "", repository.getBoolean("remove_black_edges", false), true,
                value -> repository.putBoolean("remove_black_edges", value));
        addSwitch("隐藏导航栏", "", repository.getBoolean("hide_navigation_bar", false), true,
                value -> repository.putBoolean("hide_navigation_bar", value));
        content = previous;
        showOptionDialog(new MiuixDialogBuilder(context, miuixHome != null).setTitle("沉浸式全屏").setView(panel)
                .setNegativeButton("返回", null).create());
    }

    private void showVersionSettings() {
        LinearLayout previous = content;
        LinearLayout panel = form();
        content = panel;
        addDependentSwitch("版本信息修改", "",
                repository.getBoolean("spoof_version", false),
                value -> repository.putBoolean("spoof_version", value), () -> {
                    addEditableOption("版本名称", "", repository.getString("fake_version_name", ""),
                            false, true, false, value -> repository.putString("fake_version_name", value));
                    addEditableOption("版本号", "", repository.getString("fake_version_code", ""),
                            true, true, false, value -> repository.putString("fake_version_code", value));
                });
        content = previous;
        showOptionDialog(new MiuixDialogBuilder(context, miuixHome != null).setTitle("版本信息").setView(scrolling(panel))
                .setNegativeButton("返回", null).create());
    }

    private View addEditableOption(String title, String summary, String value, boolean numeric,
                                   boolean enabled, boolean feedControl, ValueTextListener listener) {
        String[] current = {value};
        OptionRow[] preview = new OptionRow[1];
        OptionRow row = addOption(title, summary, value, enabled, () -> {
            EditText input = miuixHome == null ? new EditText(context)
                    : MiuixFormControls.input(context, title, current[0], false);
            input.setContentDescription(title);
            input.setTag("settings.input." + title);
            input.setText(current[0]);
            input.setInputType(numeric ? InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL
                    : InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
            input.setMaxLines(numeric ? 1 : 6);
            input.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(400)});
            LinearLayout form = new LinearLayout(context);
            form.setPadding(dp(20), dp(8), dp(20), 0);
            form.addView(MiuixFormControls.viewFor(input), matchWrap());
            AlertDialog editor = new MiuixDialogBuilder(context, miuixHome != null).setTitle(title).setView(form)
                    .setNegativeButton("取消", null).setPositiveButton("保存", null).create();
            showOptionDialog(editor);
            editor.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(ignored -> {
                String candidate = input.getText().toString().trim();
                try {
                    listener.onValue(candidate);
                    current[0] = candidate;
                    preview[0].setValue(candidate.isEmpty() ? "未设置" : candidate);
                    editor.dismiss();
                } catch (RuntimeException failure) { toast(safeError(failure)); }
            });
        });
        preview[0] = row;
        if (feedControl) feedFilterControls.add(row);
        return row.view;
    }

    private OptionRow addOption(String title, String summary, String value, boolean enabled, Runnable action) {
        Context rowContext = rowContext();
        if (rowContext != null) {
            MiuixSettingsViews.Option option = new MiuixSettingsViews.Option(
                    rowContext, title, summary, value, enabled, action);
            content.addView(option.getView(), matchWrap());
            return new OptionRow(option.getView(), option::setValue, option::setEnabled, option::setColor);
        }
        LinearLayout row = new LinearLayout(context);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(12), 0, dp(12));
        row.setMinimumHeight(dp(58));
        row.setTag("settings.option." + title);
        row.setContentDescription(title);
        row.setEnabled(enabled);
        row.setFocusable(true);
        LinearLayout labels = new LinearLayout(context);
        labels.setOrientation(LinearLayout.VERTICAL);
        labels.addView(text(title, 15, TEXT, false), matchWrap());
        if (summary != null && !summary.isEmpty()) {
            TextView detail = text(summary, 12, MUTED, false);
            LinearLayout.LayoutParams params = matchWrap();
            params.topMargin = dp(3);
            labels.addView(detail, params);
        }
        TextView preview = null;
        if (value != null) {
            preview = text(value.isEmpty() ? "未设置" : value, 13, MUTED, false);
            preview.setTag("settings.value." + title);
            preview.setMaxLines(3);
            preview.setEllipsize(android.text.TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams params = matchWrap();
            params.topMargin = dp(5);
            labels.addView(preview, params);
        }
        row.addView(labels, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        TextView arrow = text("›", 24, MUTED, false);
        arrow.setGravity(Gravity.CENTER);
        row.addView(arrow, new LinearLayout.LayoutParams(dp(32), dp(32)));
        row.setOnClickListener(view -> { if (view.isEnabled()) action.run(); });
        content.addView(row, matchWrap());
        addDivider();
        TextView valuePreview = preview;
        View[] colorSwatch = new View[1];
        return new OptionRow(row, newValue -> {
            if (valuePreview != null) valuePreview.setText(newValue);
        }, row::setEnabled, color -> {
            if (colorSwatch[0] == null) {
                colorSwatch[0] = new View(context);
                ModuleTheme.preserveColors(colorSwatch[0]);
                labels.addView(colorSwatch[0], new LinearLayout.LayoutParams(dp(24), dp(24)));
            }
            colorSwatch[0].setBackground(makeCircle(color));
        });
    }

    private void showOptionDialog(Dialog dialog) {
        showOptionDialog(dialog, null);
    }

    private void showOptionDialog(Dialog dialog, Runnable onDismiss) {
        if (closed) { if (onDismiss != null) onDismiss.run(); return; }
        discardDismissedOptionDialogs();
        optionDialogs.add(dialog);
        if (onDismiss != null) optionDismissActions.put(dialog, onDismiss);
        dialog.setOwnerActivity(findOwnerActivity(context));
        dialog.setOnDismissListener(ignored -> {
            int index = optionDialogs.indexOf(dialog);
            if (index >= 0) {
                for (int child = optionDialogs.size() - 1; child > index; child--) {
                    Dialog childDialog = optionDialogs.get(child);
                    finishOptionDialog(childDialog);
                    childDialog.dismiss();
                }
                optionDialogs.remove(dialog);
            }
            finishOptionDialog(dialog);
        });
        dialog.show();
    }

    private void discardDismissedOptionDialogs() {
        // Dismiss callbacks can arrive after a sibling has already been opened.
        for (int index = 0; index < optionDialogs.size(); index++) {
            if (optionDialogs.get(index).isShowing()) continue;
            List<Dialog> closedBranch = new ArrayList<>(optionDialogs.subList(index, optionDialogs.size()));
            optionDialogs.removeAll(closedBranch);
            for (Dialog child : closedBranch) {
                finishOptionDialog(child);
                if (child.isShowing()) child.dismiss();
            }
            return;
        }
    }

    private void dismissOptionDialogs() {
        for (Dialog dialog : new ArrayList<>(optionDialogs)) {
            finishOptionDialog(dialog);
            dialog.dismiss();
        }
        optionDialogs.clear();
    }

    private void finishOptionDialog(Dialog dialog) {
        Runnable action = optionDismissActions.remove(dialog);
        if (action != null) action.run();
    }

    private void closeAutomationMessagePage() {
        if (automationMessagePage != null) automationMessagePage.close();
        automationMessagePage = null;
    }

    public void dismissChildPages() {
        clearSearchFocus();
        closeAutomationMessagePage();
        closeDownloadDirectoryPicker();
        if(homeIconSettingsPage!=null)homeIconSettingsPage.close();
        homeIconSettingsPage=null;
        dismissOptionDialogs();
        if (miuixComponentHidePage != null) miuixComponentHidePage.dismiss();
        miuixComponentHidePage = null;
        if (componentHidePage != null) componentHidePage.dismiss();
        componentHidePage = null;
        if (categoryDialog != null) categoryDialog.dismiss();
        categoryDialog = null;
    }

    public void close() {
        closed = true;
        dismissChildPages();
        if (miuixHome != null) miuixHome.close();
    }

    public void setScanStatus(ScanStatus status) {
        if (miuixHome != null) miuixHome.setScanStatus(status);
        if (scanTitle == null) return;
        scanTitle.setText(status.title);
        String detail = status.detail;
        if (status.restartRequired) detail += "\n请完全退出并重新打开抖音后生效。";
        scanDetail.setText(detail);
        scanMark.setBackground(makeCircle(status.ready ? ACCENT : Color.rgb(231, 151, 40)));
    }

    public void setFrameworkSyncStatus(boolean connected, String message, String error) {
        if (syncTitle == null) return;
        syncTitle.setText(connected ? "LSPosed 已连接" : "LSPosed 未连接");
        String detail = message == null ? "" : message;
        if (error != null && !error.isEmpty()) detail += (detail.isEmpty() ? "" : "\n") + error;
        syncDetail.setText(detail);
        syncDetail.setVisibility(detail.isEmpty() ? View.GONE : View.VISIBLE);
        syncMark.setBackground(makeCircle(connected && (error == null || error.isEmpty()) ? Color.rgb(0, 146, 117)
                : Color.rgb(198, 84, 67)));
    }

    private void addTitle(String title, String subtitle) {
        LinearLayout header = new LinearLayout(context);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout labels = new LinearLayout(context);
        labels.setOrientation(LinearLayout.VERTICAL);
        TextView heading = text(title, 25, TEXT, true);
        labels.addView(heading, matchWrap());
        TextView sub = text(subtitle, 14, MUTED, false);
        LinearLayout.LayoutParams p = matchWrap();
        p.topMargin = dp(5);
        labels.addView(sub, p);
        header.addView(labels, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        if (onClose != null) {
            Button close = new Button(context);
            close.setText("关闭");
            close.setOnClickListener(view -> onClose.run());
            header.addView(close, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        content.addView(header, matchWrap());
    }

    private void addScanStatus(ScanStatus status) {
        LinearLayout box = new LinearLayout(context);
        box.setOrientation(LinearLayout.HORIZONTAL);
        box.setGravity(Gravity.CENTER_VERTICAL);
        box.setPadding(dp(14), dp(14), dp(14), dp(14));
        box.setBackground(makeRounded(Color.WHITE, LINE, dp(7)));

        scanMark = new View(context);
        scanMark.setBackground(makeCircle(Color.rgb(231, 151, 40)));
        LinearLayout.LayoutParams markParams = new LinearLayout.LayoutParams(dp(9), dp(9));
        markParams.rightMargin = dp(12);
        box.addView(scanMark, markParams);

        LinearLayout labels = new LinearLayout(context);
        labels.setOrientation(LinearLayout.VERTICAL);
        scanTitle = text("", 15, TEXT, true);
        scanDetail = text("", 13, MUTED, false);
        labels.addView(scanTitle, matchWrap());
        LinearLayout.LayoutParams detailParams = matchWrap();
        detailParams.topMargin = dp(3);
        labels.addView(scanDetail, detailParams);
        box.addView(labels, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));

        LinearLayout.LayoutParams p = matchWrap();
        p.topMargin = dp(20);
        content.addView(box, p);
        setScanStatus(status);
    }

    private void addFrameworkSyncStatus() {
        LinearLayout box = new LinearLayout(context);
        box.setOrientation(LinearLayout.HORIZONTAL);
        box.setGravity(Gravity.CENTER_VERTICAL);
        box.setPadding(dp(14), dp(13), dp(14), dp(13));
        box.setBackground(makeRounded(Color.WHITE, LINE, dp(7)));

        syncMark = new View(context);
        syncMark.setBackground(makeCircle(Color.rgb(198, 84, 67)));
        LinearLayout.LayoutParams markParams = new LinearLayout.LayoutParams(dp(9), dp(9));
        markParams.rightMargin = dp(12);
        box.addView(syncMark, markParams);

        LinearLayout labels = new LinearLayout(context);
        labels.setOrientation(LinearLayout.VERTICAL);
        syncTitle = text("配置未连接", 14, TEXT, true);
        syncDetail = text("", 12, MUTED, false);
        syncDetail.setVisibility(View.GONE);
        labels.addView(syncTitle, matchWrap());
        LinearLayout.LayoutParams detailParams = matchWrap();
        detailParams.topMargin = dp(3);
        labels.addView(syncDetail, detailParams);
        box.addView(labels, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));

        LinearLayout.LayoutParams p = matchWrap();
        p.topMargin = dp(8);
        content.addView(box, p);
    }

    private void addSwitch(String title, String summary, boolean checked, boolean enabled,
                           ValueListener listener) {
        addSwitch(title, summary, checked, enabled, false, listener);
    }

    private ToggleControl addSwitch(String title, String summary, boolean checked, boolean enabled,
                             boolean isFeedFilterControl, ValueListener listener) {
        Context rowContext = rowContext();
        if (rowContext != null) {
            MiuixSettingsViews.Toggle toggle = new MiuixSettingsViews.Toggle(
                    rowContext, title, summary, checked, enabled, listener::onValue);
            ToggleControl control = new ToggleControl(toggle::setChecked, toggle::setEnabled,
                    toggle::setOnLongClickListener, toggle::setSummary);
            content.addView(toggle.getView(), matchWrap());
            if (isFeedFilterControl) feedFilterControls.add(control);
            return control;
        }
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(10), 0, dp(10));

        LinearLayout labels = new LinearLayout(context);
        labels.setOrientation(LinearLayout.VERTICAL);
        TextView name = text(title, 15, TEXT, false);
        labels.addView(name, matchWrap());
        TextView description = text(summary == null ? "" : summary, 12, MUTED, false);
        description.setVisibility(summary == null || summary.isEmpty() ? View.GONE : View.VISIBLE);
        LinearLayout.LayoutParams descriptionParams = matchWrap();
        descriptionParams.topMargin = dp(3);
        labels.addView(description, descriptionParams);
        row.addView(labels, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));

        Switch toggle = new Switch(context);
        toggle.setChecked(checked);
        toggle.setEnabled(enabled);
        toggle.setTag("settings.toggle." + title);
        toggle.setContentDescription(title);
        if (isFeedFilterControl) feedFilterControls.add(toggle::setEnabled);
        toggle.setOnCheckedChangeListener((button, value) -> listener.onValue(value));
        row.addView(toggle, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        content.addView(row, matchWrap());
        addDivider();
        return new ToggleControl(toggle::setChecked, toggle::setEnabled, toggle::setOnLongClickListener, value -> {
            description.setText(value);
            description.setVisibility(value == null || value.isEmpty() ? View.GONE : View.VISIBLE);
        });
    }

    private void addTextSetting(String title, String value, String hint, boolean numeric,
                                boolean enabled, ValueTextListener listener) {
        addTextSetting(title, value, hint, numeric, enabled, false, listener);
    }

    private void addTextSetting(String title, String value, String hint, boolean numeric,
                                boolean enabled, boolean isFeedFilterControl,
                                ValueTextListener listener) {
        LinearLayout row = new LinearLayout(context);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(8), 0, dp(8));
        TextView label = text(title, 14, TEXT, false);
        row.addView(label, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));

        EditText input = new EditText(context);
        input.setSingleLine(true);
        input.setContentDescription(title);
        input.setText(value);
        input.setHint(hint);
        input.setTextSize(14);
        input.setPadding(dp(10), dp(4), dp(10), dp(4));
        input.setBackground(makeRounded(Color.WHITE, LINE, dp(5)));
        input.setEnabled(enabled);
        if (isFeedFilterControl) feedFilterControls.add(input::setEnabled);
        input.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        input.setInputType(numeric ? InputType.TYPE_CLASS_NUMBER : InputType.TYPE_CLASS_TEXT);
        input.setEms(numeric ? 6 : 12);
        input.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(40)});
        input.setOnFocusChangeListener((view, focused) -> {
            if (!focused) listener.onValue(input.getText().toString());
        });
        input.setOnEditorActionListener((view, actionId, event) -> {
            listener.onValue(input.getText().toString());
            input.clearFocus();
            return false;
        });
        row.addView(input, new LinearLayout.LayoutParams(dp(numeric ? 105 : 170), dp(42)));
        content.addView(row, matchWrap());
    }

    private void addDivider() {
        addDividerTo(content);
    }

    private void addDividerTo(LinearLayout parent) {
        View divider = new View(context);
        divider.setBackgroundColor(LINE);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(1));
        parent.addView(divider, p);
    }

    private static boolean reading41() {
        return com.douai.module.scan.HostAdaptation.PROFILE_410.equals(com.douai.module.scan.HostAdaptation.currentProfile());
    }

    private static Activity findOwnerActivity(Context context) {
        while (context instanceof ContextWrapper) {
            if (context instanceof Activity) return (Activity) context;
            Context next = ((ContextWrapper) context).getBaseContext();
            if (next == context) break;
            context = next;
        }
        return null;
    }

    private void update(SettingsTransform transform) {
        settings = transform.apply(settings);
        repository.save(settings);
    }

    private void setFeedFilterControlsEnabled(boolean enabled) {
        for (EnabledControl control : feedFilterControls) control.setEnabled(enabled);
    }

    private TextView text(String value, float size, int color, boolean bold) {
        TextView view = new TextView(context);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        if (bold) view.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return view;
    }

    private Context rowContext() {
        if (miuixHome == null) return null;
        return miuixRowContext != null ? miuixRowContext : miuixHome.getView().getContext();
    }

    private Button formButton() {
        return miuixHome == null ? new Button(context) : MiuixFormControls.button(context);
    }

    private GradientDrawable makeRounded(int fill, int stroke, int radius) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(fill);
        drawable.setCornerRadius(radius);
        drawable.setStroke(dp(1), stroke);
        return drawable;
    }

    private GradientDrawable makeCircle(int color) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(color);
        drawable.setShape(GradientDrawable.OVAL);
        return drawable;
    }

    private LinearLayout.LayoutParams matchWrap() {
        return new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    private int dp(int value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }

    private static String effectivePlaybackSpeed(String value) {
        return PlaybackSpeedPresets.normalize(value);
    }

    private static int parseNonNegative(String value) {
        try {
            return Math.max(0, Integer.parseInt(value.trim()));
        } catch (NumberFormatException ignored) {
            return 0;
        }
    }

    private static FeatureSettings copy(FeatureSettings s, Boolean download, Boolean watermark) {
        return make(download == null ? s.downloadEnabled : download,
                watermark == null ? s.removeWatermark : watermark, s.feedFilterEnabled,
                s.hideAds, s.hideLives, s.hideImagePosts, s.hideRecommendationCards,
                s.hideRecommendationMerchants,
                s.keywordFilterEnabled, s.keyword, s.minimumDurationEnabled,
                s.minimumDurationSeconds, s.minimumLikesEnabled, s.minimumLikeCount,
                s.automationEnabled, s.autoLikeEnabled, s.autoFollowEnabled,
                s.autoCommentEnabled, s.autoMessageEnabled);
    }

    private static FeatureSettings withFeedEnabled(FeatureSettings s, boolean value) {
        return make(s.downloadEnabled, s.removeWatermark, value, s.hideAds, s.hideLives,
                s.hideImagePosts, s.hideRecommendationCards, s.hideRecommendationMerchants,
                s.keywordFilterEnabled, s.keyword,
                s.minimumDurationEnabled, s.minimumDurationSeconds, s.minimumLikesEnabled,
                s.minimumLikeCount, s.automationEnabled, s.autoLikeEnabled, s.autoFollowEnabled,
                s.autoCommentEnabled, s.autoMessageEnabled);
    }

    private static FeatureSettings withFilter(FeatureSettings s, boolean value, Filter filter) {
        boolean ads = filter == Filter.AD ? value : s.hideAds;
        boolean lives = filter == Filter.LIVE ? value : s.hideLives;
        boolean images = filter == Filter.IMAGE ? value : s.hideImagePosts;
        boolean cards = filter == Filter.CARD ? value : s.hideRecommendationCards;
        boolean keywordEnabled = filter == Filter.KEYWORD ? value : s.keywordFilterEnabled;
        boolean durationEnabled = filter == Filter.DURATION ? value : s.minimumDurationEnabled;
        boolean likesEnabled = filter == Filter.LIKES ? value : s.minimumLikesEnabled;
        return make(s.downloadEnabled, s.removeWatermark, s.feedFilterEnabled,
                ads, lives, images, cards, s.hideRecommendationMerchants, keywordEnabled, s.keyword, durationEnabled,
                s.minimumDurationSeconds, likesEnabled, s.minimumLikeCount,
                s.automationEnabled, s.autoLikeEnabled, s.autoFollowEnabled,
                s.autoCommentEnabled, s.autoMessageEnabled);
    }

    private static FeatureSettings withKeyword(FeatureSettings s, String value) {
        return make(s.downloadEnabled, s.removeWatermark, s.feedFilterEnabled,
                s.hideAds, s.hideLives, s.hideImagePosts, s.hideRecommendationCards,
                s.hideRecommendationMerchants,
                s.keywordFilterEnabled, value, s.minimumDurationEnabled, s.minimumDurationSeconds,
                s.minimumLikesEnabled, s.minimumLikeCount, s.automationEnabled, s.autoLikeEnabled,
                s.autoFollowEnabled, s.autoCommentEnabled, s.autoMessageEnabled);
    }

    private static FeatureSettings withDuration(FeatureSettings s, int value) {
        return make(s.downloadEnabled, s.removeWatermark, s.feedFilterEnabled,
                s.hideAds, s.hideLives, s.hideImagePosts, s.hideRecommendationCards,
                s.hideRecommendationMerchants,
                s.keywordFilterEnabled, s.keyword, s.minimumDurationEnabled, value,
                s.minimumLikesEnabled, s.minimumLikeCount, s.automationEnabled, s.autoLikeEnabled,
                s.autoFollowEnabled, s.autoCommentEnabled, s.autoMessageEnabled);
    }

    private static FeatureSettings withLikes(FeatureSettings s, int value) {
        return make(s.downloadEnabled, s.removeWatermark, s.feedFilterEnabled,
                s.hideAds, s.hideLives, s.hideImagePosts, s.hideRecommendationCards,
                s.hideRecommendationMerchants,
                s.keywordFilterEnabled, s.keyword, s.minimumDurationEnabled, s.minimumDurationSeconds,
                s.minimumLikesEnabled, value, s.automationEnabled, s.autoLikeEnabled,
                s.autoFollowEnabled, s.autoCommentEnabled, s.autoMessageEnabled);
    }

    private static FeatureSettings withAutomation(FeatureSettings s, Boolean master, Boolean like,
                                                  Boolean follow, Boolean comment, Boolean message) {
        return make(s.downloadEnabled, s.removeWatermark, s.feedFilterEnabled,
                s.hideAds, s.hideLives, s.hideImagePosts, s.hideRecommendationCards,
                s.hideRecommendationMerchants,
                s.keywordFilterEnabled, s.keyword, s.minimumDurationEnabled, s.minimumDurationSeconds,
                s.minimumLikesEnabled, s.minimumLikeCount,
                master == null ? s.automationEnabled : master,
                like == null ? s.autoLikeEnabled : like,
                follow == null ? s.autoFollowEnabled : follow,
                comment == null ? s.autoCommentEnabled : comment,
                message == null ? s.autoMessageEnabled : message);
    }

    private static FeatureSettings make(boolean download, boolean watermark, boolean feed,
                                       boolean ads, boolean lives, boolean images,
                                       boolean cards, boolean merchants, boolean keywordEnabled, String keyword,
                                       boolean durationEnabled, int duration, boolean likesEnabled,
                                       int likes, boolean automation, boolean autoLike,
                                       boolean autoFollow, boolean autoComment, boolean autoMessage) {
        return new FeatureSettings(download, watermark, feed, ads, lives, images, cards, merchants,
                keywordEnabled, keyword, durationEnabled, duration, likesEnabled, likes,
                automation, autoLike, autoFollow, autoComment, autoMessage);
    }

    private static FeatureSettings withRecommendationMerchants(FeatureSettings s, boolean value) {
        return make(s.downloadEnabled, s.removeWatermark, s.feedFilterEnabled,
                s.hideAds, s.hideLives, s.hideImagePosts, s.hideRecommendationCards, value,
                s.keywordFilterEnabled, s.keyword, s.minimumDurationEnabled, s.minimumDurationSeconds,
                s.minimumLikesEnabled, s.minimumLikeCount, s.automationEnabled, s.autoLikeEnabled,
                s.autoFollowEnabled, s.autoCommentEnabled, s.autoMessageEnabled);
    }

    private enum Category {
        BASIC("基本功能", -1),
        INTERFACE("界面相关", -1),
        FILTER("视频筛选", -1),
        DOWNLOAD("下载相关", -1),
        AUTOPLAY("自动播放", -1),
        AUTO_REPLY("自动回复", -1),
        AUTO_COMMENT("自动评论", -1),
        COMMENT("评论相关", -1),
        STREAK("自动续火花", -1),
        COMPONENT_HIDE("组件隐藏", -1),
        MESSAGE("消息管理", -1),
        SPOOF("本地伪装", -1),
        EXTENSION("扩展功能", -1),
        ABOUT("关于", -1);

        final String title;
        final int itemCount;

        Category(String title, int itemCount) {
            this.title = title;
            this.itemCount = itemCount;
        }

        String searchText() {
            if (this == ABOUT) return title + " 调试 日志 LSPosed";
            if (this == COMMENT) return title + " 作品 AI 解析 评论解析模型 作品解析提示词 评论总结与提问 评论总结提示词 评论提问提示词";
            return this == EXTENSION ? title + " AI 模型设置 AI Skills 技能 在线 MCP 子代理 委派 文本转语音设置 数据备份 配置备份" : title;
        }
    }

    private static final Category[] HOME_CATEGORY_ORDER = {
            Category.BASIC, Category.INTERFACE, Category.FILTER, Category.COMPONENT_HIDE,
            Category.AUTOPLAY, Category.AUTO_REPLY, Category.AUTO_COMMENT, Category.STREAK,
            Category.COMMENT, Category.MESSAGE, Category.DOWNLOAD, Category.EXTENSION,
            Category.SPOOF, Category.ABOUT
    };

    private enum SearchDestination {
        AI(null), SPEECH(null), BACKUP(null), DEBUG_LOGS(null), INTERACTION(null),
        BASIC(Category.BASIC),
        DOWNLOAD(Category.DOWNLOAD), AUTO_COMMENT(Category.AUTO_COMMENT), AUTO_REPLY(Category.AUTO_REPLY),
        AUTOPLAY(Category.AUTOPLAY), FILTER(Category.FILTER), COMPONENT_HIDE(Category.COMPONENT_HIDE),
        STREAK(Category.STREAK), MESSAGE(Category.MESSAGE), GESTURES(Category.INTERFACE), COMMENT(Category.COMMENT),
        EXTENSION(Category.EXTENSION);
        final Category category;
        SearchDestination(Category category) { this.category = category; }
    }

    /** Shared navigation index for native and Miuix homes; IDs do not depend on translated labels. */
    private static final class SearchEntry {
        final String id, title, path, terms, targetTag;
        final SearchDestination destination;
        SearchEntry(String id, String title, String path, String terms, SearchDestination destination) {
            this(id, title, path, terms, destination, null);
        }
        SearchEntry(String id, String title, String path, String terms, SearchDestination destination, String targetTag) {
            this.id = id; this.title = title; this.path = path; this.terms = terms;
            this.destination = destination; this.targetTag = targetTag;
        }
        String searchText() { return title + " " + path + " " + terms; }
    }

    private static final class CategoryRow {
        final Category category;
        final View view;

        CategoryRow(Category category, View view) {
            this.category = category;
            this.view = view;
        }
    }

    private interface EnabledControl { void setEnabled(boolean enabled); }

    private static final class ToggleControl implements EnabledControl {
        private final java.util.function.Consumer<Boolean> checked;
        private final java.util.function.Consumer<Boolean> enabled;
        private final java.util.function.Consumer<View.OnLongClickListener> longClick;
        private final java.util.function.Consumer<String> summary;

        ToggleControl(java.util.function.Consumer<Boolean> checked,
                      java.util.function.Consumer<Boolean> enabled,
                      java.util.function.Consumer<View.OnLongClickListener> longClick,
                      java.util.function.Consumer<String> summary) {
            this.checked = checked;
            this.enabled = enabled;
            this.longClick = longClick;
            this.summary = summary;
        }

        void setChecked(boolean value) { checked.accept(value); }
        @Override public void setEnabled(boolean value) { enabled.accept(value); }
        void setOnLongClickListener(View.OnLongClickListener listener) { longClick.accept(listener); }
        void setSummary(String value) { summary.accept(value); }
    }

    private static final class OptionRow implements EnabledControl {
        final View view;
        private final java.util.function.Consumer<String> value;
        private final java.util.function.Consumer<Boolean> enabled;
        private final java.util.function.IntConsumer color;

        OptionRow(View view, java.util.function.Consumer<String> value,
                  java.util.function.Consumer<Boolean> enabled, java.util.function.IntConsumer color) {
            this.view = view;
            this.value = value;
            this.enabled = enabled;
            this.color = color;
        }

        void setValue(String text) { value.accept(text); }
        void setColor(int newColor) { color.accept(newColor); }
        @Override public void setEnabled(boolean newEnabled) { enabled.accept(newEnabled); }
    }

    private enum Filter { AD, LIVE, IMAGE, CARD, KEYWORD, DURATION, LIKES }
    private interface ValueListener { void onValue(boolean value); }
    private interface ValueTextListener { void onValue(String value); }
    private interface SettingsTransform { FeatureSettings apply(FeatureSettings current); }
}
