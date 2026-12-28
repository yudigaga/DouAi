package com.douai.module.feature;

import android.app.Activity;
import android.os.Looper;

import com.douai.module.analytics.LocalAnalytics;
import com.douai.module.diagnostics.DouAiLog;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.Supplier;

import io.github.libxposed.api.XposedInterface;

/** Douyin 41.7. The view model and the feed presenter use different result callbacks. */
final class AnalyticsDiggHook {
    private static final String FEED = "com.ss.android.ugc.aweme.feed.";
    private static final String DIGG = FEED + "quick.component.digg.";
    private final LocalAnalytics store;
    private final List<Pending> staged = new ArrayList<>();
    private final List<Pending> pending = new ArrayList<>();
    private final List<Pending> retries = new ArrayList<>();
    private final List<WeakReference<Object>> usedPairs = new ArrayList<>();
    private Pending executing;
    private Trigger trigger;
    private boolean programmatic;
    private Object replying;
    private boolean retrying;
    private Pending retry;

    private AnalyticsDiggHook(LocalAnalytics store) { this.store = store; }

    static void install(XposedInterface framework, ClassLoader loader, LocalAnalytics store,
                        List<BehaviorHookGroup> groups, Consumer<String> log) {
        AnalyticsDiggHook hook = new AnalyticsDiggHook(store);
        BehaviorHookGroup model = new BehaviorHookGroup("local_analytics_digg_model", log);
        try {
            hook.installModel(model, framework, loader);
            groups.add(model);
            store.reactionAvailable("like");
        } catch (Exception | LinkageError failure) { model.fail(failure); }
        BehaviorHookGroup feed = new BehaviorHookGroup("local_analytics_digg_feed", log);
        try {
            hook.installFeed(feed, framework, loader);
            groups.add(feed);
            store.reactionAvailable("like");
        } catch (Exception | LinkageError failure) { feed.fail(failure); }
    }

    private void installModel(BehaviorHookGroup group, XposedInterface framework, ClassLoader loader) throws Exception {
        Class<?> vm = loader.loadClass(DIGG + "DiggViewModel");
        Class<?> work = loader.loadClass(FEED + "model.Aweme");
        Class<?> action = LocalAnalyticsHook.reactionType(loader, "X.1VQ0");
        Class<?> click = loader.loadClass("kotlin.jvm.internal.ALambdaS4715S0100000_45");
        Class<?> icon = loader.loadClass(DIGG + "icondigg.IconDiggPresenter");
        Class<?> like = LocalAnalyticsHook.reactionType(loader, "X.1VQJ"), unlike = LocalAnalyticsHook.reactionType(loader, "X.1VQM");
        Class<?> function = loader.loadClass("kotlin.jvm.functions.Function0");
        Class<?> continuation = loader.loadClass("kotlin.jvm.internal.ALambdaS10S2500000_45");
        for (String field : List.of("l2","l3","l4","s1","$t")) HostTargets.field(continuation,field);
        group.add(framework, vm.getDeclaredMethod("XH", Activity.class, work, String.class, function, function), chain -> {
            if (main() && store.isEnabled() && continuation.isInstance(chain.getArg(4)))
                observe(() -> stageModel(chain, click, icon));
            return chain.proceed();
        });
        // Login may invoke the granted continuation long after a different card became visible.
        group.add(framework, continuation.getDeclaredMethod("invoke"), chain -> {
            if (!main()) return chain.proceed();
            Pending previous = executing;
            executing = take(staged, chain.getThisObject());
            try { return chain.proceed(); }
            finally {
                if (executing != null) executing.reaction.failure();
                executing = previous;
            }
        });
        group.add(framework, LocalAnalyticsHook.reactionType(loader, "X.1VPx").getDeclaredMethod("LIZ", work, action, String.class,
                LocalAnalyticsHook.reactionType(loader, "X.1VQ1")), chain -> {
            if (!main() || executing == null) return chain.proceed();
            return dispatch(chain, () -> {
                Pending sent = executing;
                Object listener = chain.getArg(3), item = chain.getArg(0);
                if (listener == null || sent.work.get() != item || !sent.id.equals(id(item))) return null;
                boolean positive = listener.getClass() == like;
                if ((!positive && listener.getClass() != unlike) || !matchesAction(chain.getArg(1), positive)
                        || sent.positive != positive || sent.owner.get() != HostTargets.read(listener,"LIZ")
                        || !sent.method.equals(HostTargets.read(listener,"LIZLLL"))
                        || sent.function.get() != HostTargets.read(listener,"LJ")) return null;
                executing = null;
                sent.key = new WeakReference<>(listener);
                remember(pending,sent);
                return sent;
            });
        });
        for (Class<?> listener : List.of(like, unlike)) {
            boolean positive = listener == like;
            group.add(framework, listener.getDeclaredMethod("LIZ", work, action), chain -> {
                if (main()) observe(() -> {
                    Pending sent = take(pending, chain.getThisObject());
                    if (sent == null) return;
                    Object item = chain.getArg(0);
                    if (sent.work.get() == item && sent.positive == positive && matchesAction(chain.getArg(1), positive))
                        sent.reaction.success(id(item));
                    else sent.reaction.failure();
                });
                return chain.proceed();
            });
            group.add(framework, listener.getDeclaredMethod("LIZIZ", work, action, Exception.class), chain -> {
                if (main()) observe(() -> {
                    Pending sent = take(pending, chain.getThisObject());
                    if (sent == null) return;
                    sent.reaction.failure();
                    if (positive && sent.work.get() == chain.getArg(0) && matchesAction(chain.getArg(1), true)
                            && chain.getArg(2) instanceof Exception) {
                        sent.key = new WeakReference<>(chain.getArg(2));
                        remember(retries, sent);
                    }
                });
                return chain.proceed();
            });
        }
        // The host's recovery observer calls WH again, potentially after the model has rebound.
        group.add(framework, LocalAnalyticsHook.reactionType(loader, "X.1VQI").getDeclaredMethod("onSuccess", Object.class), chain -> {
            if (!main()) return chain.proceed();
            Pending previous = retry;
            boolean old = retrying;
            retrying = true;
            retry = null;
            try {
                observe(() -> {
                    Object observer = chain.getThisObject();
                    Pending sent = take(retries, HostTargets.read(observer, "g"));
                    if (sent != null && sent.owner.get() == HostTargets.read(observer,"a")
                            && sent.work.get() == HostTargets.read(observer,"f")
                            && sent.function.get() == HostTargets.read(observer,"e")
                            && sent.method.equals(HostTargets.read(observer,"d"))) retry = sent;
                });
                return chain.proceed();
            } finally { retry = previous; retrying = old; }
        });
    }

