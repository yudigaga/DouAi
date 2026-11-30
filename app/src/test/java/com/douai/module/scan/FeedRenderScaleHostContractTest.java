package com.douai.module.scan;

import com.android.tools.smali.dexlib2.AccessFlags;
import com.android.tools.smali.dexlib2.Opcode;
import com.android.tools.smali.dexlib2.Opcodes;
import com.android.tools.smali.dexlib2.dexbacked.DexBackedDexFile;
import com.android.tools.smali.dexlib2.iface.ClassDef;
import com.android.tools.smali.dexlib2.iface.Method;
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction;
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction;
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction;
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction;
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction;
import com.android.tools.smali.dexlib2.iface.reference.MethodReference;
import java.io.BufferedInputStream;
import java.io.File;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipFile;
import org.junit.Test;
import static org.junit.Assert.*;
import static org.junit.Assume.assumeTrue;

public final class FeedRenderScaleHostContractTest {
    private static final String VIEW = "Landroid/view/View;";
    private static final String SERVICE = "Lcom/ss/android/ugc/aweme/pad_impl/feed/PadBusinessFeedServiceImpl;";
    private static final String DELEGATE = "Lcom/ss/android/ugc/aweme/pad_api/business/feed/IPadBusinessFeedServiceDelegate;";
    private static final String INTERFACE = "Lcom/ss/android/ugc/aweme/pad_api/business/feed/IPadBusinessFeedService;";
    private static final String MULTI_SCREEN = "Lcom/ss/android/ugc/aweme/pad_api/multi_screen/multi_screen/IPadMultiScreenService;";
    private static final String LAYOUT_HELPER = "LX/16rq;";
    private static final List<String> ARGUMENTS = List.of("Landroid/content/Context;", VIEW,
            "Lcom/ss/android/ugc/aweme/feed/model/Aweme;", "Lcom/ss/android/ugc/aweme/feed/model/Video;",
            "I", "I", "LX/16s5;", "Lcom/ss/android/ugc/aweme/feed/model/OcrLocation;",
            "I", "I", "Ljava/lang/String;", "LY/AObjectS1298S0100000_35;");

    @Test public void host413OrdinaryFeedLayoutUsesAServiceThatCanResetItsRendererScale() throws Exception {
        String path = System.getenv("DOUAI_TEST_APK");
        assumeTrue(path != null && new File(path).isFile());
        File apk = new File(path);
        assumeTrue(HostApkTestProfile.profile(apk) == HostAdaptation.PROFILE_413);
        Map<String, ClassDef> classes = new HashMap<>();
        Set<String> required = Set.of(SERVICE, DELEGATE, LAYOUT_HELPER);
        try (ZipFile zip = new ZipFile(apk);
             var input = new BufferedInputStream(zip.getInputStream(zip.getEntry("classes30.dex")))) {
            for (ClassDef type : DexBackedDexFile.fromInputStream(Opcodes.getDefault(), input).getClasses()) {
                if (required.contains(type.getType())) classes.put(type.getType(), type);
            }
        }
        assertEquals(required, classes.keySet());

        Method helper = method(classes.get(LAYOUT_HELPER), "LJJ", "V", ARGUMENTS.subList(0, ARGUMENTS.size() - 1));
        assertTrue(calls(helper, DELEGATE, "LIZLLL", "Z", ARGUMENTS));
        Method delegate = method(classes.get(DELEGATE), "LIZLLL", "Z", ARGUMENTS);
        assertTrue(calls(delegate, INTERFACE, "LIZLLL", "Z", ARGUMENTS));

        Method layout = method(classes.get(SERVICE), "LIZLLL", "Z", ARGUMENTS);
        assertTrue(AccessFlags.PUBLIC.isSet(layout.getAccessFlags()));
        assertFalse(AccessFlags.STATIC.isSet(layout.getAccessFlags()));
        assertFalse(AccessFlags.SYNTHETIC.isSet(layout.getAccessFlags()));
        assertTrue(calls(layout, MULTI_SCREEN, "LLIFFJFJJ", "Z", List.of()));
        assertResetsRendererScale(layout);
    }

    private static void assertResetsRendererScale(Method layout) {
        // The method is an instance method with twelve single-register parameters.
        int renderer = layout.getImplementation().getRegisterCount() - ARGUMENTS.size() + 1;
        int rendererCopy = -1;
        int scaleOne = -1;
        Set<String> resets = new HashSet<>();
        for (var instruction : layout.getImplementation().getInstructions()) {
            if (instruction.getOpcode() == Opcode.MOVE_OBJECT_FROM16
                    && instruction instanceof TwoRegisterInstruction move && move.getRegisterB() == renderer) {
                rendererCopy = move.getRegisterA();
            }
            if (instruction.getOpcode() == Opcode.CONST_HIGH16
                    && instruction instanceof NarrowLiteralInstruction literal
                    && literal.getNarrowLiteral() == Float.floatToIntBits(1f)) {
                scaleOne = ((OneRegisterInstruction) instruction).getRegisterA();
            }
            if (instruction instanceof ReferenceInstruction reference
                    && reference.getReference() instanceof MethodReference call
                    && instruction instanceof FiveRegisterInstruction invoke
                    && VIEW.equals(call.getDefiningClass())
                    && ("setScaleX".equals(call.getName()) || "setScaleY".equals(call.getName()))
                    && (invoke.getRegisterC() == renderer || invoke.getRegisterC() == rendererCopy)
                    && invoke.getRegisterD() == scaleOne) {
                resets.add(call.getName());
                if (resets.size() == 2) break;
            }
        }
        assertEquals(Set.of("setScaleX", "setScaleY"), resets);
    }

    private static Method method(ClassDef owner, String name, String returns, List<String> args) {
        for (Method method : owner.getMethods()) if (signature(method, name, returns, args)) return method;
        throw new AssertionError(owner.getType() + "->" + name + args);
    }

    private static boolean calls(Method method, String owner, String name, String returns, List<String> args) {
        for (var instruction : method.getImplementation().getInstructions()) {
            if (instruction instanceof ReferenceInstruction reference
                    && reference.getReference() instanceof MethodReference call
                    && owner.equals(call.getDefiningClass()) && signature(call, name, returns, args)) return true;
        }
        return false;
    }

    private static boolean signature(MethodReference method, String name, String returns, List<String> args) {
        return name.equals(method.getName()) && returns.equals(method.getReturnType())
                && args.equals(method.getParameterTypes().stream().map(CharSequence::toString).toList());
    }
}
