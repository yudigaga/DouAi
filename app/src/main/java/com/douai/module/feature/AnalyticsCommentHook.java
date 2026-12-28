package com.douai.module.feature;

import com.douai.module.analytics.LocalAnalytics;
import com.douai.module.diagnostics.DouAiLog;

import java.lang.ref.WeakReference;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.function.Consumer;

import io.github.libxposed.api.XposedInterface;

/** Keep the visit at submission across media upload, request reuse and delayed responses. */
final class AnalyticsCommentHook {
    private static final String COMMENT = "com.ss.android.ugc.aweme.comment.";
    private static final int MAX_PENDING = 64;
    private final LocalAnalytics store;
    private final Method rootId, directId;
    private final ThreadLocal<Object> inputOwner = new ThreadLocal<>();
    private final ThreadLocal<Pending> checking = new ThreadLocal<>();
    private final ThreadLocal<Retry> retrying = new ThreadLocal<>();
    private final List<Pending> pending = new ArrayList<>();

    private AnalyticsCommentHook(LocalAnalytics store, Method rootId, Method directId) {
        this.store = store;
        this.rootId = rootId;
        this.directId = directId;
    }

    static void install(XposedInterface framework, ClassLoader loader, LocalAnalytics store,
                        List<BehaviorHookGroup> groups, Consumer<String> log) {
        BehaviorHookGroup group = new BehaviorHookGroup("local_analytics_comment", log);
        try {
            Class<?> request = loader.loadClass(COMMENT + "data.publish.CommentPublishRequest");
            Class<?> presenter = loader.loadClass(COMMENT + "commentinputmanager.presenter.PublishPresenter");
            Class<?> comment = loader.loadClass(COMMENT + "model.Comment");
            Class<?> input = LocalAnalyticsHook.reactionType(loader, "X.0ch8");
            Class<?> model = LocalAnalyticsHook.reactionType(loader, "X.0cgk");
            Class<?> response = LocalAnalyticsHook.reactionType(loader, "X.0cgs");
            Class<?> replies = LocalAnalyticsHook.reactionType(loader, "X.0cSn");
            Class<?> retryCache = LocalAnalyticsHook.reactionType(loader, "X.0cUV");
            HostTargets.field(presenter,"f");
            HostTargets.field(input,"B");
            HostTargets.field(model,"n");
            HostTargets.field(model,"p");
            model.getDeclaredMethod("LIZIZ");
            HostTargets.field(response,"status_code");
            HostTargets.field(response,"comment");
            for (String name : List.of("cid","awemeId","replyId","replyToReplyId")) HostTargets.field(comment,name);
            AnalyticsCommentHook hook = new AnalyticsCommentHook(store,
                    replies.getDeclaredMethod("LJ",comment,model), replies.getDeclaredMethod("LJFF",comment,model));
            group.add(framework, presenter.getDeclaredMethod("LJIILIIL", input), hook::input);
            group.add(framework, presenter.getDeclaredMethod("LJIJJLI", comment), hook::retry);
            group.add(framework, retryCache.getDeclaredMethod("LJIILLIIL", comment), chain -> {
                Object original = chain.proceed();
                Retry retry = hook.retrying.get();
                if (retry != null && retry.row == chain.getArg(0)) retry.model = original;
                return original;
            });
            // Capture before NativeCommentSpeechHook can replace this model and defer submission.
            group.add(framework, request.getDeclaredMethod("LJIILLIIL", model),
                    XposedInterface.PRIORITY_DEFAULT + 1, hook::check);
            group.add(framework, model.getDeclaredMethod("LIZ"), hook::copy);
            group.add(framework, request.getDeclaredMethod("LJII",Object.class), hook::dispatch);
            group.add(framework, request.getDeclaredMethod("LJIJI",response,model), chain -> {
                hook.complete(chain.getThisObject(),chain.getArg(1),chain.getArg(0));
                return chain.proceed();
            });
            group.add(framework, request.getDeclaredMethod("LJ",Object.class,Throwable.class), chain -> {
                hook.failed(chain.getThisObject(),chain.getArg(0));
                return chain.proceed();
            });
            store.reactionAvailable("comment");
            groups.add(group);
        } catch (Exception | LinkageError failure) {
            group.fail(failure);
        }
    }

