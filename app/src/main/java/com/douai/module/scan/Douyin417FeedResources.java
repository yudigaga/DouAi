package com.douai.module.scan;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/** Feed view IDs verified in the original Douyin build 41709900. */
final class Douyin417FeedResources {
    static final Map<Integer, Integer> IDS;
    static final Map<Integer, String> NAMES;

    static {
        Map<Integer, Integer> ids = new LinkedHashMap<>();
        Map<Integer, String> names = new LinkedHashMap<>();
        add(ids, names, 0x7f0a01db, 0x7f0a01db, "i2");
        add(ids, names, 0x7f0a1160, 0x7f0a1112, "bzr");
        add(ids, names, 0x7f0a15bd, 0x7f0a155f, "ckd");
        add(ids, names, 0x7f0a1f69, 0x7f0a1e3c, "dzz");
        add(ids, names, 0x7f0a22c4, 0x7f0a2214, "eie");
        add(ids, names, 0x7f0a2396, 0x7f0a22d6, "em-");
        add(ids, names, 0x7f0a2398, 0x7f0a22d8, "ena");
        add(ids, names, 0x7f0a2441, 0x7f0a237e, "erf");
        add(ids, names, 0x7f0a2515, 0x7f0a2447, "comment_container");
        add(ids, names, 0x7f0a2523, 0x7f0a2457, "ewt");
        add(ids, names, 0x7f0a2570, 0x7f0a24ae, "eyz");
        add(ids, names, 0x7f0a2596, 0x7f0a24d2, "comment_layout");
        add(ids, names, 0x7f0a2655, 0x7f0a258e, "e4e");
        add(ids, names, 0x7f0a2785, 0x7f0a26be, "e_y");
        add(ids, names, 0x7f0a30f7, 0x7f0a3017, "gq5");
        add(ids, names, 0x7f0a3103, 0x7f0a3024, "grd");
        add(ids, names, 0x7f0a3104, 0x7f0a3025, "gre");
        add(ids, names, 0x7f0a310b, 0x7f0a302c, "grl");
        add(ids, names, 0x7f0a3118, 0x7f0a3039, "gry");
        add(ids, names, 0x7f0a3fd6, 0x7f0a3eba, "i3x");
        add(ids, names, 0x7f0a3fdb, 0x7f0a3ebf, "i32");
        add(ids, names, 0x7f0a3ff3, 0x7f0a3ed8, "i4n");
        add(ids, names, 0x7f0a409c, 0x7f0a3f8e, "i86");
        add(ids, names, 0x7f0a40c9, 0x7f0a3fba, "i9=");
        add(ids, names, 0x7f0a40cb, 0x7f0a3fbc, "i9-");
        add(ids, names, 0x7f0a4631, 0x7f0a4503, "j3l");
        add(ids, names, 0x7f0a463c, 0x7f0a4512, "j3y");
        add(ids, names, 0x7f0a475e, 0x7f0a4623, "j=q");
        add(ids, names, 0x7f0a475f, 0x7f0a4624, "j=r");
        add(ids, names, 0x7f0a5f7e, 0x7f0a5e1a, "ny7");
        add(ids, names, 0x7f0a68ae, 0x7f0a6734, "pcm");
        add(ids, names, 0x7f0a7afe, 0x7f0a7987, "r-g");
        add(ids, names, 0x7f0a7aff, 0x7f0a7988, "r-h");
        add(ids, names, 0x7f0a7ddb, 0x7f0a7c77, "sq7");
        add(ids, names, 0x7f0a7ddf, 0x7f0a7c7a, "sq=");
        add(ids, names, 0x7f0a7ea7, 0x7f0a7d46, "swg");
        add(ids, names, 0x7f0a7eac, 0x7f0a7d4c, "swm");
        add(ids, names, 0x7f0a805d, 0x7f0a7ee5, "s6=");
        add(ids, names, 0x7f0a8f46, 0x7f0a8f46, "title");
        add(ids, names, 0x7f0a9743, 0x7f0a9743, "wz_");
        add(ids, names, 0x7f0a9c4d, 0x7f0a9ac0, "xh7");
        add(ids, names, 0x7f0a9cc7, 0x7f0a9cc7, "share_container");
        add(ids, names, 0x7f0a9dc6, 0x7f0a9c41, "xri");
        add(ids, names, 0x7f0aa977, 0x7f0aa7ae, "zi2");
        add(ids, names, 0x7f0aaa4f, 0x7f0aa884, "zob");
        add(ids, names, 0x7f0abd9d, 0x7f0abb2a, "2ly");
        add(ids, names, 0x7f0acff9, 0x7f0acd2a, "5fv");
        add(ids, names, 0x7f0ad00f, 0x7f0acd36, "5f6");
        add(ids, names, 0x7f0ad2af, 0x7f0ad2af, "user_avatar");
        add(ids, names, 0x7f0ad39e, 0x7f0ad087, "50u");
        add(ids, names, 0x7f0ad428, 0x7f0ad127, "54j");
        add(ids, names, 0x7f0ad429, 0x7f0ad128, "54k");
        IDS = Collections.unmodifiableMap(ids);
        NAMES = Collections.unmodifiableMap(names);
    }

    private Douyin417FeedResources() { }

    private static void add(Map<Integer, Integer> ids, Map<Integer, String> names,
                            int canonical, int actual, String name) {
        ids.put(canonical, actual);
        names.put(actual, name);
    }
}
