package com.douai.module.feature;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.text.SpannableStringBuilder;
import android.widget.Toast;

import com.douai.module.diagnostics.DouAiLog;
import com.douai.module.config.LocalOptions;
import com.douai.module.scan.HostAdaptation;
import com.douai.module.scan.HostScanReport;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;

import io.github.libxposed.api.XposedInterface;

/** Converts the text on the user's publish action into a native audio attachment. */
public final class NativeCommentSpeechHook implements AutoCloseable {
    private final List<XposedInterface.HookHandle> handles = new ArrayList<>();
    private final Field attachmentField;
    private final Field textField;
    private final Field audioField;
    private final Method modelCopy;
    private final Method attachmentCopy;
    private final NativeCommentAudioModel audioModel;
    private final CommentRoute route;
    private final Consumer<String> log;
    private final ThreadLocal<Boolean> reentry = new ThreadLocal<>();
    private volatile Context context;
    private volatile LocalOptions options;
    private volatile boolean closed;
    private SpeechSynthesis pending;
    private DouAiLog.Operation pendingTrace;
    private HashVoiceGesture pendingGesture;
    private final List<HashVoiceGesture> longPresses = new ArrayList<>();
    private long generation;
    private volatile java.util.function.Predicate<Object> automaticPublish = ignored -> false;

    NativeCommentSpeechHook(Class<?> model, Class<?> attachment, Class<?> audio,
                                      Method modelCopy, Method attachmentCopy, LocalOptions options,
                                      Consumer<String> log) throws Exception {
        this(model, attachment, audio, modelCopy, attachmentCopy, options, log, null);
    }

    private NativeCommentSpeechHook(Class<?> model, Class<?> attachment, Class<?> audio,
                                    Method modelCopy, Method attachmentCopy, LocalOptions options,
                                    Consumer<String> log, CommentRoute route) throws ReflectiveOperationException {
        this.attachmentField = HostTargets.field(model, "A");
        this.textField = HostTargets.field(model, "a");
        this.audioField = HostTargets.field(attachment, "audio");
        this.modelCopy = modelCopy;
        this.attachmentCopy = attachmentCopy;
        this.audioModel = NativeCommentAudioModel.resolve(audio);
        this.route = route;
        this.options = options;
        this.log = log;
    }

    public static NativeCommentSpeechHook install(XposedInterface framework, HostScanReport report,
                                                    ClassLoader loader, LocalOptions options,
                                                    Consumer<String> log) throws Exception {
        Class<?> model = HostTargets.type(report, "comment_publish_model", loader);
        Class<?> attachment = HostTargets.type(report, "comment_attachment_model", loader);
        Class<?> audio = HostTargets.type(report, "comment_audio_model", loader);
        Method checked = HostTargets.method(report, "comment_publish_submit_checked", loader);
        boolean host413 = HostAdaptation.currentProfile() == HostAdaptation.PROFILE_413;
        CommentRoute route = null;
        if (host413) {
            if (Modifier.isStatic(checked.getModifiers()) || checked.getReturnType() != boolean.class
                    || checked.getParameterCount() != 1 || checked.getParameterTypes()[0] != model
                    || HostTargets.field(model, "A").getType() != attachment
                    || HostTargets.field(attachment, "audio").getType() != audio) {
                throw new IllegalStateException("Checked comment speech contract changed");
            }
            route = new CommentRoute(model, HostTargets.method(report, "media_account_service", loader),
                    HostTargets.method(report, "media_current_user", loader));
        }
        NativeCommentSpeechHook hook = new NativeCommentSpeechHook(
                model, attachment, audio,
                HostTargets.method(report, "comment_publish_model_copy", loader),
                HostTargets.method(report, "comment_attachment_copy", loader),
                options, log == null ? ignored -> { } : log, route);
        try {
            Method[] methods = host413 ? new Method[]{checked} : new Method[]{
                    HostTargets.method(report, "comment_publish_submit", loader), checked};
            for (Method method : methods) {
                String id = method == checked ? "comment_publish_submit_checked" : "comment_publish_submit";
                XposedInterface.HookHandle handle = framework.hook(method).setId("DouAi.CommentSpeech." + id)
                        .setExceptionMode(XposedInterface.ExceptionMode.PASSTHROUGH)
                        .intercept(chain -> hook.intercept(chain, method));
                if (handle == null) throw new IllegalStateException("Empty comment speech handle");
                hook.handles.add(handle);
            }
            return hook;
        } catch (Throwable failure) {
            hook.close();
            if (failure instanceof Exception) throw (Exception) failure;
            throw (Error) failure;
        }
    }

