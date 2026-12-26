package com.douai.module.feature;

import android.os.Looper;
import android.text.SpannableStringBuilder;
import android.text.Spanned;

import com.douai.module.config.LocalOptions;
import com.douai.module.diagnostics.DouAiLog;
import com.douai.module.scan.HostAdaptation;
import com.douai.module.scan.HostScanReport;

import org.json.JSONObject;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Supplier;

import io.github.libxposed.api.XposedInterface;

/** Retains text for the local recall notice while leaving the host transaction and status intact. */
final class NativeRecall413 {
    private static final int MAX_RETAINED = 64;
    private static final String LABEL = "\n撤回前的消息\n";
    private record Item(long account, String conversation, String uuid, long sender) { }
    private record Retained(Item item, String text, long generation) { }

    private final Supplier<LocalOptions> options;
    private final Method splitRead;
    private final Method sdkUid, accountService, loggedIn, currentUser, uuid, recalled, ext;
    private final Method sender, conversation, conversationType, row, deleted, content, type;
    private final Map<Item, String> retained = new LinkedHashMap<>();
    private final ThreadLocal<Item> selfRecall = new ThreadLocal<>();
    private long accountScope, generation;

    private NativeRecall413(HostScanReport report, ClassLoader loader, Supplier<LocalOptions> options) throws Exception {
        this.options = options;
        splitRead = HostTargets.method(report, "adv_im_recall_read_split", loader);
        sdkUid = HostTargets.method(report, "adv_im_uid", loader);
        accountService = HostTargets.method(report, "media_account_service", loader);
        loggedIn = accountService.getReturnType().getMethod("isLogin");
        currentUser = HostTargets.method(report, "media_current_user", loader);
        uuid = HostTargets.method(report, "adv_im_message_uuid", loader);
        recalled = HostTargets.method(report, "adv_im_message_recalled", loader);
        ext = HostTargets.method(report, "adv_im_message_ext", loader);
        Class<?> message = uuid.getDeclaringClass();
        sender = message.getMethod("getSender");
        conversation = message.getMethod("getConversationId");
        conversationType = message.getMethod("getConversationType");
        row = message.getMethod("getRowId");
        deleted = message.getMethod("getDeleted");
        content = message.getMethod("getContent");
        type = message.getMethod("getMsgType");
    }

    static NativeRecall413 install(XposedInterface framework, BehaviorHookGroup group, HostScanReport report,
                                   ClassLoader loader, Supplier<LocalOptions> options) throws Exception {
        NativeRecall413 access = new NativeRecall413(report, loader, options);
        Method self = HostTargets.method(report, "adv_im_local_recall", loader);
        Method primary = HostTargets.method(report, "adv_im_recall_read_main", loader);
        access.attachUpdate(framework, group, HostTargets.method(report, "adv_im_recall_update_main", loader), primary);
        access.attachUpdate(framework, group, HostTargets.method(report, "adv_im_recall_update_split", loader), access.splitRead);
        access.attachUpdate(framework, group, HostTargets.method(report, "adv_im_recall_update_partial", loader), primary);
        group.add(framework, self, chain -> {
            Item previous = access.selfRecall.get();
            access.selfRecall.set(access.captureSelf(chain.getThisObject(), chain.getArg(0)));
            try { return chain.proceed(); }
            finally {
                if (previous == null) access.selfRecall.remove();
                else access.selfRecall.set(previous);
            }
        });
        Method legacy = HostTargets.method(report, "adv_im_recall_legacy_notice", loader);
        group.add(framework, legacy, chain -> {
            Object caption = chain.proceed();
            return caption instanceof CharSequence text && Looper.myLooper() == Looper.getMainLooper()
                    ? append(text, access.savedText(chain.getArg(0))) : caption;
        });
        access.attachModernNotice(framework, group, HostTargets.method(report, "adv_im_recall_modern_notice", loader));
        return access;
    }

    private void attachUpdate(XposedInterface framework, BehaviorHookGroup group, Method update, Method read) {
        group.add(framework, update, chain -> {
            Retained candidate = snapshot(chain.getThisObject(), chain.getArg(0), read);
            Object result = chain.proceed();
            if (candidate != null && Boolean.TRUE.equals(result)) retain(candidate);
            return result;
        });
    }

