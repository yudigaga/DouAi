package com.douai.module.feature;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.Application;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.pm.PackageManager;
import android.graphics.Rect;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.PopupWindow;
import android.widget.Toast;

import com.douai.module.config.ComponentHideSettings;
import com.douai.module.config.CustomViewLocator;
import com.douai.module.config.HostSettingsStore;
import com.douai.module.config.LocalOptions;
import com.douai.module.diagnostics.DebugLog;
import com.douai.module.diagnostics.DouAiLog;
import com.douai.module.config.SettingsRepository;
import com.douai.module.scan.HostScanReport;
import com.douai.module.scan.HostAdaptation;
import com.douai.module.scan.HostResourceProfile;
import com.douai.module.ui.GestureQuickFeaturesDialog;
import com.douai.module.ui.GestureQuickModelDialog;
import com.douai.module.ui.GestureQuickVoiceDialog;
import com.douai.module.ui.HostDialogBounds;
import com.douai.module.ui.miuix.MiuixDialogBuilder;

import io.github.libxposed.api.XposedInterface;

import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.Consumer;
import java.util.function.Function;

/** Feed-only tools tied to the selected, scan-proven video holder and its native gestures. */
public final class FeedGestureToolsHook implements Application.ActivityLifecycleCallbacks, AutoCloseable {
    private static WeakReference<FeedGestureToolsHook> currentTools = new WeakReference<>(null);
    public static final String[] ACTION_IDS = { "none", "menu", "copy_text", "save_media",
            "open_comments", "toggle_components", "speed", "view_finder", "seek_back_10", "seek_forward_10",
            "bookmark_add", "reading_search", "comment_search", "bookmark_list", "like", "loop_a", "loop_b", "loop_cancel", "resume_settings", "stop_budget", "author_speed", "author_speed_rules",
            "comment_bookmarks", "subtitle_export", "subtitle_ask", "filter_author_temp", "filter_music_temp", "temporary_feed_rules",
            "previous_feed", "mix_list", "saved_places" };
    public static final String[] ACTION_LABELS = { "无", "快捷菜单", "复制文案", "保存媒体",
            "打开评论", "隐藏/显示组件", "倍速", "视图查找", "后退 10 秒", "快进 10 秒",
            "记下这一刻", "搜章节和字幕", "查找评论", "我的书签", "点赞", "设置循环 A", "设置循环 B", "取消 A-B", "断点续播", "观看暂停", "设置作者倍速", "作者倍速规则",
            "评论收藏", "导出字幕", "用字幕提问", "临时过滤作者", "临时过滤配乐", "临时过滤规则", "上一条", "在看的合集", "想去清单" };
    private static final String[] QUICK_MENU_ACTIONS = { "copy_text", "save_media", "open_comments",
            "toggle_components", "speed", "view_finder", "select_model", "module_settings", "quick_features",
            "bookmark_add", "bookmark_list", "reading_search", "comment_search", "loop_a", "loop_b", "loop_cancel",
            "resume_settings", "stop_budget", "comment_bookmarks", "subtitle_export", "subtitle_ask",
            "filter_author_temp", "filter_music_temp", "temporary_feed_rules", "author_speed", "author_speed_rules", "mix_list", "saved_places" };
    private static final String[] QUICK_MENU_LABELS = { "复制文案", "保存媒体", "打开评论",
            "隐藏/显示组件", "倍速", "视图查找", "切换模型", "模块设置", "功能快捷", "记下这一刻", "我的书签", "搜章节和字幕", "查找评论",
            "设置循环 A", "设置循环 B", "取消 A-B", "断点续播", "观看暂停", "评论收藏", "导出字幕", "用字幕提问",
            "临时过滤作者", "临时过滤配乐", "临时过滤规则", "设置作者倍速", "作者倍速规则", "在看的合集", "想去清单" };
    public static final String[] REGION_IDS = { "top_left", "top_center", "top_right",
            "middle_left", "middle_center", "middle_right", "bottom_left", "bottom_center", "bottom_right" };
    public static final String[] REGION_LABELS = { "左上", "上中", "右上", "左中", "中央", "右中",
            "左下", "下中", "右下" };
    private static final String[] LEGACY_COLUMNS = { "left", "center", "right" };
    private static final long FINDER_GESTURE_TIMEOUT_MILLIS = 3000L;
    private final Map<String, BehaviorHookGroup> groups = new LinkedHashMap<>();
    private final Map<Method, Boolean> pauseGuardMethods = new WeakHashMap<>();
    private final Map<View, Boolean> pendingReleaseDiscard = new WeakHashMap<>();
    private final Application application;
    private final Consumer<String> log;
    private final Handler main = new Handler(Looper.getMainLooper());
    private XposedInterface framework;
    private final java.util.concurrent.atomic.AtomicBoolean holderRecoveryQueued =
            new java.util.concurrent.atomic.AtomicBoolean();
    private final Method awemeAccessor;
    private final Field rootField;
    private final Field itemParams;
    private final Field feedContext;
    private final Class<?> touchType;
    private Method playerAccessor;
    private PlaybackPositionAccess positions;
    private volatile PlaybackExpansionRuntime expansion;
    private final java.util.Set<Method> explicitSeekMethods=new java.util.HashSet<>();
    private final ThreadLocal<Boolean> internalPositionSeek=ThreadLocal.withInitial(()->false);
    private volatile long expansionEpoch;
    private Runnable playbackStopListener=()->{};
    public void setPlaybackStopListener(Runnable listener){playbackStopListener=listener==null?()->{}:listener;}
    private final PlaybackBookmarks.Navigator bookmarkNavigation = this::openBookmark;
    private final BookmarkJump bookmarkJump = new BookmarkJump();
    private DetailJump detailJump;
    private long jumpToken, jumpAccountEpoch;
    private String jumpAccount, jumpAid;
    private WeakReference<Activity> jumpOrigin = new WeakReference<>(null), jumpDetail = new WeakReference<>(null);
    private boolean jumpLeftOrigin;
    private Runnable jumpPoll;
    private Method speedHolderAccessor;
    private Method speedMedia;
    private Method getSpeed;
    private HostPlaybackSpeedAccess speedReader;
    private SpeedGestureNativeGate nativeSpeedGate;
    private Method setSpeed;
    private Method isPlaying;
    private Method managerResume;
    private Method managerPlay;
    private Method managerPause;
    private Method showPlayControl;
    private Method finderTouchDispatch;
    private Field finderLongPressRunnable;
    private Field finderLongPressInterval;
    private Field finderRawX;
    private Field finderRawY;
    private Field finderDiscardCurrentEvent;
    private final ThreadLocal<Boolean> replayingFinderTouch = new ThreadLocal<>();
    private volatile LocalOptions options;
    private volatile RecentFeed recentFeed;
    private volatile Consumer<Activity> moduleSettingsLauncher;
    private volatile java.util.function.BiConsumer<Activity, String> manualLike;
    private final SidebarPausedPlayback sidebarPause = new SidebarPausedPlayback();
    private volatile java.util.function.Predicate<Activity> sidebarSettingsVisible = owner -> false;
    private volatile java.util.function.BiConsumer<Object,Boolean> bookmarkPlaybackSync;
    private final Runnable sidebarPauseReadback = this::checkSidebarPause;
    private volatile SettingsPause beforeSidebarSettings;
    private volatile SettingsPause settingsPause;
    private volatile SettingsPause settingsRestore;
    private SettingsPause windowPause;
    private Class<?> sidebarPauseObservedClass;
    private final Runnable settingsPauseReadback = this::checkSettingsPause;
    private final Runnable settingsRestoreReadback = this::checkSettingsRestore;
    private long settingsRestoreDeadline;
    private long bookmarkReadbackSequence;
    private volatile boolean closed;
    private WeakReference<Object> selectedHolder = new WeakReference<>(null);
    private long commentSelectionEpoch;
    private long commentSeekSequence;
    private String lastSelectedAid;
    private WeakReference<Activity> lastSelectedOwner = new WeakReference<>(null);
    private WeakReference<Object> pausedHolder = new WeakReference<>(null);
    private WeakReference<View> selectedRoot = new WeakReference<>(null);
    private WeakReference<Activity> resumed = new WeakReference<>(null);
    private WeakReference<Activity> pausedActivity = new WeakReference<>(null);
    private WeakReference<Object> ownedSpeedPlayer = new WeakReference<>(null);
    private float originalSpeed;
    private float appliedSpeed;
    private boolean manualSpeedEnabled;
    private boolean explicitManualSpeed;
    private boolean speedTargetInvalidated;
    private WeakReference<Object> retiredAutomaticPlayer=new WeakReference<>(null);
    private float retiredAutomaticBaseline;
    private float retiredAutomaticTarget;
    private String speedAccount="";
    private boolean authorSpeedWatchPosted;
    private boolean awaitingAuthorSpeedRoot;
    private int authorSpeedWatchRuns;
    private final Runnable authorSpeedWatch = () -> {
        authorSpeedWatchPosted = false;
        authorSpeedWatchRuns++;
        if (!closed && !explicitManualSpeed && authorSpeedEnabled()) applyPersistentSpeed();
    };
    private GestureSpeedOverride speedOverride;
    private boolean exclusiveSpeedSession;
    private WeakReference<Object> manualSpeedHolder = new WeakReference<>(null);
    private String manualSpeedAid;
    private boolean speedReadbackConfirmed;
    private boolean submittingSpeed;
    private long speedRevision;
    private Runnable speedReadback;
    private PopupWindow toolbar;
    private AlertDialog actionDialog;
    private OfficialDownloadDialog downloadDialog;
    private AutoCloseable thirdPartyDownloadDialog;
    private ViewFinderOverlay viewFinder;
    private boolean finderOpening;
    private long finderLaunchEpoch;
    private WeakReference<Object> pauseGuardPlayer = new WeakReference<>(null);
    private volatile String pauseGuardAid;
    /** Set before the overlay is attached so a focus-triggered resume cannot race its assignment. */
    private volatile boolean pauseGuardActive;
    private volatile FinderGesture pendingFinderGesture;
    private volatile Function<String, Boolean> pausedState = ignored -> null;
    private ViewTreeObserver rootObserver;
    private final ViewTreeObserver.OnPreDrawListener rootMonitor = () -> {
        if (activeRoot() == null) { dismissToolbar(); dismissDialog(); dismissViewFinder(); detachSpeedTarget(); }
        else {
            if (awaitingAuthorSpeedRoot) applyPersistentSpeed();
            if (toolbar == null && !finderOpening && (viewFinder == null || viewFinder.isClosed())
                    && options != null && options.enabled("toolbar_enabled")) refreshToolbar();
        }
        return true;
    };
    private Consumer<Boolean> componentVisibility = ignored -> { };
    private java.util.function.BooleanSupplier componentsShown = () -> false;
    private int longPressCallbacks;
    private int doubleTapCallbacks;
    private int gestureActions;

    private FeedGestureToolsHook(Application application, LocalOptions options, Consumer<String> log,
                                 Method awemeAccessor, Field rootField, Field itemParams,
                                 Field feedContext, Class<?> touchType) {
        this.application = application;
        this.options = options;
        this.log = log;
        this.awemeAccessor = awemeAccessor;
        this.rootField = rootField;
        this.itemParams = itemParams;
        this.feedContext = feedContext;
        this.touchType = touchType;
    }

    public static FeedGestureToolsHook install(XposedInterface framework, HostScanReport report,
                                                ClassLoader loader, Context context,
                                                LocalOptions options, Consumer<String> log) throws Exception {
        Consumer<String> sink = log == null ? ignored -> { } : log;
        FeedGestureToolsHook hook = null;
        try {
            Context app = context.getApplicationContext();
            if (!(app instanceof Application)) throw new IllegalStateException("Host Application unavailable");
            Method selected = HostTargets.method(report, "feed_holder_page_selected", loader);
            Method paused = HostTargets.method(report, "feed_holder_pause", loader);
            Method resume = HostTargets.method(report, "feed_holder_resume", loader);
            Method aweme = HostTargets.method(report, "feed_aweme_accessor", loader);
            if (!selected.getDeclaringClass().equals(paused.getDeclaringClass())
                    || !selected.getDeclaringClass().equals(resume.getDeclaringClass())
                    || !selected.getDeclaringClass().equals(aweme.getDeclaringClass())) {
                throw new IllegalStateException("Selected feed holder relationship changed");
            }
            HostTargets.candidate(report, "feed_holder_main_root");
            Field root = HostTargets.field(selected.getDeclaringClass(), "w");
            Field params = HostTargets.field(selected.getDeclaringClass(),
                    HostResourceProfile.feedItemParamsField(HostAdaptation.currentProfile()));
            Class<?> paramsType = HostTargets.type(report, "adv_gesture_item_params", loader);
            if (params.getType() != paramsType || !View.class.isAssignableFrom(root.getType())) {
                throw new IllegalStateException("Selected feed holder fields changed");
            }
            Field panel = HostTargets.field(paramsType, "mFeedContext");
            Class<?> touch = HostTargets.type(report, "adv_gesture_touch_layout", loader);
            hook = new FeedGestureToolsHook((Application) app, options, sink, aweme, root, params, panel, touch);
            hook.framework = framework;
            AuthorSpeedRules.initialize(app);
            AuthorSpeedRules.listen(hook::authorRulesChanged);
            FeedGestureToolsHook installed = hook;
            BehaviorHookGroup lifecycle = hook.newGroup("toolbar_enabled");
            for (Method target : new Method[] { selected, resume }) {
                lifecycle.add(framework, target, chain -> {
                    Object result = chain.proceed();
                    if (!installed.closed) installed.onSelected(chain.getThisObject());
                    return result;
                });
            }
            lifecycle.add(framework, paused, chain -> {
                Object holder = chain.getThisObject();
                SettingsPause previous = installed.windowPause;
                SettingsPause drawer = installed.beforeSidebarSettings;
                boolean drawerPause = Looper.myLooper() == installed.main.getLooper()
                        && drawer != null && drawer.holder == holder;
                if (drawerPause) installed.windowPause = drawer;
                Object result;
                try { result = chain.proceed(); }
                finally { if (drawerPause) installed.windowPause = previous; }
                installed.onMain(() -> {
                    if (installed.selectedHolder.get() == holder) {
                        installed.pausedHolder = new WeakReference<>(holder);
                        installed.clearSelected();
                    }
                });
                return result;
            });
            hook.installCurrentHolderRecovery(framework, report, loader);
            hook.installLongPress(framework, report, loader);
            try {
                hook.nativeSpeedGate = SpeedGestureNativeGate.install(framework, report, loader, sink);
            } catch (Exception | LinkageError failure) {
                hook.safeLog("Native speed touch gate unavailable: " + failure.getClass().getSimpleName());
            }
            hook.installDoubleTap(framework, report, loader);
            hook.installSpeed(framework, report, loader);
            if (supportsGestureSeek(HostAdaptation.currentProfile(), "double_tap")) {
                try { hook.positions = new PlaybackPositionAccess(report, loader); }
                catch (Exception | LinkageError failure) { hook.safeLog("Playback position unavailable: " + failure.getClass().getSimpleName()); }
            }
            if (supportsResumePlayback(HostAdaptation.currentProfile())) {
                hook.installPlaybackExpansion(framework, report, loader);
            }
            if (PlaybackBookmarks.enabled() && hook.positions != null) {
                PlaybackBookmarks.attach(hook.bookmarkNavigation);
            }
            if (supportsResumePlayback(HostAdaptation.currentProfile()))
                currentTools = new WeakReference<>(hook);
            hook.application.registerActivityLifecycleCallbacks(hook);
            hook.safeLog("Feed gesture tools registered; longPress=" + hook.supports("long_press_action")
                    + ", doubleTap=" + hook.supports("double_tap_action")
                    + ", currentHolderRecovery=" + hook.supports("gesture_current_holder")
                    + ", configured=" + hook.configuredRegions());
            return hook;
        } catch (Throwable failure) {
            if (hook != null) hook.close();
            if (failure instanceof Exception) throw (Exception) failure;
            throw failure;
        }
    }

    public boolean onVerifiedCompletion(String aid,long epoch) {
        return settingsBlocks(aid) || needsPlaybackGuard() && expansion.completion(aid,epoch);
    }
    public boolean blocksAutomaticPlayback(String aid) {
        return settingsBlocks(aid) || needsPlaybackGuard() && expansion.blocks(aid);
    }
    private boolean needsPlaybackGuard() {
        return expansion != null && (!HostAdaptation.is413Or417()
                || expansion.loop.configured() || expansion.mixes.tracking());
    }
    private void installPlaybackExpansion(XposedInterface framework,HostScanReport report,ClassLoader loader) {
        if(positions==null)return;
        boolean needsExplicitSeek=HostAdaptation.is413Or417();
        BehaviorHookGroup group=newGroup("playback_expansion");
        try {
            if(needsExplicitSeek&&isPlaying==null)throw new IllegalStateException("Current video playing state unavailable");
            Method completed=HostTargets.method(report,"auto_slide_completed",loader);
            Method progress=completed.getDeclaringClass().getDeclaredMethod("onPlayProgressChange",String.class,long.class,long.class);
            expansion=new PlaybackExpansionRuntime(new PlaybackExpansionRuntime.Host(){
                public PlaybackPositionAccess.Snapshot snapshot(){
                    return playbackSnapshot(selectedHolder.get(),activeRoot(),needsExplicitSeek);
                }
                public Activity owner(){return activeOwner(activeRoot());}
                public void stopped(){playbackStopListener.run();}
                public String mode(){return resumeMode();}
                public MixEpisode mixEpisode(String aid) {
                    if (!HostAdaptation.is413Or417()) return null;
                    return MixEpisode.from(HostTargets.invoke(selectedHolder.get(), "getAweme"), aid);
                }
                public boolean pendingBookmark(Activity owner,String account,String aid){
                    if (detailJump != null && detailJump.photo == null && isDetail(owner)
                            && aid.equals(detailJump.aid) && detailJump.current(account, FollowListSnapshot.current().accountEpoch))
                        return true;
                    return jumpToken!=0 && (isDetail(owner)||owner==jumpDetail.get())
                            && aid.equals(jumpAid) && jumpAccountEpoch==FollowListSnapshot.current().accountEpoch
                            && bookmarkJump.pending(jumpToken,account,android.os.SystemClock.elapsedRealtime());
                }
                public boolean explicitlyPaused(PlaybackPositionAccess.Snapshot s){return !Boolean.FALSE.equals(pausedState.apply(s.aid));}
                public boolean paused(PlaybackPositionAccess.Snapshot s){
                    try{return isPlaying==null||!Boolean.TRUE.equals(isPlaying.invoke(s.player))||Boolean.TRUE.equals(pausedState.apply(s.aid));}
                    catch(Exception failure){return true;}
                }
                public boolean seek(PlaybackPositionAccess.Snapshot s,long ms){return seekAutomatic(selectedHolder.get(),activeRoot(),s,ms);}
                public void pause(PlaybackPositionAccess.Snapshot s){
                    PlaybackPositionAccess.Snapshot current=snapshot();
                    if(current!=null&&current.player==s.player&&current.aid.equals(s.aid)&&managerPause!=null)
                        try{managerPause.invoke(current.player);}catch(Exception failure){notice("暂停命令未成功");}
                }
                public void notice(String text){Activity owner=owner();if(owner!=null)toast(owner,text);}
                public void mode(String mode){HostSettingsStore store=new HostSettingsStore(application);store.putString("resume_playback_mode",mode);
                    options=new LocalOptions(store.snapshot());
                }
            },new java.io.File(application.getNoBackupFilesDir(),"douai-resume-progress"));
            group.add(framework,progress,chain->{
                long token=expansionEpoch;String id=(String)chain.getArg(0);Object dispatcher=chain.getThisObject();Object result=chain.proceed();
                PlaybackExpansionRuntime installed = expansion;
                if (needsExplicitSeek && "off".equals(resumeMode())
                        && (installed == null || !installed.loop.configured() && !installed.mixes.tracking())) return result;
                onMain(()->{if(expansion==null||closed||token!=expansionEpoch)return;
                    if(needsExplicitSeek&&"off".equals(resumeMode())&&!expansion.loop.configured()&&!expansion.mixes.tracking())return;
                    try{Object panel=panel(selectedHolder.get());
                        if(id!=null&&id.equals(lastSelectedAid)&&HostTargets.read(HostTargets.read(panel,"V"),"m")==dispatcher)expansion.progress();
                    }catch(Exception ignored){}
                });return result;
            });
            if(needsExplicitSeek)return;
            Method playing=HostTargets.method(report,"component_player_playing",loader);
            Method pause=HostTargets.method(report,"component_player_pause",loader);
            for(Method event:new Method[]{playing,pause}) {
                boolean isPause=event==pause;
                group.add(framework,event,chain->{
                    long token=expansionEpoch,stopToken=expansion==null?-1:expansion.stopGeneration();
                    String id=(String)chain.getArg(0);Object dispatcher=chain.getThisObject();Object result=chain.proceed();
                    onMain(()->{try{if(expansion!=null&&token==expansionEpoch&&id!=null&&id.equals(lastSelectedAid)
                        &&HostTargets.read(HostTargets.read(panel(selectedHolder.get()),"V"),"m")==dispatcher){
                        if(isPause)expansion.paused(stopToken);else expansion.playing(stopToken);
                    }}catch(Exception ignored){}});return result;
                });
            }
        }catch(Exception|LinkageError failure){group.fail(failure);if(expansion!=null){expansion.close();expansion=null;}}
    }