    private Object input(XposedInterface.Chain chain) throws Throwable {
        if (!store.isEnabled()) return chain.proceed();
        Object previous = inputOwner.get();
        Object method = HostTargets.read(chain.getArg(0),"B");
        inputOwner.set("send_icon".equals(method) || "keyboard_send".equals(method)
                ? HostTargets.read(chain.getThisObject(),"f") : null);
        try { return chain.proceed(); }
        finally { inputOwner.set(previous); }
    }

    private Object retry(XposedInterface.Chain chain) throws Throwable {
        if (!store.isEnabled()) return chain.proceed();
        Retry previous = retrying.get();
        Object owner = HostTargets.read(chain.getThisObject(),"f"), row = chain.getArg(0);
        retrying.set(owner != null && row != null ? new Retry(owner,row) : null);
        try { return chain.proceed(); }
        finally { retrying.set(previous); }
    }

    private Object check(XposedInterface.Chain chain) throws Throwable {
        if (!store.isEnabled()) return chain.proceed();
        Pending previous = checking.get();
        Pending publication = null;
        try {
            publication = stage(chain.getThisObject(),chain.getArg(0));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            DouAiLog.failure("local_analytics","comment_submit",error);
        }
        checking.set(publication);
        try {
            // The host also returns false while an attachment is uploading.
            return chain.proceed();
        } catch (Throwable nativeError) {
            if (publication != null) discard(publication);
            throw nativeError;
        } finally {
            checking.set(previous);
        }
    }

    private Object copy(XposedInterface.Chain chain) throws Throwable {
        Object result = chain.proceed();
        Pending origin = checking.get();
        if (origin != null && origin.model.get() == chain.getThisObject() && result != null && result != chain.getThisObject()) {
            synchronized (pending) { origin.copy = new WeakReference<>(result); }
        }
        return result;
    }

    private Pending stage(Object owner, Object model) throws ReflectiveOperationException {
        if (owner == null || model == null) return null;
        Target target = target(model);
        synchronized (pending) {
            Pending previous = find(owner,model,true);
            if (previous != null && previous.failed) {
                discard(previous);
                previous = null;
            }
            if (previous != null) {
                if (!previous.dispatched && previous.copy.get() == model && previous.target.equals(target)) {
                    previous.model = previous.copy;
                    previous.copy = new WeakReference<>(null);
                    return previous;
                }
                // Two in-flight uses of the same request/model pair cannot be disambiguated.
                discard(previous);
                return null;
            }
            if (target == null) return null;
            Object marker = HostTargets.read(model,"n");
            String source = "douai_auto".equals(marker) || "douai_comment_reply".equals(marker)
                    ? "automatic" : inputOwner.get() == owner ? "manual" : "unknown";
            LocalAnalytics.Publication ticket = store.beginPublication(target.aid,!target.root.isEmpty(),source);
            if (ticket == null) return null;
            if (pending.size() >= MAX_PENDING)
                discard(pending.stream().filter(p -> p.failed).findFirst().orElse(pending.get(0)));
            Pending entry = new Pending(owner,model,target,ticket);
            pending.add(entry);
            return entry;
        }
    }

    private Object dispatch(XposedInterface.Chain chain) throws Throwable {
        Object owner = chain.getThisObject(), model = chain.getArg(0);
        Pending entry;
        synchronized (pending) {
            entry = find(owner,model,false);
            if (entry != null && entry.failed && !resume(entry,owner,model)) entry = null;
        }
        if (entry == null) return chain.proceed();
        Object observable;
        try { observable = chain.proceed(); }
        catch (Throwable nativeError) { discard(entry); throw nativeError; }
        try {
            if (observable == null || !entry.target.equals(target(model))) discard(entry);
            else synchronized (pending) { entry.dispatched = true; }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            discard(entry);
            DouAiLog.failure("local_analytics","comment_dispatch",error);
        }
        return observable;
    }