    public void setContext(Context context) { this.context = context == null ? null : context.getApplicationContext(); }

    public void setAutomaticPublishGuard(java.util.function.Predicate<Object> guard) {
        automaticPublish = guard == null ? ignored -> false : guard;
    }

    public synchronized void setOptions(LocalOptions options) {
        boolean changed = !this.options.samePrefix(options, "tts_");
        this.options = options;
        if (changed || pending != null && !speechEnabled(options, pendingGesture != null)) {
            generation++;
            if (pending != null) { if (pendingTrace != null) pendingTrace.finish(DouAiLog.Outcome.CANCELLED, "speech_settings_changed", "native_submit_observed=false"); pendingTrace = null; pending.close(); pending = null; }
            if (pendingGesture != null) pendingGesture.cancel();
            pendingGesture = null;
        }
        if (!options.enabled(HashLongPressVoiceHook.OPTION)) {
            for (HashVoiceGesture gesture : longPresses) gesture.cancel();
        }
    }

    synchronized boolean armLongPress(HashVoiceGesture gesture) {
        if (closed || !options.enabled(HashLongPressVoiceHook.OPTION) || !gesture.canSend() || pending != null) return false;
        for (int index = 0; index < longPresses.size(); index++) {
            HashVoiceGesture previous = longPresses.get(index);
            if (!previous.matches(gesture.draft, gesture.group, gesture.service, gesture.reply)) continue;
            // A new deliberate gesture may retry a known failure. Any late old confirmation
            // can only claim this new voice operation once; it can never fall back to text.
            if (!previous.canRetry()) return false;
            longPresses.set(index, gesture);
            return true;
        }
        // Do not evict a live/tombstoned gesture: a delayed confirmation still needs its text guard.
        if (longPresses.size() >= 128) return false;
        longPresses.add(gesture);
        return true;
    }

    private synchronized HashVoiceGesture longPress(Object model, String text) throws ReflectiveOperationException {
        if (longPresses.isEmpty() || !text.startsWith("#")) return null;
        String[] key = HashLongPressVoiceHook.commentKey(HostTargets.field(model.getClass(), "y").get(model),
                HostTargets.field(model.getClass(), "p").get(model));
        for (HashVoiceGesture gesture : longPresses) {
            if (gesture.matches(text, key[0], key[1], key[2])) return gesture;
        }
        return null;
    }

    static boolean speechEnabled(LocalOptions options, boolean longPress) {
        return options.enabled(longPress ? HashLongPressVoiceHook.OPTION : "comment_tts");
    }

