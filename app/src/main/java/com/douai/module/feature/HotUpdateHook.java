package com.douai.module.feature;

import android.content.Context;

import com.douai.module.config.HotUpdatePolicy;
import com.douai.module.config.LocalOptions;
import com.douai.module.diagnostics.DouAiLog;
import com.douai.module.scan.HostAdaptation;
import com.douai.module.scan.HostAdaptation.Profile;

import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BiPredicate;
import java.util.function.Consumer;

import io.github.libxposed.api.XposedInterface;

/** Only the host's new-update decisions are eligible. Installed content and withdrawals stay native. */
public final class HotUpdateHook implements AutoCloseable {
    private static volatile HotUpdateHook active;
    private final Profile profile;
    private final BehaviorHookGroup patches, patchDownloads, resources, resourceRetries, home;
    private final HotUpdateCatalog catalog;
    private volatile HomeUpdateHook homeUpdate;
    private volatile HotUpdatePolicy policy;
    private volatile boolean closed;

    private HotUpdateHook(Profile profile, Context context, String value, Consumer<String> log) {
        this.profile = profile;
        catalog = new HotUpdateCatalog(context, profile);
        policy = HotUpdatePolicy.read(value);
        patches = new BehaviorHookGroup("hot_update.patch", log);
        patchDownloads = new BehaviorHookGroup("hot_update.patch_download", log);
        resources = new BehaviorHookGroup("hot_update.resource", log);
        resourceRetries = new BehaviorHookGroup("hot_update.resource_retry", log);
        home = new BehaviorHookGroup("hot_update.home", log);
    }

    public static HotUpdateHook install(XposedInterface api, ClassLoader loader, Profile profile, Context context,
                                        String value, Consumer<String> log) {
        HotUpdateHook hook = new HotUpdateHook(profile, context, value, log);
        try { hook.installPatches(api, loader); }
        catch (Exception | LinkageError unsupported) { hook.patches.fail(unsupported); }
        try { hook.installResources(api, loader); }
        catch (Exception | LinkageError unsupported) { hook.resources.fail(unsupported); }
        try { hook.installHome(api, loader); }
        catch (Exception | LinkageError unsupported) { hook.home.fail(unsupported); }
        if (profile == HostAdaptation.PROFILE_417)
            hook.homeUpdate = new HomeUpdateHook(api, loader, log, () -> hook.policy, hook.catalog);
        active = hook;
        return hook;
    }

    public void setOptions(LocalOptions options) {
        policy = HotUpdatePolicy.read(options.text(HotUpdatePolicy.KEY, HotUpdatePolicy.FOLLOW));
    }

    public boolean filtering() { return !closed && !HotUpdatePolicy.FOLLOW.equals(policy.mode); }
    public boolean installed() { return patches.isActive() || resources.isActive() || home.isActive()
            || homeUpdate != null && homeUpdate.available(); }
    public boolean complete() { return patches.isActive() && patchDownloads.isActive()
            && resources.isActive() && resourceRetries.isActive() && home.isActive()
            && (homeUpdate == null || homeUpdate.available() && homeUpdate.v2Available()); }

    public static boolean available(String kind) {
        HotUpdateHook hook = active;
        if (hook == null || hook.closed) return false;
        return switch (kind) {
            case HotUpdatePolicy.PATCH -> hook.patches.isActive() && hook.patchDownloads.isActive();
            case HotUpdatePolicy.RESOURCE -> hook.resources.isActive() && hook.resourceRetries.isActive();
            case HotUpdatePolicy.HOME -> hook.home.isActive() && (hook.homeUpdate == null || hook.homeUpdate.v2Available());
            default -> false;
        };
    }

    public static Map<String, String> items(Context context) {
        HotUpdateHook hook = active;
        return hook == null || hook.closed ? Collections.emptyMap() : hook.catalog.items();
    }

    public static boolean tabsAvailable() {
        HotUpdateHook hook = active;
        return hook != null && !hook.closed && hook.homeUpdate != null && hook.homeUpdate.available();
    }

    public static void loadEntries(Consumer<List<HotUpdateItem>> result) {
        HotUpdateCatalog.readAsync(() -> result.accept(entries()));
    }

    static List<HotUpdateItem> entries() {
        HotUpdateHook hook = active;
        return hook == null || hook.closed ? Collections.emptyList() : hook.catalog.entries();
    }

    public static String reparoManager(Profile profile) {
        if (profile == HostAdaptation.PROFILE_417) return "X.0BNI";
        if (profile == HostAdaptation.PROFILE_413) return "X.0C3k";
        if (profile == HostAdaptation.PROFILE_410) return "X.1NLY";
        if (profile == HostAdaptation.PROFILE_408) return "X.0B6P";
        if (profile == HostAdaptation.PROFILE_406) return "X.09qo";
        return null;
    }

