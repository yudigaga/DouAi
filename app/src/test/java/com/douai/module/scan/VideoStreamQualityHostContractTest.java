package com.douai.module.scan;

import com.android.tools.smali.dexlib2.AccessFlags;
import com.android.tools.smali.dexlib2.Opcodes;
import com.android.tools.smali.dexlib2.dexbacked.DexBackedDexFile;
import com.android.tools.smali.dexlib2.iface.ClassDef;
import com.android.tools.smali.dexlib2.iface.Method;
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction;
import com.android.tools.smali.dexlib2.iface.reference.StringReference;

import org.junit.Test;

import java.io.BufferedInputStream;
import java.io.File;
import java.util.HashMap;
import java.util.Map;
import java.util.zip.ZipFile;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeNotNull;
import static org.junit.Assume.assumeTrue;

public final class VideoStreamQualityHostContractTest {
    private static final String MODEL = "Lcom/ss/android/ugc/playerkit/simapicommon/model/SimVideoUrlModel;";
    private static final String SELECTOR = "LX/1TzL;";
    private static final String SELECT = "LJFF(ILX/1TzX;LX/1UA0;" + MODEL + "ZZ)LX/1TzO;";
    private static final String COMMIT = "LJIIIIZZ(" + MODEL + "LX/1TzO;Ljava/util/List;Z)V";

    @Test public void ordinaryMp4AndDashUseTheStockFilteredCandidateCommit() throws Exception {
        Map<String, ClassDef> classes = readPlayerDex();
        ClassDef selector = classes.get(SELECTOR);
        Method choose = method(selector, SELECT);
        assertTrue(references(choose, SELECTOR + "->" + COMMIT));
        assertTrue(AccessFlags.STATIC.isSet(method(selector, COMMIT).getAccessFlags()));
        ClassDef urlProcessor = classes.get("LX/1Tzw;");
        assertTrue(references(method(urlProcessor, "LJIIIIZZ(I" + MODEL + "ZZZLX/1UA0;)LX/1Tzv;"),
                SELECTOR + "->" + SELECT));
        assertTrue(references(method(urlProcessor, "LIZLLL(LX/1U09;)LX/1TzP;"), SELECTOR + "->" + SELECT));

        ClassDef track = classes.get("LX/1TyR;");
        assertTrue(track.getInterfaces().contains("LX/1TyF;"));
        assertTrue(references(method(track, "getFps()J"), "LX/1TyR;->fps:J"));
        assertEquals("LX/1TyE;", classes.get("LX/1TzO;").getSuperclass());
        method(classes.get("LX/1TzX;"), "LIZIZ(LX/1TyR;)Landroid/util/Pair;");
        method(classes.get("LX/1TyA;"), "LJI(LX/1TyF;)I");
    }

    @Test public void dashPrepareUsesTheHeaderLinkedToTheRealSourceAndSelectedStream() throws Exception {
        Map<String, ClassDef> classes = readPlayerDex();
        Method engine = method(classes.get("LX/1U3J;"), "LJJJJJL(LX/1U1j;Ljava/lang/String;Ljava/util/Map;)V");
        assertTrue(references(engine, "header_manual_resolution"));
        Method prepare = method(classes.get("LX/1U3K;"), "LJLLI(LX/1U3N;Ljava/lang/String;ZJZ)V");
        assertTrue(references(prepare, "group_id"));
        assertTrue(references(prepare, "LX/1TzP;->LIZ:LX/1TyR;"));
        boolean selectionExists = false;
        for (var field : classes.get("LX/1U1j;").getFields()) {
            if ("LIZJ".equals(field.getName()) && "LX/1TzP;".equals(field.getType())) selectionExists = true;
        }
        assertTrue(selectionExists);
    }

    @Test public void legacyDashResolvesTheSelectedTierWithItsNativeManifest() throws Exception {
        Map<String, ClassDef> classes = readPlayerDex();
        Method fallback = method(classes.get(SELECTOR), "LJI(" + MODEL + "LX/1TzX;Z)LX/1TzP;");
        assertTrue(references(fallback, "LX/1TzX;->LIZLLL(" + MODEL + ")Ljava/util/List;"));
        assertTrue(references(fallback, "LX/1TzX;->LIZJ(LX/1j4a;)LX/1TzP;"));
        for (String descriptor : new String[]{"LX/1U0A;", "LX/1U0B;"}) {
            ClassDef manifest = classes.get(descriptor);
            assertTrue(manifest.getInterfaces().contains("LX/1TzX;"));
            assertTrue(references(method(manifest, "LIZJ(LX/1j4a;)LX/1TzP;"), "LX/1TzP;->LJIIIZ:Ljava/lang/String;"));
        }
    }

    private static Map<String, ClassDef> readPlayerDex() throws Exception {
        String configured = System.getenv("DOUAI_TEST_APK");
        assumeNotNull(configured);
        File apk = new File(configured);
        assumeTrue(HostApkTestProfile.profile(apk) == HostAdaptation.PROFILE_413);
        Map<String, ClassDef> classes = new HashMap<>();
        try (ZipFile zip = new ZipFile(apk);
             BufferedInputStream input = new BufferedInputStream(zip.getInputStream(zip.getEntry("classes42.dex")))) {
            for (ClassDef type : DexBackedDexFile.fromInputStream(Opcodes.getDefault(), input).getClasses()) {
                classes.put(type.getType(), type);
            }
        }
        return classes;
    }

    private static Method method(ClassDef owner, String signature) {
        for (Method method : owner.getMethods()) {
            StringBuilder value = new StringBuilder(method.getName()).append('(');
            for (CharSequence parameter : method.getParameterTypes()) value.append(parameter);
            value.append(')').append(method.getReturnType());
            if (signature.contentEquals(value)) return method;
        }
        throw new AssertionError(owner.getType() + "->" + signature);
    }

    private static boolean references(Method method, String value) {
        for (var instruction : method.getImplementation().getInstructions()) {
            if (!(instruction instanceof ReferenceInstruction reference)) continue;
            Object ref = reference.getReference();
            if (ref instanceof StringReference string && value.equals(string.getString()) || value.equals(ref.toString())) return true;
        }
        return false;
    }
}
