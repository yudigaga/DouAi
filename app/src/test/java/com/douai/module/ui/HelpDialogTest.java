package com.douai.module.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.view.KeyEvent;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;

import com.douai.module.config.FeatureSettings;
import com.douai.module.config.SettingsStore;
import com.douai.module.config.SidebarSettings;
import com.douai.module.feature.FeedGestureToolsHook;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.shadows.ShadowLooper;

import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(manifest = Config.NONE, sdk = 35, packageName = "com.douai.module")
public final class HelpDialogTest {
    private Activity activity;
    private ModuleSettingsScreen screen;
    private View home;

    @Before public void setup() {
        activity = Robolectric.buildActivity(Activity.class).setup().get();
        screen = new ModuleSettingsScreen(activity, new MemoryStore());
        home = screen.createView();
        activity.setContentView(home);
    }

    @After public void close() {
        screen.dismissChildPages();
        activity.finish();
        ShadowLooper.idleMainLooper();
    }

    @Test public void aboutFollowsExtensionAndKeepsItsExistingProjectInformation() {
        View extension = home.findViewWithTag("settings.category.EXTENSION");
        View about = home.findViewWithTag("settings.category.ABOUT");
        LinearLayout list = (LinearLayout) extension.getParent();
        assertNull(home.findViewWithTag("settings.category.ANALYTICS"));
        assertNull(home.findViewWithTag("settings.category.BACKUP"));
        View download = home.findViewWithTag("settings.category.DOWNLOAD");
        assertNull(home.findViewWithTag("settings.group.download-tools"));
        assertNull(home.findViewWithTag("settings.group.local-help"));
        View spoof = home.findViewWithTag("settings.category.SPOOF");
        assertNotNull(download);
        assertNotNull(spoof);
        assertSame(list, download.getParent());
        assertSame(list, spoof.getParent());
        assertSame(list, about.getParent());
        assertTrue(list.indexOfChild(download) < list.indexOfChild(extension));
        assertTrue(list.indexOfChild(extension) < list.indexOfChild(spoof));
        assertTrue(list.indexOfChild(spoof) < list.indexOfChild(about));
        assertEquals(View.GONE, ((LinearLayout) about).getChildAt(1).getVisibility());
        about.performClick();
        AlertDialog page = latest();
        TextView details = page.findViewById(android.R.id.content).findViewWithTag("about.details");
        assertTrue(details.getText().toString().contains(AboutDialog.SOURCE_URL));
        assertTrue(details.getText().toString().contains(AboutDialog.RELEASES_URL));
        assertTrue(details.getText().toString().contains(AboutDialog.LSP_URL));
        assertTrue(details.getText().toString().contains(AboutDialog.MIUIX_URL));
        assertTrue(details.getText().toString().contains("免责协议"));
        assertTrue(details.getText().toString().contains(AboutDialog.DISCLAIMER_TEXT));
        assertNotNull(page.getWindow().getDecorView().findViewWithTag("about.help"));
        assertNotNull(page.getWindow().getDecorView().findViewWithTag("about.debug"));
    }

    @Test public void aboutOpensDebugLogsAndClosingSettingsClosesTheChild() {
        home.findViewWithTag("settings.category.ABOUT").performClick();
        AlertDialog about = latest();
        about.getWindow().getDecorView().findViewWithTag("about.debug").performClick();
        AlertDialog logs = latest();
        assertTrue(about.isShowing());
        assertNotNull(logs.getWindow().getDecorView().findViewWithTag("debug.logs.enabled"));
        screen.dismissChildPages();
        assertFalse(logs.isShowing());
        assertFalse(about.isShowing());
    }

