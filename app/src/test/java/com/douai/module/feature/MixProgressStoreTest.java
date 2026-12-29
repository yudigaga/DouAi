package com.douai.module.feature;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(manifest = Config.NONE, sdk = 35)
public class MixProgressStoreTest {
    @Rule public TemporaryFolder folder = new TemporaryFolder();

    static class Stats { long d = 4, e = 8; }
    static class Mix { String a = "12", b = "调色课"; Stats g = new Stats(); Object F; }
    static class Work {
        Mix mixInfo = new Mix();
        Object seriesInfo, seriesPaidInfo;
        public String getAid() { return "104"; }
        public String getMixId() { return mixInfo.a; }
        public int getAwemeType() { return 0; }
        public boolean getAd() { return false; }
        public boolean isLive() { return false; }
    }

    @Test public void episodeComesOnlyFromTheCurrentMixNotShortDramaOrAnUnrelatedHolder() {
        Work work = new Work();
        assertEquals(new MixEpisode("12", "调色课", "104", 4, 8), MixEpisode.from(work, "104"));
        assertNull(MixEpisode.from(work, "999"));
        work.seriesInfo = new Object();
        assertNull(MixEpisode.from(work, "104"));
        work.seriesInfo = null;
        work.seriesPaidInfo = new Object();
        assertNull(MixEpisode.from(work, "104"));
        work.seriesPaidInfo = null;
        work.mixInfo.F = new Object();
        assertNull(MixEpisode.from(work, "104"));
        work.mixInfo.F = null;
        work.mixInfo.g.e = 3;
        assertEquals(0, MixEpisode.from(work, "104").updatedTo());
        work.mixInfo.g.d = 0;
        assertNull(MixEpisode.from(work, "104"));
        work.mixInfo = null;
        assertNull(MixEpisode.from(work, "104"));
    }

    static MixProgressStore.Entry episode(String mix, String aid, long number, long position) {
        return new MixProgressStore.Entry(new MixEpisode(mix, "调色课", aid, number, 8), position, 60_000);
    }

    @Test public void groupingFollowsLastViewedRatherThanHighestEpisodeAndDeletionStopsLateWrites() {
        MixProgressStore.Entry e4 = episode("12", "104", 4, 24_000);
        MixProgressStore.Entry e2 = episode("12", "102", 2, 12_000);
        MixProgressStore.Entry other = episode("77", "134", 1, 19_000);
        try (MixProgressStore store = new MixProgressStore(folder.getRoot())) {
            assertFalse(store.save("1", e4, false, () -> true));
            assertTrue(store.list("1", null).isEmpty());
            assertTrue(store.save("1", e4, true, () -> true));
            assertTrue(store.save("1", other, true, () -> true));
            assertTrue(store.save("1", e2, false, () -> true));
            assertEquals(List.of(e2, other), store.list("1", null));
            assertEquals(List.of(e2, e4), store.list("1", "12"));
            assertTrue(store.list("2", null).isEmpty());
        }
        try (MixProgressStore store = new MixProgressStore(folder.getRoot())) {
            assertEquals(List.of(e2, e4), store.list("1", "12"));
            AtomicInteger checks = new AtomicInteger();
            assertFalse(store.save("1", e4, false, () -> checks.incrementAndGet() == 1));
            assertEquals(List.of(e2, other), store.list("1", null));
            store.remove("1", "12", () -> true);
            assertFalse(store.save("1", e4, false, () -> true));
            assertEquals(List.of(other), store.list("1", null));
        }
    }

    @Test public void onlyReliablePositionsAreRestorable() {
        MixEpisode episode = new MixEpisode("10", "画画", "104", 4, 10);
        assertEquals(-1, MixProgressStore.Entry.capture(episode, null).resumeAt());
        assertEquals(-1, MixProgressStore.Entry.capture(episode,
                new PlaybackPositionAccess.Snapshot("105", 15_000, 60_000, new Object())).resumeAt());
        assertEquals(-1, episode("10", "104", 4, 57_000).resumeAt());
        assertEquals(12_000, episode("10", "104", 4, 12_000).resumeAt());
    }
}