    // The retry presenter bypasses checked submit and sends the cached model directly.
    private boolean resume(Pending entry, Object owner, Object model) {
        Retry retry = retrying.get();
        if (retry == null || retry.owner != owner || retry.model != model || !entry.target.matches(retry.row)) return false;
        LocalAnalytics.Publication replacement = entry.ticket.retry();
        if (replacement == null) {
            discard(entry);
            return false;
        }
        entry.ticket = replacement;
        entry.failed = false;
        return true;
    }

    private void failed(Object owner, Object model) {
        synchronized (pending) {
            Pending entry = find(owner,model,false);
            if (entry == null || !entry.dispatched) return;
            entry.ticket.failure();
            entry.dispatched = false;
            entry.failed = true;
            entry.copy.clear();
        }
    }

    private void complete(Object owner, Object model, Object response) {
        Pending entry;
        synchronized (pending) {
            entry = find(owner,model,false);
            if (entry == null || !entry.dispatched) return;
            pending.remove(entry);
        }
        try {
            Object sent = HostTargets.read(response,"comment");
            String cid = id(HostTargets.read(sent,"cid"));
            Target expected = entry.target;
            if (Integer.valueOf(0).equals(HostTargets.read(response,"status_code"))
                    && !cid.isEmpty() && expected.equals(target(model))
                    && expected.matches(sent)) {
                entry.ticket.success(expected.aid,cid);
            } else entry.ticket.failure();
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            entry.ticket.failure();
            DouAiLog.failure("local_analytics","comment_result",error);
        }
    }

    private Target target(Object model) throws ReflectiveOperationException {
        String aid = id(HostTargets.invoke(model,"LIZIZ"));
        if (aid.isEmpty()) return null;
        Object parent = HostTargets.read(model,"p");
        String root = id(rootId.invoke(null,parent,model));
        String direct = id(directId.invoke(null,parent,model));
        if (root.isEmpty() && !direct.isEmpty()) return null;
        if (parent != null && (!matchesWork(parent,aid)
                || !(direct.isEmpty() ? root : direct).equals(id(HostTargets.read(parent,"cid"))))) return null;
        return new Target(aid,root,direct);
    }

    private static boolean matchesWork(Object comment, String aid) {
        Object work = HostTargets.read(comment,"awemeId");
        return work == null || "".equals(work) || aid.equals(work);
    }

    private static String id(Object value) {
        String clean = value instanceof String text ? text.trim() : "";
        return "0".equals(clean) ? "" : clean;
    }

    private void discard(Pending entry) {
        synchronized (pending) { pending.remove(entry); }
        entry.ticket.failure();
    }

    private Pending find(Object owner, Object model, boolean allowCopy) {
        for (Iterator<Pending> it=pending.iterator();it.hasNext();) {
            Pending p=it.next();
            Object request=p.owner.get(), submitted=p.model.get(), copy=p.copy.get();
            if (request==null || (submitted==null && copy==null)) {
                it.remove();
                p.ticket.failure();
            } else if (request==owner && model!=null && (submitted==model || allowCopy && copy==model)) return p;
        }
        return null;
    }

    private record Target(String aid,String root,String direct) {
        boolean matches(Object comment) {
            return aid.equals(HostTargets.read(comment,"awemeId"))
                    && root.equals(id(HostTargets.read(comment,"replyId")))
                    && direct.equals(id(HostTargets.read(comment,"replyToReplyId")));
        }
    }

    private static final class Retry {
        final Object owner, row;
        Object model;
        Retry(Object owner,Object row) { this.owner=owner; this.row=row; }
    }

    private static final class Pending {
        final WeakReference<Object> owner;
        WeakReference<Object> model, copy = new WeakReference<>(null);
        final Target target;
        LocalAnalytics.Publication ticket;
        boolean dispatched, failed;
        Pending(Object owner,Object model,Target target,LocalAnalytics.Publication ticket) {
            this.owner = new WeakReference<>(owner);
            this.model = new WeakReference<>(model);
            this.target = target;
            this.ticket = ticket;
        }
    }
}
