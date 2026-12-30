package com.douai.module.feature;

import android.os.Looper;
import com.douai.module.scan.HostAdaptation;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Inserts real search works through the selected host's native C2 video card path. */
final class HostCommentAiVideos {
    private static final int MAX_CARDS = 5;
    private final Class<?> managerType, awemeType, modelType;
    private final Field ledger, currentConversation, currentRound, roundConversation, roundRank;
    private final Field roundStart, roundAiCount, roundHasFeed, roundSearchId;
    private final Field context, awemeId, modelData;
    private final Field feedHolder, nativeFeed;
    private final Method lookup, data, wrapWorks, refresh, decorate;
    private final FirstPage410 firstPage;
    private final Method source, requestRank, modelAttribute;

    private HostCommentAiVideos(ClassLoader loader) throws ReflectiveOperationException {
        boolean v417 = HostAdaptation.currentProfile() == HostAdaptation.PROFILE_417;
        managerType = type(loader, v417 ? "X.0hnD" : "X.1B3z");
        awemeType = type(loader, "com.ss.android.ugc.aweme.feed.model.Aweme");
        modelType = type(loader, "com.ss.android.ugc.aweme.c2page.common.newarchitecture.model.C2ArchModel");
        Class<?> ledgerType = type(loader, v417 ? "X.0hmN" : "X.1B4J"), conversationType = type(loader, v417 ? "X.0hm5" : "X.1B3a");
        Class<?> roundType = type(loader, v417 ? "X.0hn8" : "X.1B3p"), contextType = type(loader,
                "com.ss.android.ugc.aweme.c2page.common.newarchitecture.context.IC2ArchContext");
        Class<?> composerType = type(loader, "com.ss.android.ugc.aweme.c2page.impl.newarchitecture.C2ComposerImpl");
        Class<?> dataType = type(loader, "com.ss.android.ugc.aweme.c2page.common.context.IC2DataContext");
        if (!List.class.isAssignableFrom(dataType) || !contextType.isAssignableFrom(composerType)) throw changed();
        ledger = field(managerType, "LIZ", ledgerType);
        context = field(managerType, "LIZIZ", contextType);
        currentConversation = field(ledgerType, "LIZIZ", conversationType);
        currentRound = field(conversationType, v417 ? "A" : "LIZJ", roundType);
        roundConversation = field(roundType, v417 ? "v" : "LIZ", String.class);
        roundRank = field(roundType, v417 ? "z" : "LIZIZ", int.class);
        roundStart = field(roundType, v417 ? "B" : "LIZLLL", int.class);
        roundAiCount = field(roundType, v417 ? "C" : "LJ", int.class);
        // 41.7 uses G to authorize a server continuation with the native search ID.
        roundHasFeed = v417 ? null : field(roundType, "LJIIIIZZ", boolean.class);
        roundSearchId = field(roundType, v417 ? "E" : "LJI", String.class);
        awemeId = field(awemeType, "aid", String.class);
        modelData = field(modelType, "rawData", Object.class);
        lookup = method(composerType, v417 ? "LIZLLL" : "LIZJ", Object.class, Class.class);
        data = method(composerType, "LJIIIIZZ", dataType);
        Class<?> holderType = type(loader, v417 ? "X.0hoA" : "X.1AxW"), feedType = type(loader, v417 ? "X.0hno" : "X.1AxX");
        feedHolder = field(composerType, "o", holderType);
        nativeFeed = field(holderType, "LIZ", type(loader, v417 ? "X.0uyr" : "X.1BrG"));
        refresh = method(feedType, "LJIIJJI", void.class);
        wrapWorks = method(type(loader, v417 ? "X.0hye" : "X.1BZ9"), "LIZIZ", List.class, java.util.Collection.class);
        decorate = method(type(loader, v417 ? "X.0hls" : "X.1B44"), "LIZ", void.class, awemeType, roundType,
                String.class, long.class, int.class, int.class, Map.class);
        if (!Modifier.isStatic(wrapWorks.getModifiers()) || !Modifier.isStatic(decorate.getModifiers())) throw changed();

        if (v417) {
            Class<?> flow = type(loader, "X.0hj1");
            source = method(composerType, "LJFF", flow);
            requestRank = method(flow, "LLIZLLLIL", int.class);
            modelAttribute = method(modelType, "LIZIZ", Object.class, String.class);
            firstPage = null;
        } else {
            firstPage = new FirstPage410(loader, managerType);
            source = requestRank = modelAttribute = null;
        }
    }