    @Test public void helpSearchFindsBodyContentAndReturningFromTopicPreservesQuery() {
        AlertDialog help = openHelp();
        EditText search = help.getWindow().getDecorView().findViewWithTag("help.search");
        search.setText("{voice}");
        assertFalse(HelpContent.search("{voice}").isEmpty());
        HelpContent.Section match = HelpContent.search("{voice}").get(0);
        help.getWindow().getDecorView().findViewWithTag("help.topic." + match.id).performClick();
        ShadowLooper.idleMainLooper();
        TextView body = help.getWindow().getDecorView().findViewWithTag("help.body");
        for (HelpContent.Part part : match.parts) {
            assertTrue(body.getText().toString().contains(part.title));
            assertTrue(body.getText().toString().contains(part.text));
        }
        assertTrue(body.isTextSelectable());
        help.getButton(AlertDialog.BUTTON_NEGATIVE).performClick();
        ShadowLooper.idleMainLooper();
        assertTrue(help.isShowing());
        assertNull(help.getWindow().getDecorView().findViewWithTag("help.body"));
        assertEquals("{voice}", ((EditText) help.getWindow().getDecorView().findViewWithTag("help.search")).getText().toString());
        search.setText("没有这样的帮助XYZ");
        assertNotNull(help.getWindow().getDecorView().findViewWithTag("help.empty"));
        search.setText("");
        assertNotNull(help.getWindow().getDecorView().findViewWithTag("help.topic." + match.id));
    }

