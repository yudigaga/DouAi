package com.douai.module.feature;

import android.os.Bundle;
import android.os.Looper;
import android.view.View;

import com.douai.module.analytics.LocalAnalytics;
import com.douai.module.diagnostics.DouAiLog;
import io.github.libxposed.api.XposedInterface;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** Douyin 41.7 avatar follows and feed menu unfollows. The failure path also publishes a status. */
final class AnalyticsFollowHook {
    private static final String APP = "com.ss.android.ugc.aweme.";
    private static final String AVATAR = APP + "feed.quick.presenter.FeedAvatarPresenter";
    private static final ThreadLocal<View> AUTOMATIC = new ThreadLocal<>();
    private final LocalAnalytics store;
    private final List<Action> staged = new ArrayList<>(), pending = new ArrayList<>();
    private final List<WeakReference<Object>> seen = new ArrayList<>();
    private Origin origin;
    private Dispatch sending;

    private AnalyticsFollowHook(LocalAnalytics store) { this.store = store; }

    static boolean performAutomaticClick(View button) {
        View previous = AUTOMATIC.get();
        AUTOMATIC.set(button);
        try { return button.performClick(); }
        finally {
            if (previous == null) AUTOMATIC.remove();
            else AUTOMATIC.set(previous);
        }
    }

    static void install(XposedInterface framework, ClassLoader loader, LocalAnalytics store,
                        List<BehaviorHookGroup> groups, Consumer<String> log) {
        BehaviorHookGroup group = new BehaviorHookGroup("local_analytics_follow", log);
        try {
            new AnalyticsFollowHook(store).bind(framework,loader,group);
            groups.add(group);
            store.reactionAvailable("follow");
        } catch (Exception | LinkageError failure) { group.fail(failure); }
    }

    private void bind(XposedInterface framework, ClassLoader loader, BehaviorHookGroup group) throws Exception {
        Class<?> avatar = loader.loadClass(AVATAR);
        Class<?> observer = loader.loadClass(AVATAR + "$observeVM$8");
        Class<?> center = loader.loadClass(APP + "arch.widgets.base.DataCenter");
        Class<?> video = loader.loadClass(APP + "feed.event.VideoEvent");
        Class<?> panel = loader.loadClass(APP + "feed.panel.BaseListFragmentPanel");
        Class<?> full = loader.loadClass(APP + "feed.panel.FullFeedFragmentPanel");
        Class<?> mask = LocalAnalyticsHook.reactionType(loader,"X.0n39");
        Class<?> login = LocalAnalyticsHook.reactionType(loader,"X.11yN");
        Class<?> presenter = LocalAnalyticsHook.reactionType(loader,"X.0pcg");
        Class<?> request = LocalAnalyticsHook.reactionType(loader,"X.0pcl");
        Class<?> status = loader.loadClass(APP + "profile.model.FollowStatus");
        group.add(framework,avatar.getDeclaredMethod("LJJLIIIJ",View.class),chain -> fromAvatar(chain,() -> {
            Object host = chain.getThisObject(), view = chain.getArg(0);
            if (view == null || HostTargets.read(host,"C") != view) return null;
            return new Origin(host,HostTargets.read(host,"h"),view == AUTOMATIC.get() ? "automatic" : "manual");
        }));
        group.add(framework,observer.getDeclaredMethod("LIZ",Object.class),chain -> fromAvatar(chain,() -> {
            Object host = HostTargets.read(chain.getThisObject(),"a");
            return new Origin(host,HostTargets.read(host,"h"),"unknown");
        }));
        group.add(framework,center.getDeclaredMethod("aI",Object.class,String.class),chain -> {
            if (origin != null && main() && "feed_internal_event".equals(chain.getArg(1))
                    && video.isInstance(chain.getArg(0))) {
                observe(() -> stage(chain.getThisObject(),chain.getArg(0)));
            }
            return chain.proceed();
        });
        group.add(framework,panel.getDeclaredMethod("LLLLIIIILLL",video),chain -> {
            if (!main() || staged.isEmpty()) return chain.proceed();
            return dispatch(chain,false,() -> bindVideo(chain.getThisObject(),chain.getArg(0)));
        });
        group.add(framework,login.getDeclaredMethod("onResultOK"),chain -> dispatch(chain,true,() -> {
            Object callback = chain.getThisObject();
            Object event = HostTargets.read(callback,"e"), item = HostTargets.read(callback,"b");
            Action action = find(staged,event);
            if (action == null || !action.positive || action.panel == null || action.panel.get() != HostTargets.read(callback,"a")
                    || item == null || action.work.get() != item || item != HostTargets.read(event,"param")
                    || !action.uid.equals(HostTargets.read(callback,"d"))
                    || !action.sec.equals(text(HostTargets.read(callback,"h")))) return null;
            return action;
        }));
        group.add(framework,login.getDeclaredMethod("onResultCancelled",Bundle.class),chain -> {
            if (main()) observe(() -> {
                Action action = find(staged,HostTargets.read(chain.getThisObject(),"e"));
                if (action != null) discard(action);
            });
            return chain.proceed();
        });
        group.add(framework,full.getDeclaredMethod("onMaskLayerCancelFollowEvent",mask),chain -> dispatch(chain,false,() -> {
            Object host = chain.getThisObject(), event = chain.getArg(0);
            if (!"long_press".equals(HostTargets.read(event,"LIZIZ"))
                    || !page(host).equals(HostTargets.read(event,"LIZJ"))) return null;
            Action action = begin(event,HostTargets.read(event,"LIZ"),false,"manual","long_press");
            if (action != null) action.panel = new WeakReference<>(host);
            return action;
        }));
        group.add(framework,presenter.getDeclaredMethod("LJIIJJI",request),chain -> {
            if (!main() || sending == null) return chain.proceed();
            Object sender = chain.getThisObject(), data = chain.getArg(0);
            Dispatch requestScope = sending;
            Object accepted = chain.proceed();
            observe(() -> accept(requestScope,sender,data,Boolean.TRUE.equals(accepted)));
            return accepted;
        });
        group.add(framework,presenter.getDeclaredMethod("onSuccess"),chain -> {
            if (main()) observe(() -> result(chain.getThisObject(),status));
            return chain.proceed();
        });
        group.add(framework,presenter.getDeclaredMethod("onFailed",Exception.class),chain -> {
            if (main()) observe(() -> {
                Action action = sent(chain.getThisObject());
                if (action != null) discard(action);
            });
            return chain.proceed();
        });
    }