    /** 41.0 consumes a parsed DC result before accepting additional C2 models. */
    private static final class FirstPage410 {
        final Class<?> wrapperType;
        final Field wrapperWorks, resultWrapper, resultSuccess, managerRequestRank;
        final Method insert, gsonProvider, getGson, fromJson;
        final Constructor<?> eventConstructor, resultConstructor;
        final Object dcFeedCard;

        FirstPage410(ClassLoader loader, Class<?> managerType) throws ReflectiveOperationException {
            wrapperType = type(loader, "com.ss.android.ugc.aweme.c2page.common.newarchitecture.ai.FeedWrapper");
            wrapperWorks = field(wrapperType, "LJI", List.class);
            managerRequestRank = field(managerType, "LIZJ", int.class);
            Class<?> eventType = type(loader, "X.1BqP"), eventKind = type(loader, "X.1Ape");
            Class<?> resultType = type(loader, "X.1Bbg");
            Class<?> baseType = type(loader, "com.ss.android.ugc.aweme.c2page.common.newarchitecture.ai.BaseSSEResponse");
            if (!baseType.isAssignableFrom(wrapperType)) throw changed();
            eventConstructor = eventType.getConstructor(String.class, int.class, eventKind, String.class,
                    long.class, long.class, baseType);
            resultConstructor = resultType.getConstructor(eventType);
            resultWrapper = field(resultType, "LIZJ", wrapperType);
            resultSuccess = field(resultType, "LIZLLL", boolean.class);
            insert = method(managerType, "LIZ", void.class, resultType, boolean.class);
            Field kind = eventKind.getField("DC_FEED_CARD");
            if (kind.getType() != eventKind || !Modifier.isStatic(kind.getModifiers())) throw changed();
            dcFeedCard = kind.get(null);
            Class<?> provider = type(loader, "com.ss.android.ugc.aweme.utils.GsonProvider");
            Class<?> gson = type(loader, "com.google.gson.Gson");
            gsonProvider = method(type(loader, "com.ss.android.ugc.aweme.utils.GsonHolder"), "LIZIZ", provider);
            if (!Modifier.isStatic(gsonProvider.getModifiers())) throw changed();
            getGson = method(provider, "getGson", gson);
            fromJson = method(gson, "fromJson", Object.class, String.class, Class.class);
        }

        void insert(Object manager, String conversation, int rank, List<Object> selected) throws Exception {
            Object wrapper = fromJson.invoke(getGson.invoke(gsonProvider.invoke(null)), "{}", wrapperType);
            if (!wrapperType.isInstance(wrapper)) throw changed();
            // Keep the complete host Aweme objects local; they are never serialized to a model provider.
            wrapperWorks.set(wrapper, new ArrayList<>(selected));
            Object event = eventConstructor.newInstance(conversation, rank, dcFeedCard, "{}", 0L, 0L, null);
            Object result = resultConstructor.newInstance(event);
            resultWrapper.set(result, wrapper);
            resultSuccess.setBoolean(result, true);
            insert.invoke(manager, result, false);
        }
    }

    static HostCommentAiVideos create(ClassLoader loader) throws ReflectiveOperationException {
        return new HostCommentAiVideos(loader);
    }

