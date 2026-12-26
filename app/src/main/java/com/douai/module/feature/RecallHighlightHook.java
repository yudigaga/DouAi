package com.douai.module.feature;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.os.Handler;
import android.os.Looper;
import android.view.View;

import com.douai.module.config.LocalOptions;
import com.douai.module.config.ConfigurationApplyAction;
import com.douai.module.diagnostics.DouAiLog;
import com.douai.module.scan.HostAdaptation;
import com.douai.module.scan.HostScanReport;
import io.github.libxposed.api.XposedInterface;
import java.lang.ref.WeakReference;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.Consumer;
import java.util.function.Predicate;

public final class RecallHighlightHook implements AutoCloseable {
    private final Map<View, Drawable> originals = new WeakHashMap<>();
    private final BehaviorHookGroup registration;
    private final SharedPreferences records;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final RetainedConfigurationAction.Owner configurationActions = new RetainedConfigurationAction.Owner();
    private Predicate<Object> localRecall;
    private volatile LocalOptions options;
    private volatile boolean closed;

    private RecallHighlightHook(Context context, LocalOptions options, Consumer<String> log) {
        this.options = options;
        records = context.getSharedPreferences("douai_message_state", Context.MODE_PRIVATE);
        registration = new BehaviorHookGroup("recall_background", log == null ? ignored -> { } : log);
    }

    public static RecallHighlightHook install(XposedInterface framework, HostScanReport report,
                                               ClassLoader loader, Context context, LocalOptions options,
                                               Consumer<String> log) throws Exception {
        RecallHighlightHook hook = new RecallHighlightHook(context, options, log);
        try {
            Method bind = HostTargets.method(report, "adv_im_cell_bind", loader);
            Method message = HostTargets.method(report, "adv_im_cell_message", loader);
            if (HostAdaptation.currentProfile() == HostAdaptation.PROFILE_417) {
                hook.installLocal(framework, bind, message, HostTargets.method(report, "adv_im_cell_recycle", loader),
                        NativeMessagingHooks::hasRetainedRecall);
                return hook;
            }
            Method uuid = HostTargets.method(report, "adv_im_message_uuid", loader);
            Method account = HostTargets.method(report, "media_account_service", loader);
            Method user = HostTargets.method(report, "media_current_user", loader);
            hook.registration.add(framework, bind, chain -> {
                Object holder = chain.getArg(0);
                Object raw = HostTargets.read(holder, "itemView");
                View view = raw instanceof View ? (View) raw : null;
                if (view != null) hook.restore(view);
                Object result = chain.proceed();
                if (!hook.closed && options != null && hook.options.enabled("prevent_message_recall") && view != null) {
                    try {
                        Object currentUser = user.invoke(account.invoke(null));
                        Object uid = HostTargets.read(currentUser, "uid");
                        Object item = message.invoke(chain.getThisObject(), chain.getArg(1));
                        String id = item == null ? null : (String) uuid.invoke(item);
                        if (uid != null && id != null && hook.records.getBoolean("recall." + uid + "." + id, false)) {
                            hook.originals.put(view, view.getBackground());
                            view.setBackgroundColor(color(hook.options.text("recall_background", "#2051BA55")));
                            DouAiLog.event("recall_background", "view_state", "known_recalled_message_highlighted",
                                    "recall_record=true;message_ref=" + DouAiLog.reference(id)
                                            + ";background_set_returned=true;visual_readback=unobserved");
                        }
                    } catch (ReflectiveOperationException | RuntimeException failure) {
                        hook.restoreAll();
                        hook.registration.fail(failure);
                    }
                }
                return result;
            });
            return hook;
        } catch (Throwable failure) {
            hook.close();
            if (failure instanceof Exception) throw (Exception) failure;
            throw (Error) failure;
        }
    }

    void installLocal(XposedInterface framework, Method bind, Method message, Method recycle,
                      Predicate<Object> retained) {
        localRecall = retained;
        registration.add(framework, recycle, chain -> {
            if (HostTargets.read(chain.getArg(0), "itemView") instanceof View view) restore(view);
            return chain.proceed();
        });
        registration.add(framework, bind, chain -> {
            if (!(HostTargets.read(chain.getArg(0), "itemView") instanceof View view)) return chain.proceed();
            restore(view);
            Object result = chain.proceed();
            if (!closed && options.enabled("prevent_message_recall")) {
                try {
                    Object item = message.invoke(chain.getThisObject(), chain.getArg(1));
                    if (item != null && retained.test(item)) {
                        originals.put(view, view.getBackground());
                        // setBackgroundColor can mutate a host-owned ColorDrawable in place.
                        view.setBackground(new LocalHighlight(item, color(options.text("recall_background", "#2051BA55"))));
                        DouAiLog.event("recall_background", "view_state", "known_recalled_message_highlighted",
                                "scope=local_memory;background_set_returned=true;visual_readback=unobserved");
                    }
                } catch (ReflectiveOperationException | RuntimeException failure) {
                    restoreAll();
                    registration.fail(failure);
                }
            }
            return result;
        });
    }

    private static final class LocalHighlight extends ColorDrawable {
        final WeakReference<Object> message;

        LocalHighlight(Object message, int color) {
            super(color);
            this.message = new WeakReference<>(message);
        }
    }

    static int color(String value) {
        try { return Color.parseColor(value); }
        catch (RuntimeException ignored) { return Color.parseColor("#2051BA55"); }
    }

    public boolean isActive() { return !closed && registration.isActive(); }

    public void setOptions(LocalOptions options) {
        this.options = options;
        if (localRecall != null) main.post(() -> {
            for (View view : new ArrayList<>(originals.keySet())) if (view != null) refresh(view);
        });
        else if (!options.enabled("prevent_message_recall")) main.post(this::restoreAll);
    }

    public ConfigurationApplyAction prepareOptions(LocalOptions next) {
        return new RetainedConfigurationAction(main, () -> !closed, configurationActions) {
            private ArrayList<View> remaining;
            private int cursor;
            private boolean accepted;
            @Override void advance(Attempt attempt) {
                if (!accepted) {
                    attempt.check();
                    remaining = localRecall != null || next == null || !next.enabled("prevent_message_recall")
                            ? new ArrayList<>(originals.keySet()) : new ArrayList<>();
                    options = next;
                    accepted = true;
                }
                while (cursor < remaining.size()) {
                    attempt.check();
                    View view = remaining.get(cursor);
                    if (view != null) refresh(view);
                    remaining.set(cursor++, null);
                }
                attempt.success();
            }
            @Override void release() { remaining = null; }
        };
    }

    private void refresh(View view) {
        if (!closed && localRecall != null && options != null && options.enabled("prevent_message_recall")
                && view.getBackground() instanceof LocalHighlight highlight) {
            Object message = highlight.message.get();
            if (message != null && localRecall.test(message)) {
                highlight.setColor(color(options.text("recall_background", "#2051BA55")));
                return;
            }
        }
        restore(view);
    }

    private void restore(View view) {
        if (originals.containsKey(view)) {
            if (localRecall == null || view.getBackground() instanceof LocalHighlight) {
                view.setBackground(originals.get(view));
            }
            originals.remove(view);
        }
    }

    private void restoreAll() {
        for (View view : new ArrayList<>(originals.keySet())) if (view != null) restore(view);
    }

    @Override public void close() {
        closed = true;
        configurationActions.cancel();
        registration.close();
        main.post(this::restoreAll);
    }
}
