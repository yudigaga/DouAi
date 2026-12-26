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
    private static final String AUDIO = "Lcom/ss/android/ugc/aweme/im/business/chat/feature/audio/logic/AudioLogic;";
    private static final String SESSION = "Lcom/ss/android/ugc/aweme/im/sdk/chat/SessionInfo;";

    @Test public void ordinarySendIsRegisteredOnTheOwnedImageAndCallsTheTextBoundarySynchronously() throws Exception {
        String path = System.getenv("DOUAI_TEST_APK");
        assumeTrue(path != null && new File(path).isFile());
        File apk = new File(path);
        HostAdaptation.Profile profile = HostApkTestProfile.profile(apk);
        assumeTrue(HostAdaptation.is413Or417(profile));
        boolean host417 = profile == HostAdaptation.PROFILE_417;
        String listener = host417 ? "LY/ACListenerS891S0100000_40;" : "LY/ACListenerS853S0100000_32;";
        Map<String, ClassDef> types = read(apk, host417 ? "classes41.dex" : "classes27.dex",
                Set.of(UI, LOGIC, listener));
        assertField(types.get(UI), "s", "Lcom/ss/android/ugc/aweme/im/sdk/widget/AutoRTLImageView;");
        assertField(types.get(UI), "e", SESSION);
        assertField(types.get(LOGIC), "h", SESSION);
        assertField(types.get(listener), "$t", "I");
        assertField(types.get(listener), "l0", "Ljava/lang/Object;");
        Method bind = method(types.get(UI), "onViewCreated", List.of("Landroid/view/View;"));
        boolean sendView = false;
        for (var instruction : bind.getImplementation().getInstructions()) {
            if (instruction instanceof ReferenceInstruction ref) {
                if ((UI + "->s:Lcom/ss/android/ugc/aweme/im/sdk/widget/AutoRTLImageView;").equals(ref.getReference().toString())) {
                    sendView = true;
                }
            }
        }
        assertTrue(sendView);
        assertListenerBranch(bind, listener, host417 ? 295 : 316);
        Method click = method(types.get(listener), "onClick$3", List.of(listener, "Landroid/view/View;"));
        boolean callsSend = false;
        for (var instruction : click.getImplementation().getInstructions()) {
            if (instruction instanceof ReferenceInstruction ref
                    && (LOGIC + "->sendMsg(Z)V").equals(ref.getReference().toString())) callsSend = true;
        }
        assertTrue(callsSend);
        method(types.get(LOGIC), host417 ? "LJLJLJ" : "LJLJJLL", List.of());
        method(types.get(UI), "content", List.of());
        method(types.get(UI), "getEditTextView", List.of());

        try (FileInputStream input = new FileInputStream(HostApkTestProfile.rulesFile(apk))) {
            HostRuleSet rules = HostRuleSet.parse(input);
            assertEquals(profile.fingerprint, rules.getFingerprint());
            assertTrue(rules.getRules().stream().anyMatch(rule -> rule.getId().equals("dm_speech_send_click")
                    && rule.getClassDescriptor().equals(listener) && rule.getMethodName().equals("onClick")));
        }
    }

    @Test public void privateRecordingUsesTheAudioLogicCallbackAndSessionOfThisBuild() throws Exception {
        String path = System.getenv("DOUAI_TEST_APK");
        assumeTrue(path != null && new File(path).isFile());
        File apk = new File(path);
        HostAdaptation.Profile profile = HostApkTestProfile.profile(apk);
        assumeTrue(HostAdaptation.is413Or417(profile));
        boolean host417 = profile == HostAdaptation.PROFILE_417;
        String listener = host417 ? "LY/AsS3356S0100000_40;" : "LY/AsS3243S0100000_40;";
        String session = host417 ? "LX/1L9d;" : "LX/1H84;";
        String state = host417 ? "LX/1KlA;" : "LX/1HKQ;";
        String model = host417 ? "LX/1Kgu;" : "LX/1HJX;";
        Map<String, ClassDef> types = read(apk, host417 ? "classes41.dex" : "classes36.dex",
                Set.of(AUDIO, listener, session, state, model));
        assertEquals(SESSION, types.get(session).getSuperclass());
        assertField(types.get(AUDIO), "n", SESSION);
        assertField(types.get(listener), "$t", "I");
        assertField(types.get(listener), "l0", "Ljava/lang/Object;");
        assertField(types.get(model), "LIZ", "Ljava/io/File;");
        assertField(types.get(model), "LIZIZ", "Ljava/lang/Long;");
        assertField(types.get(model), "LIZJ", "Ljava/util/List;");
        method(types.get(listener), host417 ? "LIZ" : "LIZIZ", List.of(state, model));
        Method bind = method(types.get(AUDIO), host417 ? "LJLI" : "LJJZZIII", List.of());
        assertListenerBranch(bind, listener, host417 ? 1 : 2);
    }

    private static void assertListenerBranch(Method bind, String listener, int branch) {
        boolean variant = false;
        for (var instruction : bind.getImplementation().getInstructions()) {
            if (variant && instruction instanceof ReferenceInstruction ref
                    && ref.getReference() instanceof MethodReference call
                    && call.getDefiningClass().equals(listener) && call.getName().equals("<init>")) return;
            variant = instruction instanceof WideLiteralInstruction literal && literal.getWideLiteral() == branch;
        }
        fail("Missing listener " + listener + " with branch " + branch);
    }

    private static Map<String, ClassDef> read(File apk, String dex, Set<String> wanted) throws Exception {
        Map<String, ClassDef> types = new HashMap<>();
        try (ZipFile zip = new ZipFile(apk);
             BufferedInputStream input = new BufferedInputStream(zip.getInputStream(zip.getEntry(dex)))) {
            for (ClassDef type : DexBackedDexFile.fromInputStream(Opcodes.getDefault(), input).getClasses()) {
                if (wanted.contains(type.getType())) types.put(type.getType(), type);
            }
        }
        assertEquals(wanted, types.keySet());
        return types;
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