    private void stageModel(XposedInterface.Chain chain, Class<?> click, Class<?> icon) {
        Object vm = chain.getThisObject(), work = chain.getArg(1), granted = chain.getArg(4);
        if (vm != HostTargets.read(granted,"l2") || work != HostTargets.read(granted,"l3")
                || work != HostTargets.read(vm,"b")) return;
        Object branch = HostTargets.read(granted,"$t");
        boolean positive = Integer.valueOf(0).equals(branch);
        if (!positive && !Integer.valueOf(1).equals(branch)) return;
        Object function = HostTargets.read(granted,"l4");
        String method = (String) HostTargets.read(granted,"s1");
        if (retrying && (retry == null || !positive || retry.owner.get() != vm || retry.work.get() != work
                || retry.function.get() != function || !retry.method.equals(method)
                || !retry.token.equals(store.currentVisitToken(id(work))))) return;
        String source = "unknown";
        if (positive && function == null && "douai_auto".equals(method)) source = "automatic";
        else if (positive && function == null && "douai_gesture".equals(method)) source = "manual";
        else if (click.isInstance(function) && icon.isInstance(HostTargets.read(function,"l0"))
                && Integer.valueOf(positive ? 54 : 53).equals(HostTargets.read(function,"$t"))) source = "manual";
        Trigger origin = origin(vm, work, method, function, source, positive);
        if (origin == null) return;
        LocalAnalytics.Reaction reaction = store.beginReaction(origin.id, "like", positive, origin.source);
        if (reaction != null) remember(staged, new Pending(granted,origin,reaction));
    }