    public static String reparoTask(Profile profile) {
        if (profile == HostAdaptation.PROFILE_417) return "X.0BNJ";
        if (profile == HostAdaptation.PROFILE_413) return "X.0C3j";
        if (profile == HostAdaptation.PROFILE_410) return "X.1NM0";
        if (profile == HostAdaptation.PROFILE_408) return "X.0B6O";
        if (profile == HostAdaptation.PROFILE_406) return "X.09qn";
        return null;
    }

    public static String[] geckoClasses(Profile profile) {
        if (profile == HostAdaptation.PROFILE_417) return new String[]{"X.1HQC", "X.1HPv", "X.1HQp"};
        if (profile == HostAdaptation.PROFILE_413) return new String[]{"X.154V", "X.154Q", "X.1551"};
        if (profile == HostAdaptation.PROFILE_410) return new String[]{"X.160H", "X.160t", "X.161d"};
        if (profile == HostAdaptation.PROFILE_408) return new String[]{"X.1EWa", "X.1EX5", "X.1EXc"};
        if (profile == HostAdaptation.PROFILE_406) return new String[]{"X.1A4y", "X.1A5A", "X.1A5t"};
        return null;
    }

    public static String[] geckoWorker(Profile profile) {
        if (profile == HostAdaptation.PROFILE_417) return new String[]{"X.1HPb", "X.1HPa"};
        if (profile == HostAdaptation.PROFILE_413) return new String[]{"X.153X", "X.153G"};
        if (profile == HostAdaptation.PROFILE_410) return new String[]{"X.160s", "X.161G"};
        if (profile == HostAdaptation.PROFILE_408) return new String[]{"X.1EX4", "X.1EXD"};
        if (profile == HostAdaptation.PROFILE_406) return new String[]{"X.1A59", "X.1A5P"};
        return null;
    }

    public static String homeInterceptor(Profile profile) {
        if (profile == HostAdaptation.PROFILE_417) return "sg";
        if (profile == HostAdaptation.PROFILE_413) return "Ne";
        if (profile == HostAdaptation.PROFILE_410) return "sf";
        if (profile == HostAdaptation.PROFILE_408) return "se";
        if (profile == HostAdaptation.PROFILE_406) return "Hd";
        return null;
    }

    public static String[] homeRequest(Profile profile) {
        if (profile == HostAdaptation.PROFILE_417) return new String[]{"LJIILIIL", "X.0h8c"};
        if (profile == HostAdaptation.PROFILE_413) return new String[]{"LJIILIIL", "X.0lXz"};
        if (profile == HostAdaptation.PROFILE_410) return new String[]{"LJIILIIL", "X.1JbS"};
        if (profile == HostAdaptation.PROFILE_408) return new String[]{"LJJIII", "X.1KEM"};
        if (profile == HostAdaptation.PROFILE_406) return new String[]{"LJJIII", "X.1C5X"};
        return null;
    }

    private static Method method(Class<?> owner, String name, Class<?> returns, Class<?>... args)
            throws NoSuchMethodException {
        Method target = owner.getDeclaredMethod(name, args);
        if (Modifier.isStatic(target.getModifiers()) || target.getReturnType() != returns)
            throw new NoSuchMethodException(name);
        return target;
    }

    private static Field field(Class<?> type, String name, Class<?> expected) throws NoSuchFieldException {
        Field f = type.getField(name);
        if (f.getType() != expected || Modifier.isStatic(f.getModifiers())) throw new NoSuchFieldException(name);
        return f;
    }

