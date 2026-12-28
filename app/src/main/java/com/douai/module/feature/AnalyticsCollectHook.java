package com.douai.module.feature;

import android.os.Looper;
import android.view.View;

import com.douai.module.analytics.LocalAnalytics;
import com.douai.module.diagnostics.DouAiLog;

import java.lang.ref.WeakReference;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.function.Consumer;

import io.github.libxposed.api.XposedInterface;

/** Douyin 41.7 feed work collection. The button state is optimistic until the request returns. */
final class AnalyticsCollectHook {
    static final int MAX_PENDING = 64;
    private final LocalAnalytics store;
    private final List<Action> staged = new ArrayList<>();
    private final List<Sent> sent = new ArrayList<>();
    private Object clicked, replying;
    private Action replay;

    AnalyticsCollectHook(LocalAnalytics store) { this.store = store; }

    static void install(XposedInterface framework, ClassLoader loader, LocalAnalytics store,
                        List<BehaviorHookGroup> groups, Consumer<String> log) {
        BehaviorHookGroup group = new BehaviorHookGroup("local_analytics_collect", log);
        try {
            Class<?> icon = LocalAnalyticsHook.reactionType(loader, "X.0dvK");
            Class<?> requester = LocalAnalyticsHook.reactionType(loader, "X.0zO6");
            Class<?> data = LocalAnalyticsHook.reactionType(loader, "X.1he4");
            Class<?> workData = loader.loadClass("com.ss.android.ugc.aweme.platform.collect.imp.aweme.CollectDataAweme");
            Class<?> response = loader.loadClass("com.ss.android.ugc.aweme.favorites.model.CollectsResponse");
            Class<?> work = HostTargets.field(workData, "aweme").getType();
            HostTargets.field(work, "aid");
            HostTargets.field(work, "seriesHighlight");
            HostTargets.field(HostTargets.field(work, "lvideoBrief").getType(), "highLightInfo");
            HostTargets.field(response, "status_code");
            workData.getDeclaredMethod("id");
            Method click = loader.loadClass("Y.ACListenerS212S0300000_51").getDeclaredMethod("onClick", View.class);
            HostTargets.field(icon, "LJIIIZ");
            for (String field : List.of("$t", "l0", "l2")) HostTargets.field(click.getDeclaringClass(), field);
            Method request = LocalAnalyticsHook.reactionType(loader, "X.1j0F").getDeclaredMethod("LIZIZ", data, String.class, boolean.class);
            Method send = requester.getDeclaredMethod("LIZ", data, boolean.class, String.class, LocalAnalyticsHook.reactionType(loader, "X.1j0G"),
                    loader.loadClass("kotlin.jvm.internal.ARImplS4562S0100000_51"));
            Method success = LocalAnalyticsHook.reactionType(loader, "X.0z60").getDeclaredMethod("accept", Object.class);
            Method error = LocalAnalyticsHook.reactionType(loader, "X.0zyt").getDeclaredMethod("accept", Object.class);
            HostTargets.field(success.getDeclaringClass(), "b");
            HostTargets.field(success.getDeclaringClass(), "d");
            HostTargets.field(error.getDeclaringClass(), "a");
            AnalyticsCollectHook hook = new AnalyticsCollectHook(store);
            group.add(framework, click, chain -> {
                if (!main() || !store.isEnabled()) return chain.proceed();
                Object previous = hook.clicked;
                hook.clicked = null;
                observe(() -> {
                    View view = (View) chain.getArg(0);
                    if (view != null && view.isShown() && view.hasWindowFocus())
                        hook.clicked = clickedWork(chain.getThisObject(), view, icon);
                });
                try { return chain.proceed(); }
                finally { hook.clicked = previous; }
            });
            group.add(framework, request, chain -> {
                Object sender = chain.getThisObject();
                if (main() && requester.isInstance(sender) && sender != hook.replying) {
                    observe(() -> hook.stage(sender, workData.cast(chain.getArg(0)),
                            Boolean.TRUE.equals(chain.getArg(2)), hook.clicked));
                }
                return chain.proceed();
            });
            group.add(framework, send, chain -> {
                if (main()) observe(() -> hook.dispatch(chain.getThisObject(), chain.getArg(0),
                        Boolean.TRUE.equals(chain.getArg(1)), chain.getArg(3), chain.getArg(4)));
                return chain.proceed();
            });
            group.add(framework, success, chain -> {
                if (!main()) return chain.proceed();
                Object handler = chain.getThisObject();
                Object callback = HostTargets.read(handler, "b");
                Object sender = HostTargets.read(callback, "a");
                Object previous = hook.replying;
                Action previousReplay = hook.replay;
                hook.replay = null;
                try {
                    Object result = chain.getArg(0);
                    Object status = response.isInstance(result) ? HostTargets.read(result, "status_code") : null;
                    Object target = HostTargets.read(handler, "d");
                    hook.replay = hook.success(callback, Boolean.TRUE.equals(target), target instanceof Boolean ? status : null);
                } catch (RuntimeException | LinkageError failure) {
                    DouAiLog.failure("local_analytics", "collect", failure);
                }
                hook.replying = sender;
                // onRequestSuccess can synchronously issue the last queued opposite action.
                try {
                    return chain.proceed();
                } finally {
                    Action waiting = hook.replay;
                    hook.replying = previous;
                    hook.replay = previousReplay;
                    if (waiting != null) observe(() -> hook.discard(waiting));
                }
            });
            group.add(framework, error, chain -> {
                if (main()) observe(() -> hook.failure(HostTargets.read(chain.getThisObject(), "a")));
                return chain.proceed();
            });
            store.reactionAvailable("collect");
            groups.add(group);
        } catch (Exception | LinkageError failure) {
            group.fail(failure);
        }
    }

