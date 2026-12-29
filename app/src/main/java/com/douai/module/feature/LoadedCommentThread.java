package com.douai.module.feature;

import com.douai.module.feature.LoadedCommentIndex.Row;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** The thread root determines membership. Direct replies only order rows already in that thread. */
final class LoadedCommentThread {
    private LoadedCommentThread() { }

    record Item(Row row, int depth, String replyTo) {}

    static String direct(String self, String replyId, String replyToReplyId) {
        String target = replyToReplyId == null || replyToReplyId.isEmpty() || "0".equals(replyToReplyId)
                ? replyId : replyToReplyId;
        return LoadedCommentIndex.id(self) && LoadedCommentIndex.id(target) && !self.equals(target) ? target : "";
    }

    private static String root(Row row) {
        return LoadedCommentIndex.id(row.root) ? row.root : row.id;
    }

    static List<Item> build(List<Row> loaded, String selectedId) {
        Map<String, Row> rows = new LinkedHashMap<>();
        for (Row row : loaded) {
            if (row.position >= 0 && LoadedCommentIndex.id(row.id)) rows.putIfAbsent(row.id, row);
        }
        Row selected = rows.get(selectedId);
        if (selected == null) return Collections.emptyList();
        String root = root(selected);
        rows.values().removeIf(row -> !root.equals(root(row)));

        Map<String, String> parents = new HashMap<>();
        for (Row row : rows.values()) {
            if (!row.id.equals(root) && rows.containsKey(row.direct)) parents.put(row.id, row.direct);
        }
        removeCycles(parents);

        ArrayDeque<Item> pending = new ArrayDeque<>();
        if (rows.containsKey(root)) pending.add(new Item(rows.get(root), 0, ""));
        Map<String, List<Row>> children = new HashMap<>();
        for (Row row : rows.values()) {
            if (row.id.equals(root)) continue;
            String parent = parents.get(row.id);
            if (parent == null) pending.add(new Item(row, 1, ""));
            else children.computeIfAbsent(parent, ignored -> new ArrayList<>()).add(row);
        }

        List<Item> result = new ArrayList<>(rows.size());
        while (!pending.isEmpty()) {
            Item current = pending.removeFirst();
            result.add(current);
            List<Row> replies = children.get(current.row.id);
            if (replies == null) continue;
            String name = current.row.author.trim();
            if (name.isEmpty()) name = "第 " + result.size() + " 条";
            for (int i = replies.size() - 1; i >= 0; i--) {
                pending.addFirst(new Item(replies.get(i), current.depth + 1, name));
            }
        }
        return Collections.unmodifiableList(result);
    }

    // Break every edge in a cycle without discarding valid replies pointing into it.
    private static void removeCycles(Map<String, String> parents) {
        Set<String> done = new HashSet<>();
        for (String id : new ArrayList<>(parents.keySet())) {
            if (done.contains(id)) continue;
            Set<String> path = new HashSet<>();
            String at = id;
            while (at != null && !done.contains(at) && path.add(at)) at = parents.get(at);
            if (path.contains(at)) {
                while (at != null) at = parents.remove(at);
            }
            done.addAll(path);
        }
    }
}
