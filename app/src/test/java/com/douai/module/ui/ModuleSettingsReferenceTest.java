package com.douai.module.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.graphics.Rect;
import android.text.Layout;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.ListView;
import android.widget.Spinner;
import android.widget.Switch;
import android.widget.TextView;

import com.douai.module.config.FeatureSettings;
import com.douai.module.config.AiModelConfig;
import com.douai.module.config.AiModelSettings;
import com.douai.module.config.CommentAiSettings;
import com.douai.module.config.LoadedCommentAiSettings;
import com.douai.module.config.SidebarSettings;
import com.douai.module.config.LocalOptions;
import com.douai.module.config.SettingsStore;
import com.douai.module.config.ThirdPartyDownloadSettings;
import com.douai.module.config.VideoCropSettings;
import com.douai.module.config.LiquidGlassSettings;
import com.douai.module.diagnostics.DouAiLog;
import com.douai.module.feature.FollowListPager;
import com.douai.module.feature.FollowListSnapshot;
import com.douai.module.feature.NativeFollowLists;
import com.douai.module.feature.NativeMessagingHooks;
import com.douai.module.feature.ProfileListEntry;
import com.douai.module.scan.HostAdaptation;

import org.junit.After;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.shadows.ShadowToast;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.LockSupport;

import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;
import okhttp3.mockwebserver.SocketPolicy;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(manifest = Config.NONE, sdk = 35, packageName = "com.douai.module")
public final class ModuleSettingsReferenceTest {
    @Test public void sidebarSelectionDefaultsOffAndCanBeSavedWithNoVisibleEntries() {
        View page = openCategory("INTERFACE");
        Switch enabled = toggle(page, "首页右滑打开侧边栏");
        assertFalse(enabled.isChecked());
        enabled.setChecked(true);
        assertEquals(true, store.values.get(SidebarSettings.ENABLED));
        Switch showItems = toggle(page, "侧边栏显示项");
        assertTrue(showItems.isChecked());
        assertFalse(toggle(page, "保留常用功能").isChecked());
        option(page, "选择模块显示项").performClick();
        AlertDialog selection = (AlertDialog) ShadowDialog.getLatestDialog();
        bindDialogChoices(selection);
        ListView list = selection.getListView();
        assertEquals(23, list.getAdapter().getCount());
        for (int position = 0; position < list.getAdapter().getCount(); position++) {
            if (list.isItemChecked(position)) list.performItemClick(list.getAdapter().getView(position, null, list), position, position);
        }
        selection.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        ShadowLooper.idleMainLooper();
        assertEquals("", store.getString(SidebarSettings.ITEMS, "fallback"));
        assertTrue(SidebarSettings.selected(store).isEmpty());
        showItems.setChecked(false);
        assertEquals(false, store.values.get(SidebarSettings.ITEMS_ENABLED));
        assertEquals("", store.getString(SidebarSettings.ITEMS, "fallback"));
        showItems.setChecked(true);
        assertEquals(true, store.values.get(SidebarSettings.ITEMS_ENABLED));
        assertTrue(SidebarSettings.selected(store).isEmpty());
    }

    @Test public void sidebarHistoryEntryUsesTheSameDetailsSurfaceAndUnknownIdsDoNothing() {
        screen.openSidebarEntry("comment_history");
        Dialog history = ShadowDialog.getLatestDialog();
        assertTrue(history.isShowing());
        assertTrue(containsText(history.getWindow().getDecorView(), "评论历史记录"));
        screen.openSidebarEntry("unknown");
        assertSame(history, ShadowDialog.getLatestDialog());
        assertTrue(history.isShowing());
        screen.openSidebarEntry("module");
        assertFalse(history.isShowing());
    }

    private Activity activity;
    private MemoryStore store;
    private ModuleSettingsScreen screen;
    private View home;
    private NativeFollowLists followLists;

    @Before
    public void createScreen() {
        FollowListSnapshot.reset();
        activity = Robolectric.buildActivity(Activity.class).setup().get();
        store = new MemoryStore();
        screen = new ModuleSettingsScreen(activity, store);
        home = screen.createView();
        activity.setContentView(home);
    }

    @After
    public void closeScreen() {
        screen.dismissChildPages();
        if (followLists != null) followLists.close();
        FollowListSnapshot.reset();
        activity.finish();
    }

    @Test
    public void referenceSubpagesHaveExactItemOrderAndNoExtraInlineInputRows() {
        String[][] references = {
                {"BASIC", "去除启动和闪屏广告", "去除更新弹窗", "热更新", "去除青少年弹窗"},
                {"INTERFACE", "界面主题", "重力感应", "隐藏导航文字", "首页图标", "悬浮条", "隐藏拍摄+号图标", "隐藏上下黑边", "禁用双击点赞",
                        "不允许系统跳过已隐藏视频", "不允许中途插入视频", "拦截长按倍数启用场景",
                        "拦截系统长按手势", "长按事件", "双击事件", "沉浸式全屏",
                        "首页刷新确认", "首页右滑打开侧边栏", "侧边栏显示项", "选择模块显示项", "保留常用功能", "常用功能显示项"},
                {"FILTER", "过滤总开关", "整页筛空时保留原列表", "去广告开关", "去直播开关", "去推荐卡片开关",
                        "去推荐商家开关", "去商品/购物卡片开关", "去热点榜单卡开关", "去小游戏开关", "去长视频开关", "最长时长（秒）",
                        "最低点赞数（0不限制）", "去图集开关", "屏蔽关键词", "过滤短视频", "最短时长（秒）", "筛选预览"},
                {"DOWNLOAD", "启用下载菜单", "下载方式", "保存位置", "直接保存全部媒体", "自定义文件名", "文件名模板", "去除下载限制", "无水印下载图集或者视频"},
                {"AUTOPLAY", "自动滑动到下一个视频", "打开评论时,不滑动视频", "滑动智能判断上下",
                        "仅模块控制倍速", "自动倍速播放", "倍速数值", "锁定最高画质", "互动自动化"},
                {"AUTO_REPLY", "开启自动回复", "回复模式", "回复内容", "素材识别", "语音回复", "接收私聊", "私聊范围", "接收群聊", "群聊范围",
                        "接收评论回复", "接收弹幕回复", "每日最大回复数", "同一用户回复间隔（分钟）", "发送与记录"},
                {"AUTO_COMMENT", "开启自动评论", "评论模式", "评论内容", "语音评论", "作品范围", "素材识别",
                        "每日最大评论数", "同一作者评论间隔（分钟）", "发送与记录"},
                {"COMMENT", "评论自动添加后缀", "后缀内容", "替换语音文件", "评论语音文件",
                        "评论转语音", "文本转语音设置", "#长按发送转语音（全局）", "长按操作", "彩色评论", "彩色评论类型",
                        "接管评论 AI 解析", "评论解析模型", "作品解析提示词", "评论总结与提问模型", "评论总结提示词", "评论提问提示词"},
                {"STREAK", "自动续火花", "选择用户", "续火花内容", "续火花成功弹出Tip",
                        "续火花限制时间", "内容Api", "重试结果未知的续火花", "清空续火花记录"},
                {"MESSAGE", "消息防撤回", "自己撤回的消息", "对方撤回的消息", "撤回的背景色", "替换私聊语音",
                        "私聊语音文件", "自动文本转语音", "文本转语音设置"},
                {"SPOOF", "个人资料数量伪装", "获赞数量", "关注数量", "粉丝数量", "互关数量", "版本信息"},
                {"EXTENSION", "AI 模型设置", "AI Skills", "在线 MCP", "子代理", "文本转语音设置", "配置备份", "配置方案"}
        };
        for (String[] reference : references) {
            View page = openCategory(reference[0]);
            List<String> titles = settingTitles(page);
            assertEquals(reference[0], Arrays.asList(Arrays.copyOfRange(reference, 1, reference.length)),
                    titles);
            for (String title : titles) {
                assertFalse("Help entry for " + reference[0] + " → " + title, HelpContent.search(title).isEmpty());
            }
            assertEquals(reference[0] + " must open editors from a single row", 0,
                    collect(page, EditText.class).size());
            screen.dismissChildPages();
        }
    }

    @Test public void searchFindsMajorFeaturePagesAndOnlyNavigates() {
        Map<String, Object> saved = new HashMap<>(store.values);
        EditText search = home.findViewWithTag("settings.search");
        String[][] cases = {{"API Key", "ai", "扩展功能 > AI 模型设置", "settings.option.添加模型配置"},
                {"评论 AI 解析", "comment-ai", "评论相关 > 作品 AI 解析", "settings.toggle.接管评论 AI 解析"},
                {"评论总结提示词", "loaded-comment-summary-prompt", "评论相关 > 评论总结与提问", "settings.option.评论总结提示词"},
                {"允许 AI 使用抖音搜索", "manual-ai-search", "扩展功能 > AI 模型设置", "settings.toggle.允许 AI 使用抖音搜索"},
                {"minimax", "speech", "扩展功能 > 文本转语音设置", "settings.option.语音来源"},
                {"保存目录", "download-directory", "下载相关 > 保存位置", "settings.option.保存位置"},
                {"去水印", "download-watermark", "下载相关 > 无水印下载图集或者视频", "settings.toggle.无水印下载图集或者视频"},
                {"自动评论", "auto-comment", "自动评论 > 评论内容与作品范围", "settings.toggle.开启自动评论"},
                {"私信自动回复", "auto-reply", "自动回复 > 私聊与群聊", "settings.toggle.开启自动回复"},
                {"评论回复", "comment-reply", "自动回复 > 接收评论回复", "settings.toggle.接收评论回复"},
                {"弹幕回复", "danmaku-reply", "自动回复 > 接收弹幕回复", "settings.toggle.接收弹幕回复"},
                {"导入配置", "backup", "扩展功能 > 配置备份", "config.backup.import"},
                {"调试", "debug-logs", "关于 > 调试与日志", "debug.logs.enabled"},
                {"#长按", "hash-long-press-voice", "评论相关 > #长按发送转语音（全局）", "settings.toggle.#长按发送转语音（全局）"},
                {"仅模块控制倍速", "module-only-speed", "自动播放 > 仅模块控制倍速", "settings.toggle.仅模块控制倍速"},
                {"画质", "video-quality", "自动播放 > 锁定最高画质", "settings.toggle.锁定最高画质"}};
        for (String[] item : cases) {
            search.setText(item[0]);
            View result = home.findViewWithTag("settings.search.result." + item[1]);
            assertNotNull(item[0], result);
            assertEquals(View.VISIBLE, result.getVisibility());
            assertTrue(containsText(result, item[2]));
            result.performClick();
            Dialog destination = ShadowDialog.getLatestDialog();
            assertTrue(destination.isShowing());
            assertNotNull(destination.getWindow().getDecorView().findViewWithTag(item[3]));
            assertEquals(saved, store.values);
            screen.dismissChildPages();
        }
        search.setText("");
        assertEquals(View.GONE, home.findViewWithTag("settings.search.results").getVisibility());
        assertEquals(saved, store.values);
    }