    /** Returns inserted data-model count; final card rendering and playback remain host-owned. */
    int insert(Object manager, String conversation, int rank, List<Object> awemes) throws Exception {
        // 41.7 uses its C2 query component's wrap, append and refresh path even for the first batch.
        if (firstPage == null) return append(manager, conversation, rank, awemes);
        if (Looper.myLooper() != Looper.getMainLooper()) throw new IllegalStateException("Native video cards require the main thread");
        if (!managerType.isInstance(manager)) return 0;
        Object owner = context.get(manager);
        Object round = round(manager);
        if (round == null || !matchesSession((String) roundConversation.get(round), roundRank.getInt(round),
                conversation, rank)) return 0;
        Object nativeData = data.invoke(owner);
        if (!(nativeData instanceof List<?>)) throw changed();
        List<?> before = (List<?>) nativeData;
        Set<Object> identities = Collections.newSetFromMap(new IdentityHashMap<>());
        Set<String> existing = new HashSet<>();
        for (Object model : before) {
            Object work = modelType.isInstance(model) ? modelData.get(model) : null;
            if (awemeType.isInstance(work)) {
                identities.add(work);
                existing.add(id(work));
            }
        }
        Object currentWork = lookup.invoke(owner, awemeType);
        List<Object> selected = select(awemes, id(currentWork), existing, this::id);
        if (selected.isEmpty()) return 0;
        firstPage.insert(manager, conversation, rank, selected);
        Set<Object> newlyInserted = Collections.newSetFromMap(new IdentityHashMap<>());
        Set<Object> requested = Collections.newSetFromMap(new IdentityHashMap<>());
        requested.addAll(selected);
        Object afterData = data.invoke(owner);
        if (!(afterData instanceof List<?>)) throw changed();
        for (Object model : (List<?>) afterData) {
            Object work = modelType.isInstance(model) ? modelData.get(model) : null;
            if (requested.contains(work) && !identities.contains(work)) newlyInserted.add(work);
        }
        if (newlyInserted.isEmpty()) throw changed();
        return newlyInserted.size();
    }

    /** Appends one page through the existing C2 model wrapper without changing aiCardCount or scrolling. */
    int append(Object manager, String conversation, int rank, List<Object> awemes) throws Exception {
        if (Looper.myLooper() != Looper.getMainLooper()) throw new IllegalStateException("Native video cards require the main thread");
        if (!managerType.isInstance(manager)) return 0;
        Object owner = context.get(manager);
        Object round = round(manager);
        if (round == null || !matchesSession((String) roundConversation.get(round), roundRank.getInt(round),
                conversation, rank)) return 0;
        Object rawData = data.invoke(owner);
        if (!(rawData instanceof List<?>)) throw changed();
        @SuppressWarnings("unchecked") List<Object> nativeData = (List<Object>) rawData;
        Set<String> existing = new HashSet<>();
        int videoCount = 0;
        int start = roundStart.getInt(round), aiCount = roundAiCount.getInt(round);
        if (!validTail(start, aiCount, nativeData.size())) throw changed();
        for (int index = 0; index < nativeData.size(); index++) {
            Object model = nativeData.get(index);
            Object work = modelType.isInstance(model) ? modelData.get(model) : null;
            if (awemeType.isInstance(work)) {
                existing.add(id(work));
                if (index >= start) videoCount++;
            }
        }
        List<Object> selected = select(awemes, id(lookup.invoke(owner, awemeType)), existing, this::id);
        if (selected.isEmpty()) return 0;
        Object holder = feedHolder.get(owner);
        Object feed = holder == null ? null : nativeFeed.get(holder);
        if (feed == null || !refresh.getDeclaringClass().isInstance(feed)) throw changed();
        String searchId = (String) roundSearchId.get(round);
        int request = firstPage == null ? (int) requestRank.invoke(source.invoke(owner))
                : firstPage.managerRequestRank.getInt(manager);
        long now = System.currentTimeMillis();
        for (int index = 0; index < selected.size(); index++) {
            decorate.invoke(null, selected.get(index), round, searchId == null ? "" : searchId,
                    now, videoCount + index + 1, request,
                    Collections.singletonMap("is_from_sse", 0));
        }
        Object wrapped = wrapWorks.invoke(null, selected);
        if (!(wrapped instanceof List<?>)) throw changed();
        List<?> models = (List<?>) wrapped;
        if (models.size() != selected.size()) throw changed();
        for (int index = 0; index < models.size(); index++) {
            if (!modelType.isInstance(models.get(index)) || modelData.get(models.get(index)) != selected.get(index)) throw changed();
        }
        if (context.get(manager) != owner || round(manager) != round || data.invoke(owner) != nativeData
                || feedHolder.get(owner) != holder || nativeFeed.get(holder) != feed
                || start != roundStart.getInt(round) || aiCount != roundAiCount.getInt(round)) throw changed();
        boolean hadFeed = roundHasFeed != null && roundHasFeed.getBoolean(round);
        // The host can add a bottom inset asynchronously after its stream finishes.
        Object last = nativeData.size() > start + aiCount ? nativeData.get(nativeData.size() - 1) : null;
        boolean inset = modelAttribute != null && modelType.isInstance(last)
                && Boolean.TRUE.equals(modelAttribute.invoke(last, "first_blank_card"));
        int added = appendAtRoundEnd(nativeData, start, aiCount, models, inset);
        if (added == 0) throw changed();
        try {
            if (roundHasFeed != null) roundHasFeed.setBoolean(round, true);
            refresh.invoke(feed);
            return added;
        } catch (ReflectiveOperationException | RuntimeException failure) {
            if (roundHasFeed != null) roundHasFeed.setBoolean(round, hadFeed);
            removeInserted(nativeData, models);
            throw failure;
        }
    }

