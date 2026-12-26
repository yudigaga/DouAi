package com.douai.module.feature;

import com.douai.module.diagnostics.DouAiLog;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.Application;
import android.app.Dialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.core.graphics.drawable.RoundedBitmapDrawable;
import androidx.core.graphics.drawable.RoundedBitmapDrawableFactory;

import com.douai.module.config.AiModelConfig;
import com.douai.module.config.AiModelSettings;
import com.douai.module.config.SettingsStore;
import com.douai.module.config.SettingsRepository;
import com.douai.module.scan.HostAdaptation;
import com.douai.module.ui.AiContactAvatar;
import com.douai.module.ui.ModuleTheme;

import java.lang.ref.WeakReference;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.function.Consumer;

/** Adds local AI contacts above the native conversation list on the messages page. */
public final class AiMessageEntryHook implements Application.ActivityLifecycleCallbacks, AutoCloseable {
    static final String LIST_MANAGER = "com.ss.android.ugc.aweme.im.sdk.module.session.rips.list.MessageListRvLinearLayoutManager";
    static final String CONTACTS_TAG = "DouAi.MessageContacts";
    private static final String FRAGMENT_PACKAGE = "com.ss.android.ugc.aweme.im.sdk.module.session.rips.";
    private static final HostReflectionCache ACCESSORS = new HostReflectionCache();
    private final Application application;
    private final SettingsStore store;
    private final ContactOpener opener;
    private final Consumer<String> log;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Map<Activity, Monitor> monitors = new WeakHashMap<>();
    private final Map<Activity, WeakReference<Dialog>> conversations = new WeakHashMap<>();
    private final SharedPreferences preferences;
    private final SharedPreferences.OnSharedPreferenceChangeListener preferenceListener;
    private volatile boolean closed;

    public interface ContactOpener { Dialog open(Activity activity, AiModelConfig model); }

    private AiMessageEntryHook(Application application, SettingsStore store,
                               ContactOpener opener, Consumer<String> log) {
        this.application = application;
        this.store = store;
        this.opener = opener;
        this.log = log == null ? ignored -> { } : log;
        preferences = application.getSharedPreferences(SettingsRepository.PREFERENCES_NAME, Context.MODE_PRIVATE);
        preferenceListener = (changed, key) -> {
            if (!closed && (key == null || AiModelSettings.KEY.equals(key))) runOnMain(() -> {
                if (!closed) for (Monitor monitor : new ArrayList<>(monitors.values())) monitor.refresh();
            });
        };
        preferences.registerOnSharedPreferenceChangeListener(preferenceListener);
        application.registerActivityLifecycleCallbacks(this);
    }

    public static AiMessageEntryHook install(Context context, SettingsStore store,
                                              ContactOpener opener, Consumer<String> log) {
        if (context == null || !(context.getApplicationContext() instanceof Application)
                || store == null || opener == null) {
            throw new IllegalArgumentException("Host application, settings and conversation opener are required");
        }
        return new AiMessageEntryHook((Application) context.getApplicationContext(), store, opener, log);
    }

    @Override public void onActivityResumed(Activity activity) {
        if (closed || activity == null) return;
        runOnMain(() -> {
            if (closed || activity.isDestroyed() || activity.getWindow() == null) return;
            Monitor monitor = monitors.get(activity);
            if (monitor == null) {
                monitor = new Monitor(activity);
                monitors.put(activity, monitor);
            }
            monitor.attach();
            monitor.refresh();
        });
    }

    @Override public void onActivityPaused(Activity activity) { removeMonitor(activity); }

    @Override public void onActivityDestroyed(Activity activity) {
        removeMonitor(activity);
        runOnMain(() -> {
            WeakReference<Dialog> reference = conversations.remove(activity);
            dismiss(reference == null ? null : reference.get());
        });
    }

    private void removeMonitor(Activity activity) {
        runOnMain(() -> {
            Monitor monitor = monitors.remove(activity);
            if (monitor != null) monitor.close();
        });
    }

    @Override public void close() {
        if (closed) return;
        closed = true;
        application.unregisterActivityLifecycleCallbacks(this);
        preferences.unregisterOnSharedPreferenceChangeListener(preferenceListener);
        runOnMain(() -> {
            for (Monitor monitor : new ArrayList<>(monitors.values())) monitor.close();
            monitors.clear();
            for (WeakReference<Dialog> reference : conversations.values()) dismiss(reference.get());
            conversations.clear();
        });
    }

