package com.douai.module.feature;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Map;

/** The 41.7 stream and completion events are compact host objects with no DEX constructor. */
final class CommentAi417Events {
    private final Field requestId, source, extras, image, currentTurn, turnRequest, turnId, turnRank;
    private final Field streamId, streamRank, streamKind, streamJson, doneId, doneRank;
    private Object streamFactory, doneFactory;
    private Method create;

    CommentAi417Events(Class<?> parameter, Class<?> conversation, Class<?> state, Class<?> event,
                       Class<?> stream, Class<?> done) throws ReflectiveOperationException {
        if (!state.isAssignableFrom(stream) || !state.isAssignableFrom(done))
            throw new IllegalStateException("Invalid native stream event types");
        requestId = field(parameter, "J", String.class);
        source = field(parameter, "z", String.class);
        extras = field(parameter, "C", Map.class);
        image = parameter.getField("D");
        currentTurn = conversation.getField("A");
        Class<?> turn = currentTurn.getType();
        turnRequest = field(turn, "A", parameter);
        turnId = field(turn, "v", String.class);
        turnRank = field(turn, "z", int.class);
        streamId = field(stream, "v", String.class);
        streamRank = field(stream, "z", int.class);
        streamKind = field(stream, "A", event);
        streamJson = field(stream, "B", String.class);
        doneId = field(done, "v", String.class);
        doneRank = field(done, "z", int.class);
    }

    private static Field field(Class<?> owner, String name, Class<?> type) throws NoSuchFieldException {
        Field field = owner.getField(name);
        if (field.getType() != type) throw new NoSuchFieldException(owner.getName() + "." + name);
        return field;
    }

    String requestId(Object parameter) throws IllegalAccessException {
        return (String) requestId.get(parameter);
    }

    static boolean defaultSource(String trigger) {
        return "comment_ai_analysis_first_default".equals(trigger)
                || "trans_layer_panel_ask_ai_first_default".equals(trigger)
                || "video_summary_button_first_default".equals(trigger)
                || "player_top_right_first_default".equals(trigger);
    }

    String question(Object parameter, String text) throws IllegalAccessException {
        // A photo attached in the native input belongs to the user's question, not the work's sampled frames.
        if (image.get(parameter) != null) return null;
        if (!text.trim().isEmpty()) return text;
        String trigger = (String) source.get(parameter);
        if (!defaultSource(trigger)) return null;
        if (extras.get(parameter) instanceof Map<?, ?> values) {
            for (String key : new String[]{"assistant_keep_alive_query_text", "keep_alive_query_text", "summary_query_text"}) {
                if (values.get(key) instanceof String question && !question.trim().isEmpty()) return question;
            }
        }
        return "总结这条内容";
    }

    boolean owns(Object conversation, Object request, String id, int rank) throws IllegalAccessException {
        if (conversation == null || request == null) return false;
        Object turn = currentTurn.get(conversation);
        // A retry can reuse the same rank with a different parameter.
        return turn != null && turnRequest.get(turn) == request && id.equals(turnId.get(turn))
                && rank == turnRank.getInt(turn) && id.equals(requestId(request));
    }

    void verify(Object gson, Object aiCard) throws ReflectiveOperationException {
        // Use the host's own object factories. Deserializing a whole feed graph for every token is unnecessary.
        ClassLoader loader = gson.getClass().getClassLoader();
        Class<?> token = Class.forName("com.google.gson.reflect.TypeToken", false, loader);
        Method of = token.getMethod("get", Class.class);
        Field constructors = gson.getClass().getDeclaredField("constructorConstructor");
        constructors.setAccessible(true);
        Object factory = constructors.get(gson);
        Method lookup = constructors.getType().getMethod("LIZ", token);
        bind(lookup.getReturnType().getMethod("LIZ"),
                lookup.invoke(factory, of.invoke(null, streamId.getDeclaringClass())),
                lookup.invoke(factory, of.invoke(null, doneId.getDeclaringClass())), aiCard);
    }

    void bind(Method create, Object streamFactory, Object doneFactory, Object aiCard)
            throws ReflectiveOperationException {
        this.create = create;
        this.streamFactory = streamFactory;
        this.doneFactory = doneFactory;
        Object stream = card("douai_schema", 1, aiCard, "{}");
        Object done = finish("douai_schema", 1);
        if (!"douai_schema".equals(streamId.get(stream)) || streamRank.getInt(stream) != 1
                || aiCard != streamKind.get(stream) || !"{}".equals(streamJson.get(stream))
                || !"douai_schema".equals(doneId.get(done)) || doneRank.getInt(done) != 1)
            throw new IllegalStateException("Invalid native event payload");
    }

    Object card(String id, int rank, Object kind, String json) throws ReflectiveOperationException {
        Object event = create.invoke(streamFactory);
        streamId.set(event, id);
        streamRank.setInt(event, rank);
        streamKind.set(event, kind);
        streamJson.set(event, json);
        return event;
    }

    Object finish(String id, int rank) throws ReflectiveOperationException {
        Object event = create.invoke(doneFactory);
        doneId.set(event, id);
        doneRank.setInt(event, rank);
        return event;
    }
}
