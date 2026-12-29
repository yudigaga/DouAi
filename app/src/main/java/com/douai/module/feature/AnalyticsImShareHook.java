package com.douai.module.feature;

import android.os.Bundle;

import com.douai.module.analytics.LocalAnalytics;
import com.douai.module.diagnostics.DouAiLog;

import java.lang.ref.WeakReference;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import io.github.libxposed.api.XposedInterface;

import static com.douai.module.feature.HostTargets.read;
import static com.douai.module.feature.LocalAnalyticsHook.reactionType;

/** 41.7 IM work shares. Only the work message's server acceptance closes a successful attempt. */
final class AnalyticsImShareHook {
    private static final int MAX_PENDING = 256;
    private static final String APP = "com.ss.android.ugc.aweme.";
    private static final String IM = "com.bytedance.im.core.model.";
    private final LocalAnalytics store;
    private final Class<?> workContent;
    private final Method sessionOf;
    private volatile ShareReminder reminder;
    private final List<Confirmation> confirmations = new ArrayList<>();
    private final List<Delivery> deliveries = new ArrayList<>();
    private final ThreadLocal<Object> panelSend = new ThreadLocal<>();

    AnalyticsImShareHook(LocalAnalytics store, Class<?> workContent, Method sessionOf) {
        this(store, workContent, sessionOf, null);
    }

    AnalyticsImShareHook(LocalAnalytics store, Class<?> workContent, Method sessionOf, ShareReminder reminder) {
        this.store = store;
        this.workContent = workContent;
        this.sessionOf = sessionOf;
        this.reminder = reminder;
    }

    private boolean observing() {
        return store.isEnabled() || reminder != null && reminder.enabled();
    }

    static ShareReminder install(XposedInterface framework, ClassLoader loader, LocalAnalytics store,
                        List<BehaviorHookGroup> groups, Consumer<String> log) {
        BehaviorHookGroup hooks = new BehaviorHookGroup("local_analytics_share_im", log);
        try {
            Class<?> message = loader.loadClass(IM + "Message");
            Class<?> conversation = loader.loadClass(IM + "Conversation");
            Class<?> error = loader.loadClass(IM + "IMError");
            Class<?> content = loader.loadClass(APP + "im.sdk.chat.model.ShareAwemeContent");
            Class<?> panel = loader.loadClass(APP + "im.sdk.share.panel.SharePanelWidget");
            Class<?> command = loader.loadClass("Y.Ad8S510S0300000_45");
            Class<?> context = reactionType(loader, "X.1V30");
            Class<?> share = loader.loadClass(APP + "sharer.ui.SharePackage");
            for (String field : List.of("uuid", "contentObj", "conversationType", "conversationId", "msgStatus", "msgId", "localExt"))
                HostTargets.field(message, field);
            HostTargets.field(content, "itemId");
            HostTargets.field(share, "itemType");
            HostTargets.field(share, "extras");
            HostTargets.field(HostTargets.field(panel, "b").getType(), "LIZ");
            for (String field : List.of("$t", "l0", "l1")) HostTargets.field(command, field);
            for (String field : List.of("A", "C", "z")) HostTargets.field(context, field);
            Method session = reactionType(loader, "X.1V3B").getDeclaredMethod("LJI", message);
            Method pipeline = reactionType(loader, "X.1V38").getDeclaredMethod("LIZ", Object.class, context);
            AnalyticsImShareHook hook = new AnalyticsImShareHook(store, content, session);
            hooks.add(framework, panel.getDeclaredMethod("LJIIIIZZ", List.class), chain -> {
                if (hook.observing()) observe(() -> hook.confirm(chain.getThisObject(), chain.getArg(0)));
                return chain.proceed();
            });
            hooks.add(framework, command.getDeclaredMethod("sendMsg"), chain -> {
                Object sender = chain.getThisObject();
                if (!Integer.valueOf(2).equals(read(sender, "$t"))) return chain.proceed();
                Object previous = hook.panelSend.get();
                hook.panelSend.set(sender);
                try { return chain.proceed(); }
                finally {
                    if (previous == null) hook.panelSend.remove();
                    else hook.panelSend.set(previous);
                }
            });
            hooks.add(framework, pipeline, chain -> {
                if (hook.observing()) observe(() -> hook.begin(chain.getArg(0), chain.getArg(1), hook.panelSend.get()));
                return chain.proceed();
            });
            for (boolean mixed : List.of(false, true)) {
                Class<?> callback = reactionType(loader, mixed ? "X.1W4x" : "X.1W4y");
                for (String field : mixed ? List.of("a", "b", "d") : List.of("d", "e")) HostTargets.field(callback, field);
                hooks.add(framework, callback.getDeclaredMethod("LIZJ", conversation, message), chain -> {
                    if (hook.observing()) observe(() -> hook.sending(chain.getThisObject(), chain.getArg(1), mixed));
                    return chain.proceed();
                });
                hooks.add(framework, callback.getDeclaredMethod("LIZLLL", conversation, message), chain -> {
                    if (hook.observing()) observe(() -> hook.result(chain.getThisObject(), chain.getArg(1), mixed, true));
                    return chain.proceed();
                });
                hooks.add(framework, callback.getDeclaredMethod("LIZ", conversation, message, error), chain -> {
                    if (hook.observing()) observe(() -> hook.result(chain.getThisObject(), chain.getArg(1), mixed, false));
                    return chain.proceed();
                });
            }
            store.reactionAvailable("share_im");
            groups.add(hooks);
            hook.reminder = ShareReminder.install(framework, loader, groups, log);
            return hook.reminder;
        } catch (Exception | LinkageError failure) {
            hooks.fail(failure);
            return null;
        }
    }