    private void attachModernNotice(XposedInterface framework, BehaviorHookGroup group, Method bind) throws Exception {
        Class<?> cell = bind.getDeclaringClass();
        Field scope = HostTargets.field(cell, "g");
        Class<?> nativeScope = Class.forName(HostAdaptation.currentProfile() == HostAdaptation.PROFILE_417
                ? "X.0vtl" : "X.1I1w", false, cell.getClassLoader());
        if (!scope.getType().isAssignableFrom(nativeScope)) throw new NoSuchFieldException("Recall notice scope");
        Field holder = HostTargets.field(nativeScope, "LIZ");
        Field message = HostTargets.field(holder.getType(), "y");
        Field view = HostTargets.field(cell, "r");
        if (message.getType() != uuid.getDeclaringClass()) throw new NoSuchFieldException("Recall notice message");
        Method getText = view.getType().getMethod("getText");
        Method setText = view.getType().getMethod("setText", CharSequence.class);
        group.add(framework, bind, chain -> {
            Object result = chain.proceed();
            if (Looper.myLooper() != Looper.getMainLooper()) return result;
            try {
                Object owner = chain.getThisObject();
                Object bridge = scope.get(owner);
                Object item = nativeScope.isInstance(bridge) ? holder.get(bridge) : null;
                Object widget = view.get(owner);
                if (item != null && widget != null && getText.invoke(widget) instanceof CharSequence caption) {
                    CharSequence shown = append(caption, savedText(message.get(item)));
                    if (shown != caption) setText.invoke(widget, shown);
                }
            } catch (ReflectiveOperationException | RuntimeException ignored) { }
            return result;
        });
    }

    private Item captureSelf(Object owner, Object message) {
        try {
            if (!options.get().enabled("prevent_message_recall")) return null;
            long account = currentAccount();
            Item item = matchesSdk(owner, account) ? item(account, message) : null;
            return item != null && item.sender == account ? item : null;
        } catch (ReflectiveOperationException | RuntimeException ignored) { return null; }
    }

    private Retained snapshot(Object dao, Object update, Method read) {
        try {
            if (!options.get().enabled("prevent_message_recall") || !uuid.getDeclaringClass().isInstance(update)
                    || !Boolean.TRUE.equals(recalled.invoke(update))) return null;
            long account = currentAccount();
            long epoch = syncScope(account);
            if (account <= 0 || !matchesSdk(dao, account)) return null;
            Item item = item(account, update);
            if (item == null) return null;
            Object flags = ext.invoke(update);
            if (!(flags instanceof Map<?, ?> map) || !ordinary(map, item.sender, item.equals(selfRecall.get()))
                    || !enabledFor(item)) return null;
            // This DAO resolves one parameterized UUID against its own already existing local rows.
            Object original = read.invoke(dao, item.uuid, false, false);
            if (!item.equals(item(account, original)) || Boolean.TRUE.equals(recalled.invoke(original))
                    || ((Number) row.invoke(original)).longValue() <= 0) return null;
            int originalType = ((Number) type.invoke(original)).intValue();
            if (originalType != 7 && originalType != 10001) return null;
            String json = (String) content.invoke(original);
            if (json == null || json.length() > 16_384) return null;
            String text = new JSONObject(json).optString("text", "");
            return text.trim().isEmpty() || text.length() > 4096 ? null : new Retained(item, text, epoch);
        } catch (ReflectiveOperationException | org.json.JSONException | RuntimeException ignored) { return null; }
    }

    private Item item(long account, Object message) throws ReflectiveOperationException {
        if (account <= 0 || !uuid.getDeclaringClass().isInstance(message)
                || ((Number) conversationType.invoke(message)).intValue() != 1
                || ((Number) deleted.invoke(message)).intValue() != 0) return null;
        String id = (String) uuid.invoke(message);
        String chat = (String) conversation.invoke(message);
        long from = ((Number) sender.invoke(message)).longValue();
        return id == null || id.isEmpty() || chat == null || chat.isEmpty() || from <= 0
                ? null : new Item(account, chat, id, from);
    }