    private static boolean main() { return Looper.myLooper() == Looper.getMainLooper(); }

    static Object clickedWork(Object listener, View view, Class<?> icon) {
        if (HomeUiHostContract.originalId(view) != 0x7f0a204e || !Integer.valueOf(3).equals(HostTargets.read(listener, "$t"))
                || view != HostTargets.read(listener, "l0")) return null;
        Object owner = HostTargets.read(listener, "l2");
        return icon.isInstance(owner) ? HostTargets.read(owner, "LJIIIZ") : null;
    }

    private static void observe(Runnable action) {
        try { action.run(); }
        catch (RuntimeException | LinkageError failure) { DouAiLog.failure("local_analytics", "collect", failure); }
    }

    static final class Action {
        final WeakReference<Object> sender, data;
        final String aid;
        final boolean positive;
        final LocalAnalytics.Reaction reaction;
        Action(Object sender, Object data, String aid, boolean positive, LocalAnalytics.Reaction reaction) {
            this.sender = new WeakReference<>(sender);
            this.data = new WeakReference<>(data);
            this.aid = aid;
            this.positive = positive;
            this.reaction = reaction;
        }

        boolean matches(Object item, boolean target) {
            return item != null && item == data.get() && positive == target && aid.equals(workId(item));
        }
    }

    private static String workId(Object data) {
        Object work = HostTargets.read(data, "aweme");
        if (HostTargets.read(work, "seriesHighlight") != null
                || HostTargets.read(HostTargets.read(work, "lvideoBrief"), "highLightInfo") != null) return null;
        Object id = HostTargets.invoke(data, "id");
        return id instanceof String && !((String) id).isEmpty() && id.equals(HostTargets.read(work, "aid")) ? (String) id : null;
    }

    private Action queued(Object sender) {
        if (sender != null) for (Action action : staged) if (action.sender.get() == sender) return action;
        return null;
    }

    void discard(Action action) {
        if (action != null && staged.remove(action)) action.reaction.failure();
    }

    void stage(Object sender, Object data, boolean positive, Object iconWork) {
        discard(queued(sender));
        if (!store.isEnabled()) return;
        Object client = HostTargets.read(HostTargets.read(sender, "LIZLLL"), "l0");
        if (!"feed_button".equals(HostTargets.read(client, "LJIILIIL")) || HostTargets.read(client, "LJIIJ") != data) return;
        String aid = workId(data);
        if (aid == null) return;
        String source = iconWork != null && iconWork == HostTargets.read(data, "aweme") ? "manual" : "unknown";
        LocalAnalytics.Reaction reaction = store.beginReaction(aid, "collect", positive, source);
        if (reaction == null) return;
        staged.removeIf(action -> action.sender.get() == null || action.data.get() == null);
        if (staged.size() >= MAX_PENDING) discard(staged.get(0));
        staged.add(new Action(sender, data, aid, positive, reaction));
    }

    private static final class Sent {
        final Action action;
        final WeakReference<Object> success, failure;
        Sent(Action action, Object success, Object failure) {
            this.action = action;
            this.success = new WeakReference<>(success);
            this.failure = new WeakReference<>(failure);
        }
    }

    void dispatch(Object sender, Object data, boolean positive, Object success, Object failure) {
        Action action = queued(sender);
        if (action == null || (replying == sender && replay != action)) return;
        staged.remove(action);
        if (!action.matches(data, positive) || success == null || failure == null
                || HostTargets.read(success, "a") != sender || HostTargets.read(success, "b") != data) {
            action.reaction.failure();
            return;
        }
        sent.removeIf(request -> request.success.get() == null && request.failure.get() == null);
        if (sent.size() >= MAX_PENDING) sent.remove(0).action.reaction.failure();
        sent.add(new Sent(action, success, failure));
    }

    private Action take(Object callback, boolean success) {
        if (callback == null) return null;
        // Kotlin function references for separate requests can compare equal.
        Iterator<Sent> iterator = sent.iterator();
        while (iterator.hasNext()) {
            Sent request = iterator.next();
            if ((success ? request.success : request.failure).get() == callback) {
                iterator.remove();
                return request.action;
            }
        }
        return null;
    }

    Action success(Object callback, boolean positive, Object status) {
        Action action = take(callback, true);
        if (action == null) return null;
        Action waiting = queued(action.sender.get());
        if (Integer.valueOf(0).equals(status) && action.matches(HostTargets.read(callback, "b"), positive))
            action.reaction.success(action.aid);
        else action.reaction.failure();
        return waiting;
    }

    void failure(Object callback) {
        Action action = take(callback, false);
        if (action != null) {
            discard(queued(action.sender.get()));
            action.reaction.failure();
        }
    }
}