    static int appendAtRoundEnd(List<Object> data, int start, int aiCount, List<?> next, boolean inset) {
        int previousSize = data.size();
        int first = previousSize - (inset ? 1 : 0);
        if (!validTail(start, aiCount, first) || next == null || next.isEmpty()) return 0;
        try {
            // C2 runs BeforeAdd listeners on a copy and can return true after filtering our entries.
            boolean accepted = inset ? data.addAll(first, next) : data.addAll(next);
            if (!accepted || data.size() - previousSize != next.size()) throw changed();
            for (int i = 0; i < next.size(); i++) if (data.get(first + i) != next.get(i)) throw changed();
            return next.size();
        } catch (RuntimeException failure) {
            removeInserted(data, next);
            throw failure;
        }
    }

    private static void removeInserted(List<Object> data, List<?> inserted) {
        for (int i = data.size() - 1; i >= 0; i--) {
            Object item = data.get(i);
            for (Object candidate : inserted) {
                if (item != candidate) continue;
                data.remove(i);
                break;
            }
        }
    }

    private static boolean validTail(int start, int aiCount, int size) {
        return start >= 0 && aiCount >= 0 && start <= size && aiCount <= size - start;
    }

    private Object round(Object manager) throws IllegalAccessException {
        Object book = ledger.get(manager);
        Object conversation = book == null ? null : currentConversation.get(book);
        return conversation == null ? null : currentRound.get(conversation);
    }

    private String id(Object work) throws IllegalAccessException {
        return awemeType.isInstance(work) ? (String) awemeId.get(work) : "";
    }

    @FunctionalInterface interface IdReader { String id(Object work) throws Exception; }

    static List<Object> select(List<Object> candidates, String currentId, Set<String> existing, IdReader ids) throws Exception {
        if (candidates == null || candidates.isEmpty()) return Collections.emptyList();
        Set<String> seen = new HashSet<>(existing);
        if (currentId != null) seen.add(currentId);
        List<Object> selected = new ArrayList<>();
        for (int index = 0; index < Math.min(50, candidates.size()); index++) {
            Object work = candidates.get(index);
            if (work == null) continue;
            String id = ids.id(work);
            if (id == null || id.trim().isEmpty() || !seen.add(id)) continue;
            selected.add(work);
            if (selected.size() == MAX_CARDS) break;
        }
        return Collections.unmodifiableList(selected);
    }

    static boolean matchesSession(String activeConversation, int activeRank, String conversation, int rank) {
        return conversation != null && !conversation.isEmpty() && rank > 0
                && conversation.equals(activeConversation) && rank == activeRank;
    }

    private static Class<?> type(ClassLoader loader, String name) throws ClassNotFoundException {
        return Class.forName(name, false, loader);
    }
    private static Field field(Class<?> owner, String name, Class<?> expected) throws ReflectiveOperationException {
        Field field = owner.getDeclaredField(name);
        if (field.getType() != expected || Modifier.isStatic(field.getModifiers())) throw changed();
        field.setAccessible(true);
        return field;
    }
    private static Method method(Class<?> owner, String name, Class<?> expected, Class<?>... arguments)
            throws ReflectiveOperationException {
        Method method = owner.getDeclaredMethod(name, arguments);
        if (method.getReturnType() != expected) throw changed();
        method.setAccessible(true);
        return method;
    }
    private static IllegalStateException changed() { return new IllegalStateException("Native comment video contract changed"); }
}