    private static void observe(Runnable action) {
        try { action.run(); }
        catch (RuntimeException | LinkageError failure) { DouAiLog.failure("local_analytics", "share_im", failure); }
    }

    static String aid(Object pkg) {
        if (!"aweme".equals(read(pkg, "itemType")) || !(read(pkg, "extras") instanceof Bundle extras)) return null;
        String id = extras.getString("aid");
        if (id == null || id.isEmpty()) return null;
        String item = extras.getString("a:share_item_id");
        String wireId = extras.getString("item_id_string");
        // Xigua's wire item ID carries a tag. Both independent original ID fields must agree.
        if (!id.equals(wireId)) return id.equals(item) && (id + ":1").equals(wireId) ? id : null;
        return item == null || id.equals(item) ? id : null;
    }

    private static final class Confirmation {
        final WeakReference<Object> widget, pkg, selection;
        final String aid;
        final LocalAnalytics.ShareOrigin origin;
        final List<ShareReminder.Ticket> tickets;

        Confirmation(Object widget, Object pkg, Object selection, String aid, LocalAnalytics.ShareOrigin origin,
                     List<ShareReminder.Ticket> tickets) {
            this.widget = new WeakReference<>(widget);
            this.pkg = new WeakReference<>(pkg);
            this.selection = new WeakReference<>(selection);
            this.aid = aid;
            this.origin = origin;
            this.tickets = tickets;
        }
    }

    /** The permission check may detach the panel before it invokes the actual send command. */
    synchronized void confirm(Object widget, Object selected) {
        if (!(selected instanceof List<?> targets) || targets.isEmpty()) return;
        Object pkg = read(read(widget, "b"), "LIZ");
        String id = aid(pkg);
        if (id == null || !"chat_head".equals(((Bundle) read(pkg, "extras")).getString("platform"))) return;
        confirmations.removeIf(item -> item.widget.get() == null || item.selection.get() == null || item.selection.get() == selected);
        LocalAnalytics.ShareOrigin origin = store.isEnabled() ? store.captureImShare(id) : null;
        List<ShareReminder.Ticket> tickets = reminder == null ? List.of() : reminder.capture(id, targets);
        if (origin == null && tickets.isEmpty()) return;
        if (confirmations.size() >= MAX_PENDING) confirmations.remove(0);
        confirmations.add(new Confirmation(widget, pkg, selected, id, origin, tickets));
    }

    private Confirmation confirmed(Object sender, Object pkg, String id, List<?> targets) {
        Object widget = read(sender, "l0");
        if (widget == null || !(read(sender, "l1") instanceof List<?> selected) || selected.size() != targets.size()) return null;
        for (int i = 0; i < targets.size(); i++) if (selected.get(i) != targets.get(i)) return null;
        Iterator<Confirmation> iterator = confirmations.iterator();
        while (iterator.hasNext()) {
            Confirmation item = iterator.next();
            if (item.selection.get() != selected || item.widget.get() != widget || item.pkg.get() != pkg) continue;
            iterator.remove();
            return id.equals(item.aid) ? item : null;
        }
        return null;
    }

    private static final class Delivery {
        final String session, aid, wireId;
        final WeakReference<Object> pkg, target;
        final LocalAnalytics.ShareAttempt attempt;
        final ShareReminder.Ticket ticket;
        WeakReference<Object> callback;
        String uuid;

        Delivery(String session, String aid, Object pkg, Object target, LocalAnalytics.ShareAttempt attempt,
                 ShareReminder.Ticket ticket) {
            this.session = session;
            this.aid = aid;
            this.wireId = ((Bundle) read(pkg, "extras")).getString("item_id_string");
            this.pkg = new WeakReference<>(pkg);
            this.target = new WeakReference<>(target);
            this.attempt = attempt;
            this.ticket = ticket;
        }
    }

