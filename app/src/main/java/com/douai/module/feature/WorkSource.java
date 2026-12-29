package com.douai.module.feature;

import static com.douai.module.feature.HostTargets.invoke;
import static com.douai.module.feature.HostTargets.read;

import org.json.JSONException;
import org.json.JSONObject;

/** Resolves a single explicit origin from the selected work, without following nested origins. */
record WorkSource(String label, String aid, String fromAid) {
    static WorkSource selected(Object holder, Object aweme, String currentAid) {
        Object original = invoke(holder, "getOriginalAweme");
        // Forward holders can bind the inner video to getAweme() while retaining the repost separately.
        if (original != aweme && Integer.valueOf(13).equals(invoke(original, "getAwemeType"))) {
            if (read(original, "forwardItem") != aweme || !PlaybackBookmarkStore.id(currentAid)
                    || !currentAid.equals(invoke(aweme, "getAid"))
                    || !(invoke(original, "getAid") instanceof String originalAid)) return null;
            return from(original, originalAid);
        }
        return from(aweme, currentAid);
    }

    static WorkSource from(Object aweme, String currentAid) {
        if (!PlaybackBookmarkStore.id(currentAid) || !currentAid.equals(invoke(aweme, "getAid"))
                || !(invoke(aweme, "getAwemeType") instanceof Integer type)
                || (type != 13 && type != 51 && type != 0)) return null;
        boolean forward = type == 13;
        Object nested = read(aweme, forward ? "forwardItem" : "duetOriginItem");
        Object direct = read(aweme, forward ? "forwardItemId" : "duetOriginItemId");
        if (nested == null && empty(direct)) return null;
        if (read(aweme, forward ? "duetOriginItem" : "forwardItem") != null
                || !empty(read(aweme, forward ? "duetOriginItemId" : "forwardItemId"))
                || unavailable(aweme) || nested != null && unavailable(nested)) return null;

        // The host also represents duets as type 0 with a structured type tag.
        String duet = "";
        if (read(aweme, "awemeTypeTags") instanceof String tags && !tags.isEmpty()) {
            try { duet = new JSONObject(tags).optString("is_duet"); }
            catch (JSONException invalid) { return null; }
        }
        if (type == 0 && !"1".equals(duet) || type == 51 && "0".equals(duet)
                || forward && "1".equals(duet)) return null;

        Object linked = invoke(nested, "getAid");
        Object candidate = empty(linked) ? direct : linked;
        if (!(candidate instanceof String id) || !PlaybackBookmarkStore.id(id) || id.equals(currentAid)
                || !empty(direct) && !id.equals(direct)) return null;
        // Non-forward works return their own ID from getFromGroupId().
        if (forward && !id.equals(invoke(aweme, "getFromGroupId"))) return null;
        Object repost = read(aweme, "repostFromGroupId");
        if (!empty(repost) && (!forward || !id.equals(repost))) return null;
        return new WorkSource(forward ? "转发自" : "合拍原作", id, currentAid);
    }

    private static boolean empty(Object id) {
        return id == null || "".equals(id);
    }

    private static boolean unavailable(Object work) {
        return Boolean.TRUE.equals(invoke(work, "isDelete")) || Boolean.TRUE.equals(invoke(work, "isProhibitedP"));
    }
}