    Object intercept(XposedInterface.Chain chain, Method submit) throws Throwable {
        Object deferred = submit.getReturnType() == boolean.class ? Boolean.FALSE : null;
        LocalOptions current = options;
        if (closed || Boolean.TRUE.equals(reentry.get())) {
            return chain.proceed();
        }
        synchronized (this) {
            if (longPresses.isEmpty() && (!current.enabled("comment_tts") || context == null)) { DouAiLog.event("comment_tts", "eligibility", "disabled_or_not_ready", "enabled=" + current.enabled("comment_tts") + ";context_ready=" + (context != null)); return chain.proceed(); }
        }
        Object original = chain.getArg(0);
        if (original == null) return chain.proceed();
        if (automaticPublish.test(original)) return chain.proceed();
        Object rawText = textField.get(original);
        String text = rawText instanceof String ? (String) rawText : "";
        HashVoiceGesture gesture;
        try { gesture = longPress(original, text); }
        catch (ReflectiveOperationException | RuntimeException failure) {
            synchronized (this) {
                for (HashVoiceGesture candidate : longPresses) {
                    if (!candidate.draft.equals(text)) continue;
                    candidate.cancel();
                    toast("无法核实评论目标，语音操作已取消，草稿已保留");
                    return deferred;
                }
            }
            throw failure;
        }
        if (gesture != null) {
            gesture.restoreAfterNativeClick();
            if (!speechEnabled(current, true) || !gesture.claim()) {
                toast("此语音操作已处理或输入目标已变化，草稿已保留");
                return deferred;
            }
        } else if (!current.enabled("comment_tts") || context == null) return chain.proceed();
        if (!text.startsWith("#") || text.substring(1).trim().isEmpty()) return gesture == null ? chain.proceed() : deferred;
        Object attachment = attachmentField.get(original);
        if (!isTextOnly(attachment, text)) {
            if (gesture == null) return chain.proceed();
            gesture.cancel();
            toast("请先清除图片、音频等附件，再长按发送语音；草稿已保留");
            return deferred;
        }
        if (context == null) {
            if (gesture != null) gesture.cancel();
            toast("评论语音入口未就绪，草稿已保留"); return deferred;
        }
        String speechText = text.substring(1).trim();
        DouAiLog.Operation trace = gesture == null ? DouAiLog.begin("comment_tts", "native_publish_action")
                : gesture.beginSpeechOperation();
        trace.stage("speech_prepare", "chars=" + speechText.length() + ";attachment_text_only=true");
        Object model;
        Object copied;
        CommentRoute.Identity identity;
        try {
            identity = route == null ? null : route.identity(original);
            model = modelCopy.invoke(original);
            copied = attachmentCopy.invoke(attachment);
            if (route != null) {
                if (model == null || model == original || copied == null || copied == attachment) {
                    throw new IllegalStateException("Comment copy is not detached");
                }
                route.preserve(original, model);
            }
            attachmentField.set(model, copied);
        } catch (ReflectiveOperationException | RuntimeException failure) {
            trace.error("copy_comment_model", failure);
            trace.finish(DouAiLog.Outcome.FAILED, "model_copy_failed", "native_submit_observed=false");
            if (gesture == null && route == null) throw failure;
            if (gesture != null) gesture.cancel();
            safeLog("Long-press comment model rejected; exception=" + failure.getClass().getSimpleName());
            toast("评论语音入口异常，草稿已保留");
            return deferred;
        }
        Object receiver = chain.getThisObject();
        synchronized (this) {
            if (pending != null) {
                trace.finish(DouAiLog.Outcome.SKIPPED, "speech_busy", "native_submit_observed=false");
                if (gesture != null) gesture.cancel();
                toast("语音正在生成，请稍候");
                return deferred;
            }
            toast("正在生成评论语音");
            long epoch = generation;
            pendingGesture = gesture;
            pendingTrace = trace;
            trace.wrap(() -> { pending = SpeechSynthesis.synthesize(context, speechText, current, (result, failure) -> {
                synchronized (NativeCommentSpeechHook.this) {
                    if (closed || epoch != generation || !speechEnabled(options, gesture != null)) {
                        trace.finish(DouAiLog.Outcome.CANCELLED, "speech_callback_invalidated", "closed=" + closed + ";epoch_current=" + (epoch == generation));
                        if (result != null) result.file.delete();
                        return;
                    }
                    pending = null;
                    pendingTrace = null;
                    pendingGesture = null;
                }
                if (gesture != null && !gesture.canSend()) {
                    trace.finish(DouAiLog.Outcome.CANCELLED, "draft_or_target_changed", "native_submit_observed=false");
                    if (result != null) result.file.delete();
                    gesture.cancel();
                    toast("评论或草稿已变化，已取消语音发送");
                    return;
                }
                if (result == null) {
                    trace.finish(DouAiLog.Outcome.FAILED, "speech_synthesis_failed", "failure_ref=" + DouAiLog.reference(failure) + ";native_submit_observed=false");
                    if (gesture != null) gesture.cancel();
                    toast(failure); safeLog("Comment speech failed: " + failure); return;
                }
                boolean nativeSubmitStarted = false;
                try {
                    if (route != null && (!identity.equals(route.identity(model))
                            || !Objects.equals(text, textField.get(original))
                            || attachmentField.get(original) != attachment
                            || !isTextOnly(attachment, text)
                            || !identity.equals(route.identity(original)))) {
                        trace.finish(DouAiLog.Outcome.CANCELLED, "draft_or_target_changed", "native_submit_observed=false");
                        if (gesture != null) gesture.cancel();
                        toast("账号、评论目标或草稿已变化，已取消语音发送");
                        return;
                    }
                    trace.stage("speech_ready", "bytes=" + result.file.length() + ";duration_ms=" + result.durationMillis);
                    Object audio = audioModel.create(result.file, CommentAudioWaveform.nativeFallback(), result.durationMillis);
                    audioField.set(copied, audio);
                    HostTargets.field(copied.getClass(), "text").set(copied, new SpannableStringBuilder());
                    textField.set(model, "");
                    HostTargets.field(model.getClass(), "d").set(model, Collections.emptyList());
                    reentry.set(Boolean.TRUE);
                    trace.stage("native_submit", "media=voice;business_success=false");
                    nativeSubmitStarted = true;
                    submit.invoke(receiver, model);
                    trace.finish(DouAiLog.Outcome.UNCONFIRMED, "native_audio_comment_submitted", "native_method_returned=true;owned_remote_ack_observed=false");
                    com.douai.module.analytics.LocalAnalytics.feature("comment_tts", "评论语音提交");
                    safeLog("Submitted synthesized audio through the native comment publish workflow");
                } catch (ReflectiveOperationException | RuntimeException error) {
                    if (gesture != null) gesture.cancel();
                    Throwable cause = error instanceof InvocationTargetException ? ((InvocationTargetException) error).getCause() : error;
                    trace.error("native_speech_publish", cause);
                    trace.finish(nativeSubmitStarted ? DouAiLog.Outcome.UNCONFIRMED : DouAiLog.Outcome.FAILED, nativeSubmitStarted ? "native_submit_threw" : "audio_attachment_failed", "remote_side_effect_unknown=" + nativeSubmitStarted);
                    safeLog("Native comment speech publish failed: " + cause);
                    toast("评论语音提交失败，请重试");
                } finally {
                    reentry.remove();
                    if (nativeSubmitStarted) new Handler(Looper.getMainLooper()).postDelayed(result.file::delete, 600_000);
                    else result.file.delete();
                }
            }); }).run();
        }
        return deferred;
    }

