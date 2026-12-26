package com.douai.module.feature;

import android.annotation.SuppressLint;
import android.util.SparseIntArray;
import android.view.View;

import com.douai.module.scan.HostAdaptation;

/** Roles from the original 41.0.0 layouts, mapped to the IDs and classes of each verified host. */
final class HomeUiHostContract {
    private static final SparseIntArray IDS_413 = new SparseIntArray();
    private static final SparseIntArray IDS_417 = new SparseIntArray();
    private static final SparseIntArray ORIGINAL_413 = new SparseIntArray();
    private static final SparseIntArray ORIGINAL_417 = new SparseIntArray();

    static {
        // Columns are 41.0, 41.3 and 41.7.
        int[][] ids = {
                {0x7f0a01db, 0x7f0a01db, 0x7f0a01db}, // Feed page root
                {0x7f0a1435, 0x7f0a13f2, 0x7f0a1405}, // Bottom navigation background
                {0x7f0a15bb, 0x7f0a156f, 0x7f0a1582}, // Feed controls carrier
                {0x7f0a16b2, 0x7f0a1664, 0x7f0a1671}, // Native progress mount
                {0x7f0a2010, 0x7f0a2010, 0x7f0a2010}, // Selected collection artwork
                {0x7f0a204e, 0x7f0a204e, 0x7f0a204e}, // Collection action owner
                {0x7f0a240b, 0x7f0a2364, 0x7f0a236c}, // Collection artwork frame
                {0x7f0a2439, 0x7f0a2393, 0x7f0a239a}, // Unselected collection artwork
                {0x7f0a254e, 0x7f0a24aa, 0x7f0a24ae}, // Comment image
                {0x7f0a2866, 0x7f0a27c4, 0x7f0a27c6}, // MainTitleBar
                {0x7f0a2da7, 0x7f0a2d07, 0x7f0a2cf3}, // Danmaku icon
                {0x7f0a2dab, 0x7f0a2d0a, 0x7f0a2cf6}, // Danmaku frame
                {0x7f0a30ca, 0x7f0a302d, 0x7f0a3017}, // Like animation
                {0x7f0a30d6, 0x7f0a3039, 0x7f0a3024}, // Like frame
                {0x7f0a30de, 0x7f0a3041, 0x7f0a302c}, // Like clip
                {0x7f0a30eb, 0x7f0a304f, 0x7f0a3039}, // Like action
                {0x7f0a3ff1, 0x7f0a3f33, 0x7f0a3efe}, // Content above progress
                {0x7f0a3ffc, 0x7f0a3f3e, 0x7f0a3f09}, // Feed metadata
                {0x7f0a4000, 0x7f0a3f42, 0x7f0a3f0d}, // Right controls
                {0x7f0a461d, 0x7f0a4547, 0x7f0a4503}, // Follow image
                {0x7f0a4f62, 0x7f0a4e8e, 0x7f0a4e52}, // Top tab strip
                {0x7f0a5059, 0x7f0a4f8b, 0x7f0a4f3b}, // Top tab scroll
                {0x7f0a7983, 0x7f0a7983, 0x7f0a7983}, // Bottom items row root_view
                {0x7f0a7ea4, 0x7f0a7db1, 0x7f0a7d66}, // Mute image
                {0x7f0a93b7, 0x7f0a929d, 0x7f0a9242}, // ProSeekBarView
                {0x7f0a9ee0, 0x7f0a9d88, 0x7f0a9d18}, // Top tab row
                {0x7f0aa9f7, 0x7f0aa86d, 0x7f0aa801}, // Share image in the feed action layouts
                {0x7f0aaefe, 0x7f0aaefe, 0x7f0aaefe}, // Bottom title
                {0x7f0ab578, 0x7f0ab3d7, 0x7f0ab333}, // Bottom vertical image
                {0x7f0ab579, 0x7f0ab3d8, 0x7f0ab334}, // Bottom vertical item
                {0x7f0ab57a, 0x7f0ab3da, 0x7f0ab335}, // Bottom vertical title
                {0x7f0ab82b, 0x7f0ab82b, 0x7f0ab82b}, // MainTitleBarContainer
                {0x7f0abc18, 0x7f0aba60, 0x7f0ab9a0}, // Top corner artwork
                {0x7f0abc52, 0x7f0aba99, 0x7f0ab9d9}, // Top start title frame
                {0x7f0abc82, 0x7f0abac6, 0x7f0aba03}, // Top end title frame
                {0x7f0abca6, 0x7f0abae9, 0x7f0aba28}, // Top center title frame
                {0x7f0ad4ac, 0x7f0ad286, 0x7f0ad1a5}, // More channels button
                {0x7f0ad54f, 0x7f0ad325, 0x7f0ad243}, // Top indicator frame
                {0x7f0ad550, 0x7f0ad326, 0x7f0ad244}, // Top indicator view
                {0x7f0ad551, 0x7f0ad327, 0x7f0ad245}, // Top indicator view
        };
        for (int[] pair : ids) {
            IDS_413.append(pair[0], pair[1]);
            IDS_417.append(pair[0], pair[2]);
            ORIGINAL_413.put(pair[1], pair[0]);
            ORIGINAL_417.put(pair[2], pair[0]);
        }
    }

    private HomeUiHostContract() { }

    static String bottomNavigationClass() {
        if (HostAdaptation.currentProfile() == HostAdaptation.PROFILE_417) return "X.0gjn";
        return HostAdaptation.currentProfile() == HostAdaptation.PROFILE_413 ? "X.0lkZ" : "X.1JgG";
    }

    static boolean isBottomNavigation(View view) {
        return LiquidGlassTargets.hasClass(view, bottomNavigationClass());
    }

    static String progressDelegateComponent() {
        if (HostAdaptation.currentProfile() == HostAdaptation.PROFILE_417) return "X.10p9";
        return HostAdaptation.currentProfile() == HostAdaptation.PROFILE_413 ? "X.0ugI" : "X.1R6X";
    }

    static String progressLayoutRefresher() {
        if (HostAdaptation.currentProfile() == HostAdaptation.PROFILE_417) return "X.10pD";
        return HostAdaptation.currentProfile() == HostAdaptation.PROFILE_413 ? "X.0ugH" : "X.1R6Y";
    }

    static int runtimeId(int originalId) {
        HostAdaptation.Profile profile = HostAdaptation.currentProfile();
        if (profile == HostAdaptation.PROFILE_417) return IDS_417.get(originalId, View.NO_ID);
        return profile == HostAdaptation.PROFILE_413 ? IDS_413.get(originalId, View.NO_ID) : originalId;
    }

    static int originalId(int runtimeId) {
        HostAdaptation.Profile profile = HostAdaptation.currentProfile();
        if (profile == HostAdaptation.PROFILE_417) return ORIGINAL_417.get(runtimeId, View.NO_ID);
        return profile == HostAdaptation.PROFILE_413 ? ORIGINAL_413.get(runtimeId, View.NO_ID) : runtimeId;
    }

    static int originalId(View view) {
        return originalId(view.getId());
    }

    @SuppressLint("ResourceType") // IDs name views in the original host APKs.
    static View find(View root, int originalId) {
        int id = runtimeId(originalId);
        return id == View.NO_ID ? null : root.findViewById(id);
    }
}
