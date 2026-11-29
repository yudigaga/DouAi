package com.douai.module.scan;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/** Feed view IDs verified in the original Douyin build 41309900. */
final class Douyin413FeedResources {
    static final Map<Integer, Integer> IDS;
    static final Map<Integer, String> NAMES;

    static {
        Map<Integer, Integer> ids = new LinkedHashMap<>();
        Map<Integer, String> names = new LinkedHashMap<>();
        add(ids, names, 0x7f0a01db, 0x7f0a01db, "i6");
        add(ids, names, 0x7f0a1160, 0x7f0a1101, "bzk");
        add(ids, names, 0x7f0a15bd, 0x7f0a154e, "cj9");
        add(ids, names, 0x7f0a1f69, 0x7f0a1e53, "d0s");
        add(ids, names, 0x7f0a22c4, 0x7f0a220e, "eii");
        add(ids, names, 0x7f0a2396, 0x7f0a22d0, "ene");
        add(ids, names, 0x7f0a2398, 0x7f0a22d2, "eng");
        add(ids, names, 0x7f0a2441, 0x7f0a2377, "erj");
        add(ids, names, 0x7f0a2515, 0x7f0a2442, "comment_container");
        add(ids, names, 0x7f0a2523, 0x7f0a2450, "ewx");
        add(ids, names, 0x7f0a2570, 0x7f0a24aa, "ey6");
        add(ids, names, 0x7f0a2596, 0x7f0a24cf, "comment_layout");
        add(ids, names, 0x7f0a2655, 0x7f0a258c, "e4n");
        add(ids, names, 0x7f0a2785, 0x7f0a26bc, "e_7");
        add(ids, names, 0x7f0a30f7, 0x7f0a302d, "grx");
        add(ids, names, 0x7f0a3103, 0x7f0a3039, "gr9");
        add(ids, names, 0x7f0a3104, 0x7f0a303a, "gr=");
        add(ids, names, 0x7f0a310b, 0x7f0a3041, "gsd");
        add(ids, names, 0x7f0a3118, 0x7f0a304f, "gsr");
        add(ids, names, 0x7f0a3fd6, 0x7f0a3eef, "i5o");
        add(ids, names, 0x7f0a3fdb, 0x7f0a3ef4, "i5t");
        add(ids, names, 0x7f0a3ff3, 0x7f0a3f0c, "i6d");
        add(ids, names, 0x7f0a409c, 0x7f0a3fc3, "i=x");
        add(ids, names, 0x7f0a40c9, 0x7f0a3ff0, "i_2");
        add(ids, names, 0x7f0a40cb, 0x7f0a3ff2, "i_4");
        add(ids, names, 0x7f0a4631, 0x7f0a4547, "j5p");
        add(ids, names, 0x7f0a463c, 0x7f0a4552, "j50");
        add(ids, names, 0x7f0a475e, 0x7f0a466a, "j-y");
        add(ids, names, 0x7f0a475f, 0x7f0a466b, "j-z");
        add(ids, names, 0x7f0a5f7e, 0x7f0a5e8f, "n2k");
        add(ids, names, 0x7f0a68ae, 0x7f0a67ad, "pf9");
        add(ids, names, 0x7f0a7afe, 0x7f0a79d3, "saz");
        add(ids, names, 0x7f0a7aff, 0x7f0a79d4, "sa0");
        add(ids, names, 0x7f0a7ddb, 0x7f0a7cc5, "sty");
        add(ids, names, 0x7f0a7ddf, 0x7f0a7cc8, "st1");
        add(ids, names, 0x7f0a7ea7, 0x7f0a7d93, "sy2");
        add(ids, names, 0x7f0a7eac, 0x7f0a7d97, "sy6");
        add(ids, names, 0x7f0a805d, 0x7f0a7f38, "s9y");
        add(ids, names, 0x7f0a8f46, 0x7f0a8f46, "title");
        add(ids, names, 0x7f0a9743, 0x7f0a9743, "w05");
        add(ids, names, 0x7f0a9c4d, 0x7f0a9b32, "xlu");
        add(ids, names, 0x7f0a9cc7, 0x7f0a9cc7, "share_container");
        add(ids, names, 0x7f0a9dc6, 0x7f0a9cad, "xu3");
        add(ids, names, 0x7f0aa977, 0x7f0aa818, "zml");
        add(ids, names, 0x7f0aaa4f, 0x7f0aa8f4, "zr1");
        add(ids, names, 0x7f0abd9d, 0x7f0abbec, "2rn");
        add(ids, names, 0x7f0acff9, 0x7f0acdf5, "5ls");
        add(ids, names, 0x7f0ad00f, 0x7f0ace00, "5l3");
        add(ids, names, 0x7f0ad2af, 0x7f0ad2af, "user_avatar");
        add(ids, names, 0x7f0ad39e, 0x7f0ad185, "57w");
        add(ids, names, 0x7f0ad428, 0x7f0ad208, "5=7");
        add(ids, names, 0x7f0ad429, 0x7f0ad209, "5=8");
        IDS = Collections.unmodifiableMap(ids);
        NAMES = Collections.unmodifiableMap(names);
    }

    private Douyin413FeedResources() { }

    private static void add(Map<Integer, Integer> ids, Map<Integer, String> names,
                            int canonical, int actual, String name) {
        ids.put(canonical, actual);
        names.put(actual, name);
    }
}
