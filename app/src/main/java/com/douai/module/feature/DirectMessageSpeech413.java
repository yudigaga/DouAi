package com.douai.module.feature;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.view.ViewTreeObserver;
import android.widget.EditText;
import android.widget.Toast;

import com.douai.module.config.LocalOptions;
import com.douai.module.diagnostics.DouAiLog;
import com.douai.module.scan.HostAdaptation;
import com.douai.module.scan.HostScanReport;

import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Supplier;

import io.github.libxposed.api.XposedInterface;

/** The ordinary chat send control owns one synchronous text-send decision. */
final class DirectMessageSpeech413 implements AutoCloseable {
    private static final long OUTCOME_WAIT_MS = 30_000;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final List<XposedInterface.HookHandle> hooks = new ArrayList<>();
    private final ThreadLocal<Click> click = new ThreadLocal<>();
    private final NativeMessagingHooks messaging;
    private final Supplier<LocalOptions> options;
    private final Supplier<Context> context;
    private final Method drawerForLogic, text, editor, conversation;
    private final Field clickBranch, clickDrawer, drawerSend, drawerSession, logicSession;
    private final Class<?> privateSession;
    private volatile Request pending;
    private volatile boolean closed;
    private final Map<Submitted, Object> awaitingResult = new HashMap<>();

    private DirectMessageSpeech413(HostScanReport report, ClassLoader loader, Method listener,
                                   NativeMessagingHooks messaging, Supplier<LocalOptions> options,
                                   Supplier<Context> context) throws Exception {
        this.messaging = messaging;
        this.options = options;
        this.context = context;
        drawerForLogic = HostTargets.method(report, "dm_speech_input_api", loader);
        text = HostTargets.method(report, "dm_speech_content", loader);
        editor = HostTargets.method(report, "dm_speech_edit_text", loader);
        conversation = HostTargets.method(report, "dm_speech_conversation", loader);
        privateSession = HostTargets.type(report, "dm_speech_private_session", loader);
        clickBranch = HostTargets.field(listener.getDeclaringClass(), "$t");
        clickDrawer = HostTargets.field(listener.getDeclaringClass(), "l0");
        drawerSend = HostTargets.field(editor.getDeclaringClass(), "s");
        drawerSession = HostTargets.field(editor.getDeclaringClass(), "e");
        logicSession = HostTargets.field(drawerForLogic.getDeclaringClass(), "h");
        if (clickBranch.getType() != int.class || !View.class.isAssignableFrom(drawerSend.getType())
                || drawerSession.getType() != conversation.getDeclaringClass()
                || logicSession.getType() != drawerSession.getType()
                || privateSession.getSuperclass() != drawerSession.getType()) {
            throw new IllegalStateException("Native private send ownership changed");
        }
    }

    static DirectMessageSpeech413 install(XposedInterface framework, HostScanReport report, ClassLoader loader,
                                          NativeMessagingHooks messaging, Supplier<LocalOptions> options,
                                          Supplier<Context> context) throws Exception {
        if (messaging == null || !messaging.supportsUserAudio()) throw new IllegalStateException("Native audio sender unavailable");
        Method listener = HostTargets.method(report, "dm_speech_send_click", loader);
        Method send = HostTargets.method(report, "dm_speech_send", loader);
        DirectMessageSpeech413 hook = new DirectMessageSpeech413(report, loader, listener, messaging, options, context);
        try {
            hook.add(framework, listener, "PrimaryClick", hook::onClick);
            hook.add(framework, send, "TextSend", hook::onSend);
            return hook;
        } catch (RuntimeException | LinkageError failure) {
            hook.close();
            throw failure;
        }
    }

    private void add(XposedInterface framework, Method method, String name, XposedInterface.Hooker interceptor) {
        XposedInterface.HookHandle handle = framework.hook(method)
                .setId("DouAi.DirectSpeech413." + name)
                .setExceptionMode(XposedInterface.ExceptionMode.PASSTHROUGH)
                .intercept(interceptor);
        if (handle == null) throw new IllegalStateException("Native send hook unavailable: " + name);
        hooks.add(handle);
    }

    static boolean isPrimarySendClick(int branch, View clicked, Object owned) {
        int sendBranch = HostAdaptation.currentProfile() == HostAdaptation.PROFILE_417 ? 295 : 316;
        return branch == sendBranch && clicked != null && clicked == owned;
    }