    @Test public void downloadSearchScrollsToEachSpecificRowAndRestoresItsHighlight() {
        store.putBoolean("download_custom_name", true);
        EditText search = home.findViewWithTag("settings.search");
        String[][] targets = {{"download-mode", "settings.option.下载方式"},
                {"download-directory", "settings.option.保存位置"},
                {"download-name", "settings.option.文件名模板"},
                {"download-watermark", "settings.toggle.无水印下载图集或者视频"}};
        Map<String, Object> saved = new HashMap<>(store.values);
        for (String[] target : targets) {
            search.setText("下载");
            home.findViewWithTag("settings.search.result." + target[0]).performClick();
            Dialog dialog = ShadowDialog.getLatestDialog();
            View decor = dialog.getWindow().getDecorView();
            decor.measure(View.MeasureSpec.makeMeasureSpec(360, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(260, View.MeasureSpec.EXACTLY));
            decor.layout(0, 0, 360, 260);
            ShadowLooper.idleMainLooper();
            View row = decor.findViewWithTag(target[1]);
            if (row instanceof Switch) row = (View) row.getParent();
            assertEquals("settings.target." + target[0], row.getTag(com.douai.module.R.id.settings_search_target));
            assertTrue(target[0], row.isActivated());
            assertNotNull(row.getForeground());
            if ("download-watermark".equals(target[0])) {
                assertTrue(collect(decor, android.widget.ScrollView.class).get(0).getScrollY() > 0);
            }
            ShadowLooper.idleMainLooper(2, TimeUnit.SECONDS);
            assertFalse(row.isActivated());
            assertNull(row.getForeground());
            assertEquals(saved, store.values);
            screen.dismissChildPages();
        }
    }

    @Test public void searchLocatesHiddenParentsAndTheNewlyIndexedSettings() {
        searchSetting("文件名模板", "download-name", "settings.toggle.自定义文件名",
                "download-custom-name", "请先开启“自定义文件名”");
        searchSetting("评论语音文件", "comment-voice-file", "settings.toggle.替换语音文件",
                "comment-voice-replace", "请先开启“替换语音文件”");
        searchSetting("私聊语音文件", "message-voice-file", "settings.toggle.替换私聊语音",
                "message-voice-replace", "请先开启“替换私聊语音”");
        searchSetting("沉浸式全屏", "immersive", "settings.option.沉浸式全屏", "immersive", null);
        searchSetting("首页刷新确认", "refresh-confirm", "settings.toggle.首页刷新确认", "refresh-confirm", null);
        searchSetting("热更新", "hot-updates", "settings.option.热更新", "hot-updates", null);
        searchSetting("去除更新弹窗", "update-dialog", "settings.toggle.去除更新弹窗", "update-dialog", null);
        store.putString(ThirdPartyDownloadSettings.METHOD, ThirdPartyDownloadSettings.THIRD_PARTY);
        searchSetting("文件名模板", "download-name", "settings.option.下载方式", "download-mode", "当前使用第三方下载");
    }

    @Test public void searchFavoritesPersistAndOlderUnknownEntriesCanBeRemoved() {
        store.putString("settings_favorites", "missing-setting");
        home = screen.createView();
        activity.setContentView(home);
        assertNotNull(home.findViewWithTag("settings.favorite.result.missing-setting"));
        assertTrue(home.findViewWithTag("settings.favorite.toggle.missing-setting").performClick());
        assertEquals("", store.getString("settings_favorites", ""));
        EditText search = home.findViewWithTag("settings.search");
        search.setText("文件名模板");
        assertTrue(home.findViewWithTag("settings.favorite.toggle.download-name").performClick());
        assertEquals("download-name", store.getString("settings_favorites", ""));
        search.setText("");
        assertTrue(home.findViewWithTag("settings.favorite.result.download-name").performClick());
        View page = ShadowDialog.getLatestDialog().getWindow().getDecorView();
        assertNotNull(page.findViewWithTag("settings.toggle.自定义文件名"));
        assertFalse(store.getBoolean("download_custom_name", false));
        screen.dismissChildPages();
        assertTrue(home.findViewWithTag("settings.favorite.toggle.download-name").performClick());
        assertEquals(View.GONE, home.findViewWithTag("settings.search.results").getVisibility());
    }

    @Test public void filterPreviewCanBeOpenedWithTheFilterDisabled() {
        View filter = openCategory("FILTER");
        assertTrue(option(filter, "筛选预览").performClick());
        View page = ShadowDialog.getLatestDialog().getWindow().getDecorView();
        assertTrue(containsText(page, "暂无命中记录"));
        assertFalse(store.load().feedFilterEnabled);
    }

    @Test public void cropAndGravitySearchFollowTheCurrentParentWithoutEnablingIt() {
        HostAdaptation.Profile previous = HostAdaptation.currentProfile();
        try {
            for (HostAdaptation.Profile profile : new HostAdaptation.Profile[]{HostAdaptation.PROFILE_410, HostAdaptation.PROFILE_413}) {
                HostAdaptation.setCurrentProfile(profile);
                store.putBoolean(VideoCropSettings.ENABLED, false);
                searchSetting("黑边", "video-crop", "settings.toggle.隐藏上下黑边", "hide-black-edges", "请先开启");
                store.putBoolean(VideoCropSettings.ENABLED, true);
                searchSetting("裁剪", "video-crop", "settings.option.视频裁剪设置", "video-crop", null);
                searchSetting("裁切", "video-crop", "settings.option.视频裁剪设置", "video-crop", null);
                store.putString(LiquidGlassSettings.STYLE, LiquidGlassSettings.ORIGINAL);
                searchSetting("液态玻璃", "glass-theme", "settings.option.界面主题", "glass-theme", null);
                searchSetting("重力感应", "gravity", "settings.option.界面主题", "glass-theme", "请先在“界面主题”");
                store.putString(LiquidGlassSettings.STYLE, LiquidGlassSettings.LIQUID_GLASS);
                searchSetting("重力感应", "gravity", "settings.toggle.重力感应", "gravity", null);
            }
        } finally { HostAdaptation.setCurrentProfile(previous); }
    }

    @Test public void readingSearchDistinguishesTheSupportedVersionFromMissingHooksAndUnknownEvidence() {
        HostAdaptation.Profile previous = HostAdaptation.currentProfile();
        try {
            HostAdaptation.setCurrentProfile(HostAdaptation.PROFILE_410);
            searchSetting("断点续播", "resume-playback", "settings.option.断点续播", "resume-playback", null);
            searchSetting("作者独立倍速", "author-speed", "settings.toggle.作者独立倍速", "author-speed", null);
            DouAiLog.featureState("comment_tools", false, "unknown", "not_installed", "");
            searchSetting("转写", "comment-transcript", "settings.toggle.查看和复制语音转写", "comment-transcript", "安装状态尚未确认");
            DouAiLog.featureState("comment_tools", false, "unavailable", "installation_failed", "");
            searchSetting("查评论", "comment-search", "settings.toggle.在已加载评论中查找", "comment-search", "Hook 安装失败");
            DouAiLog.featureState("comment_tools", false, "supported", "installed", "");
            int before = ShadowToast.shownToastCount();
            searchSetting("搜索评论", "comment-search", "settings.toggle.在已加载评论中查找", "comment-search", null);
            assertEquals(before, ShadowToast.shownToastCount());
            for (HostAdaptation.Profile profile : new HostAdaptation.Profile[]{HostAdaptation.PROFILE_406,
                    HostAdaptation.PROFILE_408, HostAdaptation.PROFILE_413}) {
                HostAdaptation.setCurrentProfile(profile);
                if (profile == HostAdaptation.PROFILE_413) {
                    searchSetting("转写", "comment-transcript", "settings.toggle.查看和复制语音转写", "comment-transcript", null);
                    searchSetting("查评论", "comment-search", "settings.toggle.在已加载评论中查找", "comment-search", null);
                } else {
                    searchSetting("转写", "comment-transcript", "settings.option.长按操作", "comment-tools", "未适配“语音转写”");
                    searchSetting("查评论", "comment-search", "settings.option.长按操作", "comment-tools", "未适配“查找评论”");
                }
                if (profile == HostAdaptation.PROFILE_413) {
                    searchSetting("断点续播", "resume-playback", "settings.option.断点续播", "resume-playback", null);
                } else {
                    searchSetting("断点续播", "resume-playback", "settings.option.断点续播", null, "未适配“断点续播”");
                }
                if (profile == HostAdaptation.PROFILE_413) {
                    searchSetting("作者倍速", "author-speed", "settings.toggle.作者独立倍速", "author-speed", null);
                } else {
                    searchSetting("作者倍速", "author-speed", "settings.toggle.作者独立倍速", null, "未适配“作者独立倍速”");
                }
                if (profile != HostAdaptation.PROFILE_413) {
                    searchSetting("裁切", "video-crop", "settings.toggle.隐藏上下黑边", "hide-black-edges", "未适配分方向裁剪");
                    searchSetting("液态玻璃", "glass-theme", "settings.option.界面主题", "glass-theme", "未适配液态玻璃");
                }
            }
            HostAdaptation.setCurrentProfile(null);
            searchSetting("查评论", "comment-search", "settings.option.长按操作", "comment-tools", "尚未识别抖音版本");
        } finally { HostAdaptation.setCurrentProfile(previous); }
    }

    private void searchSetting(String query, String id, String tag, String target, String hint) {
        Map<String, Object> saved = new HashMap<>(store.values);
        FeatureSettings settings = store.load();
        EditText search = home.findViewWithTag("settings.search");
        search.setText(query);
        assertTrue(home.findViewWithTag("settings.search.result." + id).performClick());
        ShadowLooper.idleMainLooper();
        View decor = ShadowDialog.getLatestDialog().getWindow().getDecorView();
        View row = decor.findViewWithTag(tag);
        if (target == null) assertNull(tag, row);
        else {
            assertNotNull(tag, row);
            if (row instanceof Switch) row = (View) row.getParent();
            assertTrue(tag, row.isShown());
            assertEquals(query, "settings.target." + target, row.getTag(com.douai.module.R.id.settings_search_target));
        }
        if (hint != null) assertTrue(query, ShadowToast.getTextOfLatestToast().contains(hint));
        screen.dismissChildPages();
        ShadowLooper.idleMainLooper();
        assertEquals(query, search.getText().toString());
        assertEquals(query, saved, store.values);
        assertSame(query, settings, store.load());
    }

    @Test public void commentMainPageKeepsGlobalLongPressBesideTheExistingSpeechPage() {
        store.putBoolean("comment_tts", true);
        store.putBoolean("dm_tts", true);
        View comment = openCategory("COMMENT");
        assertNull(comment.findViewWithTag("settings.toggle.评论自动文本转语音"));
        Switch global = toggle(comment, "#长按发送转语音（全局）");
        assertFalse(global.isChecked());
        assertFalse(containsText(comment, "适用于私信、群聊和评论"));
        assertFalse(containsText(comment, "只发送语音，不发送文字"));
        global.setChecked(true);
        option(comment, "评论转语音").performClick();
        View page = ShadowDialog.getLatestDialog().getWindow().getDecorView();
        assertTrue(toggle(page, "评论自动文本转语音").isChecked());
        assertNull(page.findViewWithTag("settings.toggle.#长按发送转语音（全局）"));
        assertTrue(store.getBoolean("hash_long_press_voice", false));
        assertTrue(store.getBoolean("comment_tts", false));
        assertTrue(store.getBoolean("dm_tts", false));
    }

    @Test public void unavailableOfficialSearchTargetsExplainTheSelectedModeWithoutChangingIt() {
        store.putString(ThirdPartyDownloadSettings.METHOD, ThirdPartyDownloadSettings.THIRD_PARTY);
        Map<String, Object> saved = new HashMap<>(store.values);
        EditText search = home.findViewWithTag("settings.search");
        search.setText("去水印");
        home.findViewWithTag("settings.search.result.download-watermark").performClick();
        View decor = ShadowDialog.getLatestDialog().getWindow().getDecorView();
        View mode = decor.findViewWithTag("settings.option.下载方式");
        assertEquals("settings.target.download-mode", mode.getTag(com.douai.module.R.id.settings_search_target));
        assertNull(decor.findViewWithTag("settings.toggle.无水印下载图集或者视频"));
        assertTrue(org.robolectric.shadows.ShadowToast.getTextOfLatestToast().contains("当前使用第三方下载"));
        assertEquals(saved, store.values);
    }

    @Test public void closingTheScreenCancelsDeferredSearchFocusAndRejectsStaleNavigation() {
        EditText search = home.findViewWithTag("settings.search");
        search.setText("保存目录");
        View result = home.findViewWithTag("settings.search.result.download-directory");
        result.performClick();
        Dialog dialog = ShadowDialog.getLatestDialog();
        View row = dialog.getWindow().getDecorView().findViewWithTag("settings.option.保存位置");
        screen.close();
        ShadowLooper.idleMainLooper(3, TimeUnit.SECONDS);
        assertFalse(dialog.isShowing());
        assertFalse(row.isActivated());
        assertNull(row.getForeground());
        result.performClick();
        assertSame(dialog, ShadowDialog.getLatestDialog());
        assertFalse(dialog.isShowing());
    }

    @Test public void settingsSwitchRowsKeepCompactLabelsWithoutStaticDescriptions() {
        store.putString("playback_speed", "1.75");
        for (String category : new String[]{"BASIC", "INTERFACE", "FILTER", "DOWNLOAD", "AUTOPLAY",
                "AUTO_REPLY", "AUTO_COMMENT", "COMMENT", "STREAK", "MESSAGE", "SPOOF"}) {
            View page = openCategory(category);
            for (Switch control : collect(page, Switch.class)) {
                ViewGroup row = (ViewGroup) control.getParent();
                ViewGroup labels = (ViewGroup) row.getChildAt(0);
                int visibleLabels = 0;
                for (int index = 0; index < labels.getChildCount(); index++) {
                    if (labels.getChildAt(index).getVisibility() == View.VISIBLE) visibleLabels++;
                }
                boolean navigationLabels = "隐藏导航文字".contentEquals(control.getContentDescription());
                assertEquals(category + ": " + control.getContentDescription(), navigationLabels ? 2 : 1, visibleLabels);
                if (navigationLabels) assertEquals("无图标的位置保留文字", ((TextView) labels.getChildAt(1)).getText().toString());
            }
            if ("AUTOPLAY".equals(category)) {
                assertEquals("1.5x", ((TextView) page.findViewWithTag("settings.value.倍速数值")).getText().toString());
                assertFalse(containsText(page, "0.25 至 4"));
            }
            if ("AUTO_REPLY".equals(category)) {
                assertEquals("固定内容", ((TextView) page.findViewWithTag("settings.value.回复模式")).getText().toString());
            }
            screen.dismissChildPages();
        }
    }

    @Test public void compactFeatureRowsKeepTheirCurrentValuesVersionAndModelMetadata() throws Exception {
        MemoryStore desktopStore = new MemoryStore();
        desktopStore.inHost = false;
        ModuleSettingsScreen desktop = new ModuleSettingsScreen(activity, desktopStore);
        try {
            View desktopHome = desktop.createView();
            assertTrue(containsText(option(desktopHome, "关于"), com.douai.module.BuildConfig.VERSION_NAME));
            desktop.setFrameworkSyncStatus(false, "", "连接错误");
            assertTrue(containsText(desktopHome, "连接错误"));
        } finally { desktop.close(); }
        store.putBoolean("streak_enabled", true);
        store.putString("streak_targets", "101,102");
        View streak = openCategory("STREAK");
        assertEquals("已选择 2 人", settingValue(streak, "选择用户"));
        screen.dismissChildPages();
        ShadowLooper.idleMainLooper();
        store.putBoolean("copy_comment_text", true);
        View comments = openCategory("COMMENT");
        assertTrue(settingValue(comments, "长按操作").contains("复制评论"));
        assertFalse(containsText(option(comments, "长按操作"), "选择评论菜单中的工具"));
        assertFalse(containsText(option(comments, "文本转语音设置"), "配置语音来源、接口与音色"));
        screen.dismissChildPages();
        ShadowLooper.idleMainLooper();

        AiModelConfig configured = testAiProfile("help-only-model", "保留模型", "fixture-model061");
        new AiModelSettings(Arrays.asList(configured), configured.id).save(store);
        option(openCategory("EXTENSION"), "AI 模型设置").performClick();
        View models = ShadowDialog.getLatestDialog().getWindow().getDecorView();
        View model = models.findViewWithTag("ai.edit.help-only-model");
        assertNotNull(model);
        assertTrue(containsText(model, "fixture-model061"));
        assertFalse(containsText(models, "搜索资料会提供给本次所选模型"));
        assertEquals("fixture-model061", AiModelSettings.read(store).selected().modelName);
    }

    @Test public void compactAutomationKeepsPauseAndEmptyScopeStatesWithoutRuleDescriptions() {
        store.putBoolean(LocalOptions.COMMENT_REPLY_ENABLED, true);
        store.putBoolean("native_auto_reply", false);
        store.putString("reply_scope_mode", "whitelist");
        store.putString("reply_targets", "");
        store.putString("reply_scope_relations", "");
        store.putString("reply_filter_mode", "include");
        store.putString("reply_filter_keywords", "saved-keyword");
        store.putString("reply_filter_fields", "caption");
        View reply = openCategory("AUTO_REPLY");
        View receiving = (View) toggle(reply, "接收评论回复").getParent();
        assertTrue(containsText(receiving, "已暂停：自动回复未开启"));
        assertFalse(containsText(receiving, "私聊和群聊名单不适用"));
        option(reply, "私聊范围").performClick();
        AlertDialog scope = (AlertDialog) ShadowDialog.getLatestDialog();
        View page = scope.getWindow().getDecorView();
        assertTrue(containsText(page, "名单为空，不会回复任何私聊用户。"));
        assertEquals("saved-keyword", settingValue(page, "筛选关键词"));
        assertFalse(containsText(page, "所选关系或手选用户任一命中"));
        assertFalse(containsText(page, "消息筛选还需同时满足"));
        scope.dismiss();
        ShadowLooper.idleMainLooper();
        toggle(reply, "开启自动回复").setChecked(true);
        assertFalse(containsText(receiving, "已暂停"));
        assertTrue(store.getBoolean(LocalOptions.COMMENT_REPLY_ENABLED, false));
        assertEquals("", store.getString("reply_targets", ""));
        assertEquals("saved-keyword", store.getString("reply_filter_keywords", ""));
    }

    @Test public void thirdPartyDownloadsKeepDefaultBehaviorAboveTheirParserConfiguration() {
        store.putString(ThirdPartyDownloadSettings.METHOD, ThirdPartyDownloadSettings.THIRD_PARTY);
        store.putString(ThirdPartyDownloadSettings.SIGNATURE_MODE, ThirdPartyDownloadSettings.SIGNATURE_NONE);
        View page = openCategory("DOWNLOAD");
        assertEquals(Arrays.asList("启用下载菜单", "下载方式", "保存位置", "直接保存全部媒体",
                "GET 请求", "请求参数", "签名方式", "请求头", "响应样本", "下载字段", "文件命名字段", "测试 GET"),
                settingTitles(page));
        Switch direct = toggle(page, "直接保存全部媒体");
        assertFalse(direct.isChecked());
        assertFalse(containsText((View) direct.getParent(), "开启后解析成功即保存所选下载字段，不显示下载选择。"));
        direct.setChecked(true);
        assertTrue(toggle(page, "启用下载菜单").isChecked());
        assertTrue(store.load().downloadEnabled);
        assertTrue(store.getBoolean(ThirdPartyDownloadSettings.DIRECT, false));
        assertFalse(store.getBoolean(LocalOptions.OFFICIAL_DOWNLOAD_DIRECT, false));
        assertNull(page.findViewWithTag("settings.option.文件名模板"));
    }

    @Test
    public void automationLimitsAreSeparateTopLevelSettingsAndPersistIndependently() {
        View reply = openCategory("AUTO_REPLY");
        assertEquals("0", ((TextView) reply.findViewWithTag("settings.value.每日最大回复数")).getText().toString());
        assertEquals("0", ((TextView) reply.findViewWithTag("settings.value.同一用户回复间隔（分钟）")).getText().toString());
        assertNull(reply.findViewWithTag("settings.option.每日最大评论数"));
        assertNull(reply.findViewWithTag("settings.option.同一作者评论间隔（分钟）"));
        assertFalse(containsText(option(reply, "每日最大回复数"), "本地自然日"));
        assertFalse(containsText(option(reply, "同一用户回复间隔（分钟）"), "UID"));
        editOption(reply, "每日最大回复数", "120");
        editOption(reply, "同一用户回复间隔（分钟）", "15");
        assertFalse(store.values.containsKey("comment_daily_limit"));
        assertFalse(store.values.containsKey("comment_user_cooldown_minutes"));
        option(reply, "发送与记录").performClick();
        View replyDelivery = ShadowDialog.getLatestDialog().getWindow().getDecorView();
        assertNull(replyDelivery.findViewWithTag("settings.option.每日最大回复数"));
        assertNull(replyDelivery.findViewWithTag("settings.option.同一用户回复间隔（分钟）"));

        screen.dismissChildPages();
        View comment = openCategory("AUTO_COMMENT");
        assertEquals("0", ((TextView) comment.findViewWithTag("settings.value.每日最大评论数")).getText().toString());
        assertEquals("0", ((TextView) comment.findViewWithTag("settings.value.同一作者评论间隔（分钟）")).getText().toString());
        assertNull(comment.findViewWithTag("settings.option.每日最大回复数"));
        assertNull(comment.findViewWithTag("settings.option.同一用户回复间隔（分钟）"));
        editOption(comment, "每日最大评论数", "40");
        editOption(comment, "同一作者评论间隔（分钟）", "60");
        assertEquals("120", store.getString("reply_daily_limit", ""));
        assertEquals("15", store.getString("reply_user_cooldown_minutes", ""));
        assertEquals("40", store.getString("comment_daily_limit", ""));
        assertEquals("60", store.getString("comment_user_cooldown_minutes", ""));
        option(comment, "发送与记录").performClick();
        View commentDelivery = ShadowDialog.getLatestDialog().getWindow().getDecorView();
        assertNull(commentDelivery.findViewWithTag("settings.option.每日最大评论数"));
        assertNull(commentDelivery.findViewWithTag("settings.option.同一作者评论间隔（分钟）"));

        screen.dismissChildPages();
        reply = openCategory("AUTO_REPLY");
        assertEquals("120", ((TextView) reply.findViewWithTag("settings.value.每日最大回复数")).getText().toString());
        assertEquals("15", ((TextView) reply.findViewWithTag("settings.value.同一用户回复间隔（分钟）")).getText().toString());
        screen.dismissChildPages();
        comment = openCategory("AUTO_COMMENT");
        assertEquals("40", ((TextView) comment.findViewWithTag("settings.value.每日最大评论数")).getText().toString());
        assertEquals("60", ((TextView) comment.findViewWithTag("settings.value.同一作者评论间隔（分钟）")).getText().toString());
    }

    @Test public void automaticVoiceSwitchesDefaultOffAndPersistIndependently() {
        View reply = openCategory("AUTO_REPLY");
        assertFalse(toggle(reply, "语音回复").isChecked());
        toggle(reply, "语音回复").setChecked(true);
        assertTrue(store.getBoolean("reply_voice", false));
        assertFalse(store.getBoolean("comment_voice", false));
        screen.dismissChildPages();
        View comment = openCategory("AUTO_COMMENT");
        assertFalse(toggle(comment, "语音评论").isChecked());
        toggle(comment, "语音评论").setChecked(true);
        assertTrue(store.getBoolean("comment_voice", false));
        assertTrue(store.getBoolean("reply_voice", false));
    }

    @Test public void douyin413KeepsTheSavedVoiceReplyChoice() {
        HostAdaptation.Profile previous = HostAdaptation.currentProfile();
        HostAdaptation.setCurrentProfile(HostAdaptation.PROFILE_413);
        try {
            store.values.put(LocalOptions.REPLY_VOICE, true);
            View reply = openCategory("AUTO_REPLY");
            Switch voice = toggle(reply, "语音回复");
            assertTrue(voice.isChecked());
            assertFalse(containsText(reply, "关闭此项可使用文字评论回复"));
            voice.setChecked(false);
            assertFalse(store.getBoolean(LocalOptions.REPLY_VOICE, true));
        } finally {
            HostAdaptation.setCurrentProfile(previous);
        }
    }

    @Test
    public void automationLimitsRejectInvalidValuesAndAcceptZeroAndUpperBounds() {
        String[][] fields = {
                {"AUTO_REPLY", "每日最大回复数", "reply_daily_limit", "1000000"},
                {"AUTO_REPLY", "同一用户回复间隔（分钟）", "reply_user_cooldown_minutes", "525600"},
                {"AUTO_COMMENT", "每日最大评论数", "comment_daily_limit", "1000000"},
                {"AUTO_COMMENT", "同一作者评论间隔（分钟）", "comment_user_cooldown_minutes", "525600"}
        };
        for (String[] field : fields) {
            View page = openCategory(field[0]);
            editOption(page, field[1], "7");
            option(page, field[1]).performClick();
            AlertDialog editor = (AlertDialog) ShadowDialog.getLatestDialog();
            EditText input = editor.getWindow().getDecorView().findViewWithTag("settings.input." + field[1]);
            input.setInputType(android.text.InputType.TYPE_CLASS_TEXT);
            for (String invalid : Arrays.asList("", "-1", "+1", "1.5", "invalid", "2147483648",
                    Integer.toString(Integer.parseInt(field[3]) + 1))) {
                input.setText(invalid);
                editor.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
                ShadowLooper.idleMainLooper();
                assertTrue(field[1] + ": " + invalid, editor.isShowing());
                assertEquals(field[1] + ": " + invalid, "7", store.getString(field[2], ""));
                assertEquals("7", ((TextView) page.findViewWithTag("settings.value." + field[1])).getText().toString());
            }
            editor.dismiss();
            ShadowLooper.idleMainLooper();
            editOption(page, field[1], field[3]);
            assertEquals(field[3], store.getString(field[2], ""));
            editOption(page, field[1], "0");
            assertEquals("0", store.getString(field[2], ""));
            screen.dismissChildPages();
        }
    }

    @Test
    public void filterMasterCanBeDisabledAndReenabledWithoutUnlockingUnavailableItems() {
        View page = openCategory("FILTER");
        Switch master = toggle(page, "过滤总开关");
        Switch ads = toggle(page, "去广告开关");
        View keyword = option(page, "屏蔽关键词");
        assertFalse(master.isChecked());
        assertTrue(master.isEnabled());
        assertFalse(ads.isEnabled());
        assertFalse(keyword.isEnabled());

        master.setChecked(true);
        assertTrue(store.load().feedFilterEnabled);
        assertTrue(ads.isEnabled());
        assertTrue(keyword.isEnabled());
        ads.setChecked(true);
        assertUnavailableFiltersRemainDisabled(page);

        master.setChecked(false);
        assertFalse(store.load().feedFilterEnabled);
        assertTrue(master.isEnabled());
        assertFalse(ads.isEnabled());
        assertFalse(keyword.isEnabled());
        assertTrue(ads.isChecked());
        master.setChecked(true);
        assertTrue(master.isEnabled());
        assertTrue(ads.isEnabled());
        assertTrue(keyword.isEnabled());
        assertTrue(store.load().hideAds);
        assertUnavailableFiltersRemainDisabled(page);
    }

    @Test
    public void recommendationCardsAndMerchantsSaveIndependentlyAcrossOtherEdits() {
        View page = openCategory("FILTER");
        toggle(page, "过滤总开关").setChecked(true);
        Switch cards = toggle(page, "去推荐卡片开关");
        Switch merchants = toggle(page, "去推荐商家开关");
        cards.setChecked(true);
        assertTrue(store.load().hideRecommendationCards);
        assertFalse(store.load().hideRecommendationMerchants);

        merchants.setChecked(true);
        cards.setChecked(false);
        assertFalse(store.load().hideRecommendationCards);
        assertTrue(store.load().hideRecommendationMerchants);
        toggle(page, "去图集开关").setChecked(true);
        editOption(page, "屏蔽关键词", "广告,测试");
        screen.dismissChildPages();
        View download = openCategory("DOWNLOAD");
        toggle(download, "启用下载菜单").setChecked(true);
        toggle(download, "无水印下载图集或者视频").setChecked(true);
        screen.dismissChildPages();

        assertFalse(store.load().hideRecommendationCards);
        assertTrue(store.load().hideRecommendationMerchants);
        assertTrue(store.load().hideImagePosts);
        assertEquals("广告,测试", store.load().keyword);
        assertTrue(store.load().downloadEnabled);
        assertTrue(store.load().removeWatermark);
        View reopened = openCategory("FILTER");
        assertFalse(toggle(reopened, "去推荐卡片开关").isChecked());
        assertTrue(toggle(reopened, "去推荐商家开关").isChecked());
    }

    @Test
    public void productAndHotspotCardFiltersPersistIndependently() {
        View page = openCategory("FILTER");
        toggle(page, "过滤总开关").setChecked(true);
        Switch product = toggle(page, "去商品/购物卡片开关");
        Switch hotspot = toggle(page, "去热点榜单卡开关");
        product.setChecked(true);
        assertTrue(store.getBoolean("hide_product_cards", false));
        assertFalse(store.getBoolean("hide_hotspot_rank_cards", false));

        hotspot.setChecked(true);
        product.setChecked(false);
        screen.dismissChildPages();
        View reopened = openCategory("FILTER");
        assertFalse(toggle(reopened, "去商品/购物卡片开关").isChecked());
        assertTrue(toggle(reopened, "去热点榜单卡开关").isChecked());
        toggle(reopened, "过滤总开关").setChecked(false);
        assertTrue(store.getBoolean("hide_hotspot_rank_cards", false));
        toggle(reopened, "过滤总开关").setChecked(true);
        assertTrue(toggle(reopened, "去热点榜单卡开关").isChecked());
    }

    @Test
    public void playbackSpeedUsesSevenChoicesAndNormalizesTheLegacySelectionWithoutWritingOnRender() {
        store.putString("playback_speed", "2.75");
        View page = openCategory("AUTOPLAY");
        assertEquals("3x", ((TextView) page.findViewWithTag("settings.value.倍速数值")).getText().toString());
        assertEquals("2.75", store.getString("playback_speed", ""));

        option(page, "倍速数值").performClick();
        AlertDialog editor = (AlertDialog) ShadowDialog.getLatestDialog();
        assertTrue(collect(editor.getWindow().getDecorView(), EditText.class).isEmpty());
        ListView list = editor.getListView();
        assertEquals(7, list.getCount());
        assertEquals(Arrays.asList("0.75x", "1x", "1.25x", "1.5x", "2x", "3x", "4x"),
                java.util.stream.IntStream.range(0, list.getCount()).mapToObj(index -> list.getItemAtPosition(index).toString())
                        .collect(java.util.stream.Collectors.toList()));
        assertTrue(list.isItemChecked(5));
        assertFalse(list.isItemChecked(0));
        assertEquals("2.75", store.getString("playback_speed", ""));
        list.performItemClick(null, 6, list.getAdapter().getItemId(6));
        assertFalse(editor.isShowing());
        assertEquals("4", store.getString("playback_speed", ""));
        assertEquals("4x", ((TextView) page.findViewWithTag("settings.value.倍速数值")).getText().toString());
    }

    @Test public void playbackSpeedDefaultsToTwoAndInvalidLegacyTextDoesNotSelectTheFirstChoice() {
        View page = openCategory("AUTOPLAY");
        assertEquals("2x", ((TextView) page.findViewWithTag("settings.value.倍速数值")).getText().toString());
        assertFalse(toggle(page, "仅模块控制倍速").isChecked());
        assertTrue(store.values.isEmpty());
        screen.dismissChildPages();
        store.putString("playback_speed", "not-a-speed");
        page = openCategory("AUTOPLAY");
        option(page, "倍速数值").performClick();
        AlertDialog choices = (AlertDialog) ShadowDialog.getLatestDialog();
        assertTrue(choices.getListView().isItemChecked(4));
        assertFalse(choices.getListView().isItemChecked(0));
        choices.getButton(AlertDialog.BUTTON_NEGATIVE).performClick();
        assertEquals("not-a-speed", store.getString("playback_speed", ""));
    }

    @Test public void moduleOnlySpeedKeepsRawAutomaticAndLongPressChoicesWhileShowingEffectiveControls() {
        store.putBoolean("auto_speed", true);
        store.putBoolean("block_long_press_speed", false);
        store.putBoolean(LocalOptions.INTERCEPT_NATIVE_LONG_PRESS, true);
        View playback = openCategory("AUTOPLAY");
        Switch mode = toggle(playback, "仅模块控制倍速");
        assertFalse(mode.isChecked());
        assertTrue(toggle(playback, "自动倍速播放").isEnabled());
        mode.setChecked(true);
        assertTrue(store.getBoolean(LocalOptions.MODULE_ONLY_SPEED, false));
        Switch automatic = toggle(playback, "自动倍速播放");
        assertTrue(automatic.isChecked());
        assertFalse(automatic.isEnabled());
        assertTrue(containsText(playback, "仅模块模式优先"));
        assertTrue(store.getBoolean("auto_speed", false));
        screen.dismissChildPages();

        View gestures = openCategory("INTERFACE");
        for (String title : new String[]{"拦截长按倍数启用场景", "拦截系统长按手势"}) {
            assertTrue(toggle(gestures, title).isChecked());
            assertFalse(toggle(gestures, title).isEnabled());
        }
        assertTrue(containsText(gestures, "由仅模块控制倍速启用"));
        assertFalse(store.getBoolean("block_long_press_speed", true));
        assertTrue(store.getBoolean(LocalOptions.INTERCEPT_NATIVE_LONG_PRESS, false));
        screen.dismissChildPages();

        playback = openCategory("AUTOPLAY");
        toggle(playback, "仅模块控制倍速").setChecked(false);
        assertFalse(store.getBoolean(LocalOptions.MODULE_ONLY_SPEED, true));
        assertTrue(toggle(playback, "自动倍速播放").isChecked());
        assertTrue(toggle(playback, "自动倍速播放").isEnabled());
        screen.dismissChildPages();
        gestures = openCategory("INTERFACE");
        assertFalse(toggle(gestures, "拦截长按倍数启用场景").isChecked());
        assertTrue(toggle(gestures, "拦截长按倍数启用场景").isEnabled());
        assertTrue(toggle(gestures, "拦截系统长按手势").isChecked());
        assertTrue(toggle(gestures, "拦截系统长按手势").isEnabled());
    }

    @Test
    public void thresholdAndKeywordRowsActivateOnlyForConfiguredValues() {
        View page = openCategory("FILTER");
        toggle(page, "过滤总开关").setChecked(true);
        editOption(page, "最低点赞数（0不限制）", "120");
        assertTrue(store.load().minimumLikesEnabled);
        assertEquals(120, store.load().minimumLikeCount);
        editOption(page, "屏蔽关键词", "  美食,广告  ");
        assertTrue(store.load().keywordFilterEnabled);
        assertEquals("美食,广告", store.load().keyword);
        assertEquals(120, store.load().minimumLikeCount);
        editOption(page, "最低点赞数（0不限制）", "0");
        assertFalse(store.load().minimumLikesEnabled);
        assertTrue(store.load().keywordFilterEnabled);
        editOption(page, "屏蔽关键词", "  ");
        assertFalse(store.load().keywordFilterEnabled);
        assertEquals("", store.load().keyword);
        assertTrue(store.load().feedFilterEnabled);
        assertFalse(store.load().minimumDurationEnabled);
    }

    @Test
    public void nativeReplyRemainsOffByDefaultAndDoesNotMigrateDraftEnablement() {
        View page = openCategory("AUTO_REPLY");
        Switch master = toggle(page, "开启自动回复");
        View preset = option(page, "回复内容");
        assertFalse(master.isChecked());
        assertFalse(store.load().automationEnabled);
        assertFalse(store.load().autoMessageEnabled);
        assertTrue(preset.isEnabled());
        assertFalse(store.getBoolean("native_auto_reply", false));

        master.setChecked(true);
        assertTrue(preset.isEnabled());
        assertFalse(store.load().autoMessageEnabled);
        assertTrue(store.getBoolean("native_auto_reply", false));
        assertTrue(store.load().automationEnabled);
        preset.performClick();
        Dialog replyContents = ShadowDialog.getLatestDialog();
        editOption(replyContents.getWindow().getDecorView(), "固定回复内容", "已收到，稍后回复");
        replyContents.dismiss();
        assertEquals("已收到，稍后回复", store.getString("auto_message_text", ""));
        assertTrue(option(page, "私聊范围").isEnabled());
        assertTrue(toggle(page, "接收私聊").isChecked());
        assertFalse(toggle(page, "接收群聊").isChecked());
        assertEquals(View.GONE, option(page, "群聊范围").getVisibility());
        assertTrue(option(page, "发送与记录").isEnabled());
        assertTrue(option(page, "回复模式").isEnabled());
        assertTrue(option(page, "回复模式").isEnabled());

        master.setChecked(false);
        assertTrue(master.isEnabled());
        assertTrue(preset.isEnabled());
        assertFalse(store.getBoolean("native_auto_reply", true));
        assertFalse(store.load().autoMessageEnabled);
        master.setChecked(true);
        assertTrue(preset.isEnabled());
        assertEquals("已收到，稍后回复", store.getString("auto_message_text", ""));
        assertFalse(store.load().autoCommentEnabled);
    }

    @Test public void automationScopeModeRelationsFieldsAndKeywordsPersistIndependently() {
        View reply = openCategory("AUTO_REPLY");
        assertEquals("", store.getString("reply_scope_mode", ""));
        assertEquals("", store.getString("reply_scope_relations", ""));
        assertFalse(store.getBoolean("reply_group_chats", false));
        assertTrue(store.getBoolean("reply_private_chats", true));
        store.putString("reply_scope_mode", "whitelist");
        store.putString("reply_scope_keywords", "旧关键词");
        store.putString("reply_scope_mode", "blacklist");
        store.putString("reply_scope_relations", "following,strangers");
        store.putString("reply_scope_fields", "author,title");
        option(reply, "私聊范围").performClick();
        View scope = ShadowDialog.getLatestDialog().getWindow().getDecorView();
        assertEquals("exclude", store.getString("reply_filter_mode", ""));
        assertEquals("author,caption", store.getString("reply_filter_fields", ""));
        editOption(scope, "筛选关键词", "发送者词, 消息词");
        assertEquals("旧关键词", store.getString("reply_scope_keywords", ""));
        assertEquals("发送者词, 消息词", store.getString("reply_filter_keywords", ""));
        screen.dismissChildPages();
        View comment = openCategory("AUTO_COMMENT");
        assertEquals("all", store.getString("comment_scope_mode", "all"));
        assertEquals("", store.getString("comment_scope_users", ""));
        store.putString("comment_scope_mode", "whitelist");
        store.putString("comment_scope_relations", "followers");
        store.putString("comment_scope_fields", "caption");
        store.putString("comment_scope_keywords", "茶,咖啡");
        assertEquals("blacklist", store.getString("reply_scope_mode", ""));
        assertEquals("following,strangers", store.getString("reply_scope_relations", ""));
        assertEquals("author,title", store.getString("reply_scope_fields", ""));
        assertEquals("茶,咖啡", store.getString("comment_scope_keywords", ""));
        option(comment, "素材识别").performClick();
        assertTrue(toggle(ShadowDialog.getLatestDialog().getWindow().getDecorView(), "识别图片").isChecked());
    }

    @Test public void groupSettingsPersistConversationScopeAndReplyModeIndependentlyOfPrivateScope() throws Exception {
        installFollowingProfiles(2);
        store.putString("reply_scope_mode", "blacklist");
        store.putString("reply_targets", "123");
        store.putString("reply_scope_relations", "following");
        store.putString("reply_scope_keywords", "茶");
        View reply = openCategory("AUTO_REPLY");
        toggle(reply, "接收群聊").setChecked(true);
        option(reply, "群聊范围").performClick();
        Dialog groups = ShadowDialog.getLatestDialog();
        View page = groups.getWindow().getDecorView();
        assertEquals(Arrays.asList("群聊范围", "触发条件"), settingTitles(page));

        option(page, "群聊范围").performClick();
        AlertDialog scope = (AlertDialog) ShadowDialog.getLatestDialog();
        assertTrue(scope.getListView().isItemChecked(0));
        scope.getListView().performItemClick(null, 1, 1);
        assertEquals("whitelist", store.getString("reply_group_scope_mode", ""));
        assertNotNull(page.findViewWithTag("settings.option.选择群聊"));

        option(page, "触发条件").performClick();
        AlertDialog mode = (AlertDialog) ShadowDialog.getLatestDialog();
        assertTrue(mode.getListView().isItemChecked(0));
        mode.getListView().performItemClick(null, 1, 1);
        assertEquals("selected", store.getString("reply_group_mode", ""));
        option(page, "选择成员").performClick();
        AlertDialog members = (AlertDialog) ShadowDialog.getLatestDialog();
        assertUserDirectory(members.getWindow().getDecorView());
        togglePickerUser(members, "1000");
        togglePickerUser(members, "1001");
        assertEquals("刷新", members.getButton(AlertDialog.BUTTON_NEUTRAL).getText().toString());
        members.getButton(AlertDialog.BUTTON_NEUTRAL).performClick();
        org.robolectric.shadows.ShadowLooper.idleMainLooper();
        assertSame(members, ShadowDialog.getLatestDialog());
        assertTrue(members.isShowing());
        assertEquals("", store.getString("reply_group_members", ""));
        members.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        org.robolectric.shadows.ShadowLooper.idleMainLooper();
        assertEquals("1000,1001", store.getString("reply_group_members", ""));
        assertTrue(settingValue(page, "选择成员").contains("2"));
        assertTrue(settingValue(page, "选择成员").contains("人"));
        assertFalse(settingValue(page, "选择成员").contains("1000"));

        option(page, "触发条件").performClick();
        mode = (AlertDialog) ShadowDialog.getLatestDialog();
        mode.getListView().performItemClick(null, 2, 2);
        assertEquals("mentions", store.getString("reply_group_mode", ""));
        assertNull(page.findViewWithTag("settings.option.选择成员"));
        assertEquals("blacklist", store.getString("reply_scope_mode", ""));
        assertEquals("123", store.getString("reply_targets", ""));
        assertEquals("following", store.getString("reply_scope_relations", ""));
        assertEquals("茶", store.getString("reply_scope_keywords", ""));
        assertEquals("1000,1001", store.getString("reply_group_members", ""));
        assertTrue(groups.isShowing());
    }

    @Test public void identityScopesExposeOnlyRelevantSelectableListsAndPreserveHiddenRules() {
        for (String kind : new String[]{"reply", "comment"}) {
            screen.dismissChildPages();
            boolean reply = "reply".equals(kind);
            String key = reply ? "reply_targets" : "comment_scope_users";
            String picker = reply ? "选择用户" : "选择作者";
            String excluded = reply ? "排除用户" : "排除作者";
            store.putString(kind + "_scope_mode", "all");
            store.putString(kind + "_scope_relations", "following,strangers");
            store.putString(key, "1000");
            View owner = openCategory(reply ? "AUTO_REPLY" : "AUTO_COMMENT");
            option(owner, reply ? "私聊范围" : "作品范围").performClick();
            View page = ShadowDialog.getLatestDialog().getWindow().getDecorView();
            assertNull("Read-only browsing must not impersonate a selection", page.findViewWithTag("settings.option.关注与粉丝名单"));
            assertNull(page.findViewWithTag("settings.option." + picker));
            assertNull(page.findViewWithTag("settings.option." + excluded));
            assertNull(page.findViewWithTag("settings.option.关注关系"));
            option(page, reply ? "用户范围" : "作者范围").performClick();
            AlertDialog modes = (AlertDialog) ShadowDialog.getLatestDialog();
            assertEquals(Arrays.asList("全部", "仅名单内", "排除名单内"), Arrays.asList(
                    modes.getListView().getAdapter().getItem(0).toString(), modes.getListView().getAdapter().getItem(1).toString(),
                    modes.getListView().getAdapter().getItem(2).toString()));
            modes.getListView().performItemClick(null, 1, 1);
            ShadowLooper.idleMainLooper();
            assertEquals("whitelist", store.getString(kind + "_scope_mode", ""));
            assertNotNull(page.findViewWithTag("settings.option." + picker));
            assertTrue(settingValue(page, picker).contains("1"));
            assertTrue(settingValue(page, picker).contains("人"));
            assertFalse(settingValue(page, picker).contains("1000"));
            assertFalse("The matching rule explanation belongs in help", containsText(page, "任一"));
            option(page, "关注关系").performClick();
            AlertDialog relations = (AlertDialog) ShadowDialog.getLatestDialog();
            assertEquals("互不关注", relations.getListView().getAdapter().getItem(2).toString());
            relations.getButton(AlertDialog.BUTTON_NEGATIVE).performClick();
            option(page, reply ? "用户范围" : "作者范围").performClick();
            ((AlertDialog) ShadowDialog.getLatestDialog()).getListView().performItemClick(null, 2, 2);
            assertNotNull(page.findViewWithTag("settings.option." + excluded));
            assertNull(page.findViewWithTag("settings.option." + picker));
            assertEquals("blacklist", store.getString(kind + "_scope_mode", ""));
            option(page, reply ? "用户范围" : "作者范围").performClick();
            ((AlertDialog) ShadowDialog.getLatestDialog()).getListView().performItemClick(null, 0, 0);
            assertNull(page.findViewWithTag("settings.option." + excluded));
            assertEquals("1000", store.getString(key, ""));
            assertEquals("following,strangers", store.getString(kind + "_scope_relations", ""));
        }
    }

    @Test public void userAndAuthorSelectionsCommitOnceOnlyOnSaveAndRefreshTheirParentSummaries() throws Exception {
        installFollowingProfiles(2);
        for (String kind : new String[]{"reply", "comment"}) {
            screen.dismissChildPages();
            boolean reply = "reply".equals(kind);
            String key = reply ? "reply_targets" : "comment_scope_users";
            String title = reply ? "选择用户" : "选择作者";
            String parentTitle = reply ? "私聊范围" : "作品范围";
            store.putString(kind + "_scope_mode", "whitelist");
            store.putString(kind + "_filter_mode", "include");
            store.putString(kind + "_filter_keywords", "茶");
            store.putString(kind + "_filter_fields", "caption");
            store.putString(key, "1000");
            int writes = store.stringWrites.getOrDefault(key, 0);
            View owner = openCategory(reply ? "AUTO_REPLY" : "AUTO_COMMENT");
            option(owner, parentTitle).performClick();
            View page = ShadowDialog.getLatestDialog().getWindow().getDecorView();
            for (boolean back : new boolean[]{false, true}) {
                option(page, title).performClick(); ShadowLooper.idleMainLooper();
                AlertDialog picker = (AlertDialog) ShadowDialog.getLatestDialog();
                togglePickerUser(picker, "1001");
                assertEquals("1000", store.getString(key, ""));
                assertEquals("刷新", picker.getButton(AlertDialog.BUTTON_NEUTRAL).getText().toString());
                picker.getButton(AlertDialog.BUTTON_NEUTRAL).performClick();
                assertTrue(picker.isShowing());
                assertEquals(writes, (int) store.stringWrites.getOrDefault(key, 0));
                if (back) picker.cancel(); else picker.getButton(AlertDialog.BUTTON_NEGATIVE).performClick();
                ShadowLooper.idleMainLooper();
                assertEquals("1000", store.getString(key, ""));
                assertEquals(writes, (int) store.stringWrites.getOrDefault(key, 0));
            }
            option(page, title).performClick(); ShadowLooper.idleMainLooper();
            AlertDialog picker = (AlertDialog) ShadowDialog.getLatestDialog();
            assertEquals(java.util.Collections.singleton("1000"), ((MemberListView) picker.getWindow().getDecorView()
                    .findViewWithTag("settings.followLists.members").getParent()).selected());
            togglePickerUser(picker, "1001");
            picker.getButton(AlertDialog.BUTTON_POSITIVE).performClick(); ShadowLooper.idleMainLooper();
            assertEquals(new java.util.LinkedHashSet<>(Arrays.asList("1000", "1001")),
                    com.douai.module.feature.AutomationScopePolicy.targets(store.getString(key, "")));
            assertEquals(writes + 1, (int) store.stringWrites.getOrDefault(key, 0));
            assertTrue(settingValue(page, title).contains("2"));
            assertTrue(settingValue(page, title).contains("人"));
            assertFalse(settingValue(page, title).contains("1000"));
            assertTrue(containsText(option(owner, parentTitle), "仅名单内"));
            assertTrue(containsText(option(owner, parentTitle), "关键词"));
        }
    }

    @Test public void disabledChannelsHideTheirRangesAndKeepPresetValuesAndCommentReplyScopeClear() {
        store.putString("reply_targets", "1000");
        store.putString("reply_group_targets", "group101");
        store.putString("reply_group_members", "1001");
        View page = openCategory("AUTO_REPLY");
        assertEquals(View.GONE, option(page, "群聊范围").getVisibility());
        toggle(page, "接收私聊").setChecked(false);
        assertEquals(View.GONE, option(page, "私聊范围").getVisibility());
        toggle(page, "接收群聊").setChecked(true);
        assertEquals(View.VISIBLE, option(page, "群聊范围").getVisibility());
        toggle(page, "接收私聊").setChecked(true);
        assertEquals(View.VISIBLE, option(page, "私聊范围").getVisibility());
        toggle(page, "开启自动回复").setChecked(false);
        assertTrue(option(page, "私聊范围").isEnabled());
        assertEquals("1000", store.getString("reply_targets", ""));
        assertEquals("group101", store.getString("reply_group_targets", ""));
        assertEquals("1001", store.getString("reply_group_members", ""));
        assertFalse(containsText((View) toggle(page, "接收评论回复").getParent(), "私聊和群聊名单不适用"));
    }

    @Test public void scopeKeywordTextRemainsDraftUntilItsExplicitSave() {
        store.putString("reply_scope_mode", "all");
        store.putString("reply_filter_mode", "include");
        store.putString("reply_filter_keywords", "原关键词");
        View owner = openCategory("AUTO_REPLY");
        option(owner, "私聊范围").performClick();
        View page = ShadowDialog.getLatestDialog().getWindow().getDecorView();
        int writes = store.stringWrites.getOrDefault("reply_filter_keywords", 0);
        option(page, "筛选关键词").performClick();
        AlertDialog editor = (AlertDialog) ShadowDialog.getLatestDialog();
        setEditorInput(editor, "筛选关键词", "未保存关键词");
        editor.cancel(); ShadowLooper.idleMainLooper();
        assertEquals("原关键词", store.getString("reply_filter_keywords", ""));
        assertEquals(writes, (int) store.stringWrites.getOrDefault("reply_filter_keywords", 0));
        option(page, "筛选关键词").performClick();
        editor = (AlertDialog) ShadowDialog.getLatestDialog();
        setEditorInput(editor, "筛选关键词", "新关键词");
        editor.getButton(AlertDialog.BUTTON_POSITIVE).performClick(); ShadowLooper.idleMainLooper();
        assertEquals("新关键词", store.getString("reply_filter_keywords", ""));
        assertEquals(writes + 1, (int) store.stringWrites.getOrDefault("reply_filter_keywords", 0));
        assertEquals("新关键词", settingValue(page, "筛选关键词"));
    }

    @Test public void groupExclusionPickerKeepsConversationIdentityAndConditionalMemberRules() {
        store.putBoolean("reply_group_chats", true);
        store.putString("reply_group_scope_mode", "blacklist");
        store.putString("reply_group_targets", "group101");
        store.putString("reply_group_members", "1001");
        option(openCategory("AUTO_REPLY"), "群聊范围").performClick();
        View page = ShadowDialog.getLatestDialog().getWindow().getDecorView();
        assertNull(page.findViewWithTag("settings.option.选择群聊"));
        option(page, "排除群聊").performClick();
        AlertDialog choices = (AlertDialog) ShadowDialog.getLatestDialog();
        ListView list = choices.getWindow().getDecorView().findViewWithTag("settings.followLists.members");
        assertNotNull(list); assertNoUserDirectory(choices.getWindow().getDecorView());
        ProfileListEntry entry = (ProfileListEntry) list.getAdapter().getItem(0);
        assertTrue("Exclusion titles must not turn conversation IDs into user IDs", entry.conversation);
        assertEquals("group101", entry.uid);
        choices.getButton(AlertDialog.BUTTON_NEGATIVE).performClick();
        option(page, "触发条件").performClick();
        ((AlertDialog) ShadowDialog.getLatestDialog()).getListView().performItemClick(null, 1, 1);
        assertNotNull(page.findViewWithTag("settings.option.选择成员"));
        option(page, "触发条件").performClick();
        ((AlertDialog) ShadowDialog.getLatestDialog()).getListView().performItemClick(null, 2, 2);
        assertNull(page.findViewWithTag("settings.option.选择成员"));
        assertEquals("1001", store.getString("reply_group_members", ""));
        assertEquals("group101", store.getString("reply_group_targets", ""));
    }

    private static String settingValue(View page, String title) {
        TextView value = page.findViewWithTag("settings.value." + title);
        assertNotNull("Missing value for " + title, value);
        return value.getText().toString();
    }

    private static void togglePickerUser(AlertDialog picker, String uid) {
        View page = picker.getWindow().getDecorView();
        ((EditText) page.findViewWithTag("settings.followLists.search")).setText(uid);
        ListView list = page.findViewWithTag("settings.followLists.members");
        assertEquals(1, list.getAdapter().getCount());
        assertEquals(uid, ((ProfileListEntry) list.getAdapter().getItem(0)).uid);
        list.getAdapter().getView(0, null, list).performClick();
    }

    @Test public void groupMemberPickerUsesTheSameAggregateFiltersAndSavesOnlyMemberUids() throws Exception {
        installFollowingProfiles(1);
        installFollowers(java.util.Collections.emptyMap());
        java.lang.reflect.Field groupMembers = NativeMessagingHooks.class.getDeclaredField("groupMembers");
        groupMembers.setAccessible(true);
        Object previousMembers = groupMembers.get(null);
        try {
            groupMembers.set(null, java.util.Collections.singletonMap("group101",
                    java.util.Collections.singletonMap("777", new ProfileListEntry("777", "Group member", "", "member.dy"))));
            store.putString("reply_group_members", "777");
            store.putString("reply_group_targets", "group101");
            store.putString("reply_targets", "202");
            AlertDialog choices = openUserPicker("group-member");
            View page = choices.getWindow().getDecorView();
            Spinner scope = assertUserDirectory(page);
            ListView list = page.findViewWithTag("settings.followLists.members");
            assertEquals(new java.util.LinkedHashSet<>(Arrays.asList("777", "1000")), userUids(list));
            scope.setSelection(1);
            ShadowLooper.idleMainLooper();
            assertEquals(java.util.Collections.singleton("777"), userUids(list));
            list.getAdapter().getView(0, null, list).performClick();
            scope.setSelection(2);
            ShadowLooper.idleMainLooper();
            assertEquals(java.util.Collections.singleton("1000"), userUids(list));
            list.getAdapter().getView(0, null, list).performClick();
            scope.setSelection(0);
            ShadowLooper.idleMainLooper();
            assertEquals(java.util.Collections.singleton("1000"), ((MemberListView) list.getParent()).selected());
            choices.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
            ShadowLooper.idleMainLooper();
            assertEquals("1000", store.getString("reply_group_members", ""));
            assertEquals("group101", store.getString("reply_group_targets", ""));
            assertEquals("202", store.getString("reply_targets", ""));
        } finally { groupMembers.set(null, previousMembers); }
    }

    @Test public void groupSelectionCanRemoveSavedConversationWithoutCurrentGroupName() {
        store.putString("reply_group_targets", "group101,group202");
        store.putString("reply_targets", "202");
        store.putString("reply_group_scope_mode", "whitelist");
        store.putBoolean("reply_group_chats", true);
        option(openCategory("AUTO_REPLY"), "群聊范围").performClick();
        Dialog settings = ShadowDialog.getLatestDialog();
        View page = settings.getWindow().getDecorView();
        option(page, "选择群聊").performClick();
        AlertDialog choices = (AlertDialog) ShadowDialog.getLatestDialog();
        assertNoUserDirectory(choices.getWindow().getDecorView());
        ListView list = choices.getWindow().getDecorView().findViewWithTag("settings.followLists.members");
        int remove = -1;
        for (int index = 0; index < list.getAdapter().getCount(); index++) {
            if (((com.douai.module.feature.ProfileListEntry) list.getAdapter().getItem(index)).uid.equals("group101")) remove = index;
        }
        assertTrue(remove >= 0);
        View row = list.getAdapter().getView(remove, null, list);
        assertTrue(row.performClick());
        assertFalse(((MemberListView) list.getParent()).selected().contains("group101"));
        choices.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        org.robolectric.shadows.ShadowLooper.idleMainLooper();
        assertEquals("group202", store.getString("reply_group_targets", ""));
        assertEquals("202", store.getString("reply_targets", ""));
        assertTrue(settings.isShowing());
    }

    @SuppressWarnings("unchecked")
    private void installFollowNames() throws Exception {
        Class<?> accountClass = Class.forName(NativeFollowLists.class.getName() + "$Account");
        java.lang.reflect.Constructor<?> accountConstructor = accountClass.getDeclaredConstructor(String.class, String.class);
        accountConstructor.setAccessible(true);
        Object account = accountConstructor.newInstance("42", "sec42");
        Class<?> sourceClass = Class.forName(NativeFollowLists.class.getName() + "$AccountSource");
        Object source = java.lang.reflect.Proxy.newProxyInstance(sourceClass.getClassLoader(), new Class<?>[]{sourceClass},
                (proxy, method, arguments) -> account);
        java.lang.reflect.Constructor<NativeFollowLists> constructor = NativeFollowLists.class.getDeclaredConstructor(
                sourceClass, FollowListPager.Fetcher.class, java.util.function.Consumer.class);
        constructor.setAccessible(true);
        followLists = constructor.newInstance(source, (FollowListPager.Fetcher) (kind, query) -> null,
                (java.util.function.Consumer<String>) ignored -> { });
        java.lang.reflect.Field active = NativeFollowLists.class.getDeclaredField("active");
        active.setAccessible(true);
        active.set(null, followLists);
        FollowListSnapshot.activateAccount("42");
        FollowListSnapshot.publish(FollowListSnapshot.beginRefresh("42", FollowListSnapshot.Kind.FOLLOWING),
                Arrays.asList("101", "202"));
        java.lang.reflect.Field names = NativeFollowLists.class.getDeclaredField("names");
        names.setAccessible(true);
        Map<FollowListSnapshot.Kind, Map<String, String>> allNames =
                (Map<FollowListSnapshot.Kind, Map<String, String>>) names.get(followLists);
        Map<String, String> following = new java.util.LinkedHashMap<>();
        following.put("101", "Alice 茶");
        following.put("202", "Bob");
        allNames.put(FollowListSnapshot.Kind.FOLLOWING, following);
    }

    @Test
    public void nativeLongPressInterceptionIsOffByDefaultAndPersists() {
        View page = openCategory("INTERFACE");
        Switch interception = toggle(page, "拦截系统长按手势");
        assertFalse(interception.isChecked());
        assertFalse(store.getBoolean(LocalOptions.INTERCEPT_NATIVE_LONG_PRESS, false));

        interception.setChecked(true);
        assertTrue(store.getBoolean(LocalOptions.INTERCEPT_NATIVE_LONG_PRESS, false));
        screen.dismissChildPages();

        View reopened = openCategory("INTERFACE");
        assertTrue(toggle(reopened, "拦截系统长按手势").isChecked());
    }

    @Test
    public void newlyAdaptedCategoriesStayOffUntilExplicitlyEnabled() {
        for (String category : Arrays.asList("BASIC", "STREAK", "MESSAGE", "SPOOF")) {
            View page = openCategory(category);
            for (Switch control : collect(page, Switch.class)) {
                assertTrue(category + " " + control.getContentDescription(), control.isEnabled());
                if (!"自己撤回的消息".contentEquals(control.getContentDescription())
                        && !"对方撤回的消息".contentEquals(control.getContentDescription())) {
                    assertFalse(control.isChecked());
                }
            }
            for (View row : optionRows(page)) assertTrue(category + " " + row.getTag(), row.isEnabled());
            screen.dismissChildPages();
        }
        assertTrue(store.values.isEmpty());
        assertFalse(store.load().automationEnabled);
    }

    @Test public void streakUserSelectionDisplaysProfileIdentityAndSavesUid() throws Exception {
        store.putBoolean("streak_enabled", true);
        java.lang.reflect.Field contacts = NativeMessagingHooks.class.getDeclaredField("contacts");
        java.lang.reflect.Field profiles = NativeMessagingHooks.class.getDeclaredField("contactProfiles");
        contacts.setAccessible(true);
        profiles.setAccessible(true);
        Object previousContacts = contacts.get(null);
        Object previousProfiles = profiles.get(null);
        try {
            contacts.set(null, java.util.Collections.singletonMap("101", "好友备注"));
            profiles.set(null, java.util.Collections.singletonMap("101",
                    new ProfileListEntry("101", "真实昵称", "", "alice.dy")));

            option(openCategory("STREAK"), "选择用户").performClick();
            ShadowLooper.idleMainLooper();
            AlertDialog choices = (AlertDialog) ShadowDialog.getLatestDialog();
            ListView list = choices.getWindow().getDecorView().findViewWithTag("settings.followLists.members");
            assertNotNull("续火花应使用用户资料列表", list);
            assertEquals(1, list.getAdapter().getCount());
            View row = list.getAdapter().getView(0, null, list);
            assertEquals("真实昵称", ((TextView) row.findViewWithTag("member.name")).getText().toString());
            assertEquals("抖音号：alice.dy", ((TextView) row.findViewWithTag("member.uid")).getText().toString());
            assertTrue(row.performClick());
            choices.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
            ShadowLooper.idleMainLooper();

            assertEquals("101", store.getString("streak_targets", ""));
        } finally {
            contacts.set(null, previousContacts);
            profiles.set(null, previousProfiles);
        }
    }

    @Test public void emptyUserPickersKeepTheGlobalSearchAndRelationshipScopeInsteadOfOpeningManualIds() throws Exception {
        installFollowingProfiles(0);
        java.lang.reflect.Field contacts = NativeMessagingHooks.class.getDeclaredField("contacts");
        java.lang.reflect.Field profiles = NativeMessagingHooks.class.getDeclaredField("contactProfiles");
        contacts.setAccessible(true); profiles.setAccessible(true);
        Object previousContacts = contacts.get(null), previousProfiles = profiles.get(null);
        try {
            contacts.set(null, java.util.Collections.emptyMap());
            profiles.set(null, java.util.Collections.emptyMap());
            for (String kind : new String[]{"streak", "reply", "comment", "group-member"}) {
                AlertDialog choices = openUserPicker(kind);
                View page = choices.getWindow().getDecorView();
                ListView list = page.findViewWithTag("settings.followLists.members");
                assertNotNull(kind + " must keep the searchable picker with no cached candidates", list);
                assertEquals(kind, 0, list.getAdapter().getCount());
                assertUserDirectory(page);
                EditText search = page.findViewWithTag("settings.followLists.search");
                assertNotNull(kind + " must allow searching users outside the cached lists", search);
                assertEquals(EditorInfo.IME_ACTION_SEARCH, search.getImeOptions() & EditorInfo.IME_MASK_ACTION);
                assertEquals("刷新", choices.getButton(AlertDialog.BUTTON_NEUTRAL).getText().toString());
                assertEquals("", store.getString(userPickerKey(kind), ""));
                choices.dismiss();
                screen.dismissChildPages();
            }
        } finally { contacts.set(null, previousContacts); profiles.set(null, previousProfiles); }
    }

    @Test public void allUserPickersKeepTheirQueryScopeAndDraftWhenTheFooterRefreshes() throws Exception {
        installFollowingProfiles(2);
        installFollowers(java.util.Collections.emptyMap());
        for (String kind : new String[]{"streak", "reply", "comment", "group-member"}) {
            AlertDialog picker = openUserPicker(kind);
            View decor = picker.getWindow().getDecorView();
            ListView list = decor.findViewWithTag("settings.followLists.members");
            MemberListView members = (MemberListView) list.getParent();
            Spinner scope = decor.findViewWithTag("settings.followLists.scope");
            EditText search = decor.findViewWithTag("settings.followLists.search");
            assertNull(kind + " must not retain an inline search button", decor.findViewWithTag("settings.followLists.searchAll"));
            assertNull(kind + " refresh belongs in the dialog footer", members.findViewWithTag("settings.followLists.refreshProfiles"));
            assertFalse(containsText(decor, "填写 UID"));
            scope.setSelection(2);
            ShadowLooper.idleMainLooper();
            search.setText("1001");
            assertEquals(1, list.getAdapter().getCount());
            assertTrue(list.getAdapter().getView(0, null, list).performClick());
            assertEquals(java.util.Collections.singleton("1001"), members.selected());
            String key = userPickerKey(kind);
            int writes = store.stringWrites.getOrDefault(key, 0);
            assertEquals("", store.getString(key, ""));
            assertEquals("刷新", picker.getButton(AlertDialog.BUTTON_NEUTRAL).getText().toString());
            picker.getButton(AlertDialog.BUTTON_NEUTRAL).performClick();
            ShadowLooper.idleMainLooper();
            assertSame(kind, picker, ShadowDialog.getLatestDialog());
            assertTrue(kind, picker.isShowing());
            assertEquals(2, scope.getSelectedItemPosition());
            assertEquals("1001", search.getText().toString());
            assertSame(list, decor.findViewWithTag("settings.followLists.members"));
            assertEquals(java.util.Collections.singleton("1001"), members.selected());
            assertEquals("", store.getString(key, ""));
            assertEquals(writes, (int) store.stringWrites.getOrDefault(key, 0));
            picker.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
            ShadowLooper.idleMainLooper();
            assertEquals("1001", store.getString(key, ""));
            assertEquals(writes + 1, (int) store.stringWrites.getOrDefault(key, 0));
            screen.dismissChildPages();
        }
    }

    @Test public void everyUserFilterSharesTheTitleRowAtTheTopRight() throws Exception {
        installFollowingProfiles(1);
        for (String kind : new String[]{"streak", "reply", "comment", "group-member"}) {
            AlertDialog picker = openUserPicker(kind);
            View decor = picker.getWindow().getDecorView();
            Spinner scope = decor.findViewWithTag("settings.followLists.scope");
            String expectedTitle = "comment".equals(kind) ? "选择作者" : "group-member".equals(kind) ? "选择成员" : "选择用户";
            TextView title = null;
            for (TextView candidate : collect(decor, TextView.class)) {
                if (expectedTitle.contentEquals(candidate.getText()) && !hasGoneAncestor(candidate, decor)) {
                    title = candidate;
                    break;
                }
            }
            assertNotNull(expectedTitle, title);
            for (int width : new int[]{296, 360}) {
                int pixels = Math.round(width * decor.getResources().getDisplayMetrics().density);
                decor.measure(View.MeasureSpec.makeMeasureSpec(pixels, View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(760, View.MeasureSpec.AT_MOST));
                decor.layout(0, 0, decor.getMeasuredWidth(), decor.getMeasuredHeight());
                Rect titleBounds = boundsIn(decor, title);
                Rect filterBounds = boundsIn(decor, scope);
                Rect searchBounds = boundsIn(decor, decor.findViewWithTag("settings.followLists.search"));
                assertTrue(kind + " title must remain visible", titleBounds.width() > 0 && titleBounds.height() > 0);
                assertTrue(kind + " filter must remain visible", filterBounds.width() > 0 && filterBounds.height() > 0);
                assertTrue(kind + " filter belongs to the right of the title", titleBounds.right <= filterBounds.left);
                assertTrue(kind + " filter must occupy the title row", titleBounds.centerY() >= filterBounds.top
                        && titleBounds.centerY() <= filterBounds.bottom);
                assertTrue(kind + " filter must sit above search", filterBounds.bottom <= searchBounds.top);
                assertTrue(kind + " filter must stay inside the dialog", filterBounds.right <= decor.getWidth());
            }
            picker.dismiss();
            screen.dismissChildPages();
        }
    }

    private static Rect boundsIn(View root, View view) {
        Rect bounds = new Rect();
        view.getDrawingRect(bounds);
        ((ViewGroup) root).offsetDescendantRectToMyCoords(view, bounds);
        return bounds;
    }

    @Test @SuppressWarnings("unchecked")
    public void streakPickerActuallyFiltersFollowingAndFollowersAndKeepsTheSelectedUids() throws Exception {
        installFollowingProfiles(2);
        Map<String, String> followers = java.util.Collections.singletonMap("9000", "Follower");
        java.lang.reflect.Field names = NativeFollowLists.class.getDeclaredField("names");
        names.setAccessible(true);
        ((Map<FollowListSnapshot.Kind, Map<String, String>>) names.get(followLists))
                .put(FollowListSnapshot.Kind.FOLLOWERS, followers);
        FollowListSnapshot.publish(FollowListSnapshot.beginRefresh("42", FollowListSnapshot.Kind.FOLLOWERS), followers.keySet());
        AlertDialog choices = openUserPicker("streak");
        View page = choices.getWindow().getDecorView();
        Spinner scope = page.findViewWithTag("settings.followLists.scope");
        assertNotNull("续火花入口必须提供筛选", scope);
        ListView list = page.findViewWithTag("settings.followLists.members");
        scope.setSelection(2);
        ShadowLooper.idleMainLooper();
        assertEquals(2, list.getAdapter().getCount());
        assertEquals("1000", ((ProfileListEntry) list.getAdapter().getItem(0)).uid);
        list.getAdapter().getView(0, null, list).performClick();
        scope.setSelection(3);
        ShadowLooper.idleMainLooper();
        assertEquals(1, list.getAdapter().getCount());
        assertEquals("9000", ((ProfileListEntry) list.getAdapter().getItem(0)).uid);
        list.getAdapter().getView(0, null, list).performClick();
        scope.setSelection(0);
        ShadowLooper.idleMainLooper();
        assertEquals(new java.util.HashSet<>(java.util.Arrays.asList("1000", "9000")),
                ((MemberListView) list.getParent()).selected());
        choices.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        ShadowLooper.idleMainLooper();
        assertEquals(new java.util.HashSet<>(java.util.Arrays.asList("1000", "9000")),
                com.douai.module.feature.ReplyPolicy.targets(store.getString("streak_targets", "")));
    }

    @Test public void userPickersMergeAll120FollowingUsersBeyondThe39ExistingConversationsAndSaveUid() throws Exception {
        installFollowingProfiles(120);
        java.lang.reflect.Field contacts = NativeMessagingHooks.class.getDeclaredField("contacts");
        java.lang.reflect.Field profiles = NativeMessagingHooks.class.getDeclaredField("contactProfiles");
        contacts.setAccessible(true); profiles.setAccessible(true);
        Object previousContacts = contacts.get(null), previousProfiles = profiles.get(null);
        Map<String, String> names = new java.util.LinkedHashMap<>();
        Map<String, ProfileListEntry> identities = new java.util.LinkedHashMap<>();
        for (int index = 0; index < 39; index++) {
            String uid = Integer.toString(1000 + index);
            names.put(uid, "Conversation " + index);
            identities.put(uid, new ProfileListEntry(uid, "User " + index, ""));
        }
        try {
            contacts.set(null, names); profiles.set(null, identities);
            for (String kind : new String[]{"streak", "reply", "comment", "group-member"}) {
                AlertDialog choices = openUserPicker(kind);
                ListView list = choices.getWindow().getDecorView().findViewWithTag("settings.followLists.members");
                assertNotNull(kind, list);
                assertEquals(kind + " must include following users without an existing IM conversation", 120,
                        list.getAdapter().getCount());
                EditText search = choices.getWindow().getDecorView().findViewWithTag("settings.followLists.search");
                search.setText("1119");
                assertEquals(1, list.getAdapter().getCount());
                assertTrue(list.getAdapter().getView(0, null, list).performClick());
                choices.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
                ShadowLooper.idleMainLooper();
                assertEquals(kind, "1119", store.getString(userPickerKey(kind), ""));
                screen.dismissChildPages();
            }
        } finally { contacts.set(null, previousContacts); profiles.set(null, previousProfiles); }
    }

    @Test public void manualSelectedUidStillUsesTheProfilePickerWhenNoContactsOrFollowingAreAvailable() throws Exception {
        installFollowingProfiles(0);
        java.lang.reflect.Field contacts = NativeMessagingHooks.class.getDeclaredField("contacts");
        java.lang.reflect.Field profiles = NativeMessagingHooks.class.getDeclaredField("contactProfiles");
        contacts.setAccessible(true); profiles.setAccessible(true);
        Object previousContacts = contacts.get(null), previousProfiles = profiles.get(null);
        try {
            contacts.set(null, java.util.Collections.emptyMap()); profiles.set(null, java.util.Collections.emptyMap());
            for (String kind : new String[]{"streak", "reply", "comment", "group-member"}) {
                store.putString(userPickerKey(kind), "9999");
                AlertDialog choices = openUserPicker(kind);
                ListView list = choices.getWindow().getDecorView().findViewWithTag("settings.followLists.members");
                assertNotNull(kind + " must hydrate the selected manual UID", list);
                assertEquals(1, list.getAdapter().getCount());
                assertEquals("9999", ((ProfileListEntry) list.getAdapter().getItem(0)).uid);
                assertTrue(((MemberListView) list.getParent()).selected().contains("9999"));
                choices.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
                ShadowLooper.idleMainLooper();
                assertEquals("9999", store.getString(userPickerKey(kind), ""));
                screen.dismissChildPages();
            }
        } finally { contacts.set(null, previousContacts); profiles.set(null, previousProfiles); }
    }

    @SuppressWarnings("unchecked")
    @Test public void userPickerKeepsContactsCachedFollowersAndManualUidsWhileDeduplicatingFollowing() throws Exception {
        installFollowingProfiles(2);
        java.lang.reflect.Field names = NativeFollowLists.class.getDeclaredField("names");
        names.setAccessible(true);
        Map<String, String> followers = new java.util.LinkedHashMap<>();
        followers.put("1001", "Existing following"); followers.put("3000", "Cached follower");
        ((Map<FollowListSnapshot.Kind, Map<String, String>>) names.get(followLists))
                .put(FollowListSnapshot.Kind.FOLLOWERS, followers);
        FollowListSnapshot.publish(FollowListSnapshot.beginRefresh("42", FollowListSnapshot.Kind.FOLLOWERS), followers.keySet());
        java.lang.reflect.Field contacts = NativeMessagingHooks.class.getDeclaredField("contacts");
        java.lang.reflect.Field profiles = NativeMessagingHooks.class.getDeclaredField("contactProfiles");
        contacts.setAccessible(true); profiles.setAccessible(true);
        Object previousContacts = contacts.get(null), previousProfiles = profiles.get(null);
        try {
            Map<String, String> conversations = new java.util.LinkedHashMap<>();
            conversations.put("1000", "Existing following"); conversations.put("2000", "Contact only");
            contacts.set(null, conversations); profiles.set(null, java.util.Collections.emptyMap());
            store.putString("streak_targets", "9999");
            AlertDialog choices = openUserPicker("streak");
            ListView list = choices.getWindow().getDecorView().findViewWithTag("settings.followLists.members");
            assertNotNull(list);
            java.util.Set<String> uids = new java.util.LinkedHashSet<>();
            for (int index = 0; index < list.getAdapter().getCount(); index++) {
                uids.add(((ProfileListEntry) list.getAdapter().getItem(index)).uid);
            }
            assertEquals(new java.util.LinkedHashSet<>(Arrays.asList("1000", "1001", "2000", "3000", "9999")), uids);
            assertEquals(5, list.getAdapter().getCount());
        } finally { contacts.set(null, previousContacts); profiles.set(null, previousProfiles); }
    }

    @Test public void unavailableFollowingStillOffersCachedContactsWithAnExplicitIncompleteNotice() throws Exception {
        java.lang.reflect.Field contacts = NativeMessagingHooks.class.getDeclaredField("contacts");
        java.lang.reflect.Field profiles = NativeMessagingHooks.class.getDeclaredField("contactProfiles");
        contacts.setAccessible(true); profiles.setAccessible(true);
        Object previousContacts = contacts.get(null), previousProfiles = profiles.get(null);
        try {
            contacts.set(null, java.util.Collections.singletonMap("101", "Conversation"));
            profiles.set(null, java.util.Collections.singletonMap("101", new ProfileListEntry("101", "Alice", "")));
            AlertDialog choices = openUserPicker("streak");
            ListView list = choices.getWindow().getDecorView().findViewWithTag("settings.followLists.members");
            assertNotNull(list);
            assertEquals(1, list.getAdapter().getCount());
            assertTrue(containsText(choices.getWindow().getDecorView(), "部分关系名单未读取完整，点击刷新重试"));
            assertTrue(list.getAdapter().getView(0, null, list).performClick());
            choices.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
            ShadowLooper.idleMainLooper();
            assertEquals("101", store.getString("streak_targets", ""));
        } finally { contacts.set(null, previousContacts); profiles.set(null, previousProfiles); }
    }

    @SuppressWarnings("unchecked")
    private void installFollowingProfiles(int count) throws Exception {
        installFollowNames();
        Map<String, String> following = new java.util.LinkedHashMap<>();
        for (int index = 0; index < count; index++) following.put(Integer.toString(1000 + index), "User " + index);
        java.lang.reflect.Field names = NativeFollowLists.class.getDeclaredField("names");
        names.setAccessible(true);
        ((Map<FollowListSnapshot.Kind, Map<String, String>>) names.get(followLists))
                .put(FollowListSnapshot.Kind.FOLLOWING, following);
        FollowListSnapshot.publish(FollowListSnapshot.beginRefresh("42", FollowListSnapshot.Kind.FOLLOWING), following.keySet());
    }

    @SuppressWarnings("unchecked")
    private void installFollowers(Map<String, String> followers) throws Exception {
        java.lang.reflect.Field names = NativeFollowLists.class.getDeclaredField("names");
        names.setAccessible(true);
        ((Map<FollowListSnapshot.Kind, Map<String, String>>) names.get(followLists))
                .put(FollowListSnapshot.Kind.FOLLOWERS, followers);
        FollowListSnapshot.publish(FollowListSnapshot.beginRefresh("42", FollowListSnapshot.Kind.FOLLOWERS), followers.keySet());
    }

    private AlertDialog openUserPicker(String kind) {
        if ("streak".equals(kind)) {
            store.putBoolean("streak_enabled", true);
            option(openCategory("STREAK"), "选择用户").performClick();
        }
        else if ("group-member".equals(kind)) {
            store.putBoolean("reply_group_chats", true);
            store.putString("reply_group_mode", "selected");
            option(openCategory("AUTO_REPLY"), "群聊范围").performClick();
            option(ShadowDialog.getLatestDialog().getWindow().getDecorView(), "选择成员").performClick();
        }
        else {
            boolean reply = "reply".equals(kind);
            store.putString(kind + "_scope_mode", "whitelist");
            option(openCategory(reply ? "AUTO_REPLY" : "AUTO_COMMENT"), reply ? "私聊范围" : "作品范围").performClick();
            option(ShadowDialog.getLatestDialog().getWindow().getDecorView(), reply ? "选择用户" : "选择作者").performClick();
        }
        ShadowLooper.idleMainLooper();
        return (AlertDialog) ShadowDialog.getLatestDialog();
    }

    private static String userPickerKey(String kind) {
        return "streak".equals(kind) ? "streak_targets" : "reply".equals(kind) ? "reply_targets"
                : "group-member".equals(kind) ? "reply_group_members" : "comment_scope_users";
    }

    private static Spinner assertUserDirectory(View root) {
        Spinner scope = root.findViewWithTag("settings.followLists.scope");
        assertNotNull("Every user list must use the shared aggregate directory", scope);
        assertEquals(View.VISIBLE, scope.getVisibility());
        assertEquals(4, scope.getAdapter().getCount());
        assertEquals("全部", scope.getAdapter().getItem(0));
        assertEquals("未关注", scope.getAdapter().getItem(1));
        assertEquals("我关注", scope.getAdapter().getItem(2));
        assertEquals("关注我", scope.getAdapter().getItem(3));
        EditText search = root.findViewWithTag("settings.followLists.search");
        assertNotNull(search);
        assertEquals(View.VISIBLE, search.getVisibility());
        assertEquals(EditorInfo.IME_ACTION_SEARCH, search.getImeOptions() & EditorInfo.IME_MASK_ACTION);
        assertNull("Return submits the user search without an extra button", root.findViewWithTag("settings.followLists.searchAll"));
        return scope;
    }

    private static java.util.Set<String> userUids(ListView list) {
        java.util.Set<String> result = new java.util.LinkedHashSet<>();
        for (int i = 0; i < list.getAdapter().getCount(); i++) {
            result.add(((ProfileListEntry) list.getAdapter().getItem(i)).uid);
        }
        return result;
    }

    private static void assertNoUserDirectory(View root) {
        for (String tag : new String[]{"settings.followLists.scope", "settings.followLists.searchAll", "settings.followLists.loadMore"}) {
            View control = root.findViewWithTag(tag);
            assertTrue("This list must stay within its existing member or conversation scope: " + tag,
                    control == null || control.getVisibility() == View.GONE);
        }
    }

    @Test
    public void unknownStreakRetryRequiresExplicitConfirmation() {
        View page = openCategory("STREAK");
        option(page, "重试结果未知的续火花").performClick();
        AlertDialog confirmation = (AlertDialog) ShadowDialog.getLatestDialog();
        assertTrue(containsText(confirmation.getWindow().getDecorView(), "可能已经到达对方"));
        confirmation.getButton(AlertDialog.BUTTON_NEGATIVE).performClick();
        assertNull(store.getString("streak_retry_unknown_token", null));

        option(page, "重试结果未知的续火花").performClick();
        confirmation = (AlertDialog) ShadowDialog.getLatestDialog();
        assertTrue(confirmation.getButton(AlertDialog.BUTTON_POSITIVE).performClick());
        ShadowLooper.idleMainLooper();
        assertFalse(store.getString("streak_retry_unknown_token", "").isEmpty());
    }

    @Test
    public void extensionOpensVersionedAiProfilesAndDismissesItsChild() {
        View extension = openCategory("EXTENSION");
        Dialog category = ShadowDialog.getLatestDialog();
        store.putString("ai_models", "[{\"id\":\"retired\",\"model\":\"old-model\"}]");
        store.putString("ai_model_id", "retired");
        option(extension, "AI 模型设置").performClick();
        Dialog ai = ShadowDialog.getLatestDialog();
        assertTrue(ai.isShowing());
        View page = ai.getWindow().getDecorView();
        assertEquals(Arrays.asList("添加模型配置", "测试当前配置", "允许 AI 使用抖音搜索", "模型用量"),
                settingTitles(page));
        assertNotNull(page.findViewWithTag("settings.option.添加模型配置"));
        assertNotNull(page.findViewWithTag("settings.option.测试当前配置"));
        assertTrue(containsText(page, "尚未配置"));
        assertFalse(containsText(page, "old-model"));
        assertTrue(option(page, "添加模型配置").isEnabled());
        assertTrue(option(page, "测试当前配置").isEnabled());
        category.dismiss();
        ShadowLooper.idleMainLooper();
        assertFalse(ai.isShowing());
    }

    @Test public void commentAiFavoritesAndSearchOpenTheStoredSettingsWithoutChangingThem() throws Exception {
        HostAdaptation.Profile previous = HostAdaptation.currentProfile();
        try {
            HostAdaptation.setCurrentProfile(HostAdaptation.PROFILE_417);
            new AiModelSettings(Arrays.asList(testAiProfile("parse", "作品模型", "video-model"),
                    testAiProfile("discussion", "阅读模型", "reading-model")), "").save(store);
            store.putString("settings_favorites", "comment-ai");
            store.putBoolean(CommentAiSettings.TAKEOVER, true);
            store.putString(CommentAiSettings.MODEL_ID, "parse");
            store.putString(LoadedCommentAiSettings.MODEL_ID, "discussion");
            store.putString(CommentAiSettings.PROMPT, "分析光线");
            store.putString(LoadedCommentAiSettings.SUMMARY_PROMPT, "提炼三点");
            store.putString(LoadedCommentAiSettings.QUESTION_PROMPT, "请附依据");
            Map<String,Object> before = new HashMap<>(store.values);
            home = screen.createView();
            activity.setContentView(home);
            assertTrue(home.findViewWithTag("settings.favorite.result.comment-ai").performClick());
            View page = ShadowDialog.getLatestDialog().getWindow().getDecorView();
            assertTrue(toggle(page, "接管评论 AI 解析").isChecked());
            assertTrue(containsText(option(page, "评论解析模型"), "作品模型"));
            assertTrue(containsText(option(page, "评论总结与提问模型"), "阅读模型"));
            for (String title : List.of("作品解析提示词", "评论总结提示词", "评论提问提示词"))
                assertTrue(containsText(option(page, title), "已自定义"));
            assertEquals(before, store.values);
            screen.dismissChildPages();
            searchSetting("评论解析模型", "comment-ai-model", "settings.option.评论解析模型", "comment-ai-model", null);
            searchSetting("作品解析提示词", "comment-ai-prompt", "settings.option.作品解析提示词", "comment-ai-prompt", null);
            searchSetting("问这些评论", "loaded-comment-model", "settings.option.评论总结与提问模型", "loaded-comment-model", null);
            searchSetting("评论提问提示词", "loaded-comment-question-prompt", "settings.option.评论提问提示词", "loaded-comment-question-prompt", null);
            HostAdaptation.setCurrentProfile(HostAdaptation.PROFILE_413);
            searchSetting("接管评论", "comment-ai", "settings.toggle.接管评论 AI 解析", "comment-ai", "未适配");
        } finally { HostAdaptation.setCurrentProfile(previous); }
    }

    @Test public void deletedAnalysisProfileCannotBeSavedFromAnOpenPicker() throws Exception {
        HostAdaptation.Profile previous = HostAdaptation.currentProfile();
        try {
            HostAdaptation.setCurrentProfile(HostAdaptation.PROFILE_417);
            AiModelSettings profiles = new AiModelSettings(List.of(testAiProfile("stored", "待删除", "model")), "");
            profiles.save(store);
            option(openCategory("COMMENT"), "评论解析模型").performClick();
            AlertDialog choices = (AlertDialog) ShadowDialog.getLatestDialog();
            profiles.delete("stored").save(store);
            choices.getListView().performItemClick(null, 1, 1);
            assertEquals("", store.getString(CommentAiSettings.MODEL_ID, ""));
            assertTrue(ShadowToast.getTextOfLatestToast().contains("所选模型不可用"));
        } finally { HostAdaptation.setCurrentProfile(previous); }
    }

    @Test public void loadedCommentsCanBindTheirOwnModelAndEditBothPrompts() throws Exception {
        AiModelConfig global = testAiProfile("global", "全局模型", "global-model");
        AiModelConfig reading = testAiProfile("reading", "阅读模型", "reading-model");
        new AiModelSettings(Arrays.asList(global, reading), global.id).save(store);
        store.putString(CommentAiSettings.MODEL_ID, "native-analysis");
        View panel = openCategory("COMMENT");
        View row = option(panel, "评论总结与提问模型");
        assertTrue(containsText(row, "跟随全局 · 全局模型"));
        row.performClick();
        AlertDialog choices = (AlertDialog) ShadowDialog.getLatestDialog();
        assertEquals(Arrays.asList("跟随全局模型", "全局模型 · global-model", "阅读模型 · reading-model"),
                listLabels(choices.getListView()));
        choices.getListView().performItemClick(null, 2, 2);
        assertEquals("reading", store.getString(LoadedCommentAiSettings.MODEL_ID, ""));
        assertEquals("native-analysis", store.getString(CommentAiSettings.MODEL_ID, ""));
        assertEquals("global", AiModelSettings.read(store).activeId);
        assertTrue(containsText(row, "阅读模型"));
        for (String title : Arrays.asList("评论总结提示词", "评论提问提示词")) {
            option(panel, title).performClick();
            PromptEditorDialog editor = (PromptEditorDialog) ShadowDialog.getLatestDialog();
            EditText input = editor.getWindow().getDecorView().findViewWithTag("settings.input." + title);
            input.setText(title + "内容");
            editor.getButton(Dialog.BUTTON_POSITIVE).performClick();
            assertTrue(containsText(option(panel, title), "已自定义"));
        }
        assertEquals("评论总结提示词内容", store.getString(LoadedCommentAiSettings.SUMMARY_PROMPT, ""));
        assertEquals("评论提问提示词内容", store.getString(LoadedCommentAiSettings.QUESTION_PROMPT, ""));
        option(panel, "评论总结提示词").performClick();
        PromptEditorDialog editor = (PromptEditorDialog) ShadowDialog.getLatestDialog();
        EditText input = editor.getWindow().getDecorView().findViewWithTag("settings.input.评论总结提示词");
        assertEquals("评论总结提示词内容", input.getText().toString());
        input.setText("  ");
        editor.getButton(Dialog.BUTTON_POSITIVE).performClick();
        assertEquals("", store.getString(LoadedCommentAiSettings.SUMMARY_PROMPT, "missing"));
        assertTrue(containsText(option(panel, "评论总结提示词"), "默认"));
    }

    @Test public void manualCommentAiAndSearchAreOptInAndModelBindingDoesNotChangeGlobalOrAutomation() throws Exception {
        HostAdaptation.Profile previous = HostAdaptation.currentProfile();
        HostAdaptation.setCurrentProfile(HostAdaptation.PROFILE_410);
        try {
            verifyCommentAiConfiguration();
        } finally {
            HostAdaptation.setCurrentProfile(previous);
        }
    }

    @Test public void douyin417ProvidesNativeAnalysisWithItsOwnTaskInstructions() throws Exception {
        HostAdaptation.Profile previous = HostAdaptation.currentProfile();
        try {
            HostAdaptation.setCurrentProfile(HostAdaptation.PROFILE_417);
            store.putString(LoadedCommentAiSettings.SUMMARY_PROMPT, "归纳讨论");
            View page = verifyCommentAiConfiguration();
            option(page, "作品解析提示词").performClick();
            PromptEditorDialog editor = (PromptEditorDialog) ShadowDialog.getLatestDialog();
            EditText input = editor.getWindow().getDecorView().findViewWithTag("settings.input.作品解析提示词");
            input.setText("分步骤解析");
            editor.getButton(Dialog.BUTTON_POSITIVE).performClick();
            assertEquals("分步骤解析", store.getString(CommentAiSettings.PROMPT, ""));
            assertEquals("归纳讨论", store.getString(LoadedCommentAiSettings.SUMMARY_PROMPT, ""));
        } finally { HostAdaptation.setCurrentProfile(previous); }
    }

    private View verifyCommentAiConfiguration() throws Exception {
        AiModelConfig global = testAiProfile("global", "全局模型", "global-model");
        AiModelConfig comment = testAiProfile("comment", "评论模型", "comment-model");
        new AiModelSettings(Arrays.asList(global, comment), global.id).save(store);
        store.putString(AiModelSettings.REPLY_MODEL_ID, "reply-bound");
        store.putString(AiModelSettings.COMMENT_MODEL_ID, "automatic-comment-bound");

        option(openCategory("EXTENSION"), "AI 模型设置").performClick();
        Switch search = toggle(ShadowDialog.getLatestDialog().getWindow().getDecorView(), "允许 AI 使用抖音搜索");
        assertFalse(search.isChecked());
        search.setChecked(true);
        screen.dismissChildPages();

        View page = openCategory("COMMENT");
        Switch takeover = toggle(page, "接管评论 AI 解析");
        assertTrue(takeover.isEnabled());
        assertFalse(takeover.isChecked());
        assertTrue(containsText(option(page, "评论解析模型"), "全局模型"));

        option(page, "评论解析模型").performClick();
        AlertDialog choices = (AlertDialog) ShadowDialog.getLatestDialog();
        assertEquals(Arrays.asList("跟随全局模型", "全局模型 · global-model", "评论模型 · comment-model"),
                listLabels(choices.getListView()));
        choices.getListView().performItemClick(null, 2, 2);
        assertEquals("comment", store.getString(CommentAiSettings.MODEL_ID, ""));
        assertEquals("global", AiModelSettings.read(store).activeId);
        assertEquals("reply-bound", store.getString(AiModelSettings.REPLY_MODEL_ID, ""));
        assertEquals("automatic-comment-bound", store.getString(AiModelSettings.COMMENT_MODEL_ID, ""));

        option(page, "评论解析模型").performClick();
        choices = (AlertDialog) ShadowDialog.getLatestDialog();
        choices.getListView().performItemClick(null, 0, 0);
        assertEquals("", store.getString(CommentAiSettings.MODEL_ID, ""));
        assertEquals("global", AiModelSettings.read(store).activeId);
        assertTrue(containsText(option(page, "评论解析模型"), "全局模型"));

        takeover.setChecked(true);
        assertTrue(store.getBoolean(CommentAiSettings.TAKEOVER, false));
        assertTrue(store.getBoolean(CommentAiSettings.SEARCH, false));
        assertEquals("global", AiModelSettings.read(store).activeId);
        return page;
    }

    @Test public void onDouyin413CommentTakeoverIsUnavailableButManualSearchIsEditable() {
        HostAdaptation.Profile previous = HostAdaptation.currentProfile();
        try {
            HostAdaptation.setCurrentProfile(HostAdaptation.PROFILE_413);
            store.putBoolean(CommentAiSettings.TAKEOVER, true);
            store.putString(CommentAiSettings.MODEL_ID, "previous-model");
            View page = openCategory("COMMENT");
            assertTrue(toggle(page, "接管评论 AI 解析").isChecked());
            assertFalse(toggle(page, "接管评论 AI 解析").isEnabled());
            assertFalse(option(page, "评论解析模型").isEnabled());
            assertFalse(option(page, "作品解析提示词").isEnabled());
            assertTrue(containsText(page, "支持抖音 41.0.0"));
            assertTrue(option(page, "评论总结与提问模型").isEnabled());
            screen.dismissChildPages();
            option(openCategory("EXTENSION"), "AI 模型设置").performClick();
            Switch search = toggle(ShadowDialog.getLatestDialog().getWindow().getDecorView(), "允许 AI 使用抖音搜索");
            assertTrue(search.isEnabled());
            search.setChecked(true);
            assertTrue(store.getBoolean(CommentAiSettings.SEARCH, false));
            assertTrue(store.getBoolean(CommentAiSettings.TAKEOVER, false));
            assertEquals("previous-model", store.getString(CommentAiSettings.MODEL_ID, ""));
        } finally {
            HostAdaptation.setCurrentProfile(previous);
        }
    }

    @Test
    public void aiProfilePresetCanBeSavedAndDeletedWithoutChoosingADefaultOrReadingLegacySettings() {
        store.putString("ai_models", "[{\"id\":\"legacy\",\"model\":\"old-model\"}]");
        store.putString("ai_model_id", "legacy");
        View extension = openCategory("EXTENSION");
        option(extension, "AI 模型设置").performClick();
        View manager = ShadowDialog.getLatestDialog().getWindow().getDecorView();
        option(manager, "添加模型配置").performClick();
        AlertDialog presets = (AlertDialog) ShadowDialog.getLatestDialog();
        presets.getListView().performItemClick(null, 6, 6);
        ShadowLooper.idleMainLooper();

        AlertDialog editor = (AlertDialog) ShadowDialog.getLatestDialog();
        assertTrue(editor.isShowing());
        View editorRoot = editor.getWindow().getDecorView();
        Spinner provider = editorRoot.findViewWithTag("ai.provider");
        Spinner responseMode = editorRoot.findViewWithTag("ai.response_mode");
        Spinner reasoningEffort = editorRoot.findViewWithTag("ai.reasoning_effort");
        assertNotNull(provider);
        assertNotNull(responseMode);
        assertNotNull(reasoningEffort);
        assertEquals("通义千问", provider.getSelectedItem());
        assertEquals("非流式", responseMode.getSelectedItem());
        assertEquals("模型默认", reasoningEffort.getSelectedItem());
        setEditorInput(editor, "配置名称", "测试模型");
        setEditorInput(editor, "模型名称", "qwen-turbo");
        editor.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        ShadowLooper.idleMainLooper();

        AiModelSettings configured = AiModelSettings.read(store);
        assertEquals(1, configured.configs.size());
        assertEquals("", configured.activeId);
        assertEquals("qwen", configured.configs.get(0).provider);
        assertEquals("chat_completions", configured.configs.get(0).protocol);
        assertEquals("qwen-turbo", configured.configs.get(0).modelName);
        assertFalse(containsText(ShadowDialog.getLatestDialog().getWindow().getDecorView(), "old-model"));

        View row = ShadowDialog.getLatestDialog().getWindow().getDecorView()
                .findViewWithTag("ai.edit." + configured.configs.get(0).id);
        assertNotNull(row);
        row.performClick();
        AlertDialog savedEditor = (AlertDialog) ShadowDialog.getLatestDialog();
        savedEditor.getButton(AlertDialog.BUTTON_NEUTRAL).performClick();
        assertTrue(AiModelSettings.read(store).configs.isEmpty());
        assertEquals("", AiModelSettings.read(store).activeId);
    }

    @Test
    public void currentProfileTestOpensConversationAndClosingCategoryClosesIt() throws Exception {
        AiModelConfig config = testAiProfile("active", "当前模型", "saved-model");
        new AiModelSettings(Arrays.asList(config), config.id).save(store);
        Map<String, Object> saved = new HashMap<>(store.values);
        View extension = openCategory("EXTENSION");
        Dialog category = ShadowDialog.getLatestDialog();
        option(extension, "AI 模型设置").performClick();
        Dialog manager = ShadowDialog.getLatestDialog();
        option(manager.getWindow().getDecorView(), "测试当前配置").performClick();

        Dialog chat = ShadowDialog.getLatestDialog();
        assertTrue(chat instanceof AiTestChatDialog);
        assertTrue(chat.isShowing());
        View page = chat.getWindow().getDecorView();
        assertEquals("当前模型 · saved-model",
                ((TextView) page.findViewWithTag("ai.chat.model")).getText().toString());
        assertNotNull(page.findViewWithTag("ai.chat.input"));
        assertEquals(saved, store.values);

        category.dismiss();
        ShadowLooper.idleMainLooper();
        assertFalse(manager.isShowing());
        assertFalse(chat.isShowing());
    }

    @Test
    public void editorTestUsesUnsavedDraftWithoutSavingOrActivatingIt() throws Exception {
        AiModelConfig active = testAiProfile("active", "当前模型", "active-model");
        AiModelConfig editing = testAiProfile("editing", "另一个模型", "saved-model");
        new AiModelSettings(Arrays.asList(active, editing), active.id).save(store);
        Map<String, Object> saved = new HashMap<>(store.values);
        View extension = openCategory("EXTENSION");
        option(extension, "AI 模型设置").performClick();
        View manager = ShadowDialog.getLatestDialog().getWindow().getDecorView();
        manager.findViewWithTag("ai.edit." + editing.id).performClick();
        AlertDialog editor = (AlertDialog) ShadowDialog.getLatestDialog();
        setEditorInput(editor, "配置名称", "未保存的名称");
        setEditorInput(editor, "模型名称", "unsaved-model");
        View test = editor.getWindow().getDecorView().findViewWithTag("ai.test_chat");
        assertNotNull(test);
        assertTrue(test.performClick());

        Dialog chat = ShadowDialog.getLatestDialog();
        assertTrue(chat instanceof AiTestChatDialog);
        assertEquals("未保存的名称 · unsaved-model", ((TextView) chat.getWindow()
                .getDecorView().findViewWithTag("ai.chat.model")).getText().toString());
        assertEquals(saved, store.values);
        assertEquals(active.id, AiModelSettings.read(store).activeId);
        assertEquals("saved-model", AiModelSettings.read(store).configs.get(1).modelName);
        chat.dismiss();
        ShadowLooper.idleMainLooper();
        assertTrue(editor.isShowing());
        assertEquals(saved, store.values);

        screen.dismissChildPages();
        assertFalse(editor.isShowing());
    }

    @Test public void closingModelEditorCancelsItsCatalogAndLetsNextEditorFetch() throws Exception {
        try (MockWebServer server = new MockWebServer()) {
            server.enqueue(new MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE));
            server.enqueue(new MockResponse().setHeader("Content-Type", "application/json")
                    .setBody("{\"data\":[{\"id\":\"next-model\"}]}"));
            server.start();
            AiModelConfig config = AiModelConfig.fromJson(testAiProfile("catalog", "模型列表", "saved-model")
                    .toJson().put("apiEndpoint", server.url("/v1").toString())
                    .put("allowInsecureHttp", true).put("timeoutSeconds", 30));
            new AiModelSettings(Arrays.asList(config), config.id).save(store);
            option(openCategory("EXTENSION"), "AI 模型设置").performClick();
            View manager = ShadowDialog.getLatestDialog().getWindow().getDecorView();
            manager.findViewWithTag("ai.edit.catalog").performClick();
            Dialog oldEditor = ShadowDialog.getLatestDialog();
            View oldRoot = oldEditor.getWindow().getDecorView();
            assertTrue(oldRoot.findViewWithTag("ai.fetch_models").performClick());
            assertNotNull(server.takeRequest(2, TimeUnit.SECONDS));
            oldEditor.dismiss();
            ShadowLooper.idleMainLooper();

            manager.findViewWithTag("ai.edit.catalog").performClick();
            Dialog nextEditor = ShadowDialog.getLatestDialog();
            View nextRoot = nextEditor.getWindow().getDecorView();
            assertTrue(nextRoot.findViewWithTag("ai.fetch_models").performClick());
            assertNotNull("The cancelled catalog must release the shared worker",
                    server.takeRequest(2, TimeUnit.SECONDS));
            TextView nextStatus = nextRoot.findViewWithTag("ai.status");
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
            while (!nextStatus.getText().toString().startsWith("已获取") && System.nanoTime() < deadline) {
                ShadowLooper.idleMainLooper();
                LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(5));
            }
            ShadowLooper.idleMainLooper();
            assertEquals("已获取 1 个模型", nextStatus.getText().toString());
            assertEquals("正在获取模型列表…", ((TextView) oldRoot.findViewWithTag("ai.status")).getText().toString());
            assertFalse(oldEditor.isShowing());
            assertTrue(nextEditor.isShowing());
            assertTrue(containsText(ShadowDialog.getLatestDialog().getWindow().getDecorView(), "next-model"));
            assertEquals("saved-model", AiModelSettings.read(store).selected().modelName);
        }
    }