    static boolean ordinary(Map<?, ?> flags, long sender, boolean confirmedLocalRecall) {
        if (sender <= 0 || !inactiveFlag(flags.get("s:ignore_visible"))
                || !inactiveFlag(flags.get("a:recall_show_shield"))
                || !inactiveFlag(flags.get("s:recall_role"))) return false;
        Object actor = flags.get("s:recall_uid");
        return actor == null ? confirmedLocalRecall : Long.toString(sender).equals(actor.toString());
    }

    private static boolean inactiveFlag(Object value) {
        return value == null || "0".equals(value.toString()) || "false".equalsIgnoreCase(value.toString());
    }

    private boolean enabledFor(Item item) {
        LocalOptions current = options.get();
        return current.enabled("prevent_message_recall")
                && current.enabled(item.sender == item.account ? "recall_self" : "recall_other", true);
    }

    private boolean matchesSdk(Object owner, long account) throws ReflectiveOperationException {
        Object sdk = sdkContext(owner, splitRead.getDeclaringClass());
        return account > 0 && sdkUid.getDeclaringClass().isInstance(sdk)
                && ((Number) sdkUid.invoke(sdk)).longValue() == account;
    }

    static Object sdkContext(Object owner, Class<?> splitDao) {
        boolean split417 = HostAdaptation.currentProfile() == HostAdaptation.PROFILE_417 && splitDao.isInstance(owner);
        return HostTargets.read(owner, split417 ? "sdkContext" : "imSdkContext");
    }

    private long currentAccount() {
        try {
            Object service = accountService.invoke(null);
            if (service == null || !Boolean.TRUE.equals(loggedIn.invoke(service))) return 0;
            Object profile = currentUser.invoke(service);
            Object uid = HostTargets.read(profile, "uid");
            return uid == null ? 0 : Math.max(0, Long.parseLong(uid.toString()));
        } catch (ReflectiveOperationException | RuntimeException ignored) { return 0; }
    }

    private synchronized long syncScope(long account) {
        long active = options.get().enabled("prevent_message_recall") ? account : 0;
        if (active != accountScope) {
            clear();
            accountScope = active;
        }
        return generation;
    }

    synchronized void clear() {
        retained.clear();
        accountScope = 0;
        generation++;
    }

    private void retain(Retained entry) {
        long epoch = syncScope(currentAccount());
        synchronized (this) {
            if (epoch != generation || epoch != entry.generation || entry.item.account != accountScope
                    || !enabledFor(entry.item) || retained.containsKey(entry.item)) return;
            if (retained.size() >= MAX_RETAINED) retained.remove(retained.keySet().iterator().next());
            retained.put(entry.item, entry.text);
        }
        DouAiLog.event("prevent_message_recall", "local_text", "snapshot_retained", "scope=local_memory;contents_logged=false");
    }

    boolean hasSavedText(Object message) {
        synchronized (this) { if (retained.isEmpty()) return false; }
        return savedText(message) != null;
    }

    private String savedText(Object message) {
        try {
            long account = currentAccount();
            long epoch = syncScope(account);
            Item item = item(account, message);
            if (item == null || !enabledFor(item) || !Boolean.TRUE.equals(recalled.invoke(message))) return null;
            synchronized (this) { return epoch == generation && accountScope == account ? retained.get(item) : null; }
        } catch (ReflectiveOperationException | RuntimeException ignored) { return null; }
    }

    private static final class LocalTextSpan { }

    static CharSequence append(CharSequence caption, String text) {
        int end = caption.length();
        if (caption instanceof Spanned rich) {
            for (LocalTextSpan span : rich.getSpans(0, end, LocalTextSpan.class)) {
                end = Math.min(end, rich.getSpanStart(span));
            }
        }
        if (text == null && end == caption.length()) return caption;
        SpannableStringBuilder result = new SpannableStringBuilder(caption, 0, end);
        if (text != null) {
            result.append(LABEL).append(text);
            result.setSpan(new LocalTextSpan(), end, result.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        return result;
    }
}
