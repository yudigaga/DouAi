package com.douai.module.scan;

import com.android.tools.smali.dexlib2.Opcodes;
import com.android.tools.smali.dexlib2.dexbacked.DexBackedDexFile;
import com.android.tools.smali.dexlib2.iface.ClassDef;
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

public class MixEpisodeHostContractTest {
    @Test public void originalMixFieldsRetainTheEpisodeAndSeriesAnnotations() throws Exception {
        String apk = System.getenv("DOUAI_TEST_APK");
        Assume.assumeNotNull(apk);
        HostAdaptation.Profile profile = HostApkTestProfile.profile(new File(apk));
        Assume.assumeTrue(HostAdaptation.is413Or417(profile));
        String model = "Lcom/ss/android/ugc/aweme/feed/model/";
        String work = model + "Aweme;", mix = model + "MixStruct;", stats = model + "MixStatisStruct;";
        Map<String, Map<String, String>> expected = Map.of(
                work, Map.of("mixInfo:" + mix, "mix_info", "seriesInfo:Lcom/ss/ugc/aweme/SeriesStructV2;", "series_info",
                        "seriesPaidInfo:Lcom/ss/ugc/aweme/SeriesItemPaidInfoStruct;", "series_paid_info"),
                mix, Map.of("a:Ljava/lang/String;", "mix_id", "b:Ljava/lang/String;", "mix_name", "g:" + stats, "statis",
                        "F:Lcom/ss/ugc/aweme/SeriesNewMixStruct;", "series_new_mix_info"),
                stats, Map.of("d:J", "current_episode", "e:J", "updated_to_episode"));
        Set<String> seen = new HashSet<>();
        try (ZipFile zip = new ZipFile(apk)) {
            for (int dex : profile == HostAdaptation.PROFILE_417 ? List.of(19, 24) : List.of(13, 19)) {
                try (var input = new BufferedInputStream(zip.getInputStream(zip.getEntry("classes" + dex + ".dex")))) {
                    for (ClassDef type : DexBackedDexFile.fromInputStream(Opcodes.getDefault(), input).getClasses()) {
                        if (!expected.containsKey(type.getType())) continue;
                        assertTrue(seen.add(type.getType()));
                        Map<String,String> labels = new HashMap<>();
                        for (var field : type.getInstanceFields()) for (var annotation : field.getAnnotations()) {
                            if (!annotation.getType().equals("Lcom/google/gson/annotations/SerializedName;")) continue;
                            for (var element : annotation.getElements()) {
                                if (element.getName().equals("value") && element.getValue() instanceof StringEncodedValue name)
                                    labels.put(field.getName() + ":" + field.getType(), name.getValue());
                            }
                        }
                        expected.get(type.getType()).forEach((key, value) -> assertEquals(key, value, labels.get(key)));
                        if (type.getType().equals(work)) {
                            Set<String> getters = new HashSet<>();
                            for (var method : type.getVirtualMethods()) if (method.getParameterTypes().isEmpty())
                                getters.add(method.getName() + ":" + method.getReturnType());
                            assertTrue(getters.containsAll(List.of("getAid:Ljava/lang/String;", "getMixId:Ljava/lang/String;",
                                    "getAwemeType:I", "getAd:Z", "isLive:Z")));
                        }
                    }
                }
            }
        }
        assertEquals(expected.keySet(), seen);
    }
}