    private void installPatches(XposedInterface api, ClassLoader loader) throws ReflectiveOperationException {
        Class<?> owner = loader.loadClass(reparoManager(profile));
        Class<?> entry = loader.loadClass("com.bytedance.reparo.model.PatchFetchInfo");
        Field id = field(entry, "patchId", int.class);
        Field version = field(entry, "versionCode", int.class);
        Field app = field(entry, "hostAppVersion", String.class);
        Field title = field(entry, "patchName", String.class);
        Field name = field(entry, "name", String.class);
        Field checksum = field(entry, "md5", String.class);
        BiPredicate<HotUpdatePolicy, Object> accept = (snapshot, item) -> {
            if (!entry.isInstance(item)) return true;
            try {
                String label = (String) title.get(item);
                if (label == null || label.trim().isEmpty()) label = (String) name.get(item);
                return catalog.patch(snapshot, (String) app.get(item), id.getInt(item), version.getInt(item),
                        label, (String) checksum.get(item));
            } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
                failure("patch_metadata", unavailable);
                return snapshot.accepts(HotUpdatePolicy.PATCH, null);
            }
        };
        patches.add(api, method(owner, "LJ", List.class, List.class), chain -> {
            Object result = chain.proceed();
            if (closed || !(result instanceof List<?> list) || list.isEmpty()) return result;
            HotUpdatePolicy snapshot = policy;
            // The caller casts the result to ArrayList. The original server list was already used for withdrawals.
            ArrayList<Object> accepted = new ArrayList<>(list.size());
            for (Object item : list) if (accept.test(snapshot, item)) accepted.add(item);
            if (accepted.size() == list.size()) return result;
            decision(HotUpdatePolicy.PATCH, list.size() - accepted.size());
            return accepted;
        });
        // The single-thread executor may still hold a task approved under an earlier policy.
        try {
            Class<?> task = loader.loadClass(reparoTask(profile));
            Field queued = field(task, "a", entry);
            patchDownloads.add(api, method(task, "run", void.class), chain -> {
                if (closed || accept.test(policy, queued.get(chain.getThisObject()))) return chain.proceed();
                decision(HotUpdatePolicy.PATCH, 1);
                return null;
            });
        } catch (Exception | LinkageError unsupported) { patchDownloads.fail(unsupported); }
    }

    private void installResources(XposedInterface api, ClassLoader loader) throws ReflectiveOperationException {
        String[] names = geckoClasses(profile);
        Class<?> model = loader.loadClass(names[1]);
        Class<?> reason = loader.loadClass(names[2]);
        Field key = field(model, "LIZ", String.class);
        Field channel = field(model, "LIZIZ", String.class);
        Field block = field(model, "blockType", reason);
        Field local = field(model, "localVersion", long.class);
        Field requestBlock = reason.getField("REQUEST_BLOCK");
        if (requestBlock.getType() != reason || !Modifier.isStatic(requestBlock.getModifiers()) || Modifier.isFinal(block.getModifiers()))
            throw new NoSuchFieldException("REQUEST_BLOCK");
        Method version = method(model, "LJIJJ", long.class);
        Method check = method(model, "LJJJJ", void.class);
        // Both the ordinary queue and the cold-start coroutine recalculate this value.
        // The host resets it on each attempt, so a later policy change can admit the item.
        resources.add(api, check, chain -> {
            Object result = chain.proceed();
            Object item = chain.getThisObject();
            if (closed || item == null) return result;
            try {
                Object nativeBlock = block.get(item);
                boolean allowed = acceptResource(policy, item, key, channel, version, local, nativeBlock);
                if (nativeBlock == null && !allowed && block.get(item) == null) {
                    block.set(item, requestBlock.get(null));
                    decision(HotUpdatePolicy.RESOURCE, 1);
                }
            } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
                failure("resource_decision", unavailable);
            }
            return result;
        });
        // Lazy and access-triggered downloads can use cached metadata and skip the check
        // above. Use the worker's BLOCKED path after local hits and before preparing files.
        String[] workerTypes = geckoWorker(profile);
        Class<?> worker = loader.loadClass(workerTypes[0]);
        Class<?> failureType = loader.loadClass(workerTypes[1]);
        Field currentItem = field(worker, "LJ", model);
        Field denied = failureType.getField("BLOCKED");
        if (!Modifier.isStatic(denied.getModifiers()) || denied.getType() != failureType)
            throw new NoSuchFieldException("BLOCKED");
        Method failed = method(worker, "LIZLLL", void.class, model, failureType, String.class);
        Method beforeDownload = method(worker, "LJI", boolean.class);
        Method prepare = method(worker, "LIZ", boolean.class);
        Map<Object, WeakReference<HotUpdatePolicy>> declined = Collections.synchronizedMap(new WeakHashMap<>());
        ThreadLocal<Object> starting = new ThreadLocal<>();
        resources.add(api, prepare, chain -> {
            Object owner = chain.getThisObject();
            if (closed || owner == null || starting.get() != owner) return chain.proceed();
            Object item = currentItem.get(owner);
            HotUpdatePolicy snapshot = policy;
            if (item == null || acceptResource(snapshot, item, key, channel, version, local, null)) return chain.proceed();
            if (resourceRetries.isActive()) declined.put(item, new WeakReference<>(snapshot));
            decision(HotUpdatePolicy.RESOURCE, 1);
            try {
                failed.invoke(owner, item, denied.get(null), "Update declined by user");
            } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
                failure("resource_notification", unavailable);
            }
            return false;
        });
        resources.add(api, beforeDownload, chain -> {
            Object previous = starting.get();
            starting.set(chain.getThisObject());
            try { return chain.proceed(); }
            finally {
                if (previous == null) starting.remove();
                else starting.set(previous);
            }
        });
        // Access-triggered requests skip cached metadata marked inQueue even after BLOCKED.
        // Permit one new attempt only for our own refusal after the policy admits it.
        try {
            resourceRetries.add(api, method(model, "LJI", boolean.class), chain -> {
                Object queued = chain.proceed();
                if (closed || !Boolean.TRUE.equals(queued)) return queued;
                Object item = chain.getThisObject();
                WeakReference<HotUpdatePolicy> previous = declined.get(item);
                HotUpdatePolicy snapshot = policy;
                if (previous == null || previous.get() == snapshot) return queued;
                if (acceptResource(snapshot, item, key, channel, version, local, null))
                    return !declined.remove(item, previous);
                declined.replace(item, previous, new WeakReference<>(snapshot));
                return queued;
            });
            resourceRetries.add(api, method(model, "LJJIIJZLJL", void.class), chain -> {
                declined.remove(chain.getThisObject());
                return chain.proceed();
            });
        } catch (Exception | LinkageError unsupported) { resourceRetries.fail(unsupported); }
    }

    private boolean acceptResource(HotUpdatePolicy snapshot, Object item, Field key, Field channel, Method version,
                                   Field local, Object nativeBlock) {
        try {
            String reason = nativeBlock == null ? "" : nativeBlock instanceof Enum<?> value
                    && HotUpdateItem.REASONS.contains(value.name()) ? value.name() : "HOST";
            long remote;
            try { remote = (Long) version.invoke(item); }
            catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
                failure("resource_version", unavailable);
                remote = 0;
            }
            return catalog.resource(snapshot, (String) key.get(item), (String) channel.get(item),
                    remote, local.getLong(item), reason);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            failure("resource_metadata", unavailable);
            return snapshot.accepts(HotUpdatePolicy.RESOURCE, null);
        }
    }

    private record HomeFetch(Object service, boolean alreadyBusy) { }

    private void installHome(XposedInterface api, ClassLoader loader) throws ReflectiveOperationException {
        String[] request = homeRequest(profile);
        Class<?> type = loader.loadClass("com.ss.android.ugc.aweme.homepage.api.HomeDataRequestInterceptor");
        Class<?> service = loader.loadClass("com.ss.android.ugc.aweme.homepage.tab.data.service.HomeDataServiceImpl");
        Method fetch = method(service, request[0], void.class, loader.loadClass(request[1]));
        Method release = method(service, "LJJIIZI", void.class, boolean.class);
        Field inFlight = field(service, "LJ", AtomicBoolean.class);
        ThreadLocal<HomeFetch> pending = new ThreadLocal<>();
        home.add(api, method(type, homeInterceptor(profile), boolean.class), chain -> {
            Object original = chain.proceed();
            if (closed || !Boolean.FALSE.equals(original)) return original;
            HomeUpdateHook additional = homeUpdate;
            if (additional != null && additional.skipV2()) return true;
            HomeFetch call = pending.get();
            if (call == null) return original;
            // The native abort branch skips the normal completion callback. Release only
            // the busy flag that this request acquired, not an earlier in-flight request.
            if (!call.alreadyBusy()) {
                try { release.invoke(call.service(), false); }
                catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
                    failure("home_release", unavailable);
                    return original;
                }
            }
            decision(HotUpdatePolicy.HOME, 1);
            return true;
        });
        home.add(api, fetch, chain -> {
            HomeFetch previous = pending.get();
            if (closed || policy.accepts(HotUpdatePolicy.HOME, null)) {
                if (previous == null) return chain.proceed();
                pending.remove();
            } else {
                Object owner = chain.getThisObject();
                AtomicBoolean busy = (AtomicBoolean) inFlight.get(owner);
                pending.set(new HomeFetch(owner, busy != null && busy.get()));
            }
            try { return chain.proceed(); }
            finally {
                if (previous == null) pending.remove();
                else pending.set(previous);
            }
        });
    }

    private static void decision(String kind, int count) {
        DouAiLog.event("hot_update", "decision", "declined", "kind=" + kind + ";count=" + count);
    }

    private static void failure(String stage, Throwable problem) {
        DouAiLog.event("hot_update", "adapter_state", stage, "type=" + problem.getClass().getSimpleName());
    }

    @Override public void close() {
        closed = true;
        if (active == this) active = null;
        if (homeUpdate != null) homeUpdate.close();
        home.close();
        resourceRetries.close();
        resources.close();
        patchDownloads.close();
        patches.close();
        catalog.close();
    }
}
