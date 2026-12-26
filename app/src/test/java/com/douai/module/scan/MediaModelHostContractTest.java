package com.douai.module.scan;

import com.android.tools.smali.dexlib2.Opcodes;
import com.android.tools.smali.dexlib2.dexbacked.DexBackedDexFile;
import com.android.tools.smali.dexlib2.iface.ClassDef;

import org.junit.Test;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.util.zip.ZipFile;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.fail;
import static org.junit.Assume.assumeTrue;

public final class MediaModelHostContractTest {
    @Test public void douyin417BindsTheExistingVideoControlAndItsLocalPresentationFields() throws Exception {
        String path = System.getenv("DOUAI_TEST_APK");
        assumeTrue(path != null && new File(path).isFile());
        File apk = new File(path);
        assumeTrue(HostApkTestProfile.profile(apk) == HostAdaptation.PROFILE_417);
        try (FileInputStream rules = new FileInputStream(HostApkTestProfile.rulesFile(apk));
             ZipFile archive = new ZipFile(apk)) {
            String control = HostRuleSet.parse(rules).getRules().stream()
                    .filter(rule -> rule.getId().equals("media_video_control")).findFirst().orElseThrow()
                    .getClassDescriptor();
            ClassDef aweme = type(archive, "classes24.dex", "Lcom/ss/android/ugc/aweme/feed/model/Aweme;");
            assertEquals(control, field(aweme, "videoControl"));
            ClassDef flags = type(archive, "classes48.dex", control);
            assertEquals("Ljava/lang/Boolean;", field(flags, "allowDownload"));
            assertEquals("Ljava/lang/Boolean;", field(flags, "downloadIgnoreVisibility"));
            assertEquals("I", field(flags, "preventDownloadType"));
        }
    }

    private static ClassDef type(ZipFile archive, String dex, String name) throws Exception {
        try (BufferedInputStream input = new BufferedInputStream(archive.getInputStream(archive.getEntry(dex)))) {
            for (ClassDef type : DexBackedDexFile.fromInputStream(Opcodes.getDefault(), input).getClasses()) {
                if (name.equals(type.getType())) return type;
            }
        }
        throw new AssertionError("Missing " + name);
    }

    private static String field(ClassDef owner, String name) {
        for (var field : owner.getInstanceFields()) {
            if (name.equals(field.getName())) return field.getType();
        }
        fail("Missing " + owner.getType() + "->" + name);
        return null;
    }
}
