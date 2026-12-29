package com.douai.module.feature;

import static com.douai.module.feature.HostTargets.invoke;
import static com.douai.module.feature.HostTargets.read;

/** Verified 41.3 and 41.7 mix fields. A short-drama series has its own episode numbering. */
record MixEpisode(String mixId, String name, String aid, long number, long updatedTo) {
    static MixEpisode from(Object work, String expectedAid) {
        Object mix = read(work, "mixInfo");
        if (mix == null || !PlaybackBookmarkStore.id(expectedAid) || !expectedAid.equals(invoke(work, "getAid"))
                || read(work, "seriesInfo") != null || read(work, "seriesPaidInfo") != null || read(mix, "F") != null
                || !Integer.valueOf(0).equals(invoke(work, "getAwemeType"))
                || !Boolean.FALSE.equals(invoke(work, "getAd")) || !Boolean.FALSE.equals(invoke(work, "isLive"))
                || !(read(mix, "a") instanceof String id) || !PlaybackBookmarkStore.id(id)
                || !id.equals(invoke(work, "getMixId"))) return null;
        Object stats = read(mix, "g");
        if (!(read(stats, "d") instanceof Long episode) || episode < 1) return null;
        long updated = read(stats, "e") instanceof Long end && end >= episode ? end : 0;
        String title = read(mix, "b") instanceof String value ? PlaybackBookmarkStore.clip(value, 100) : "";
        return new MixEpisode(id, title.isBlank() ? "合集 " + id : title, expectedAid, episode, updated);
    }
}
