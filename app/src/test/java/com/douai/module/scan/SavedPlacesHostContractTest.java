package com.douai.module.scan;

import com.android.tools.smali.dexlib2.Opcodes;
import com.android.tools.smali.dexlib2.dexbacked.DexBackedDexFile;
import com.android.tools.smali.dexlib2.iface.ClassDef;
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction;
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction;
import com.android.tools.smali.dexlib2.iface.value.StringEncodedValue;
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

import static org.junit.Assert.*;

public final class SavedPlacesHostContractTest {
    private static final String APP = "Lcom/ss/android/ugc/aweme/";
    private static final String MODEL = APP + "feed/model/";
    private static final String U = "Lcom/ss/ugc/aweme/";
    private static final String STR = "Ljava/lang/String;", LIST = "Ljava/util/List;";
    private static final String WORK = MODEL + "Aweme;", POI = APP + "poi/model/PoiStruct;";
    private static final String ADDRESS = APP + "poi/model/Address;", EXT = APP + "poi/model/PoiExtJsonStruct;";
    private static final String ANCHOR = MODEL + "AnchorInfo;", BASIC = U + "CommonAnchorBasicInfoStruct;";
    private static final String COMMON = U + "CommonAnchorStruct;", VM = APP + "poi/anchor/poi/PoiViewModel;";

    @Test public void bothAnchorSourcesResolveTypedPlacesAndSeparateStreetFromCity() throws Exception {
        String path = System.getenv("DOUAI_TEST_APK");
        Assume.assumeNotNull(path);
        HostAdaptation.Profile profile = HostApkTestProfile.profile(new File(path));
        Assume.assumeTrue(HostAdaptation.is413Or417(profile));
        boolean modern = profile == HostAdaptation.PROFILE_417;
        Map<String, String> anchor = Map.of("id:" + STR, "id", "extra:" + STR, "extra", "type:I", "type");
        Map<String, Map<String, String>> fields = Map.ofEntries(
                Map.entry(WORK, Map.of("aid:" + STR, "aweme_id", "desc:" + STR, "desc", "poiStruct:" + POI, "poi_info",
                        "anchorInfo:" + ANCHOR, "anchor_info", "commonAnchor:" + COMMON, "common_anchor",
                        "anchorList:" + U + "AwemeAnchorListStruct;", "anchor_list", "anchors:" + LIST, "anchors",
                        "anchor:" + MODEL + "Anchor;", "anchor")),
                Map.entry(MODEL + "Anchor;", Map.of("anchorInfo:" + MODEL + "AnchorCommonStruct;", "anchor_info")),
                Map.entry(ANCHOR, anchor), Map.entry(BASIC, anchor), Map.entry(MODEL + "AnchorCommonStruct;", anchor),
                Map.entry(U + "AwemeAnchorsInfoStruct;", anchor),
                Map.entry(U + "AwemeAnchorListStruct;", Map.of("anchorsInfo:" + LIST, "anchors_info")),
                Map.entry(COMMON, Map.of("basicInfo:" + BASIC, "basic_info")),
                Map.entry(POI, Map.of("address:" + ADDRESS, "address_info", "poiId:" + STR, "poi_id",
                        "poiName:" + STR, "poi_name", "isCandidate:Z", "is_candidate",
                        "canJumpPoiListPage:Z", "can_jump_poi_list_page", "poiJsonStruct:" + EXT, "ext_json")),
                Map.entry(EXT, Map.of("b:" + LIST, "indirect_poi_list")),
                Map.entry(ADDRESS, Map.of("b:" + STR, "city", "e:" + STR, "district", "f:" + STR, "address")));
        Set<String> found = new HashSet<>();
        boolean sawRenderer = false;
        try (ZipFile zip = new ZipFile(path)) {
            for (int dex : modern ? List.of(10, 21, 24, 31, 50) : List.of(13, 19, 31)) {
                try (var stream = new BufferedInputStream(zip.getInputStream(zip.getEntry("classes" + dex + ".dex")))) {
                    for (ClassDef cls : DexBackedDexFile.fromInputStream(Opcodes.getDefault(), stream).getClasses()) {
                        String type = cls.getType();
                        if (VM.equals(type)) {
                            uses(cls, modern ? "pI" : "XF", false,
                                    WORK + "->getPoiStruct()" + POI, POI + "->poiId:" + STR, POI + "->poiName:" + STR);
                            sawRenderer = true;
                        }
                        if (!fields.containsKey(type)) continue;
                        assertTrue(type, found.add(type));
                        Map<String, String> actual = new HashMap<>();
                        for (var field : cls.getInstanceFields()) for (var annotation : field.getAnnotations()) {
                            if (!annotation.getType().equals("Lcom/google/gson/annotations/SerializedName;")) continue;
                            for (var e : annotation.getElements()) {
                                if (e.getName().equals("value") && e.getValue() instanceof StringEncodedValue value)
                                    actual.put(field.getName() + ":" + field.getType(), value.getValue());
                            }
                        }
                        fields.get(type).forEach((key, value) -> assertEquals(type + "->" + key, value, actual.get(key)));
                        if (WORK.equals(type)) {
                            uses(cls, "getAid", false, WORK + "->aid:" + STR);
                            uses(cls, "getPoiStruct", false, WORK + "->anchorInfo:" + ANCHOR,
                                    WORK + "->poiAnchorStruct:" + POI, WORK + "->doGetPoiStruct(" + ANCHOR + ")" + POI);
                            uses(cls, "doGetPoiStruct", true, ANCHOR + "->type:I", ANCHOR + "->extra:" + STR,
                                    WORK + "->poiAnchorStruct:" + POI);
                            uses(cls, "getPoiAnchorStructV2", true, WORK + "->commonAnchor:" + COMMON,
                                    COMMON + "->basicInfo:" + BASIC, BASIC + "->type:I", BASIC + "->extra:" + STR,
                                    WORK + "->poiAnchorStructV2:" + POI);
                        }
                    }
                }
            }
        }
        assertEquals(fields.keySet(), found);
        assertTrue(sawRenderer);
    }

    private static void uses(ClassDef cls, String name, boolean typeCheck, String... expected) {
        for (var m : cls.getMethods()) {
            if (!m.getName().equals(name) || m.getImplementation() == null) continue;
            Set<String> references = new HashSet<>();
            boolean typeTwo = false;
            for (var i : m.getImplementation().getInstructions()) {
                if (i instanceof NarrowLiteralInstruction literal && literal.getNarrowLiteral() == 2) typeTwo = true;
                if (i instanceof ReferenceInstruction ref) references.add(ref.getReference().toString());
            }
            if ((!typeCheck || typeTwo) && references.containsAll(List.of(expected))) return;
        }
        fail(cls.getType() + "->" + name + " requires " + List.of(expected));
    }
}
