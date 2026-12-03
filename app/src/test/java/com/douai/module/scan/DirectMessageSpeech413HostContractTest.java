package com.douai.module.scan;

import com.android.tools.smali.dexlib2.Opcodes;
import com.android.tools.smali.dexlib2.dexbacked.DexBackedDexFile;
import com.android.tools.smali.dexlib2.iface.ClassDef;
import com.android.tools.smali.dexlib2.iface.Method;
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction;
import com.android.tools.smali.dexlib2.iface.instruction.WideLiteralInstruction;
import com.android.tools.smali.dexlib2.iface.reference.MethodReference;

import org.junit.Test;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipFile;

import static org.junit.Assert.*;
import static org.junit.Assume.assumeTrue;

public final class DirectMessageSpeech413HostContractTest {
    private static final String DRAWER = "Lcom/ss/android/ugc/aweme/im/business/chat/feature/input/drawer/new/";
    private static final String UI = DRAWER + "InputDrawerUI2;";
    private static final String LOGIC = DRAWER + "InputDrawerLogic2;";
    private static final String LISTENER = "LY/ACListenerS853S0100000_32;";
    private static final String SESSION = "Lcom/ss/android/ugc/aweme/im/sdk/chat/SessionInfo;";

    @Test public void ordinarySendIsRegisteredOnTheOwnedImageAndCallsTheTextBoundarySynchronously() throws Exception {
        String path = System.getenv("DOUAI_TEST_APK");
        assumeTrue(path != null && new File(path).isFile());
        File apk = new File(path);
        assumeTrue(HostApkTestProfile.profile(apk) == HostAdaptation.PROFILE_413);
        Map<String, ClassDef> types = new HashMap<>();
        try (ZipFile zip = new ZipFile(apk);
             BufferedInputStream input = new BufferedInputStream(zip.getInputStream(zip.getEntry("classes27.dex")))) {
            for (ClassDef type : DexBackedDexFile.fromInputStream(Opcodes.getDefault(), input).getClasses()) {
                if (Set.of(UI, LOGIC, LISTENER).contains(type.getType())) types.put(type.getType(), type);
            }
        }
        assertEquals(Set.of(UI, LOGIC, LISTENER), types.keySet());
        assertField(types.get(UI), "s", "Lcom/ss/android/ugc/aweme/im/sdk/widget/AutoRTLImageView;");
        assertField(types.get(UI), "e", SESSION);
        assertField(types.get(LOGIC), "h", SESSION);
        assertField(types.get(LISTENER), "$t", "I");
        assertField(types.get(LISTENER), "l0", "Ljava/lang/Object;");
        Method bind = method(types.get(UI), "onViewCreated", List.of("Landroid/view/View;"));
        boolean variant = false, constructor = false, sendView = false;
        for (var instruction : bind.getImplementation().getInstructions()) {
            if (instruction instanceof WideLiteralInstruction literal && literal.getWideLiteral() == 316) variant = true;
            if (instruction instanceof ReferenceInstruction ref) {
                if ((UI + "->s:Lcom/ss/android/ugc/aweme/im/sdk/widget/AutoRTLImageView;").equals(ref.getReference().toString())) {
                    sendView = true;
                }
                if (variant && ref.getReference() instanceof MethodReference call
                        && call.getDefiningClass().equals(LISTENER) && call.getName().equals("<init>")) constructor = true;
            }
        }
        assertTrue(sendView && constructor);
        Method click = method(types.get(LISTENER), "onClick$3", List.of(LISTENER, "Landroid/view/View;"));
        boolean callsSend = false;
        for (var instruction : click.getImplementation().getInstructions()) {
            if (instruction instanceof ReferenceInstruction ref
                    && (LOGIC + "->sendMsg(Z)V").equals(ref.getReference().toString())) callsSend = true;
        }
        assertTrue(callsSend);
        method(types.get(LOGIC), "LJLJJLL", List.of());
        method(types.get(UI), "content", List.of());
        method(types.get(UI), "getEditTextView", List.of());

        try (FileInputStream input = new FileInputStream(HostApkTestProfile.rulesFile(apk))) {
            HostRuleSet rules = HostRuleSet.parse(input);
            assertEquals(HostAdaptation.PROFILE_413.fingerprint, rules.getFingerprint());
            assertTrue(rules.getRules().stream().anyMatch(rule -> rule.getId().equals("dm_speech_send_click")
                    && rule.getClassDescriptor().equals(LISTENER) && rule.getMethodName().equals("onClick")));
        }
    }

    private static void assertField(ClassDef type, String name, String descriptor) {
        for (var field : type.getFields()) {
            if (name.equals(field.getName()) && descriptor.equals(field.getType())) return;
        }
        fail(type.getType() + " missing " + name);
    }

    private static Method method(ClassDef type, String name, List<String> parameters) {
        for (Method method : type.getMethods()) {
            if (name.equals(method.getName()) && method.getParameterTypes().stream().map(CharSequence::toString)
                    .toList().equals(parameters)) return method;
        }
        throw new AssertionError(type.getType() + " missing " + name + parameters);
    }
}