    private void installFeed(BehaviorHookGroup group, XposedInterface framework, ClassLoader loader) throws Exception {
        Class<?> presenter = loader.loadClass(FEED + "quick.presenter.FeedDiggPresenter");
        Class<?> work = loader.loadClass(FEED + "model.Aweme");
        Class<?> sender = LocalAnalyticsHook.reactionType(loader, "X.0zVh");
        HostTargets.field(presenter, "D");
        HostTargets.field(sender, "mView");
        sender.getMethod("LJII");
        group.add(framework, presenter.getDeclaredMethod("onEventDoDiggUpdateCmdEvent", LocalAnalyticsHook.reactionType(loader, "X.0YBX")), chain -> {
            if (!main()) return chain.proceed();
            boolean previous = programmatic;
            programmatic = true;
            try { return chain.proceed(); }
            finally { programmatic = previous; }
        });
        group.add(framework, presenter.getDeclaredMethod("LJJJ", work), chain -> scoped(chain,
                () -> origin(chain.getThisObject(), chain.getArg(0), "click_like", null, "manual", false)));
        group.add(framework, presenter.getDeclaredMethod("LJJJJZ", work, String.class), chain -> scoped(chain, () -> {
            String method = (String) chain.getArg(1);
            boolean manual = "click_like".equals(method) || "click_double_like".equals(method);
            return origin(chain.getThisObject(), chain.getArg(0), method, null, manual ? "manual" : "unknown", true);
        }));
        group.add(framework, presenter.getDeclaredMethod("LJJJLL", int.class, String.class, work), chain -> {
            if (!main() || trigger == null) return chain.proceed();
            return dispatch(chain, () -> {
                Object host = chain.getThisObject(), item = chain.getArg(2);
                if (trigger.owner != host || item != HostTargets.read(host,"h") || !trigger.id.equals(chain.getArg(1))
                        || !Integer.valueOf(trigger.positive ? 1 : 0).equals(chain.getArg(0))) return null;
                // Highlight requests may target a parent episode while the Pair retains the clip ID.
                if (HostTargets.read(item,"seriesHighlight") != null
                        || HostTargets.read(HostTargets.read(item,"lvideoBrief"),"highLightInfo") != null) return null;
                Object dispatcher = HostTargets.read(host,"D");
                if (!sender.isInstance(dispatcher) || HostTargets.read(dispatcher,"mView") != host
                        || !Boolean.FALSE.equals(HostTargets.invoke(dispatcher,"LJII"))) return null;
                return capture(dispatcher, item, trigger.positive);
            });
        });
        // Rebinding replaces D. The old sender can still notify the very same presenter.
        group.add(framework, sender.getDeclaredMethod("onSuccess"), this::reply);
        group.add(framework, sender.getDeclaredMethod("onFailed", Exception.class), this::reply);
        group.add(framework, presenter.getDeclaredMethod("l2", loader.loadClass("androidx.core.util.Pair")), chain -> {
            if (main() && replying != null) observe(() -> {
                if (HostTargets.read(replying,"mView") != chain.getThisObject()) return;
                Object pair = chain.getArg(0);
                if (pair == null || alreadyUsed(pair)) return;
                Object aid = HostTargets.read(pair,"first"), status = HostTargets.read(pair,"second");
                Pending sent = take(pending,replying,entry -> entry.owner.get() == chain.getThisObject()
                        && entry.id.equals(aid) && Integer.valueOf(entry.positive ? 1 : 0).equals(status));
                if (sent != null) {
                    usedPairs.add(new WeakReference<>(pair));
                    sent.reaction.success(sent.id);
                }
            });
            return chain.proceed();
        });
        group.add(framework, presenter.getDeclaredMethod("W3", Exception.class), chain -> {
            if (main() && replying != null) observe(() -> {
                if (HostTargets.read(replying,"mView") != chain.getThisObject()) return;
                // Unlike a successful Pair, W3 carries neither a work ID nor a target state.
                Pending failed = null;
                for (Pending sent : pending) {
                    if (sent.key.get() != replying || sent.owner.get() != chain.getThisObject()) continue;
                    if (failed != null) return;
                    failed = sent;
                }
                if (failed != null) {
                    pending.remove(failed);
                    failed.reaction.failure();
                }
            });
            return chain.proceed();
        });
    }

    private boolean alreadyUsed(Object pair) {
        // Pair.equals compares values. A new like after undo has the same values as the first like.
        for (Iterator<WeakReference<Object>> iter = usedPairs.iterator(); iter.hasNext();) {
            Object used = iter.next().get();
            if (used == null) iter.remove();
            else if (used == pair) return true;
        }
        return false;
    }

