package com.douai.module.feature;

import java.lang.reflect.Field;
import java.util.LinkedHashMap;

/** Only the host-provided transcript; the recognition status and timbre label aren't speech. */
final class CommentTranscript {
    private CommentTranscript() {}
    private static final LinkedHashMap<Class<?>,Field> AUDIO = new LinkedHashMap<>(), TEXT = new LinkedHashMap<>(), BLOCKED = new LinkedHashMap<>();

    static String read(Object comment) {
        if (comment == null) return null;
        try {
            Field field = mapped(comment.getClass(), AUDIO, "comment_audio");
            Object audio = field == null ? null : field.get(comment);
            if (audio == null) return null;
            Field blocked = mapped(audio.getClass(), BLOCKED, "block_asr_show");
            if (blocked != null && Boolean.TRUE.equals(blocked.get(audio))) return null;
            Field text = mapped(audio.getClass(), TEXT, "asr_text");
            String value = text == null || text.getType() != String.class ? null : (String) text.get(audio);
            if (value != null) for (int i=0; i<value.length(); i++)
                if (!Character.isWhitespace(value.charAt(i)) && !Character.isSpaceChar(value.charAt(i))) return value;
        } catch (IllegalAccessException | RuntimeException | LinkageError ignored) {}
        return null;
    }
    private static synchronized Field mapped(Class<?> owner, LinkedHashMap<Class<?>,Field> cache, String wireName) {
        if(cache.containsKey(owner))return cache.get(owner);
        Field result=null;
        for(Class<?> c=owner;c!=null;c=c.getSuperclass()){
            result=CommentToolsHook.fieldForJsonName(c,wireName);
            if(result==null)continue;
            result.setAccessible(true);
            break;
        }
        if(cache.size()>=16)cache.clear();
        cache.put(owner,result);
        return result;
    }
}