    private record Origin(Object presenter, Object work, String source) {}
    private record Dispatch(Action action, boolean afterLogin) {}

    private static final class Action {
        WeakReference<Object> key, panel, sender;
        final WeakReference<Object> work;
        final String aid, uid, sec, from;
        String requestAid;
        final boolean positive;
        final LocalAnalytics.Reaction reaction;
        Action(Object event, Object item, String aid, String uid, String sec, String from,
               boolean positive, LocalAnalytics.Reaction reaction) {
            key = new WeakReference<>(event);
            work = new WeakReference<>(item);
            this.aid = aid; this.uid = uid; this.sec = sec; this.from = from;
            this.positive = positive; this.reaction = reaction;
        }
    }

    private Object fromAvatar(XposedInterface.Chain chain, Supplier<Origin> start) throws Throwable {
        if (!main() || !store.isEnabled()) return chain.proceed();
        Origin old = origin;
        origin = null;
        try {
            observe(() -> origin = start.get());
            return chain.proceed();
        } finally { origin = old; }
    }

    private Object dispatch(XposedInterface.Chain chain, boolean afterLogin, Supplier<Action> start) throws Throwable {
        if (!main() || !store.isEnabled()) return chain.proceed();
        Dispatch old = sending;
        sending = null;
        try {
            observe(() -> {
                Action action = start.get();
                if (action != null) sending = new Dispatch(action,afterLogin);
            });
            return chain.proceed();
        } finally { sending = old; }
    }

    private void stage(Object center, Object event) {
        if (origin.work == null || HostTargets.read(origin.presenter,"m") != center
                || origin.work != HostTargets.read(event,"param")
                || !"feed".equals(HostTargets.read(event,"from"))
                || !Boolean.TRUE.equals(HostTargets.read(event,"followFromAvatar"))) return;
        Object type = HostTargets.read(event,"type");
        boolean positive = Integer.valueOf(12).equals(type);
        if (!positive && !(Integer.valueOf(38).equals(type) && "follow_button".equals(HostTargets.read(event,"enterMethod")))) return;
        begin(event,origin.work,positive,origin.source,positive ? "feed" : "head_icon");
    }

    private Action begin(Object event, Object item, boolean positive, String source, String from) {
        if (item == null || Boolean.TRUE.equals(HostTargets.invoke(item,"getIsAdAweme")) || replay(event)) return null;
        Object author = HostTargets.read(item,"author");
        String aid = text(HostTargets.invoke(item,"getAid"));
        String uid = text(HostTargets.invoke(author,"getUid")), sec = text(HostTargets.invoke(author,"getSecUid"));
        if (aid.isEmpty() || uid.isEmpty()) return null;
        LocalAnalytics.Reaction reaction = store.beginFollow(aid,uid,positive,source,"long_press".equals(from));
        if (reaction == null) return null;
        Action action = new Action(event,item,aid,uid,sec,from,positive,reaction);
        remember(staged,action);
        return action;
    }