    synchronized void begin(Object pkg, Object context, Object sender) {
        String id = aid(pkg);
        if (id == null || read(context, "A") != pkg || !(read(context, "z") instanceof String session)
                || session.isEmpty() || !(read(context, "C") instanceof List<?> targets) || targets.isEmpty()) return;
        deliveries.removeIf(d -> d.pkg.get() == null || d.target.get() == null);
        for (Delivery item : deliveries) if (item.session.equals(session)) return;
        Confirmation confirmation = sender == null ? null : confirmed(sender, pkg, id, targets);
        if (sender != null && confirmation == null) return;
        LocalAnalytics.ShareOrigin origin = !store.isEnabled() ? null :
                confirmation == null ? store.captureImShare(id) : confirmation.origin;
        List<ShareReminder.Ticket> tickets = confirmation == null ? List.of() : confirmation.tickets;
        if (origin == null && tickets.isEmpty()) return;
        IdentityHashMap<Object, Boolean> seen = new IdentityHashMap<>();
        for (int i = 0; i < targets.size(); i++) {
            Object target = targets.get(i);
            if (target == null || seen.put(target, Boolean.TRUE) != null) continue;
            LocalAnalytics.ShareAttempt attempt = origin == null ? null : origin.begin(sender == null ? "unknown" : "manual", session);
            ShareReminder.Ticket ticket = tickets.size() == targets.size() ? tickets.get(i) : null;
            if (ticket != null && !reminder.matches(ticket, id, target)) ticket = null;
            if (attempt == null && ticket == null) continue;
            if (deliveries.size() >= MAX_PENDING) {
                Delivery oldest = deliveries.remove(0);
                if (oldest.attempt != null) oldest.attempt.failure();
            }
            deliveries.add(new Delivery(session, id, pkg, target, attempt, ticket));
        }
    }

    synchronized void sending(Object callback, Object message, boolean mixed) {
        match(callback, message, mixed, true, false);
    }

    synchronized void result(Object callback, Object message, boolean mixed, boolean success) {
        match(callback, message, mixed, false, success);
    }

    private void match(Object callback, Object message, boolean mixed, boolean beforeSend, boolean success) {
        if (deliveries.isEmpty() || message == null) return;
        Object pkg = read(callback, mixed ? "b" : "d");
        Object target = read(callback, mixed ? "d" : "e");
        String id = aid(pkg);
        if (id == null || target == null) return;
        // A text attachment can complete first on the same per-recipient callback.
        Object content = read(message, "contentObj");
        if (!workContent.isInstance(content) || !(read(content, "itemId") instanceof String contentId)
                || !(read(message, "uuid") instanceof String uuid) || uuid.isEmpty()) return;
        Object session;
        try { session = sessionOf.invoke(null, message); }
        catch (ReflectiveOperationException failure) { return; }
        if (mixed) {
            Object contextSession = read(read(callback, "a"), "z");
            if (contextSession == null || (session != null && !session.equals(contextSession))) return;
            session = contextSession;
        }
        Iterator<Delivery> iterator = deliveries.iterator();
        while (iterator.hasNext()) {
            Delivery item = iterator.next();
            if (item.pkg.get() != pkg || item.target.get() != target
                    || !item.aid.equals(id) || !contentId.equals(item.wireId)
                    || !contentId.equals(((Bundle) read(pkg, "extras")).getString("item_id_string"))) continue;
            // The host's message-to-session cache can evict an early recipient during multi-select.
            if (session != null && !item.session.equals(session)) continue;
            if (item.callback == null) {
                if (session == null) continue;
            } else if (item.callback.get() != callback || !uuid.equals(item.uuid)) continue;
            if (beforeSend) {
                item.callback = new WeakReference<>(callback);
                item.uuid = uuid;
                return;
            }
            iterator.remove();
            Object type = read(message, "conversationType");
            // Status 2 also covers messages visible only to the sender (server response 4).
            if (success && (Integer.valueOf(1).equals(type) || Integer.valueOf(2).equals(type))
                    && Integer.valueOf(2).equals(read(message, "msgStatus"))
                    && read(message, "msgId") instanceof Long serverId && serverId > 0
                    && read(message, "localExt") instanceof Map<?, ?> ext
                    && "0".equals(ext.get("s:send_response_extra_code"))) {
                Object conversation = read(message, "conversationId");
                if (item.attempt != null) item.attempt.accepted(id, Long.toString(serverId), conversation instanceof String key ? key : null);
                if (item.ticket != null && Integer.valueOf(1).equals(type))
                    reminder.accepted(item.ticket, id, target, message, conversation);
            } else if (item.attempt != null) item.attempt.failure();
            return;
        }
    }
}