    public static boolean supportsResumePlayback(HostAdaptation.Profile profile) {
        return profile==HostAdaptation.PROFILE_410||HostAdaptation.is413Or417(profile);
    }

    public static boolean supportsFeedAction(HostAdaptation.Profile profile, String action) {
        switch (action) {
            case "mix_list": case "saved_places": return HostAdaptation.is413Or417(profile);
            case "recent_feed": case "previous_feed":
            case "bookmark_add": case "bookmark_list":
                return PlaybackBookmarks.supports(profile);
            case "reading_search": case "subtitle_export": case "subtitle_ask":
                return PlaybackReadingDialog.supports(profile);
            case "resume_settings": case "loop_a": case "loop_b": case "loop_cancel":
                return supportsResumePlayback(profile);
            case "author_speed": case "author_speed_rules":
                return AuthorSpeedRules.supports(profile);
            case "comment_search":
                return LoadedCommentSearchHook.supportsLoadedSearch(profile);
            case "comment_bookmarks":
                return profile == HostAdaptation.PROFILE_410 || profile == HostAdaptation.PROFILE_417;
            case "stop_budget":
            case "filter_author_temp": case "filter_music_temp": case "temporary_feed_rules":
                return profile == HostAdaptation.PROFILE_410;
            default:
                return true;
        }
    }

    private String resumeMode() {
        String mode=options==null?"off":options.text("resume_playback_mode","off");
        return "auto".equals(mode)||"prompt".equals(mode)?mode:"off";
    }

    private boolean ensureExplicitSeekObserver(Object observedPlayer,Method contract) {
        if(observedPlayer==null||contract==null)return false;
        Method target=concreteImplementation(observedPlayer.getClass(),contract);
        if(target==null)return false;
        if(!explicitSeekMethods.add(target))return supports("playback_explicit_seek");
        BehaviorHookGroup group=groups.get("playback_explicit_seek");
        if(group==null)group=newGroup("playback_explicit_seek");
        try {
            group.add(framework,target,chain->{
                if(!internalPositionSeek.get()){Object player=chain.getThisObject();Object value=chain.getArg(0);long token=expansionEpoch;String uid=PlaybackBookmarks.account();
                    onMain(()->{commentSeekSequence++;
                        PlaybackPositionAccess.Snapshot s=playbackSnapshot(selectedHolder.get(),activeRoot());
                        if (detailJump != null && detailJump.photo == null && s != null && s.player == player
                                && detailJump.aid.equals(s.aid)) cancelJump();
                        if(expansion!=null&&token==expansionEpoch&&java.util.Objects.equals(uid,PlaybackBookmarks.account())&&s!=null&&s.player==player&&value instanceof Number)
                            expansion.explicit(s.aid,PlaybackPositionAccess.fromPercent(((Number)value).floatValue(),s.duration));
                    });}
                return chain.proceed();
            });
            return true;
        }catch(Exception failure){group.fail(failure);return false;}
    }

    public void setComponentVisibility(Consumer<Boolean> setter,
                                        java.util.function.BooleanSupplier getter) {
        componentVisibility = setter == null ? ignored -> { } : setter;
        componentsShown = getter == null ? () -> false : getter;
    }

    public void setPausedStateProvider(Function<String, Boolean> provider) {
        pausedState = provider == null ? ignored -> null : provider;
    }

    public void setModuleSettingsLauncher(Consumer<Activity> launcher) {
        moduleSettingsLauncher = launcher;
    }

    public void setManualLike(java.util.function.BiConsumer<Activity, String> action) { manualLike = action; }
    public void setSidebarSettingsVisible(java.util.function.Predicate<Activity> visible) {
        sidebarSettingsVisible=visible==null?owner->false:visible;
    }
    public void setBookmarkPlaybackSync(java.util.function.BiConsumer<Object,Boolean> sync) {bookmarkPlaybackSync=sync;}
    static void captureSidebarPlayback(Activity owner) {
        FeedGestureToolsHook tools=currentTools.get();
        if(tools!=null)tools.captureBeforeSidebar(owner);
    }
    static void keepPauseForSidebarSettings(Activity owner) {
        FeedGestureToolsHook tools=currentTools.get();
        if(tools!=null)tools.beginSidebarPause(owner);
    }
    private void clearSidebarPause(){sidebarPause.clear();main.removeCallbacks(sidebarPauseReadback);}
    private void captureBeforeSidebar(Activity owner) {
        // An actual touch back on the feed also releases the guard before the host handles user play.
        clearSidebarPause();
        beforeSidebarSettings = captureSettingsTarget(owner);
        if (beforeSidebarSettings != null && beforeSidebarSettings.resumeAllowed
                && sidebarPauseObservedClass != beforeSidebarSettings.player.getClass()) {
            sidebarPauseObservedClass = beforeSidebarSettings.player.getClass();
            ensureSettingsPauseObserver(beforeSidebarSettings.player, groups.get("finder_pause_guard"));
        }
        Object holder=selectedHolder.get();View root=activeRoot();
        if(closed||owner==null||resumed.get()!=owner||root==null||activity(root.getContext())!=owner
                ||holder==null||isPlaying==null||playerAccessor==null||speedHolderAccessor==null)return;
        try {
            Object panel=panel(holder);
            if(panel==null||speedHolderAccessor.invoke(panel)!=holder)return;
            String id=readAid(awemeAccessor.invoke(holder));
            Object player=playerAccessor.invoke(panel);
            if(id==null||player==null||!Boolean.FALSE.equals(isPlaying.invoke(player)))return;
            // False may also mean loading or buffering. Require the host's pause signal as well.
            sidebarPause.capture(owner,holder,player,id,Boolean.TRUE.equals(pausedState.apply(id)));
        }catch(ReflectiveOperationException|RuntimeException ignored){}
    }
    private boolean sameSidebarTarget(Object player) {
        if(closed||Looper.myLooper()!=Looper.getMainLooper()||player==null||playerAccessor==null||speedHolderAccessor==null)return false;
        Object h=sidebarPause.holder(),current=selectedHolder.get();
        Activity owner=resumed.get();
        if(h==null||owner==null||owner.isFinishing()||owner.isDestroyed()||(current!=null&&current!=h))return false;
        try {
            Object p=panel(h);
            return p!=null&&speedHolderAccessor.invoke(p)==h&&playerAccessor.invoke(p)==player
                    &&sidebarPause.matches(owner,h,player,readAid(awemeAccessor.invoke(h)));
        }catch(ReflectiveOperationException|RuntimeException ignored){return false;}
    }
    private void beginSidebarPause(Activity owner) {
        Object player=sidebarPause.player(),holder=sidebarPause.holder();
        if(owner!=resumed.get()||!sameSidebarTarget(player)){clearSidebarPause();return;}
        try{
            if(!sidebarPause.enter(owner,holder,player,readAid(awemeAccessor.invoke(holder)),android.os.SystemClock.elapsedRealtime()))return;
            ensureFinderPauseGuard(player); // same concrete player methods, independent ownership/state
            checkSidebarPause();
        }catch(ReflectiveOperationException|RuntimeException ignored){clearSidebarPause();}
    }
    private boolean sidebarBlocks(Object player) {
        return sidebarPause.active()&&sameSidebarTarget(player);
    }
    private void checkSidebarPause() {
        main.removeCallbacks(sidebarPauseReadback);
        Object player=sidebarPause.player();Activity owner=resumed.get();
        if(!sidebarBlocks(player)){clearSidebarPause();return;}
        try {
            // Correct a resume already in flight when the module row was clicked, including dismissal.
            if(Boolean.TRUE.equals(isPlaying.invoke(player)))managerPause.invoke(player);
            if(sidebarPause.keep(sidebarSettingsVisible.test(owner),android.os.SystemClock.elapsedRealtime()))
                main.postDelayed(sidebarPauseReadback,200);
        }catch(ReflectiveOperationException|RuntimeException ignored){clearSidebarPause();}
    }

    /** Holds one root settings dialog, including any child dialogs it owns. */
    public Consumer<Boolean> pauseForSettings(Activity owner, boolean fromSidebar) {
        SettingsPause hold = fromSidebar ? beforeSidebarSettings : null;
        beforeSidebarSettings = null;
        SettingsPause previous = settingsPause == null ? settingsRestore : settingsPause;
        clearSettingsRestore();
        if (hold == null || hold.owner != owner || !sameSettingsTarget(hold)) hold = captureSettingsTarget(owner);
        if (hold == null) return ignored -> { };
        if (previous != null && previous.player == hold.player && previous.holder == hold.holder
                && previous.video == hold.video && previous.owner == owner && sameSettingsTarget(previous)) {
            hold.resumeAllowed = previous.resumeAllowed;
        }
        settingsPause = hold;
        ensureFinderPauseGuard(hold.player);
        playbackStopListener.run();
        checkSettingsPause();
        SettingsPause owned = hold;
        return restore -> onMain(() -> finishSettingsPause(owned, Boolean.TRUE.equals(restore)));
    }

    private SettingsPause captureSettingsTarget(Activity owner) {
        if (closed || owner == null || resumed.get() != owner || isPlaying == null
                || managerPause == null || speedHolderAccessor == null || playerAccessor == null) return null;
        Object holder = selectedHolder.get();
        View root = activeRoot();
        if (holder == null || root == null) return null;
        try {
            Object panel = panel(holder);
            if (panel == null || speedHolderAccessor.invoke(panel) != holder) return null;
            Object work = awemeAccessor.invoke(holder);
            String aid = readAid(work);
            Object player = playerAccessor.invoke(panel);
            if (aid == null || player == null) return null;
            return new SettingsPause(owner, holder, root, player, HostTargets.invoke(work, "getVideo"),
                    aid, Boolean.TRUE.equals(isPlaying.invoke(player)));
        } catch (ReflectiveOperationException | RuntimeException failure) { return null; }
    }

    private boolean sameSettingsTarget(SettingsPause hold) {
        if (closed || Looper.myLooper() != main.getLooper() || resumed.get() != hold.owner
                || hold.owner.isFinishing() || hold.owner.isDestroyed() || !hold.root.isAttachedToWindow()
                || activity(hold.root.getContext()) != hold.owner) return false;
        Object selected = selectedHolder.get();
        if (selected != hold.holder && (selected != null || pausedHolder.get() != hold.holder)) return false;
        try {
            Object panel = panel(hold.holder);
            Object work = awemeAccessor.invoke(hold.holder);
            return rootField.get(hold.holder) == hold.root && panel != null
                    && speedHolderAccessor.invoke(panel) == hold.holder && playerAccessor.invoke(panel) == hold.player
                    && hold.aid.equals(readAid(work)) && HostTargets.invoke(work, "getVideo") == hold.video;
        } catch (ReflectiveOperationException | RuntimeException failure) { return false; }
    }

    private boolean settingsBlocks(String aid) {
        SettingsPause hold = settingsPause;
        return hold != null && hold.aid.equals(aid) && sameSettingsTarget(hold);
    }

    private void checkSettingsPause() {
        main.removeCallbacks(settingsPauseReadback);
        SettingsPause hold = settingsPause;
        if (hold == null || resumed.get() != hold.owner) return;
        if (!sameSettingsTarget(hold)) { finishSettingsPause(hold, false); return; }
        try {
            if (Boolean.TRUE.equals(isPlaying.invoke(hold.player))) {
                SettingsPause previous = windowPause;
                windowPause = hold;
                try { managerPause.invoke(hold.player); }
                finally { windowPause = previous; }
            }
            if (settingsPause == hold) main.postDelayed(settingsPauseReadback, 200);
        } catch (ReflectiveOperationException | RuntimeException failure) {
            finishSettingsPause(hold, false);
        }
    }

    private void finishSettingsPause(SettingsPause hold, boolean restore) {
        if (settingsPause != hold) return;
        settingsPause = null;
        main.removeCallbacks(settingsPauseReadback);
        if (!restore || !hold.resumeAllowed || !sameSettingsTarget(hold)) return;
        settingsRestore = hold;
        settingsRestoreDeadline = android.os.SystemClock.elapsedRealtime() + 800;
        main.post(settingsRestoreReadback);
    }

    private void clearSettingsRestore() {
        settingsRestore = null;
        main.removeCallbacks(settingsRestoreReadback);
    }

    private void checkSettingsRestore() {
        SettingsPause hold = settingsRestore;
        if (hold == null) return;
        if (!hold.resumeAllowed || !sameSettingsTarget(hold)
                || android.os.SystemClock.elapsedRealtime() >= settingsRestoreDeadline) {
            clearSettingsRestore();
            return;
        }
        if (!hold.root.isShown() || !hold.root.hasWindowFocus()) {
            main.postDelayed(settingsRestoreReadback, 32);
            return;
        }
        clearSettingsRestore();
        try {
            if (Boolean.FALSE.equals(isPlaying.invoke(hold.player))) managerResume.invoke(hold.player);
        } catch (ReflectiveOperationException | RuntimeException failure) {
            safeLog("Could not resume playback after closing settings: " + failure.getClass().getSimpleName());
        }
    }

    private static final class SettingsPause {
        final Activity owner;
        final View root;
        final Object holder, player, video;
        final String aid;
        volatile boolean resumeAllowed;

        SettingsPause(Activity owner, Object holder, View root, Object player, Object video, String aid, boolean playing) {
            this.owner = owner; this.holder = holder; this.root = root; this.player = player;
            this.video = video; this.aid = aid; this.resumeAllowed = playing;
        }
    }

    public static void launchCurrentAction(Context context, String action) {
        FeedGestureToolsHook tools = currentTools.get();
        Activity owner = activity(context);
        if (tools == null || owner == null) {
            if (context != null) toast(context, "当前作品工具尚未就绪");
            return;
        }
        tools.launchAction(owner, action);
    }

    /** Shared by sidebar rows and gesture dispatch; reading actions require the current feed. */
    public void launchAction(Activity owner, String action) {
        onMain(() -> {
            if (closed || owner == null || owner != resumed.get() || owner.isFinishing() || owner.isDestroyed()) return;
            if (!supportsFeedAction(HostAdaptation.currentProfile(), action)) {
                toast(owner, "当前抖音版本暂不支持此动作");
                return;
            }
            if ("mix_list".equals(action)) {
                showMixList(owner);
                return;
            }
            if ("saved_places".equals(action)) { SavedPlaces.show(owner); return; }
            if ("recent_feed".equals(action)) {
                if (recentFeed != null) recentFeed.show(owner);
                else toast(owner, "当前推荐列表尚未就绪");
                return;
            }
            if ("bookmark_list".equals(action)) { PlaybackBookmarks.show(owner); return; }
            if ("comment_bookmarks".equals(action)) { CommentBookmarks.show(owner); return; }
            if ("temporary_feed_rules".equals(action)) { TemporaryFeedRules.show(owner); return; }
            if ("author_speed_rules".equals(action)) { AuthorSpeedRules.show(owner); return; }
            View root = activeRoot(); Object holder = selectedHolder.get();
            if (root == null || holder == null || activity(root.getContext()) != owner) {
                toast(owner, "请先打开要操作的作品"); return;
            }
            dispatch(action, holder, root);
        });
    }

    public boolean supports(String key) {
        BehaviorHookGroup group = groups.get(key);
        return group != null && group.isActive();
    }

    public void configurationReplaced(){onMain(()->{cancelJump();if(expansion!=null)expansion.configurationReplaced();PlaybackReadingDialog.dismiss();playbackStopListener.run();});}

    public void setRecentFeedSource(LocalAnalyticsHook source) {
        if (closed || !supportsFeedAction(HostAdaptation.currentProfile(), "recent_feed")) return;
        recentFeed = source.recentFeed;
        if (recentFeed != null) recentFeed.setEnabled(options != null && options.enabled(LocalOptions.RECENT_FEED));
    }

    public void setOptions(LocalOptions options) {
        if (closed) return;
        boolean reconcileAuthorSpeed=authorSpeedEnabled() || (options!=null && options.enabled("author_speed_enabled"));
        this.options = options;
        if (recentFeed != null) recentFeed.setEnabled(options != null && options.enabled(LocalOptions.RECENT_FEED));
        if(expansion!=null)onMain(expansion::optionsChanged);
        safeLog("Feed gesture configuration changed: " + configuredRegions());
        onMain(() -> {
            dismissDialog(); refreshToolbar();
            if(reconcileAuthorSpeed && !explicitManualSpeed) speedTargetInvalidated=true;
            applyPersistentSpeed();
        });
    }

    private void installCurrentHolderRecovery(XposedInterface framework, HostScanReport report, ClassLoader loader) {
        BehaviorHookGroup group = newGroup("gesture_current_holder");
        try {
            Method current = HostTargets.method(report, "auto_slide_current_holder", loader);
            if (!feedContext.getType().isAssignableFrom(current.getDeclaringClass())) {
                throw new IllegalStateException("Current feed holder panel relationship changed");
            }
            group.add(framework, current, chain -> {
                Object holder = chain.proceed();
                recoverHolder(holder, chain.getThisObject(), current, group);
                return holder;
            });
            group.add(framework, awemeAccessor, chain -> {
                Object result = chain.proceed();
                recoverHolder(chain.getThisObject(), null, current, group);
                return result;
            });
        } catch (Throwable failure) { group.fail(failure); }
    }