    private void openConversation(Activity activity, String modelId) {
        if (closed || activity.isFinishing() || activity.isDestroyed()) { DouAiLog.event("ai_contacts", "eligibility", "activity_unavailable", ""); return; }
        DouAiLog.Operation trace = DouAiLog.begin("ai_contacts", "contact_click");
        try {
            // Read again at click time so removed/disabled contacts never use a stale API profile.
            for (AiModelConfig model : AiModelSettings.read(store).configs) {
                if (!model.id.equals(modelId) || !model.messageContactEnabled) continue;
                WeakReference<Dialog> reference = conversations.get(activity);
                Dialog previous = reference == null ? null : reference.get();
                if (previous != null && previous.isShowing()) { trace.finish(DouAiLog.Outcome.SKIPPED, "already_showing", "dialog_showing=true"); return; }
                Dialog dialog = opener.open(activity, model);
                if (dialog != null) conversations.put(activity, new WeakReference<>(dialog));
                trace.finish(dialog != null && dialog.isShowing() ? DouAiLog.Outcome.SUCCESS : DouAiLog.Outcome.UNCONFIRMED,
                        "dialog_readback", "dialog_present=" + (dialog != null) + ";showing=" + (dialog != null && dialog.isShowing()));
                return;
            }
            trace.finish(DouAiLog.Outcome.SKIPPED, "model_removed_or_disabled", "");
        } catch (RuntimeException failure) {
            trace.error("open_dialog", failure); trace.finish(DouAiLog.Outcome.FAILED, "dialog_open_failed", "");
            safeLog("Could not open AI contact: " + failure.getClass().getSimpleName());
        }
    }

    private final class Monitor implements ViewTreeObserver.OnGlobalLayoutListener {
        private final WeakReference<Activity> owner;
        private ViewTreeObserver observer;
        private InlineContacts insertion;
        private String appliedSettings;
        private String failedSettings;
        private String cachedSettings;
        private List<AiModelConfig> cachedContacts = Collections.emptyList();
        private boolean pending;
        private boolean active = true;
        private final Map<String, String> observations = new HashMap<>();
        private final Runnable refreshTask = () -> { pending = false; if (active) refresh(); };

        Monitor(Activity activity) { owner = new WeakReference<>(activity); }

        void attach() {
            Activity activity = owner.get();
            if (activity == null || activity.getWindow() == null) return;
            ViewTreeObserver next = activity.getWindow().getDecorView().getViewTreeObserver();
            if (next == observer || !next.isAlive()) return;
            if (observer != null && observer.isAlive()) observer.removeOnGlobalLayoutListener(this);
            observer = next;
            observer.addOnGlobalLayoutListener(this);
        }

        @Override public void onGlobalLayout() {
            // One delayed refresh coalesces host list relayouts and model-setting changes.
            if (!pending && active && !closed) {
                pending = true;
                main.postDelayed(refreshTask, 150);
            }
        }

        void refresh() {
            Activity activity = owner.get();
            if (!active || closed || activity == null || activity.isDestroyed() || activity.isFinishing()) return;
            try {
                String serialized = store.getString(AiModelSettings.KEY, "");
                if (!serialized.equals(cachedSettings)) {
                    cachedContacts = enabledContacts(AiModelSettings.parse(serialized));
                    cachedSettings = serialized;
                }
                List<AiModelConfig> contacts = cachedContacts;
                if (contacts.isEmpty()) { observe("eligibility", "no_enabled_contacts", "configured_count=0"); restore(); return; }
                View list = uniqueMessageList(activity, detail -> observe("discovery",
                        "message_list_inspected", detail));
                if (insertion != null && (insertion.list != list || !insertion.isIntact())) restore();
                if (list == null) { observe("eligibility", "message_list_not_unique_or_missing", ""); return; }
                if (insertion == null) {
                    insertion = InlineContacts.attach(activity, list);
                    appliedSettings = null;
                }
                if (insertion == null) {
                    observe("eligibility", "message_list_container_unsupported",
                            "parent_class=" + (list.getParent() == null ? "none" : list.getParent().getClass().getName())
                                    + ";layout_class=" + (list.getLayoutParams() == null ? "none" : list.getLayoutParams().getClass().getName())
                                    + ";layout_height=" + (list.getLayoutParams() == null ? 0 : list.getLayoutParams().height));
                    return;
                }
                observations.remove("eligibility");
                if (!serialized.equals(appliedSettings)) {
                    insertion.bind(contacts, id -> openConversation(activity, id));
                    appliedSettings = serialized;
                }
                insertion.resize();
                observe("view_applied", "insertion_readback", "intact=" + insertion.isIntact()
                        + ";contact_count=" + contacts.size() + ";attached=" + insertion.wrapper.isAttachedToWindow()
                        + ";shown=" + insertion.wrapper.isShown() + ";width=" + insertion.wrapper.getWidth()
                        + ";height=" + insertion.wrapper.getHeight() + ";sibling_z=" + insertion.highestSiblingZ
                        + ";contact_z=" + insertion.wrapper.getZ());
                failedSettings = null;
            } catch (ReflectiveOperationException | RuntimeException failure) {
                restore();
                String serialized = store.getString(AiModelSettings.KEY, "");
                if (!serialized.equals(failedSettings)) {
                    failedSettings = serialized;
                    DouAiLog.failure("ai_contacts", "message_contact_refresh", failure);
                    safeLog("AI message contacts unavailable: " + failure.getClass().getSimpleName());
                }
            }
        }

