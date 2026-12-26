package com.douai.module.ui;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.douai.module.feature.ChatMediaLoader;
import com.douai.module.scan.HostAdaptation;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.function.BooleanSupplier;

/** Presents the host document layout and reader for an explicitly selected local attachment. */
final class HostAiFileViewer implements AutoCloseable {
    private static final String SERVICE = "com.ss.android.ugc.aweme.im.document.api.IDocumentProxyService";
    private static final String READER = "com.bd.im.model.IReaderViewProxy";
    private static final int PREVIEW_READY = 1000;
    private static final int NEED_PASSWORD = 2002;
    private final Activity owner;
    private final ExecutorService worker;
    private final Handler main = new Handler(Looper.getMainLooper());
    private Preview current;

    HostAiFileViewer(Activity owner, ExecutorService worker) {
        this.owner = owner;
        this.worker = worker;
    }

    boolean show(Uri source, String label, BooleanSupplier allowed) {
        if (!HostAdaptation.is413Or417() || Looper.myLooper() != main.getLooper()
                || owner.isFinishing() || owner.isDestroyed() || source == null || allowed == null
                || !allowed.getAsBoolean() || !("content".equalsIgnoreCase(source.getScheme())
                || "file".equalsIgnoreCase(source.getScheme()))) return false;
        close();
        try {
            current = new Preview(label, allowed, new Binding(owner.getClassLoader()));
            current.show();
            current.load(source);
            return true;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            close();
            return false;
        }
    }

    @Override public void close() {
        if (Looper.myLooper() != main.getLooper()) {
            main.post(this::close);
            return;
        }
        if (current != null) current.dismiss();
    }

    private final class Preview extends Dialog {
        final BooleanSupplier allowed;
        final Binding binding;
        final ViewGroup readerMount;
        final View tabs, loading, passwordPane;
        final EditText password;
        final TextView heading;
        private Future<?> load;
        private ChatMediaLoader.LocalDocumentPreview document;
        private Object reader;
        private boolean dismissing, waitingForPlugin;

        @SuppressLint("ResourceType") // Host APK layout and child identifiers.
        Preview(String label, BooleanSupplier allowed, Binding binding) {
            super(owner, android.R.style.Theme_Material_NoActionBar);
            this.allowed = allowed;
            this.binding = binding;
            LayoutInflater inflater = owner.getLayoutInflater();
            boolean host417 = HostAdaptation.currentProfile() == HostAdaptation.PROFILE_417;
            View chrome = inflater.inflate(host417 ? 0x7f0d00f3 : 0x7f0d00f8, null);
            View content = inflater.inflate(host417 ? 0x7f0d13ad : 0x7f0d13cd, null);
            mountContent(chrome, content, owner);
            heading = require(chrome, 0x7f0a3d6c, TextView.class);
            heading.setText(label);
            require(chrome, host417 ? 0x7f0a6844 : 0x7f0a68bb, View.class).setOnClickListener(ignored -> dismiss());
            require(chrome, host417 ? 0x7f0a7b5a : 0x7f0a7ba8, View.class).setVisibility(View.GONE);
            readerMount = require(content, 0x7f0a89b8, ViewGroup.class);
            tabs = require(content, host417 ? 0x7f0a90ab : 0x7f0a9108, View.class);
            if (!binding.tabType.isInstance(tabs)) throw new IllegalStateException("Unexpected reader tabs");
            loading = require(content, 0x7f0a5636, View.class);
            passwordPane = require(content, host417 ? 0x7f0a86c5 : 0x7f0a8722, View.class);
            password = require(content, host417 ? 0x7f0a5668 : 0x7f0a56d0, EditText.class);
            require(content, host417 ? 0x7f0a956e : 0x7f0a95d3, View.class).setOnClickListener(ignored -> submitPassword());
            showLoading();
            setContentView(chrome);
            setOwnerActivity(owner);
            setCanceledOnTouchOutside(false);
            Window window = getWindow();
            if (window != null) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        }

        @Override protected void onStart() {
            super.onStart();
            Window window = getWindow();
            if (window != null) window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        }

        void load(Uri source) {
            load = worker.submit(() -> {
                ChatMediaLoader.LocalDocumentPreview staged;
                try { staged = ChatMediaLoader.stageDocumentPreview(owner, source); }
                catch (Exception | LinkageError unavailable) { main.post(this::unavailable); return; }
                if (!main.post(() -> prepare(staged))) staged.close();
            });
        }

        private boolean active() {
            return current == this && !dismissing && isShowing() && !owner.isFinishing()
                    && !owner.isDestroyed() && allowed.getAsBoolean();
        }

        private void prepare(ChatMediaLoader.LocalDocumentPreview staged) {
            if (!active()) { staged.close(); dismiss(); return; }
            document = staged;
            heading.setText(document.name);
            waitingForPlugin = true;
            try {
                Object ready = proxy(binding.function, (ignored, method, args) -> {
                    if ("invoke".equals(method.getName())) main.post(() -> pluginResult(true));
                    return binding.unit;
                });
                Object failed = proxy(binding.function, (ignored, method, args) -> {
                    if ("invoke".equals(method.getName())) main.post(() -> pluginResult(false));
                    return binding.unit;
                });
                binding.ensure.invoke(binding.service, ready, failed);
            } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) { unavailable(); }
        }

