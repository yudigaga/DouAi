package com.douai.module.scan;

import com.android.tools.smali.dexlib2.Opcodes;
import com.android.tools.smali.dexlib2.dexbacked.DexBackedDexFile;
import com.android.tools.smali.dexlib2.iface.ClassDef;
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction;
import com.android.tools.smali.dexlib2.iface.reference.StringReference;

import java.io.BufferedInputStream;
import java.io.File;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.zip.ZipFile;
import org.junit.Assume;
import org.junit.Test;

import static org.junit.Assert.*;

public final class DisplayedCommentTranslationHostContractTest {
    private static final String COMMENT = "Lcom/ss/android/ugc/aweme/comment/model/Comment;";
    private static final String RENDERER = "Lcom/ss/android/ugc/aweme/comment/adapter/vh/components/translate/TranslateContentComponent;";
    private static final String VM = "Lcom/douyin/kmp/comment/comment/commentpanellist/list/KCmtListViewModel;";
    private static final String STRING = "Ljava/lang/String;", BOOL = "Ljava/lang/Boolean;";

    @Test public void originalRowsStatusSettersDisplayAndSameSizeListReplacementsAgree() throws Exception {
        String apk = System.getenv("DOUAI_TEST_APK");
        Assume.assumeNotNull(apk);
        HostAdaptation.Profile profile = HostApkTestProfile.profile(new File(apk));
        Assume.assumeTrue(HostAdaptation.is413Or417(profile));
        boolean newer = profile == HostAdaptation.PROFILE_417;
        String row = newer ? "LX/0cJe;" : "LX/0fMU;";
        String state = newer ? "LX/0cJd;" : "LX/0fMT;";
        String phase = newer ? "LX/0cKF;" : "LX/0fN1;";
        String writer = newer ? "LX/0cJk;" : "LX/0fMa;";
        String response = newer ? "LY/AObjectS93S0300000_20;" : "LY/AObjectS136S0300000_22;";
        String toggle = newer ? "LY/ACListenerS871S0100000_20;" : "LY/ACListenerS843S0100000_22;";
        String kRow = newer ? "LX/0MEI;" : "LX/0fc1;";
        String content = newer ? "LX/0MEX;" : "LX/0fdK;";
        String kPhase = newer ? "LX/0M6p;" : "LX/0h6A;";
        String kDraw = newer ? "LY/AObjectS0S1400001_11;" : "LY/AObjectS0S1400001_22;";
        String kToggle = newer ? "LY/AObjectS756S0100000_11;" : "LY/AObjectS737S0100000_22;";
        String kManager = newer ? "LX/0e8l;" : "LX/0fbs;";
        String replace = newer ? "SI" : "vG";
        String replaceSignature = VM + "->" + replace + "(" + STRING + "Lkotlin/jvm/functions/Function1;)Z";
        Set<String> wanted = Set.of(row, state, phase, writer, response, toggle, RENDERER, kRow, content,
                kPhase, kDraw, kToggle, VM);
        Set<String> found = new HashSet<>();
        try (ZipFile zip = new ZipFile(apk)) {
            for (int index : newer ? List.of(12, 21) : List.of(16)) {
                try (var input = new BufferedInputStream(zip.getInputStream(zip.getEntry("classes" + index + ".dex")))) {
                    for (ClassDef type : DexBackedDexFile.fromInputStream(Opcodes.getDefault(), input).getClasses()) {
                        String name = type.getType();
                        if (!wanted.contains(name)) continue;
                        assertTrue(name, found.add(name));
                        if (name.equals(row)) {
                            fields(type, "a:" + COMMENT, "m:" + state);
                            calls(type, "getComment", row + "->a:" + COMMENT);
                        } else if (name.equals(state)) {
                            fields(type, "text:" + STRING, "truncatedText:" + STRING, "isFolded:" + BOOL, "translateStatus:" + phase);
                            calls(type, "LJIILL", state + "->translateStatus:" + phase);
                            calls(type, "LJIILIIL", state + "->text:" + STRING);
                            calls(type, "LJIIIZ", state + "->isFolded:" + BOOL);
                            calls(type, "LJIILLIIL", state + "->truncatedText:" + STRING);
                        } else if (name.equals(phase) || name.equals(kPhase)) {
                            calls(type, "<clinit>", "TRANSLATED_SHOW", "TRANSLATED_HIDE");
                        } else if (name.equals(writer)) {
                            calls(type, "LJJI", row + "->m:" + state, state + "->LJIILL(" + phase + ")V");
                        } else if (name.equals(response)) {
                            calls(type, "invoke", state + "->LJIILIIL(" + STRING + ")V",
                                    phase + "->TRANSLATED_SHOW:" + phase, writer + "->LJJI(" + row + phase + ")V");
                        } else if (name.equals(toggle)) {
                            calls(type, newer ? "onClick" : "onClick$3", phase + "->TRANSLATED_HIDE:" + phase,
                                    phase + "->TRANSLATED_SHOW:" + phase, writer + "->LJJI(" + row + phase + ")V");
                        } else if (name.equals(RENDERER)) {
                            calls(type, "LJJIIJ", phase + "->TRANSLATED_SHOW:" + phase, state + "->LJFF()" + phase,
                                    state + "->LIZLLL()" + STRING, state + "->LJI()" + STRING, state + "->LJII()" + BOOL,
                                    state + "->LJIIIZ(" + BOOL + ")V", state + "->LJIILLIIL(" + STRING + ")V");
                        } else if (name.equals(kRow)) {
                            fields(type, "o:Ljava/lang/Object;", "u:Z", "z:Z", "e:" + content);
                            calls(type, "getComment", kRow + "->o:Ljava/lang/Object;");
                        } else if (name.equals(content)) {
                            fields(type, "LJIIL:" + kPhase, "LJIILIIL:" + STRING, "LJIILLIIL:" + BOOL);
                        } else if (name.equals(kDraw)) {
                            calls(type, "invoke", kPhase + "->TRANSLATED_SHOW:" + kPhase,
                                    content + "->LJIILIIL:" + STRING, content + "->LJIILLIIL:" + BOOL);
                        } else if (name.equals(kToggle)) {
                            calls(type, newer ? "invoke" : "invoke$0", kPhase + "->TRANSLATED_HIDE:" + kPhase,
                                    kPhase + "->TRANSLATED_SHOW:" + kPhase, replaceSignature);
                        } else if (name.equals(VM)) {
                            calls(type, newer ? "RI" : "uG", replaceSignature);
                            calls(type, replace, kManager + "->LJIIJJI(I" + (newer ? "LX/0cEm;" : "LX/0fGC;") + ")V");
                        }
                    }
                }
            }
        }
        assertEquals(wanted, found);
    }

    private static void fields(ClassDef type, String... names) {
        Set<String> fields = new HashSet<>();
        for (var field : type.getInstanceFields()) fields.add(field.getName() + ":" + field.getType());
        for (String name : names) assertTrue(type.getType() + "->" + name, fields.contains(name));
    }

    private static void calls(ClassDef type, String methodName, String... expected) {
        for (var method : type.getMethods()) {
            if (!methodName.equals(method.getName()) || method.getImplementation() == null) continue;
            Set<String> references = new HashSet<>();
            for (var ins : method.getImplementation().getInstructions()) {
                if (ins instanceof ReferenceInstruction ref) references.add(ref.getReference() instanceof StringReference text
                        ? text.getString() : ref.getReference().toString());
            }
            if (references.containsAll(List.of(expected))) return;
        }
        fail(type.getType() + "->" + methodName + " must reference " + List.of(expected));
    }
}