        private void observe(String event, String reason, String evidence) {
            String state = reason + ";" + evidence;
            if (state.equals(observations.put(event, state))) return;
            DouAiLog.event("ai_contacts", event, reason, evidence);
        }

        void restore() {
            if (insertion != null) insertion.restore();
            insertion = null;
            appliedSettings = null;
            observations.remove("view_applied");
        }

        void close() {
            active = false;
            pending = false;
            main.removeCallbacks(refreshTask);
            if (observer != null && observer.isAlive()) observer.removeOnGlobalLayoutListener(this);
            observer = null;
            restore();
        }
    }

    static List<AiModelConfig> enabledContacts(AiModelSettings settings) {
        List<AiModelConfig> result = new ArrayList<>();
        for (AiModelConfig model : settings.configs) if (model.messageContactEnabled) result.add(model);
        return result;
    }

    /** Exact host fragment and layout-manager contracts avoid chat, commerce and generic lists. */
    static View uniqueMessageList(Activity activity) throws ReflectiveOperationException {
        return uniqueMessageList(activity, ignored -> { });
    }

    static View uniqueMessageList(Activity activity, Consumer<String> diagnostic) throws ReflectiveOperationException {
        Method getter = ACCESSORS.publicNoArgMethod(activity.getClass(), "getSupportFragmentManager");
        if (getter == null) { diagnostic.accept("fragment_manager_getter=false"); return null; }
        Object manager = getter.invoke(activity);
        List<View> matches = new ArrayList<>();
        int[] messageFragments = {0};
        Set<Object> visited = Collections.newSetFromMap(new IdentityHashMap<>());
        collectMessageLists(manager, matches, visited, messageFragments, 0);
        diagnostic.accept("fragment_manager_getter=true;visible_message_fragments=" + messageFragments[0]
                + ";session_lists=" + matches.size());
        return matches.size() == 1 ? matches.get(0) : null;
    }

    private static void collectMessageLists(Object manager, List<View> matches, Set<Object> visited,
                                             int[] messageFragments, int depth) throws ReflectiveOperationException {
        if (manager == null || depth > 12 || !visited.add(manager)) return;
        Object fragments = invoke(manager, "getFragments");
        if (!(fragments instanceof List<?>)) return;
        for (Object fragment : (List<?>) fragments) {
            if (fragment == null) continue;
            boolean hidden = Boolean.TRUE.equals(invoke(fragment, "isHidden"));
            if (hidden) continue;
            if (isMessageFragment(fragment.getClass())) {
                Object view = invoke(fragment, "getView");
                if (view instanceof View && ((View) view).isShown()) {
                    messageFragments[0]++;
                    collectSessionLists((View) view, matches);
                }
                // Children of an identified message fragment are already covered by its view tree.
            } else {
                Object children = invoke(fragment, "getChildFragmentManager");
                collectMessageLists(children, matches, visited, messageFragments, depth + 1);
            }
        }
    }

    private static Object invoke(Object owner, String name) throws ReflectiveOperationException {
        Method method = ACCESSORS.publicNoArgMethod(owner.getClass(), name);
        if (method == null) throw new NoSuchMethodException(owner.getClass().getName() + "." + name);
        return method.invoke(owner);
    }

