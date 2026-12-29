package com.douai.module.feature;

import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.View;

import com.douai.module.diagnostics.DouAiLog;

import java.lang.ref.WeakReference;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.function.Consumer;
import java.util.function.Supplier;

import io.github.libxposed.api.XposedInterface;

import static com.douai.module.feature.HostTargets.read;

/** This process's confirmed single-chat shares for the current account and local day. */
final class ShareReminder {
    private static final String APP = "com.ss.android.ugc.aweme.";
    private static final String PANEL = APP + "im.sdk.share.panel.";
    private static final long PENDING_MS = 5 * 60_000L;
    private final Class<?> userType;
    private final Method conversationOf;
    private final Supplier<LocalDate> today;
    private final Set<Key> sent = new HashSet<>();
    private final WeakHashMap<Ticket, Key> pending = new WeakHashMap<>();
    final ShareReminderBadges badges = new ShareReminderBadges(this);
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable dayCheck = () -> observe(this::checkScope);
    private volatile AutoCloseable listener;
    private LocalDate day;
    private long accountEpoch;
    private String account;

    private record Key(String aid, String uid) { }

    // Analytics may keep awaiting a receipt after reminders are switched off. No IDs live in its ticket.
    static final class Ticket {
        final WeakReference<Object> target;
        final long created = SystemClock.elapsedRealtime();
        Ticket(Object target) { this.target = new WeakReference<>(target); }
    }

    ShareReminder(Class<?> userType, Method conversationOf, Supplier<LocalDate> today) {
        this.userType = userType;
        this.conversationOf = conversationOf;
        this.today = today;
    }

    static ShareReminder install(XposedInterface framework, ClassLoader loader,
                                 List<BehaviorHookGroup> groups, Consumer<String> log) {
        BehaviorHookGroup hooks = new BehaviorHookGroup("share_reminder", log);
        try {
            Class<?> contact = loader.loadClass(APP + "im.service.model.IMContact");
            Class<?> user = loader.loadClass(APP + "im.service.model.IMUser");
            Class<?> viewModel = loader.loadClass(PANEL + "viewmodel.SharePanelViewModel");
            Method conversation = loader.loadClass("com.bytedance.ies.im.core.api.client.ConversationModel$Companion")
                    .getDeclaredMethod("LIZIZ", String.class);
            if (!Modifier.isStatic(conversation.getModifiers()) || conversation.getReturnType() != String.class
                    || !contact.isAssignableFrom(user) || user.getMethod("getUidS").getReturnType() != String.class
                    || HostTargets.field(viewModel, "f").getType() != loader.loadClass(APP + "sharer.ui.SharePackage")
                    || HostTargets.field(loader.loadClass("com.bytedance.im.core.model.Message"), "sender").getType() != long.class)
                throw new IllegalStateException("Share reminder identity contract changed");
            ShareReminder reminder = new ShareReminder(user, conversation, LocalDate::now);
            for (boolean modern : List.of(false, true)) {
                Class<?> holder = loader.loadClass(PANEL + (modern ? "adapter.v2." : "") + "viewholder.SharePanelHeadViewHolder");
                Method bind = holder.getDeclaredMethod(modern ? "B3" : "A3", contact);
                if (bind.getReturnType() != void.class || Modifier.isStatic(bind.getModifiers())
                        || HostTargets.field(holder, modern ? "b" : "d").getType() != contact
                        || HostTargets.field(holder, modern ? "d" : "a").getType() != viewModel
                        || HostTargets.field(holder, "f").getType() != loader.loadClass(APP + "base.ui.AvatarImageView"))
                    throw new IllegalStateException("Share avatar binding changed");
                hooks.add(framework, bind, chain -> {
                    if (!reminder.enabled() || Looper.myLooper() != Looper.getMainLooper()) return chain.proceed();
                    Object row = chain.getThisObject();
                    observe(() -> {
                        if (read(row, "f") instanceof View old) reminder.badges.unbind(old);
                    });
                    Object result = chain.proceed();
                    observe(() -> reminder.badges.bind(row, chain.getArg(0), modern));
                    return result;
                });
            }
            groups.add(hooks);
            return reminder;
        } catch (Exception | LinkageError failure) {
            hooks.fail(failure);
            return null;
        }
    }

