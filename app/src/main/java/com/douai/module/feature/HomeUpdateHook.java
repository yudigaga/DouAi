package com.douai.module.feature;

import com.douai.module.config.HotUpdatePolicy;
import com.douai.module.diagnostics.DouAiLog;

import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BiPredicate;
import java.util.function.Consumer;
import java.util.function.Supplier;

import io.github.libxposed.api.XposedInterface;

/** Douyin 41.7 server-backed home tabs and the combined home request. */
final class HomeUpdateHook implements AutoCloseable {
    private static final String HOME = "com.ss.android.ugc.aweme.homepage.";
    private static final String SERVICE = HOME + "tab.data.service.HomeDataServiceImpl";
    private final BehaviorHookGroup tabs, combined;
    private final ThreadLocal<Fetch> pending = new ThreadLocal<>();
    private volatile boolean closed;

    HomeUpdateHook(XposedInterface api, ClassLoader loader, Consumer<String> log,
                   Supplier<HotUpdatePolicy> policy, HotUpdateCatalog catalog) {
        tabs = new BehaviorHookGroup("hot_update.home_tabs", log);
        combined = new BehaviorHookGroup("hot_update.home_v2", log);
        try { installCombined(api, loader, policy); }
        catch (Exception | LinkageError unsupported) { combined.fail(unsupported); }
        // The pager and the strip must see the same positions until the next process launch.
        try {
            HotUpdatePolicy launch = policy.get();
            installTabs(api, loader, (id, title) -> catalog.home(launch, id, title));
        } catch (Exception | LinkageError unsupported) { tabs.fail(unsupported); }
    }

    boolean available() { return !closed && tabs.isActive(); }
    boolean v2Available() { return !closed && combined.isActive(); }

    private static Method method(Class<?> type, String name, Class<?> result, Class<?>... params)
            throws NoSuchMethodException {
        Method target = type.getMethod(name, params);
        if (target.getReturnType() != result || Modifier.isStatic(target.getModifiers()))
            throw new NoSuchMethodException(name);
        return target;
    }

    private record Fetch(Object owner, Method release, AtomicBoolean busy, boolean alreadyBusy) {}

    private void installCombined(XposedInterface api, ClassLoader loader, Supplier<HotUpdatePolicy> policy)
            throws ReflectiveOperationException {
        Class<?> type = loader.loadClass(SERVICE + "V2");
        Method fetch = method(type, "LIZLLL", loader.loadClass("kotlin.Pair"), loader.loadClass("X.0h8c"), boolean.class);
        Method release = method(type, "LJJIIZI", void.class, boolean.class);
        Field busy = type.getField("LIZJ");
        if (busy.getType() != AtomicBoolean.class || Modifier.isStatic(busy.getModifiers()))
            throw new NoSuchFieldException("LIZJ");
        combined.add(api, fetch, chain -> {
            Fetch previous = pending.get();
            Fetch current = null;
            try {
                if (!closed && !policy.get().accepts(HotUpdatePolicy.HOME, null)) {
                    Object owner = chain.getThisObject();
                    AtomicBoolean state = (AtomicBoolean) busy.get(owner);
                    if (state != null) current = new Fetch(owner, release, state, state.get());
                }
            } catch (ReflectiveOperationException | RuntimeException | LinkageError problem) {
                failure("home_v2_state", problem);
            }
            if (current == null && previous == null) return chain.proceed();
            if (current == null) pending.remove();
            else pending.set(current);
            try { return chain.proceed(); }
            finally {
                if (previous == null) pending.remove();
                else pending.set(previous);
            }
        });
    }

    // Called only after the shared native interceptor has allowed this request.
    boolean skipV2() {
        Fetch call = pending.get();
        // Local tab initialization can call the same interceptor before the network request sets busy.
        if (closed || call == null || !call.busy().get()) return false;
        pending.remove();
        try {
            if (!call.alreadyBusy()) call.release().invoke(call.owner(), false);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError problem) {
            failure("home_v2_release", problem);
            return false;
        }
        DouAiLog.event("hot_update", "decision", "declined", "kind=home;count=1");
        return true;
    }

