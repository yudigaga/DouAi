package com.douai.module;

import android.content.pm.ApplicationInfo;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.BroadcastReceiver;
import android.app.Application;
import android.app.Activity;
import android.app.Instrumentation;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;

import io.github.libxposed.api.XposedModule;
import io.github.libxposed.api.XposedModuleInterface;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import com.douai.module.scan.HostRuleSet;
import com.douai.module.network.ProviderNetwork;
import com.douai.module.scan.HostAdaptation;
import com.douai.module.scan.HostScanCache;
import com.douai.module.scan.HostScanReport;
import com.douai.module.scan.HostScanner;
import com.douai.module.scan.StartupHostCache;
import com.douai.module.scan.HostWorkQueue;
import com.douai.module.config.FeatureSettings;
import com.douai.module.config.ConfigurationChanges;
import com.douai.module.config.ConfigurationCatalog.Feature;
import com.douai.module.config.ConfigurationSnapshot;
import com.douai.module.config.ConfigurationApplyAction;
import com.douai.module.config.ConfigurationPublication;
import com.douai.module.config.ConfigImportTransaction;
import com.douai.module.config.CustomViewLocator;
import com.douai.module.config.FrameworkConfigSync;
import com.douai.module.config.ExtendedSettings;
import com.douai.module.config.LocalOptions;
import com.douai.module.config.AiModelSettings;
import com.douai.module.config.CommentAiSettings;
import com.douai.module.feature.CommentAiAnalysisHook;
import com.douai.module.feature.DouyinSearch;
import com.douai.module.feature.HostDouyinSearch;
import com.douai.module.feature.HostBehaviorHooks;
import com.douai.module.feature.HotUpdateHook;
import com.douai.module.config.HotUpdatePolicy;
import com.douai.module.feature.PlaybackBehaviorHooks;
import com.douai.module.feature.ProfileSpoofHook;
import com.douai.module.feature.NativeMessagingHooks;
import com.douai.module.feature.NativeFollowLists;
import com.douai.module.feature.RecallHighlightHook;
import com.douai.module.feature.FeedGestureToolsHook;
import com.douai.module.feature.DirectMessageSpeechHook;
import com.douai.module.feature.HashLongPressVoiceHook;
import com.douai.module.feature.MediaModelHook;
import com.douai.module.feature.LocalAnalyticsHook;
import com.douai.module.analytics.LocalAnalytics;
import com.douai.module.feature.CommentEnhancementsHook;
import com.douai.module.feature.CommentVoiceHook;
import com.douai.module.feature.NativeCommentSpeechHook;
import com.douai.module.config.SettingsRepository;
import com.douai.module.config.HostSettingsMigration;
import com.douai.module.diagnostics.ScanDiagnosticsChannel;
import com.douai.module.diagnostics.HostAdaptationDiagnostics;
import com.douai.module.diagnostics.DebugLog;
import com.douai.module.diagnostics.DebugLogChannel;
import com.douai.module.diagnostics.DouAiLog;
import com.douai.module.diagnostics.FeatureLogCatalog;
import com.douai.module.feature.DebugHookTrace;
import com.douai.module.feature.FeedAdFilterHook;
import com.douai.module.feature.DownloadActionHook;
import com.douai.module.feature.VersionInfoHook;
import com.douai.module.feature.FeedUiHideHook;
import com.douai.module.feature.RefreshConfirmHook;
import com.douai.module.feature.AutoLikeHook;
import com.douai.module.feature.AutoFollowHook;
import com.douai.module.feature.AutoPlayHook;
import com.douai.module.feature.AutoCommentHook;
import com.douai.module.feature.AutomationDispatcher;
import com.douai.module.feature.CommentReplyHook;
import com.douai.module.feature.AutoMessageDraftHook;
import com.douai.module.feature.CommentToolsHook;
import com.douai.module.feature.LoadedCommentSearchHook;
import com.douai.module.feature.SeenWorkHook;
import com.douai.module.feature.ImmersiveModeController;
import com.douai.module.feature.HomeNavigationHideController;
import com.douai.module.feature.HomeSidebarGestureHook;
import com.douai.module.feature.HomeSidebarModuleHook;
import com.douai.module.feature.VideoQualityHook;
import com.douai.module.ui.HostUiController;
import io.github.libxposed.api.XposedInterface;

public final class DouAiModule extends XposedModule {
    private static final String TARGET_PACKAGE = HostAdaptation.TARGET_PACKAGE;
    private static final String TAG = "DouAi";
    private volatile boolean isMainProcess;
    private volatile boolean scanScheduled;
    private volatile boolean configurationReady;
    private volatile BroadcastReceiver diagnosticsReceiver;
    private volatile BroadcastReceiver debugLogReceiver;
    private volatile XposedInterface tracedFramework;
    private volatile Bundle scanDiagnostics = new Bundle();
    private volatile Bundle hostVersionEvidence = new Bundle();
    private volatile HostAdaptation.Profile hostProfile;
    private volatile String hostRulesFingerprint;
    private final Object hostScanStateLock = new Object();
    private HostRuleSet packagedHostRules;
    private HostAdaptation.Profile packagedRulesProfile;
    private final StartupHostCache.Inventory hostInventory = new StartupHostCache.Inventory();
    private volatile HostScanner.PreparedScan prewarmedInventory;
    private volatile boolean earlyInventoryReused;
    private final HostWorkQueue hostWorkQueue = new HostWorkQueue();
    private final Object hostWorkStateLock = new Object();
    private volatile SharedPreferences hostPreferences;
    private volatile Context targetContext;
    private volatile ApplicationInfo targetApplicationInfo;
    private volatile SharedPreferences.OnSharedPreferenceChangeListener settingsListener;
    private ConfigImportTransaction.Registration configurationPublicationRegistration;
    private volatile FeatureSettings currentSettings = FeatureSettings.defaults();
    private volatile ExtendedSettings extendedSettings;
    private volatile LocalOptions localOptions = new LocalOptions(java.util.Collections.emptyMap());
    // Last accepted desired values; consumer completion is recorded separately in the publication ledger.
    private Map<String, ?> lastConfigurationValues;
    private volatile ConfigurationSnapshot desiredConfigurationSnapshot;
    private volatile ConfigurationPublication<ConfigurationSnapshot> configurationPublication;
    private volatile ConfigurationPublication.Snapshot configurationPublicationState;
    private enum ConfigurationReadStatus { NOT_READ, DEFERRED, READY, FAILED }
    private volatile ConfigurationReadStatus configurationReadStatus = ConfigurationReadStatus.NOT_READ;
    private volatile String configurationReadFailureClass;
    private final java.util.concurrent.ConcurrentMap<String, ConfigurationConsumerOwner> configurationConsumerOwners = new java.util.concurrent.ConcurrentHashMap<>();
    private static final class ConfigurationConsumerOwner {
        final Object receiver;
        final java.util.concurrent.atomic.AtomicReference<ConfigurationApplyAction.PermanentFailure> failure = new java.util.concurrent.atomic.AtomicReference<>();
        ConfigurationConsumerOwner(Object receiver) { this.receiver = receiver; }
    }
    private boolean configurationUpdatePending;
    private volatile HostBehaviorHooks hostBehaviorHooks;
    private volatile HotUpdateHook hotUpdates;
    private volatile PlaybackBehaviorHooks playbackBehaviorHooks;
    private volatile ProfileSpoofHook profileSpoofHook;
    private volatile NativeMessagingHooks nativeMessagingHooks;
    private volatile NativeFollowLists nativeFollowLists;
    private volatile AutomationDispatcher automationDispatcher;
    private volatile RecallHighlightHook recallHighlightHook;
    private volatile FeedGestureToolsHook feedGestureToolsHook;
    private volatile CommentAiAnalysisHook commentAiAnalysisHook;
    private volatile DouyinSearch manualAiSearch;
    private volatile boolean manualAiSearchResolved;
    private volatile String commentAiAnalysisFailure;
    private volatile String manualAiSearchFailure;
    private volatile DirectMessageSpeechHook directMessageSpeechHook;
    private volatile HashLongPressVoiceHook hashLongPressVoiceHook;
    private volatile boolean additionalInitialized;
    private volatile MediaModelHook mediaModelHook;
    private volatile LocalAnalyticsHook localAnalyticsHook;
    private volatile String localAnalyticsHookFailure;
    private volatile CommentEnhancementsHook commentEnhancementsHook;
    private volatile CommentVoiceHook commentVoiceHook;
    private volatile NativeCommentSpeechHook nativeCommentSpeechHook;
    private volatile HostScanReport hostScanReport;
    private volatile ClassLoader hostClassLoader;
    private volatile FeedAdFilterHook feedAdFilterHook;
    private volatile DownloadActionHook downloadActionHook;
    private volatile VersionInfoHook versionInfoHook;
    private volatile FeedUiHideHook feedUiHideHook;
    private volatile RefreshConfirmHook refreshConfirmHook;
    private volatile AutoLikeHook autoLikeHook;
    private volatile AutoFollowHook autoFollowHook;
    private volatile AutoPlayHook autoPlayHook;
    private volatile AutoCommentHook autoCommentDraftHook;
    private volatile CommentReplyHook commentReplyHook;
    private volatile String commentReplyHookFailure;
    private volatile CommentReplyHook danmakuReplyHook;
    private volatile String danmakuReplyHookFailure;
    private volatile AutoMessageDraftHook autoMessageDraftHook;
    private volatile CommentToolsHook commentToolsHook;
    private volatile LoadedCommentSearchHook loadedCommentSearchHook;
    private volatile SeenWorkHook seenWorkHook;
    private volatile ImmersiveModeController immersiveModeController;
    private volatile HomeNavigationHideController homeNavigationHideController;
    private volatile com.douai.module.feature.LiquidGlassController liquidGlassController;
    private volatile com.douai.module.feature.LiquidGlassWindowHooks liquidGlassWindowHooks;
    private volatile String liquidGlassHookFailure;
    private volatile HostUiController hostUiController;
    private volatile HomeSidebarGestureHook homeSidebarGestureHook;
    private volatile HomeSidebarModuleHook homeSidebarModuleHook;
    private volatile VideoQualityHook videoQualityHook;
    private volatile String videoQualityFailure;
    private volatile boolean hostApplicationCreated;
    private volatile String homeSidebarFailure;
    private volatile XposedInterface.HookHandle applicationCreateHandle;
    private volatile XposedInterface.HookHandle activityResumeHandle;
    private volatile String feedHookFailure;
    private volatile String downloadHookFailure;
    private volatile String versionHookFailure;
    private volatile String feedUiHookFailure;
    private volatile String refreshHookFailure;
    private volatile String autoLikeHookFailure;
    private volatile String autoFollowHookFailure;
    private volatile String autoPlayHookFailure;
    private volatile String autoCommentDraftHookFailure;
    private volatile String autoMessageDraftHookFailure;
    private volatile String commentToolsHookFailure;
    private volatile String nativeCommentSpeechHookFailure;
    private volatile String directMessageSpeechHookFailure;
    private volatile String hashLongPressVoiceHookFailure;
    private volatile String immersiveModeFailure;
    private volatile long hostScanMillis = -1;
    private volatile long hostHeapUsedBytes = -1;

    @Override
    public void onModuleLoaded(XposedModuleInterface.ModuleLoadedParam param) {
        DouAiLog.setFrameworkSink((priority, line) -> DouAiLog.writeFramework(
                (level, part) -> super.log(level, TAG, part), priority, line));
        DouAiLog.environment(BuildConfig.VERSION_NAME, Integer.toString(BuildConfig.VERSION_CODE),
                "unknown", param.getProcessName(), android.os.Process.myPid());
        isMainProcess = TARGET_PACKAGE.equals(param.getProcessName());
        DouAiLog.event("module_startup", "process_gate", isMainProcess ? "target_main_process" : "other_process",
                "module=" + BuildConfig.VERSION_NAME + ";api=" + getApiVersion());
        moduleLog(3, TAG, "DouAi " + BuildConfig.VERSION_NAME + " / API " + getApiVersion()
                + " loaded in " + param.getProcessName());
        if (isMainProcess) {
            ProviderNetwork.markHost();
            installHostApplicationHook();
        }
    }

    @Override
    public void onPackageLoaded(XposedModuleInterface.PackageLoadedParam param) {
        if (!isMainProcess || !TARGET_PACKAGE.equals(param.getPackageName()) || !param.isFirstPackage()
                || scanScheduled) {
            DouAiLog.event("host_scan", "scan_gate", "package_not_eligible",
                    "main_process=" + isMainProcess + ";target_package=" + TARGET_PACKAGE.equals(param.getPackageName())
                            + ";first_package=" + param.isFirstPackage() + ";already_scheduled=" + scanScheduled);
            return;
        }

        ApplicationInfo appInfo = param.getApplicationInfo();
        if (appInfo == null || !"com.ss.android.ugc.aweme".equals(appInfo.packageName)) {
            DouAiLog.event("host_scan", "scan_gate", "metadata_unavailable", "scan_started=false");
            moduleLog(6, TAG, "Target package metadata is unavailable");
            return;
        }

        scanScheduled = true;
        targetApplicationInfo = appInfo;
        installHostApplicationHook();
        List<File> archives = getApkArchives(appInfo);
        try {
            hostProfile = com.douai.module.scan.HostApkProfile.read(archives.get(0));
            DouAiLog.event("host_scan", "host_profile", hostProfile == null ? "unsupported" : "recognized",
                    "archive_count=" + archives.size() + ";business_readiness=not_implied");
            HostAdaptation.setCurrentProfile(hostProfile);
            if (hostProfile != null) {
                moduleLog(3, TAG, "Selected host profile " + hostProfile.versionName + " / " + hostProfile.versionCode
                        + (hostProfile.updateVersionCode >= 0
                        ? "; build=" + hostProfile.updateVersionCode : ""));
            } else {
                com.douai.module.scan.HostApkProfile.Identity actual =
                        com.douai.module.scan.HostApkProfile.readIdentity(archives.get(0));
                moduleLog(5, TAG, "Unsupported host APK " + actual.versionName + " / " + actual.versionCode
                        + "; build=" + actual.updateVersionCode);
            }
        } catch (IOException | RuntimeException failure) {
            hostProfile = null;
            HostAdaptation.setCurrentProfile(null);
            moduleLog(5, TAG, "Host profile unavailable: " + failure.getClass().getSimpleName());
        }
        Thread thread = new Thread(() -> scanHost(archives), "DouAi-DexScanner");
        thread.setDaemon(true);
        thread.start();
    }

    @Override
    public void onPackageReady(XposedModuleInterface.PackageReadyParam param) {
        if (!isMainProcess || !TARGET_PACKAGE.equals(param.getPackageName()) || !param.isFirstPackage()) {
            return;
        }
        hostClassLoader = param.getClassLoader();
        if (hostClassLoader == null) {
            feedHookFailure = "抖音 ClassLoader 不可用";
            downloadHookFailure = "抖音 ClassLoader 不可用";
            return;
        }
        ensureVideoQualityHook(false);
        installEarlyCachedHooks();
        installFeatureHooksIfReady();
    }