    private void recoverHolder(Object holder, Object expectedPanel, Method current, BehaviorHookGroup group) {
        if (closed || !group.isActive() || !awemeAccessor.getDeclaringClass().isInstance(holder)
                || !holderRecoveryQueued.compareAndSet(false, true)) return;
        onMain(() -> {
            try {
                if (closed || !group.isActive() || selectedHolder.get() != null || pausedHolder.get() == holder
                        || !recoverableRoot(holder)) return;
                Object panel = panel(holder);
                if (panel != null && (expectedPanel == null || panel == expectedPanel)
                        && current.getDeclaringClass().isInstance(panel) && current.invoke(panel) == holder) {
                    onSelected(holder);
                }
            } catch (ReflectiveOperationException | RuntimeException failure) { group.fail(failure); }
            finally { holderRecoveryQueued.set(false); }
        });
    }

    private boolean recoverableRoot(Object holder) throws ReflectiveOperationException {
        Object value = rootField.get(holder);
        if (!(value instanceof View)) return false;
        View root = (View) value;
        Activity owner = activity(root.getContext());
        return root.isAttachedToWindow() && root.isShown() && root.hasWindowFocus()
                && root.getGlobalVisibleRect(new Rect()) && owner != null && pausedActivity.get() != owner
                && !owner.isFinishing() && !owner.isDestroyed();
    }

    static String selectedAction(LocalOptions options, String prefix, float rawX, float rawY,
                                 int left, int top, int width, int height) {
        int region = selectedRegion(rawX, rawY, left, top, width, height);
        return region < 0 ? "none" : regionAction(options, prefix, region);
    }

    static int selectedRegion(float rawX, float rawY, int left, int top, int width, int height) {
        if (width <= 0 || height <= 0 || !Float.isFinite(rawX) || !Float.isFinite(rawY)) return -1;
        float x = rawX - left;
        float y = rawY - top;
        if (x < 0 || x >= width || y < 0 || y >= height) return -1;
        int column = Math.min(2, (int) (x * 3f / width));
        int row = Math.min(2, (int) (y * 3f / height));
        return row * 3 + column;
    }

    public static String regionAction(LocalOptions options, String prefix, int region) {
        if (options == null || region < 0 || region >= REGION_IDS.length) return "none";
        String legacy = options.text(prefix + "_" + LEGACY_COLUMNS[region % 3],
                options.text(prefix + "_action", "none"));
        String action = options.text(prefix + "_" + REGION_IDS[region], legacy);
        for (String id : ACTION_IDS) if (id.equals(action)) return action;
        return "none";
    }

    public static boolean supportsGestureSeek(HostAdaptation.Profile profile, String prefix) {
        return profile == HostAdaptation.PROFILE_410
                || (HostAdaptation.is413Or417(profile) && "double_tap".equals(prefix));
    }

    public static boolean supportsGestureAction(HostAdaptation.Profile profile, String prefix, String action) {
        if ("seek_back_10".equals(action) || "seek_forward_10".equals(action)) return supportsGestureSeek(profile, prefix);
        if ("like".equals(action)) return profile == HostAdaptation.PROFILE_410
                || HostAdaptation.is413Or417(profile) && "double_tap".equals(prefix);
        return supportsFeedAction(profile, action);
    }

    private String assignedAction(String prefix,int region) {
        return assignedAction(options,prefix,region);
    }
    private String assignedAction(LocalOptions current,String prefix,int region) {
        String action=regionAction(current,prefix,region);
        if (!supportsGestureAction(HostAdaptation.currentProfile(), prefix, action)) return "none";
        if ("previous_feed".equals(action) && !current.enabled(LocalOptions.RECENT_FEED)) return "none";
        if (positions == null && ("seek_back_10".equals(action) || "seek_forward_10".equals(action))) return "none";
        return action;
    }