    @Test public void closingSettingsClosesEditorWithActiveCatalog() throws Exception {
        try (MockWebServer server = new MockWebServer()) {
            server.enqueue(new MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE));
            server.start();
            AiModelConfig config = AiModelConfig.fromJson(testAiProfile("catalog-close", "模型列表", "saved-model")
                    .toJson().put("apiEndpoint", server.url("/v1").toString())
                    .put("allowInsecureHttp", true).put("timeoutSeconds", 30));
            new AiModelSettings(Arrays.asList(config), config.id).save(store);
            option(openCategory("EXTENSION"), "AI 模型设置").performClick();
            ShadowDialog.getLatestDialog().getWindow().getDecorView()
                    .findViewWithTag("ai.edit.catalog-close").performClick();
            Dialog editor = ShadowDialog.getLatestDialog();
            assertTrue(editor.getWindow().getDecorView().findViewWithTag("ai.fetch_models").performClick());
            assertNotNull(server.takeRequest(2, TimeUnit.SECONDS));
            screen.close();
            ShadowLooper.idleMainLooper();
            assertFalse(editor.isShowing());
        }
    }

    private static AiModelConfig testAiProfile(String id, String name, String model) throws Exception {
        return AiModelConfig.fromJson(new JSONObject().put("id", id).put("name", name)
                .put("apiEndpoint", "https://example.com/v1").put("modelName", model));
    }

    @Test public void primaryPromptOpensLargeEditorAndPreservesFullDraftUntilModelSave() throws Exception {
        AiModelConfig original = AiModelConfig.fromJson(testAiProfile("memory", "记忆模型", "model").toJson()
                .put("systemPrompt", "原记忆"));
        new AiModelSettings(Arrays.asList(original), original.id).save(store);
        option(openCategory("EXTENSION"), "AI 模型设置").performClick();
        ShadowDialog.getLatestDialog().getWindow().getDecorView().findViewWithTag("ai.edit.memory").performClick();
        AlertDialog model = (AlertDialog) ShadowDialog.getLatestDialog();
        model.getWindow().getDecorView().findViewWithTag("ai.prompt.primary").performClick();
        PromptEditorDialog prompt = (PromptEditorDialog) ShadowDialog.getLatestDialog();
        String memory = " 记忆属性\n".repeat(50000);
        setEditorInput(prompt, "一级提示词", memory);
        prompt.getButton(Dialog.BUTTON_POSITIVE).performClick();
        ShadowLooper.idleMainLooper();
        assertTrue(model.isShowing());
        assertEquals("原记忆", AiModelSettings.read(store).selected().systemPrompt);
        model.getWindow().getDecorView().findViewWithTag("ai.prompt.primary").performClick();
        prompt = (PromptEditorDialog) ShadowDialog.getLatestDialog();
        EditText input = prompt.getWindow().getDecorView().findViewWithTag("settings.input.一级提示词");
        assertEquals(memory, input.getText().toString());
        input.setText("不保存的草稿");
        prompt.getButton(Dialog.BUTTON_NEGATIVE).performClick();
        ShadowLooper.idleMainLooper();
        model.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        assertEquals(memory, AiModelSettings.read(store).selected().systemPrompt);
    }

    @Test public void primaryPromptDraftReachesTestRequestsAcrossTurnsClearReopenAndModelSave() throws Exception {
        try (MockWebServer server = new MockWebServer()) {
            String[] answers = {"第一轮回复", "第二轮回复", "清空后回复", "重新打开后回复", "保存模型后回复"};
            for (String answer : answers) {
                server.enqueue(new MockResponse().setHeader("Content-Type", "application/json")
                        .setBody(new JSONObject().put("choices", new JSONArray().put(new JSONObject()
                                .put("message", new JSONObject().put("role", "assistant")
                                        .put("content", answer)))).toString()));
            }
            server.start();
            AiModelConfig original = AiModelConfig.fromJson(testAiProfile("memory-http", "偏好模型", "test-model")
                    .toJson().put("apiEndpoint", server.url("/v1").toString())
                    .put("allowInsecureHttp", true).put("contextRounds", 2)
                    .put("timeoutSeconds", 5).put("systemPrompt", "原来的偏好"));
            new AiModelSettings(Arrays.asList(original), original.id).save(store);
            option(openCategory("EXTENSION"), "AI 模型设置").performClick();
            ShadowDialog.getLatestDialog().getWindow().getDecorView()
                    .findViewWithTag("ai.edit.memory-http").performClick();
            AlertDialog model = (AlertDialog) ShadowDialog.getLatestDialog();
            model.getWindow().getDecorView().findViewWithTag("ai.prompt.primary").performClick();
            PromptEditorDialog prompt = (PromptEditorDialog) ShadowDialog.getLatestDialog();
            String memory = " 固定偏好：用户喜欢乌龙茶，回复使用简体中文。\n保留该偏好作为每轮背景。 \n";
            setEditorInput(prompt, "一级提示词", memory);
            prompt.getButton(Dialog.BUTTON_POSITIVE).performClick();
            ShadowLooper.idleMainLooper();
            assertEquals("原来的偏好", AiModelSettings.read(store).selected().systemPrompt);

            View test = model.getWindow().getDecorView().findViewWithTag("ai.test_chat");
            assertTrue(test.performClick());
            AiTestChatDialog chat = (AiTestChatDialog) ShadowDialog.getLatestDialog();
            JSONArray first = sendTestMessage(chat, server, "我平时喜欢喝什么茶？", answers[0]);
            assertEquals(2, first.length());
            assertPrimaryMemory(first, memory);
            assertEquals("我平时喜欢喝什么茶？", first.getJSONObject(1).getString("content"));

            JSONArray second = sendTestMessage(chat, server, "你刚才提到的偏好是什么？", answers[1]);
            assertEquals(4, second.length());
            assertPrimaryMemory(second, memory);
            assertEquals("我平时喜欢喝什么茶？", second.getJSONObject(1).getString("content"));
            assertEquals("assistant", second.getJSONObject(2).getString("role"));
            assertEquals(answers[0], second.getJSONObject(2).getString("content"));
            assertEquals("你刚才提到的偏好是什么？", second.getJSONObject(3).getString("content"));

            assertTrue(chat.getWindow().getDecorView().findViewWithTag("ai.chat.clear").performClick());
            JSONArray cleared = sendTestMessage(chat, server, "清空后偏好还在吗？", answers[2]);
            assertEquals(2, cleared.length());
            assertPrimaryMemory(cleared, memory);
            chat.dismiss();
            ShadowLooper.idleMainLooper();
            assertTrue(test.performClick());
            chat = (AiTestChatDialog) ShadowDialog.getLatestDialog();
            JSONArray reopened = sendTestMessage(chat, server, "重新打开后偏好还在吗？", answers[3]);
            assertEquals(4, reopened.length());
            assertPrimaryMemory(reopened, memory);
            assertEquals("清空后偏好还在吗？", reopened.getJSONObject(1).getString("content"));
            assertEquals(answers[2], reopened.getJSONObject(2).getString("content"));
            assertEquals("原来的偏好", AiModelSettings.read(store).selected().systemPrompt);

            chat.dismiss();
            ShadowLooper.idleMainLooper();
            model.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
            ShadowLooper.idleMainLooper();
            assertEquals(memory, AiModelSettings.read(store).selected().systemPrompt);
            option(ShadowDialog.getLatestDialog().getWindow().getDecorView(), "测试当前配置").performClick();
            chat = (AiTestChatDialog) ShadowDialog.getLatestDialog();
            JSONArray saved = sendTestMessage(chat, server, "已保存配置中的偏好是什么？", answers[4]);
            assertEquals(6, saved.length());
            assertPrimaryMemory(saved, memory);
            chat.dismiss();
        }
    }

    private static JSONArray sendTestMessage(AiTestChatDialog chat, MockWebServer server,
                                              String question, String expectedAnswer) throws Exception {
        View root = chat.getWindow().getDecorView();
        EditText input = root.findViewWithTag("ai.chat.input");
        input.setText(question);
        View send = root.findViewWithTag("ai.chat.send");
        assertEquals("Test chat must be ready to send", "发送", send.getContentDescription());
        assertTrue("Test chat must enable sending the question", send.isEnabled());
        assertTrue(send.performClick());
        RecordedRequest request = server.takeRequest(10, TimeUnit.SECONDS);
        assertNotNull("Test chat must issue an actual HTTP request", request);
        assertEquals("/v1/chat/completions", request.getPath());
        JSONObject body = new JSONObject(request.getBody().readUtf8());
        assertEquals("test-model", body.getString("model"));
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        // A partial may already contain the final text while the button still stops the request.
        while ((!containsText(root, expectedAnswer) || !"发送".contentEquals(send.getContentDescription()))
                && System.nanoTime() < deadline) {
            ShadowLooper.idleMainLooper();
            LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(5));
        }
        ShadowLooper.idleMainLooper();
        assertTrue("Test chat must render the completed reply", containsText(root, expectedAnswer));
        assertEquals("Test chat must finish the request before the next turn", "发送", send.getContentDescription());
        return body.getJSONArray("messages");
    }

    private static void assertPrimaryMemory(JSONArray messages, String memory) throws Exception {
        assertEquals("system", messages.getJSONObject(0).getString("role"));
        assertEquals(memory, messages.getJSONObject(0).getString("content"));
        int systemMessages = 0;
        for (int index = 0; index < messages.length(); index++) {
            if ("system".equals(messages.getJSONObject(index).getString("role"))) systemMessages++;
        }
        assertEquals(1, systemMessages);
    }

    @Test public void cancellingPromptKeepsSettingsAndClosingCategoryClosesItsEditor() {
        store.putString("comment_prompt", "原提示词\n");
        View page = openCategory("AUTO_COMMENT");
        option(page, "评论内容").performClick();
        View contents = ShadowDialog.getLatestDialog().getWindow().getDecorView();
        option(contents, "二级提示词").performClick();
        PromptEditorDialog prompt = (PromptEditorDialog) ShadowDialog.getLatestDialog();
        setEditorInput(prompt, "二级提示词", "修改\n".repeat(6000));
        prompt.getButton(Dialog.BUTTON_NEGATIVE).performClick();
        assertEquals("原提示词\n", store.getString("comment_prompt", ""));
        option(contents, "二级提示词").performClick();
        prompt = (PromptEditorDialog) ShadowDialog.getLatestDialog();
        screen.dismissChildPages();
        assertFalse(prompt.isShowing());
    }

    @Test
    public void automationPromptsAndHistoryOptionsAreIndependentAndInvalidTimeoutStaysOpen() {
        store.putString("reply_mode", "ai");
        View reply = openCategory("AUTO_REPLY");
        option(reply, "回复内容").performClick();
        Dialog contents = ShadowDialog.getLatestDialog();
        option(contents.getWindow().getDecorView(), "二级提示词").performClick();
        PromptEditorDialog prompt = (PromptEditorDialog) ShadowDialog.getLatestDialog();
        setEditorInput(prompt, "二级提示词", "回复提示词\n".repeat(4000));
        prompt.getButton(Dialog.BUTTON_POSITIVE).performClick();
        ShadowLooper.idleMainLooper();
        assertEquals("回复提示词\n".repeat(4000), store.getString("reply_prompt", ""));
        contents.dismiss();
        ShadowLooper.idleMainLooper();
        option(reply, "发送与记录").performClick();
        View delivery = ShadowDialog.getLatestDialog().getWindow().getDecorView();
        toggle(delivery, "保存历史记录").setChecked(true);
        assertNull(delivery.findViewWithTag("settings.option.提示超时（秒）"));
        toggle(delivery, "悬浮提示").setChecked(true);
        option(delivery, "提示超时（秒）").performClick();
        AlertDialog editor = (AlertDialog) ShadowDialog.getLatestDialog();
        assertEquals("3", collect(editor.getWindow().getDecorView(), EditText.class).get(0).getText().toString());
        setEditorInput(editor, "提示超时（秒）", "999");
        editor.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        assertTrue(editor.isShowing());
        assertFalse(store.values.containsKey("reply_notice_seconds"));
        editor.dismiss();
        screen.dismissChildPages();
        View comment = openCategory("AUTO_COMMENT");
        option(comment, "发送与记录").performClick();
        Dialog commentDelivery = ShadowDialog.getLatestDialog();
        View commentRecords = commentDelivery.getWindow().getDecorView();
        assertFalse(toggle(commentRecords, "保存历史记录").isChecked());
        assertFalse(toggle(commentRecords, "悬浮提示").isChecked());
        commentDelivery.dismiss();
        assertFalse(toggle(comment, "开启自动评论").isChecked());
        toggle(comment, "开启自动评论").setChecked(true);
        assertTrue(store.getBoolean("native_auto_comment", false));
        assertTrue(store.load().automationEnabled);
        option(comment, "评论内容").performClick();
        option(ShadowDialog.getLatestDialog().getWindow().getDecorView(), "二级提示词").performClick();
        prompt = (PromptEditorDialog) ShadowDialog.getLatestDialog();
        setEditorInput(prompt, "二级提示词", "评论提示词");
        prompt.getButton(Dialog.BUTTON_POSITIVE).performClick();
        ShadowLooper.idleMainLooper();
        assertEquals("评论提示词", store.getString("comment_prompt", ""));
        assertEquals("回复提示词\n".repeat(4000), store.getString("reply_prompt", ""));
    }

    @Test public void noticeDurationEditorShowsThreeWithoutWritingAndPreservesSavedEightForBothKinds() {
        for (String[] feature : new String[][]{{"reply", "AUTO_REPLY"}, {"comment", "AUTO_COMMENT"}}) {
            String key = feature[0] + "_notice_seconds";
            store.putBoolean(feature[0] + "_tip", true);
            for (String saved : new String[]{null, "8"}) {
                if (saved == null) store.values.remove(key);
                else store.putString(key, saved);
                View category = openCategory(feature[1]);
                option(category, "发送与记录").performClick();
                View delivery = ShadowDialog.getLatestDialog().getWindow().getDecorView();
                TextView shown = delivery.findViewWithTag("settings.value.提示超时（秒）");
                assertEquals(saved == null ? "3" : "8", shown.getText().toString());
                option(delivery, "提示超时（秒）").performClick();
                Dialog editor = ShadowDialog.getLatestDialog();
                assertEquals(saved == null ? "3" : "8",
                        collect(editor.getWindow().getDecorView(), EditText.class).get(0).getText().toString());
                editor.dismiss();
                screen.dismissChildPages();
                if (saved == null) assertFalse(store.values.containsKey(key));
                else assertEquals("8", store.getString(key, ""));
            }
        }
    }

    @Test
    public void historyDetailsRemainReadableFromTheSidebar() throws InterruptedException {
        com.douai.module.config.AutomationHistoryStore history = new com.douai.module.config.AutomationHistoryStore(activity);
        history.upsert(new com.douai.module.config.AutomationHistoryStore.Entry("ui-history", "reply", "target-id",
                "目标用户", "收到消息", "生成回复", "model", "sent", System.currentTimeMillis(), System.currentTimeMillis()));
        screen.openSidebarEntry("reply_history");
        Dialog list = ShadowDialog.getLatestDialog();
        assertTrue(list.isShowing());
        ListView historyRows = list.getWindow().getDecorView().findViewWithTag("automation.history");
        long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(5);
        View row = null;
        while (row == null && System.nanoTime() < deadline) {
            ShadowLooper.idleMainLooper();
            row = historyRows.getAdapter().getView(0, null, historyRows);
            if (!"automation.history.ui-history".equals(row.getTag())) {
                row = null;
                java.util.concurrent.locks.LockSupport.parkNanos(
                        java.util.concurrent.TimeUnit.MILLISECONDS.toNanos(10));
            }
        }
        assertNotNull(row);
        row.performClick();
        Dialog detail = ShadowDialog.getLatestDialog();
        assertTrue("History detail window: " + detail.getClass().getName(),
                containsText(detail.getWindow().getDecorView(), "收到消息"));
        assertTrue(containsText(detail.getWindow().getDecorView(), "生成回复"));
        screen.dismissChildPages();
        assertFalse(list.isShowing());
        assertFalse(detail.isShowing());
    }

    @Test public void replyContentModeSwitchesKeepDraftsAndOnlyShowTheirOwnControls() {
        store.putString("auto_message_text", "固定草稿");
        store.putString("reply_prompt", "AI 提示词");
        store.putString("reply_random", "[\"随机草稿\"]");
        store.putString("reply_keywords", "[{\"keyword\":\"茶\",\"reply\":\"关键词草稿\"}]");
        View reply = openCategory("AUTO_REPLY");
        option(reply, "回复内容").performClick();
        Dialog contents = ShadowDialog.getLatestDialog();
        assertEquals(Arrays.asList("固定回复内容"), settingTitles(contents.getWindow().getDecorView()));
        contents.dismiss();
        option(reply, "回复模式").performClick();
        ((AlertDialog) ShadowDialog.getLatestDialog()).getListView().performItemClick(null, 1, 1);
        option(reply, "回复内容").performClick();
        contents = ShadowDialog.getLatestDialog();
        assertEquals(Arrays.asList("模型配置", "二级提示词"), settingTitles(contents.getWindow().getDecorView()));
        contents.dismiss();
        option(reply, "回复模式").performClick();
        ((AlertDialog) ShadowDialog.getLatestDialog()).getListView().performItemClick(null, 3, 3);
        option(reply, "回复内容").performClick();
        assertTrue(containsText(ShadowDialog.getLatestDialog().getWindow().getDecorView(), "随机草稿"));
        ShadowDialog.getLatestDialog().dismiss();
        assertEquals("固定草稿", store.getString("auto_message_text", ""));
        assertEquals("AI 提示词", store.getString("reply_prompt", ""));
        assertEquals("[{\"keyword\":\"茶\",\"reply\":\"关键词草稿\"}]", store.getString("reply_keywords", ""));
    }

    @Test public void replyMediaRecognitionKeepsAiChoicesAcrossOtherModesWithoutChangingCommentRecognition() {
        store.putBoolean("comment_recognize_images", false);
        store.putBoolean("comment_recognize_video", true);
        View reply = openCategory("AUTO_REPLY");
        assertFalse(option(reply, "素材识别").isEnabled());
        assertEquals("未启用", ((TextView) reply.findViewWithTag("settings.value.素材识别")).getText().toString());
        option(reply, "回复模式").performClick();
        ((AlertDialog) ShadowDialog.getLatestDialog()).getListView().performItemClick(null, 1, 1);
        assertTrue(option(reply, "素材识别").isEnabled());
        assertEquals("图片", ((TextView) reply.findViewWithTag("settings.value.素材识别")).getText().toString());
        option(reply, "素材识别").performClick();
        Dialog recognition = ShadowDialog.getLatestDialog();
        View media = recognition.getWindow().getDecorView();
        assertEquals(Arrays.asList("识别图片", "识别视频"), settingTitles(media));
        assertTrue(toggle(media, "识别图片").isChecked());
        assertFalse(toggle(media, "识别视频").isChecked());
        assertFalse(containsText(media, "需模型支持图片输入"));
        assertFalse(containsText(media, "优先对方附图，无附图才读作品图片/封面"));
        assertFalse(containsText(media, "抽帧不含音频"));
        assertFalse(containsText(media, "私聊/群聊加密原视频暂不支持"));
        toggle(media, "识别图片").setChecked(false);
        assertEquals("不识别", ((TextView) reply.findViewWithTag("settings.value.素材识别")).getText().toString());
        toggle(media, "识别视频").setChecked(true);
        assertEquals("视频", ((TextView) reply.findViewWithTag("settings.value.素材识别")).getText().toString());
        recognition.dismiss();
        for (int mode : new int[]{0, 2, 3}) {
            option(reply, "回复模式").performClick();
            ((AlertDialog) ShadowDialog.getLatestDialog()).getListView().performItemClick(null, mode, mode);
            assertFalse(option(reply, "素材识别").isEnabled());
            assertEquals("未启用", ((TextView) reply.findViewWithTag("settings.value.素材识别")).getText().toString());
            assertFalse(store.getBoolean(LocalOptions.REPLY_RECOGNIZE_IMAGES, true));
            assertTrue(store.getBoolean(LocalOptions.REPLY_RECOGNIZE_VIDEO, false));
        }
        option(reply, "回复模式").performClick();
        ((AlertDialog) ShadowDialog.getLatestDialog()).getListView().performItemClick(null, 1, 1);
        assertTrue(option(reply, "素材识别").isEnabled());
        assertEquals("视频", ((TextView) reply.findViewWithTag("settings.value.素材识别")).getText().toString());
        option(reply, "素材识别").performClick();
        media = ShadowDialog.getLatestDialog().getWindow().getDecorView();
        assertFalse(toggle(media, "识别图片").isChecked());
        assertTrue(toggle(media, "识别视频").isChecked());
        toggle(media, "识别图片").setChecked(true);
        assertEquals("图片、视频", ((TextView) reply.findViewWithTag("settings.value.素材识别")).getText().toString());
        assertFalse(store.getBoolean("comment_recognize_images", true));
        assertTrue(store.getBoolean("comment_recognize_video", false));
    }

    @Test public void interactionAutomationOffDoesNotMisreportTheAutoReplyMasterAsPaused() {
        store.putBoolean("native_auto_reply", true);
        View reply = openCategory("AUTO_REPLY");
        assertTrue(toggle(reply, "开启自动回复").isChecked());
        assertFalse(store.load().automationEnabled);
        assertFalse(containsText(reply, "已暂停：自动化总开关关闭"));
    }

    @Test public void danmakuReceptionIsIndependentAndPreservesSharedVoicePreferenceAcrossProfiles() {
        HostAdaptation.Profile previous = HostAdaptation.currentProfile();
        try {
            HostAdaptation.setCurrentProfile(HostAdaptation.PROFILE_417);
            store.putBoolean(LocalOptions.REPLY_VOICE, true);
            View reply = openCategory("AUTO_REPLY");
            Switch master = toggle(reply, "开启自动回复");
            Switch danmaku = toggle(reply, "接收弹幕回复");
            assertTrue(danmaku.isEnabled());
            assertFalse(danmaku.isChecked());
            danmaku.setChecked(true);
            assertTrue(store.getBoolean(LocalOptions.DANMAKU_REPLY_ENABLED, false));
            assertFalse(master.isChecked());
            assertFalse(toggle(reply, "接收评论回复").isChecked());
            assertFalse(store.load().automationEnabled);
            assertTrue(containsText((View) danmaku.getParent(), "已暂停：自动回复未开启"));
            master.setChecked(true);
            assertFalse(containsText((View) danmaku.getParent(), "已暂停"));
            assertTrue(toggle(reply, "语音回复").isChecked());
            screen.dismissChildPages();

            HostAdaptation.setCurrentProfile(HostAdaptation.PROFILE_413);
            Switch unsupported = toggle(openCategory("AUTO_REPLY"), "接收弹幕回复");
            assertFalse(unsupported.isEnabled());
            assertFalse(unsupported.isChecked());
            assertTrue(store.getBoolean(LocalOptions.DANMAKU_REPLY_ENABLED, false));
        } finally {
            HostAdaptation.setCurrentProfile(previous);
        }
    }

    @Test public void commentReplyReceptionUsesTheSharedParentControlsWithoutEnablingTheMaster() {
        store.putString("comment_reply_prompt", "保留的旧独立提示词");
        store.putString("comment_reply_daily_limit", "20");
        View reply = openCategory("AUTO_REPLY");
        Switch master = toggle(reply, "开启自动回复");
        Switch comments = toggle(reply, "接收评论回复");
        assertFalse(master.isChecked());
        assertFalse(comments.isChecked());
        assertEquals("固定内容", ((TextView) reply.findViewWithTag("settings.value.回复模式")).getText().toString());
        assertFalse(containsText((View) comments.getParent(), "引用本页回复设置"));
        assertFalse(containsText((View) comments.getParent(), "已暂停"));
        assertNull(reply.findViewWithTag("settings.option.评论回复设置"));
        assertNull(reply.findViewWithTag("settings.toggle.开启评论回复"));
        comments.setChecked(true);
        assertTrue(store.getBoolean(LocalOptions.COMMENT_REPLY_ENABLED, false));
        assertFalse(master.isChecked());
        assertFalse(store.getBoolean("native_auto_reply", false));
        assertFalse(store.load().automationEnabled);
        assertTrue(containsText((View) comments.getParent(), "已暂停：自动回复未开启"));
        master.setChecked(true);
        assertTrue(comments.isChecked());
        assertFalse(containsText((View) comments.getParent(), "已暂停"));
        toggle(reply, "接收私聊").setChecked(false);
        toggle(reply, "接收群聊").setChecked(false);
        assertFalse(store.getBoolean("reply_private_chats", true));
        assertFalse(store.getBoolean("reply_group_chats", false));
        assertTrue(comments.isChecked());
        option(reply, "回复内容").performClick();
        Dialog content = ShadowDialog.getLatestDialog();
        assertEquals(Arrays.asList("固定回复内容"), settingTitles(content.getWindow().getDecorView()));
        editOption(content.getWindow().getDecorView(), "固定回复内容", "所有已接收渠道共享固定正文");
        content.dismiss();
        toggle(reply, "语音回复").setChecked(true);
        editOption(reply, "每日最大回复数", "7");
        editOption(reply, "同一用户回复间隔（分钟）", "2");
        assertEquals("所有已接收渠道共享固定正文", store.getString("auto_message_text", ""));
        assertTrue(store.getBoolean(LocalOptions.REPLY_VOICE, false));
        assertEquals("7", store.getString("reply_daily_limit", ""));
        assertEquals("2", store.getString("reply_user_cooldown_minutes", ""));
        assertEquals("保留的旧独立提示词", store.getString("comment_reply_prompt", ""));
        assertEquals("20", store.getString("comment_reply_daily_limit", ""));
        assertFalse(store.values.containsKey("comment_reply_mode"));
        master.setChecked(false);
        assertTrue(comments.isChecked());
        assertTrue(containsText((View) comments.getParent(), "已暂停：自动回复未开启"));
        comments.setChecked(false);
        assertFalse(containsText((View) comments.getParent(), "已暂停"));
        assertFalse(master.isChecked());
    }

    @Test public void commentReplyReceptionKeepsOneAiPromptAndSharedDeliverySettings() {
        store.putString("reply_mode", "ai");
        store.putString("reply_prompt", "共享二级提示词");
        store.putString("comment_reply_prompt", "历史独立提示词");
        View reply = openCategory("AUTO_REPLY");
        toggle(reply, "接收评论回复").setChecked(true);
        toggle(reply, "开启自动回复").setChecked(true);
        option(reply, "回复内容").performClick();
        Dialog content = ShadowDialog.getLatestDialog();
        assertEquals(Arrays.asList("模型配置", "二级提示词"), settingTitles(content.getWindow().getDecorView()));
        option(content.getWindow().getDecorView(), "二级提示词").performClick();
        PromptEditorDialog prompt = (PromptEditorDialog) ShadowDialog.getLatestDialog();
        setEditorInput(prompt, "二级提示词", "更新后的共享二级提示词");
        prompt.getButton(Dialog.BUTTON_POSITIVE).performClick();
        ShadowLooper.idleMainLooper();
        assertEquals("更新后的共享二级提示词", store.getString("reply_prompt", ""));
        assertEquals("历史独立提示词", store.getString("comment_reply_prompt", ""));
        content.dismiss();
        option(reply, "发送与记录").performClick();
        View delivery = ShadowDialog.getLatestDialog().getWindow().getDecorView();
        toggle(delivery, "保存历史记录").setChecked(true);
        toggle(delivery, "悬浮提示").setChecked(true);
        editOption(delivery, "提示超时（秒）", "10");
        editOption(delivery, "延迟回复", "5");
        assertTrue(store.getBoolean("reply_save_history", false));
        assertTrue(store.getBoolean("reply_tip", false));
        assertEquals("10", store.getString("reply_notice_seconds", ""));
        assertEquals("5", store.getString("reply_delay_seconds", ""));
        assertNull(delivery.findViewWithTag("settings.option.回复历史记录"));
        assertNull(delivery.findViewWithTag("settings.option.评论回复记录"));
        assertFalse(store.values.containsKey("comment_reply_tip_enabled"));
        assertFalse(store.values.containsKey("comment_reply_tip_seconds"));
    }

    @Test public void commentReplySummaryTracksTheParentAndClosedCallbacksCannotWrite() {
        store.putBoolean("native_auto_reply", true);
        store.putBoolean(LocalOptions.COMMENT_REPLY_ENABLED, true);
        View reply = openCategory("AUTO_REPLY");
        Switch master = toggle(reply, "开启自动回复");
        Switch comments = toggle(reply, "接收评论回复");
        assertTrue(comments.isChecked());
        assertFalse(store.load().automationEnabled);
        assertFalse(containsText((View) master.getParent(), "已暂停"));
        assertFalse(containsText((View) comments.getParent(), "已暂停"));
        master.setChecked(false);
        assertTrue(comments.isChecked());
        assertTrue(containsText((View) comments.getParent(), "已暂停：自动回复未开启"));
        master.setChecked(true);
        assertFalse(containsText((View) comments.getParent(), "已暂停"));
        screen.dismissChildPages();
        comments.setChecked(false);
        master.setChecked(false);
        assertTrue(store.getBoolean(LocalOptions.COMMENT_REPLY_ENABLED, false));
        assertTrue(store.getBoolean("native_auto_reply", false));
    }

    @Test public void commentModesKeepDraftsAndOnlyAiModeEnablesMediaControls() {
        store.putString("auto_comment_text", "固定评论草稿");
        store.putString("comment_prompt", "AI 评论提示词");
        store.putBoolean("comment_recognize_video", true);
        View comment = openCategory("AUTO_COMMENT");
        assertTrue(option(comment, "素材识别").isEnabled());
        option(comment, "评论内容").performClick();
        Dialog contents = ShadowDialog.getLatestDialog();
        assertEquals(Arrays.asList("模型配置", "二级提示词"), settingTitles(contents.getWindow().getDecorView()));
        contents.dismiss();
        option(comment, "评论模式").performClick();
        ((AlertDialog) ShadowDialog.getLatestDialog()).getListView().performItemClick(null, 1, 1);
        assertFalse(option(comment, "素材识别").isEnabled());
        option(comment, "评论内容").performClick();
        assertEquals(Arrays.asList("固定评论内容"), settingTitles(ShadowDialog.getLatestDialog().getWindow().getDecorView()));
        ShadowDialog.getLatestDialog().dismiss();
        assertEquals("AI 评论提示词", store.getString("comment_prompt", ""));
        assertTrue(store.getBoolean("comment_recognize_video", false));
        assertEquals("固定评论草稿", store.getString("auto_comment_text", ""));
        option(comment, "评论模式").performClick();
        ((AlertDialog) ShadowDialog.getLatestDialog()).getListView().performItemClick(null, 0, 0);
        assertTrue(option(comment, "素材识别").isEnabled());
    }

    @Test public void commentWorkFilterKeepsTitleAndMigratesLegacyKeywordOnlyWhitelist() {
        store.putString("comment_scope_mode", "whitelist");
        store.putString("comment_scope_keywords", "茶");
        store.putString("comment_scope_fields", "title");
        View comment = openCategory("AUTO_COMMENT");
        option(comment, "作品范围").performClick();
        View fields = ShadowDialog.getLatestDialog().getWindow().getDecorView();
        assertEquals("all", store.getString("comment_scope_mode", ""));
        assertEquals("include", store.getString("comment_filter_mode", ""));
        assertEquals("title", store.getString("comment_filter_fields", ""));
        assertEquals("茶", store.getString("comment_filter_keywords", ""));
        assertNull(fields.findViewWithTag("settings.option.选择作者"));
        assertNotNull(fields.findViewWithTag("settings.option.筛选关键词"));
        option(fields, "作者范围").performClick();
        ((AlertDialog) ShadowDialog.getLatestDialog()).getListView().performItemClick(null, 1, 1);
        assertNotNull(fields.findViewWithTag("settings.option.选择作者"));
        assertEquals("茶", store.getString("comment_scope_keywords", ""));
        assertEquals("title", store.getString("comment_scope_fields", ""));
    }

    @Test public void privateRangeAndDeliveryControlsHideInactiveConditionsWithoutDeletingValues() {
        store.putString("reply_scope_relations", "following");
        store.putString("reply_targets", "101");
        store.putString("reply_notice_seconds", "23");
        View reply = openCategory("AUTO_REPLY");
        toggle(reply, "接收私聊").setChecked(false);
        assertEquals(View.GONE, option(reply, "私聊范围").getVisibility());
        toggle(reply, "接收私聊").setChecked(true);
        assertTrue(option(reply, "私聊范围").isEnabled());
        option(reply, "私聊范围").performClick();
        Dialog scope = ShadowDialog.getLatestDialog();
        View fields = scope.getWindow().getDecorView();
        option(fields, "用户范围").performClick();
        ((AlertDialog) ShadowDialog.getLatestDialog()).getListView().performItemClick(null, 0, 0);
        assertNull(fields.findViewWithTag("settings.option.关注关系"));
        assertNull(fields.findViewWithTag("settings.option.选择用户"));
        assertEquals("following", store.getString("reply_scope_relations", ""));
        assertEquals("101", store.getString("reply_targets", ""));
        scope.dismiss();
        option(reply, "发送与记录").performClick();
        View delivery = ShadowDialog.getLatestDialog().getWindow().getDecorView();
        assertNull(delivery.findViewWithTag("settings.option.提示超时（秒）"));
        toggle(delivery, "悬浮提示").setChecked(true);
        assertNotNull(delivery.findViewWithTag("settings.option.提示超时（秒）"));
        toggle(delivery, "悬浮提示").setChecked(false);
        assertNull(delivery.findViewWithTag("settings.option.提示超时（秒）"));
        assertEquals("23", store.getString("reply_notice_seconds", ""));
    }

    @Test
    public void categorizedAutomationCanStopExistingTasksWithoutAWrenchSettingsSurface() {
        View reply = openCategory("AUTO_REPLY");
        toggle(reply, "开启自动回复").setChecked(true);
        screen.dismissChildPages();
        assertNull(home.findViewWithTag("settings.runtime"));
        option(openCategory("AUTOPLAY"), "互动自动化").performClick();
        View runtime = ShadowDialog.getLatestDialog().getWindow().getDecorView();
        toggle(runtime, "自动点赞").setChecked(true);
        toggle(runtime, "自动关注").setChecked(true);
        assertTrue(store.load().autoLikeEnabled);
        assertTrue(store.load().autoFollowEnabled);
        assertTrue(store.getBoolean("native_auto_reply", false));
        for (TextView control : collect(runtime, TextView.class)) {
            if ("立即停止".contentEquals(control.getText())) control.performClick();
        }
        assertFalse(store.load().automationEnabled);
        assertFalse(store.load().autoLikeEnabled);
        assertFalse(store.load().autoFollowEnabled);
        assertFalse(store.load().autoCommentEnabled);
        assertFalse(store.load().autoMessageEnabled);
        assertFalse(store.getBoolean("native_auto_reply", true));
        assertFalse(store.getBoolean("streak_enabled", true));
        assertFalse(toggle(runtime, "自动点赞").isEnabled());
        assertFalse(toggle(runtime, "自动关注").isEnabled());
    }

    @Test
    public void turningOffADraftDoesNotResumePausedLikes() {
        toggle(openCategory("AUTO_REPLY"), "开启自动回复").setChecked(true);
        screen.dismissChildPages();
        option(openCategory("AUTOPLAY"), "互动自动化").performClick();
        View runtime = ShadowDialog.getLatestDialog().getWindow().getDecorView();
        toggle(runtime, "自动点赞").setChecked(true);
        toggle(runtime, "自动化总开关").setChecked(false);
        screen.dismissChildPages();
        toggle(openCategory("AUTO_REPLY"), "开启自动回复").setChecked(false);
        assertTrue(store.load().autoLikeEnabled);
        assertFalse(store.load().automationEnabled);
        assertFalse(store.load().autoMessageEnabled);
    }

    @Test public void closingAutoplayCategoryClosesItsAutomationDialog() {
        View page = openCategory("AUTOPLAY");
        Dialog category = ShadowDialog.getLatestDialog();
        option(page, "互动自动化").performClick();
        Dialog automation = ShadowDialog.getLatestDialog();
        assertTrue(automation.isShowing());
        category.dismiss();
        ShadowLooper.idleMainLooper();
        assertFalse(automation.isShowing());
    }

    @Test public void downloadTasksRemainAvailableFromTheSidebarWithoutChangingSettings() throws Exception {
        // Full-suite download fixtures retain up to 50 terminal tasks; this case owns an empty-history fixture.
        assertFalse(com.douai.module.feature.DownloadTasks.snapshots().stream().anyMatch(t -> t.cancellable));
        java.lang.reflect.Field tasksField = com.douai.module.feature.DownloadTasks.class.getDeclaredField("TASKS");
        tasksField.setAccessible(true);
        Map<?, ?> retainedTasks = (Map<?, ?>) tasksField.get(null);
        synchronized (retainedTasks) { retainedTasks.clear(); }
        Map<String, Object> original = new HashMap<>(store.values);
        screen.openSidebarEntry("download_tasks");
        Dialog tasks = ShadowDialog.getLatestDialog();
        ShadowLooper.idleMainLooper();
        assertTrue(tasks.isShowing());
        View tasksRoot = tasks.getWindow().getDecorView();
        tasksRoot.measure(View.MeasureSpec.makeMeasureSpec(activity.getResources().getDisplayMetrics().widthPixels,
                        View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(activity.getResources().getDisplayMetrics().heightPixels,
                        View.MeasureSpec.AT_MOST));
        tasksRoot.layout(0, 0, tasksRoot.getMeasuredWidth(), tasksRoot.getMeasuredHeight());
        ListView tasksList = tasksRoot.findViewWithTag("download.tasks");
        assertNotNull(tasksList);
        assertEquals(1, tasksList.getAdapter().getCount());
        assertNull(tasksList.getAdapter().getItem(0));
        assertNotNull(tasksList.findViewWithTag("download.tasks.empty"));
        assertTrue(containsText(tasksRoot, "暂无下载任务"));
        screen.dismissChildPages();
        ShadowLooper.idleMainLooper();
        assertFalse(tasks.isShowing());
        assertEquals(original, store.values);

        screen.openSidebarEntry("download_tasks");
        Dialog reopened = ShadowDialog.getLatestDialog();
        assertTrue(reopened.isShowing());
        screen.dismissChildPages();
        ShadowLooper.idleMainLooper();
        assertFalse(reopened.isShowing());
    }

    @Test public void closedReplyAndCommentPagesIgnoreTheirOldControlsAndEditors() {
        String[][] kinds = {{"AUTO_REPLY", "语音回复", "reply_voice", "回复内容", "固定回复内容", "auto_message_text"},
                {"AUTO_COMMENT", "语音评论", "comment_voice", "评论内容", "固定评论内容", "auto_comment_text"}};
        for (String[] kind : kinds) {
            store.putString("comment_mode", "fixed");
            store.putString(kind[5], "原内容");
            View page = openCategory(kind[0]);
            Switch oldVoice = toggle(page, kind[1]);
            option(page, kind[3]).performClick();
            View contentPage = ShadowDialog.getLatestDialog().getWindow().getDecorView();
            option(contentPage, kind[4]).performClick();
            AlertDialog editor = (AlertDialog) ShadowDialog.getLatestDialog();
            EditText input = editor.getWindow().getDecorView().findViewWithTag("settings.input." + kind[4]);
            input.setText("迟到编辑");
            screen.dismissChildPages();
            ShadowLooper.idleMainLooper();
            assertFalse(editor.isShowing());
            oldVoice.setChecked(true);
            editor.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
            assertFalse(kind[0], store.getBoolean(kind[2], false));
            assertEquals(kind[0], "原内容", store.getString(kind[5], ""));
        }
    }

    @Test public void replyAndCommentActivationPreservesChangesMadeAfterOpeningTheirPage() {
        for (String category : new String[]{"AUTO_REPLY", "AUTO_COMMENT"}) {
            View page = openCategory(category);
            store.save(new FeatureSettings(true, true, true, true, false, false, false,
                    true, "新筛选词", true, 19, true, 37, false, true, true, false, false));
            toggle(page, "AUTO_REPLY".equals(category) ? "开启自动回复" : "开启自动评论").setChecked(true);
            FeatureSettings current = store.load();
            assertTrue(category, current.downloadEnabled);
            assertTrue(category, current.removeWatermark);
            assertEquals(category, "新筛选词", current.keyword);
            assertEquals(category, 19, current.minimumDurationSeconds);
            assertEquals(category, 37, current.minimumLikeCount);
            assertTrue(category, current.autoLikeEnabled);
            assertTrue(category, current.autoFollowEnabled);
            assertTrue(category, current.automationEnabled);
            screen.dismissChildPages();
            ShadowLooper.idleMainLooper();
        }
        assertTrue(store.getBoolean("native_auto_reply", false));
        assertTrue(store.getBoolean("native_auto_comment", false));
    }

    @Test public void automationDialogRefreshesParentSnapshotAndSurvivesOtherCategorySaves() throws Exception {
        View autoplay = openCategory("AUTOPLAY");
        option(autoplay, "互动自动化").performClick();
        Dialog automation = ShadowDialog.getLatestDialog();
        View controls = automation.getWindow().getDecorView();
        toggle(controls, "自动化总开关").setChecked(true);
        toggle(controls, "自动点赞").setChecked(true);
        java.lang.reflect.Field snapshot = ModuleSettingsScreen.class.getDeclaredField("settings");
        snapshot.setAccessible(true);
        FeatureSettings parent = (FeatureSettings) snapshot.get(screen);
        assertTrue(parent.automationEnabled);
        assertTrue(parent.autoLikeEnabled);
        automation.dismiss();
        ShadowLooper.idleMainLooper();
        toggle(autoplay, "自动滑动到下一个视频").setChecked(true);
        assertTrue(store.load().automationEnabled);
        assertTrue(store.load().autoLikeEnabled);
        screen.dismissChildPages();
        toggle(openCategory("DOWNLOAD"), "启用下载菜单").setChecked(true);
        assertTrue(store.load().downloadEnabled);
        assertTrue(store.load().automationEnabled);
        assertTrue(store.load().autoLikeEnabled);

        screen.dismissChildPages();
        option(openCategory("AUTOPLAY"), "互动自动化").performClick();
        ShadowDialog.getLatestDialog().getWindow().getDecorView()
                .findViewWithTag("automation.stop").performClick();
        parent = (FeatureSettings) snapshot.get(screen);
        assertFalse(parent.automationEnabled);
        assertFalse(parent.autoLikeEnabled);
        assertTrue(parent.downloadEnabled);
    }

    @Test
    public void migratedDownloadVersionAndShortVideoControlsRemainAccessibleFromTheirCategories() {
        store.settings = new FeatureSettings(true, false, false, false, false, false, false,
                false, "", false, 0, false, 0, false, false, false, false, false);
        View download = openCategory("DOWNLOAD");
        assertTrue(toggle(download, "启用下载菜单").isChecked());
        toggle(download, "启用下载菜单").setChecked(false);
        assertFalse(store.load().downloadEnabled);
        toggle(download, "无水印下载图集或者视频").setChecked(true);
        assertTrue(store.load().removeWatermark);
        assertFalse(store.load().downloadEnabled);
        screen.dismissChildPages();
        option(openCategory("SPOOF"), "版本信息").performClick();
        Dialog parent = ShadowDialog.getLatestDialog();
        View runtime = parent.getWindow().getDecorView();
        toggle(runtime, "版本信息修改").setChecked(true);
        editOption(runtime, "版本名称", "40.6.1");
        assertTrue(parent.isShowing());
        assertEquals("40.6.1", store.getString("fake_version_name", ""));
        editOption(runtime, "版本号", "400602");
        assertTrue(parent.isShowing());
        assertTrue(store.getBoolean("spoof_version", false));
        assertEquals("400602", store.getString("fake_version_code", ""));
        screen.dismissChildPages();
        View filters = openCategory("FILTER");
        assertFalse(option(filters, "最短时长（秒）").isEnabled());
        toggle(filters, "过滤总开关").setChecked(true);
        toggle(filters, "过滤短视频").setChecked(true);
        editOption(filters, "最短时长（秒）", "10");
        assertTrue(store.load().minimumDurationEnabled);
        assertEquals(10, store.load().minimumDurationSeconds);
    }

    @Test
    public void immersiveBarControlsAndRefreshConfirmationUseOneCategorizedSurface() {
        View page = openCategory("INTERFACE");
        option(page, "沉浸式全屏").performClick();
        Dialog bars = ShadowDialog.getLatestDialog();
        View controls = bars.getWindow().getDecorView();
        assertEquals(Arrays.asList("隐藏状态栏", "隐藏导航栏"), settingTitles(controls));
        toggle(controls, "隐藏状态栏").setChecked(true);
        assertTrue(store.getBoolean("remove_black_edges", false));
        assertFalse(store.getBoolean("hide_navigation_bar", false));
        toggle(controls, "隐藏导航栏").setChecked(true);
        toggle(controls, "隐藏状态栏").setChecked(false);
        assertFalse(store.getBoolean("remove_black_edges", true));
        assertTrue(store.getBoolean("hide_navigation_bar", false));
        bars.dismiss();
        ShadowLooper.idleMainLooper();
        toggle(page, "首页刷新确认").setChecked(true);
        assertTrue(store.getBoolean("confirm_refresh", false));
        option(page, "沉浸式全屏").performClick();
        controls = ShadowDialog.getLatestDialog().getWindow().getDecorView();
        assertFalse(toggle(controls, "隐藏状态栏").isChecked());
        assertTrue(toggle(controls, "隐藏导航栏").isChecked());
        assertNull(home.findViewWithTag("settings.runtime"));
    }

    @Test
    public void downloadRelatedEnablementKeepsItsSingleMenuSwitchInSync() {
        View page = openCategory("DOWNLOAD");
        Switch menu = toggle(page, "启用下载菜单");
        assertFalse(menu.isChecked());
        Switch direct = toggle(page, "直接保存全部媒体");
        assertFalse(direct.isChecked());
        assertFalse(containsText((View) direct.getParent(), "开启后手势直接保存视频或全部图片，不显示下载选择。"));
        direct.setChecked(true);
        assertTrue(menu.isChecked());
        assertTrue(store.load().downloadEnabled);
        assertTrue(store.getBoolean(LocalOptions.OFFICIAL_DOWNLOAD_DIRECT, false));
        menu.setChecked(false);
        toggle(page, "自定义文件名").setChecked(true);
        assertTrue(menu.isChecked());
        assertTrue(store.load().downloadEnabled);
        menu.setChecked(false);
        toggle(page, "去除下载限制").setChecked(true);
        assertTrue(menu.isChecked());
        assertTrue(store.load().downloadEnabled);
        menu.setChecked(false);
        assertFalse(store.load().downloadEnabled);
        assertTrue(store.getBoolean("download_custom_name", false));
        assertTrue(store.getBoolean("remove_download_limits", false));
        assertTrue(store.getBoolean(LocalOptions.OFFICIAL_DOWNLOAD_DIRECT, false));
    }

    @Test
    public void commentChoiceDraftIsDiscardedOnBackAndOnlySaveUpdatesTheOptionSummary() {
        View page = openCategory("COMMENT");
        View tools = option(page, "长按操作");
        assertNull(page.findViewWithTag("settings.toggle.长按操作"));
        assertTrue(tools.performClick());
        AlertDialog choices = (AlertDialog) ShadowDialog.getLatestDialog();
        bindDialogChoices(choices);
        choices.getListView().performItemClick(null, 0, 0);
        choices.cancel();
        ShadowLooper.idleMainLooper();
        assertFalse(store.getBoolean("copy_comment_text", false));
        assertFalse(store.getBoolean("comment_media_tools", false));
        assertFalse(containsText(tools, "复制评论"));
        assertTrue(tools.performClick());
        choices = (AlertDialog) ShadowDialog.getLatestDialog();
        bindDialogChoices(choices);
        assertFalse(choices.getListView().isItemChecked(0));
        choices.getListView().performItemClick(null, 0, 0);
        choices.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        ShadowLooper.idleMainLooper();
        assertTrue(store.getBoolean("copy_comment_text", false));
        assertFalse(store.getBoolean("comment_media_tools", false));
        assertFalse(store.getBoolean("copy_source_data", false));
        assertTrue(containsText(tools, "复制评论"));
    }

    @Test
    public void gestureEditorsHaveNineIndependentSelectorsInThreeRows() {
        View page = openCategory("INTERFACE");
        String[] names = {"长按事件", "双击事件"};
        String[] prefixes = {"long_press", "double_tap"};
        for (int gesture = 0; gesture < names.length; gesture++) {
            option(page, names[gesture]).performClick();
            Dialog gridDialog = ShadowDialog.getLatestDialog();
            View gridPage = gridDialog.getWindow().getDecorView();
            ViewGroup grid = gridPage.findViewWithTag("settings.gesture.grid." + prefixes[gesture]);
            assertNotNull(names[gesture], grid);
            assertEquals(3, grid.getChildCount());
            for (int row = 0; row < 3; row++) {
                ViewGroup cells = (ViewGroup) grid.getChildAt(row);
                assertEquals(3, cells.getChildCount());
                for (int column = 0; column < 3; column++) {
                    int region = row * 3 + column;
                    String key = prefixes[gesture] + "_" +
                            com.douai.module.feature.FeedGestureToolsHook.REGION_IDS[region];
                    View cell = gridPage.findViewWithTag("settings.gesture." + key);
                    assertSame(cells.getChildAt(column), cell);
                    assertTrue(cell.performClick());
                    AlertDialog chooser = (AlertDialog) ShadowDialog.getLatestDialog();
                    assertTrue(chooser.getListView().isItemChecked(0));
                    chooser.getListView().performItemClick(null, 2, 2);
                    ShadowLooper.idleMainLooper();
                    assertEquals("copy_text", store.getString(key, "none"));
                    assertTrue(names[gesture] + " region " + region + " keeps grid open", gridDialog.isShowing());
                }
            }
            // Open the next sibling before the pending dismissal callback executes.
            gridDialog.dismiss();
        }
        assertEquals(18, store.values.size());
    }

    @Test
    public void queuedGridDismissalClosesItsOldChooserWithoutClosingTheNextGrid() {
        View page = openCategory("INTERFACE");
        option(page, "长按事件").performClick();
        Dialog firstGrid = ShadowDialog.getLatestDialog();
        firstGrid.getWindow().getDecorView().findViewWithTag("settings.gesture.long_press_top_left").performClick();
        Dialog oldChooser = ShadowDialog.getLatestDialog();
        assertTrue(oldChooser.isShowing());
        firstGrid.dismiss();
        option(page, "双击事件").performClick();
        Dialog nextGrid = ShadowDialog.getLatestDialog();
        assertNotSame(firstGrid, nextGrid);
        ShadowLooper.idleMainLooper();
        assertFalse(firstGrid.isShowing());
        assertFalse(oldChooser.isShowing());
        assertTrue(nextGrid.isShowing());
        assertNotNull(nextGrid.getWindow().getDecorView().findViewWithTag("settings.gesture.grid.double_tap"));
    }

    @Test
    public void gestureEditorInheritsLegacyColumnsAndChangesOnlyTheSelectedCell() {
        store.putString("long_press_left", "copy_text");
        store.putString("long_press_top_left", "none");
        View page = openCategory("INTERFACE");
        option(page, "长按事件").performClick();
        Dialog gridDialog = ShadowDialog.getLatestDialog();
        View gridPage = gridDialog.getWindow().getDecorView();
        String[] ids = {"top_left", "middle_left", "bottom_left"};
        for (int index = 0; index < ids.length; index++) {
            View cell = gridPage.findViewWithTag("settings.gesture.long_press_" + ids[index]);
            TextView preview = cell.findViewWithTag("settings.gesture.value.long_press_" + ids[index]);
            assertEquals(index == 0 ? "无" : "复制文案", preview.getText().toString());
        }
        assertTrue(gridPage.findViewWithTag("settings.gesture.long_press_middle_left").performClick());
        AlertDialog chooser = (AlertDialog) ShadowDialog.getLatestDialog();
        assertTrue(chooser.getListView().isItemChecked(2));
        chooser.getListView().performItemClick(null, 4, 4);
        ShadowLooper.idleMainLooper();
        assertEquals("open_comments", store.getString("long_press_middle_left", "none"));
        assertEquals("copy_text", store.getString("long_press_left", "none"));
        assertEquals("none", store.getString("long_press_top_left", "missing"));
        assertFalse(store.values.containsKey("long_press_bottom_left"));
        screen.dismissChildPages();
        assertFalse(gridDialog.isShowing());
    }

    @Test
    public void narrowGestureGridKeepsNineCellsAndWrappedActionLabelsWithinBounds() {
        View page = openCategory("INTERFACE");
        store.putString("double_tap_action", "toggle_components");
        option(page, "双击事件").performClick();
        View gridPage = ShadowDialog.getLatestDialog().getWindow().getDecorView();
        ViewGroup grid = gridPage.findViewWithTag("settings.gesture.grid.double_tap");
        grid.measure(View.MeasureSpec.makeMeasureSpec(250, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(560, View.MeasureSpec.AT_MOST));
        grid.layout(0, 0, 250, grid.getMeasuredHeight());
        for (int row = 0; row < 3; row++) {
            ViewGroup cells = (ViewGroup) grid.getChildAt(row);
            int lastRight = 0;
            for (int column = 0; column < 3; column++) {
                View cell = cells.getChildAt(column);
                assertTrue(cell.getLeft() >= lastRight);
                assertTrue(cell.getRight() <= cells.getWidth());
                assertTrue(cell.getHeight() >= 84);
                for (TextView label : collect(cell, TextView.class)) {
                    assertNotNull(label.getLayout());
                    for (int line = 0; line < label.getLayout().getLineCount(); line++) {
                        assertEquals(0, label.getLayout().getEllipsisCount(line));
                    }
                }
                lastRight = cell.getRight();
            }
        }
    }

    @Test
    @Config(qualifiers = "w296dp-h560dp-mdpi")
    public void longCategoryHeadingFitsOnANarrowScreenWithLargerFonts() {
        android.content.res.Configuration configuration = new android.content.res.Configuration(
                activity.getResources().getConfiguration());
        configuration.fontScale = 1.3f;
        activity.getResources().updateConfiguration(configuration,
                activity.getResources().getDisplayMetrics());
        screen = new ModuleSettingsScreen(activity, store);
        home = screen.createView();
        activity.setContentView(home);
        View page = openCategory("STREAK");
        ViewGroup container = page.findViewById(android.R.id.content);
        ViewGroup panel = (ViewGroup) container.getChildAt(0);
        panel.measure(View.MeasureSpec.makeMeasureSpec(296, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(560, View.MeasureSpec.EXACTLY));
        panel.layout(0, 0, 296, 560);
        TextView heading = (TextView) ((ViewGroup) panel.getChildAt(0)).getChildAt(1);
        assertTrue(heading.getPaint().measureText(heading.getText().toString()) <= heading.getWidth());
    }

    @Test
    public void narrowSubpagesKeepEntireLabelsAndControlsWithinTheirRows() {
        for (String category : Arrays.asList("INTERFACE", "FILTER", "DOWNLOAD", "AUTO_REPLY", "AUTO_COMMENT", "COMMENT", "MESSAGE")) {
            View page = openCategory(category);
            ViewGroup container = page.findViewById(android.R.id.content);
            View panel = container.getChildAt(0);
            panel.measure(View.MeasureSpec.makeMeasureSpec(296, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(560, View.MeasureSpec.EXACTLY));
            panel.layout(0, 0, 296, 560);
            int measuredRows = 0;
            for (ViewGroup row : settingRows(page)) {
                if (hasGoneAncestor(row, page)) continue;
                measuredRows++;
                assertTrue(category + " label width", row.getChildAt(0).getWidth() > 0);
                View labels = row.getChildAt(0);
                TextView title = (TextView) ((ViewGroup) labels).getChildAt(0);
                Layout textLayout = title.getLayout();
                assertNotNull(category + " " + title.getText(), textLayout);
                for (int line = 0; line < textLayout.getLineCount(); line++) {
                    assertEquals(title.getText().toString(), 0, textLayout.getEllipsisCount(line));
                }
                if (row.getChildCount() > 1) {
                    View control = row.getChildAt(1);
                    assertTrue(title.getText().toString(), labels.getRight() <= control.getLeft());
                    assertTrue(title.getText().toString(), control.getRight() <= row.getWidth());
                }
            }
            assertTrue(category + " must retain visible settings rows", measuredRows > 0);
            assertEquals(0, collect(page, EditText.class).size());
            screen.dismissChildPages();
        }
    }

    private static boolean hasGoneAncestor(View view, View boundary) {
        while (true) {
            if (view.getVisibility() == View.GONE) return true;
            if (view == boundary || !(view.getParent() instanceof View)) return false;
            view = (View) view.getParent();
        }
    }

    private static void bindDialogChoices(AlertDialog dialog) {
        ShadowLooper.idleMainLooper();
        ListView choices = dialog.getListView();
        choices.measure(View.MeasureSpec.makeMeasureSpec(360, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(600, View.MeasureSpec.AT_MOST));
        choices.layout(0, 0, choices.getMeasuredWidth(), choices.getMeasuredHeight());
        ShadowLooper.idleMainLooper();
    }

    private View openCategory(String category) {
        View row = home.findViewWithTag("settings.category." + category);
        assertNotNull(category, row);
        assertTrue(category, row.performClick());
        Dialog dialog = ShadowDialog.getLatestDialog();
        assertNotNull(category, dialog);
        assertTrue(category, dialog.isShowing());
        return dialog.getWindow().getDecorView();
    }

    private static Switch toggle(View page, String title) {
        Switch toggle = page.findViewWithTag("settings.toggle." + title);
        assertNotNull(title, toggle);
        return toggle;
    }

    private static View option(View page, String title) {
        View row = page.findViewWithTag("settings.option." + title);
        assertNotNull(title, row);
        return row;
    }

    private static List<String> listLabels(ListView list) {
        List<String> labels = new ArrayList<>();
        for (int index = 0; index < list.getAdapter().getCount(); index++) {
            Object item = list.getAdapter().getItem(index);
            labels.add(String.valueOf(item));
        }
        return labels;
    }

    private static void editOption(View page, String title, String value) {
        View row = option(page, title);
        assertTrue(title, row.isEnabled());
        assertTrue(title, row.performClick());
        Dialog latest = ShadowDialog.getLatestDialog();
        assertTrue(title, latest instanceof AlertDialog);
        AlertDialog editor = (AlertDialog) latest;
        EditText input = editor.getWindow().getDecorView().findViewWithTag("settings.input." + title);
        assertNotNull(title, input);
        input.setText(value);
        editor.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        ShadowLooper.idleMainLooper();
        assertFalse(title, editor.isShowing());
    }

    private static void setEditorInput(Dialog dialog, String label, String value) {
        EditText input = null;
        for (EditText candidate : collect(dialog.getWindow().getDecorView(), EditText.class)) {
            if (label.equals(candidate.getContentDescription())) { input = candidate; break; }
        }
        assertNotNull(label, input);
        input.setText(value);
    }

    private static void assertUnavailableFiltersRemainDisabled(View page) {
        for (String title : Arrays.asList("整页筛空时保留原列表", "去小游戏开关", "去长视频开关")) {
            assertTrue(title, toggle(page, title).isEnabled());
        }
        assertTrue(option(page, "最长时长（秒）").isEnabled());
    }

    private static List<String> settingTitles(View root) {
        List<String> result = new ArrayList<>();
        for (ViewGroup row : settingRows(root)) {
            ViewGroup labels = (ViewGroup) row.getChildAt(0);
            result.add(((TextView) labels.getChildAt(0)).getText().toString());
        }
        return result;
    }

    private static List<ViewGroup> settingRows(View root) {
        List<ViewGroup> result = new ArrayList<>();
        collectSettingRows(root, result);
        return result;
    }

    private static void collectSettingRows(View root, List<ViewGroup> result) {
        if (root instanceof Switch && String.valueOf(root.getTag()).startsWith("settings.toggle.")) {
            result.add((ViewGroup) root.getParent());
            return;
        }
        if (String.valueOf(root.getTag()).startsWith("settings.option.")) {
            result.add((ViewGroup) root);
            return;
        }
        if (root instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) root;
            for (int index = 0; index < group.getChildCount(); index++) {
                collectSettingRows(group.getChildAt(index), result);
            }
        }
    }

    private static List<View> optionRows(View root) {
        List<View> result = new ArrayList<>();
        for (ViewGroup row : settingRows(root)) {
            if (String.valueOf(row.getTag()).startsWith("settings.option.")) result.add(row);
        }
        return result;
    }

    private static boolean containsText(View root, String fragment) {
        for (TextView text : collect(root, TextView.class)) {
            if (text.getText().toString().contains(fragment)) return true;
        }
        return false;
    }

    private static <T extends View> List<T> collect(View root, Class<T> type) {
        List<T> result = new ArrayList<>();
        if (type.isInstance(root)) result.add(type.cast(root));
        if (root instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) root;
            for (int index = 0; index < group.getChildCount(); index++) {
                result.addAll(collect(group.getChildAt(index), type));
            }
        }
        return result;
    }

    private static final class MemoryStore implements SettingsStore {
        boolean inHost = true;
        final Map<String, Object> values = new HashMap<>();
        final Map<String, Integer> stringWrites = new HashMap<>();
        FeatureSettings settings = FeatureSettings.defaults();
        public FeatureSettings load() { return settings; }
        public void save(FeatureSettings settings) { this.settings = settings; }
        public boolean getBoolean(String key, boolean fallback) {
            return values.containsKey(key) ? (Boolean) values.get(key) : fallback;
        }
        public String getString(String key, String fallback) {
            return values.containsKey(key) ? (String) values.get(key) : fallback;
        }
        public void putBoolean(String key, boolean value) { values.put(key, value); }
        public void putString(String key, String value) {
            values.put(key, value);
            stringWrites.put(key, stringWrites.getOrDefault(key, 0) + 1);
        }
        public boolean isInHost() { return inHost; }
    }
}