    private Object onClick(XposedInterface.Chain chain) throws Throwable {
        Click previous = click.get();
        Click permit = null;
        if (!closed && Looper.myLooper() == main.getLooper() && options.get().enabled("dm_tts")) {
            try {
                Object listener = chain.getThisObject();
                Object drawer = clickDrawer.get(listener);
                if (editor.getDeclaringClass().isInstance(drawer) && chain.getArg(0) instanceof View held
                        && isPrimarySendClick(clickBranch.getInt(listener), held, drawerSend.get(drawer))
                        && visible(held)) {
                    Object session = drawerSession.get(drawer);
                    if (privateSession.isInstance(session) && editor.invoke(drawer) instanceof EditText field && visible(field)) {
                        String draft = draft(drawer);
                        if (DirectMessageSpeechHook.speechText(draft) != null) permit = new Click(drawer, session, field, draft);
                    }
                }
            } catch (ReflectiveOperationException | RuntimeException changed) {
                DouAiLog.event("dm_tts", "eligibility", "native_click_binding_changed", "from_user=false");
            }
        }
        if (permit == null && previous == null) return chain.proceed();
        if (permit == null) click.remove(); else click.set(permit);
        try { return chain.proceed(); }
        finally { if (previous == null) click.remove(); else click.set(previous); }
    }

    private Object onSend(XposedInterface.Chain chain) throws Throwable {
        Click permit = click.get();
        if (closed || permit == null || !options.get().enabled("dm_tts")) return chain.proceed();
        Object logic = chain.getThisObject();
        String id = null;
        boolean matchingEditor;
        try {
            Object drawer = drawerForLogic.invoke(logic);
            Object session = logicSession.get(logic);
            matchingEditor = drawer == permit.drawer && session == permit.session
                    && permit.matches(drawer, drawerSession.get(drawer), editor.invoke(drawer), draft(drawer));
            if (matchingEditor && visible(permit.editor) && conversation.invoke(session) instanceof String found) id = found;
        } catch (ReflectiveOperationException | RuntimeException changed) {
            toast("私聊语音入口异常，草稿已保留");
            return null;
        }
        if (!matchingEditor) return chain.proceed();
        if (id == null || id.isEmpty()) { toast("当前私聊未就绪，草稿已保留"); return null; }
        if (!permit.consume(permit.drawer, permit.session, permit.editor, permit.draft)) return null;
        start(logic, permit, id);
        return null;
    }

    private void start(Object logic, Click permit, String id) {
        String spoken = DirectMessageSpeechHook.speechText(permit.draft);
        Context currentContext = context.get();
        long account = messaging.userAudioAccount();
        if (spoken.isEmpty()) { toast("语音内容为空，草稿已保留"); return; }
        if (currentContext == null || account <= 0) { toast("私聊语音入口未就绪，草稿已保留"); return; }
        if (pending != null) { toast("私聊语音正在处理，草稿已保留"); return; }
        Submitted key = new Submitted(account, id, permit.draft);
        if (awaitingResult.containsKey(key)) { toast("此草稿已交给抖音，请先检查发送结果"); return; }
        LocalOptions current = options.get();
        Request request = new Request(this, logic, permit, key, current);
        pending = request;
        request.watch();
        toast("正在生成私聊语音");
        try {
            worker.execute(() -> {
                try {
                    SpeechPreparation.Audio audio = SpeechPreparation.prepare(currentContext, spoken, current,
                            120_000, () -> !closed && pending == request);
                    main.post(() -> sendPrepared(request, audio));
                } catch (Exception failure) {
                    main.post(() -> finish(request, "私聊语音生成失败，草稿已保留"));
                }
            });
        } catch (java.util.concurrent.RejectedExecutionException stopped) {
            finish(request, "私聊语音已停止，草稿已保留");
        }
    }

    private void sendPrepared(Request request, SpeechPreparation.Audio audio) {
        if (!request.isCurrent()) {
            audio.delete();
            finish(request, "私聊或草稿已变化，已取消语音发送");
            return;
        }
        WeakReference<Request> editorOwner = new WeakReference<>(request);
        Submitted key = request.key;
        Object ticket = request.ticket;
        try {
            messaging.sendUserAudio(request, audio, accepted -> main.post(() -> acknowledge(editorOwner.get(), key, ticket, accepted)));
        } catch (Exception failure) {
            if (request.submitted) main.postDelayed(audio::delete, NativeAudioMessageSender.RETENTION_MILLIS);
            finish(request, request.submitted ? "抖音发送结果待确认，草稿已保留" : "私聊语音提交失败，草稿已保留");
        } finally {
            if (!request.submitted) audio.delete();
        }
    }

    private void rememberSubmission(Submitted key, Object ticket) {
        awaitingResult.put(key, ticket);
        main.postDelayed(() -> awaitingResult.remove(key, ticket), NativeAudioMessageSender.RETENTION_MILLIS);
    }