    private synchronized void installEarlyCachedHooks() {
        if (!StartupHostCache.hasEarlyBehavior(hostProfile)) return;
        ApplicationInfo info = targetApplicationInfo;
        if (info == null || info.dataDir == null || hostBehaviorHooks != null) return;
        android.os.Trace.beginSection("DouAi.startupCacheAndGates");
        try {
            File cache = new File(info.dataDir, "no_backup/douai/host-scan-v2.cache");
            if (!cache.isFile()) return;
            List<File> archives;
            android.os.Trace.beginSection("DouAi.startupArchives");
            try { archives = getApkArchives(info); }
            finally { android.os.Trace.endSection(); }
            HostRuleSet rules = loadRulesFromModuleApk();
            HostScanner.PreparedScan prepared = prepareHostScan(archives, rules);
            earlyInventoryReused = prepared == prewarmedInventory;
            HostScanReport report;
            android.os.Trace.beginSection("DouAi.startupReadCache");
            try { report = StartupHostCache.load(cache, prepared); }
            finally { android.os.Trace.endSection(); }
            if (report == null) return;
            hostScanReport = report;
            android.os.Trace.beginSection("DouAi.startupHooks");
            try {
                hostBehaviorHooks = HostBehaviorHooks.install(hookFramework(), report, hostClassLoader, null,
                        localOptions, message -> moduleLog(3, TAG, message));
            } finally { android.os.Trace.endSection(); }
            android.os.Trace.beginSection("DouAi.startupBindings");
            try { refreshConfigurationBindings(); }
            finally { android.os.Trace.endSection(); }
            moduleLog(3, TAG, "Validated startup cache; basic host gates registered before Application.onCreate");
        } catch (Exception failure) {
            moduleLog(5, TAG, "Startup cache unavailable; asynchronous scan retained: " + failure.getClass().getSimpleName());
        } finally { android.os.Trace.endSection(); }
    }

    private synchronized void ensureVideoQualityHook(boolean includePlayer) {
        if (!VideoQualityHook.supports(hostProfile) || hostClassLoader == null) return;
        try {
            if (videoQualityHook == null) videoQualityHook = VideoQualityHook.installEarly(hookFramework(), hostClassLoader,
                    hostProfile, localOptions, message -> moduleLog(3, TAG, message));
            if (includePlayer) videoQualityHook.installPlayer(hookFramework());
            videoQualityFailure = null;
            refreshConfigurationBindings();
        } catch (Exception | LinkageError unavailable) {
            videoQualityFailure = HostAdaptationDiagnostics.installationFailure(unavailable);
            if (videoQualityHook != null) { videoQualityHook.close(); videoQualityHook = null; }
            DouAiLog.failure("video_quality", "installation", unavailable);
        }
    }

    private void prewarmHostInventory(List<File> archives) {
        ApplicationInfo info = targetApplicationInfo;
        if (!StartupHostCache.hasEarlyBehavior(hostProfile) || info == null || info.dataDir == null) return;
        android.os.Trace.beginSection("DouAi.prewarmInventory");
        try {
            if (!new File(info.dataDir, "no_backup/douai/host-scan-v2.cache").isFile()) return;
            prewarmedInventory = prepareHostScan(archives, loadRulesFromModuleApk());
        } catch (IOException | RuntimeException failure) {
            moduleLog(5, TAG, "Host inventory prewarm unavailable: " + failure.getClass().getSimpleName());
        } finally { android.os.Trace.endSection(); }
    }

    private void scanHost(List<File> archives) {
        DouAiLog.Operation operation = DouAiLog.begin("host_scan", "package_loaded");
        android.os.Trace.beginSection("DouAi.hostStartup");
        try {
            prewarmHostInventory(archives);
            operation.stage("await_context", "archive_count=" + archives.size());
            long waitStarted = android.os.SystemClock.elapsedRealtime();
            Context hostContext;
            android.os.Trace.beginSection("DouAi.awaitHostContext");
            try { hostContext = awaitHostContext(); }
            finally { android.os.Trace.endSection(); }
            long setupStarted = android.os.SystemClock.elapsedRealtime();
            ensureHotUpdates(hostContext);
            ProviderNetwork.attachHost(hostContext);
            targetContext = hostContext;
            try {
                DebugLog.initialize(hostContext);
                DebugLog.setClearListener(() -> DebugHookTrace.reset(tracedFramework));
                if (debugLogReceiver == null) debugLogReceiver = DebugLogChannel.registerHost(hostContext);
            } catch (Throwable unavailable) {
                moduleLog(5, TAG, "Debug log initialization unavailable: " + unavailable.getClass().getSimpleName());
            }
            try {
                LocalAnalytics.initialize(hostContext);
            } catch (RuntimeException failure) {
                moduleLog(5, TAG, "Local analytics storage unavailable: " + failure.getClass().getSimpleName());
            }
            hostVersionEvidence = HostAdaptationDiagnostics.readInstalledVersion(hostContext);
            com.douai.module.feature.ModelUsageStore.initialize(hostContext);
            DouAiLog.environment(BuildConfig.VERSION_NAME, Integer.toString(BuildConfig.VERSION_CODE),
                    hostProfile == null ? "unknown" : hostProfile.versionName,
                    TARGET_PACKAGE, android.os.Process.myPid());
            HostUiController ui = ensureHostUiController(hostContext);
            registerDiagnosticsReceiver(hostContext);
            HostRuleSet rules = loadRulesFromModuleApk();
            File cacheFile = new File(new File(hostContext.getNoBackupFilesDir(), "douai"),
                    "host-scan-v2.cache");
            SharedPreferences modulePreferences = getRemotePreferences(FrameworkConfigSync.PREFERENCES_GROUP);
            SharedPreferences preferences = hostContext.getSharedPreferences(
                    SettingsRepository.PREFERENCES_NAME, Context.MODE_PRIVATE);
            if (HostSettingsMigration.copyOnce(modulePreferences, preferences)) {
                moduleLog(3, TAG, "Copied existing module settings to independent Douyin-local storage");
            }
            registerSettingsListener(preferences);
            operation.stage("configuration", "local_preferences_available=true");
            updateConfiguration(preferences);
            configurationReady = true;
            ensureImmersiveModeController(hostContext, extendedSettings == null
                    ? ExtendedSettings.readSystemBars(preferences) : extendedSettings);
            long scanStarted = android.os.SystemClock.elapsedRealtime();
            operation.stage("scan", "cache_checked=true;rules=" + rules.getRules().size());
            HostScanner.PreparedScan prepared = prepareHostScan(archives, rules);
            HostScanReport report = resolveHostScan(
                    prepared, new HostScanCache(cacheFile), new HostScanner.ProgressListener() {
                        @Override
                        public void onCacheHit(int dexCount) {
                            HostUiController controller = hostUiController;
                            if (controller != null) controller.onCacheHit(dexCount);
                        }

                        @Override
                        public void onCacheSaveFailed(Exception failure) {
                            moduleLog(5, TAG, "Host scan cache could not be saved: "
                                    + failure.getClass().getSimpleName() + ": " + failure.getMessage());
                        }

                        @Override
                        public void onScanStarted(int dexCount) {
                            HostUiController controller = hostUiController;
                            if (controller != null) controller.onScanStarted(dexCount);
                        }

                        @Override
                        public void onDexScanned(int completed, int total, String dexName) {
                            HostUiController controller = hostUiController;
                            if (controller != null) controller.onDexScanned(completed, total, dexName);
                        }
                    });
            hostScanMillis = Math.max(0, android.os.SystemClock.elapsedRealtime() - scanStarted);
            Runtime runtime = Runtime.getRuntime();
            hostHeapUsedBytes = runtime.totalMemory() - runtime.freeMemory();
            hostScanReport = report;
            operation.stage("install_features", "cache_hit=" + report.isCacheHit()
                    + ";scan_duration_ms=" + hostScanMillis + ";rule_count=" + report.getRuleResults().size());
            moduleLog(3, TAG, "Host scan complete: " + report.summary());
            // Only the scanner thread waits. Scan completion keeps its existing installation ordering.
            long installStarted = android.os.SystemClock.elapsedRealtime();
            installFeatureHooksIfReady().get();
            long installWait = android.os.SystemClock.elapsedRealtime() - installStarted;
            publishDiagnostics(report, null);
            HostUiController completedUi = hostUiController;
            if (completedUi != null) completedUi.complete(report.isCacheHit(), report.summary(),
                    report.getHostIdentity());
            if (rules.getRules().isEmpty()) {
                moduleLog(5, TAG, "No verified host rules are packaged; no host methods were selected");
            } else if (!report.isCacheHit()) {
                for (com.douai.module.scan.RuleScanResult result : report.getRuleResults()) {
                    moduleLog(3, TAG, result.getRuleId() + "=" + result.getStatus()
                            + " candidates=" + result.getCandidates());
                }
            }
            operation.finish(DouAiLog.Outcome.SUCCESS, "scan_report_published",
                    "scan_report=true;feature_results=separate;cache_hit=" + report.isCacheHit()
                            + ";context_wait_ms=" + (setupStarted - waitStarted)
                            + ";setup_ms=" + (scanStarted - setupStarted) + ";scan_ms=" + hostScanMillis
                            + ";install_wait_ms=" + installWait + ";inventory_builds=" + hostInventory.builds()
                            + ";early_inventory_reused=" + earlyInventoryReused
                            + ";zip_enumeration_us=" + prepared.enumerationMicros()
                            + ";dex_headers_us=" + prepared.headerMicros()
                            + ";identity_us=" + prepared.identityMicros());
        } catch (Exception exception) {
            operation.error("host_scan", exception);
            operation.finish(DouAiLog.Outcome.FAILED, "scan_failed", "scan_report_published=false");
            moduleLog(6, TAG, "Host scan failed", exception);
            publishDiagnostics(null, exception.getMessage());
            publishFeatureLogState();
            HostUiController ui = hostUiController;
            if (ui != null) ui.fail(exception.getMessage());
        } finally { android.os.Trace.endSection(); }
    }

    private synchronized void ensureHotUpdates(Context context) {
        if (hotUpdates != null || hostProfile == null || hostClassLoader == null
                || !TARGET_PACKAGE.equals(context.getPackageName())) return;
        try {
            SharedPreferences preferences = context.getSharedPreferences(SettingsRepository.PREFERENCES_NAME, Context.MODE_PRIVATE);
            String saved = preferences.getString(HotUpdatePolicy.KEY, HotUpdatePolicy.FOLLOW);
            hotUpdates = HotUpdateHook.install(hookFramework(), hostClassLoader, hostProfile, context, saved,
                    message -> moduleLog(5, TAG, message));
        } catch (RuntimeException | LinkageError failure) {
            DouAiLog.failure("hot_update", "installation", failure);
        }
    }

    private synchronized void installHostApplicationHook() {
        if (applicationCreateHandle == null) {
            try {
                java.lang.reflect.Method onCreate = Instrumentation.class.getDeclaredMethod(
                        "callApplicationOnCreate", Application.class);
                applicationCreateHandle = hookFramework().hook(onCreate)
                        .setId("DouAi.Host.ApplicationUi")
                        .setExceptionMode(XposedInterface.ExceptionMode.PASSTHROUGH)
                        .intercept(chain -> {
                            Object application = chain.getArg(0);
                            if (application instanceof Application app) ensureHotUpdates(app);
                            if ((hostBehaviorHooks != null || VideoQualityHook.supports(hostProfile))
                                    && application instanceof Application) {
                                try {
                                    SharedPreferences preferences = ((Application) application).getSharedPreferences(
                                            SettingsRepository.PREFERENCES_NAME, Context.MODE_PRIVATE);
                                    updateConfiguration(preferences);
                                    ensureVideoQualityHook(false);
                                } catch (RuntimeException failure) {
                                    moduleLog(5, TAG, "Could not read startup options: " + failure.getClass().getSimpleName());
                                }
                            }
                            Object result = chain.proceed();
                            if (application instanceof Application) {
                                if (TARGET_PACKAGE.equals(((Application) application).getPackageName())) {
                                    ProviderNetwork.attachHost((Application) application);
                                    hostApplicationCreated = true;
                                    ensureVideoQualityHook(true);
                                }
                                try {
                                    ensureHostUiController((Application) application);
                                    ensureLiquidGlassController((Application) application);
                                    ExtendedSettings startupSettings = extendedSettings;
                                    if (startupSettings == null) {
                                        startupSettings = ExtendedSettings.readSystemBars(
                                                ((Application) application).getSharedPreferences(
                                                        SettingsRepository.PREFERENCES_NAME, Context.MODE_PRIVATE));
                                    }
                                    ensureImmersiveModeController((Application) application, startupSettings);
                                } catch (Throwable failure) {
                                    moduleLog(5, TAG, "Could not initialize in-app controls: "
                                            + failure.getMessage());
                                }
                            }
                            return result;
                        });
                if (applicationCreateHandle == null) {
                    throw new IllegalStateException("Framework returned an empty Application hook handle");
                }
            } catch (Throwable failure) {
                applicationCreateHandle = null;
                moduleLog(5, TAG, "Could not hook target Application startup", failure);
            }
        }
        if (activityResumeHandle == null) {
            try {
                java.lang.reflect.Method onResume = Activity.class.getDeclaredMethod("onResume");
                activityResumeHandle = hookFramework().hook(onResume)
                        .setId("DouAi.Host.ActivityUi")
                        .setExceptionMode(XposedInterface.ExceptionMode.PASSTHROUGH)
                        .intercept(chain -> {
                            Object result = chain.proceed();
                            Object activity = chain.getThisObject();
                            if (activity instanceof Activity) {
                                try {
                                    HostUiController controller = ensureHostUiController(
                                            ((Activity) activity).getApplication());
                                    if (controller != null) controller.onActivityResumed((Activity) activity);
                                    ensureLiquidGlassController(((Activity) activity).getApplication());
                                    com.douai.module.feature.LiquidGlassController glass = liquidGlassController;
                                    if (glass != null) glass.onActivityResumed((Activity) activity);
                                } catch (Throwable failure) {
                                    moduleLog(5, TAG, "Could not attach controls to resumed Activity: "
                                            + failure.getMessage());
                                }
                            }
                            return result;
                        });
                if (activityResumeHandle == null) {
                    throw new IllegalStateException("Framework returned an empty Activity hook handle");
                }
            } catch (Throwable failure) {
                activityResumeHandle = null;
                moduleLog(5, TAG, "Could not hook Activity resume", failure);
            }
        }
    }

    private HostUiController ensureHostUiController(Context context) {
        if (hostUiController != null) return hostUiController;
        Context appContext = context == null ? null : context.getApplicationContext();
        if (!(appContext instanceof Application)
                || !TARGET_PACKAGE.equals(appContext.getPackageName())) return null;
        return ensureHostUiController((Application) appContext);
    }

    private HostUiController ensureHostUiController(Application application) {
        if (hostUiController != null) return hostUiController;
        if (application == null || !TARGET_PACKAGE.equals(application.getPackageName())) return null;
        synchronized (this) {
            if (hostUiController == null) {
                hostUiController = new HostUiController(application, message -> moduleLog(3, TAG, message));
            }
            return hostUiController;
        }
    }