        private void pluginResult(boolean ready) {
            if (!waitingForPlugin) return;
            waitingForPlugin = false;
            if (!active()) { dismiss(); return; }
            if (!ready) { unavailable(); return; }
            try {
                reader = binding.create.invoke(binding.service, owner);
                if (reader == null) throw new IllegalStateException("Native document reader unavailable");
                Object surface = binding.realView.invoke(reader);
                if (!(surface instanceof View view) || view.getParent() != null) {
                    throw new IllegalStateException("Unexpected native reader surface");
                }
                Object listener = proxy(binding.listener, (ignored, method, args) -> {
                    if (args != null && args.length == 2 && args[0] instanceof Integer code) {
                        if ("onInfo".equals(method.getName()) && code == PREVIEW_READY) main.post(this::showReader);
                        else if ("onError".equals(method.getName())) {
                            main.post(code == NEED_PASSWORD ? this::showPassword : this::unavailable);
                        }
                    }
                    return null;
                });
                binding.setListener.invoke(reader, listener);
                binding.setTabs.invoke(reader, tabs);
                readerMount.addView(view, new ViewGroup.LayoutParams(-1, -1));
                open(null);
            } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) { unavailable(); }
        }

        private void open(String passcode) throws ReflectiveOperationException {
            binding.open.invoke(reader, document.file.getAbsolutePath(), passcode, document.format);
        }

        private void showLoading() {
            readerMount.setVisibility(View.INVISIBLE);
            passwordPane.setVisibility(View.GONE);
            loading.setVisibility(View.VISIBLE);
        }

        private void showReader() {
            if (!active()) { dismiss(); return; }
            passwordPane.setVisibility(View.GONE);
            loading.setVisibility(View.GONE);
            readerMount.setVisibility(View.VISIBLE);
        }

        private void showPassword() {
            if (!active()) { dismiss(); return; }
            loading.setVisibility(View.GONE);
            readerMount.setVisibility(View.INVISIBLE);
            passwordPane.setVisibility(View.VISIBLE);
        }

        private void submitPassword() {
            if (!active() || reader == null) return;
            String passcode = password.getText().toString();
            if (passcode.isEmpty()) return;
            InputMethodManager keyboard = owner.getSystemService(InputMethodManager.class);
            if (keyboard != null) keyboard.hideSoftInputFromWindow(password.getWindowToken(), 0);
            password.getText().clear();
            showLoading();
            try { open(passcode); }
            catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) { unavailable(); }
        }

        private void unavailable() {
            if (active()) Toast.makeText(owner, "原生文件查看器暂时无法打开此文件", Toast.LENGTH_SHORT).show();
            dismiss();
        }

        @Override public void dismiss() {
            if (dismissing) return;
            dismissing = true;
            waitingForPlugin = false;
            if (current == this) current = null;
            if (load != null) load.cancel(true);
            password.getText().clear();
            if (reader != null) {
                try { binding.release.invoke(reader); }
                catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) { }
                reader = null;
            }
            if (document != null) document.close();
            super.dismiss();
        }
    }

    @SuppressLint("ResourceType") // Host APK content slot identifier.
    static void mountContent(View chrome, View content, Context context) {
        View slot = require(chrome, 0x7f0a63da, View.class);
        if (!(slot.getParent() instanceof ViewGroup parent) || slot.getLayoutParams() == null) {
            throw new IllegalStateException("Unexpected native file preview slot");
        }
        int index = parent.indexOfChild(slot);
        ViewGroup.LayoutParams params = slot.getLayoutParams();
        parent.removeViewAt(index);
        FrameLayout mount = new FrameLayout(context);
        mount.setId(slot.getId());
        parent.addView(mount, index, params);
        mount.addView(content, new FrameLayout.LayoutParams(-1, -1));
    }

    private static <T extends View> T require(View root, int id, Class<T> type) {
        View view = root.findViewById(id);
        if (!type.isInstance(view)) throw new IllegalStateException("Native file preview layout changed");
        return type.cast(view);
    }

    private static Object proxy(Class<?> type, InvocationHandler callback) {
        return Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, (proxy, method, args) -> {
            if (method.getDeclaringClass() != Object.class) return callback.invoke(proxy, method, args);
            return switch (method.getName()) {
                case "equals" -> proxy == args[0];
                case "hashCode" -> System.identityHashCode(proxy);
                default -> "DouAi native file callback";
            };
        });
    }

    private static final class Binding {
        final Class<?> function, listener, tabType;
        final Object unit, service;
        final Method ensure, create, realView, setListener, setTabs, open, release;

        Binding(ClassLoader loader) throws ReflectiveOperationException {
            Class<?> serviceType = Class.forName(SERVICE, false, loader);
            Object companion = serviceType.getField("Companion").get(null);
            service = companion.getClass().getMethod("get").invoke(companion);
            if (!serviceType.isInstance(service)) throw new IllegalStateException("Native document service unavailable");
            Class<?> reader = Class.forName(READER, false, loader);
            listener = Class.forName(READER + "$Listener", false, loader);
            tabType = Class.forName("androidx.recyclerview.widget.RecyclerView", false, loader);
            function = Class.forName("kotlin.jvm.functions.Function0", false, loader);
            unit = Class.forName("kotlin.Unit", false, loader).getField("INSTANCE").get(null);
            ensure = serviceType.getMethod("ensurePluginWithLoading", function, function);
            create = serviceType.getMethod("createReaderView", Context.class);
            realView = reader.getMethod("getRealView");
            setListener = reader.getMethod("setListener", listener);
            setTabs = reader.getMethod("setHeaderTabView", tabType);
            open = reader.getMethod("openBook", String.class, String.class, String.class);
            release = reader.getMethod("release");
            if (create.getReturnType() != reader || realView.getReturnType() != View.class) {
                throw new NoSuchMethodException("Native document reader contract changed");
            }
        }
    }
}
