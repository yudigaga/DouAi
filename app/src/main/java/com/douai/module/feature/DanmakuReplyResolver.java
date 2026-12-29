package com.douai.module.feature;

import android.net.Uri;

import com.douai.module.diagnostics.DouAiLog;
import com.douai.module.feature.NativeDanmakuDetails.Item;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.regex.Pattern;

/** The notification identifies the conversation. The host's two-item lookup proves authorship. */
final class DanmakuReplyResolver {
    static final int RECEIVED_GROUP = 520;
    private static final Pattern ID = Pattern.compile("[1-9][0-9]{0,31}");
    private static final int BATCH_SIZE = 10;
    private final Field general, digg, workId, deleted, actors, info, infoId, infoStatus, uid, nickname, aid;
    private final Field[] routes;
    private final Method work, author;
    private final Lookup lookup;

    interface Lookup {
        Map<String, Item> fetch(String aid, Collection<String> ids, BooleanSupplier valid) throws Exception;
    }

    record Hint(String noticeId, String aid, String incoming, String parent, String sender, String name,
                long arrival, Object work, boolean author) {}

    DanmakuReplyResolver(Class<?> notice, Class<?> user, Class<?> video, Lookup lookup) throws Exception {
        this.lookup = lookup;
        general = HostTargets.field(notice, "interactiveGeneralNoticeStruct");
        digg = HostTargets.field(notice, "diggNotice");
        workId = HostTargets.field(notice, "awemeId");
        Class<?> payload = general.getType();
        deleted = HostTargets.field(payload, "B");
        actors = HostTargets.field(payload, "g");
        info = HostTargets.field(payload, "G");
        infoId = HostTargets.field(info.getType(), "a");
        infoStatus = HostTargets.field(info.getType(), "d");
        routes = new Field[]{HostTargets.field(payload, "r"), HostTargets.field(payload, "s"),
                HostTargets.field(payload, "t")};
        work = payload.getMethod("getAweme");
        author = video.getMethod("getAuthorUid");
        aid = HostTargets.field(video, "aid");
        uid = HostTargets.field(user, "uid");
        nickname = HostTargets.field(user, "nickname");
        if (work.getReturnType() != video || author.getReturnType() != String.class
                || actors.getType() != List.class || infoId.getType() != String.class
                || deleted.getType() != int.class || infoStatus.getType() != int.class)
            throw new IllegalStateException("Danmaku notice contract changed");
    }

    String incomingId(Object notice) throws Exception {
        Object payload = general.get(notice);
        if (payload == null) return "";
        Object target = info.get(payload);
        String id = target == null ? null : (String) infoId.get(target);
        return numeric(id) ? id : "";
    }

    Hint candidate(Object notice, String nid, long arrival, long account) throws Exception {
        if (nid.isEmpty() || arrival <= 0 || digg.get(notice) != null) return null;
        Object payload = general.get(notice);
        if (payload == null || deleted.getInt(payload) != 0) return null;
        Object video = work.invoke(payload);
        List<?> users = (List<?>) actors.get(payload);
        if (video == null || users == null || users.size() != 1 || !uid.getDeclaringClass().isInstance(users.get(0)))
            return null;
        Object sender = users.get(0);
        String senderId = (String) uid.get(sender);
        String me = Long.toString(account);
        String id = (String) aid.get(video);
        String declared = (String) workId.get(notice);
        if (!numeric(senderId) || me.equals(senderId) || !numeric(id) || conflicts(declared, id)) return null;
        Object target = info.get(payload);
        if (target != null && !available(infoStatus.getInt(target))) return null;
        String current = incomingId(notice);
        String parent = "";
        for (Field route : routes) {
            String raw = (String) route.get(payload);
            if (raw == null || raw.isEmpty()) continue;
            Uri uri = Uri.parse(raw);
            if (!uri.isHierarchical()) continue;
            List<String> parents = uri.getQueryParameters("parent_danmaku_id");
            if (parents.isEmpty()) continue;
            List<String> ids = uri.getQueryParameters("danmaku_id");
            if (parents.size() != 1 || ids.size() != 1 || !numeric(parents.get(0)) || !numeric(ids.get(0))
                    || conflicts(current, ids.get(0)) || conflicts(parent, parents.get(0))
                    || conflicts(uri.getQueryParameter("aweme_id"), id)
                    || conflicts(uri.getQueryParameter("danmaku_aid"), id)) return null;
            current = ids.get(0);
            parent = parents.get(0);
        }
        if (parent.isEmpty() || parent.equals(current)) return null;
        String authorId = (String) author.invoke(video);
        if (!numeric(authorId)) return null;
        String name = (String) nickname.get(sender);
        return new Hint(nid, id, current, parent, senderId, name == null ? "" : name, arrival, video, me.equals(authorId));
    }

    private static boolean numeric(String value) {
        return value != null && ID.matcher(value).matches();
    }

    private static boolean conflicts(String value, String expected) {
        return value != null && !value.isEmpty() && !"0".equals(value) && !expected.equals(value);
    }

    private static boolean available(int status) {
        return status == 0 || status == 1;
    }

    Map<String, CommentReplyEvent> resolve(long account, Collection<Hint> hints, BooleanSupplier valid) throws Exception {
        Map<String, List<Hint>> videos = new LinkedHashMap<>();
        for (Hint hint : hints) videos.computeIfAbsent(hint.aid, ignored -> new ArrayList<>()).add(hint);
        Map<String, CommentReplyEvent> verified = new LinkedHashMap<>();
        for (List<Hint> group : videos.values()) {
            for (int start = 0; start < group.size(); start += BATCH_SIZE) {
                List<Hint> batch = group.subList(start, Math.min(start + BATCH_SIZE, group.size()));
                Set<String> ids = new LinkedHashSet<>();
                for (Hint hint : batch) {
                    ids.add(hint.parent);
                    ids.add(hint.incoming);
                }
                Map<String, Item> items = lookup.fetch(batch.get(0).aid, ids, valid);
                for (Hint hint : batch) {
                    Item incoming = items.get(hint.incoming);
                    Item parent = items.get(hint.parent);
                    if (!matches(parent, hint.aid, hint.parent, Long.toString(account))
                            || !matches(incoming, hint.aid, hint.incoming, hint.sender)
                            || Long.toString(account).equals(hint.sender)) continue;
                    verified.put(hint.incoming, CommentReplyEvent.danmaku(hint.noticeId, hint.aid, hint.incoming,
                            hint.parent, hint.sender, hint.name, incoming.text().trim(), parent.text().trim(), hint.arrival,
                            hint.work, new CommentReplyEvent.Danmaku(account, incoming.offsetMillis(), hint.author)));
                }
            }
        }
        DouAiLog.event("danmaku_reply_inbox", "conversation_lookup", "checked",
                "candidates=" + hints.size() + ";verified=" + verified.size());
        return verified;
    }

    private static boolean matches(Item item, String aid, String id, String user) {
        return item != null && id.equals(item.id()) && aid.equals(item.aid()) && user.equals(item.uid())
                && available(item.status()) && !item.ad() && item.offsetMillis() >= 0
                && item.text() != null && !item.text().trim().isEmpty();
    }
}
