package com.douai.module.feature;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Collects the search results already returned within one analysis round. */
final class CommentAiSearchResults {
    private static final int LIMIT = 5;
    private final String currentWorkId;
    private final Map<String, DouyinSearch.Item> items = new LinkedHashMap<>();

    CommentAiSearchResults(String currentWorkId) {
        this.currentWorkId = currentWorkId;
    }

    DouyinSearch observe(DouyinSearch delegate) {
        if (delegate == null) return null;
        return new DouyinSearch() {
            @Override public Request prepare(String query, int limit) {
                return observeRequest(delegate.prepare(query, limit));
            }

            @Override public Request preparePage(String query, int limit, long offset, String searchId) {
                return observeRequest(delegate.preparePage(query, limit, offset, searchId));
            }
        };
    }

    synchronized List<DouyinSearch.Item> snapshot() {
        return Collections.unmodifiableList(new ArrayList<>(items.values()));
    }

    private DouyinSearch.Request observeRequest(DouyinSearch.Request request) {
        if (request == null) return null;
        return new DouyinSearch.Request() {
            private boolean cancelled;

            @Override public DouyinSearch.Result run(long deadlineNanos) throws Exception {
                DouyinSearch.Result result = request.run(deadlineNanos);
                synchronized (CommentAiSearchResults.this) {
                    if (!cancelled && result != null) add(result.items);
                }
                return result;
            }

            @Override public void cancel() {
                synchronized (CommentAiSearchResults.this) { cancelled = true; }
                request.cancel();
            }
        };
    }

    private void add(List<DouyinSearch.Item> results) {
        for (DouyinSearch.Item item : results) {
            if (items.size() == LIMIT) return;
            if (item == null || !PlaybackBookmarkStore.id(item.awemeId) || item.awemeId.equals(currentWorkId)) continue;
            items.putIfAbsent(item.awemeId, item);
        }
    }
}