    private void installLongPress(XposedInterface framework, HostScanReport report, ClassLoader loader) {
        BehaviorHookGroup group = newGroup("long_press_action");
        try {
            Method run = HostTargets.method(report, "adv_gesture_long_press", loader);
            Field layout = HostTargets.field(run.getDeclaringClass(), "a");
            if (layout.getType() != touchType || !Runnable.class.isAssignableFrom(run.getDeclaringClass())) {
                throw new IllegalStateException("Feed long-press runnable relationship changed");
            }
            Field discardCurrentEvent = HostTargets.field(touchType, "discardCurrentEvent");
            finderDiscardCurrentEvent = discardCurrentEvent;
            if (discardCurrentEvent.getType() != boolean.class) {
                throw new IllegalStateException("Long-press release-consumption field changed");
            }
            Method touchEvent = touchType.getDeclaredMethod("onTouchEvent", MotionEvent.class);
            Method dispatchEvent = touchType.getDeclaredMethod("dispatchTouchEvent", MotionEvent.class);
            finderTouchDispatch = dispatchEvent;
            finderLongPressRunnable = HostTargets.field(touchType, "longPressRunnable");
            finderLongPressInterval = HostTargets.field(touchType, "mTimeInterval");
            finderRawX = HostTargets.field(touchType, "lastRawX");
            finderRawY = HostTargets.field(touchType, "lastRawY");
            if (!Runnable.class.isAssignableFrom(finderLongPressRunnable.getType())
                    || finderLongPressInterval.getType() != int.class) {
                throw new IllegalStateException("Finder gesture timer contract changed");
            }
            if (touchEvent.getReturnType() != boolean.class) {
                throw new IllegalStateException("Long-press touch callback contract changed");
            }
            group.add(framework, dispatchEvent, XposedInterface.PRIORITY_HIGHEST, this::dispatchFinderTouch);
            group.add(framework, touchEvent, XposedInterface.PRIORITY_HIGHEST, chain -> {
                Object event = chain.getArg(0);
                Object target = chain.getThisObject();
                if (event instanceof MotionEvent && touchType.isInstance(target)) {
                    recordFinderGesture((View) target, (MotionEvent) event);
                    int action = ((MotionEvent) event).getActionMasked();
                    if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                        synchronized (pendingReleaseDiscard) {
                            if (pendingReleaseDiscard.remove((View) target) != null) {
                                discardCurrentEvent.setBoolean(target, false);
                                // Do this before the host receives ACTION_UP. Some feed touch
                                // layers start playback from their own UP handler even when the
                                // release-consumption flag is set.
                                finishFinderGesture((View) target, (MotionEvent) event);
                                return false;
                            }
                        }
                    } else if (action == MotionEvent.ACTION_DOWN) {
                        synchronized (pendingReleaseDiscard) {
                            if (pendingReleaseDiscard.remove((View) target) != null) {
                                discardCurrentEvent.setBoolean(target, false);
                            }
                        }
                    }
                }
                try { return chain.proceed(); }
                finally {
                    if (event instanceof MotionEvent && target instanceof View) {
                        finishFinderGesture((View) target, (MotionEvent) event);
                    }
                }
            });
            Field lastRawX = HostTargets.field(touchType, "lastRawX");
            Field lastRawY = HostTargets.field(touchType, "lastRawY");
            if (lastRawX.getType() != float.class || lastRawY.getType() != float.class) {
                throw new IllegalStateException("Feed long-press coordinate fields changed");
            }
            group.add(framework, run, chain -> {
                if (closed || !group.isActive()) return chain.proceed();
                try {
                    longPressCallbacks++;
                    View touch = (View) layout.get(chain.getThisObject());
                    View root = activeRoot();
                    if (root == null || !touchType.isInstance(touch) || !belongsToRoot(touch, root)
                            || !touch.isShown()) {
                        logGestureGate("long_press", longPressCallbacks, root,
                                "callback_layout_inactive_or_foreign");
                        return chain.proceed();
                    }
                    float rawX = lastRawX.getFloat(touch);
                    float rawY = lastRawY.getFloat(touch);
                    int region = region(touch, rawX, rawY);
                    String action = region < 0 ? "none" : assignedAction("long_press",region);
                    if ("none".equals(action)) {
                        if (options != null && options.interceptNativeLongPress()) {
                            // Consume the host runnable and its pending UP so the native gesture
                            // cannot turn into a playback tap after the long press is intercepted.
                            discardCurrentEvent.setBoolean(touch, true);
                            synchronized (pendingReleaseDiscard) {
                                pendingReleaseDiscard.put(touch, Boolean.TRUE);
                            }
                            gestureActions++;
                            logGestureAction("long_press", "intercept_native", region);
                            FinderGesture pending = pendingFinderGesture;
                            if (pending != null && "none".equals(pending.action)
                                    && pending.matches(touch, selectedHolder.get())) pending.confirmed = true;
                            safeLog("Feed native long-press intercepted: region=" + regionLabel(region));
                            return null;
                        }
                        if (longPressCallbacks <= 12) safeLog("Feed gesture long_press delegated: region="
                                + regionLabel(region) + ", reason=unconfigured");
                        return chain.proceed();
                    }
                    // Replace the native runnable before its speed/menu interceptors execute.
                    gestureActions++;
                    logGestureAction("long_press", action, region);
                    discardCurrentEvent.setBoolean(touch, true);
                    synchronized (pendingReleaseDiscard) {
                        pendingReleaseDiscard.put(touch, Boolean.TRUE);
                    }
                    FinderGesture gesture = pendingFinderGesture;
                    if (gesture != null && gesture.action.equals(action)
                            && gesture.matches(touch, selectedHolder.get())) {
                        gesture.confirmed = true;
                    }
                    if ("view_finder".equals(action)) {
                        safeLog("View finder consumed pending long-press release");
                    }
                    dispatch(action, selectedHolder.get(), root);
                    return null;
                } catch (ReflectiveOperationException | RuntimeException failure) {
                    group.fail(failure);
                    return chain.proceed();
                }
            });
        } catch (Throwable failure) { group.fail(failure); }
    }

    private void installDoubleTap(XposedInterface framework, HostScanReport report, ClassLoader loader) {
        BehaviorHookGroup group = newGroup("double_tap_action");
        try {
            Method target = HostTargets.method(report, "adv_ui_double_tap", loader);
            Method currentHolder = assignedLikeHolder(report, loader, target);
            group.add(framework, target, XposedInterface.PRIORITY_HIGHEST, chain -> {
                AssignedDoubleTapLike permit = null;
                if (!closed && group.isActive()) try {
                    Object holder = selectedHolder.get();
                    DoubleTapRoute route = handleDoubleTap(chain, holder);
                    if (route == DoubleTapRoute.CONSUME) return null;
                    if (route == DoubleTapRoute.LIKE) {
                        permit = assignedLikePermit(currentHolder, chain, holder);
                        DouAiLog.event("gesture", "decision",
                                permit == null ? "assigned_like_target_unverified" : "native_like_delegated",
                                "gesture_kind=double_tap;assigned_like=true");
                    }
                } catch (ReflectiveOperationException | RuntimeException failure) {
                    group.fail(failure);
                }
                return permit == null ? chain.proceed() : permit.proceed(chain);
            });
        } catch (Throwable failure) { group.fail(failure); }
    }

    private AssignedDoubleTapLike assignedLikePermit(Method currentHolder, XposedInterface.Chain chain, Object holder) {
        if (currentHolder == null || Looper.myLooper() != main.getLooper()) return null;
        try {
            Object panel = chain.getThisObject();
            if (currentHolder.invoke(panel) != holder) return null;
            Object work = awemeAccessor.invoke(holder);
            return work == null || selectedHolder.get() != holder ? null
                    : new AssignedDoubleTapLike(panel, (MotionEvent) chain.getArg(0), holder, work);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            return null;
        }
    }

    private static Method assignedLikeHolder(HostScanReport report, ClassLoader loader, Method target) {
        HostAdaptation.Profile profile = HostAdaptation.currentProfile();
        if (profile != HostAdaptation.PROFILE_410 && !HostAdaptation.is413Or417(profile)) return null;
        try {
            Method current = HostTargets.method(report, "auto_slide_current_holder", loader);
            if (!Modifier.isStatic(current.getModifiers()) && current.getParameterCount() == 0
                    && current.getDeclaringClass().isAssignableFrom(target.getDeclaringClass())) return current;
        } catch (Exception | LinkageError unavailable) {
            // Other grid actions still work without the like target contract.
        }
        return null;
    }

    private enum DoubleTapRoute { PASS, CONSUME, LIKE }

    private DoubleTapRoute handleDoubleTap(XposedInterface.Chain chain, Object holder) throws ReflectiveOperationException {
        doubleTapCallbacks++;
        View root = activeRoot();
        if (holder == null || root == null || panel(holder) != chain.getThisObject()) {
            logGestureGate("double_tap", doubleTapCallbacks, root, "inactive_or_foreign_panel");
            return DoubleTapRoute.PASS;
        }
        Object event = chain.getArg(0);
        if (!(event instanceof MotionEvent)) return DoubleTapRoute.PASS;
        View touch = uniqueTouch(root);
        if (touch == null || !touch.isShown()) return DoubleTapRoute.PASS;
        MotionEvent tap = (MotionEvent) event;
        int region = region(touch, tap.getRawX(), tap.getRawY());
        LocalOptions current = options;
        String action = region < 0 ? "none" : assignedAction(current,"double_tap",region);
        if ("none".equals(action)) return DoubleTapRoute.PASS;
        if ("like".equals(action)) return DoubleTapRoute.LIKE;
        gestureActions++;
        logGestureAction("double_tap", action, region);
        dispatch(action, holder, root);
        return DoubleTapRoute.CONSUME;
    }

    private void installSpeed(XposedInterface framework, HostScanReport report, ClassLoader loader) {
        try {
            playerAccessor = HostTargets.method(report, "adv_gesture_panel_player", loader);
            speedHolderAccessor = HostTargets.method(report, "auto_slide_current_holder", loader);
            setSpeed = HostTargets.method(report, "adv_gesture_player_set_speed", loader);
            getSpeed = HostTargets.method(report, "adv_gesture_player_get_speed", loader);
            speedReader = HostPlaybackSpeedAccess.resolve(getSpeed, report, loader);
            isPlaying = HostTargets.method(report, "adv_gesture_player_is_playing", loader);
            managerResume = HostTargets.method(report, "adv_gesture_player_resume", loader);
            managerPlay = HostTargets.method(report, "adv_gesture_player_play", loader);
            managerPause = HostTargets.method(report, "adv_gesture_player_pause", loader);
            Class<?> manager = setSpeed.getDeclaringClass();
            Class<?> info = getSpeed.getDeclaringClass();
            if (HostAdaptation.currentProfile() == HostAdaptation.PROFILE_417) {
                speedMedia = PlaybackPositionAccess.mediaGetter(info);
            }
            if (!manager.isInterface() || !info.isInterface() || !info.isAssignableFrom(manager)
                    || !manager.isAssignableFrom(playerAccessor.getReturnType())
                    || speedHolderAccessor.getDeclaringClass() != playerAccessor.getDeclaringClass()
                    || setSpeed.getReturnType() != void.class || setSpeed.getParameterCount() != 1
                    || setSpeed.getParameterTypes()[0] != float.class
                    || isPlaying.getDeclaringClass() != info || isPlaying.getReturnType() != boolean.class
                    || isPlaying.getParameterCount() != 0 || managerResume.getReturnType() != void.class
                    || managerResume.getParameterCount() != 0
                    || managerResume.getDeclaringClass() != managerPlay.getDeclaringClass()
                    || managerPlay.getReturnType() != String.class
                    || managerPause.getDeclaringClass() != manager || managerPause.getParameterCount() != 0
                    || managerPause.getReturnType() != void.class) {
                throw new IllegalStateException("Gesture speed relationship changed");
            }
            installFinderPauseGuard(framework, report, loader);
            onMain(this::syncModuleOnlySpeedMode);
            safeLog("Gesture speed interfaces ready: " + manager.getName() + ", " + info.getName());
        } catch (Exception failure) {
            playerAccessor = null; speedHolderAccessor = null; setSpeed = null; getSpeed = null;
            speedReader = null;
            isPlaying = null; managerResume = null; managerPlay = null; managerPause = null;
            safeLog("Gesture speed unavailable: " + failure.getMessage());
        }
    }

    private void installFinderPauseGuard(XposedInterface framework, HostScanReport report, ClassLoader loader) {
        // The scan contract points at IPlayerManager, whose methods are abstract on
        // current host builds. LSPosed rejects those methods, so install the guard
        // lazily on the concrete player implementation used by the selected holder.
        BehaviorHookGroup guard = newGroup("finder_pause_guard");
        try {
            Method hide = HostTargets.method(report, "adv_gesture_panel_hide_play_control", loader);
            showPlayControl = HostTargets.method(report, "adv_gesture_panel_show_play_control", loader);
            if (hide.getDeclaringClass() != playerAccessor.getDeclaringClass()
                    || showPlayControl.getDeclaringClass() != hide.getDeclaringClass()
                    || hide.getReturnType() != void.class || hide.getParameterCount() != 0
                    || showPlayControl.getReturnType() != void.class || showPlayControl.getParameterCount() != 0) {
                throw new IllegalStateException("Pause play-control contract changed");
            }
            guard.add(framework, hide, XposedInterface.PRIORITY_HIGHEST, chain -> {
                Object holder = selectedHolder.get();
                if (holder != null && panel(holder) == chain.getThisObject()
                        && isGuardedPausedPlayer(currentPlayer())) {
                    deferFinderPlayback(chain, hide);
                    safeLog("View finder preserved the paused play control");
                    return null;
                }
                return chain.proceed();
            });
        } catch (Throwable failure) {
            showPlayControl = null;
            safeLog("Could not protect paused play control: " + failure.getMessage());
        }
        try {
            Method toggle = HostTargets.method(report, "adv_gesture_panel_toggle_play", loader);
            if (toggle.getDeclaringClass() != playerAccessor.getDeclaringClass()
                    || toggle.getReturnType() != void.class || toggle.getParameterCount() != 3) {
                throw new IllegalStateException("Native playback toggle contract changed");
            }
            guard.add(framework, toggle, XposedInterface.PRIORITY_HIGHEST, chain -> {
                Object holder = selectedHolder.get();
                String aid = currentAid();
                if (holder != null && panel(holder) == chain.getThisObject()
                        && aid != null && aid.equals(readAid(chain.getArg(0)))
                        && isGuardedPausedPlayer(currentPlayer())) {
                    deferFinderPlayback(chain, toggle);
                    safeLog("View finder suppressed native panel playback toggle");
                    return null;
                }
                return chain.proceed();
            });
        } catch (Throwable failure) {
            safeLog("Could not hook native finder playback toggle: " + failure.getMessage());
        }
    }

    private void ensureFinderPauseGuard(Object player) {
        if (player == null || framework == null || managerResume == null || managerPlay == null) return;
        BehaviorHookGroup guard = groups.get("finder_pause_guard");
        if (guard == null) return;
        Method resume = concreteImplementation(player.getClass(), managerResume);
        Method play = concreteImplementation(player.getClass(), managerPlay);
        ensureSettingsPauseObserver(player, guard);
        if (resume == null && play == null) {
            safeLog("View finder pause guard unavailable: concrete player methods not found");
            return;
        }
        for (Method target : new Method[] { resume, play }) {
            if (target == null) continue;
            synchronized (pauseGuardMethods) {
                if (pauseGuardMethods.containsKey(target)) continue;
                pauseGuardMethods.put(target, Boolean.TRUE);
            }
            try {
                if (target == resume) {
                    guard.add(framework, target, XposedInterface.PRIORITY_HIGHEST, chain -> {
                        SettingsPause hold = settingsPause;
                        if (hold != null && hold.player == chain.getThisObject() && sameSettingsTarget(hold)) return null;
                        if(sidebarBlocks(chain.getThisObject()))return null;
                        if (isGuardedPausedPlayer(chain.getThisObject())) {
                            deferFinderPlayback(chain, target);
                            safeLog("View finder suppressed resume on previously paused player");
                            return null;
                        }
                        return chain.proceed();
                    });
                } else {
                    guard.add(framework, target, XposedInterface.PRIORITY_HIGHEST, chain -> {
                        // A play call for the next video may reuse this concrete player instance.
                        SettingsPause hold = settingsPause;
                        if (hold != null && hold.player == chain.getThisObject() && sameSettingsTarget(hold)) {
                            Object video = chain.getArg(0);
                            if (video != null && video == hold.video) return null;
                            if (video != null) finishSettingsPause(hold, false);
                        }
                        SettingsPause restoring = settingsRestore;
                        if (restoring != null && restoring.player == chain.getThisObject()
                                && chain.getArg(0) != restoring.video) restoring.resumeAllowed = false;
                        if(sidebarBlocks(chain.getThisObject()) && java.util.Objects.equals(
                                HostTargets.invoke(awemeAccessor.invoke(sidebarPause.holder()),"getVideo"),chain.getArg(0))
                                && chain.getArg(0)!=null)return null;
                        if (isGuardedPausedPlayer(chain.getThisObject())) {
                            deferFinderPlayback(chain, target);
                            safeLog("View finder suppressed play on previously paused player");
                            return null;
                        }
                        return chain.proceed();
                    });
                }
            } catch (Throwable failure) {
                synchronized (pauseGuardMethods) { pauseGuardMethods.remove(target); }
                safeLog("Could not hook concrete view finder player method: " + failure.getMessage());
            }
        }
        if (guard.isActive()) safeLog("View finder pause guard registered on " + player.getClass().getName());
    }

    private void ensureSettingsPauseObserver(Object player, BehaviorHookGroup guard) {
        if (guard == null || managerPause == null || framework == null) return;
        Method pause = concreteImplementation(player.getClass(), managerPause);
        if (pause == null) return;
        synchronized (pauseGuardMethods) {
            if (pauseGuardMethods.putIfAbsent(pause, Boolean.TRUE) != null) return;
        }
        try {
            guard.add(framework, pause, chain -> {
                Object playerOwner = chain.getThisObject();
                SettingsPause ownPause = Looper.myLooper() == main.getLooper() ? windowPause : null;
                denySettingsResume(settingsPause, playerOwner, ownPause);
                denySettingsResume(settingsRestore, playerOwner, ownPause);
                denySettingsResume(beforeSidebarSettings, playerOwner, ownPause);
                return chain.proceed();
            });
        } catch (RuntimeException | LinkageError failure) {
            synchronized (pauseGuardMethods) { pauseGuardMethods.remove(pause); }
        }
    }

    private static void denySettingsResume(SettingsPause hold, Object player, SettingsPause ownPause) {
        if (hold != null && hold != ownPause && hold.player == player) hold.resumeAllowed = false;
    }

    private static Method concreteImplementation(Class<?> type, Method contract) {
        for (Class<?> current = type; current != null && current != Object.class; current = current.getSuperclass()) {
            try {
                Method candidate = current.getDeclaredMethod(contract.getName(), contract.getParameterTypes());
                int modifiers = candidate.getModifiers();
                if (!Modifier.isAbstract(modifiers) && !Modifier.isNative(modifiers)) {
                    candidate.setAccessible(true);
                    return candidate;
                }
            } catch (NoSuchMethodException ignored) { }
            catch (RuntimeException ignored) { return null; }
        }
        try {
            Method candidate = type.getMethod(contract.getName(), contract.getParameterTypes());
            return Modifier.isAbstract(candidate.getModifiers()) ? null : candidate;
        } catch (NoSuchMethodException ignored) {
            return null;
        }
    }

    private void recordFinderGesture(View touch, MotionEvent event) {
        if (closed || event == null || Boolean.TRUE.equals(replayingFinderTouch.get())) return;
        if(sidebarPause.active() && event.getActionMasked()==MotionEvent.ACTION_DOWN
                && !sidebarSettingsVisible.test(resumed.get()) && sameSidebarTarget(sidebarPause.player())) {
            // The drawer can trigger holder.pause and clear activeRoot before the user's first tap.
            // Trust only the captured holder's still-bound video view, never another card in its Activity.
            try {
                Object root=rootField.get(sidebarPause.holder());
                if(root instanceof View && ((View)root).isAttachedToWindow() && ((View)root).isShown()
                        && belongsToRoot(touch,(View)root))clearSidebarPause();
            }catch(IllegalAccessException|RuntimeException ignored){}
        }
        FinderGesture pending = pendingFinderGesture;
        int action = event.getActionMasked();
        if (action != MotionEvent.ACTION_DOWN) {
            if (action == MotionEvent.ACTION_CANCEL) return;
            if (pending != null && pending.touch == touch && !pending.confirmed
                    && (event.getPointerCount() > 1 || action == MotionEvent.ACTION_POINTER_DOWN
                    || (action == MotionEvent.ACTION_MOVE
                    && Math.hypot(event.getRawX() - pending.x, event.getRawY() - pending.y)
                    > ViewConfiguration.get(touch.getContext()).getScaledTouchSlop()))) {
                releaseFinderGesture(true);
            }
            return;
        }
        if (pending != null && pending.touch == touch && pending.downTime == event.getDownTime()) return;
        releaseFinderGesture(false);
        View root = activeRoot();
        Object holder = selectedHolder.get();
        if (root == null || holder == null || !belongsToRoot(touch, root) || !touch.isShown()) return;
        String configured = assignedAction("long_press", region(touch, event.getRawX(), event.getRawY()));
        boolean speed = "speed".equals(configured);
        boolean intercept = options != null && options.interceptNativeLongPress();
        if (!speed && !intercept && !"view_finder".equals(configured)) return;
        if (speed && !intercept && (speedReader == null || setSpeed == null)) return;
        try {
            String aid = readAid(awemeAccessor.invoke(holder));
            Object feedPanel = panel(holder);
            Object player = playerAccessor == null || feedPanel == null ? null : playerAccessor.invoke(feedPanel);
            boolean paused = false;
            if ("view_finder".equals(configured)) {
                paused = Boolean.TRUE.equals(aid == null ? null : pausedState.apply(aid));
                if (player != null && isPlaying != null) paused |= !((Boolean) isPlaying.invoke(player));
                safeLog("View finder touch snapshot: paused=" + paused + ", player="
                        + (player == null ? "unavailable" : player.getClass().getName()));
                if (!paused && !intercept) return;
            }
            if (speed && !intercept && (aid == null || player == null)) return;
            FinderGesture gesture = new FinderGesture(touch, holder, player, aid, configured, paused, event);
            pendingFinderGesture = gesture;
            gesture.timeout = () -> {
                if (pendingFinderGesture == gesture && !gesture.confirmed) releaseFinderGesture(false);
            };
            main.postDelayed(gesture.timeout, FINDER_GESTURE_TIMEOUT_MILLIS);
            if (paused && player != null) ensureFinderPauseGuard(player);
        } catch (ReflectiveOperationException | RuntimeException failure) {
            safeLog("Could not capture view finder touch state: " + failure.getMessage());
        }
    }

    private void deferFinderPlayback(XposedInterface.Chain chain, Method target) {
        FinderGesture pending = pendingFinderGesture;
        if (pending != null && "view_finder".equals(pending.action) && !pending.confirmed) {
            synchronized (pending) {
                pending.deferredMethod = target;
                pending.deferredArguments = chain.getArgs().toArray();
                pending.deferredOwner = chain.getThisObject();
            }
        }
    }

    private void finishFinderGesture(View touch, MotionEvent event) {
        FinderGesture pending = pendingFinderGesture;
        if (pending == null || pending.touch != touch || event == null) return;
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            releaseFinderGesture(action == MotionEvent.ACTION_UP && !pending.confirmed);
        }
    }

    private void releaseFinderGesture(boolean replay) {
        FinderGesture pending = pendingFinderGesture;
        pendingFinderGesture = null;
        if (pending != null && pending.timeout != null) main.removeCallbacks(pending.timeout);
        if (pending != null && pending.longPress != null) main.removeCallbacks(pending.longPress);
        if (pending != null && pending.nativeSpeedLease != null) {
            pending.nativeSpeedLease.discard();
            pending.nativeSpeedLease = null;
        }
        if (pending != null && pending.downEvent != null) {
            // The host never received this DOWN. If the target/configuration disappears,
            // keep consuming the rest of that stream until UP/CANCEL or a fresh DOWN.
            if (!replay) synchronized (pendingReleaseDiscard) {
                pendingReleaseDiscard.put(pending.touch, Boolean.TRUE);
            }
            pending.downEvent.recycle();
            pending.downEvent = null;
        }
        if (pending == null || !replay || pending.confirmed || pending.holder != selectedHolder.get()
                || !java.util.Objects.equals(pending.aid, currentAid()) || pending.player != currentPlayer()) return;
        synchronized (pending) {
            if (pending.deferredMethod == null) return;
            try { pending.deferredMethod.invoke(pending.deferredOwner, pending.deferredArguments); }
            catch (ReflectiveOperationException | RuntimeException failure) {
                safeLog("Could not restore short-tap playback: " + failure.getMessage());
            }
        }
    }

    private Object dispatchFinderTouch(XposedInterface.Chain chain) throws Throwable {
        if (closed || Boolean.TRUE.equals(replayingFinderTouch.get())) return chain.proceed();
        MotionEvent event = (MotionEvent) chain.getArg(0);
        View touch = (View) chain.getThisObject();
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            // A lost UP must not leave a previous held stream owning the next DOWN.
            releaseFinderGesture(false);
            synchronized (pendingReleaseDiscard) { pendingReleaseDiscard.remove(touch); }
            finderDiscardCurrentEvent.setBoolean(touch, false);
        }
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            synchronized (pendingReleaseDiscard) {
                if (pendingReleaseDiscard.remove(touch) != null) {
                    finderDiscardCurrentEvent.setBoolean(touch, false);
                    releaseFinderGesture(false);
                    pendingReleaseDiscard.remove(touch);
                    return true;
                }
            }
        }
        FinderGesture gesture = pendingFinderGesture;
        if (gesture != null && gesture.touch == touch && gesture.downEvent != null) {
            if (action == MotionEvent.ACTION_CANCEL) {
                releaseFinderGesture(false);
                synchronized (pendingReleaseDiscard) { pendingReleaseDiscard.remove(touch); }
                return true;
            }
            // Once claimed, never replay DOWN after movement or a second pointer:
            // that would initialize native speed recognizers during the same hold.
            if (gesture.confirmed) return true;
            boolean moved = action == MotionEvent.ACTION_MOVE
                    && Math.hypot(event.getRawX() - gesture.x, event.getRawY() - gesture.y)
                    > ViewConfiguration.get(touch.getContext()).getScaledTouchSlop();
            if (action == MotionEvent.ACTION_UP || moved || event.getPointerCount() > 1) {
                MotionEvent down = gesture.downEvent;
                gesture.downEvent = null;
                SpeedGestureNativeGate.Lease nativeLease = gesture.nativeSpeedLease;
                gesture.nativeSpeedLease = null;
                releaseFinderGesture(false);
                replayingFinderTouch.set(true);
                try {
                    finderTouchDispatch.invoke(touch, down);
                    if (nativeLease != null) nativeLease.replayDown();
                    return chain.proceed();
                } finally {
                    if (nativeLease != null) nativeLease.discard();
                    down.recycle();
                    replayingFinderTouch.remove();
                }
            }
            return true;
        }
        recordFinderGesture(touch, event);
        gesture = pendingFinderGesture;
        if (action == MotionEvent.ACTION_DOWN && gesture != null && gesture.touch == touch) {
            Runnable nativeLongPress = (Runnable) finderLongPressRunnable.get(touch);
            if (nativeLongPress != null) {
                finderRawX.setFloat(touch, event.getRawX());
                finderRawY.setFloat(touch, event.getRawY());
                gesture.downEvent = MotionEvent.obtain(event);
                if (nativeSpeedGate != null && ("speed".equals(gesture.action)
                        || (options != null && options.interceptNativeLongPress()))) {
                    gesture.nativeSpeedLease = nativeSpeedGate.hold(touch, event);
                }
                FinderGesture expected = gesture;
                gesture.longPress = () -> {
                    View currentRoot = activeRoot();
                    if (pendingFinderGesture == expected && expected.holder == selectedHolder.get()
                            && java.util.Objects.equals(expected.aid, currentAid()) && expected.player == currentPlayer()
                            && currentRoot != null && belongsToRoot(touch, currentRoot) && touch.isShown()
                            && supports("long_press_action")
                            && expected.action.equals(regionAction(options, "long_press",
                            region(touch, expected.x, expected.y)))
                            && (!"none".equals(expected.action)
                                || (options != null && options.interceptNativeLongPress()))) {
                        nativeLongPress.run();
                    } else if (pendingFinderGesture == expected) releaseFinderGesture(false);
                };
                long holdDelay = Math.max(1L, finderLongPressInterval.getInt(touch));
                main.postDelayed(gesture.longPress, holdDelay);
                main.removeCallbacks(gesture.timeout);
                main.postDelayed(gesture.timeout, holdDelay + FINDER_GESTURE_TIMEOUT_MILLIS);
                if ("speed".equals(gesture.action)) {
                    DouAiLog.event("gesture", "decision", "speed_touch_reserved",
                            "host_invoked=false;result_scope=touch_down;action=speed");
                } else if (options != null && options.interceptNativeLongPress()) {
                    DouAiLog.event("gesture", "decision", "native_long_press_touch_reserved",
                            "host_invoked=false;result_scope=touch_down;action=" + gesture.action);
                } else safeLog("View finder held paused touch before host UI listeners");
                return true;
            }
        }
        try { return chain.proceed(); }
        finally { finishFinderGesture(touch, event); }
    }

    private String currentAid() {
        Object holder = selectedHolder.get();
        if (holder == null) return null;
        try { return readAid(awemeAccessor.invoke(holder)); }
        catch (ReflectiveOperationException | RuntimeException ignored) { return null; }
    }

    private Object currentPlayer() {
        Object holder = selectedHolder.get();
        if (holder == null || playerAccessor == null) return null;
        try {
            Object feedPanel = panel(holder);
            return feedPanel == null ? null : playerAccessor.invoke(feedPanel);
        } catch (ReflectiveOperationException | RuntimeException ignored) { return null; }
    }

    private static final class FinderGesture {
        final View touch;
        final Object holder;
        final Object player;
        final String aid;
        final String action;
        final boolean pausedOnDown;
        final long downTime;
        final float x;
        final float y;
        volatile boolean confirmed;
        Method deferredMethod;
        Object[] deferredArguments;
        Object deferredOwner;
        Runnable timeout;
        Runnable longPress;
        MotionEvent downEvent;
        SpeedGestureNativeGate.Lease nativeSpeedLease;

        FinderGesture(View touch, Object holder, Object player, String aid, String action,
                      boolean pausedOnDown, MotionEvent event) {
            this.touch = touch;
            this.holder = holder;
            this.player = player;
            this.aid = aid;
            this.action = action;
            this.pausedOnDown = pausedOnDown;
            downTime = event.getDownTime();
            x = event.getRawX();
            y = event.getRawY();
        }

        boolean matches(View touch, Object holder) { return this.touch == touch && this.holder == holder; }
    }

    private boolean isGuardedPausedPlayer(Object player) {
        if (closed || player == null) return false;
        FinderGesture pending = pendingFinderGesture;
        if (pending != null && pending.pausedOnDown && "view_finder".equals(pending.action)
                && pending.player == player && pending.holder == selectedHolder.get()
                && java.util.Objects.equals(pending.aid, currentAid()) && pending.player == currentPlayer()) return true;
        if ((!pauseGuardActive && (viewFinder == null || viewFinder.isClosed())) || player == null) return false;
        String aid = pauseGuardAid;
        Object holder = selectedHolder.get();
        if (aid == null || holder == null) return false;
        try {
            if (!aid.equals(readAid(awemeAccessor.invoke(holder)))) return false;
            Object feedPanel = panel(holder);
            return feedPanel != null && playerAccessor.invoke(feedPanel) == player;
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            return false;
        }
    }

    private int region(View root, float rawX, float rawY) {
        int[] location = new int[2];
        root.getLocationOnScreen(location);
        return selectedRegion(rawX, rawY, location[0], location[1], root.getWidth(), root.getHeight());
    }

    private static String regionLabel(int region) {
        return region < 0 || region >= REGION_LABELS.length ? "outside" : REGION_LABELS[region];
    }

    private static boolean belongsToRoot(View candidate, View root) {
        for (View current = candidate; current != null; ) {
            if (current == root) return true;
            current = current.getParent() instanceof View ? (View) current.getParent() : null;
        }
        return false;
    }

    private Object panel(Object holder) throws ReflectiveOperationException {
        Object params = itemParams.get(holder);
        return params == null ? null : feedContext.get(params);
    }

    private boolean stableReadingWork(String account,Object holder,View root,String aid){
        if(closed||!PlaybackBookmarkStore.id(account)||!account.equals(PlaybackBookmarks.account())||holder==null||root==null||aid==null)return false;
        try{Object panel=panel(holder);return rootField.get(holder)==root&&panel!=null&&speedHolderAccessor!=null
                &&speedHolderAccessor.invoke(panel)==holder&&aid.equals(readAid(awemeAccessor.invoke(holder)));}
        catch(ReflectiveOperationException|RuntimeException failure){return false;}
    }

    private boolean sameWork(Object holder,View root,String aid) {
        return !closed && aid!=null && holder==selectedHolder.get() && root!=null && root==activeRoot() && aid.equals(currentAid());
    }

    private boolean currentForCommentRequest(Activity owner,Object holder,String aid,long epoch) {
        if(closed || owner==null || owner!=resumed.get() || owner.isFinishing() || owner.isDestroyed()
                || epoch!=commentSelectionEpoch || !java.util.Objects.equals(aid,lastSelectedAid)
                || lastSelectedOwner.get()!=owner) return false;
        try {
            Object selected=selectedHolder.get();
            // Opening a native half-panel can pause/hide the card; that is not a new work selection.
            return java.util.Objects.equals(aid,readAid(awemeAccessor.invoke(selected==null?holder:selected)));
        } catch(ReflectiveOperationException | RuntimeException unavailable) { return false; }
    }
    record CommentPlayback(long duration, PlaybackPositionAccess.Snapshot snapshot) {
        long availableDuration() { return snapshot == null ? 0 : snapshot.duration; }
    }

    static CommentPlayback commentPlayback(Activity owner, String account, String aid) {
        FeedGestureToolsHook tools = currentTools.get();
        if (tools == null || !HostAdaptation.is413Or417() || owner == null || tools.closed
                || !account.equals(PlaybackBookmarks.account())) return null;
        // The comment sheet can pause the holder. Only the panel's still-selected card is eligible.
        Object holder = tools.selectedHolder.get();
        if (holder == null) holder = tools.pausedHolder.get();
        if (holder == null || !tools.currentForCommentRequest(owner, holder, aid, tools.commentSelectionEpoch)) return null;
        try {
            Object panel = tools.panel(holder);
            if (panel == null || HostTargets.invoke(panel, "getCurrentViewHolderP") != holder
                    || !(tools.rootField.get(holder) instanceof View root) || !root.isAttachedToWindow()
                    || activity(root.getContext()) != owner) return null;
            Object work = tools.awemeAccessor.invoke(holder);
            if (!aid.equals(tools.readAid(work)) || !Integer.valueOf(0).equals(HostTargets.invoke(work, "getAwemeType"))
                    || !Boolean.FALSE.equals(HostTargets.invoke(work, "getAd"))
                    || !Boolean.FALSE.equals(HostTargets.invoke(work, "isLive"))) return null;
            long duration = HostTargets.read(work, "duration") instanceof Number n ? n.longValue() : 0;
            PlaybackPositionAccess.Snapshot snapshot = tools.positions == null ? null
                    : tools.positions.snapshot(panel, holder, work, aid);
            return new CommentPlayback(snapshot == null ? duration : snapshot.duration, snapshot);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            return null;
        }
    }

    static boolean seekComment(Activity owner, String account, String aid, long millis,
                               java.util.function.BooleanSupplier current) {
        FeedGestureToolsHook tools = currentTools.get();
        CommentPlayback playback = commentPlayback(owner, account, aid);
        if (tools == null || playback == null || millis <= 0 || millis >= playback.availableDuration()
                || !current.getAsBoolean()) return false;
        PlaybackPositionAccess.Snapshot before = playback.snapshot();
        // A manual drag after the jump supersedes the delayed verification, even with resume turned off.
        tools.ensureExplicitSeekObserver(before.player, tools.positions.seek);
        long selection = tools.commentSelectionEpoch;
        long user = FollowListSnapshot.current().accountEpoch;
        long request = ++tools.commentSeekSequence;
        tools.cancelJump();
        if (tools.expansion != null) tools.expansion.explicit(aid, millis);
        CommentPlayback checked = commentPlayback(owner, account, aid);
        if (checked == null || millis >= checked.availableDuration() || tools.commentSelectionEpoch != selection
                || FollowListSnapshot.current().accountEpoch != user || !current.getAsBoolean()) return false;
        try {
            tools.internalPositionSeek.set(true);
            if (!PlaybackPositionAccess.seek(before, checked.snapshot(), millis, tools.positions.seek)) return false;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            return false;
        } finally {
            tools.internalPositionSeek.remove();
        }
        tools.main.postDelayed(() -> {
            if (request != tools.commentSeekSequence || selection != tools.commentSelectionEpoch
                    || tools.closed || !current.getAsBoolean() || user != FollowListSnapshot.current().accountEpoch) return;
            CommentPlayback after = commentPlayback(owner, account, aid);
            if (!PlaybackPositionAccess.confirmed(before, after == null ? null : after.snapshot(), millis))
                toast(owner, "未确认定位");
        }, 550);
        return true;
    }

    private PlaybackPositionAccess.Snapshot playbackSnapshot(Object holder,View root) {
        return playbackSnapshot(holder,root,false);
    }
    private PlaybackPositionAccess.Snapshot playbackSnapshot(Object holder,View root,boolean requireExplicitSeek) {
        if (positions==null || holder==null || root==null || root!=activeRoot() || holder!=selectedHolder.get()) return null;
        try {
            Object work=awemeAccessor.invoke(holder);
            PlaybackPositionAccess.Snapshot snapshot=positions.snapshot(panel(holder),holder,work,readAid(work));
            if(snapshot!=null && expansion!=null && (requireExplicitSeek
                    || HostAdaptation.currentProfile()==HostAdaptation.PROFILE_410)) {
                if(!ensureExplicitSeekObserver(snapshot.player,positions.seek)&&requireExplicitSeek)return null;
            }
            return snapshot;
        } catch(ReflectiveOperationException | RuntimeException | LinkageError unavailable) { return null; }
    }
    private boolean seekCaptured(Object holder,View root,PlaybackPositionAccess.Snapshot expected,long millis) {
        commentSeekSequence++;
        if (expansion!=null && expected!=null) expansion.explicit(expected.aid,millis);
        return seekAutomatic(holder,root,expected,millis);
    }
    private boolean seekAutomatic(Object holder,View root,PlaybackPositionAccess.Snapshot expected,long millis) {
        if (expected==null || positions==null) return false;
        try { internalPositionSeek.set(true); return PlaybackPositionAccess.seek(expected,playbackSnapshot(holder,root),millis,positions.seek); }
        catch(ReflectiveOperationException | RuntimeException | LinkageError unavailable) { return false; }
        finally { internalPositionSeek.remove(); }
    }
    static boolean isDetail(Activity owner) {
        for(Class<?> type=owner==null?null:owner.getClass();type!=null;type=type.getSuperclass())
            if("com.ss.android.ugc.aweme.detail.ui.DetailActivity".equals(type.getName()))return true;
        return false;
    }

    static boolean loopSubtitle(Activity owner, String account, String aid, long startMs, long endMs) {
        FeedGestureToolsHook tools = currentTools.get();
        if (tools == null || tools.closed || !HostAdaptation.is413Or417() || tools.expansion == null
                || owner != tools.resumed.get() || !tools.expansion.repeatSubtitle(owner, account, aid, startMs, endMs))
            return false;
        tools.cancelJump();
        return true;
    }

    static boolean hasSubtitleLoop(Activity owner, String account, String aid) {
        FeedGestureToolsHook tools = currentTools.get();
        return tools != null && !tools.closed && tools.expansion != null
                && tools.expansion.hasSubtitleLoop(owner, account, aid);
    }

    static boolean cancelSubtitleLoop(Activity owner, String account, String aid) {
        FeedGestureToolsHook tools = currentTools.get();
        if (tools == null || tools.closed || tools.expansion == null
                || !tools.expansion.hasSubtitleLoop(owner, account, aid)) return false;
        tools.expansion.loop.cancel();
        return true;
    }

    static boolean openKnownEpisode(Activity owner, String account, String aid, long millis) {
        FeedGestureToolsHook tools = currentTools.get();
        if (tools == null) return false;
        return tools.openDetail(owner, account, aid, millis, -1, null, () -> true);
    }

    static boolean openReadingMark(Activity owner, String account, String aid, long startMs, long endMs) {
        FeedGestureToolsHook tools = currentTools.get();
        if (tools == null || !HostAdaptation.is413Or417() || startMs < 0 || !PlaybackBookmarkStore.id(account)
                || !account.equals(PlaybackBookmarks.account()) || !PlaybackBookmarkStore.id(aid)) return false;
        View root = tools.activeRoot();
        Object holder = tools.selectedHolder.get();
        if (owner == tools.resumed.get() && root != null && holder != null && aid.equals(tools.currentAid())) {
            if (endMs >= 0) return loopSubtitle(owner, account, aid, startMs, endMs);
            var at = tools.playbackSnapshot(holder, root);
            if (at != null && startMs < at.duration) {
                tools.cancelJump();
                boolean located = tools.seekCaptured(holder, root, at, startMs);
                if (located && tools.expansion != null && tools.expansion.loop.isSubtitleFor(account, aid, at.player))
                    tools.expansion.loop.cancel();
                return located;
            }
        }
        return tools.openDetail(owner, account, aid, startMs, endMs, null, () -> true);
    }

    public static boolean openSearchSegment(Activity owner, String account, String aid, long millis,
                                            java.util.function.BooleanSupplier current) {
        FeedGestureToolsHook tools = currentTools.get();
        if (tools == null || tools.positions == null || millis < 0 || current == null) return false;
        return tools.openDetail(owner, account, aid, millis, -1, null, current);
    }

    static boolean openPhotoBookmark(Activity owner, String account, PlaybackBookmarkStore.Photo row) {
        FeedGestureToolsHook tools = currentTools.get();
        return tools != null && tools.openDetail(owner, account, row.aid(), -1, -1, row.page(), () -> true);
    }

    private boolean watchDetailTouch() {
        String key = "detail_position_touch";
        if (groups.containsKey(key)) return supports(key);
        BehaviorHookGroup group = newGroup(key);
        try {
            Class<?> detail = Class.forName("com.ss.android.ugc.aweme.detail.ui.DetailActivity", false,
                    awemeAccessor.getDeclaringClass().getClassLoader());
            Method dispatch = detail.getDeclaredMethod("dispatchTouchEvent", MotionEvent.class);
            if (dispatch.getReturnType() != boolean.class) throw new NoSuchMethodException("detail touch");
            group.add(framework, dispatch, chain -> {
                if (detailJump != null && chain.getThisObject() == resumed.get()
                        && chain.getArg(0) instanceof MotionEvent event
                        && event.getActionMasked() == MotionEvent.ACTION_DOWN) cancelJump();
                return chain.proceed();
            });
            return true;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            group.fail(unavailable);
            return false;
        }
    }

    private boolean openDetail(Activity owner, String account, String aid, long millis, long loopEnd, PhotoPageAccess.Page photo,
                               java.util.function.BooleanSupplier current) {
        if (Looper.myLooper() != main.getLooper() || !HostAdaptation.is413Or417() || closed
                || owner == null || owner != resumed.get() || owner.isFinishing() || owner.isDestroyed()
                || !PlaybackBookmarkStore.id(aid) || !PlaybackBookmarkStore.id(account)
                || !account.equals(PlaybackBookmarks.account()) || !current.getAsBoolean()) return false;
        long epoch = FollowListSnapshot.current().accountEpoch;
        long now = android.os.SystemClock.elapsedRealtime();
        // A second timestamp can be chosen before the first detail finishes opening.
        boolean reuse = detailJump != null && !jumpLeftOrigin && jumpOrigin.get() == owner
                && detailJump.sameRoute(account, epoch, aid, now);
        cancelJump();
        try {
            if (photo == null && millis < 0) {
                PlaybackBookmarks.route(owner, aid);
                return true;
            }
            if (photo != null && photo.identity().isEmpty() || !watchDetailTouch()) {
                PlaybackBookmarks.route(owner, aid);
                toast(owner, photo == null ? "已请求打开作品，暂时无法定位片段" : photoHint(photo));
                return true;
            }
            DetailJump request = new DetailJump(account, epoch, aid, millis, loopEnd, photo, current, now);
            detailJump = request;
            jumpOrigin = new WeakReference<>(owner);
            jumpPoll = () -> pollDetail(request);
            if (!reuse) PlaybackBookmarks.route(owner, aid);
            if (request == detailJump) main.postDelayed(jumpPoll, 120);
            return true;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            cancelJump();
            return false;
        }
    }

    private static String photoHint(PhotoPageAccess.Page page) {
        return "原来保存的是第 " + (page.index() + 1) + " / " + page.count() + " 张，请手动查看";
    }

    private void pollDetail(DetailJump request) {
        if (closed || detailJump != request) return;
        String uid = PlaybackBookmarks.account();
        if (!request.current(uid, FollowListSnapshot.current().accountEpoch)) { cancelJump(); return; }
        long now = android.os.SystemClock.elapsedRealtime();
        Activity owner = resumed.get();
        DetailJump.Step step = DetailJump.Step.WAIT;
        if (request.expired(now)) {
            if (jumpDetail.get() != owner || !request.aid.equals(currentAid())) { cancelJump(); return; }
            step = DetailJump.Step.UNCONFIRMED;
        }
        else if (isDetail(owner) && owner != jumpOrigin.get()) {
            if (jumpDetail.get() != null && jumpDetail.get() != owner) { cancelJump(); return; }
            View root = activeRoot();
            Object holder = selectedHolder.get();
            if (root != null && holder != null && activity(root.getContext()) == owner && currentAid() != null) {
                if (!request.aid.equals(currentAid())) {
                    if (jumpDetail.get() == owner) cancelJump();
                    else main.postDelayed(jumpPoll, 150);
                    return;
                }
                if (jumpDetail.get() == null) jumpDetail = new WeakReference<>(owner);
                try {
                    Object work = awemeAccessor.invoke(holder);
                    if (HostTargets.invoke(panel(holder), "getCurrentViewHolderP") == holder) {
                        if (request.photo != null) {
                            step = request.picture(holder, PhotoPageAccess.read(holder, work), now);
                            if (step == DetailJump.Step.MOVE && !PhotoPageAccess.select(holder, work, request.photo))
                                step = DetailJump.Step.UNCONFIRMED;
                        } else {
                            PlaybackPositionAccess.Snapshot at = playbackSnapshot(holder, root, true);
                            step = request.video(at, now);
                            if (step == DetailJump.Step.MOVE && request.loopEnd >= 0) {
                                if (loopSubtitle(owner, request.account, request.aid, request.millis, request.loopEnd))
                                    return;
                                step = DetailJump.Step.UNCONFIRMED;
                            } else if (step == DetailJump.Step.MOVE) {
                                if (expansion != null) expansion.explicit(request.aid, request.millis);
                                PlaybackPositionAccess.Snapshot checked = playbackSnapshot(holder, root);
                                if (detailJump != request || checked == null || request.millis >= checked.duration
                                        || !request.current(PlaybackBookmarks.account(), FollowListSnapshot.current().accountEpoch)) {
                                    cancelJump();
                                    return;
                                }
                                try {
                                    internalPositionSeek.set(true);
                                    if (!PlaybackPositionAccess.seek(at, checked, request.millis, positions.seek))
                                        step = DetailJump.Step.UNCONFIRMED;
                                } finally { internalPositionSeek.remove(); }
                            }
                        }
                    }
                } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
                    step = DetailJump.Step.UNCONFIRMED;
                }
            }
        }
        if (detailJump != request) return;
        if (step == DetailJump.Step.WAIT || step == DetailJump.Step.MOVE) {
            main.postDelayed(jumpPoll, 150);
            return;
        }
        cancelJump();
        if (owner == null || owner.isFinishing() || owner.isDestroyed()) return;
        if (step == DetailJump.Step.UNCONFIRMED)
            toast(owner, request.photo == null ? "未确认片段定位" : photoHint(request.photo));
        else if (request.photo != null) toast(owner, "已定位到第 " + (request.photo.index() + 1) + " 张");
    }
    private boolean openBookmark(Activity owner,String account,PlaybackBookmarkStore.Entry entry) {
        if (closed || positions==null || !PlaybackBookmarks.enabled() || !account.equals(PlaybackBookmarks.account()))return false;
        cancelJump();
        if(expansion!=null)expansion.explicit(entry.aid,entry.millis);
        Object holder=selectedHolder.get();
        View root=activeRoot();
        boolean here=resumed.get()==owner && root!=null && entry.aid.equals(currentAid());
        if(here) {
            PlaybackPositionAccess.Snapshot ready=playbackSnapshot(holder,root);
            if(ready!=null)return seekBookmark(holder,root,ready,entry.millis,account);
        }
        jumpToken=bookmarkJump.start(account,entry.aid,entry.millis,android.os.SystemClock.elapsedRealtime());
        jumpAccountEpoch=FollowListSnapshot.current().accountEpoch;
        long token=jumpToken;
        jumpAid=entry.aid; jumpAccount=account; jumpOrigin=new WeakReference<>(owner);
        if(here)jumpDetail=new WeakReference<>(owner);
        jumpPoll=()->pollJump(token);
        try {
            if(!here) PlaybackBookmarks.route(owner,entry.aid);
            main.postDelayed(jumpPoll,150);
            return true;
        } catch(ReflectiveOperationException | RuntimeException | LinkageError unavailable) {cancelJump();return false;}
    }
    private void pollJump(long token) {
        if (token==0 || token!=jumpToken || closed)return;
        String account=PlaybackBookmarks.account();
        long now=android.os.SystemClock.elapsedRealtime();
        boolean sameAccount=account.equals(jumpAccount)&&jumpAccountEpoch==FollowListSnapshot.current().accountEpoch;
        if(!sameAccount||!bookmarkJump.pending(token,account,now)){
            cancelJump();
            if(sameAccount&&resumed.get()!=null)toast(resumed.get(),"未能定位此书签，可在书签中重试");
            return;
        }
        Activity owner=resumed.get();
        Object holder=selectedHolder.get();
        View root=activeRoot();
        if((isDetail(owner) || owner!=null && owner==jumpDetail.get())
                && root!=null && activity(root.getContext())==owner && jumpAid.equals(currentAid())) {
            jumpDetail=new WeakReference<>(owner);
            PlaybackPositionAccess.Snapshot ready=playbackSnapshot(holder,root);
            if(ready!=null && jumpAid.equals(ready.aid)){
                long target=bookmarkJump.consume(token,account,ready.aid,now);
                cancelJump();
                if(target>=0&&!seekBookmark(holder,root,ready,target,account))toast(owner,"作品状态已改变，可在书签中重试");
                return;
            }
        }else if(jumpDetail.get()!=null && owner==jumpDetail.get() && root!=null && currentAid()!=null
                && !jumpAid.equals(currentAid())) {cancelJump();return;}
        main.postDelayed(jumpPoll,200);
    }
    private void cancelJump(){
        detailJump = null;
        bookmarkJump.cancel(jumpToken);jumpToken=0;
        if(jumpPoll!=null)main.removeCallbacks(jumpPoll);
        jumpPoll=null;jumpOrigin.clear();jumpDetail.clear();jumpLeftOrigin=false;jumpAid=null;jumpAccount=null;
    }
    private boolean seekBookmark(Object holder,View root,PlaybackPositionAccess.Snapshot ready,long ms,String account) {
        if(!seekCaptured(holder,root,ready,ms))return false;
        try{if(sameWork(holder,root,ready.aid))PlaybackBookmarks.enrichVerified(activeOwner(root),account,ready.aid,awemeAccessor.invoke(holder));}
        catch(ReflectiveOperationException|RuntimeException|LinkageError ignored){}
        long seq=++bookmarkReadbackSequence;
        Runnable reconcile=()->{
            if(seq!=bookmarkReadbackSequence||bookmarkPlaybackSync==null||isPlaying==null||!sameWork(holder,root,ready.aid))return;
            PlaybackPositionAccess.Snapshot current=playbackSnapshot(holder,root);
            if(current==null||current.player!=ready.player)return;
            try{Object playing=isPlaying.invoke(ready.player);
                if(playing instanceof Boolean)bookmarkPlaybackSync.accept(holder,!((Boolean)playing));}
            catch(ReflectiveOperationException|RuntimeException ignored){}
        };
        main.post(reconcile);main.postDelayed(reconcile,250);main.postDelayed(reconcile,650);
        return true;
    }

    private void enterPlayback(Object holder, View root, Activity activity, String aid) {
        if (expansion == null) return;
        // Only 41.0 installs the seek observer during selection. Later players bind on demand.
        if (HostAdaptation.currentProfile() == HostAdaptation.PROFILE_410) playbackSnapshot(holder, root);
        expansion.enter(aid, holder, activity);
    }

    private void onSelected(Object holder) {
        onMain(() -> {
            if (closed) return;
            try {
                Object value = rootField.get(holder);
                if (!(value instanceof View)) return;
                View root = (View) value;
                Activity activity = activity(root.getContext());
                if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;
                String selectedAid = readAid(awemeAccessor.invoke(holder));
                if (detailJump != null && activity == jumpDetail.get() && selectedAid != null
                        && !detailJump.aid.equals(selectedAid)) cancelJump();
                SettingsPause hold = settingsPause;
                if (hold != null && (holder != hold.holder || root != hold.root || !hold.aid.equals(selectedAid)))
                    finishSettingsPause(hold, false);
                SettingsPause restoring = settingsRestore;
                if (restoring != null && (holder != restoring.holder || root != restoring.root || !restoring.aid.equals(selectedAid)))
                    clearSettingsRestore();
                if (beforeSidebarSettings != null && (holder != beforeSidebarSettings.holder
                        || root != beforeSidebarSettings.root || !beforeSidebarSettings.aid.equals(selectedAid)))
                    beforeSidebarSettings = null;
                if (!java.util.Objects.equals(selectedAid,lastSelectedAid) || activity!=lastSelectedOwner.get()) {
                    expansionEpoch++;
                    clearSidebarPause();
                    commentSelectionEpoch++; lastSelectedAid=selectedAid; lastSelectedOwner=new WeakReference<>(activity);
                }
                pausedHolder.clear();
                recoverForeground(root, activity);
                if (selectedHolder.get() == holder && selectedRoot.get() == root) {
                    enterPlayback(holder, root, activity, selectedAid);
                    updateCommentAuthor(holder,selectedAid);
                    applyPersistentSpeed();
                    return;
                }
                dismissDialog();
                if (selectedHolder.get() != holder) cancelSpeedReadback();
                selectedHolder = new WeakReference<>(holder);
                selectedRoot = new WeakReference<>(root);
                expansionEpoch++;
                enterPlayback(holder, root, activity, selectedAid);
                updateCommentAuthor(holder,selectedAid);
                if (DebugLog.isEnabled()) {
                    safeLog("Feed gesture holder selected: foreground=" + (resumed.get() == activity)
                            + ", attached=" + root.isAttachedToWindow()
                            + ", touchMatches=" + touchCount(root));
                }
                ViewTreeObserver observer = root.getViewTreeObserver();
                if (observer != rootObserver && observer.isAlive()) {
                    detachRootMonitor();
                    rootObserver = observer;
                    observer.addOnPreDrawListener(rootMonitor);
                }
                refreshToolbar();
                applyPersistentSpeed();
            } catch (ReflectiveOperationException | RuntimeException failure) {
                BehaviorHookGroup lifecycle = groups.get("toolbar_enabled");
                if (lifecycle != null) lifecycle.fail(failure);
                clearSelected();
            }
        });
    }

    private void updateCommentAuthor(Object holder,String aid) {
        try {Object panel=panel(holder);Object work=awemeAccessor.invoke(holder);
            if(supportsFeedAction(HostAdaptation.currentProfile(), "comment_search")
                    && positions!=null&&positions.holder.invoke(panel)==holder&&aid!=null&&aid.equals(readAid(work))) {
                Object author=HostTargets.invoke(work,"getAuthorUid");
                LoadedCommentSearchHook.setWorkAuthor(PlaybackBookmarks.account(),aid,author instanceof String?(String)author:"");
            }
        }catch(Exception ignored){LoadedCommentSearchHook.setWorkAuthor("","","");}
    }
    private View activeRoot() {
        View root = selectedRoot.get();
        if (root != null) recoverForeground(root, activity(root.getContext()));
        Activity foreground = resumed.get();
        return !closed && foreground != null && root != null && root.isAttachedToWindow()
                && root.isShown() && activity(root.getContext()) == foreground
                && !foreground.isFinishing() && !foreground.isDestroyed() ? root : null;
    }

    private void recoverForeground(View root, Activity owner) {
        // Scanning may register callbacks after the host Activity already resumed.
        if (resumed.get() == null && owner != null && pausedActivity.get() != owner
                && root.isAttachedToWindow() && root.isShown() && root.hasWindowFocus()
                && !owner.isFinishing() && !owner.isDestroyed()) {
            resumed = new WeakReference<>(owner);
            safeLog("Feed gesture foreground recovered from focused host root");
        }
    }

    private int touchCount(View root) {
        List<View> matches = new ArrayList<>();
        collectTouch(root, matches);
        return matches.size();
    }

    private View uniqueTouch(View root) {
        List<View> matches = new ArrayList<>();
        collectTouch(root, matches);
        return matches.size() == 1 ? matches.get(0) : null;
    }

    private void collectTouch(View view, List<View> matches) {
        if (!view.isShown()) return;
        if (touchType.isInstance(view)) { matches.add(view); return; }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) collectTouch(group.getChildAt(i), matches);
        }
    }

    private void dispatch(String action, Object holder, View root) {
        dispatch(action, holder, root, null);
    }

    private void dispatch(String action, Object holder, View root, AnalyticsActionCapture menuVisit) {
        DouAiLog.Operation operation = DouAiLog.begin("gesture", "action_" + action);
        onMain(operation.wrap(() -> {
            if (closed || holder == null || holder != selectedHolder.get() || root != activeRoot()) {
                operation.finish(DouAiLog.Outcome.SKIPPED, "selection_or_lifecycle_changed", "action=" + action);
                return;
            }
            try {
                Object aweme = awemeAccessor.invoke(holder);
                if (aweme == null) {
                    operation.finish(DouAiLog.Outcome.SKIPPED, "work_unavailable", "action=" + action);
                    toast(root.getContext(), "当前视频数据不可用"); return;
                }
                operation.stage("dispatch", "action=" + action + ";work_ref=" + DouAiLog.reference(readAid(aweme)));
                if (!supportsFeedAction(HostAdaptation.currentProfile(), action)) {
                    operation.finish(DouAiLog.Outcome.SKIPPED, "unsupported_on_host", "action=" + action);
                    return;
                }
                switch (action) {
                    case "mix_list": showMixList(activeOwner(root)); break;
                    case "saved_places": SavedPlaces.show(activeOwner(root)); break;
                    case "previous_feed":
                        if (recentFeed == null) toast(root.getContext(), "当前推荐列表尚未就绪");
                        else recentFeed.previous(activeOwner(root), holder, panel(holder), aweme, root);
                        break;
                    case "menu": showMenu(root, holder, aweme); break;
                    case "copy_text": copyText(root.getContext(), aweme, menuVisit); break;
                    case "save_media": saveMedia(root, holder, aweme, menuVisit); break;
                    case "open_comments": openComments(root, readAid(aweme)); break;
                    case "like":
                        java.util.function.BiConsumer<Activity, String> liking = manualLike;
                        if (liking != null) liking.accept(activeOwner(root), readAid(aweme));
                        else toast(root.getContext(), "当前点赞入口不可用");
                        break;
                    case "comment_search":
                        String commentWork = readAid(aweme);
                        Activity commentOwner = activeOwner(root);
                        long commentEpoch = commentSelectionEpoch;
                        LoadedCommentSearchHook.request(commentOwner, commentWork,
                                () -> currentForCommentRequest(commentOwner, holder, commentWork, commentEpoch),
                                () -> openComments(root, commentWork));
                        break;
                    case "toggle_components": componentVisibility.accept(!componentsShown.getAsBoolean()); break;
                    case "speed": applyConfiguredSpeed(root, holder, operation); break;
                    case "view_finder": showViewFinder(root, holder); break;
                    case "select_model": showModelPicker(root); break;
                    case "module_settings": openModuleSettings(root); break;
                    case "quick_features": showQuickFeatures(root); break;
                    case "loop_a": case "loop_b": case "loop_cancel": case "resume_settings": case "stop_budget":
                        if(expansion!=null)expansion.action(action);
                        else toast(root.getContext(), "播放增强尚未接入当前抖音进程");
                        break;
                    case "seek_back_10": case "seek_forward_10":
                        if (positions != null) {
                            PlaybackPositionAccess.Snapshot at = playbackSnapshot(holder,root);
                            long delta = action.equals("seek_back_10") ? -10_000L : 10_000L;
                            if (at == null || !seekCaptured(holder,root,at,at.millis+delta))
                                toast(root.getContext(),"当前视频暂时不能跳转");
                        }
                        break;
                    case "bookmark_add":
                        if (PlaybackBookmarks.enabled()) {
                            String id=readAid(aweme);
                            if (photoAlbum(aweme)) {
                                if (HostTargets.invoke(panel(holder), "getCurrentViewHolderP") == holder)
                                    PlaybackBookmarks.addPhoto(activeOwner(root), aweme, id, PhotoPageAccess.read(holder, aweme));
                                else toast(root.getContext(), "图集已切换，请重试");
                                break;
                            }
                            PlaybackPositionAccess.Snapshot captured = playbackSnapshot(holder, root);
                            PlaybackBookmarks.add(activeOwner(root), captured, aweme, () -> {
                                PlaybackPositionAccess.Snapshot current = playbackSnapshot(holder, root);
                                return captured != null && current != null && current.player == captured.player
                                        && sameWork(holder, root, id);
                            });
                        }
                        break;
                    case "bookmark_list":
                        if (PlaybackBookmarks.enabled()) PlaybackBookmarks.show(activeOwner(root));
                        break;
                    case "comment_bookmarks": CommentBookmarks.show(activeOwner(root));break;
                    case "temporary_feed_rules": TemporaryFeedRules.show(activeOwner(root));break;
                    case "filter_author_temp": case "filter_music_temp": {
                        String id=readAid(aweme), account=PlaybackBookmarks.account();
                        TemporaryFeedRules.add(activeOwner(root),aweme,"filter_music_temp".equals(action),
                                ()->account.equals(PlaybackBookmarks.account())&&sameWork(holder,root,id));
                        break;
                    }
                    case "author_speed":
                        new MiuixDialogBuilder(root.getContext(),true).setTitle("作者独立倍速").setItems(new String[]{"设置此作者规则","取消手动锁速，恢复自动规则"},(d,n)->{
                            if(!sameWork(holder,root,readAid(aweme)))return;
                            if(n==0)AuthorSpeedRules.add(activeOwner(root),aweme,()->sameWork(holder,root,readAid(aweme)));
                            else {explicitManualSpeed=false;manualSpeedEnabled=false;speedTargetInvalidated=true;applyPersistentSpeed();}
                        }).setNegativeButton("取消",null).show();break;
                    case "author_speed_rules": AuthorSpeedRules.show(activeOwner(root));break;
                    case "reading_search": case "subtitle_export": case "subtitle_ask":
                        if (PlaybackReadingDialog.supports(HostAdaptation.currentProfile())) {
                            String id=readAid(aweme);
                            final PlaybackPositionAccess.Snapshot at=playbackSnapshot(holder,root);
                            final String readAccount=PlaybackBookmarks.account();
                            java.util.function.BooleanSupplier foreground=()->sameWork(holder,root,id);
                            java.util.function.BooleanSupplier stable=()->stableReadingWork(readAccount,holder,root,id);
                            java.util.function.LongPredicate seek=ms->java.util.Objects.equals(readAccount,PlaybackBookmarks.account())
                                    &&sameWork(holder,root,id)&&PlaybackPositionAccess.readingTarget(at,playbackSnapshot(holder,root),ms)
                                    &&seekCaptured(holder,root,at,ms);
                            if("subtitle_export".equals(action))PlaybackReadingDialog.showExport(activeOwner(root),aweme,foreground,stable,seek);
                            else if("subtitle_ask".equals(action))PlaybackReadingDialog.showAsk(activeOwner(root),aweme,foreground,stable,seek);
                            else PlaybackReadingDialog.show(activeOwner(root),aweme,foreground,stable,seek);
                        }
                        break;
                    default: break;
                }
                if (!"speed".equals(action)) operation.finish(DouAiLog.Outcome.UNCONFIRMED, "action_dispatched",
                        "action=" + action + ";result_evidence=separate_action_events;completion_not_inferred=true");
            } catch (ReflectiveOperationException | RuntimeException failure) {
                operation.error("dispatch", failure);
                operation.finish(DouAiLog.Outcome.FAILED, "action_threw", "action=" + action);
                if ("view_finder".equals(action)) dismissViewFinder();
                if ("save_media".equals(action)) dismissDialog();
                safeLog("Feed tool action failed: " + failure.getMessage());
                toast(root.getContext(), "工具操作失败");
            }
        }));
    }

    private static boolean photoAlbum(Object aweme) {
        return HostAdaptation.is413Or417() && HostTargets.read(aweme, "images") instanceof List<?> images
                && images.size() > 1 && Boolean.FALSE.equals(HostTargets.invoke(aweme, "getAd"))
                && Boolean.FALSE.equals(HostTargets.invoke(aweme, "isLive"));
    }

    private void showMixList(Activity owner) {
        if (owner == null) return;
        if (expansion != null) expansion.mixes.show(owner);
        else toast(owner, "合集续看暂未接入当前抖音进程");
    }

    private void showMenu(View root, Object holder, Object aweme) {
        dismissDialog();
        Activity owner = activity(root.getContext());
        if (owner == null || owner != resumed.get()) {
            toast(root.getContext(), "当前页面暂不可打开快捷菜单");
            return;
        }
        java.util.List<String> actions = new java.util.ArrayList<>();
        java.util.List<String> availableLabels = new java.util.ArrayList<>();
        String aid = readAid(aweme);
        boolean modern = HostAdaptation.is413Or417();
        SavedPlaces.Place place = modern ? SavedPlaces.from(aweme, aid) : null;
        WorkSource source = modern ? WorkSource.selected(holder, aweme, aid) : null;
        boolean album = photoAlbum(aweme);
        MixEpisode mix = expansion != null && modern && !album ? MixEpisode.from(aweme, aid) : null;
        String account = place != null || source != null || album || mix != null ? PlaybackBookmarks.account() : "";
        long accountEpoch = FollowListSnapshot.current().accountEpoch;
        if (place != null) {
            actions.add("save_place");
            availableLabels.add("加入想去清单");
        }
        if (source != null) {
            actions.add("source_work");
            availableLabels.add(source.label());
        }
        PhotoPageAccess.Page page = album ? PhotoPageAccess.read(holder, aweme) : null;
        for (int i = 0; i < QUICK_MENU_ACTIONS.length; i++) {
            String action = QUICK_MENU_ACTIONS[i];
            if (supportsFeedAction(HostAdaptation.currentProfile(), action)) {
                actions.add(action);
                availableLabels.add(album && "bookmark_add".equals(action) ? "记住这张" : QUICK_MENU_LABELS[i]);
            }
        }
        if (mix != null) {
            actions.add("mix_manage");
            availableLabels.add("合集续看");
        }
        String[] labels = availableLabels.toArray(new String[0]);
        long selection = commentSelectionEpoch;
        java.util.function.BooleanSupplier current = () -> selection == commentSelectionEpoch
                && owner == resumed.get() && sameWork(holder, root, aid)
                && account.equals(PlaybackBookmarks.account())
                && accountEpoch == FollowListSnapshot.current().accountEpoch;
        AnalyticsActionCapture visit = AnalyticsActionCapture.capture(owner, aid == null ? null : aweme);
        AlertDialog menu = new MiuixDialogBuilder(owner, true).setTitle("快捷菜单")
                .setItems(labels, (dialog, index) -> {
                    if (index >= 0 && index < labels.length) {
                        String action = actions.get(index);
                        if ("save_place".equals(action) || "source_work".equals(action) || "mix_manage".equals(action)
                                || album && "bookmark_add".equals(action)) {
                            if (dialog != actionDialog || !actionDialog.isShowing() || !current.getAsBoolean()) {
                                toast(owner, "作品或账号已切换，请重新打开菜单");
                                return;
                            }
                            Object selected = HostTargets.invoke(holder, "getAweme");
                            if ("bookmark_add".equals(action)) {
                                if (page == null || !page.equals(PhotoPageAccess.read(holder, selected))) {
                                    toast(owner, "图片位置已变化或尚未确认，请重新选择");
                                    return;
                                }
                                dispatch(action, holder, root);
                            } else if ("mix_manage".equals(action)) {
                                if (expansion != null && mix != null && mix.equals(MixEpisode.from(selected, aid)))
                                    expansion.mixes.manage(owner, mix);
                                else toast(owner, "合集已变化，请重新打开菜单");
                            } else if (place != null && "save_place".equals(action)) {
                                if (!place.equals(SavedPlaces.from(selected, aid))) {
                                    toast(owner, "地点已变化，请重新打开菜单");
                                    return;
                                }
                                SavedPlaces.confirm(owner, place, () -> current.getAsBoolean()
                                        && place.equals(SavedPlaces.from(HostTargets.invoke(holder, "getAweme"), aid)));
                            } else if (source != null && source.equals(WorkSource.selected(holder, selected, aid))) {
                                cancelJump();
                                try { PlaybackBookmarks.route(owner, source.aid()); }
                                catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
                                    toast(owner, "暂时无法打开来源作品");
                                }
                            } else toast(owner, "来源已变化，请重新打开菜单");
                            return;
                        }
                        if ("save_media".equals(action) || "copy_text".equals(action)) {
                            if (dialog != actionDialog || !actionDialog.isShowing() || selection != commentSelectionEpoch
                                    || !matchesMenuWork(holder, aweme, aid)) return;
                            dispatch(action, holder, root, visit);
                        } else dispatch(action, holder, root);
                    }
                })
                .setNegativeButton("取消", null).create();
        presentActionDialog(owner, menu);
        com.douai.module.analytics.LocalAnalytics.feature("gesture_menu", "快捷菜单打开");
    }

    private boolean matchesMenuWork(Object holder, Object originalWork, String originalAid) {
        try {
            Object current = awemeAccessor.invoke(holder);
            String aid = readAid(current);
            return originalAid == null ? current == originalWork && aid == null : originalAid.equals(aid);
        } catch (ReflectiveOperationException | RuntimeException unavailable) { return false; }
    }

    private void showModelPicker(View root) {
        Activity owner = activeOwner(root);
        if (owner == null) return;
        HostSettingsStore store = new HostSettingsStore(application);
        AlertDialog picker = GestureQuickModelDialog.create(owner, store,
                () -> openModuleSettings(owner));
        presentActionDialog(owner, picker);
    }

    private void openModuleSettings(View root) {
        openModuleSettings(activeOwner(root));
    }

    private void openModuleSettings(Activity owner) {
        if (owner == null) return;
        dismissDialog();
        Consumer<Activity> launcher = moduleSettingsLauncher;
        if (launcher == null) {
            toast(owner, "模块设置入口暂不可用");
            return;
        }
        launcher.accept(owner);
    }

    private void showQuickFeatures(View root) {
        Activity owner = activeOwner(root);
        if (owner == null) return;
        HostSettingsStore store = new HostSettingsStore(application);
        AlertDialog dialog = GestureQuickFeaturesDialog.create(owner, store,
                () -> showVoicePicker(owner, store),
                message -> toast(owner, message));
        presentActionDialog(owner, dialog);
    }

    private void showVoicePicker(Activity owner, HostSettingsStore store) {
        if (owner == null || owner != resumed.get() || owner.isFinishing() || owner.isDestroyed()) return;
        AlertDialog picker = GestureQuickVoiceDialog.create(owner, store,
                () -> openModuleSettings(owner), dialog -> presentActionDialog(owner, dialog));
        presentActionDialog(owner, picker);
    }

    private Activity activeOwner(View root) {
        Activity owner = activity(root == null ? null : root.getContext());
        if (owner == null || owner != resumed.get() || owner.isFinishing() || owner.isDestroyed()) {
            if (root != null) toast(root.getContext(), "当前页面暂不可打开快捷菜单");
            return null;
        }
        return owner;
    }

    private void presentActionDialog(Activity owner, AlertDialog dialog) {
        dismissDialog();
        actionDialog = dialog;
        dialog.setOwnerActivity(owner);
        try {
            dialog.show();
            HostDialogBounds.install(owner, dialog, true);
        } catch (RuntimeException | LinkageError failure) {
            actionDialog = null;
            dialog.dismiss();
            safeLog("Could not show gesture action dialog: " + failure.getClass().getSimpleName());
            toast(owner, "快捷菜单打开失败");
        }
    }

    private void showViewFinder(View root, Object holder) throws ReflectiveOperationException {
        dismissDialog();
        dismissToolbar();
        Activity owner = activity(root.getContext());
        if (owner == null || owner != resumed.get()) {
            toast(root.getContext(), "当前页面暂不可查找视图");
            return;
        }
        String aid = readAid(awemeAccessor.invoke(holder));
        FinderGesture gesture = pendingFinderGesture;
        boolean pausedOnDown = gesture != null && gesture.pausedOnDown && "view_finder".equals(gesture.action)
                && gesture.holder == holder && java.util.Objects.equals(gesture.aid, aid);
        dismissViewFinder();
        Object player = null;
        boolean paused = pausedOnDown;
        if (playerAccessor != null) {
            Object feedPanel = panel(holder);
            if (feedPanel != null && playerAccessor.getDeclaringClass().isInstance(feedPanel)) {
                player = playerAccessor.invoke(feedPanel);
                if (player != null && isPlaying != null && isPlaying.getDeclaringClass().isInstance(player)) {
                    paused = paused || !((Boolean) isPlaying.invoke(player));
                }
            }
        }
        try {
            Boolean hostPaused = aid == null ? null : pausedState.apply(aid);
            paused = paused || Boolean.TRUE.equals(hostPaused);
        } catch (RuntimeException failure) {
            safeLog("Could not read current paused state: " + failure.getMessage());
        }
        pauseGuardPlayer = new WeakReference<>(paused ? player : null);
        pauseGuardAid = paused ? aid : null;
        if (paused) ensureFinderPauseGuard(player);
        pauseGuardActive = paused;
        boolean restoredPause = false;
        if (paused && player != null && managerPause != null && isPlaying != null
                && Boolean.TRUE.equals(isPlaying.invoke(player))) {
            managerPause.invoke(player);
            if (showPlayControl != null) showPlayControl.invoke(panel(holder));
            restoredPause = true;
            safeLog("View finder restored the pre-touch paused state");
        }
        safeLog("View finder launch state: paused=" + paused + ", player="
                + (player == null ? "unavailable" : player.getClass().getName()));
        if (restoredPause) {
            finderOpening = true;
            long epoch = finderLaunchEpoch;
            Object expectedPlayer = player;
            root.postDelayed(() -> root.postOnAnimation(() -> root.postOnAnimation(() -> {
                if (closed || epoch != finderLaunchEpoch) return;
                if (holder != selectedHolder.get() || !java.util.Objects.equals(aid, currentAid())
                        || expectedPlayer != currentPlayer() || root != activeRoot() || owner != resumed.get()) {
                    dismissViewFinder();
                    return;
                }
                attachViewFinder(owner, root);
            })), 120);
        } else attachViewFinder(owner, root);
    }

    private void attachViewFinder(Activity owner, View root) {
        finderOpening = false;
        ViewFinderOverlay.Listener listener = new ViewFinderOverlay.Listener() {
            @Override public boolean onConfirm(CustomViewLocator locator) {
                return persistCustomView(locator);
            }
            @Override public List<CustomViewLocator> existingCustomViews() {
                try {
                    return ComponentHideSettings.readFrom(new HostSettingsStore(application)).customViews;
                } catch (RuntimeException failure) {
                    safeLog("Could not read custom component rules: " + failure.getMessage());
                    return Collections.emptyList();
                }
            }
            @Override public void onDismiss() {
                pauseGuardActive = false;
                pauseGuardPlayer.clear();
                pauseGuardAid = null;
            }
        };
        viewFinder = ViewFinderOverlay.show(owner, owner.getWindow().getDecorView(), root, listener);
        if (viewFinder == null) {
            pauseGuardActive = false;
            pauseGuardPlayer.clear();
            pauseGuardAid = null;
            toast(root.getContext(), "视图查找器打开失败");
        }
        else {
            com.douai.module.analytics.LocalAnalytics.feature("view_finder", "视图查找器打开");
            safeLog("View finder opened: " + viewFinder.diagnosticSummary());
        }
    }

    private boolean persistCustomView(CustomViewLocator locator) {
        try {
            HostSettingsStore store = new HostSettingsStore(application);
            ComponentHideSettings.initialize(store);
            List<CustomViewLocator> existing = ComponentHideSettings.readFrom(store).customViews;
            ArrayList<CustomViewLocator> updated = new ArrayList<>(existing);
            for (CustomViewLocator item : existing) {
                if (item.identityKey().equals(locator.identityKey())) {
                    return application.getSharedPreferences(SettingsRepository.PREFERENCES_NAME,
                            Context.MODE_PRIVATE).edit().putBoolean(ComponentHideSettings.ENABLED, true).commit();
                }
            }
            if (updated.size() >= 128) return false;
            updated.add(locator);
            boolean saved = application.getSharedPreferences(SettingsRepository.PREFERENCES_NAME,
                    Context.MODE_PRIVATE).edit()
                    .putString(CustomViewLocator.SETTINGS_KEY, CustomViewLocator.serialize(updated))
                    .putBoolean(ComponentHideSettings.ENABLED, true).commit();
            if (!saved) return false;
            safeLog("Custom view hide saved: " + locator.label + "; class=" + locator.viewClassName);
            return true;
        } catch (RuntimeException failure) {
            safeLog("Could not save custom view hide: " + failure.getMessage());
            return false;
        }
    }

    private void dismissViewFinder() {
        finderLaunchEpoch++;
        finderOpening = false;
        ViewFinderOverlay current = viewFinder;
        viewFinder = null;
        pauseGuardActive = false;
        pauseGuardPlayer.clear();
        pauseGuardAid = null;
        releaseFinderGesture(false);
        if (current != null) current.close();
    }

    private void copyText(Context context, Object aweme, AnalyticsActionCapture menuVisit) {
        Object value = DownloadActionHook.jsonValue(aweme, "desc");
        if (!(value instanceof String) || ((String) value).isEmpty()) {
            toast(context, "当前视频没有文案"); return;
        }
        ClipboardManager clipboard = (ClipboardManager) context.getSystemService(Context.CLIPBOARD_SERVICE);
        if (clipboard == null) { toast(context, "剪贴板不可用"); return; }
        clipboard.setPrimaryClip(ClipData.newPlainText("抖音文案", (String) value));
        recordGestureAction(menuVisit, aweme, "copy_text", "复制作品文案", "success");
        toast(context, "文案已复制");
    }

    private void saveMedia(View root, Object holder, Object aweme, AnalyticsActionCapture menuVisit) {
        Context context = root.getContext();
        recordGestureAction(menuVisit, aweme, "save_media", "手势保存媒体入口", "entry");
        LocalOptions current = options == null ? new LocalOptions(Collections.emptyMap()) : options;
        if (new com.douai.module.config.ThirdPartyDownloadSettings(current).thirdParty) {
            String expectedAid = readAid(aweme);
            dismissDialog();
            thirdPartyDownloadDialog = ThirdPartyDownload.startOwned(context, aweme, current, this::safeLog,
                    () -> !closed && holder == selectedHolder.get() && root == activeRoot()
                            && java.util.Objects.equals(expectedAid, currentAid()));
            return;
        }
        dismissDialog();
        if (current.officialDownloadDirect()) {
            saveDefaultOfficialMedia(context, aweme, current);
            return;
        }
        String expectedAid = readAid(aweme);
        downloadDialog = new OfficialDownloadDialog(context, aweme, current, this::safeLog,
                () -> !closed && holder == selectedHolder.get() && root == activeRoot()
                        && java.util.Objects.equals(expectedAid, currentAid()));
        downloadDialog.show();
    }

    private void recordGestureAction(AnalyticsActionCapture menuVisit, Object aweme, String key, String label, String stage) {
        if (menuVisit == null) com.douai.module.analytics.LocalAnalytics.action(readAid(aweme), key, label, "manual", stage);
        else menuVisit.menuAction(key, label, stage);
    }

    private void saveDefaultOfficialMedia(Context context, Object aweme, LocalOptions current) {
        if (current.downloadSaveTree().isEmpty() && Build.VERSION.SDK_INT < 29
                && context.checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE)
                != PackageManager.PERMISSION_GRANTED) {
            toast(context, "请先授予抖音存储权限");
            return;
        }
        List<DownloadActionHook.MediaAsset> assets = DownloadActionHook.mediaAssets(aweme,
                current.enabled("remove_watermark", true), current);
        if (assets.isEmpty()) { toast(context, "当前作品没有可保存的媒体地址"); return; }
        String workId = readAid(aweme);
        com.douai.module.analytics.LocalAnalytics.action(workId, "download_request", "下载任务请求", "manual", "request");
        int accepted = 0;
        for (DownloadActionHook.MediaAsset asset : assets) {
            boolean queued = asset.image
                    ? MediaStoreDownloader.downloadImage(context, asset.url, asset.name,
                            current.downloadSaveTree(), this::safeLog)
                    : MediaStoreDownloader.download(context, asset.url, asset.name, false,
                            current.downloadSaveTree(), this::safeLog);
            if (queued) accepted++;
        }
        safeLog("Official direct download queued: " + accepted + "/" + assets.size());
        if (accepted > 0) com.douai.module.analytics.LocalAnalytics.action(workId, "download_queued", "下载任务已加入", "manual", "accepted");
        if (accepted < assets.size()) toast(context, "部分媒体未加入下载，请检查下载任务");
    }

    @SuppressLint("ResourceType")
    private boolean openComments(View root, String workId) {
        View container = HostResourceCatalog.findVerifiedView(root, 2131371414);
        if (container == null) container = HostResourceCatalog.findVerifiedView(root, 2131371299);
        List<View> candidates = new ArrayList<>();
        collectClicks(container, candidates);
        if (candidates.size() != 1) { toast(root.getContext(), "评论入口未唯一定位"); return false; }
        if (candidates.get(0).performClick()) {
            com.douai.module.analytics.LocalAnalytics.action(workId, "open_comments", "快捷打开评论", "manual", "request");
            return true;
        }
        return false;
    }

    private static void collectClicks(View view, List<View> candidates) {
        if (view == null || !view.isEnabled()) return;
        if (view.isClickable()) { candidates.add(view); return; }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) collectClicks(group.getChildAt(i), candidates);
        }
    }

    private void applyConfiguredSpeed(View root, Object holder, DouAiLog.Operation operation) throws ReflectiveOperationException {
        if (playerAccessor == null || speedHolderAccessor == null || setSpeed == null || getSpeed == null) {
            operation.finish(DouAiLog.Outcome.SKIPPED, "speed_contract_unavailable", "setter_invoked=false");
            toast(root.getContext(), "倍速入口未适配"); return;
        }
        syncModuleOnlySpeedMode();
        Object panel = panel(holder);
        if (panel == null || !playerAccessor.getDeclaringClass().isInstance(panel)
                || speedHolderAccessor.invoke(panel) != holder) {
            operation.finish(DouAiLog.Outcome.SKIPPED, "player_panel_unavailable", "setter_invoked=false");
            toast(root.getContext(), "当前播放器不可用"); return;
        }
        Object player = playerAccessor.invoke(panel);
        if (player == null) {
            operation.finish(DouAiLog.Outcome.SKIPPED, "player_unavailable", "setter_invoked=false");
            toast(root.getContext(), "当前播放器不可用"); return;
        }
        if (!setSpeed.getDeclaringClass().isInstance(player) || !getSpeed.getDeclaringClass().isInstance(player)) {
            operation.finish(DouAiLog.Outcome.SKIPPED, "player_type_mismatch", "setter_invoked=false");
            safeLog("Gesture speed rejected player type=" + player.getClass().getName());
            toast(root.getContext(), "当前播放器未适配"); return;
        }
        dismissDialog();
        float currentSpeed = readCurrentSpeed(player);
        if (closed || holder != selectedHolder.get() || root != activeRoot()
                || panel(holder) != panel || speedHolderAccessor.invoke(panel) != holder
                || playerAccessor.invoke(panel) != player) {
            operation.finish(DouAiLog.Outcome.CANCELLED, "selection_changed", "setter_invoked=false");
            return;
        }

        Object aweme = awemeAccessor.invoke(holder);
        String aid = readAid(aweme);
        LocalOptions current = options == null ? new LocalOptions(Collections.emptyMap()) : options;
        boolean enable = !manualSpeedEnabled;
        float requested = enable ? PlaybackBehaviorHooks.playbackSpeed(current) : 1f;
        submitPersistentSpeed(root, holder, player, aid, currentSpeed, requested, operation, true);
    }

    private void authorRulesChanged(){if(closed)return;if(!explicitManualSpeed&&authorSpeedEnabled())speedTargetInvalidated=true;applyPersistentSpeed();}

    public boolean authorSpeedBindingsReady() {
        HostAdaptation.Profile profile = HostAdaptation.currentProfile();
        return !closed && AuthorSpeedRules.supports(profile) && playerAccessor != null
                && speedReader != null && setSpeed != null && (!HostAdaptation.is413Or417(profile) || positions != null);
    }

    private boolean authorSpeedEnabled() {
        return options != null && options.enabled("author_speed_enabled") && authorSpeedBindingsReady();
    }

    int getAuthorSpeedWatchRuns() { return authorSpeedWatchRuns; }

    private void setAuthorSpeedWatching(boolean needed) {
        if (authorSpeedWatchPosted == needed) return;
        authorSpeedWatchPosted = needed;
        if (needed) main.postDelayed(authorSpeedWatch, 500);
        else main.removeCallbacks(authorSpeedWatch);
    }

    private void applyPersistentSpeed() {
        syncModuleOnlySpeedMode();
        if (closed || submittingSpeed) return;
        boolean automatic = authorSpeedEnabled() && !explicitManualSpeed;
        awaitingAuthorSpeedRoot = false;
        if (!automatic) setAuthorSpeedWatching(false);
        if ((!automatic && speedOverride == null) || playerAccessor == null || speedReader == null || setSpeed == null) return;
        Object holder = selectedHolder.get();
        View root = activeRoot();
        if (holder == null || root == null) {
            awaitingAuthorSpeedRoot = automatic && holder != null;
            setAuthorSpeedWatching(false);
            return;
        }
        try {
            Object currentPanel = panel(holder);
            if (currentPanel == null || speedHolderAccessor.invoke(currentPanel) != holder) {
                setAuthorSpeedWatching(false);
                return;
            }
            Object work = awemeAccessor.invoke(holder);
            String aid = readAid(work);
            String account=PlaybackBookmarks.account();
            Object author=HostTargets.invoke(work,"getAuthorUid");
            Float authorTarget=authorSpeedEnabled()?AuthorSpeedRules.findSpeed(account,author instanceof String?(String)author:""):null;
            Float target=AuthorSpeedRuleStore.choose(explicitManualSpeed?(manualSpeedEnabled?PlaybackBehaviorHooks.playbackSpeed(options):1f):null,
                    authorTarget,options!=null&&options.enabled("auto_speed")?PlaybackBehaviorHooks.playbackSpeed(options):null,
                    options!=null&&options.moduleOnlySpeedControl());
            // The player can be replaced without a new selection event.
            setAuthorSpeedWatching(automatic && target != null && aid != null);
            Object player = playerAccessor.invoke(currentPanel);
            if (player == null || !setSpeed.getDeclaringClass().isInstance(player)) return;
            if (automatic && HostAdaptation.is413Or417()) {
                PlaybackPositionAccess.Snapshot current = playbackSnapshot(holder, root);
                if (current == null || current.player != player || !current.aid.equals(aid)) return;
            }
            if(target==null){if(!explicitManualSpeed&&speedOverride!=null)restoreOwnedSpeed();return;}
            float requested=target;
            boolean same=sameManualTarget(holder,aid,player)&&java.util.Objects.equals(speedAccount,account)&&sameSpeed(appliedSpeed,requested);
            if(!explicitManualSpeed&&same&&!speedTargetInvalidated){
                try{if(sameSpeed(speedReader.readEffective(player),requested))return;}catch(ReflectiveOperationException|RuntimeException ignored){}
                if(speedReadback!=null)return;
            }
            float baseline = readCurrentSpeed(player);
            if(speedOverride==null && retiredAutomaticPlayer.get()==player){
                float effective=Float.NaN;
                try{effective=speedReader.readEffective(player);}catch(ReflectiveOperationException|RuntimeException ignored){}
                baseline=!validSpeed(effective)||sameSpeed(effective,retiredAutomaticTarget)
                        ||sameSpeed(effective,retiredAutomaticBaseline)?retiredAutomaticBaseline:effective;
            }
            retiredAutomaticPlayer.clear();
            if((authorSpeedEnabled()||speedTargetInvalidated)&&!explicitManualSpeed&&(!same||speedTargetInvalidated)&&speedOverride!=null){
                if(ownedSpeedPlayer.get()==player){
                    baseline=speedOverride.restorationSpeed(player,originalSpeed);
                    cancelSpeedReadback();speedOverride.close();speedOverride=null;
                    ownedSpeedPlayer.clear();manualSpeedHolder.clear();manualSpeedAid=null;
                    speedReadbackConfirmed=false;exclusiveSpeedSession=false;
                }else restoreOwnedSpeed();
            }
            speedTargetInvalidated=false;
            speedAccount=account;
            // A holder or manager can be reused. Re-submit on its selection/resume even
            // if its identity is unchanged; the host may have reset its engine to 1x.
            DouAiLog.Operation operation = DouAiLog.begin("gesture", "inherit_speed_choice");
            submitPersistentSpeed(root, holder, player, aid, baseline, requested, operation, false);
        } catch (ReflectiveOperationException | RuntimeException failure) {
            safeLog("Could not inherit gesture speed: " + failure.getClass().getSimpleName());
        }
    }

    private void syncModuleOnlySpeedMode() {
        if (closed) return;
        boolean moduleOnly = options != null && options.moduleOnlySpeedControl();
        if (!moduleOnly) {
            if (exclusiveSpeedSession) {
                if(authorSpeedEnabled()){exclusiveSpeedSession=false;speedTargetInvalidated=true;}
                else restoreOwnedSpeed();
            }
            return;
        }
        if (exclusiveSpeedSession || authorSpeedEnabled() || playerAccessor == null || speedReader == null || setSpeed == null) return;
        cancelSpeedReadback();
        if (speedOverride == null) speedOverride = new GestureSpeedOverride();
        // Keep a previous manual session alive so its queued SDK requests also
        // adopt 1x. Do not queue a native-baseline restoration during takeover.
        try { speedOverride.apply(1f, () -> { }); }
        catch (ReflectiveOperationException | RuntimeException failure) {
            safeLog("Could not initialize module speed control: " + failure.getClass().getSimpleName());
            return;
        }
        manualSpeedEnabled = false;
        explicitManualSpeed = false;
        manualSpeedHolder.clear();
        manualSpeedAid = null;
        speedReadbackConfirmed = false;
        speedOverride.registerGlobal();
        exclusiveSpeedSession = true;
    }

    private void submitPersistentSpeed(View root, Object holder, Object player, String aid,
                                       float currentSpeed, float requested, DouAiLog.Operation operation,
                                       boolean announce) {
        com.douai.module.analytics.LocalAnalytics.FlowOperation speedFlow = com.douai.module.analytics.LocalAnalytics.get(root.getContext()).beginOperation(aid, "speed");
        if (speedFlow != null) speedFlow.stage(announce ? (sameSpeed(requested,1f) ? "restore" : "manual_select") : "inherited");
        if(announce && authorSpeedEnabled() && !explicitManualSpeed && speedOverride!=null){
            currentSpeed=speedOverride.restorationSpeed(player,currentSpeed);
            speedOverride.close();speedOverride=null;
        }
        boolean newSession = speedOverride == null;
        if (newSession) speedOverride = new GestureSpeedOverride(authorSpeedEnabled()&&!explicitManualSpeed&&!announce);
        if (ownedSpeedPlayer.get() != player || !sameManualTarget(holder, aid, player)) {
            originalSpeed = speedOverride.restorationSpeed(player, validSpeed(currentSpeed) ? currentSpeed : 1f);
        } else if (validSpeed(currentSpeed) && !sameSpeed(currentSpeed, appliedSpeed)
                && (speedReadbackConfirmed || !sameSpeed(currentSpeed, originalSpeed))) {
            originalSpeed = currentSpeed;
            speedOverride.updateOriginal(player, currentSpeed);
        }
        speedOverride.rememberOriginal(player, originalSpeed);
        cancelSpeedReadback();
        speedOperation = operation;
        ownedSpeedPlayer = new WeakReference<>(player);
        appliedSpeed = requested;
        speedReadbackConfirmed = false;
        boolean previousEnabled = manualSpeedEnabled;
        boolean previousManual=explicitManualSpeed;
        if (announce) { manualSpeedEnabled = !manualSpeedEnabled; explicitManualSpeed=true; }
        speedAccount=PlaybackBookmarks.account();
        submittingSpeed = true;
        try {
            if(explicitManualSpeed || !authorSpeedEnabled()) speedOverride.registerGlobal();
            else speedOverride.unregisterGlobal();
            speedOverride.apply(requested, () -> setSpeed.invoke(player, requested));
            if (speedFlow != null) speedFlow.stage("requested");
            if (announce) {
                com.douai.module.analytics.LocalAnalytics.action(aid, "gesture_speed", "手势切换倍速", "manual", "request");
            }
            manualSpeedHolder = new WeakReference<>(holder);
            manualSpeedAid = aid;
            safeLog("Gesture speed submitted=" + requested + "; player=" + player.getClass().getName());
            operation.stage("speed_submitted", "requested=" + requested + ";readback_pending=true");
            scheduleSpeedReadback(holder, root, player, requested, speedRevision, 0, null, operation, speedFlow);
            if (announce) toast(root.getContext(), manualSpeedEnabled ? "倍速锁定目标：" + speedLabel(requested) + "x"
                    : "已选择正常播放：1x");
        } catch (ReflectiveOperationException | RuntimeException failure) {
            operation.error("speed_submit", failure);
            operation.finish(DouAiLog.Outcome.FAILED, "setter_failed", "restoration_attempted=true");
            speedOperation = null;
            manualSpeedEnabled = previousEnabled;
            explicitManualSpeed=previousManual;
            if (newSession) restoreOwnedSpeed();
            safeLog("Gesture speed failed: " + failure.getMessage());
            if (announce) toast(root.getContext(), "倍速设置失败");
        } finally {
            submittingSpeed = false;
            if (announce && explicitManualSpeed) setAuthorSpeedWatching(false);
        }
    }

    private float readCurrentSpeed(Object player) {
        try {
            return speedReader.read(player);
        } catch (ReflectiveOperationException | RuntimeException failure) {
            safeLog("Gesture speed baseline unavailable: " + failure.getMessage());
            return Float.NaN;
        }
    }

    private String readAid(Object aweme) {
        if (aweme == null) return null;
        try {
            Object value = aweme.getClass().getMethod("getAid").invoke(aweme);
            if (value instanceof String && !((String) value).isEmpty()) return (String) value;
        } catch (ReflectiveOperationException | RuntimeException ignored) { }
        return null;
    }

    private boolean sameManualTarget(Object holder, String aid, Object player) {
        return manualSpeedHolder.get() == holder && ownedSpeedPlayer.get() == player
                && java.util.Objects.equals(manualSpeedAid, aid);
    }

    private static boolean validSpeed(float value) {
        // Match the supported playback range. A host metric such as 30 fps must never
        // become an owned speed baseline and then be written back on pause/close.
        return Float.isFinite(value) && value >= 0.25f && value <= 4f;
    }

    private static String speedLabel(float value) {
        return new java.math.BigDecimal(Float.toString(value)).stripTrailingZeros().toPlainString();
    }

    private DouAiLog.Operation speedOperation;

    private void scheduleSpeedReadback(Object holder, View root, Object player,
                                       float requested, long revision, int attempt, WeakReference<Object> expectedMedia,
                                       DouAiLog.Operation operation, com.douai.module.analytics.LocalAnalytics.FlowOperation speedFlow) {
        WeakReference<Object> expectedHolder = new WeakReference<>(holder);
        WeakReference<View> expectedRoot = new WeakReference<>(root);
        WeakReference<Object> expectedPlayer = new WeakReference<>(player);
        String expectedAccount=speedAccount;
        String expectedAid=manualSpeedAid;
        speedReadback = operation.wrap(() -> {
            operation.attempt(attempt + 1);
            speedReadback = null;
            Object currentHolder = expectedHolder.get();
            View currentRoot = expectedRoot.get();
            Object currentPlayer = expectedPlayer.get();
            if (closed || !java.util.Objects.equals(expectedAccount,PlaybackBookmarks.account())
                    || !java.util.Objects.equals(expectedAid,currentAid()) || revision != speedRevision || currentHolder == null || currentRoot == null
                    || currentPlayer == null || selectedHolder.get() != currentHolder
                    || activeRoot() != currentRoot || ownedSpeedPlayer.get() != currentPlayer) {
                operation.finish(DouAiLog.Outcome.CANCELLED, "readback_target_changed", "requested=" + requested);
                if (speedOperation == operation) speedOperation = null;
                return;
            }
            WeakReference<Object> mediaSession = expectedMedia;
            try {
                Object currentPanel = panel(currentHolder);
                if (currentPanel == null || speedHolderAccessor.invoke(currentPanel) != currentHolder
                        || playerAccessor.invoke(currentPanel) != currentPlayer) {
                    operation.finish(DouAiLog.Outcome.CANCELLED, "readback_panel_changed", "requested=" + requested);
                    if (speedOperation == operation) speedOperation = null;
                    return;
                }
                // A reused manager may still expose the preceding item's engine at selection time.
                Object media = speedMedia == null ? null : speedMedia.invoke(currentPlayer);
                boolean bound = speedMedia == null || PlaybackPositionAccess.matchesMedia(media, expectedAid);
                if (mediaSession != null && (!bound || mediaSession.get() != media)) {
                    operation.finish(DouAiLog.Outcome.CANCELLED, "readback_media_changed", "requested=" + requested);
                    if (speedOperation == operation) speedOperation = null;
                    return;
                }
                if (bound && media != null && mediaSession == null) mediaSession = new WeakReference<>(media);
                float reported = !bound ? Float.NaN : HostAdaptation.is413Or417()
                        ? speedReader.readEffectiveOrPending(currentPlayer) : speedReader.readEffective(currentPlayer);
                if (revision != speedRevision || ownedSpeedPlayer.get() != currentPlayer
                        || (bound && speedMedia != null && speedMedia.invoke(currentPlayer) != media)) {
                    operation.finish(DouAiLog.Outcome.CANCELLED, "readback_revision_changed", "requested=" + requested);
                    if (speedOperation == operation) speedOperation = null;
                    return;
                }
                if (sameSpeed(reported, requested)) {
                    speedReadbackConfirmed = true;
                    if (speedFlow != null) speedFlow.stage("readback");
                    operation.finish(DouAiLog.Outcome.SUCCESS, "speed_getter_readback",
                            "requested=" + requested + ";reported=" + reported + ";result_scope=effective_engine_speed;later_playback=unobserved");
                    if (speedOperation == operation) speedOperation = null;
                    safeLog("Gesture speed readback confirmed: requested=" + requested + "; reported=" + reported);
                    return;
                }
                boolean awaitingSample = Float.isNaN(reported);
                // 41.7 populates the effective command from an asynchronous speed-change callback.
                if (attempt >= (speedMedia != null && awaitingSample ? 5 : 2)) {
                    operation.finish(DouAiLog.Outcome.UNCONFIRMED,
                            awaitingSample ? "readback_unavailable" : "readback_mismatch",
                            "requested=" + requested + ";reported=" + (awaitingSample ? "pending" : reported)
                                    + ";attempts=" + (attempt + 1) + ";engine_sample_pending=" + (bound && awaitingSample)
                                    + (bound ? "" : ";media_target_pending=true"));
                    if (speedOperation == operation) speedOperation = null;
                    safeLog("Gesture speed readback unconfirmed: requested=" + requested + "; reported="
                            + (awaitingSample ? "pending" : reported) + "; setter completed, playback may update asynchronously");
                    return;
                }
            } catch (ReflectiveOperationException | RuntimeException failure) {
                operation.error("speed_readback", failure);
                if (attempt >= 2) {
                    operation.finish(DouAiLog.Outcome.UNCONFIRMED, "readback_unavailable",
                            "setter_returned=true;attempts=" + (attempt + 1));
                    if (speedOperation == operation) speedOperation = null;
                    safeLog("Gesture speed readback unavailable: " + failure.getMessage());
                    return;
                }
            }
            if (revision == speedRevision) scheduleSpeedReadback(currentHolder, currentRoot, currentPlayer,
                    requested, revision, attempt + 1, mediaSession, operation, speedFlow);
        });
        main.postDelayed(speedReadback, attempt == 0 ? 150L : attempt == 1 ? 350L : 250L * attempt);
    }

    private void cancelSpeedReadback() {
        DouAiLog.Operation operation = speedOperation;
        speedOperation = null;
        if (operation != null) operation.finish(DouAiLog.Outcome.CANCELLED, "speed_readback_replaced_or_closed", "pending_callback_removed=true");
        speedRevision++;
        if (speedReadback != null) main.removeCallbacks(speedReadback);
        speedReadback = null;
    }

    private static boolean sameSpeed(float first, float second) {
        return Float.isFinite(first) && Float.isFinite(second) && Math.abs(first - second) <= 0.001f;
    }

    private void refreshToolbar() {
        dismissToolbar();
        View root = activeRoot();
        LocalOptions current = options;
        if (root == null || current == null || !current.enabled("toolbar_enabled")
                || !supports("toolbar_enabled")) return;
        LinearLayout bar = new LinearLayout(root.getContext());
        bar.setOrientation(LinearLayout.VERTICAL);
        bar.setBackgroundColor(0xDD202124);
        int size = dp(root, 40);
        int[] icons = { android.R.drawable.ic_menu_edit, android.R.drawable.ic_menu_save,
                android.R.drawable.ic_menu_send, android.R.drawable.ic_menu_view,
                android.R.drawable.ic_media_ff, android.R.drawable.ic_menu_search };
        WeakReference<Object> holder = new WeakReference<>(selectedHolder.get());
        for (int index = 0; index < icons.length; index++) {
            final String action = ACTION_IDS[index + 2];
            ImageButton button = new ImageButton(root.getContext());
            button.setImageResource(icons[index]);
            button.setContentDescription(ACTION_LABELS[index + 2]);
            button.setTooltipText(ACTION_LABELS[index + 2]);
            button.setBackgroundColor(android.graphics.Color.TRANSPARENT);
            button.setOnClickListener(view -> dispatch(action, holder.get(), root));
            bar.addView(button, new LinearLayout.LayoutParams(size, size));
        }
        toolbar = new PopupWindow(bar, size, size * icons.length, false);
        toolbar.setOutsideTouchable(false);
        toolbar.setClippingEnabled(true);
        try { toolbar.showAtLocation(root, Gravity.END | Gravity.CENTER_VERTICAL, dp(root, 12), 0); }
        catch (RuntimeException failure) {
            dismissToolbar();
            groups.get("toolbar_enabled").fail(failure);
        }
    }

    private static int dp(View view, int value) {
        return Math.round(view.getResources().getDisplayMetrics().density * value);
    }

    private void restoreOwnedSpeed() {
        cancelSpeedReadback();
        exclusiveSpeedSession = false;
        speedTargetInvalidated = false;
        manualSpeedEnabled = false;
        explicitManualSpeed = false;
        manualSpeedHolder.clear();
        manualSpeedAid = null;
        Object player = ownedSpeedPlayer.get();
        ownedSpeedPlayer.clear();
        GestureSpeedOverride override = speedOverride;
        speedOverride = null;
        try {
            if (player == null || getSpeed == null || setSpeed == null) return;
            float actual = readCurrentSpeed(player);
            // A lagging getter may still report the baseline while the last setter is queued.
            if (sameSpeed(actual, appliedSpeed)
                    || (!speedReadbackConfirmed && (sameSpeed(actual, originalSpeed) || !validSpeed(actual)))) {
                float baseline = override == null ? originalSpeed : override.restorationSpeed(player, originalSpeed);
                float restored = validSpeed(baseline) ? baseline : 1f;
                if(override!=null && override.replaceableRestoration()){retiredAutomaticPlayer=new WeakReference<>(player);retiredAutomaticBaseline=restored;retiredAutomaticTarget=appliedSpeed;}
                if (override == null) setSpeed.invoke(player, restored);
                else override.restore(() -> setSpeed.invoke(player, restored));
                safeLog("Gesture speed restored=" + restored + "; player=" + player.getClass().getName());
            }
        } catch (ReflectiveOperationException | RuntimeException failure) {
            safeLog("Could not restore gesture speed: " + failure.getMessage());
        } finally {
            if (override != null) override.close();
        }
    }

    private void detachSpeedTarget() {
        setAuthorSpeedWatching(false);
        awaitingAuthorSpeedRoot = !closed && !explicitManualSpeed && authorSpeedEnabled();
        if (awaitingAuthorSpeedRoot) restoreOwnedSpeed();
        cancelSpeedReadback();
        manualSpeedHolder.clear();
        manualSpeedAid = null;
        speedReadbackConfirmed = false;
        // Keep the last player weakly for module-close restoration. The user's
        // choice and global bindings survive holder/root/activity transitions.
    }

    private void clearSelected() {
        expansionEpoch++;
        if(expansion!=null)expansion.suspend();
        dismissToolbar(); dismissDialog(); dismissViewFinder(); detachSpeedTarget();
        detachRootMonitor();
        selectedHolder.clear(); selectedRoot.clear();
    }

    private void detachRootMonitor() {
        if (rootObserver != null && rootObserver.isAlive()) rootObserver.removeOnPreDrawListener(rootMonitor);
        rootObserver = null;
    }

    private void dismissToolbar() {
        if (toolbar != null) { toolbar.dismiss(); toolbar = null; }
    }

    private void dismissDialog() {
        if (actionDialog != null) { actionDialog.dismiss(); actionDialog = null; }
        if (downloadDialog != null) { downloadDialog.close(); downloadDialog = null; }
        if (thirdPartyDownloadDialog != null) {
            try { thirdPartyDownloadDialog.close(); }
            catch (Exception failure) { safeLog("Could not close third-party download selection"); }
            thirdPartyDownloadDialog = null;
        }
    }

    private BehaviorHookGroup newGroup(String key) {
        BehaviorHookGroup group = new BehaviorHookGroup(key, log);
        groups.put(key, group);
        return group;
    }

    private static Activity activity(Context context) {
        while (context instanceof ContextWrapper && !(context instanceof Activity)) {
            Context next = ((ContextWrapper) context).getBaseContext();
            if (next == context) return null;
            context = next;
        }
        return context instanceof Activity ? (Activity) context : null;
    }

    private void onMain(Runnable action) {
        if (Looper.myLooper() == Looper.getMainLooper()) action.run();
        else main.post(action);
    }

    private static void toast(Context context, String text) {
        Toast.makeText(context, text, Toast.LENGTH_SHORT).show();
    }

    private void safeLog(String text) {
        try { log.accept(text); } catch (Throwable ignored) { }
    }

    private String configuredRegions() {
        StringBuilder result = new StringBuilder();
        for (String prefix : new String[] { "long_press", "double_tap" }) {
            int configured = 0;
            for (int region = 0; region < REGION_IDS.length; region++) {
                if (!"none".equals(regionAction(options, prefix, region))) configured++;
            }
            if (result.length() > 0) result.append(", ");
            result.append(prefix).append('=').append(configured).append("/9");
        }
        return result.toString();
    }

    private void logGestureGate(String kind, int callbacks, View root, String reason) {
        DouAiLog.event("gesture", "decision", reason, "gesture_kind=" + kind
                + ";holder=" + (selectedHolder.get() != null) + ";foreground=" + (resumed.get() != null));
        if (callbacks <= 3 && DebugLog.isEnabled()) safeLog("Feed gesture " + kind + " skipped: reason=" + reason
                + ", holder=" + (selectedHolder.get() != null) + ", foreground=" + (resumed.get() != null)
                + ", touchMatches=" + (root == null ? 0 : touchCount(root)));
    }

    private void logGestureAction(String kind, String action) {
        logGestureAction(kind, action, -1);
    }

    private void logGestureAction(String kind, String action, int region) {
        DouAiLog.event("gesture", "gesture_action", "assigned_action", "kind=" + kind + ";action=" + action + ";region=" + region);
        if (gestureActions <= 20) safeLog("Feed gesture " + kind + " handled: action=" + action
                + ", region=" + regionLabel(region) + ", handled=" + gestureActions);
    }

    @Override public void onActivityResumed(Activity activity) {
        onMain(() -> {
            if (!closed) {
                if ((jumpToken != 0 || detailJump != null) && jumpLeftOrigin
                        && (activity == jumpOrigin.get() || !isDetail(activity))) cancelJump();
                if (pausedActivity.get() == activity) pausedActivity.clear();
                resumed = new WeakReference<>(activity);
                checkSettingsPause();
                refreshToolbar();
                applyPersistentSpeed();
            }
        });
    }
    @Override public void onActivityPaused(Activity activity) {
        onMain(() -> {
            if(jumpToken!=0 || detailJump != null) {
                // An older route can briefly resume a different detail before the newest one arrives.
                if(activity==jumpDetail.get()) cancelJump();
                else if(activity==jumpOrigin.get())jumpLeftOrigin=true;
            }
            pausedActivity = new WeakReference<>(activity);
            if (resumed.get() == activity) {
                if(expansion!=null)expansion.suspend();
                expansionEpoch++;
                clearSidebarPause();
                beforeSidebarSettings = null;
                clearSettingsRestore();
                SettingsPause hold = settingsPause;
                if (hold != null && hold.owner == activity) {
                    hold.resumeAllowed = false;
                    main.removeCallbacks(settingsPauseReadback);
                }
                commentSelectionEpoch++;
                resumed.clear(); dismissToolbar(); dismissDialog(); dismissViewFinder(); detachSpeedTarget();
            }
        });
    }
    @Override public void onActivityDestroyed(Activity activity) {
        onActivityPaused(activity);
        onMain(() -> {
            SettingsPause hold = settingsPause;
            if (hold != null && hold.owner == activity) finishSettingsPause(hold, false);
        });
        View root = selectedRoot.get();
        if (root != null && activity(root.getContext()) == activity) onMain(this::clearSelected);
    }
    @Override public void onActivityCreated(Activity activity, Bundle state) { }
    @Override public void onActivityStarted(Activity activity) { }
    @Override public void onActivityStopped(Activity activity) { }
    @Override public void onActivitySaveInstanceState(Activity activity, Bundle state) { }

    @Override public void close() {
        if (currentTools.get() == this) currentTools.clear();
        if (closed) return;
        if(expansion!=null){expansion.close();expansion=null;}
        closed = true;
        if (recentFeed != null) recentFeed.setEnabled(false);
        PlaybackBookmarks.detach(bookmarkNavigation);
        application.unregisterActivityLifecycleCallbacks(this);
        for (BehaviorHookGroup group : groups.values()) group.close();
        onMain(() -> {
            cancelJump();
            PlaybackReadingDialog.dismiss();
            clearSidebarPause();bookmarkPlaybackSync=null;
            beforeSidebarSettings = null;
            clearSettingsRestore();
            if (settingsPause != null) finishSettingsPause(settingsPause, false);
            resumed.clear(); pausedActivity.clear(); pausedHolder.clear(); clearSelected();
            AuthorSpeedRules.listen(null);
            restoreOwnedSpeed();
            if (nativeSpeedGate != null) nativeSpeedGate.close();
            nativeSpeedGate = null;
        });
    }
}