    @Test public void hardwareBackReturnsFromTopicThenClosesHelpAndKeepsAbout() {
        home.findViewWithTag("settings.category.ABOUT").performClick();
        AlertDialog about = latest();
        about.getWindow().getDecorView().findViewWithTag("about.help").performClick();
        AlertDialog help = latest();
        ShadowLooper.idleMainLooper();
        EditText search = help.getWindow().getDecorView().findViewWithTag("help.search");
        search.setText("GET");
        HelpContent.Section section = HelpContent.search("GET").get(0);
        help.getWindow().getDecorView().findViewWithTag("help.topic." + section.id).performClick();
        help.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK));
        help.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK));
        assertTrue(help.isShowing());
        assertNotNull(help.getWindow().getDecorView().findViewWithTag("help.search"));
        help.getButton(AlertDialog.BUTTON_NEGATIVE).performClick();
        assertFalse(help.isShowing());
        assertTrue(about.isShowing());
    }

    @Test public void playbackHelpFindsModuleOnlyModeAndExplainsFixedPresetsAndRetainedChoices() {
        AlertDialog help = openHelp();
        EditText search = help.getWindow().getDecorView().findViewWithTag("help.search");
        search.setText("仅模块控制倍速");
        assertTrue(HelpContent.search("仅模块控制倍速").stream().anyMatch(section -> "playback".equals(section.id)));
        help.getWindow().getDecorView().findViewWithTag("help.topic.playback").performClick();
        ShadowLooper.idleMainLooper();
        String text = ((TextView) help.getWindow().getDecorView().findViewWithTag("help.body")).getText().toString();
        assertTrue(text.contains("0.75x、1x、1.25x、1.5x、2x、3x、4x"));
        assertTrue(text.contains("不再手动输入数值"));
        assertTrue(text.contains("默认由模块保持 1x"));
        assertTrue(text.contains("官方倍速请求不再作为播放目标"));
        assertTrue(text.contains("原设置保留"));
        assertTrue(text.contains("由仅模块控制倍速启用"));
        assertFalse(text.contains("0.25 至 4"));
    }

    @Test public void apiNetworkHelpIsSearchableByAppAndExplainsSurfingRules() {
        AlertDialog help = openHelp();
        View root = help.getWindow().getDecorView();
        EditText search = root.findViewWithTag("help.search");
        for (String query : new String[]{"API 网络分流", "surfing tts", "io.github.yudigaga.douai"}) {
            search.setText(query);
            assertNotNull(query, root.findViewWithTag("help.topic.api_network"));
        }
        root.findViewWithTag("help.topic.api_network").performClick();
        ShadowLooper.idleMainLooper();
        String text = ((TextView) root.findViewWithTag("help.body")).getText().toString();
        assertTrue(text.contains("无需把抖音加入代理"));
        assertTrue(text.contains("不会改由抖音发起"));
        assertTrue(text.contains("白名单模式下，保留原有应用"));
        assertTrue(text.contains("0:io.github.yudigaga.douai"));
        assertTrue(text.contains("黑名单模式下，确保 DouAi 未被排除"));
        assertTrue(text.contains("取决于分流规则"));
    }

    @Test public void modelHelpSeparatesSavingProfilesFromChoosingAFeatureOrGlobalDefault() {
        HelpContent.Section models = HelpContent.search("模型管理").stream()
                .filter(section -> "models".equals(section.id)).findFirst().get();
        StringBuilder body = new StringBuilder();
        for (HelpContent.Part part : models.parts) body.append(part.title).append('\n').append(part.text);
        String text = body.toString();
        assertTrue(text.contains("添加并保存模型"));
        assertTrue(text.contains("不改变任何功能的模型选择"));
        assertTrue(text.contains("先选功能"));
        assertTrue(text.contains("全局默认"));
        assertTrue(text.contains("本地数据分析"));
        assertFalse(text.contains("添加并启用"));
        assertFalse(text.contains("全局启用模型"));
        assertFalse(text.contains("先启用全局"));
    }

    @Test public void speechHelpExplainsUnfilteredBrowsingAndTheLocalCache() {
        String voices = helpPart("speech", "音色标签、搜索与中文译名");
        assertTrue(voices.contains("默认不限语言"));
        assertTrue(voices.contains("查看音色"));
        assertTrue(voices.contains("重置筛选"));
        assertTrue(voices.contains("加载更多"));
        assertTrue(voices.contains("从上次的进度继续加载"));
        assertTrue(voices.contains("全部有效缓存"));
        assertTrue(helpPart("speech", "Breeze Blue 语音指令").contains("自动、开启或关闭"));
        assertTrue(helpPart("speech", "配置 Fish Audio").contains("s3-pro-free"));
        assertTrue(helpPart("speech", "Fish Audio 朗读与高级设置").contains("balanced"));
    }

    @Test public void autoCommentSwitchAndHelpExplainWhenACommentCanStillBeCancelled() {
        home.findViewWithTag("settings.category.AUTO_COMMENT").performClick();
        View page = ShadowDialog.getLatestDialog().getWindow().getDecorView();
        Switch enabled = page.findViewWithTag("settings.toggle.开启自动评论");
        LinearLayout row = (LinearLayout) enabled.getParent();
        TextView summary = (TextView) ((LinearLayout) row.getChildAt(0)).getChildAt(1);
        assertEquals(View.GONE, summary.getVisibility());
        enabled.setChecked(true);
        assertEquals(View.VISIBLE, summary.getVisibility());
        assertTrue(summary.getText().toString().contains("自动提交，无悬浮倒计时"));
        assertEquals(HelpContent.AUTO_COMMENT_STOP, org.robolectric.shadows.ShadowToast.getTextOfLatestToast());

        page.findViewWithTag("settings.option.发送与记录").performClick();
        Switch tip = latest().getWindow().getDecorView().findViewWithTag("settings.toggle.悬浮提示");
        tip.setChecked(true);
        assertTrue(summary.getText().toString().contains("倒计时内可长按取消"));
        latest().dismiss();
        ShadowLooper.idleMainLooper();
        enabled.setChecked(false);
        assertEquals(View.GONE, summary.getVisibility());

        String guidance = helpPart("auto_comment", "自动提交与取消");
        assertTrue(guidance.contains("满足条件后会自动提交评论"));
        assertTrue(guidance.contains("关闭提示后没有这段倒计时"));
        assertTrue(guidance.contains("关闭互动总开关仍会自动评论"));
        assertTrue(guidance.contains("关闭自动评论或点“立即停止”"));
        assertTrue(guidance.contains("收到成功回执"));
    }

    @Test public void helpRoutesRemovedBrowseActionsThroughTheSidebar() {
        String reading = helpPart("reading-41", "记下和找回片段");
        String commentBookmarks = helpPart("reading-41", "评论筛选与收藏");
        String pauseAndSpeed = helpPart("reading-41", "观看暂停与作者倍速");
        String analytics = helpPart("analytics", "首次使用");
        String downloads = helpPart("downloads", "查看下载进度或取消");
        String automation = helpPart("automation", "发送与记录");
        String autoReply = helpPart("auto_reply", "评论回复额度、提示与记录");

        assertTrue(reading.contains("侧边栏"));
        assertFalse(reading.contains("还可从扩展功能打开"));
        assertTrue(commentBookmarks.contains("侧边栏"));
        assertFalse(commentBookmarks.contains("可从扩展功能、手势"));
        assertTrue(pauseAndSpeed.contains("观看暂停可从手势、快捷菜单或侧边栏打开"));
        assertFalse(pauseAndSpeed.contains("连播相关"));
        assertTrue(pauseAndSpeed.contains("在手势、快捷菜单或侧边栏通过“作者倍速”动作"));
        assertFalse(pauseAndSpeed.contains("设置作者倍速菜单"));
        assertTrue(analytics.contains("侧边栏"));
        assertTrue(analytics.contains("开启本地记录"));
        assertTrue(analytics.contains("更多 → 导出与分享 → 完整报告"));
        assertFalse(analytics.contains("设置的“扩展功能"));
        assertTrue(downloads.contains("侧边栏"));
        assertFalse(downloads.contains("下载相关 → 下载任务"));
        assertTrue(automation.contains("从首页右滑侧边栏的回复历史或评论历史入口"));
        assertFalse(automation.contains("从回复历史或评论历史查看"));
        assertTrue(autoReply.contains("从侧边栏的“回复历史”查看"));
        assertFalse(autoReply.contains("自动回复 → 发送与记录 → 回复历史记录"));
    }

    @Test public void sidebarAndGestureLabelsAreSearchableInOfflineHelp() {
        for (SidebarSettings.Entry entry : SidebarSettings.ENTRIES) {
            assertFalse("Sidebar help for " + entry.id + " · " + entry.title, HelpContent.search(entry.title).isEmpty());
        }
        for (String label : FeedGestureToolsHook.ACTION_LABELS) {
            if (!"无".equals(label)) assertFalse("Gesture help for " + label, HelpContent.search(label).isEmpty());
        }
    }

    @Test public void closingSettingsDismissesTheAboutAndHelpBranch() {
        AlertDialog help = openHelp();
        assertTrue(help.isShowing());
        screen.dismissChildPages();
        assertFalse(help.isShowing());
        assertTrue(ShadowDialog.getShownDialogs().stream().noneMatch(android.app.Dialog::isShowing));
    }

    private AlertDialog openHelp() {
        home.findViewWithTag("settings.category.ABOUT").performClick();
        AlertDialog about = latest();
        about.getWindow().getDecorView().findViewWithTag("about.help").performClick();
        assertTrue(about.isShowing());
        ShadowLooper.idleMainLooper();
        return latest();
    }

    private static String helpPart(String sectionId, String partTitle) {
        return HelpContent.sections().stream()
                .filter(section -> sectionId.equals(section.id))
                .flatMap(section -> section.parts.stream())
                .filter(part -> partTitle.equals(part.title))
                .map(part -> part.text)
                .findFirst()
                .orElseThrow();
    }

    private static AlertDialog latest() { return (AlertDialog) ShadowDialog.getLatestDialog(); }

    private static final class MemoryStore implements SettingsStore {
        FeatureSettings settings = FeatureSettings.defaults();
        final Map<String, Object> values = new HashMap<>();
        public FeatureSettings load() { return settings; }
        public void save(FeatureSettings value) { settings = value; }
        public boolean getBoolean(String key, boolean fallback) { return (Boolean) values.getOrDefault(key, fallback); }
        public String getString(String key, String fallback) { return (String) values.getOrDefault(key, fallback); }
        public void putBoolean(String key, boolean value) { values.put(key, value); }
        public void putString(String key, String value) { values.put(key, value); }
        public boolean isInHost() { return true; }
    }
}
