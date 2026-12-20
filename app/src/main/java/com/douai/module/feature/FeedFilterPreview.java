package com.douai.module.feature;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/** Recent main-feed response decisions, scoped to the current account and process. */
public final class FeedFilterPreview {
    private static final int MAX_BATCHES = 10;
    private static final ArrayDeque<Batch> recent = new ArrayDeque<>();
    private static long accountEpoch = -1;

    private FeedFilterPreview() { }

    static synchronized void record(long expectedEpoch, boolean retainedByEmptyGuard,
                                    Map<FeedFilterPolicy.Reason, Integer> ruleMatches) {
        long epoch = refreshAccountEpoch();
        if (epoch != expectedEpoch || ruleMatches.isEmpty()) return;
        recent.addFirst(new Batch(retainedByEmptyGuard, ruleMatches));
        if (recent.size() > MAX_BATCHES) recent.removeLast();
    }

    public static synchronized List<Batch> recentBatches() {
        refreshAccountEpoch();
        return new ArrayList<>(recent);
    }

    static synchronized void clear() {
        recent.clear();
    }

    private static long refreshAccountEpoch() {
        long current = FollowListSnapshot.current().accountEpoch;
        if (current != accountEpoch) {
            recent.clear();
            accountEpoch = current;
        }
        return current;
    }

    public static final class Batch {
        public final boolean retainedByEmptyGuard;
        public final Map<FeedFilterPolicy.Reason, Integer> ruleMatches;

        Batch(boolean retainedByEmptyGuard, Map<FeedFilterPolicy.Reason, Integer> ruleMatches) {
            this.retainedByEmptyGuard = retainedByEmptyGuard;
            this.ruleMatches = Collections.unmodifiableMap(new EnumMap<>(ruleMatches));
        }
    }
}