    static boolean isMessageFragment(Class<?> type) {
        for (Class<?> current = type; current != null; current = current.getSuperclass()) {
            String name = current.getName();
            if ((FRAGMENT_PACKAGE + "MessagesFragment3").equals(name)
                    || (FRAGMENT_PACKAGE + "MessagesFragment5").equals(name)) return true;
        }
        return false;
    }

    private static void collectSessionLists(View view, List<View> matches) {
        if (!view.isShown()) return;
        if (isSessionList(view)) { matches.add(view); return; }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) collectSessionLists(group.getChildAt(i), matches);
        }
    }

    private static boolean isSessionList(View view) {
        boolean recycler = false;
        for (Class<?> type = view.getClass(); type != null; type = type.getSuperclass()) {
            recycler |= "androidx.recyclerview.widget.RecyclerView".equals(type.getName());
        }
        if (!recycler) return false;
        try {
            Object manager = invoke(view, "getLayoutManager");
            return manager != null && LIST_MANAGER.equals(manager.getClass().getName());
        } catch (ReflectiveOperationException | RuntimeException absent) { return false; }
    }

    static final class InlineContacts {
        // RipsSessionListAdapter inflates this layout for NewRipsSessionViewHolder.
        private static final int NATIVE_ROW_LAYOUT = 0x7f0d1b3e;
        private static final int NATIVE_ROW_ID = 0x7f0aa6fa;
        private static final int NATIVE_ROW_AVATAR = 0x7f0a10e4;
        private static final int NATIVE_ROW_TITLE = 0x7f0a9fa0;
        private static final int NATIVE_ROW_HINT = 0x7f0a9f1c;
        private static final int NATIVE_ROW_TIMESTAMP = 0x7f0ab833;
        private static final String NATIVE_ROW_LIGHT_TEXT = "com.ss.android.ugc.aweme.im.widget.IMLightTextView";
        final View list;
        final ViewGroup parent;
        final ViewGroup.LayoutParams originalParams;
        private ViewGroup.LayoutParams appliedParams;
        private int rowsHeight;
        private int minimumListRowHeight;
        private int appliedHeight = -1;
        private float highestSiblingZ;
        final LinearLayout wrapper;
        final ScrollView scroll;
        final LinearLayout rows;

        private InlineContacts(Activity activity, View list, ViewGroup parent) {
            this.list = list;
            this.parent = parent;
            originalParams = list.getLayoutParams();
            wrapper = new LinearLayout(activity);
            wrapper.setId(View.generateViewId());
            wrapper.setTag(CONTACTS_TAG);
            wrapper.setOrientation(LinearLayout.VERTICAL);
            scroll = new ScrollView(activity);
            scroll.setFillViewport(false);
            scroll.setVerticalScrollBarEnabled(true);
            scroll.setScrollbarFadingEnabled(false);
            rows = new LinearLayout(activity);
            rows.setOrientation(LinearLayout.VERTICAL);
            scroll.addView(rows, new ScrollView.LayoutParams(-1, -2));
            wrapper.addView(scroll, new LinearLayout.LayoutParams(-1, -2));
            // The native recycler keeps its ID, direct parent and place among native siblings.
            // This preserves ConstraintLayout references and native findViewById casts.
            parent.addView(wrapper, copyParams(originalParams));
        }

        static InlineContacts attach(Activity activity, View list) {
            if (!(list.getParent() instanceof ViewGroup)) return null;
            ViewGroup parent = (ViewGroup) list.getParent();
            if (!safeContainer(parent, list)) return null;
            return new InlineContacts(activity, list, parent);
        }

        /** Verified native layouts use ConstraintLayout; FrameLayout is the equivalent plain host. */
        private static boolean safeContainer(ViewGroup parent, View list) {
            ViewGroup.LayoutParams params = list.getLayoutParams();
            if (!(params instanceof ViewGroup.MarginLayoutParams)
                    || params.height == ViewGroup.LayoutParams.WRAP_CONTENT) return false;
            boolean frame = parent instanceof android.widget.FrameLayout;
            boolean constraint = false;
            for (Class<?> type = parent.getClass(); type != null; type = type.getSuperclass()) {
                constraint |= "androidx.constraintlayout.widget.ConstraintLayout".equals(type.getName());
            }
            if (!frame && !constraint) return false;
            // A second monitor must not insert another header for the same native list.
            for (int i = 0; i < parent.getChildCount(); i++) {
                if (CONTACTS_TAG.equals(parent.getChildAt(i).getTag())) return false;
            }
            return true;
        }

        private static ViewGroup.LayoutParams copyParams(ViewGroup.LayoutParams source) {
            try {
                // ConstraintLayout's copy constructor shares the original solver widget. A new
                // (width,height) instance retains a separate widget; only public layout values copy.
                Constructor<?> create = source.getClass().getConstructor(int.class, int.class);
                ViewGroup.LayoutParams result = (ViewGroup.LayoutParams) create.newInstance(source.width, source.height);
                for (Field field : source.getClass().getFields()) {
                    int flags = field.getModifiers();
                    if (Modifier.isStatic(flags) || Modifier.isFinal(flags)) continue;
                    if (field.getType().isPrimitive() || field.getType() == String.class) {
                        field.set(result, field.get(source));
                    }
                }
                if (source instanceof ViewGroup.MarginLayoutParams && result instanceof ViewGroup.MarginLayoutParams) {
                    ViewGroup.MarginLayoutParams margins = (ViewGroup.MarginLayoutParams) source;
                    if (margins.isMarginRelative()) {
                        ((ViewGroup.MarginLayoutParams) result).setMarginStart(margins.getMarginStart());
                        ((ViewGroup.MarginLayoutParams) result).setMarginEnd(margins.getMarginEnd());
                    }
                }
                return result;
            } catch (ReflectiveOperationException failure) {
                throw new IllegalStateException("Native conversation layout parameters cannot be copied", failure);
            }
        }

        private static void clearBottomAnchor(ViewGroup.LayoutParams params, String field) {
            try { params.getClass().getField(field).setInt(params, -1); }
            catch (NoSuchFieldException plainLayout) { /* FrameLayout has no constraints. */ }
            catch (ReflectiveOperationException failure) { throw new IllegalStateException(failure); }
        }

        void bind(List<AiModelConfig> models, Consumer<String> open) {
            appliedHeight = -1;
            rows.removeAllViews();
            Activity activity = (Activity) wrapper.getContext();
            minimumListRowHeight = dp(activity, 64);
            rowsHeight = dp(activity, 64 * models.size());
            if (HostAdaptation.is413Or417()) {
                bindNativeRows(activity, models, open);
            } else bindLocalRows(activity, models, open);
            resize();
            ModuleTheme.bind(wrapper);
        }

        private void bindLocalRows(Activity activity, List<AiModelConfig> models, Consumer<String> open) {
            for (AiModelConfig model : models) {
                LinearLayout row = new LinearLayout(activity);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(dp(activity, 16), dp(activity, 8), dp(activity, 16), dp(activity, 8));
                row.setBackgroundColor(Color.WHITE);
                Bitmap avatar = AiContactAvatar.load(model.messageContactAvatar);
                if (avatar != null) {
                    ImageView image = new ImageView(activity);
                    image.setImageBitmap(avatar);
                    image.setScaleType(ImageView.ScaleType.CENTER_CROP);
                    GradientDrawable shape = new GradientDrawable();
                    shape.setColor(0xffe1f3ed);
                    shape.setCornerRadius(dp(activity, 24));
                    image.setBackground(shape);
                    image.setClipToOutline(true);
                    row.addView(image, new LinearLayout.LayoutParams(dp(activity, 44), dp(activity, 44)));
                } else {
                    TextView placeholder = new TextView(activity);
                    placeholder.setText("AI");
                    placeholder.setTextSize(16);
                    placeholder.setTextColor(0xff00776c);
                    placeholder.setGravity(Gravity.CENTER);
                    GradientDrawable shape = new GradientDrawable();
                    shape.setColor(0xffe1f3ed);
                    shape.setCornerRadius(dp(activity, 24));
                    placeholder.setBackground(shape);
                    row.addView(placeholder, new LinearLayout.LayoutParams(dp(activity, 44), dp(activity, 44)));
                }
                LinearLayout labels = new LinearLayout(activity);
                labels.setOrientation(LinearLayout.VERTICAL);
                labels.setPadding(dp(activity, 12), 0, 0, 0);
                TextView title = new TextView(activity);
                title.setText(model.messageContactDisplayName());
                title.setTextColor(0xff20282c);
                title.setTextSize(16);
                title.setSingleLine(true);
                labels.addView(title);
                TextView detail = new TextView(activity);
                detail.setText(modelCaption(model));
                detail.setTextColor(0xff636e74);
                detail.setTextSize(12);
                detail.setSingleLine(true);
                labels.addView(detail);
                row.addView(labels, new LinearLayout.LayoutParams(0, -2, 1));
                bindRowClick(row, model, open);
                rows.addView(row, new LinearLayout.LayoutParams(-1, dp(activity, 64)));
            }
        }

        @SuppressLint("ResourceType") // Resource IDs belong to the verified host APK.
        private void bindNativeRows(Activity activity, List<AiModelConfig> models, Consumer<String> open) {
            int layout = HostAdaptation.currentProfile() == HostAdaptation.PROFILE_417 ? 0x7f0d1b14 : NATIVE_ROW_LAYOUT;
            int localHeight = minimumListRowHeight;
            int height = 0, largestRow = 0, nativeCount = 0;
            for (AiModelConfig model : models) {
                View row = null;
                String stage = "inflate";
                int rowHeight = localHeight;
                try {
                    row = LayoutInflater.from(activity).inflate(layout, rows, false);
                    stage = "row_height";
                    ViewGroup.LayoutParams params = row.getLayoutParams();
                    if (params == null || params.height <= 0) {
                        throw new IllegalStateException("Unexpected native conversation row height");
                    }
                    stage = "row_controls";
                    bindNativeRow(row, model, open);
                    stage = "attach";
                    rows.addView(row);
                    rowHeight = params.height;
                    nativeCount++;
                } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
                    if (row != null && row.getParent() == rows) rows.removeView(row);
                    DouAiLog.event("ai_contacts", "row_layout", "native_layout_unavailable",
                            "fallback=local_row;stage=" + stage + ";error_type=" + unavailable.getClass().getSimpleName());
                    bindLocalRows(activity, Collections.singletonList(model), open);
                }
                height += rowHeight;
                largestRow = Math.max(largestRow, rowHeight);
            }
            rowsHeight = height;
            if (largestRow > 0) minimumListRowHeight = largestRow;
            if (nativeCount > 0) DouAiLog.event("ai_contacts", "row_layout", "native_layout_bound",
                    "count=" + nativeCount + ";fallback_count=" + (models.size() - nativeCount));
        }

        static void bindNativeRow(View row, AiModelConfig model, Consumer<String> open) throws ReflectiveOperationException {
            boolean host417 = HostAdaptation.currentProfile() == HostAdaptation.PROFILE_417;
            View title = row.findViewById(NATIVE_ROW_TITLE);
            View hint = row.findViewById(NATIVE_ROW_HINT);
            View avatar = row.findViewById(host417 ? 0x7f0a10f3 : NATIVE_ROW_AVATAR);
            if (row.getId() != (host417 ? 0x7f0aa683 : NATIVE_ROW_ID) || !(avatar instanceof ImageView)) {
                throw new IllegalStateException("Unexpected native conversation row controls");
            }
            // The host holder initializes this BoringLayout label from an IM session timestamp.
            // Local AI rows have no IM session and must leave the label out of measurement.
            View timestamp = row.findViewById(host417 ? 0x7f0ab77b : NATIVE_ROW_TIMESTAMP);
            if (timestamp != null) timestamp.setVisibility(View.GONE);
            setNativeRowText(title, model.messageContactDisplayName());
            setNativeRowText(hint, modelCaption(model));
            Bitmap bitmap = AiContactAvatar.load(model.messageContactAvatar);
            if (bitmap != null) {
                // A local drawable bypasses Fresco's network image rounding.
                RoundedBitmapDrawable image = RoundedBitmapDrawableFactory.create(avatar.getResources(), bitmap);
                image.setCircular(true);
                ((ImageView) avatar).setImageDrawable(image);
            }
            ModuleTheme.preserveColors(row);
            bindRowClick(row, model, open);
        }

        private static void setNativeRowText(View view, CharSequence text) throws ReflectiveOperationException {
            if (view instanceof TextView label) {
                label.setText(text);
                return;
            }
            if (view == null || !NATIVE_ROW_LIGHT_TEXT.equals(view.getClass().getName())) {
                throw new IllegalStateException("Unexpected native conversation row text widget");
            }
            Method setter = ACCESSORS.declaredMethod(view.getClass(), "LIZJ",
                    "(Ljava/lang/CharSequence;Ljava/lang/Integer;Landroid/text/StaticLayout;)V");
            if (setter == null || Modifier.isStatic(setter.getModifiers())) {
                throw new NoSuchMethodException("IMLightTextView text binding");
            }
            // The native binding supplies no cached width or layout for newly composed text.
            setter.invoke(view, text, null, null);
        }

        private static void bindRowClick(View row, AiModelConfig model, Consumer<String> open) {
            row.setTag("DouAi.AiContact." + model.id);
            row.setContentDescription(model.messageContactDisplayName() + "，AI 联系人，点按开始对话");
            row.setFocusable(true);
            row.setOnClickListener(ignored -> open.accept(model.id));
        }

        private static String modelCaption(AiModelConfig model) {
            return "AI · " + model.modelName;
        }

        void resize() {
            // Native loading/empty views and inflated stubs share this container with the list.
            if (wrapper.getParent() == parent && parent.indexOfChild(wrapper) != parent.getChildCount() - 1) {
                wrapper.bringToFront();
            }
            highestSiblingZ = 0;
            for (int index = 0; index < parent.getChildCount(); index++) {
                View sibling = parent.getChildAt(index);
                if (sibling != wrapper) {
                    float siblingZ = sibling.getZ();
                    if (Float.isFinite(siblingZ) && siblingZ > highestSiblingZ) highestSiblingZ = siblingZ;
                }
            }
            float contactElevation = highestSiblingZ + 1f;
            wrapper.setElevation(Float.isFinite(contactElevation) ? contactElevation : highestSiblingZ);
            int headerHeight = rowsHeight;
            ViewGroup.MarginLayoutParams margins = (ViewGroup.MarginLayoutParams) originalParams;
            int available = parent.getHeight() - parent.getPaddingTop() - parent.getPaddingBottom()
                    - margins.topMargin - margins.bottomMargin;
            if (originalParams.height > 0) available = Math.min(available, originalParams.height);
            // Expand all contacts when they fit, leaving room for at least one native message row.
            if (available > 0) headerHeight = Math.min(headerHeight,
                    Math.max(1, available - Math.min(minimumListRowHeight, (available + 1) / 2)));
            if (headerHeight == appliedHeight) return;
            scroll.setLayoutParams(new LinearLayout.LayoutParams(-1, headerHeight));
            ViewGroup.LayoutParams headerParams = copyParams(originalParams);
            headerParams.height = headerHeight;
            clearBottomAnchor(headerParams, "bottomToTop");
            clearBottomAnchor(headerParams, "bottomToBottom");
            clearBottomAnchor(headerParams, "baselineToBaseline");
            clearBottomAnchor(headerParams, "baselineToTop");
            clearBottomAnchor(headerParams, "baselineToBottom");
            wrapper.setLayoutParams(headerParams);
            appliedParams = copyParams(originalParams);
            ((ViewGroup.MarginLayoutParams) appliedParams).topMargin += headerHeight;
            if (appliedParams.height > 0) appliedParams.height = Math.max(1, appliedParams.height - headerHeight);
            list.setLayoutParams(appliedParams);
            appliedHeight = headerHeight;
        }

        boolean isIntact() {
            return wrapper.getParent() == parent && list.getParent() == parent
                    && (appliedParams == null || list.getLayoutParams() == appliedParams);
        }

        void restore() {
            rows.removeAllViews();
            if (wrapper.getParent() instanceof ViewGroup) {
                ((ViewGroup) wrapper.getParent()).removeView(wrapper);
            }
            // A host refresh may move the recycler or replace its params before the next layout.
            if (list.getLayoutParams() == appliedParams) {
                list.setLayoutParams(originalParams);
            }
        }
    }

    private static int dp(Context context, int value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }

    private void runOnMain(Runnable action) {
        if (Looper.myLooper() == Looper.getMainLooper()) action.run(); else main.post(action);
    }

    private void safeLog(String message) { try { log.accept(message); } catch (Throwable ignored) { } }
    private static void dismiss(Dialog dialog) {
        if (dialog != null && dialog.isShowing()) try { dialog.dismiss(); } catch (RuntimeException ignored) { }
    }

    @Override public void onActivityCreated(Activity activity, Bundle state) { }
    @Override public void onActivityStarted(Activity activity) { }
    @Override public void onActivityStopped(Activity activity) { }
    @Override public void onActivitySaveInstanceState(Activity activity, Bundle state) { }
}
