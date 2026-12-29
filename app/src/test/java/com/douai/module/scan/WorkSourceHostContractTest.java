package com.douai.module.scan;

import static com.douai.module.scan.PlaybackReadingHostContractTest.*;
import static org.junit.Assert.*;

import com.android.tools.smali.dexlib2.Opcodes;
import com.android.tools.smali.dexlib2.dexbacked.DexBackedDexFile;
import com.android.tools.smali.dexlib2.iface.ClassDef;
import com.android.tools.smali.dexlib2.iface.Method;
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction;
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction;
import com.android.tools.smali.dexlib2.iface.reference.StringReference;
import java.io.BufferedInputStream;
import java.io.File;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipFile;
import org.junit.Assume;
import org.junit.Test;

public final class WorkSourceHostContractTest {
    @Test public void hostDistinguishesForwardedAndDuetOrigins() throws Exception {
        String path = System.getenv("DOUAI_TEST_APK");
        Assume.assumeNotNull(path);
        var profile = HostApkTestProfile.profile(new File(path));
        Assume.assumeTrue(HostAdaptation.is413Or417(profile));
        boolean newer = profile == HostAdaptation.PROFILE_417;
        String root = "Lcom/ss/android/ugc/aweme/", work = root + "feed/model/Aweme;";
        String params = root + "feed/model/VideoItemParams;", music = root + "music/model/Music;";
        String anchor = root + "tools/external/anchor/DuetFeedAnchorImpl;", utils = root + "feed/utils/AwemeUtils;";
        String tag = newer ? "LX/11iq;" : "LX/17i5;", nested = newer ? "LX/0XFd;" : "LX/178j;";
        String string = "Ljava/lang/String;";
        String feed = root + "feed/adapter/", video = feed + "VideoViewHolder;", full = feed + "FullFeedVideoViewHolder;";
        String forward = feed + "ForwardFeedVideoViewHolder;", reversion = feed + "ForwardFeedReversionVideoViewHolder;";
        Set<String> wanted = Set.of(work, anchor, utils, tag, nested, video, full, forward, reversion);
        Map<String, ClassDef> classes = new HashMap<>();
        try (ZipFile zip = new ZipFile(path)) {
            for (int dex : newer ? List.of(18, 24, 33) : List.of(19, 30)) {
                try (var stream = new BufferedInputStream(zip.getInputStream(zip.getEntry("classes" + dex + ".dex")))) {
                    for (ClassDef cls : DexBackedDexFile.fromInputStream(Opcodes.getDefault(), stream).getClasses())
                        if (wanted.contains(cls.getType())) classes.put(cls.getType(), cls);
                }
            }
        }
        assertEquals(wanted, classes.keySet());
        assertEquals(video, classes.get(forward).getSuperclass());
        assertEquals(full, classes.get(reversion).getSuperclass());
        assertEquals(video, classes.get(full).getSuperclass());
        for (String holder : List.of(forward, reversion, full)) {
            for (var m : classes.get(holder).getVirtualMethods())
                assertFalse(holder + " must inherit getAweme", m.getName().equals("getAweme") && m.getParameterTypes().isEmpty());
        }
        contains(method(classes, video, "getAweme", work), video + "->D:" + work);
        String original = forward + "->" + (newer ? "V3" : "B3") + ":" + work;
        String reverted = reversion + "->" + (newer ? "V4" : "H3") + ":" + work;
        contains(method(classes, forward, "getOriginalAweme", work), original);
        contains(method(classes, forward, "bind", "V", work), original, utils + "->LJIIIIZZ(" + work + ")" + work);
        contains(method(classes, utils, "LJIIIIZZ", work, work), work + "->isForwardAweme()Z", work + "->forwardItem:" + work);
        contains(method(classes, reversion, "getOriginalAweme", work), reverted);
        contains(method(classes, reversion, "bind", "V", work), reverted, "ExtDetailChatOperator", work + "->forwardItem:" + work);
        encoded(field(classes, work, "forwardItem", work), "forward_item");
        encoded(field(classes, work, "forwardItemId", string), "forward_item_id");
        encoded(field(classes, work, "duetOriginItem", work), "duet_origin_item");
        encoded(field(classes, work, "duetOriginItemId", string), "duet_origin_item_id");
        encoded(field(classes, work, "awemeTypeTags", string), "aweme_type_tags");
        field(classes, work, "repostFromGroupId", string);
        method(classes, work, "isDelete", "Z");
        method(classes, work, "isProhibitedP", "Z");
        method(classes, work, "getAid", string);
        method(classes, work, "getAwemeType", "I");
        contains(method(classes, work, "getFromGroupId", string),
                work + "->awemeType:I", 13, work + "->forwardItem:" + work,
                work + "->getAid()" + string, work + "->forwardItemId:" + string);
        contains(method(classes, tag, "LIZJ", "Z", work),
                work + "->awemeTypeTags:" + string, "1", "is_duet", "Lorg/json/JSONObject;->optString(" + string + ")" + string);
        contains(method(classes, anchor, newer ? "LIZIZ" : "LIZLLL", "Ljava/util/HashMap;", params),
                tag + "->LIZJ(" + work + ")Z", work + "->duetOriginItemId:" + string, "duet_original_group_id");
        contains(method(classes, utils, "LJJIJIL", "Z", work), work + "->getAwemeType()I", tag + "->LIZJ(" + work + ")Z");
        contains(method(classes, nested, "LJIL", "V", work, params, "Landroid/view/View;", music, "J", music,
                        newer ? "LX/1VQn;" : "LX/16wx;"),
                work + "->getAwemeType()I", 51, utils + "->LJJIJIL(" + work + ")Z", work + "->duetOriginItem:" + work);
    }

    private static void contains(Method method, Object... expected) {
        Set<Object> evidence = new HashSet<>();
        for (var instruction : method.getImplementation().getInstructions()) {
            if (instruction instanceof NarrowLiteralInstruction n) evidence.add(n.getNarrowLiteral());
            if (instruction instanceof ReferenceInstruction r) {
                evidence.add(r.getReference() instanceof StringReference s ? s.getString() : r.getReference().toString());
            }
        }
        for (Object item : expected) assertTrue(method.getName() + " should contain " + item, evidence.contains(item));
    }
}