    private synchronized void ensureLiquidGlassController(Context context) {
        if (liquidGlassController != null || context == null
                || !com.douai.module.feature.LiquidGlassController.supports(hostProfile)) return;
        com.douai.module.feature.LiquidGlassController controller = null;
        com.douai.module.feature.LiquidGlassWindowHooks windowHooks = null;
        try {
            if (android.os.Looper.myLooper() != android.os.Looper.getMainLooper()) {
                if (!new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> ensureLiquidGlassController(context))) {
                    throw new IllegalStateException("Main looper rejected liquid glass installation");
                }
                return;
            }
            controller = new com.douai.module.feature.LiquidGlassController(context, localOptions,
                    message -> DouAiLog.event("liquid_glass", "runtime", "observation", message));
            controller.setPlaybackProvider(() -> autoPlayHook);
            windowHooks = new com.douai.module.feature.LiquidGlassWindowHooks(hookFramework(), controller,
                    hostClassLoader,message -> DouAiLog.event("liquid_glass", "window_hook", "observation", message));
            HostUiController ui = hostUiController;
            Activity activity = ui == null ? null : ui.getResumedActivity();
            if (activity != null) controller.onActivityResumed(activity);
            liquidGlassWindowHooks = windowHooks;
            liquidGlassController = controller;
            liquidGlassHookFailure = null;
            refreshConfigurationBindings();
        } catch (Throwable failure) {
            if (liquidGlassController == controller) liquidGlassController = null;
            if (liquidGlassWindowHooks == windowHooks) liquidGlassWindowHooks = null;
            if (windowHooks != null) {
                try { windowHooks.close(); }
                catch (Throwable cleanupFailure) { if (cleanupFailure != failure) failure.addSuppressed(cleanupFailure); }
            }
            if (controller != null) {
                try { controller.close(); }
                catch (Throwable cleanupFailure) { if (cleanupFailure != failure) failure.addSuppressed(cleanupFailure); }
            }
            liquidGlassHookFailure = failure.getClass().getName();
            DouAiLog.failure("liquid_glass", "installation", failure);
            moduleLog(5, TAG, "Liquid glass installation unavailable: " + failure.getClass().getSimpleName());
        }
    }

    private synchronized void ensureImmersiveModeController(Context context, ExtendedSettings settings) {
        if (immersiveModeController != null || context == null) return;
        try {
            immersiveModeController = ImmersiveModeController.install(context, settings,
                    message -> moduleLog(3, TAG, message), () -> {
                        HostUiController ui = hostUiController;
                        return ui == null ? null : ui.getResumedActivity();
                    });
            immersiveModeFailure = null;
            refreshConfigurationBindings();
            moduleLog(3, TAG, "Reversible status-bar controller installed; enabled="
                    + (settings != null && settings.removeBlackEdges));
        } catch (Throwable failure) {
            immersiveModeFailure = failure.getMessage() == null
                    ? failure.getClass().getSimpleName() : failure.getMessage();
            moduleLog(6, TAG, "Status-bar controller installation failed", failure);
        }
    }

    private Context awaitHostContext() throws Exception {
        Class<?> activityThread = Class.forName("android.app.ActivityThread");
        java.lang.reflect.Method currentApplication = activityThread.getMethod("currentApplication");
        for (int attempt = 0; attempt < 60; attempt++) {
            Object application = currentApplication.invoke(null);
            if (application instanceof Context) {
                Context context = (Context) application;
                if (TARGET_PACKAGE.equals(context.getPackageName())) return context;
            }
            Thread.sleep(100L);
        }
        throw new IOException("Douyin Application context was not available");
    }

    private HostRuleSet loadRulesFromModuleApk() throws IOException {
        android.os.Trace.beginSection("DouAi.hostRules");
        try {
            HostAdaptation.Profile profile = hostProfile;
            synchronized (hostScanStateLock) {
                if (packagedHostRules != null && packagedRulesProfile == profile) return packagedHostRules;
            }
            HostRuleSet rules = readRulesFromModuleApk(profile);
            synchronized (hostScanStateLock) {
                if (profile != hostProfile) throw new IOException("Host profile changed while reading rules");
                if (packagedHostRules != null && packagedRulesProfile == profile) return packagedHostRules;
                packagedRulesProfile = profile;
                packagedHostRules = rules;
                hostRulesFingerprint = rules.getFingerprint();
                return rules;
            }
        } finally { android.os.Trace.endSection(); }
    }

    private HostRuleSet readRulesFromModuleApk(HostAdaptation.Profile profile) throws IOException {
        if (profile == null) throw new IOException("The installed host version has no verified profile");
        ApplicationInfo moduleInfo = getModuleApplicationInfo();
        if (moduleInfo == null || moduleInfo.sourceDir == null) {
            throw new IOException("Module APK path is unavailable");
        }
        try (ZipFile moduleApk = new ZipFile(moduleInfo.sourceDir)) {
            ZipEntry entry = moduleApk.getEntry("assets/" + profile.rulesAsset);
            if (entry == null) throw new IOException("Rule file is missing from module APK");
            try (InputStream input = moduleApk.getInputStream(entry)) {
                HostRuleSet rules = HostRuleSet.parse(input);
                if (!profile.matchesRules(rules.getFingerprint())) {
                    throw new IOException("The selected host rules do not match the verified profile");
                }
                return rules;
            }
        }
    }

    private HostScanner.PreparedScan prepareHostScan(List<File> archives, HostRuleSet rules) throws IOException {
        android.os.Trace.beginSection("DouAi.prepareHostInventory");
        try { return hostInventory.obtain(archives, rules); }
        finally { android.os.Trace.endSection(); }
    }

    private HostScanReport resolveHostScan(HostScanner.PreparedScan prepared, HostScanCache cache,
                                          HostScanner.ProgressListener listener) throws IOException {
        android.os.Trace.beginSection("DouAi.resolveHostScan");
        try { return new HostScanner().scanCached(prepared, cache, listener); }
        finally { android.os.Trace.endSection(); }
    }

    private void publishDiagnostics(HostScanReport report, String failure) {
        Bundle snapshot = new Bundle();
        snapshot.putBoolean("complete", report != null);
        snapshot.putLong("completed_at", System.currentTimeMillis());
        snapshot.putLong("host_scan_millis", hostScanMillis);
        snapshot.putLong("host_java_heap_used_bytes", hostHeapUsedBytes);
        if (failure != null) snapshot.putString("failure", failure);
        if (report != null) {
            snapshot.putString("identity", report.getHostIdentity());
            snapshot.putString("summary", report.summary());
            snapshot.putBoolean("cache_hit", report.isCacheHit());
            int unique = 0;
            int ambiguous = 0;
            int notFound = 0;
            for (com.douai.module.scan.RuleScanResult result : report.getRuleResults()) {
                String prefix = "rule." + result.getRuleId();
                snapshot.putString(prefix + ".status", result.getStatus().name());
                if (result.getStatus() == com.douai.module.scan.RuleScanResult.Status.UNIQUE) unique++;
                else if (result.getStatus() == com.douai.module.scan.RuleScanResult.Status.AMBIGUOUS) ambiguous++;
                else notFound++;
                StringBuilder candidates = new StringBuilder();
                for (com.douai.module.scan.HostCandidate candidate : result.getCandidates()) {
                    if (candidates.length() > 0) candidates.append('\n');
                    candidates.append(candidate);
                }
                snapshot.putString(prefix + ".candidates", candidates.toString());
            }
            snapshot.putInt("unique_count", unique);
            snapshot.putInt("ambiguous_count", ambiguous);
            snapshot.putInt("not_found_count", notFound);
            snapshot.putBoolean("all_rules_unique",
                    !report.getRuleResults().isEmpty() && unique == report.getRuleResults().size());
        }
        scanDiagnostics = snapshot;
        moduleLog(3, TAG, "Scan diagnostics snapshot updated: complete=" + (report != null));
    }

    private synchronized void registerDiagnosticsReceiver(Context hostContext) {
        if (diagnosticsReceiver != null) return;
        diagnosticsReceiver = ScanDiagnosticsChannel.registerHost(hostContext,
                this::diagnosticsSnapshot);
    }

    private synchronized void registerSettingsListener(SharedPreferences preferences) {
        if (hostPreferences == preferences && settingsListener != null) return;
        if (hostPreferences != null && hostPreferences != preferences) closeConfigurationPublication();
        if (configurationPublicationRegistration != null) configurationPublicationRegistration.close();
        if (hostPreferences != null && settingsListener != null) {
            try { hostPreferences.unregisterOnSharedPreferenceChangeListener(settingsListener); }
            catch (RuntimeException ignored) { }
        }
        hostPreferences = preferences;
        configurationPublicationRegistration = ConfigImportTransaction.observe(
                preferences, this, this::onConfigurationImportSettled);
        SharedPreferences.OnSharedPreferenceChangeListener listener = (sharedPreferences, key) ->
                scheduleConfigurationUpdate();
        try {
            preferences.registerOnSharedPreferenceChangeListener(listener);
            settingsListener = listener;
        } catch (RuntimeException exception) {
            settingsListener = null;
            moduleLog(5, TAG, "Live configuration listener unavailable: " + exception.getMessage());
        }
    }

    private void onConfigurationImportSettled() {
        // A replacement ends transient sessions even if its values equal the current snapshot.
        FeedGestureToolsHook tools = feedGestureToolsHook;
        try { if (tools != null) tools.configurationReplaced(); }
        catch (RuntimeException | LinkageError failure) {
            DouAiLog.failure("configuration", "replacement_session_invalidation", failure);
        }
        scheduleConfigurationUpdate();
    }

    private void scheduleConfigurationUpdate() {
        if (hostPreferences != null && ConfigImportTransaction.deferUntilSettled(
                hostPreferences, this, this::scheduleConfigurationUpdate)) return;
        synchronized (hostWorkStateLock) {
            if (configurationUpdatePending) return;
            configurationUpdatePending = true;
        }
        try {
            if (!new Handler(Looper.getMainLooper()).post(() -> {
            hostWorkQueue.submit(() -> {
                synchronized (hostWorkStateLock) { configurationUpdatePending = false; }
                if (hostPreferences != null) updateConfiguration(hostPreferences);
            }).whenComplete((ignored, failure) -> {
                if (failure == null) return;
                synchronized (hostWorkStateLock) { configurationUpdatePending = false; }
                DouAiLog.failure("configuration", "scheduled_publication", failure);
            });
            })) throw new java.util.concurrent.RejectedExecutionException("Configuration reload callback rejected");
        } catch (RuntimeException failure) {
            synchronized (hostWorkStateLock) { configurationUpdatePending = false; }
            DouAiLog.failure("configuration", "schedule_publication", failure);
        }
    }

    private synchronized void updateConfiguration(SharedPreferences preferences) {
        android.os.Trace.beginSection("DouAi.publishConfiguration");
        try { updateConfigurationNow(preferences); }
        finally { android.os.Trace.endSection(); }
    }

    private void updateConfigurationNow(SharedPreferences preferences) {
        ConfigurationSnapshot snapshot;
        try {
            snapshot = ConfigurationSnapshot.readForPublication(preferences, this, this::scheduleConfigurationUpdate);
        } catch (RuntimeException | LinkageError failure) {
            configurationReadStatus = ConfigurationReadStatus.FAILED;
            configurationReadFailureClass = failure.getClass().getName();
            DouAiLog.failure("configuration", "read_snapshot", failure);
            moduleLog(5, TAG, "Configuration read failed; last desired snapshot retained", failure);
            return;
        }
        if (snapshot == null) {
            configurationReadStatus = ConfigurationReadStatus.DEFERRED;
            configurationReadFailureClass = null;
            return;
        }
        boolean initial = desiredConfigurationSnapshot == null;
        ConfigurationChanges changes = ConfigurationChanges.between(lastConfigurationValues, snapshot.values);
        boolean changed = initial || !changes.isEmpty();
        if (changed) {
            // These references express desired state, independently of each consumer's actual completion.
            desiredConfigurationSnapshot = snapshot;
            currentSettings = snapshot.features;
            extendedSettings = snapshot.extended;
            localOptions = snapshot.options;
            lastConfigurationValues = snapshot.values;
            DouAiLog.configRevision("config_revision_pending");
        } else snapshot = desiredConfigurationSnapshot;
        configurationReadStatus = ConfigurationReadStatus.READY;
        configurationReadFailureClass = null;
        DouAiLog.Operation operation = DouAiLog.begin("configuration", initial ? "initial_snapshot" : "preference_publication");
        try {
            operation.stage("desired_snapshot_accepted", "initial=" + initial + ";key_count=" + snapshot.values.size());
            publishConfiguration(snapshot, changes, initial);
            ConfigurationPublication.Snapshot state = configurationPublication.snapshot();
            operation.finish(state.summary == ConfigurationPublication.Summary.SUCCESS
                            ? DouAiLog.Outcome.SUCCESS : DouAiLog.Outcome.UNCONFIRMED,
                    "configuration_desired_published", "revision=" + state.revision + ";consumers=" + state.summary
                            + ";result_scope=local_configuration;feature_business_results=separate");
        } catch (RuntimeException | LinkageError failure) {
            // A publication setup failure is distinct from a read failure and cannot roll back prior consumers.
            operation.error("publication_setup", failure);
            operation.finish(DouAiLog.Outcome.FAILED, "configuration_publication_unavailable", "desired_snapshot_retained=true");
            DouAiLog.failure("configuration", "publication_setup", failure);
        } finally {
            if (changed) enqueueDiagnosticRevision(snapshot);
        }
    }

    private void enqueueDiagnosticRevision(ConfigurationSnapshot snapshot) {
        // Startup hooks can use committed settings before the diagnostics digest is available.
        hostWorkQueue.submit(() -> {
            if (desiredConfigurationSnapshot != snapshot) return;
            String revision = snapshot.options.diagnosticRevision();
            synchronized (this) {
                if (desiredConfigurationSnapshot == snapshot) DouAiLog.configRevision(revision);
            }
        }).whenComplete((ignored, failure) -> {
            if (failure == null) return;
            synchronized (this) {
                if (desiredConfigurationSnapshot == snapshot) DouAiLog.configRevision("config_revision_unavailable");
            }
        });
    }

    /** Rebind late-installed/replaced receivers without rereading mutable preferences or replaying successes. */
    private synchronized void refreshConfigurationBindings() {
        ConfigurationSnapshot snapshot = desiredConfigurationSnapshot;
        if (snapshot == null) return;
        try { publishConfiguration(snapshot, ConfigurationChanges.between(snapshot.values, snapshot.values), false); }
        catch (RuntimeException | LinkageError failure) {
            DouAiLog.failure("configuration", "registration_refresh", failure);
        }
    }

    private void publishConfiguration(ConfigurationSnapshot snapshot, ConfigurationChanges changes, boolean initial) {
        if (configurationPublication == null) {
            Handler main = new Handler(Looper.getMainLooper());
            java.util.concurrent.atomic.AtomicReference<ConfigurationPublication<ConfigurationSnapshot>> owner = new java.util.concurrent.atomic.AtomicReference<>();
            ConfigurationPublication<ConfigurationSnapshot> publication = new ConfigurationPublication<>((task, delay) -> {
                if (!main.postDelayed(task, delay)) throw new java.util.concurrent.RejectedExecutionException("Configuration timer rejected");
                return () -> main.removeCallbacks(task);
            }, ignored -> configurationConsumersChanged(owner.get()));
            owner.set(publication);
            configurationPublication = publication;
        }
        configurationPublication.publish(snapshot.values, snapshot, configurationBindings(changes, initial));
    }

    private void configurationConsumersChanged(ConfigurationPublication<ConfigurationSnapshot> source) {
        ConfigurationPublication.Snapshot state, previous;
        synchronized (this) {
            if (source == null || source != configurationPublication) return;
            previous = configurationPublicationState;
            state = source.snapshot();
            configurationPublicationState = state;
        }
        int applied = 0, failed = 0, waiting = 0, applying = 0;
        for (ConfigurationPublication.NodeSnapshot node : state.nodes.values()) {
            if (node.status == ConfigurationPublication.Status.APPLIED) applied++;
            else if (node.status == ConfigurationPublication.Status.FAILED || node.status == ConfigurationPublication.Status.CLOSED) failed++;
            else if (node.status == ConfigurationPublication.Status.APPLYING) applying++;
            else waiting++;
            ConfigurationPublication.NodeSnapshot before = previous == null ? null : previous.nodes.get(node.id);
            if (before == null || before.desiredRevision != node.desiredRevision || before.appliedRevision != node.appliedRevision
                    || before.status != node.status || before.reason != node.reason || before.attempts != node.attempts) {
                DouAiLog.event("configuration", "consumer_state", node.reason.name(), "consumer=" + node.id
                        + ";desired_revision=" + node.desiredRevision + ";applied_revision=" + node.appliedRevision
                        + ";status=" + node.status + ";attempts=" + node.attempts + ";failure_class=" + node.failureClass);
            }
        }
        DouAiLog.event("configuration", "consumer_publication", state.summary.name(),
                "revision=" + state.revision + ";applied=" + applied + ";applying=" + applying
                        + ";waiting=" + waiting + ";failed=" + failed + ";closed=" + state.closed
                        + ";scope=local_configuration_not_business_results");
    }

    private List<ConfigurationPublication.Binding<ConfigurationSnapshot>> configurationBindings(ConfigurationChanges changes, boolean initial) {
        List<ConfigurationPublication.Binding<ConfigurationSnapshot>> nodes = new ArrayList<>();
        boolean feed = initial || changes.affects(Feature.FEED_FILTER);
        boolean downloads = initial || changes.affects(Feature.DOWNLOAD);
        boolean comments = initial || changes.affects(Feature.COMMENT_TOOLS);
        boolean feedUi = initial || changes.affects(Feature.FEED_UI);
        boolean recall = initial || changes.affects(Feature.MESSAGE_RECALL);
        addConfiguration(nodes, "debug_logging", this, initial || changes.contains(LocalOptions.DEBUG_LOGGING), false, true, s -> {
            boolean wasDebug = DebugLog.isEnabled();
            DebugLog.setEnabled(s.options.enabled(LocalOptions.DEBUG_LOGGING));
            if (initial || wasDebug != DebugLog.isEnabled() || changes.contains(LocalOptions.DEBUG_LOGGING)) {
                DebugHookTrace.reset(tracedFramework);
                moduleLog(3, TAG, "Debug logging " + (DebugLog.isEnabled() ? "enabled; comment_json=automatic; message_json=automatic" : "disabled; mode=basic"));
            }
        });
        HotUpdateHook updates = hotUpdates;
        if (updates != null) addConfiguration(nodes, "hot_updates", updates,
                initial || changes.affects(Feature.HOT_UPDATE), false, true, s -> updates.setOptions(s.options));
        addConfiguration(nodes, "configuration_audit", this, initial || !changes.isEmpty(), false, true,
                s -> { logDebugConfiguration(s.values, changes); publishFeatureLogState(); });
        com.douai.module.feature.LiquidGlassController glass = liquidGlassController;
        nodes.add(configurationBinding("liquid_glass", glass, initial || changes.affects(Feature.THEME), s -> {
            ConfigurationApplyAction prefetch = configurationAction(false, true, () -> {
                    if (com.douai.module.config.LiquidGlassSettings.read(s.options).enabled) {
                        try { com.douai.module.config.HomeUiCustomizationSettings.readEncodedIcons(s.options.text(
                                com.douai.module.config.HomeUiCustomizationSettings.ICONS, "{}")); }
                        catch (RuntimeException | LinkageError ignored) { /* Existing material consumer retains valid icons. */ }
                    }
                });
            ConfigurationApplyAction reconcile = configurationAction(true, true, () -> glass.setOptions(s.options));
            return current -> prefetch.apply(current).thenCompose(ignored -> reconcile.apply(current));
        }));
        NativeFollowLists lists = nativeFollowLists;
        addConfiguration(nodes, "follow_lists", lists, initial || changes.affects(Feature.FOLLOW_LISTS), false, false, s -> lists.setOptions(s.options));
        AutomationDispatcher dispatcher = automationDispatcher;
        addConfiguration(nodes, "automation_dispatcher", dispatcher, initial || changes.affects(Feature.AUTOMATION_DISPATCH), true, false, s -> dispatcher.setOptions(s.options));
        FeedAdFilterHook filter = feedAdFilterHook;
        addConfiguration(nodes, "feed_filter.settings", filter, feed, false, true, s -> filter.setSettings(s.features));
        addConfiguration(nodes, "feed_filter.options", filter, feed, false, true, s -> filter.setOptions(s.options));
        if (!HostAdaptation.is413Or417()) {
            SeenWorkHook seen = seenWorkHook;
            addConfiguration(nodes, "seen_work", seen, feed, false, false, s -> seen.setOptions(s.features.feedFilterEnabled, s.options));
        }
        HostBehaviorHooks behavior = hostBehaviorHooks;
        nodes.add(configurationBinding("host_behavior", behavior, initial || changes.affects(Feature.HOST_BEHAVIOR), s -> behavior.prepareOptions(s.options)));
        FeedGestureToolsHook gesture = feedGestureToolsHook;
        addConfiguration(nodes, "gesture", gesture, initial || changes.affects(Feature.GESTURE), true, false, s -> gesture.setOptions(s.options));
        if (HostAdaptation.currentProfile() == HostAdaptation.PROFILE_417) {
            LocalAnalyticsHook shares = localAnalyticsHook;
            addConfiguration(nodes, "share_reminder", shares, initial || changes.affects(Feature.SHARE_REMINDER),
                    true, true, s -> shares.setShareReminder(s.options.enabled(LocalOptions.SHARE_REMINDER)));
        }
        HomeSidebarGestureHook sidebarGesture = homeSidebarGestureHook;
        addConfiguration(nodes, "sidebar_gesture", sidebarGesture, initial || changes.affects(Feature.SIDEBAR), false, true, s -> sidebarGesture.setOptions(s.options));
        HomeSidebarModuleHook sidebarModule = homeSidebarModuleHook;
        addConfiguration(nodes, "sidebar_module", sidebarModule, initial || changes.affects(Feature.SIDEBAR), true, true, s -> sidebarModule.setOptions(s.options));
        VideoQualityHook quality = videoQualityHook;
        addConfiguration(nodes, "video_quality", quality, initial || changes.affects(Feature.VIDEO_QUALITY), true, true, s -> quality.setOptions(s.options));
        if (CommentAiAnalysisHook.supportsHost(TARGET_PACKAGE, HostAdaptation.currentProfile())) {
            CommentAiAnalysisHook ai = commentAiAnalysisHook;
            nodes.add(configurationBinding("manual_ai", ai, initial || changes.affects(Feature.MANUAL_AI), s -> ai.prepareOptions(s.options)));
        }
        PlaybackBehaviorHooks playback = playbackBehaviorHooks;
        addConfiguration(nodes, "playback", playback, initial || changes.affects(Feature.PLAYBACK), true, true, s -> playback.setOptions(s.options));
        ProfileSpoofHook spoof = profileSpoofHook;
        addConfiguration(nodes, "profile_spoof", spoof, initial || changes.affects(Feature.SPOOF), true, true, s -> spoof.setOptions(s.options));
        NativeMessagingHooks messaging = nativeMessagingHooks;
        // Its optional owned dispatcher is reconciled inline on main; the shared dispatcher is not a hard installation gate.
        addConfiguration(nodes, "native_messaging", messaging, initial || changes.affects(Feature.REPLY) || recall, true, false, s -> messaging.setOptions(s.options));
        RecallHighlightHook highlight = recallHighlightHook;
        nodes.add(configurationBinding("recall_highlight", highlight, recall, s -> highlight.prepareOptions(s.options)));
        DirectMessageSpeechHook directSpeech = directMessageSpeechHook;
        addConfiguration(nodes, "direct_message_speech", directSpeech, initial || changes.affects(Feature.DIRECT_MESSAGE_SPEECH), false, false, s -> directSpeech.setOptions(s.options));
        MediaModelHook media = mediaModelHook;
        addConfiguration(nodes, "media_model", media, initial || changes.affects(Feature.MEDIA_MODEL), false, true, s -> media.setOptions(s.options));
        CommentEnhancementsHook enhancements = commentEnhancementsHook;
        addConfiguration(nodes, "comment_enhancements", enhancements, initial || changes.affects(Feature.COMMENT_ENHANCEMENTS), false, true, s -> enhancements.setOptions(s.options));
        CommentVoiceHook voice = commentVoiceHook;
        addConfiguration(nodes, "comment_voice", voice, initial || changes.affects(Feature.COMMENT_VOICE), false, false, s -> voice.setOptions(s.options));
        NativeCommentSpeechHook nativeSpeech = nativeCommentSpeechHook;
        addConfiguration(nodes, "native_comment_speech", nativeSpeech, initial || changes.affects(Feature.NATIVE_COMMENT_SPEECH), true, false, s -> nativeSpeech.setOptions(s.options));
        HashLongPressVoiceHook hash = hashLongPressVoiceHook;
        addConfiguration(nodes, "hash_long_press_voice", hash, initial || changes.contains(LocalOptions.HASH_LONG_PRESS_VOICE), true, true, s -> hash.setOptions(s.options));
        AutoLikeHook like = autoLikeHook;
        addConfiguration(nodes, "auto_like", like, initial || changes.affects(Feature.AUTO_LIKE), false, false, s -> like.setSettings(s.features));
        AutoFollowHook follow = autoFollowHook;
        addConfiguration(nodes, "auto_follow", follow, initial || changes.affects(Feature.AUTO_FOLLOW), false, false, s -> follow.setSettings(s.features));
        AutoPlayHook autoPlay = autoPlayHook;
        addConfiguration(nodes, "auto_play", autoPlay, initial || changes.affects(Feature.AUTO_PLAY), true, false, s -> autoPlay.setSettings(s.extended, s.options));
        AutoCommentHook autoComment = autoCommentDraftHook;
        nodes.add(configurationBinding("auto_comment", autoComment, initial || changes.affects(Feature.COMMENT_AUTOMATION), s -> autoComment.prepareOptions(s.options), "automation_dispatcher"));
        CommentReplyHook reply = commentReplyHook;
        nodes.add(configurationBinding("comment_reply", reply, initial || changes.affects(Feature.COMMENT_REPLY), s -> reply.prepareOptions(s.options), "automation_dispatcher"));
        CommentReplyHook danmaku = danmakuReplyHook;
        if (hostProfile == HostAdaptation.PROFILE_417) {
            nodes.add(configurationBinding("danmaku_reply", danmaku, initial || changes.affects(Feature.COMMENT_REPLY),
                    s -> danmaku.prepareOptions(s.options), "automation_dispatcher"));
        }
        AutoMessageDraftHook autoMessage = autoMessageDraftHook;
        addConfiguration(nodes, "auto_message", autoMessage, initial || changes.affects(Feature.AUTO_MESSAGE), false, true, s -> autoMessage.setSettings(s.features, s.extended));
        CommentToolsHook tools = commentToolsHook;
        addConfiguration(nodes, "comment_tools.settings", tools, comments, true, false, s -> tools.setSettings(s.extended));
        addConfiguration(nodes, "comment_tools.reading", tools, comments, true, false, s -> {
            HostAdaptation.Profile profile = HostAdaptation.currentProfile();
            tools.setReadingOptions(
                    LoadedCommentSearchHook.supportsTranscript(profile) && s.options.enabled("comment_transcript_enabled"),
                    LoadedCommentSearchHook.supportsLoadedSearch(profile) && s.options.enabled("loaded_comment_search_enabled"));
        });
        LoadedCommentSearchHook search = loadedCommentSearchHook;
        nodes.add(configurationBinding("loaded_comment_search", search, comments,
                s -> search.prepareOptions(s.options.enabled("loaded_comment_search_enabled"), s.options.enabled("comment_transcript_enabled"))));
        ImmersiveModeController immersive = immersiveModeController;
        addConfiguration(nodes, "immersive", immersive, initial || changes.affects(Feature.IMMERSIVE), true, true, s -> immersive.setSettings(s.extended));
        HomeNavigationHideController navigation = homeNavigationHideController;
        addConfiguration(nodes, "home_navigation", navigation, feedUi, true, true, s -> navigation.setSettings(s.extended));
        DownloadActionHook download = downloadActionHook;
        addConfiguration(nodes, "download.settings", download, downloads, true, true, s -> download.setSettings(s.features));
        addConfiguration(nodes, "download.options", download, downloads, true, false, s -> download.setOptions(s.options));
        VersionInfoHook version = versionInfoHook;
        addConfiguration(nodes, "version_info", version, initial || changes.affects(Feature.VERSION), false, true, s -> version.setSettings(s.extended));
        FeedUiHideHook ui = feedUiHideHook;
        nodes.add(configurationBinding("feed_ui", ui, feedUi, s -> ui.prepareSettings(s.extended)));
        RefreshConfirmHook refresh = refreshConfirmHook;
        addConfiguration(nodes, "refresh", refresh, initial || changes.affects(Feature.REFRESH), false, true, s -> refresh.setSettings(s.extended));
        return nodes;
    }

    private ConfigurationPublication.Binding<ConfigurationSnapshot> configurationBinding(String id, Object receiver,
            boolean affected, java.util.function.Function<ConfigurationSnapshot, ConfigurationApplyAction> prepare, String... dependencies) {
        ConfigurationConsumerOwner owner = configurationConsumerOwner(id, receiver);
        return new ConfigurationPublication.Binding<>(id, receiver, affected, java.util.Arrays.asList(dependencies), snapshot -> {
            if (owner.failure.get() != null) return current -> failedConfiguration(owner.failure.get());
            ConfigurationApplyAction action = prepare.apply(snapshot);
            return current -> {
                if (owner.failure.get() != null) return failedConfiguration(owner.failure.get());
                java.util.concurrent.CompletionStage<Void> completion;
                try { completion = action.apply(current); }
                catch (Throwable failure) { completion = failedConfiguration(failure); }
                completion.whenComplete((ignored, failure) -> {
                    while ((failure instanceof java.util.concurrent.CompletionException || failure instanceof java.util.concurrent.ExecutionException)
                            && failure.getCause() != null && failure.getCause() != failure) failure = failure.getCause();
                    if (failure instanceof ConfigurationApplyAction.PermanentFailure) {
                        owner.failure.compareAndSet(null, (ConfigurationApplyAction.PermanentFailure) failure);
                    }
                });
                return completion;
            };
        });
    }

    private void addConfiguration(List<ConfigurationPublication.Binding<ConfigurationSnapshot>> nodes, String id,
            Object receiver, boolean affected, boolean main, boolean retrySafe,
            java.util.function.Consumer<ConfigurationSnapshot> apply) {
        ConfigurationConsumerOwner owner = configurationConsumerOwner(id, receiver);
        nodes.add(configurationBinding(id, receiver, affected, snapshot -> configurationAction(main, retrySafe, () -> {
            if (owner.failure.get() != null) throw owner.failure.get();
            try { apply.accept(snapshot); }
            catch (RuntimeException | Error failure) {
                if (retrySafe) throw failure;
                ConfigurationApplyAction.PermanentFailure unknown = failure instanceof ConfigurationApplyAction.PermanentFailure
                        ? (ConfigurationApplyAction.PermanentFailure) failure
                        : new ConfigurationApplyAction.PermanentFailure("Local consumer effect is unresolved", failure);
                // Record at the mutation boundary even if the original attempt future was already cancelled.
                owner.failure.compareAndSet(null, unknown);
                throw unknown;
            }
        })));
    }

    private ConfigurationConsumerOwner configurationConsumerOwner(String id, Object receiver) {
        return configurationConsumerOwners.compute(id, (ignored, old) ->
                old != null && old.receiver == receiver ? old : new ConfigurationConsumerOwner(receiver));
    }

    private static java.util.concurrent.CompletableFuture<Void> failedConfiguration(Throwable failure) {
        // CompletableFuture.failedFuture is Android 31+, while this module also supports Android 28–30.
        java.util.concurrent.CompletableFuture<Void> completion = new java.util.concurrent.CompletableFuture<>();
        completion.completeExceptionally(failure);
        return completion;
    }

    /** Thread handoff is pending until the guarded local body actually returns; no business work is awaited. */
    private ConfigurationApplyAction configurationAction(boolean mainThread, boolean retrySafe, Runnable mutation) {
        java.util.concurrent.atomic.AtomicBoolean applied = new java.util.concurrent.atomic.AtomicBoolean();
        java.util.concurrent.atomic.AtomicReference<ConfigurationApplyAction.PermanentFailure> permanent = new java.util.concurrent.atomic.AtomicReference<>();
        return current -> {
            java.util.concurrent.CompletableFuture<Void> completion = new java.util.concurrent.CompletableFuture<>();
            Runnable task = () -> {
                if (completion.isDone() || !current.getAsBoolean()) { completion.cancel(false); return; }
                try {
                    if (permanent.get() != null) throw permanent.get();
                    if (!applied.get()) {
                        mutation.run();
                        // An ACK deadline may expire after a successful body; do not replay that local effect.
                        applied.set(true);
                    }
                    if (current.getAsBoolean()) completion.complete(null); else completion.cancel(false);
                } catch (Throwable failure) {
                    if (!retrySafe && !(failure instanceof ConfigurationApplyAction.PermanentFailure)) {
                        ConfigurationApplyAction.PermanentFailure unknown = new ConfigurationApplyAction.PermanentFailure(
                                "Local configuration mutation has an unknown partial effect", failure);
                        permanent.compareAndSet(null, unknown);
                        failure = unknown;
                    }
                    completion.completeExceptionally(failure);
                }
            };
            try {
                if (mainThread) {
                    if (Looper.myLooper() == Looper.getMainLooper()) task.run();
                    else {
                        Handler main = new Handler(Looper.getMainLooper());
                        completion.whenComplete((ignored, failure) -> { if (completion.isCancelled()) main.removeCallbacks(task); });
                        if (!main.post(task)) completion.completeExceptionally(new java.util.concurrent.RejectedExecutionException("Main configuration callback rejected"));
                    }
                } else if (hostWorkQueue.isWorkerThread()) task.run();
                else hostWorkQueue.submit(task).whenComplete((ignored, failure) -> {
                    if (failure != null) completion.completeExceptionally(failure);
                });
            } catch (Throwable failure) { completion.completeExceptionally(failure); }
            return completion;
        };
    }

    private void closeConfigurationPublication() {
        ConfigurationPublication<ConfigurationSnapshot> publication = configurationPublication;
        if (publication != null) publication.close();
        configurationPublication = null;
        desiredConfigurationSnapshot = null;
    }

    private java.util.concurrent.CompletableFuture<Void> installFeatureHooksIfReady() {
        // Package-ready and scan-ready can overlap. Keep both readiness checks in queue order;
        // coalescing a still-running "dependencies pending" check would lose the later ready event.
        java.util.concurrent.CompletableFuture<Void> installation =
                hostWorkQueue.submit(this::installFeatureHooksIfReadyOnWorker);
        installation.whenComplete((ignored, failure) -> {
            if (failure != null) DouAiLog.failure("module_startup", "scheduled_installation", failure);
        });
        return installation;
    }

    private void installFeatureHooksIfReadyOnWorker() {
        android.os.Trace.beginSection("DouAi.installFeatureHooks");
        try { installFeatureHooksIfReadyNow(); }
        finally { android.os.Trace.endSection(); }
    }

    private String installationDependencies() {
        return "scan=" + (hostScanReport != null) + ";classloader=" + (hostClassLoader != null)
                + ";context=" + (targetContext != null) + ";configuration=" + configurationReady;
    }

    private void installFeatureHooksIfReadyNow() {
        if (hostScanReport == null || hostClassLoader == null || targetContext == null || !configurationReady) {
            android.os.Trace.beginSection("DouAi.dependenciesPending");
            try {
                // Full configuration and installation snapshots follow on their own completion paths.
                DouAiLog.event("module_startup", "feature_install_gate", "dependencies_pending",
                        installationDependencies() + ";early_hooks=" + (hostBehaviorHooks != null)
                                + ";quality_hooks=" + (videoQualityHook != null && videoQualityHook.isActive()));
            } finally { android.os.Trace.endSection(); }
            return;
        }
        android.os.Trace.beginSection("DouAi.installServices");
        try { installHostServices(); }
        finally { android.os.Trace.endSection(); }
        android.os.Trace.beginSection("DouAi.installFeedAndActions");
        try { installFeedAndActions(); }
        finally { android.os.Trace.endSection(); }
        if (targetContext != null) installAdditionalHooks();
    }

    private void installHostServices() {
        if (HostAdaptation.PROFILE_410.equals(HostAdaptation.currentProfile())) {
            try {
                if (seenWorkHook == null) {
                    seenWorkHook = SeenWorkHook.install(hookFramework(), hostScanReport, hostClassLoader, targetContext,
                            () -> hostUiController == null ? null : hostUiController.getResumedActivity(),
                            message -> moduleLog(3, TAG, message));
                }
                if (seenWorkHook != null && desiredConfigurationSnapshot == null) {
                    seenWorkHook.setOptions(currentSettings.feedFilterEnabled, localOptions);
                }
            } catch (Throwable failure) { DouAiLog.failure("feed_filter", "seen_work_installation", failure); }
        }
        if (LoadedCommentSearchHook.supportsLoadedSearch(HostAdaptation.currentProfile())) {
            try {
                if (loadedCommentSearchHook == null) {
                    loadedCommentSearchHook = LoadedCommentSearchHook.install(hookFramework(), hostClassLoader,
                            message -> moduleLog(3, TAG, message));
                }
                if (loadedCommentSearchHook != null && desiredConfigurationSnapshot == null) loadedCommentSearchHook.setOptions(
                        localOptions.enabled("loaded_comment_search_enabled"), localOptions.enabled("comment_transcript_enabled"));
            } catch (Throwable failure) { DouAiLog.failure("comment_tools", "loaded_search_installation", failure); }
        }
        if (localAnalyticsHook == null) {
            try {
                localAnalyticsHook = LocalAnalyticsHook.install(hookFramework(), hostScanReport, hostClassLoader,
                        targetContext, message -> moduleLog(3, TAG, message));
                localAnalyticsHookFailure = null;
                if (desiredConfigurationSnapshot == null) {
                    localAnalyticsHook.setShareReminder(localOptions.enabled(LocalOptions.SHARE_REMINDER));
                }
                Activity resumed = hostUiController == null ? null : hostUiController.getResumedActivity();
                if (resumed != null) {
                    LocalAnalyticsHook installed = localAnalyticsHook;
                    new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> {
                        try {
                            if (localAnalyticsHook == installed && hostUiController != null
                                    && hostUiController.getResumedActivity() == resumed) installed.onActivityResumed(resumed);
                        } catch (Throwable failure) { DouAiLog.failure("local_analytics", "activity_resume", failure); }
                    });
                }
            } catch (Throwable failure) {
                localAnalyticsHookFailure = HostAdaptationDiagnostics.installationFailure(failure);
                DouAiLog.failure("local_analytics", "installation", failure);
                moduleLog(5, TAG, "Local analytics hook unavailable: " + localAnalyticsHookFailure);
            }
        }
        if (nativeFollowLists == null) {
            try {
                nativeFollowLists = NativeFollowLists.install(hostClassLoader, hostScanReport, localOptions,
                        message -> moduleLog(3, TAG, message));
            } catch (Throwable failure) { DouAiLog.failure("follow_lists", "installation", failure); }
        }
        if (automationDispatcher == null) {
            AutomationDispatcher candidate = null;
            try {
                candidate = new AutomationDispatcher(targetContext, message -> moduleLog(3, TAG, message));
                if (desiredConfigurationSnapshot == null) candidate.setOptions(localOptions);
                automationDispatcher = candidate;
                refreshConfigurationBindings();
                Activity resumed = hostUiController == null ? null : hostUiController.getResumedActivity();
                if (resumed != null) {
                    AutomationDispatcher installed = candidate;
                    if (!new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> {
                        try {
                            if (automationDispatcher == installed && hostUiController != null
                                    && hostUiController.getResumedActivity() == resumed) installed.onActivityResumed(resumed);
                        } catch (Throwable failure) { DouAiLog.failure("automation_dispatch", "activity_resume", failure); }
                    })) {
                        throw new IllegalStateException("Main looper rejected automation dispatcher resume");
                    }
                }
            } catch (Throwable failure) {
                if (automationDispatcher == candidate) automationDispatcher = null;
                if (candidate != null) {
                    try { candidate.close(); }
                    catch (Throwable cleanupFailure) { if (cleanupFailure != failure) failure.addSuppressed(cleanupFailure); }
                }
                DouAiLog.failure("automation_dispatch", "installation", failure);
            }
        }
    }

    private void installFeedAndActions() {
        HostUiController ui = hostUiController;
        if (ui != null) {
            try {
                ui.setSettingsPageTargets(resolveHookClass("host_settings_activity"),
                        resolveHookClass("host_settings_scroll"));
            } catch (Exception failure) {
                DouAiLog.failure("settings_entry", "installation", failure);
                moduleLog(5, TAG, "Native settings entry unavailable: " + failure.getMessage());
            }
        }
        if (feedAdFilterHook == null) {
            try {
                FeedAdFilterHook hook = FeedAdFilterHook.install(hookFramework(), hostScanReport,
                        hostClassLoader, currentSettings,
                        message -> moduleLog(3, TAG, message));
                feedAdFilterHook = hook;
                hook.setOptions(localOptions);
                feedHookFailure = null;
                moduleLog(3, TAG, "Feed response filter hook installed; enabled="
                        + hasActiveFeedFilters(currentSettings));
            } catch (Throwable failure) {
                feedHookFailure = failure.getMessage() == null
                        ? failure.getClass().getSimpleName() : failure.getMessage();
                DouAiLog.failure("feed_filter", "installation", failure);
                moduleLog(6, TAG, "Feed response filter hook installation failed", failure);
            }
        }
        if (downloadActionHook == null) {
            try {
                java.lang.reflect.Method moduleName = resolveHookMethod("download_native_module_name");
                java.lang.reflect.Method viewFactory = resolveHookMethod("download_native_view_factory");
                java.lang.reflect.Method nativeClick = resolveHookMethod("download_native_click");
                downloadActionHook = DownloadActionHook.install(hookFramework(), moduleName, viewFactory,
                        nativeClick, currentSettings,
                        message -> moduleLog(3, TAG, message));
                downloadHookFailure = null;
                moduleLog(3, TAG, "Native download row extension installed; enabled="
                        + currentSettings.downloadEnabled);
            } catch (Throwable failure) {
                downloadHookFailure = failure.getMessage() == null
                        ? failure.getClass().getSimpleName() : failure.getMessage();
                DouAiLog.failure("download", "installation", failure);
                moduleLog(6, TAG, "Native download row extension installation failed", failure);
            }
        }
        if (versionInfoHook == null) {
            try {
                versionInfoHook = VersionInfoHook.install(hookFramework(), hostClassLoader, extendedSettings,
                        message -> moduleLog(3, TAG, message));
                versionHookFailure = null;
                moduleLog(3, TAG, "PackageManager version hook installed; enabled="
                        + (extendedSettings != null && extendedSettings.spoofVersion));
            } catch (Throwable failure) {
                versionHookFailure = failure.getMessage() == null
                        ? failure.getClass().getSimpleName() : failure.getMessage();
                DouAiLog.failure("version", "installation", failure);
                moduleLog(6, TAG, "PackageManager version hook installation failed", failure);
            }
        }
        if (feedUiHideHook == null) {
            try {
                feedUiHideHook = FeedUiHideHook.install(hookFramework(), hostScanReport, hostClassLoader,
                        targetContext, extendedSettings, message -> moduleLog(3, TAG, message));
                feedUiHookFailure = null;
                moduleLog(3, TAG, "Feed UI visibility hook installed; enabled="
                        + (extendedSettings != null && extendedSettings.hideInterface));
            } catch (Throwable failure) {
                feedUiHookFailure = failure.getMessage() == null
                        ? failure.getClass().getSimpleName() : failure.getMessage();
                DouAiLog.failure("feed_ui", "installation", failure);
                moduleLog(6, TAG, "Feed UI visibility hook installation failed", failure);
            }
        }
        if (refreshConfirmHook == null) {
            try {
                refreshConfirmHook = RefreshConfirmHook.install(hookFramework(), hostScanReport,
                        hostClassLoader, extendedSettings, message -> moduleLog(3, TAG, message));
                refreshHookFailure = null;
                moduleLog(3, TAG, "Home refresh confirmation hook installed; enabled="
                        + (extendedSettings != null && extendedSettings.confirmRefresh));
            } catch (Throwable failure) {
                refreshHookFailure = failure.getMessage() == null
                        ? failure.getClass().getSimpleName() : failure.getMessage();
                DouAiLog.failure("refresh_confirm", "installation", failure);
                moduleLog(6, TAG, "Home refresh confirmation hook installation failed", failure);
            }
        }
        if (autoLikeHook == null) {
            try {
                autoLikeHook = AutoLikeHook.install(hookFramework(), hostScanReport, hostClassLoader,
                        currentSettings, message -> moduleLog(3, TAG, message));
                autoLikeHookFailure = null;
                moduleLog(3, TAG, "Auto-like host action hook installed; enabled="
                        + (currentSettings.automationEnabled && currentSettings.autoLikeEnabled));
            } catch (Throwable failure) {
                autoLikeHookFailure = failure.getMessage() == null
                        ? failure.getClass().getSimpleName() : failure.getMessage();
                DouAiLog.failure("auto_like", "installation", failure);
                moduleLog(6, TAG, "Auto-like host action hook installation failed", failure);
            }
        }
        if (autoFollowHook == null) {
            try {
                autoFollowHook = AutoFollowHook.install(hookFramework(), hostScanReport, hostClassLoader,
                        currentSettings, message -> moduleLog(3, TAG, message));
                autoFollowHookFailure = null;
                moduleLog(3, TAG, "Auto-follow native action hook installed; enabled="
                        + (currentSettings.automationEnabled && currentSettings.autoFollowEnabled));
            } catch (Throwable failure) {
                autoFollowHookFailure = failure.getMessage() == null
                        ? failure.getClass().getSimpleName() : failure.getMessage();
                DouAiLog.failure("auto_follow", "installation", failure);
                moduleLog(6, TAG, "Auto-follow native action hook installation failed", failure);
            }
        }
        if (autoPlayHook == null) {
            try {
                autoPlayHook = AutoPlayHook.install(hookFramework(), hostScanReport, hostClassLoader,
                        targetContext, extendedSettings, localOptions, message -> moduleLog(3, TAG, message));
                autoPlayHookFailure = null;
                moduleLog(3, TAG, "DouAi directional auto-slide hook installed; enabled="
                        + (extendedSettings != null && extendedSettings.autoPlay));
            } catch (Throwable failure) {
                autoPlayHookFailure = failure.getMessage() == null
                        ? failure.getClass().getSimpleName() : failure.getMessage();
                DouAiLog.failure("auto_play", "installation", failure);
                moduleLog(6, TAG, "DouAi auto-slide hook installation failed", failure);
            }
        }
        if (autoCommentDraftHook == null) {
            if (automationDispatcher == null) {
                autoCommentDraftHookFailure = "dispatcher_unavailable";
                DouAiLog.event("auto_comment", "installation", "dependency_unavailable", "dependency=automation_dispatcher");
            } else try {
                autoCommentDraftHook = AutoCommentHook.install(hookFramework(), hostScanReport,
                        hostClassLoader, targetContext, localOptions, automationDispatcher,
                        message -> moduleLog(3, TAG, message));
                autoCommentDraftHookFailure = null;
                moduleLog(3, TAG, "Native automatic comment hook installed; enabled="
                        + localOptions.enabled("native_auto_comment"));
            } catch (Throwable failure) {
                autoCommentDraftHookFailure = failure.getMessage() == null
                        ? failure.getClass().getSimpleName() : failure.getMessage();
                DouAiLog.failure("auto_comment", "installation", failure);
                moduleLog(6, TAG, "Native automatic comment hook installation failed", failure);
            }
        }
        if (commentReplyHook == null) {
            if (automationDispatcher == null) {
                commentReplyHookFailure = "dispatcher_unavailable";
                DouAiLog.event("comment_reply", "installation", "dependency_unavailable", "dependency=automation_dispatcher");
            } else try {
                commentReplyHook = CommentReplyHook.install(hookFramework(), hostScanReport, hostClassLoader,
                        targetContext, localOptions, automationDispatcher, message -> moduleLog(3, TAG, message));
                commentReplyHookFailure = null;
                Activity resumed = hostUiController == null ? null : hostUiController.getResumedActivity();
                if (resumed != null) {
                    CommentReplyHook installed = commentReplyHook;
                    new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> {
                        try {
                            if (commentReplyHook == installed && hostUiController != null
                                    && hostUiController.getResumedActivity() == resumed) installed.onActivityResumed(resumed);
                        } catch (Throwable failure) { DouAiLog.failure("comment_reply", "activity_resume", failure); }
                    });
                }
            } catch (Throwable failure) {
                commentReplyHookFailure = HostAdaptationDiagnostics.installationFailure(failure);
                DouAiLog.failure("comment_reply", "installation", failure);
                moduleLog(6, TAG, "Comment reply hook installation failed: " + commentReplyHookFailure);
            }
        }
        if (hostProfile == HostAdaptation.PROFILE_417 && danmakuReplyHook == null && automationDispatcher != null) {
            try {
                CommentReplyHook installed = CommentReplyHook.installDanmaku(hookFramework(), hostScanReport,
                        hostClassLoader, targetContext, localOptions, automationDispatcher, message -> moduleLog(3, TAG, message));
                danmakuReplyHook = installed;
                danmakuReplyHookFailure = null;
                Activity resumed = hostUiController == null ? null : hostUiController.getResumedActivity();
                if (resumed != null) new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> {
                    if (danmakuReplyHook == installed && hostUiController != null
                            && hostUiController.getResumedActivity() == resumed) installed.onActivityResumed(resumed);
                });
            } catch (Exception | LinkageError failure) {
                danmakuReplyHookFailure = HostAdaptationDiagnostics.installationFailure(failure);
                DouAiLog.failure("danmaku_reply", "installation", failure);
            }
        }
        if (autoMessageDraftHook == null) {
            try {
                autoMessageDraftHook = AutoMessageDraftHook.install(hookFramework(), hostScanReport,
                        hostClassLoader, currentSettings, extendedSettings,
                        message -> moduleLog(3, TAG, message));
                autoMessageDraftHookFailure = null;
                moduleLog(3, TAG, "Native single-chat draft hook installed; enabled="
                        + (currentSettings.automationEnabled && currentSettings.autoMessageEnabled));
            } catch (Throwable failure) {
                autoMessageDraftHookFailure = failure.getMessage() == null
                        ? failure.getClass().getSimpleName() : failure.getMessage();
                DouAiLog.failure("auto_message", "installation", failure);
                moduleLog(6, TAG, "Native single-chat plain-text draft hook installation failed", failure);
            }
        }
        if (commentToolsHook == null) {
            try {
                commentToolsHook = CommentToolsHook.install(hookFramework(), hostScanReport, hostClassLoader,
                        extendedSettings, message -> moduleLog(3, TAG, message));
                HostAdaptation.Profile profile = HostAdaptation.currentProfile();
                if (desiredConfigurationSnapshot == null) commentToolsHook.setReadingOptions(
                        LoadedCommentSearchHook.supportsTranscript(profile) && localOptions.enabled("comment_transcript_enabled"),
                        LoadedCommentSearchHook.supportsLoadedSearch(profile) && localOptions.enabled("loaded_comment_search_enabled"));
                commentToolsHookFailure = null;
                moduleLog(3, TAG, "Comment long-press tools hook installed");
            } catch (Throwable failure) {
                commentToolsHookFailure = failure.getMessage() == null
                        ? failure.getClass().getSimpleName() : failure.getMessage();
                DouAiLog.failure("comment_tools", "installation", failure);
                moduleLog(6, TAG, "Comment long-press tools hook installation failed", failure);
            }
        }
        ensureImmersiveModeController(targetContext, extendedSettings);
        if (homeNavigationHideController == null && targetContext != null) {
            try {
                homeNavigationHideController = HomeNavigationHideController.install(targetContext,
                        extendedSettings, resolveHookClass("component_top_navigation"),
                        resolveHookClass("component_bottom_navigation"), message -> moduleLog(3, TAG, message));
                Activity activity = ui == null ? null : ui.getResumedActivity();
                if (activity != null) homeNavigationHideController.onActivityResumed(activity);
                FeedUiHideHook feedUi = feedUiHideHook;
                if (feedUi != null) {
                    HomeNavigationHideController navigation = homeNavigationHideController;
                    feedUi.setComponentVisibilityListener(navigation::setTemporarilyShown);
                }
            } catch (Throwable failure) {
                DouAiLog.failure("home_navigation", "installation", failure);
                moduleLog(6, TAG, "Home navigation visibility controller installation failed", failure);
            }
        }
    }

    private void installAdditionalHooks() {
        android.os.Trace.beginSection("DouAi.installSearchAndSidebar");
        try { installSearchAndSidebar(); }
        finally { android.os.Trace.endSection(); }
        android.os.Trace.beginSection("DouAi.installPlaybackAndMessaging");
        try { installPlaybackAndMessaging(); }
        finally { android.os.Trace.endSection(); }
        if (!additionalInitialized) moduleLog(3, TAG, "Host features ready; installation failures are reported separately");
        additionalInitialized = true;
        refreshConfigurationBindings();
        publishFeatureLogState();
    }

    private void installSearchAndSidebar() {
        ensureLiquidGlassController(targetContext);
        if (downloadActionHook != null && desiredConfigurationSnapshot == null) {
            try {
                downloadActionHook.setOptions(localOptions);
                downloadHookFailure = null;
            } catch (Throwable failure) {
                downloadHookFailure = HostAdaptationDiagnostics.installationFailure(failure);
                DouAiLog.failure("download", "installation_options", failure);
            }
        }
        if (HostDouyinSearch.supports(HostAdaptation.currentProfile())) {
            if (!manualAiSearchResolved) {
                try {
                    manualAiSearch = HostDouyinSearch.create(hostClassLoader, HostAdaptation.currentProfile());
                    manualAiSearchFailure = null;
                } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
                    manualAiSearchFailure = HostAdaptationDiagnostics.installationFailure(unavailable);
                    DouAiLog.failure("manual_ai_search", "installation", unavailable);
                }
                manualAiSearchResolved = true;
            }
        }
        if (CommentAiAnalysisHook.supportsHost(TARGET_PACKAGE, HostAdaptation.currentProfile())) {
            if (commentAiAnalysisHook == null) {
                try {
                    commentAiAnalysisHook = CommentAiAnalysisHook.install(hookFramework(), hostClassLoader,
                            targetContext, localOptions, () -> {
                                LocalOptions snapshot = localOptions;
                                AiModelSettings models = AiModelSettings.read(snapshot);
                                String selected = snapshot.text(CommentAiSettings.MODEL_ID, "");
                                return selected.isEmpty() ? models : models.activate(selected);
                            }, manualAiSearch, message -> moduleLog(3, TAG, message));
                    commentAiAnalysisFailure = null;
                } catch (Exception | LinkageError unavailable) {
                    commentAiAnalysisFailure = HostAdaptationDiagnostics.installationFailure(unavailable);
                    DouAiLog.failure("comment_ai", "installation", unavailable);
                }
            }
        }
        HostAdaptation.Profile profile = HostAdaptation.currentProfile();
        if (HomeSidebarGestureHook.supports(profile) && homeSidebarGestureHook == null) {
            try {
                homeSidebarGestureHook = HomeSidebarGestureHook.install(
                        hookFramework(), hostClassLoader, localOptions, message -> moduleLog(3, TAG, message));
                homeSidebarFailure = null;
            } catch (Exception | LinkageError unavailable) {
                homeSidebarFailure = HostAdaptationDiagnostics.installationFailure(unavailable);
                DouAiLog.failure("home_sidebar", "gesture_installation", unavailable);
            }
        }
        HomeSidebarGestureHook sidebarGesture = homeSidebarGestureHook;
        HostUiController sidebarUi = hostUiController;
        if (HomeSidebarModuleHook.supports(profile) && homeSidebarModuleHook == null
                && sidebarGesture != null && sidebarUi != null) {
            try {
                homeSidebarModuleHook = HomeSidebarModuleHook.install(hookFramework(), hostClassLoader,
                        localOptions, (owner, id) -> {
                            if (com.douai.module.config.SidebarSettings.isFeedAction(id)) {
                                FeedGestureToolsHook tools = feedGestureToolsHook;
                                if (tools != null) tools.launchAction(owner, id);
                                else android.widget.Toast.makeText(owner, "当前作品工具尚未就绪", android.widget.Toast.LENGTH_SHORT).show();
                            } else sidebarUi.showSidebarEntry(owner, id);
                        }, sidebarGesture::closeSidebar, message -> moduleLog(3, TAG, message));
                homeSidebarFailure = null;
            } catch (Exception | LinkageError unavailable) {
                homeSidebarFailure = HostAdaptationDiagnostics.installationFailure(unavailable);
                DouAiLog.failure("home_sidebar", "shortcuts_installation", unavailable);
            }
        }
    }

    private void installPlaybackAndMessaging() {
        ensureVideoQualityHook(hostApplicationCreated);
        // Startup gates can also be installed synchronously before Application.onCreate.
        synchronized (this) {
            if (hostBehaviorHooks == null) {
                try {
                    hostBehaviorHooks = HostBehaviorHooks.install(hookFramework(), hostScanReport, hostClassLoader,
                            targetContext, localOptions, message -> moduleLog(3, TAG, message));
                } catch (Throwable failure) {
                    DouAiLog.failure("host_behavior", "installation", failure);
                    moduleLog(6, TAG, "Host behavior hooks failed", failure);
                }
            }
        }
        if (playbackBehaviorHooks == null) {
            try {
                playbackBehaviorHooks = PlaybackBehaviorHooks.install(hookFramework(), hostScanReport, hostClassLoader,
                        targetContext, localOptions, message -> moduleLog(3, TAG, message));
            } catch (Throwable failure) {
                DouAiLog.failure("auto_speed", "installation", failure);
                moduleLog(6, TAG, "Playback behavior hooks failed", failure);
            }
        }
        if (profileSpoofHook == null) {
            try {
                profileSpoofHook = ProfileSpoofHook.install(hookFramework(), hostScanReport, hostClassLoader,
                        targetContext, localOptions, message -> moduleLog(3, TAG, message));
            } catch (Throwable failure) { moduleLog(6, TAG, "Profile display hook failed", failure); }
        }
        if (nativeMessagingHooks == null) {
            try {
                nativeMessagingHooks = NativeMessagingHooks.install(hookFramework(), hostScanReport, hostClassLoader,
                        targetContext, localOptions, message -> moduleLog(3, TAG, message), automationDispatcher);
            } catch (Throwable failure) {
                DouAiLog.failure("native_auto_reply", "installation", failure);
                moduleLog(6, TAG, "Native messaging hooks failed", failure);
            }
        }
        if (recallHighlightHook == null) {
            try {
                recallHighlightHook = RecallHighlightHook.install(hookFramework(), hostScanReport, hostClassLoader,
                        targetContext, localOptions, message -> moduleLog(3, TAG, message));
            } catch (Throwable failure) { moduleLog(6, TAG, "Recall background hook failed", failure); }
        }
        if (mediaModelHook == null) {
            try {
                mediaModelHook = MediaModelHook.install(hookFramework(), hostScanReport, hostClassLoader,
                        localOptions, message -> moduleLog(3, TAG, message));
            } catch (Throwable failure) { moduleLog(6, TAG, "Media presentation hooks failed", failure); }
        }
        if (commentEnhancementsHook == null) {
            try {
                commentEnhancementsHook = CommentEnhancementsHook.install(hookFramework(), hostScanReport, hostClassLoader,
                        localOptions, message -> moduleLog(3, TAG, message));
            } catch (Throwable failure) { moduleLog(6, TAG, "Comment publishing enhancement failed", failure); }
        }
        if (commentVoiceHook == null) {
            try {
                commentVoiceHook = CommentVoiceHook.install(hookFramework(), hostScanReport, hostClassLoader,
                        localOptions, message -> moduleLog(3, TAG, message));
                commentVoiceHook.setContext(targetContext);
            } catch (Throwable failure) { moduleLog(6, TAG, "Comment voice replacement failed", failure); }
        }
        if (nativeCommentSpeechHook == null) {
            NativeCommentSpeechHook candidate = null;
            try {
                candidate = NativeCommentSpeechHook.install(hookFramework(), hostScanReport, hostClassLoader,
                        localOptions, message -> moduleLog(3, TAG, message));
                candidate.setAutomaticPublishGuard(model -> autoCommentDraftHook != null && autoCommentDraftHook.ownsPublish(model)
                        || commentReplyHook != null && commentReplyHook.ownsPublish(model));
                candidate.setContext(targetContext);
                nativeCommentSpeechHook = candidate;
                nativeCommentSpeechHookFailure = null;
            } catch (Throwable failure) {
                if (candidate != null) candidate.close();
                nativeCommentSpeechHookFailure = HostAdaptationDiagnostics.installationFailure(failure);
                moduleLog(6, TAG, "Comment speech workflow failed: " + nativeCommentSpeechHookFailure);
            }
        }
        if (feedGestureToolsHook == null) {
            try {
                feedGestureToolsHook = FeedGestureToolsHook.install(hookFramework(), hostScanReport, hostClassLoader,
                        targetContext, localOptions, message -> moduleLog(3, TAG, message));
                HostUiController ui = hostUiController;
                if (ui != null) feedGestureToolsHook.setModuleSettingsLauncher(ui::showSettingsFromGesture);
                if (ui != null) feedGestureToolsHook.setSidebarSettingsVisible(ui::isSettingsShowing);
                if (ui != null) ui.setSettingsPlaybackPause(feedGestureToolsHook::pauseForSettings);
                feedGestureToolsHook.setManualLike((owner, id) -> {
                    AutoLikeHook liking = autoLikeHook;
                    if (liking != null) liking.requestManualLike(owner, id);
                    else android.widget.Toast.makeText(owner, "当前点赞入口尚未就绪", android.widget.Toast.LENGTH_SHORT).show();
                });
                Activity activity = ui == null ? null : ui.getResumedActivity();
                if (activity != null) feedGestureToolsHook.onActivityResumed(activity);
                AutoPlayHook pauseState = autoPlayHook;
                if (pauseState != null) feedGestureToolsHook.setPausedStateProvider(pauseState::pauseStateFor);
            } catch (Throwable failure) {
                DouAiLog.failure("gesture", "installation", failure);
                moduleLog(6, TAG, "Feed gesture tools failed", failure);
            }
        }
        if (feedGestureToolsHook != null && localAnalyticsHook != null) {
            feedGestureToolsHook.setRecentFeedSource(localAnalyticsHook);
        }
        if (feedGestureToolsHook != null && feedUiHideHook != null) {
            feedGestureToolsHook.setComponentVisibility(feedUiHideHook::setComponentsTemporarilyShown,
                    feedUiHideHook::areComponentsTemporarilyShown);
            feedGestureToolsHook.setBookmarkPlaybackSync(feedUiHideHook::syncBookmarkPlayback);
        }
        if (feedGestureToolsHook != null && autoPlayHook != null) {
            feedGestureToolsHook.setPlaybackStopListener(autoPlayHook::cancelPendingAdvance);
            autoPlayHook.setPlaybackGuard(feedGestureToolsHook::onVerifiedCompletion,
                    feedGestureToolsHook::blocksAutomaticPlayback);
        }
        if (directMessageSpeechHook == null) {
            DirectMessageSpeechHook candidate = null;
            try {
                candidate = DirectMessageSpeechHook.install(hookFramework(), hostScanReport, hostClassLoader,
                        localOptions, nativeMessagingHooks, message -> moduleLog(3, TAG, message));
                candidate.setContext(targetContext);
                directMessageSpeechHook = candidate;
                directMessageSpeechHookFailure = null;
            } catch (Throwable failure) {
                if (candidate != null) candidate.close();
                directMessageSpeechHookFailure = HostAdaptationDiagnostics.installationFailure(failure);
                moduleLog(6, TAG, "Direct-message voice workflow failed: " + directMessageSpeechHookFailure);
            }
        }
        if (hashLongPressVoiceHook == null && nativeCommentSpeechHook != null
                && (directMessageSpeechHook != null || HostAdaptation.is413Or417(hostProfile))) {
            HashLongPressVoiceHook candidate = null;
            try {
                candidate = HashLongPressVoiceHook.install(hookFramework(), hostScanReport, hostClassLoader,
                        localOptions, directMessageSpeechHook, nativeCommentSpeechHook, message -> moduleLog(3, TAG, message));
                candidate.setContext(targetContext);
                hashLongPressVoiceHook = candidate;
                hashLongPressVoiceHookFailure = null;
            } catch (Throwable failure) {
                if (candidate != null) candidate.close();
                hashLongPressVoiceHookFailure = HostAdaptationDiagnostics.installationFailure(failure);
                DouAiLog.failure("hash_long_press_voice", "installation", failure);
                moduleLog(6, TAG, "Hash long-press voice workflow failed: " + hashLongPressVoiceHookFailure);
            }
        }
    }

    private void publishFeatureLogState() {
        android.os.Trace.beginSection("DouAi.publishFeatureState");
        try {
            Bundle snapshot = featureSnapshot(false);
            Map<String, Object> runtime = new java.util.HashMap<>();
            for (String key : snapshot.keySet()) runtime.put(key, snapshot.get(key));
            runtime.put("follow_lists_installed", nativeFollowLists != null);
            runtime.put("automation_dispatch_installed", automationDispatcher != null);
            runtime.put("automation_dispatch_enabled", localOptions.enabled("native_auto_reply")
                    || localOptions.enabled("native_auto_comment"));
            runtime.put("streak_active", localOptions.enabled("automation_enabled") && localOptions.enabled("streak_enabled"));
            runtime.put("diagnostics_installed", diagnosticsReceiver != null);
            runtime.put("local_analytics_enabled", targetContext != null && LocalAnalytics.get(targetContext).isEnabled());
            runtime.put("short_progress_installed", snapshot.getBoolean("short_progress_legacy_installed")
                    || snapshot.getBoolean("short_progress_pro_installed"));
            com.douai.module.config.ComponentHideSettings components = extendedSettings == null ? null : extendedSettings.components;
            boolean componentPolicyEnabled = components != null && components.configured && components.enabled;
            runtime.put("home_navigation_enabled", componentPolicyEnabled);
            runtime.put("short_progress_enabled", componentPolicyEnabled
                    && components.alpha(com.douai.module.config.ComponentHideSettings.Component.PROGRESS) > 0);
            runtime.put("dm_speech_enabled", localOptions.enabled("dm_tts") || localOptions.enabled("dm_voice_replace"));
            runtime.put("comment_enhancements_enabled", localOptions.enabled("comment_append_suffix") || localOptions.enabled("colored_comment"));
            HostAdaptation.Profile commentsProfile = HostAdaptation.currentProfile();
        runtime.put("feature.comment_ai.native_only", commentsProfile == HostAdaptation.PROFILE_413);
            runtime.put("comment_tools_enabled", (extendedSettings != null && (extendedSettings.copyCommentText
                    || extendedSettings.commentMediaTools || extendedSettings.copySourceData))
                    || (LoadedCommentSearchHook.supportsTranscript(commentsProfile) && localOptions.enabled("comment_transcript_enabled"))
                    || (LoadedCommentSearchHook.supportsLoadedSearch(commentsProfile) && localOptions.enabled("loaded_comment_search_enabled")));
            runtime.put("resume_playback_enabled", !"off".equals(localOptions.text("resume_playback_mode", "off")));
            runtime.put("temporary_feed_rules_enabled", currentSettings != null && currentSettings.feedFilterEnabled
                    && localOptions.enabled("temporary_feed_rules_enabled"));
            boolean gestures = localOptions.enabled("toolbar_enabled") || localOptions.interceptNativeLongPress();
            for (String prefix : new String[]{"long_press", "double_tap"}) {
                for (int region = 0; region < FeedGestureToolsHook.REGION_IDS.length; region++) {
                    gestures |= !"none".equals(FeedGestureToolsHook.regionAction(localOptions, prefix, region));
                }
            }
            runtime.put("gesture_enabled", gestures);
            android.os.Trace.beginSection("DouAi.featureCatalog");
            try {
                if (android.os.Build.VERSION.SDK_INT >= 29)
                    android.os.Trace.setCounter("DouAi.featureComparisons", FeatureLogCatalog.entries().size());
                FeatureLogCatalog.publish(lastConfigurationValues == null ? java.util.Collections.emptyMap()
                        : lastConfigurationValues, runtime, lastConfigurationValues != null);
            } finally { android.os.Trace.endSection(); }
        } catch (Throwable unavailable) { /* Observability cannot interrupt feature installation. */ }
        finally { android.os.Trace.endSection(); }
    }

    private synchronized void writeConfigurationDiagnostics(Bundle snapshot) {
        snapshot.putString("configuration.read_status", configurationReadStatus.name());
        snapshot.putString("configuration.read_failure_class", configurationReadFailureClass);
        ConfigurationPublication<ConfigurationSnapshot> publication = configurationPublication;
        ConfigurationPublication.Snapshot configuration = publication == null ? configurationPublicationState : publication.snapshot();
        if (configuration != null) {
            snapshot.putLong("configuration.revision", configuration.revision);
            snapshot.putBoolean("configuration.closed", configuration.closed);
            snapshot.putString("configuration.summary", configuration.summary.name());
            for (ConfigurationPublication.NodeSnapshot node : configuration.nodes.values()) {
                String prefix = "configuration.consumer." + node.id + ".";
                snapshot.putBoolean(prefix + "installed", node.installed);
                snapshot.putLong(prefix + "desired_revision", node.desiredRevision);
                snapshot.putLong(prefix + "applied_revision", node.appliedRevision);
                snapshot.putString(prefix + "status", node.status.name());
                snapshot.putString(prefix + "reason", node.reason.name());
                snapshot.putInt(prefix + "attempts", node.attempts);
                snapshot.putString(prefix + "failure_class", node.failureClass);
            }
        }
    }

    private Bundle diagnosticsSnapshot() {
        return featureSnapshot(true);
    }

    private Bundle featureSnapshot(boolean full) {
        android.os.Trace.beginSection(full ? "DouAi.diagnosticsSnapshot" : "DouAi.featureSnapshot");
        try {
            Bundle snapshot = full ? new Bundle(scanDiagnostics) : new Bundle();
            if (full) {
                writeConfigurationDiagnostics(snapshot);
                snapshot.putString("feature_install_dependencies", installationDependencies());
            }
            appendFeatureState(snapshot, full);
            if (full) HostAdaptationDiagnostics.append(snapshot, hostVersionEvidence, hostRulesFingerprint, hostScanReport);
            if (android.os.Build.VERSION.SDK_INT >= 29)
                android.os.Trace.setCounter(full ? "DouAi.diagnosticsFields" : "DouAi.featureFields", snapshot.size());
            return snapshot;
        } finally { android.os.Trace.endSection(); }
    }

    private void appendFeatureState(Bundle snapshot, boolean full) {
        HotUpdateHook updates = hotUpdates;
        if (updates != null) {
            snapshot.putBoolean("feature.hot_update.installed", updates.installed());
            snapshot.putBoolean("feature.hot_update.filtering", updates.filtering());
            snapshot.putString("feature.hot_update.dependency_state", updates.complete() ? "ready"
                    : updates.installed() ? "partial" : "missing");
        }
        snapshot.putBoolean("feature.comment_ai.installed", commentAiAnalysisHook != null && commentAiAnalysisHook.isActive());
        boolean sidebarGestureInstalled = homeSidebarGestureHook != null && homeSidebarGestureHook.isActive();
        boolean sidebarShortcutsInstalled = homeSidebarModuleHook != null && homeSidebarModuleHook.isActive();
        snapshot.putBoolean("feature.home_sidebar.gesture_installed", sidebarGestureInstalled);
        snapshot.putBoolean("feature.home_sidebar.shortcuts_installed", sidebarShortcutsInstalled);
        snapshot.putBoolean("feature.home_sidebar.installed", sidebarGestureInstalled && sidebarShortcutsInstalled);
        if (homeSidebarFailure != null) snapshot.putString("feature.home_sidebar.failure", homeSidebarFailure);
        snapshot.putBoolean("feature.video_quality.installed", videoQualityHook != null && videoQualityHook.isActive());
        if (videoQualityFailure != null) snapshot.putString("feature.video_quality.failure", videoQualityFailure);
        snapshot.putString("feature.comment_ai.failure", commentAiAnalysisFailure);
        snapshot.putBoolean("feature.manual_ai_search.installed", manualAiSearch != null);
        snapshot.putString("feature.manual_ai_search.failure", manualAiSearchFailure);
        snapshot.putString("module_version", BuildConfig.VERSION_NAME);
        snapshot.putBoolean("additional_initialized", additionalInitialized);
        snapshot.putBoolean("feature.liquid_glass.installed", liquidGlassController != null && liquidGlassWindowHooks != null);
        snapshot.putString("feature.liquid_glass.failure", liquidGlassHookFailure);
        snapshot.putBoolean("feature.local_analytics.installed", localAnalyticsHook != null);
        snapshot.putBoolean("feature.share_reminder.installed",
                localAnalyticsHook != null && localAnalyticsHook.shareReminderInstalled());
        boolean reading41 = HostAdaptation.currentProfile() == HostAdaptation.PROFILE_410;
        snapshot.putBoolean("feature.playback_expansion.installed", FeedGestureToolsHook.supportsResumePlayback(HostAdaptation.currentProfile()) && feedGestureToolsHook != null
                && feedGestureToolsHook.supports("playback_expansion"));
        snapshot.putBoolean("feature.author_speed.installed", feedGestureToolsHook != null
                && feedGestureToolsHook.authorSpeedBindingsReady());
        snapshot.putBoolean("feature.temporary_feed_rules.installed", reading41 && seenWorkHook != null);
        snapshot.putBoolean("feature.comment_bookmarks.installed", commentToolsHook != null
                && FeedGestureToolsHook.supportsFeedAction(HostAdaptation.currentProfile(), "comment_bookmarks"));
        snapshot.putBoolean("feature.subtitle_notes.installed", feedGestureToolsHook != null
                && FeedGestureToolsHook.supportsFeedAction(HostAdaptation.currentProfile(), "subtitle_export")
                && FeedGestureToolsHook.supportsFeedAction(HostAdaptation.currentProfile(), "subtitle_ask"));
        snapshot.putString("feature.local_analytics.failure", localAnalyticsHookFailure);
        for (String key : new String[]{"remove_splash_ads", "remove_update_dialog", "remove_teen_dialog",
                "hide_video_black_edges", "hide_camera_plus", "disable_double_tap_like",
                "prevent_skip_hidden", "prevent_insert_video", "block_long_press_speed"}) {
            snapshot.putBoolean("feature." + key + ".installed",
                    hostBehaviorHooks != null && hostBehaviorHooks.supports(key));
        }
        if (hostBehaviorHooks != null) {
            hostBehaviorHooks.appendHiddenSkipDiagnostics(snapshot);
            snapshot.putString("feature.prevent_skip_hidden.failure", snapshot.getString("hidden_skip_failure", ""));
        }
        for (String key : new String[]{"auto_speed"}) {
            snapshot.putBoolean("feature." + key + ".installed",
                    playbackBehaviorHooks != null && playbackBehaviorHooks.supports(key));
        }
        for (String key : new String[]{"pause_auto_on_comments", "smart_swipe"}) {
            snapshot.putBoolean("feature." + key + ".installed",
                    autoPlayHook != null && autoPlayHook.supports(key));
        }
        snapshot.putBoolean("feature.spoof_profile.installed", profileSpoofHook != null && profileSpoofHook.isActive());
        snapshot.putBoolean("feature.prevent_message_recall.installed", nativeMessagingHooks != null
                && nativeMessagingHooks.supports("prevent_message_recall"));
        snapshot.putBoolean("feature.native_auto_reply.installed", nativeMessagingHooks != null
                && nativeMessagingHooks.supports("native_reply"));
        snapshot.putString("feature.native_auto_reply.failure", nativeMessagingHooks == null ? ""
                : nativeMessagingHooks.installationFailure("native_reply"));
        snapshot.putBoolean("feature.media_model.installed", mediaModelHook != null);
        snapshot.putBoolean("feature.comment_enhancements.installed", commentEnhancementsHook != null);
        snapshot.putBoolean("feature.comment_voice.installed", commentVoiceHook != null);
        snapshot.putBoolean("feature.comment_tts.installed", nativeCommentSpeechHook != null);
        snapshot.putString("feature.comment_tts.failure", nativeCommentSpeechHookFailure);
        snapshot.putBoolean("feature.recall_background.installed", recallHighlightHook != null && recallHighlightHook.isActive());
        DirectMessageSpeechHook directSpeech = directMessageSpeechHook;
        snapshot.putBoolean("feature.dm_speech.installed", directSpeech != null);
        snapshot.putBoolean("feature.dm_speech.tts_supported", directSpeech != null && directSpeech.supportsTextToSpeech());
        if (directSpeech != null && !directSpeech.supportsTextToSpeech())
            snapshot.putString("feature.dm_speech.dependency_state", "partial");
        snapshot.putString("feature.dm_speech.failure", directMessageSpeechHookFailure);
        HashLongPressVoiceHook hashSpeech = hashLongPressVoiceHook;
        snapshot.putBoolean("feature.hash_long_press_voice.installed", hashSpeech != null);
        snapshot.putBoolean("feature.hash_long_press_voice.message_supported", hashSpeech != null && hashSpeech.supportsMessageLongPress());
        if (hashSpeech != null && !hashSpeech.supportsMessageLongPress())
            snapshot.putString("feature.hash_long_press_voice.dependency_state", "partial");
        snapshot.putString("feature.hash_long_press_voice.failure", hashLongPressVoiceHookFailure);
        for (String key : new String[]{"toolbar_enabled", "long_press_action", "double_tap_action"}) {
            snapshot.putBoolean("feature." + key + ".installed",
                    feedGestureToolsHook != null && feedGestureToolsHook.supports(key));
        }
        FeedAdFilterHook hook = feedAdFilterHook;
        FeatureSettings settings = currentSettings;
        snapshot.putBoolean("feed_hook_installed", hook != null);
        snapshot.putBoolean("feed_filter_enabled", hasActiveFeedFilters(settings));
        if (full) snapshot.putInt("feed_filtered_pages", hook == null ? 0 : hook.getFilteredPages());
        if (feedHookFailure != null) snapshot.putString("feed_hook_failure", feedHookFailure);
        snapshot.putBoolean("download_hook_installed", downloadActionHook != null);
        snapshot.putBoolean("download_enabled", settings.downloadEnabled);
        if (downloadHookFailure != null) snapshot.putString("download_hook_failure", downloadHookFailure);
        snapshot.putBoolean("version_hook_installed", versionInfoHook != null);
        snapshot.putBoolean("version_spoof_enabled", extendedSettings != null && extendedSettings.spoofVersion);
        if (versionHookFailure != null) snapshot.putString("version_hook_failure", versionHookFailure);
        snapshot.putBoolean("feed_ui_hook_installed", feedUiHideHook != null);
        snapshot.putBoolean("feed_ui_video_hook_installed", feedUiHideHook != null
                && feedUiHideHook.isVideoLifecycleInstalled());
        snapshot.putBoolean("feed_ui_image_hook_installed", feedUiHideHook != null
                && feedUiHideHook.isImageLifecycleInstalled());
        snapshot.putBoolean("feed_ui_hide_enabled", extendedSettings != null && extendedSettings.hideInterface);
        snapshot.putInt("feed_ui_alpha_percent",
                extendedSettings == null ? 100 : extendedSettings.videoRightAlpha);
        snapshot.putBoolean("feed_ui_active", extendedSettings != null
                && (extendedSettings.components.configured ? extendedSettings.components.enabled
                : extendedSettings.hideInterface || extendedSettings.videoRightAlpha < 100));
        snapshot.putBoolean("component_hide_configured", extendedSettings != null
                && extendedSettings.components.configured);
        snapshot.putBoolean("component_hide_enabled", extendedSettings != null
                && extendedSettings.components.enabled);
        snapshot.putBoolean("component_hide_temporarily_shown", feedUiHideHook != null
                && feedUiHideHook.areComponentsTemporarilyShown());
        snapshot.putBoolean("home_navigation_hook_installed", homeNavigationHideController != null);
        if (full) {
            FeedUiHideHook feedUiHook = feedUiHideHook;
            snapshot.putInt("feed_ui_selected_callbacks",
                    feedUiHook == null ? 0 : feedUiHook.getSelectedCallbacks());
            snapshot.putInt("feed_ui_card_scans", feedUiHook == null ? 0 : feedUiHook.getCardScans());
            snapshot.putInt("feed_ui_predraw_rechecks",
                    feedUiHook == null ? 0 : feedUiHook.getPreDrawRechecks());
            snapshot.putInt("feed_ui_view_searches",
                    feedUiHook == null ? 0 : feedUiHook.getViewSearches());
            snapshot.putInt("feed_ui_resource_mismatches",
                    feedUiHook == null ? 0 : feedUiHook.getResourceMismatchCount());
            snapshot.putInt("feed_ui_reapplied_views",
                    feedUiHook == null ? 0 : feedUiHook.getHostStateResets());
            snapshot.putInt("feed_ui_hidden_views", feedUiHook == null ? 0 : feedUiHook.getHiddenViews());
        }
        if (feedUiHookFailure != null) snapshot.putString("feed_ui_hook_failure", feedUiHookFailure);
        snapshot.putBoolean("refresh_hook_installed", refreshConfirmHook != null);
        snapshot.putBoolean("refresh_confirm_enabled", extendedSettings != null && extendedSettings.confirmRefresh);
        if (refreshHookFailure != null) snapshot.putString("refresh_hook_failure", refreshHookFailure);
        snapshot.putBoolean("auto_like_hook_installed", autoLikeHook != null);
        snapshot.putBoolean("auto_like_enabled", settings.automationEnabled && settings.autoLikeEnabled);
        if (autoLikeHookFailure != null) snapshot.putString("auto_like_hook_failure", autoLikeHookFailure);
        snapshot.putBoolean("auto_follow_hook_installed", autoFollowHook != null);
        snapshot.putBoolean("auto_follow_enabled", settings.automationEnabled && settings.autoFollowEnabled);
        if (autoFollowHookFailure != null) snapshot.putString("auto_follow_hook_failure", autoFollowHookFailure);
        snapshot.putBoolean("auto_play_hook_installed", autoPlayHook != null && autoPlayHook.supports("auto_play"));
        if (full && autoPlayHook != null) snapshot.putString("auto_play_status", autoPlayHook.diagnostic());
        snapshot.putBoolean("auto_play_enabled", extendedSettings != null && extendedSettings.autoPlay);
        if (autoPlayHookFailure != null) snapshot.putString("auto_play_hook_failure", autoPlayHookFailure);
        snapshot.putBoolean("auto_comment_hook_installed", autoCommentDraftHook != null);
        snapshot.putBoolean("auto_comment_enabled",
                localOptions.enabled("native_auto_comment"));
        snapshot.putBoolean("auto_reply_enabled", localOptions.enabled("native_auto_reply"));
        snapshot.putBoolean("comment_reply_hook_installed", commentReplyHook != null);
        snapshot.putBoolean("comment_reply_enabled", localOptions.enabled(LocalOptions.COMMENT_REPLY_ENABLED)
                && localOptions.enabled("native_auto_reply"));
        if (full && commentReplyHook != null) snapshot.putString("comment_reply_status", commentReplyHook.diagnostic());
        if (commentReplyHookFailure != null) snapshot.putString("comment_reply_hook_failure", commentReplyHookFailure);
        snapshot.putBoolean("danmaku_reply_hook_installed", danmakuReplyHook != null);
        snapshot.putBoolean("danmaku_reply_enabled", hostProfile == HostAdaptation.PROFILE_417
                && localOptions.enabled(LocalOptions.DANMAKU_REPLY_ENABLED) && localOptions.enabled("native_auto_reply"));
        if (full && danmakuReplyHook != null) snapshot.putString("danmaku_reply_status", danmakuReplyHook.diagnostic());
        if (danmakuReplyHookFailure != null) snapshot.putString("danmaku_reply_hook_failure", danmakuReplyHookFailure);
        snapshot.putBoolean("short_progress_legacy_installed", feedUiHideHook != null
                && feedUiHideHook.isShortProgressLegacyInstalled());
        snapshot.putBoolean("short_progress_pro_installed", feedUiHideHook != null
                && feedUiHideHook.isShortProgressProInstalled());
        if (full) snapshot.putInt("unknown_streak_count",
                nativeMessagingHooks == null ? 0 : nativeMessagingHooks.unknownStreakCount());
        if (autoCommentDraftHookFailure != null) {
            snapshot.putString("auto_comment_hook_failure", autoCommentDraftHookFailure);
        }
        snapshot.putBoolean("auto_message_hook_installed", autoMessageDraftHook != null);
        snapshot.putBoolean("auto_message_enabled",
                settings.automationEnabled && settings.autoMessageEnabled);
        if (autoMessageDraftHookFailure != null) {
            snapshot.putString("auto_message_hook_failure", autoMessageDraftHookFailure);
        }
        snapshot.putBoolean("comment_tools_hook_installed", commentToolsHook != null);
        if (commentToolsHookFailure != null) snapshot.putString("comment_tools_hook_failure", commentToolsHookFailure);
        snapshot.putBoolean("immersive_hook_installed", immersiveModeController != null);
        snapshot.putBoolean("immersive_status_bar_enabled",
                extendedSettings != null && extendedSettings.removeBlackEdges);
        snapshot.putBoolean("immersive_navigation_bar_enabled",
                extendedSettings != null && extendedSettings.hideNavigationBar);
        snapshot.putBoolean("immersive_enabled", extendedSettings != null
                && (extendedSettings.removeBlackEdges || extendedSettings.hideNavigationBar));
        if (immersiveModeFailure != null) snapshot.putString("immersive_hook_failure", immersiveModeFailure);
    }

    private java.lang.reflect.Method resolveHookMethod(String ruleId) throws Exception {
        com.douai.module.scan.RuleScanResult result = hostScanReport.getResults().get(ruleId);
        if (result == null || result.getStatus() != com.douai.module.scan.RuleScanResult.Status.UNIQUE) {
            throw new IllegalStateException("Host rule is not unique: " + ruleId);
        }
        com.douai.module.scan.HostCandidate candidate = result.getCandidates().get(0);
        Class<?> owner = Class.forName(descriptorClassName(candidate.getClassDescriptor()),
                false, hostClassLoader);
        java.lang.reflect.Method match = null;
        for (java.lang.reflect.Method method : owner.getDeclaredMethods()) {
            if (!method.getName().equals(candidate.getMethodName())
                    || !methodDescriptor(method).equals(candidate.getMethodDescriptor())) continue;
            if (match != null) throw new IllegalStateException("Reflection result is ambiguous: " + ruleId);
            match = method;
        }
        if (match == null) throw new NoSuchMethodException("Scanned host method is unavailable: " + ruleId);
        return match;
    }

    private Class<?> resolveHookClass(String ruleId) throws ClassNotFoundException {
        com.douai.module.scan.RuleScanResult result = hostScanReport.getResults().get(ruleId);
        if (result == null || result.getStatus() != com.douai.module.scan.RuleScanResult.Status.UNIQUE) {
            throw new IllegalStateException("Host class rule is not unique: " + ruleId);
        }
        com.douai.module.scan.HostCandidate candidate = result.getCandidates().get(0);
        return Class.forName(descriptorClassName(candidate.getClassDescriptor()), false, hostClassLoader);
    }

    private static String descriptorClassName(String descriptor) {
        if (descriptor == null || descriptor.length() < 3 || descriptor.charAt(0) != 'L'
                || descriptor.charAt(descriptor.length() - 1) != ';') {
            throw new IllegalArgumentException("Invalid class descriptor: " + descriptor);
        }
        return descriptor.substring(1, descriptor.length() - 1).replace('/', '.');
    }

    private static String methodDescriptor(java.lang.reflect.Method method) {
        StringBuilder result = new StringBuilder("(");
        for (Class<?> parameter : method.getParameterTypes()) result.append(typeDescriptor(parameter));
        return result.append(')').append(typeDescriptor(method.getReturnType())).toString();
    }

    private static String typeDescriptor(Class<?> type) {
        if (type.isArray()) return type.getName().replace('.', '/');
        if (!type.isPrimitive()) return "L" + type.getName().replace('.', '/') + ";";
        if (type == void.class) return "V";
        if (type == boolean.class) return "Z";
        if (type == byte.class) return "B";
        if (type == char.class) return "C";
        if (type == short.class) return "S";
        if (type == int.class) return "I";
        if (type == long.class) return "J";
        if (type == float.class) return "F";
        if (type == double.class) return "D";
        throw new IllegalArgumentException("Unsupported primitive type: " + type);
    }

    private boolean hasActiveFeedFilters(FeatureSettings settings) {
        return settings != null && settings.feedFilterEnabled
                && (settings.hideAds || settings.hideLives || settings.hideImagePosts
                || settings.hideRecommendationCards || settings.hideRecommendationMerchants
                || settings.keywordFilterEnabled
                || settings.minimumDurationEnabled || settings.minimumLikesEnabled
                || localOptions.enabled("hide_product_cards")
                || localOptions.enabled("hide_hotspot_rank_cards")
                || HostAdaptation.PROFILE_410.equals(HostAdaptation.currentProfile())
                    && (localOptions.enabled("hide_seen_works") || localOptions.enabled("temporary_feed_rules_enabled"))
                || localOptions.enabled("hide_mini_games") || localOptions.enabled("hide_long_videos"));
    }

    private XposedInterface hookFramework() {
        XposedInterface current = tracedFramework;
        if (current != null) return current;
        synchronized (this) {
            if (tracedFramework == null) tracedFramework = DebugHookTrace.wrap(this,
                    DebugLog::isEnabled);
            return tracedFramework;
        }
    }

    private void moduleLog(int priority, String tag, String message) {
        DouAiLog.legacy(priority, tag, message, null);
    }

    private void moduleLog(int priority, String tag, String message, Throwable failure) {
        DouAiLog.legacy(priority, tag, message, failure);
    }

    private void logDebugConfiguration(Map<String, ?> values, ConfigurationChanges changes) {
        try {
            if (lastConfigurationValues != null) for (String key : new java.util.TreeSet<>(lastConfigurationValues.keySet())) {
                if (!values.containsKey(key)) DouAiLog.event("configuration", "config_removed", "key_removed",
                        "key=" + key + ";effective_value=owning_feature_default");
            }
            for (String key : new java.util.TreeSet<>(values.keySet())) {
                if (lastConfigurationValues != null && !changes.contains(key)) continue;
                Object value = values.get(key);
                com.douai.module.config.ConfigurationCatalog.Setting definition =
                        com.douai.module.config.ConfigurationCatalog.settings().get(key);
                DouAiLog.event("configuration", "config_value", "snapshot_applied",
                        "key=" + key + ";type=" + (value == null ? "null" : value.getClass().getSimpleName())
                                + ";value=" + (value instanceof Boolean ? value.toString()
                                : DouAiLog.reference(String.valueOf(value))) + ";consumers="
                                + (definition == null ? "unregistered" : definition.consumers.toString()));
            }
        } catch (Throwable unavailable) { }
    }

    private static List<File> getApkArchives(ApplicationInfo appInfo) {
        ArrayList<File> files = new ArrayList<>();
        if (appInfo.sourceDir != null) {
            files.add(new File(appInfo.sourceDir));
        }
        if (appInfo.splitSourceDirs != null) {
            for (String path : appInfo.splitSourceDirs) {
                if (path != null) {
                    files.add(new File(path));
                }
            }
        }
        return files;
    }

}
