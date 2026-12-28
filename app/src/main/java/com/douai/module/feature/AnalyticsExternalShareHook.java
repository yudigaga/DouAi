package com.douai.module.feature;

import android.os.Looper;

import com.douai.module.analytics.LocalAnalytics;
import com.douai.module.diagnostics.DouAiLog;

import java.util.List;
import java.util.function.Consumer;

import io.github.libxposed.api.XposedInterface;

/** The 41.7 channel click precedes asynchronous SDK handoff. It cannot establish delivery. */
final class AnalyticsExternalShareHook {
    private static final String APP = "com.ss.android.ugc.aweme.";

    private AnalyticsExternalShareHook() {}

    static void install(XposedInterface framework, ClassLoader loader, LocalAnalytics store,
                        List<BehaviorHookGroup> groups, Consumer<String> log) {
        BehaviorHookGroup hooks = new BehaviorHookGroup("local_analytics_share_out", log);
        try {
            Class<?> listener = loader.loadClass("Y.AkS1296S0200000_30");
            Class<?> channel = loader.loadClass(APP + "shareplatform.root.ShareChannelModel");
            Class<?> presenter = loader.loadClass(APP + "shareplatform.ui.ShareChannelPresenter");
            Class<?> feed = LocalAnalyticsHook.reactionType(loader, "X.0xtm");
            Class<?> keys = loader.loadClass(APP + "sharePlatformApi.ChannelKey");
            for (String field : List.of("$t", "l0", "l1")) HostTargets.field(listener, field);
            HostTargets.field(presenter, "model");
            HostTargets.field(channel, "q");
            channel.getMethod("LJIIIIZZ");
            channel.getMethod("LJJ");
            feed.getMethod("LJIIIZ");
            keys.getMethod("getValue");
            hooks.add(framework, listener.getDeclaredMethod("LIZ"), chain -> {
                if (store.isEnabled() && Looper.myLooper() == Looper.getMainLooper()) {
                    try {
                        observe(store, chain.getThisObject(), presenter, channel, feed, keys);
                    } catch (RuntimeException | LinkageError failure) {
                        DouAiLog.failure("local_analytics", "external_share_intent", failure);
                    }
                }
                return chain.proceed();
            });
            groups.add(hooks);
            store.reactionAvailable("share_out");
        } catch (Exception | LinkageError failure) { hooks.fail(failure); }
    }

    static void observe(LocalAnalytics store, Object click, Class<?> presenter, Class<?> channel,
                        Class<?> feed, Class<?> keys) {
        if (!Integer.valueOf(0).equals(HostTargets.read(click, "$t"))) return;
        Object owner = HostTargets.read(click, "l0"), model = HostTargets.read(click, "l1");
        if (!presenter.isInstance(owner) || !channel.isInstance(model) || HostTargets.read(owner, "model") != model) return;
        Object context = HostTargets.read(model, "q");
        if (!feed.isInstance(context)) return;
        Object key = HostTargets.invoke(model, "LJIIIIZZ");
        if (!keys.isInstance(key) || !(HostTargets.invoke(key, "getValue") instanceof String value)) return;
        String aid = AnalyticsImShareHook.aid(HostTargets.invoke(model, "LJJ"));
        if (aid == null || !aid.equals(HostTargets.read(HostTargets.invoke(context, "LJIIIZ"), "aid"))) return;
        store.externalShareIntent(aid, value, "manual");
    }
}