    private Action bindVideo(Object host, Object event) {
        Action action = find(staged,event);
        if (action == null || action.work.get() != HostTargets.read(event,"param")) return null;
        if (action.panel != null && action.panel.get() != host) return null;
        action.panel = new WeakReference<>(host);
        return action;
    }

    private void accept(Dispatch scope, Object sender, Object data, boolean accepted) {
        Action action = scope.action;
        Object host = action.panel.get();
        Object item = action.work.get();
        if (host == null || sender != HostTargets.read(host,"H") || host != HostTargets.read(sender,"mView")
                || item == null || item != HostTargets.read(data,"LJIIIIZZ")) return;
        if (!staged.remove(action)) return;
        // After login the host keeps the original creator and work in LJIIIIZZ, but
        // records the card currently on the panel in LJII and echoes it in FollowStatus.
        String requestAid = text(HostTargets.read(data,"LJII"));
        Object author = HostTargets.read(item,"author");
        Object expectedSource = scope.afterLogin ? HostTargets.invoke(host,"getCurrentAweme") : item;
        // g is assigned only after the native model accepts a request. Rejected clicks may
        // overwrite the inherited argument list while another follow is still in flight.
        if (!accepted || data != HostTargets.read(sender,"g")
                || !action.aid.equals(HostTargets.invoke(item,"getAid"))
                || !action.uid.equals(HostTargets.invoke(author,"getUid"))
                || !action.sec.equals(text(HostTargets.invoke(author,"getSecUid")))
                || !Integer.valueOf(action.positive ? 1 : 0).equals(HostTargets.read(data,"LIZJ"))
                || !action.uid.equals(HostTargets.read(data,"LIZ"))
                || !action.sec.equals(HostTargets.read(data,"LIZIZ"))
                || requestAid.isEmpty() || !requestAid.equals(HostTargets.invoke(expectedSource,"getAid"))
                || !action.from.equals(HostTargets.read(data,"LJIIIZ"))
                || !page(host).equals(HostTargets.read(data,"LJI"))) {
            action.reaction.failure();
            return;
        }
        for (Iterator<Action> it = pending.iterator(); it.hasNext();) {
            Action previous = it.next();
            if (previous.sender.get() == sender) {
                it.remove();
                previous.reaction.failure();
            }
        }
        action.key = new WeakReference<>(data);
        action.sender = new WeakReference<>(sender);
        action.requestAid = requestAid;
        remember(pending,action);
    }

    private Action sent(Object sender) {
        Action action = find(pending,HostTargets.read(sender,"g"));
        return action != null && action.sender.get() == sender ? action : null;
    }

    private void result(Object sender, Class<?> statusType) {
        Action action = sent(sender);
        if (action == null) return;
        Object status = HostTargets.invoke(HostTargets.read(sender,"mModel"),"getData");
        if (!statusType.isInstance(status) || replay(status)
                || !action.uid.equals(HostTargets.invoke(status,"LJLZ"))
                || !action.sec.equals(text(HostTargets.invoke(status,"LJLLLL")))
                || !action.requestAid.equals(HostTargets.invoke(status,"LJLJLJ"))) return;
        Object state = HostTargets.invoke(status,"getFollowStatus");
        boolean matches = action.positive ? Integer.valueOf(1).equals(state) || Integer.valueOf(2).equals(state)
                : Integer.valueOf(0).equals(state);
        pending.remove(action);
        if (matches && Integer.valueOf(0).equals(HostTargets.read(status,"status_code"))
                && Boolean.TRUE.equals(HostTargets.invoke(status,"LJZL"))) action.reaction.success(action.aid);
        else action.reaction.failure();
    }

    private boolean replay(Object event) {
        for (Iterator<WeakReference<Object>> it = seen.iterator(); it.hasNext();) {
            Object key = it.next().get();
            if (key == null) it.remove();
            else if (key == event) return true;
        }
        seen.add(new WeakReference<>(event));
        return false;
    }
    private static Action find(List<Action> actions, Object key) {
        for (Iterator<Action> it = actions.iterator(); it.hasNext();) {
            Action action = it.next();
            Object target = action.key.get();
            if (target == null) {
                it.remove();
                action.reaction.failure();
            } else if (key == target) return action;
        }
        return null;
    }
    private static void remember(List<Action> actions, Action action) {
        if (actions.size() >= 64) actions.remove(0).reaction.failure();
        actions.add(action);
    }
    private void discard(Action action) {
        staged.remove(action);
        pending.remove(action);
        action.reaction.failure();
    }
    private static String page(Object host) { return text(HostTargets.invoke(host,"getEventType")); }
    private static String text(Object value) { return value instanceof String text ? text : ""; }
    private static boolean main() { return Looper.myLooper() == Looper.getMainLooper(); }
    private static void observe(Runnable operation) {
        try { operation.run(); }
        catch (RuntimeException | LinkageError failure) { DouAiLog.failure("local_analytics","follow",failure); }
    }
}