    private static final class CommentRoute {
        private final Field work, reply, group, service, cid;
        private final List<Field> fields;
        private final Method accountService, currentUser;

        CommentRoute(Class<?> model, Method accountService, Method currentUser) throws NoSuchFieldException {
            this.accountService = accountService;
            this.currentUser = currentUser;
            work = HostTargets.field(model, "y");
            reply = HostTargets.field(model, "p");
            group = HostTargets.field(work.getType(), "groupId");
            service = HostTargets.field(work.getType(), "serviceId");
            cid = HostTargets.field(reply.getType(), "cid");
            // The host's LIZ copy omits these fields read by checked submit and request construction.
            fields = List.of(work, reply, HostTargets.field(model, "q"), HostTargets.field(model, "r"),
                    HostTargets.field(model, "E"), HostTargets.field(model, "v"), HostTargets.field(model, "k"));
        }

        void preserve(Object original, Object copy) throws IllegalAccessException {
            for (Field field : fields) field.set(copy, field.get(original));
        }

        Identity identity(Object model) throws ReflectiveOperationException {
            Object user = currentUser.invoke(accountService.invoke(null));
            Object uid = HostTargets.invoke(user, "getUid");
            Object context = work.get(model);
            Object target = reply.get(model);
            Object workId = context == null ? null : group.get(context);
            Object serviceId = context == null ? null : service.get(context);
            Object targetId = target == null ? "" : cid.get(target);
            if (!(uid instanceof String account) || account.isEmpty()
                    || !(workId instanceof String video) || video.isEmpty()
                    || serviceId != null && !(serviceId instanceof String) || !(targetId instanceof String comment)
                    || target != null && comment.isEmpty()) {
                throw new IllegalStateException("Missing native comment speech target");
            }
            return new Identity(account, video, (String) serviceId, comment);
        }

        private record Identity(String account, String work, String service, String reply) { }
    }

    static boolean isTextOnly(Object attachment, String text) {
        if (attachment == null || text == null || text.trim().isEmpty()) return false;
        for (String field : new String[]{"audio", "emoji", "video", "cameraStruct", "groupChat"}) {
            if (HostTargets.read(attachment, field) != null) return false;
        }
        Object images = HostTargets.read(attachment, "imageList");
        return !(images instanceof List<?>) || ((List<?>) images).isEmpty();
    }

    @Override public synchronized void close() {
        closed = true;
        generation++;
        options = new LocalOptions(Collections.emptyMap());
        if (pending != null) { if (pendingTrace != null) pendingTrace.finish(DouAiLog.Outcome.CANCELLED, "hook_closed", "native_submit_observed=false"); pendingTrace = null; pending.close(); pending = null; }
        for (HashVoiceGesture gesture : longPresses) gesture.cancel();
        longPresses.clear();
        pendingGesture = null;
        for (int index = handles.size() - 1; index >= 0; index--) {
            try { handles.get(index).unhook(); }
            catch (Throwable failure) { safeLog("Comment speech unhook failed: " + failure.getMessage()); }
        }
        handles.clear();
    }

    private void toast(String message) {
        Context target = context;
        if (target == null || message == null) return;
        new Handler(Looper.getMainLooper()).post(() -> Toast.makeText(target, message, Toast.LENGTH_SHORT).show());
    }

    private void safeLog(String message) {
        try { log.accept(message); } catch (Throwable ignored) { }
    }
}
