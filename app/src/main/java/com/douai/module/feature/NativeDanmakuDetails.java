package com.douai.module.feature;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Proxy;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.BooleanSupplier;

/** Reads the current and parent danmaku through the host's per-video conversation lookup. */
final class NativeDanmakuDetails {
    record Item(String id, String aid, String uid, String text, long offsetMillis, int status, boolean ad) {}

    private final long timeoutNanos;
    private final Class<?> continuation, responseType, itemType;
    private final Object service, suspended;
    private final Method lookup, newJob, complete, cancel, throwOnFailure;
    private final Field statusCode, errorCode, items, id, work, user, text, offset, status, ad;

    NativeDanmakuDetails(ClassLoader loader) throws Exception {
        this(loader, 20_000);
    }

    // Host DEX class names may begin with digits, which Java source parsers reject.
    static Class<?> hostType(ClassLoader loader, String name) throws ClassNotFoundException {
        return loader.loadClass(name);
    }

    NativeDanmakuDetails(ClassLoader loader, long timeoutMillis) throws Exception {
        timeoutNanos = TimeUnit.MILLISECONDS.toNanos(timeoutMillis);
        Class<?> api = hostType(loader, "X.0Kkg");
        continuation = loader.loadClass("kotlin.coroutines.Continuation");
        lookup = api.getDeclaredMethod("LIZJ", String.class, Collection.class, continuation);
        Field instance = HostTargets.field(api, "LIZ");
        if (!Modifier.isStatic(instance.getModifiers()) || instance.getType() != api
                || Modifier.isStatic(lookup.getModifiers()) || lookup.getReturnType() != Object.class) {
            throw new IllegalStateException("Danmaku detail API contract changed");
        }
        service = instance.get(null);
        // The host and module may load different copies of Kotlin, including the suspension sentinel.
        Class<?> job = loader.loadClass("kotlinx.coroutines.Job");
        newJob = loader.loadClass("kotlinx.coroutines.JobKt").getMethod("Job", job);
        complete = loader.loadClass("kotlinx.coroutines.CompletableJob").getMethod("complete");
        cancel = job.getMethod("cancel", CancellationException.class);
        throwOnFailure = loader.loadClass("kotlin.ResultKt").getMethod("throwOnFailure", Object.class);
        Method marker = loader.loadClass("kotlin.coroutines.intrinsics.IntrinsicsKt__IntrinsicsKt")
                .getDeclaredMethod("getCOROUTINE_SUSPENDED");
        marker.setAccessible(true);
        suspended = marker.invoke(null);

        responseType = hostType(loader, "X.0Ksm");
        statusCode = field(responseType, "LIZIZ", int.class);
        errorCode = field(responseType, "LIZJ", int.class);
        items = field(responseType, "LJFF", List.class);
        itemType = hostType(loader, "X.1e9E");
        id = field(itemType, "v", String.class);
        work = field(itemType, "z", String.class);
        user = field(itemType, "A", String.class);
        offset = field(itemType, "B", long.class);
        text = field(itemType, "C", String.class);
        status = field(itemType, "D", int.class);
        ad = field(itemType, "N", boolean.class);
    }

    Map<String, Item> fetch(String aid, Collection<String> ids, BooleanSupplier valid) throws Exception {
        check(valid);
        Set<String> requested = new LinkedHashSet<>(ids);
        if (requested.isEmpty()) return Collections.emptyMap();
        if (invalidId(aid) || requested.stream().anyMatch(NativeDanmakuDetails::invalidId)) {
            throw new IllegalArgumentException("Invalid danmaku lookup IDs");
        }
        Object job = newJob.invoke(null, new Object[]{null});
        CompletableFuture<Object> result = new CompletableFuture<>();
        try {
            Object callback = Proxy.newProxyInstance(continuation.getClassLoader(), new Class<?>[]{continuation},
                    (proxy, method, args) -> switch (method.getName()) {
                        case "getContext" -> job;
                        case "resumeWith" -> {
                            result.complete(args[0]);
                            yield null;
                        }
                        case "equals" -> proxy == args[0];
                        case "hashCode" -> System.identityHashCode(proxy);
                        case "toString" -> "DouAi danmaku lookup";
                        default -> throw new UnsupportedOperationException(method.getName());
                    });
            check(valid);
            long deadline = System.nanoTime() + timeoutNanos;
            Object response = lookup.invoke(service, aid, requested, callback);
            if (response == suspended) response = await(result, valid, deadline);
            check(valid);
            throwOnFailure.invoke(null, response);
            Map<String, Item> details = decode(response, aid, requested);
            check(valid);
            complete.invoke(job);
            return details;
        } catch (Exception failure) {
            result.cancel(false);
            cancel.invoke(job, new CancellationException("Danmaku lookup stopped"));
            Throwable cause = failure instanceof InvocationTargetException ? failure.getCause() : failure;
            if (cause instanceof InterruptedException) Thread.currentThread().interrupt();
            if (cause instanceof Exception exception) throw exception;
            throw failure;
        }
    }

    private static Object await(CompletableFuture<Object> result, BooleanSupplier valid, long deadline)
            throws Exception {
        while (true) {
            check(valid);
            long remaining = deadline - System.nanoTime();
            if (remaining <= 0) throw new TimeoutException("Danmaku detail lookup timed out");
            try {
                return result.get(Math.min(remaining, TimeUnit.MILLISECONDS.toNanos(250)), TimeUnit.NANOSECONDS);
            } catch (TimeoutException waiting) {
                if (System.nanoTime() >= deadline) throw waiting;
            }
        }
    }

    private Map<String, Item> decode(Object response, String aid, Set<String> requested) throws Exception {
        if (!responseType.isInstance(response)) throw new IllegalStateException("Invalid danmaku detail response");
        if (statusCode.getInt(response) != 0 || errorCode.getInt(response) != 0) {
            throw new IllegalStateException("Danmaku detail request failed");
        }
        List<?> rows = (List<?>) items.get(response);
        if (rows == null) return Collections.emptyMap();
        Map<String, Item> found = new LinkedHashMap<>();
        for (Object row : rows) {
            if (!itemType.isInstance(row)) throw new IllegalStateException("Invalid danmaku detail item");
            String key = (String) id.get(row);
            if (!requested.contains(key) || !aid.equals(work.get(row))) continue;
            Item item = new Item(key, aid, string(user.get(row)), string(text.get(row)),
                    offset.getLong(row), status.getInt(row), ad.getBoolean(row));
            Item previous = found.put(key, item);
            if (previous != null && !previous.equals(item)) {
                throw new IllegalStateException("Conflicting danmaku detail items");
            }
        }
        return found;
    }

    private static void check(BooleanSupplier valid) {
        if (Thread.currentThread().isInterrupted() || !valid.getAsBoolean()) {
            throw new CancellationException("Danmaku scan no longer valid");
        }
    }

    private static boolean invalidId(String value) {
        return value == null || value.isEmpty() || "0".equals(value) || value.chars().anyMatch(Character::isWhitespace);
    }

    private static String string(Object value) {
        return value == null ? "" : (String) value;
    }

    private static Field field(Class<?> owner, String name, Class<?> type) throws Exception {
        Field field = HostTargets.field(owner, name);
        if (field.getType() != type || Modifier.isStatic(field.getModifiers())) {
            throw new IllegalStateException("Danmaku detail field changed: " + name);
        }
        return field;
    }
}