    private void acknowledge(Request request, Submitted key, Object ticket, boolean accepted) {
        awaitingResult.remove(key, ticket);
        if (request == null) return;
        if (accepted && request.isCurrent()) {
            finish(request, null);
            request.click.editor.getText().clear();
        } else if (!accepted) finish(request, "私聊语音发送失败，草稿已保留");
    }

    private void finish(Request request, String status) {
        if (pending != request) return;
        pending = null;
        request.unwatch();
        toast(status);
    }

    private String draft(Object drawer) throws ReflectiveOperationException {
        Object value = text.invoke(drawer);
        return value instanceof CharSequence chars ? chars.toString() : "";
    }

    private static boolean visible(View view) {
        return view.isAttachedToWindow() && view.isShown() && view.hasWindowFocus();
    }

    private void toast(String message) {
        Context target = context.get();
        if (target != null && message != null) Toast.makeText(target, message, Toast.LENGTH_SHORT).show();
    }

    @Override public void close() {
        closed = true;
        for (XposedInterface.HookHandle hook : hooks) hook.unhook();
        hooks.clear();
        worker.shutdownNow();
        main.post(() -> { if (pending != null) finish(pending, null); awaitingResult.clear(); });
    }

    static final class Click {
        final Object drawer, session;
        final EditText editor;
        final String draft;
        private boolean consumed;

        Click(Object drawer, Object session, EditText editor, String draft) {
            this.drawer = drawer;
            this.session = session;
            this.editor = editor;
            this.draft = draft;
        }

        boolean matches(Object drawer, Object session, Object editor, String draft) {
            return this.drawer == drawer && this.session == session && this.editor == editor && this.draft.equals(draft);
        }

        boolean consume(Object drawer, Object session, Object editor, String draft) {
            if (consumed || !matches(drawer, session, editor, draft)) return false;
            consumed = true;
            return true;
        }
    }

    private record Submitted(long account, String conversation, String draft) { }

    static final class Request implements TextWatcher, View.OnAttachStateChangeListener,
            ViewTreeObserver.OnWindowFocusChangeListener {
        private final DirectMessageSpeech413 owner;
        private final Object logic;
        private final Click click;
        private final Submitted key;
        private final Object ticket = new Object();
        private final LocalOptions settings;
        private ViewTreeObserver observer;
        private boolean submitted;
        private final Runnable timeout = () -> cancel("抖音发送结果待确认，草稿已保留");

        private Request(DirectMessageSpeech413 owner, Object logic, Click click, Submitted key, LocalOptions settings) {
            this.owner = owner; this.logic = logic; this.click = click; this.key = key; this.settings = settings;
        }

        long account() { return key.account; }
        String conversation() { return key.conversation; }

        boolean isCurrent() {
            if (Looper.myLooper() != owner.main.getLooper() || owner.closed || owner.pending != this
                    || owner.messaging.userAudioAccount() != key.account || !visible(click.editor)
                    || !owner.options.get().enabled("dm_tts") || !settings.samePrefix(owner.options.get(), "tts_")) return false;
            try {
                return owner.drawerForLogic.invoke(logic) == click.drawer && owner.logicSession.get(logic) == click.session
                        && click.matches(click.drawer, owner.drawerSession.get(click.drawer),
                        owner.editor.invoke(click.drawer), owner.draft(click.drawer))
                        && key.conversation.equals(owner.conversation.invoke(click.session));
            } catch (ReflectiveOperationException | RuntimeException changed) { return false; }
        }

        void markSubmitted() {
            submitted = true;
            owner.rememberSubmission(key, ticket);
            owner.main.postDelayed(timeout, OUTCOME_WAIT_MS);
        }

        void watch() {
            click.editor.addTextChangedListener(this);
            click.editor.addOnAttachStateChangeListener(this);
            observer = click.editor.getViewTreeObserver();
            observer.addOnWindowFocusChangeListener(this);
        }

        void unwatch() {
            owner.main.removeCallbacks(timeout);
            click.editor.removeTextChangedListener(this);
            click.editor.removeOnAttachStateChangeListener(this);
            if (observer.isAlive()) observer.removeOnWindowFocusChangeListener(this);
        }

        private void cancel(String status) { owner.finish(this, status); }
        @Override public void onViewAttachedToWindow(View view) { }
        @Override public void onViewDetachedFromWindow(View view) { cancel(null); }
        @Override public void onWindowFocusChanged(boolean focused) { if (!focused) cancel(null); }
        @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
        @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
            if (!click.draft.contentEquals(s)) cancel(submitted ? "草稿已变化，请检查抖音发送结果" : "草稿已变化，语音任务已取消");
        }
        @Override public void afterTextChanged(Editable value) { }
    }
}