    boolean enabled() { return listener != null; }

    // Host binding and message dispatch must complete even if the optional decoration fails.
    static void observe(Runnable action) {
        try { action.run(); }
        catch (RuntimeException | LinkageError failure) { DouAiLog.failure("share_reminder", "observer", failure); }
    }

    synchronized void setEnabled(boolean enabled) {
        if (enabled == enabled()) return;
        if (enabled) {
            listener = NativeFollowLists.listen(dayCheck);
            dayCheck.run();
        } else {
            try { listener.close(); }
            catch (Exception failure) { DouAiLog.failure("share_reminder", "unregister", failure); }
            listener = null;
            reset();
        }
    }

    private void reset() {
        sent.clear();
        pending.clear();
        day = null;
        account = null;
        main.removeCallbacks(dayCheck);
        if (Looper.myLooper() == Looper.getMainLooper()) observe(badges::clear);
        else main.post(() -> observe(badges::clear));
    }

    synchronized boolean checkScope() {
        if (!enabled()) return false;
        String uid = PlaybackBookmarks.account();
        FollowListSnapshot.State state = FollowListSnapshot.current();
        if (!PlaybackBookmarkStore.id(uid) || !uid.equals(state.accountUid)) {
            if (account != null) reset();
            return false;
        }
        LocalDate now = today.get();
        if (accountEpoch != state.accountEpoch || !uid.equals(account) || !now.equals(day)) {
            reset();
            accountEpoch = state.accountEpoch;
            account = uid;
            day = now;
            java.time.ZonedDateTime local = java.time.ZonedDateTime.now();
            main.postDelayed(dayCheck, java.time.Duration.between(local,
                    local.toLocalDate().plusDays(1).atStartOfDay(local.getZone())).toMillis() + 1);
        }
        return true;
    }

    private String recipient(Object contact) {
        if (!userType.isInstance(contact)) return null;
        Object value = HostTargets.invoke(contact, "getUidS");
        return value instanceof String uid && PlaybackBookmarkStore.id(uid) && !uid.equals(account) ? uid : null;
    }

    synchronized boolean canBind(Object contact) {
        return checkScope() && recipient(contact) != null;
    }

    synchronized List<Ticket> capture(String aid, List<?> targets) {
        if (!PlaybackBookmarkStore.id(aid) || !checkScope()) return List.of();
        List<Ticket> result = new ArrayList<>(targets.size());
        boolean any = false;
        for (Object target : targets) {
            String uid = recipient(target);
            Ticket ticket = null;
            if (uid != null) {
                ticket = new Ticket(target);
                pending.put(ticket, new Key(aid, uid));
                any = true;
            }
            result.add(ticket);
        }
        return any ? result : List.of();
    }

    synchronized boolean matches(Ticket ticket, String aid, Object target) {
        if (!checkScope()) return false;
        Key key = pending.get(ticket);
        return key != null && ticket.target.get() == target && key.aid.equals(aid) && key.uid.equals(recipient(target))
                && SystemClock.elapsedRealtime() - ticket.created < PENDING_MS;
    }

    synchronized void accepted(Ticket ticket, String aid, Object target, Object message, Object conversation) {
        if (!matches(ticket, aid, target)) return;
        Key key = pending.remove(ticket);
        if (!(read(message, "sender") instanceof Long sender) || !account.equals(Long.toString(sender))
                || !(conversation instanceof String id) || id.isBlank()) return;
        try {
            if (!id.equals(conversationOf.invoke(null, key.uid))) return;
        } catch (ReflectiveOperationException failure) {
            DouAiLog.failure("share_reminder", "conversation", failure);
            return;
        }
        if (sent.add(key)) main.post(() -> observe(badges::refresh));
    }

    synchronized boolean sentToday(String aid, Object contact) {
        if (aid == null || !checkScope()) return false;
        String uid = recipient(contact);
        return uid != null && sent.contains(new Key(aid, uid));
    }
}