    private Object reply(XposedInterface.Chain chain) throws Throwable {
        if (!main()) return chain.proceed();
        Object previous = replying;
        replying = chain.getThisObject();
        try { return chain.proceed(); }
        finally { replying = previous; }
    }

    private static boolean main() { return Looper.myLooper() == Looper.getMainLooper(); }

    private static void observe(Runnable action) {
        try { action.run(); }
        catch (RuntimeException | LinkageError failure) { DouAiLog.failure("local_analytics","digg",failure); }
    }

    private Object scoped(XposedInterface.Chain chain, Supplier<Trigger> start) throws Throwable {
        if (!main() || !store.isEnabled()) return chain.proceed();
        Trigger previous = trigger;
        trigger = null;
        try {
            observe(() -> trigger = start.get());
            return chain.proceed();
        } finally { trigger = previous; }
    }

    private Object dispatch(XposedInterface.Chain chain, Supplier<Pending> start) throws Throwable {
        Pending sent;
        try { sent = start.get(); }
        catch (RuntimeException | LinkageError failure) {
            DouAiLog.failure("local_analytics","digg_request",failure);
            return chain.proceed();
        }
        try { return chain.proceed(); }
        catch (Throwable failure) {
            if (sent != null) {
                pending.remove(sent);
                sent.reaction.failure();
            }
            throw failure;
        }
    }

    private static boolean matchesAction(Object action, boolean positive) {
        return action instanceof Enum<?> value && value.name().equals(positive ? "DIGG" : "UNDIGG");
    }

    private static String id(Object item) {
        Object id = HostTargets.invoke(item,"getAid");
        return id instanceof String value && !value.isEmpty() ? value : null;
    }

    private record Trigger(Object owner, Object work, String id, String token, String method,
                           Object function, String source, boolean positive) {}

    private Trigger origin(Object owner, Object work, String method, Object function, String source, boolean positive) {
        String id = id(work);
        if (id == null || method == null || Integer.valueOf(34).equals(HostTargets.invoke(work,"getAwemeType"))
                || Boolean.TRUE.equals(HostTargets.invoke(work,"getIsAdAweme"))) return null;
        String token = store.currentVisitToken(id);
        return token == null ? null : new Trigger(owner, work, id, token, method, function,
                programmatic && "manual".equals(source) ? "unknown" : source, positive);
    }

    private static final class Pending {
        WeakReference<Object> key;
        final WeakReference<Object> owner, work, function;
        final String token, id, method;
        final boolean positive;
        final LocalAnalytics.Reaction reaction;
        Pending(Object key, Trigger origin, LocalAnalytics.Reaction reaction) {
            this.key = new WeakReference<>(key);
            owner = new WeakReference<>(origin.owner);
            work = new WeakReference<>(origin.work);
            function = new WeakReference<>(origin.function);
            token = origin.token; id = origin.id; method = origin.method; positive = origin.positive;
            this.reaction = reaction;
        }
    }

    private Pending capture(Object key, Object work, boolean positive) {
        if (trigger.work != work || !trigger.id.equals(id(work)) || !trigger.token.equals(store.currentVisitToken(trigger.id))) return null;
        Pending previous = take(pending,key,entry -> entry.id.equals(trigger.id) && entry.positive == positive);
        if (previous != null) {
            previous.reaction.failure();
            // Repeated requests with the same sender and target are indistinguishable in a Pair.
            return null;
        }
        LocalAnalytics.Reaction reaction = store.beginReaction(trigger.id,"like",positive,trigger.source);
        if (reaction == null) return null;
        Pending sent = new Pending(key,trigger,reaction);
        remember(pending,sent);
        return sent;
    }

    private static void remember(List<Pending> list, Pending sent) {
        if (list.size() >= 64) list.remove(0).reaction.failure();
        list.add(sent);
    }

    private static Pending take(List<Pending> list, Object key) {
        return take(list,key,entry -> true);
    }

    private static Pending take(List<Pending> list, Object key, Predicate<Pending> matches) {
        for (Iterator<Pending> iter = list.iterator(); iter.hasNext();) {
            Pending sent = iter.next();
            Object target = sent.key.get();
            if (target == null) {
                iter.remove();
                sent.reaction.failure();
            } else if (target == key && matches.test(sent)) {
                iter.remove();
                return sent;
            }
        }
        return null;
    }
}