    private void installTabs(XposedInterface api, ClassLoader loader, BiPredicate<String, String> accepts)
            throws ReflectiveOperationException {
        Class<?> source = loader.loadClass("X.0geB");
        Class<?> data = loader.loadClass("X.0gdi");
        Tabs projection = new Tabs(source, loader.loadClass(HOME + "tab.data.model.HomeTopTabItem"),
                loader.loadClass(HOME + "multitabs.ui.maintabconfig.DragType"),
                loader.loadClass("X.0gdf"), loader.loadClass("X.0geV"));
        ThreadLocal<Boolean> removing = new ThreadLocal<>();
        // The first read in offlineTab is copied back into the native cache. Later reads
        // in the same call rebuild the pager and need the projected order again.
        XposedInterface.Hooker offline = chain -> {
            Boolean previous = removing.get();
            removing.set(true);
            try { return chain.proceed(); }
            finally {
                if (previous == null) removing.remove();
                else removing.set(previous);
            }
        };
        tabs.add(api, method(loader.loadClass(SERVICE), "LJIILL", void.class, data, List.class), offline);
        tabs.add(api, method(loader.loadClass(SERVICE + "V2"), "LJIILLIIL", void.class, data, List.class), offline);
        tabs.add(api, method(source, "LJJLIIIJLJLI", List.class), chain -> {
            Object original = chain.proceed();
            if (closed || !(original instanceof List<?> ids)) return original;
            if (removing.get() != null) {
                removing.remove();
                return original;
            }
            try { return projection.visible(chain.getThisObject(), ids, accepts); }
            catch (ReflectiveOperationException | RuntimeException | LinkageError problem) {
                failure("home_tab_data", problem);
                return original;
            }
        });
    }

    private static final class Tabs {
        private final Method main, landing, replaceable, lookup, drag, usable, shown, id, title, type, extra, group, children;
        private final ThreadLocal<Boolean> projecting = new ThreadLocal<>();
        private record Snapshot(WeakReference<List<?>> source, List<?> order, List<?> filtered) {}
        private volatile Snapshot last;

        Tabs(Class<?> source, Class<?> item, Class<?> dragType, Class<?> details, Class<?> info)
                throws ReflectiveOperationException {
            main = method(source, "LJJIJIIJI", String.class, String.class, boolean.class);
            landing = method(source, "LJ", String.class, String.class);
            replaceable = method(source, "LJIIJ", List.class);
            lookup = method(source, "LJIIIIZZ", item, String.class);
            drag = method(item, "LJIILJJIL", dragType);
            usable = method(item, "LJI", boolean.class);
            shown = method(item, "LJIIZILJ", boolean.class);
            id = method(item, "LIZLLL", String.class);
            title = method(item, "LJ", String.class);
            type = method(item, "LJFF", String.class);
            extra = method(item, "LJIILL", details);
            group = method(details, "LIZJ", info);
            children = method(info, "LIZ", List.class);
        }

        List<?> visible(Object owner, List<?> ids, BiPredicate<String, String> accepts)
                throws ReflectiveOperationException {
            // Native refreshes replace the list. Also detect in-place reordering and
            // never share a writable projection between callers.
            Snapshot cached = last;
            if (cached != null && cached.source().get() == ids && cached.order().equals(ids))
                return cached.filtered() == null ? ids : new ArrayList<>(cached.filtered());
            if (ids.isEmpty() || projecting.get() != null) return ids;
            projecting.set(true);
            try { return project(owner, ids, accepts); }
            finally { projecting.remove(); }
        }

        private List<?> project(Object owner, List<?> ids, BiPredicate<String, String> accepts)
                throws ReflectiveOperationException {
            Object primary = main.invoke(owner, "homepage_home", true);
            Object start = landing.invoke(owner, "homepage_home");
            // The landing ID comes from the full server list and may be absent after native edits.
            if (primary == null || start == null || !ids.contains(primary)
                    || !(replaceable.invoke(owner) instanceof List<?> swaps)) return ids;
            ArrayList<Object> kept = null;
            for (int index = 0; index < ids.size(); index++) {
                if (!(ids.get(index) instanceof String key) || key.isEmpty()) return ids;
                if (!key.equals(primary) && !key.equals(start) && !swaps.contains(key)
                        && !key.equals("homepage_hot") && !key.equals("homepage_hot_container")
                        && !key.equals("homepage_pad_hot") && declined(owner, key, accepts)) {
                    if (kept == null) kept = new ArrayList<>(ids.subList(0, index));
                } else if (kept != null) kept.add(key);
            }
            last = new Snapshot(new WeakReference<>(ids), new ArrayList<>(ids), kept);
            return kept == null ? ids : new ArrayList<>(kept);
        }

        private boolean declined(Object owner, String key, BiPredicate<String, String> accepts)
                throws ReflectiveOperationException {
            Object item = lookup.invoke(owner, key);
            if (item == null || !key.equals(id.invoke(item)) || !Boolean.TRUE.equals(usable.invoke(item))
                    || !Boolean.TRUE.equals(shown.invoke(item)) || "xtab_container".equals(type.invoke(item))
                    || !(drag.invoke(item) instanceof Enum<?> mode)
                    || !("FREE".equals(mode.name()) || "LIMITED".equals(mode.name()))) return false;
            Object details = extra.invoke(item);
            Object info = details == null ? null : group.invoke(details);
            if (info != null && children.invoke(info) != null) return false;
            return !accepts.test(key, (String) title.invoke(item));
        }
    }

    private static void failure(String stage, Throwable problem) {
        DouAiLog.event("hot_update", "adapter_state", stage, "type=" + problem.getClass().getSimpleName());
    }

    @Override public void close() {
        closed = true;
        tabs.close();
        combined.close();
    }
}
