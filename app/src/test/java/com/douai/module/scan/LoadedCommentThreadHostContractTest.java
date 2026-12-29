package com.douai.module.scan;

import com.android.tools.smali.dexlib2.Opcodes;
import com.android.tools.smali.dexlib2.dexbacked.DexBackedDexFile;
import com.android.tools.smali.dexlib2.iface.ClassDef;
import com.android.tools.smali.dexlib2.iface.Method;
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction;
import com.android.tools.smali.dexlib2.iface.value.StringEncodedValue;
import java.io.BufferedInputStream;
import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipFile;
import org.junit.Assume;
import org.junit.Test;
import static org.junit.Assert.*;

public class LoadedCommentThreadHostContractTest {
    private static final String COMMENT = "Lcom/ss/android/ugc/aweme/comment/model/Comment;";
    private static final String EXT = "Lcom/ss/android/ugc/aweme/comment/util/CommentExtensionsKt;";
    private static final String SERVICE = "Lcom/ss/android/ugc/aweme/comment/CommentServiceImpl;";
    private static final String USER = "Lcom/ss/android/ugc/aweme/profile/model/User;";
    private static final String STRING = "Ljava/lang/String;";

    @Test public void renderedCommentKeepsSeparateRootAndDirectReplySources() throws Exception {
        String path = System.getenv("DOUAI_TEST_APK");
        Assume.assumeNotNull(path);
        HostAdaptation.Profile profile = HostApkTestProfile.profile(new File(path));
        Assume.assumeTrue(HostAdaptation.is413Or417(profile));
        boolean latest = profile == HostAdaptation.PROFILE_417;
        Map<String, ClassDef> classes = new HashMap<>();
        Set<String> required = Set.of(COMMENT, EXT, SERVICE, USER);
        try (ZipFile zip = new ZipFile(path)) {
            for (int number : latest ? List.of(21, 27) : List.of(16, 28)) {
                try (var stream = new BufferedInputStream(zip.getInputStream(zip.getEntry("classes" + number + ".dex")))) {
                    var dex = DexBackedDexFile.fromInputStream(Opcodes.getDefault(), stream);
                    for (ClassDef cls : dex.getClasses()) {
                        if (required.contains(cls.getType())) classes.put(cls.getType(), cls);
                    }
                }
            }
        }
        assertEquals(required, classes.keySet());
        ClassDef comment = classes.get(COMMENT);
        wire(comment, "cid", STRING, "cid");
        wire(comment, "replyId", STRING, "reply_id");
        wire(comment, "replyToReplyId", STRING, "reply_to_reply_id");
        wire(comment, "user", USER, "user");
        wire(classes.get(USER), "nickname", STRING, "nickname");
        assertTrue(reads(classes.get(USER), "getNickname").contains(USER + "->nickname:" + STRING));

        String cid = latest ? "LL" : "LLIFFJFJJ";
        String reply = latest ? "LLLI" : "LLLIZZ";
        String nested = latest ? "LLLIIIIL" : "LLLJL";
        assertTrue(reads(comment, cid).contains(COMMENT + "->cid:" + STRING));
        assertTrue(reads(comment, reply).contains(COMMENT + "->replyId:" + STRING));
        assertTrue(reads(comment, nested).contains(COMMENT + "->replyToReplyId:" + STRING));

        String root = latest ? "LJIIZILJ" : "LJIILLIIL";
        String direct = latest ? "LJIJ" : "LJIIZILJ";
        assertOrder(reads(classes.get(EXT), root, COMMENT), reply, cid);
        assertOrder(reads(classes.get(EXT), direct, COMMENT), nested, reply);
        String signature = "(" + COMMENT + ")" + STRING;
        for (Method method : classes.get(SERVICE).getMethods()) {
            if (!method.getName().equals(latest ? "b4" : "i4")) continue;
            List<String> used = references(method);
            if (used.contains(EXT + "->" + root + signature) && used.contains(EXT + "->" + direct + signature)) return;
        }
        fail("Expected the host comment service to consume both relationships");
    }

    private static void wire(ClassDef cls, String name, String type, String key) {
        for (var field : cls.getFields()) {
            if (!field.getName().equals(name) || !field.getType().equals(type)) continue;
            for (var annotation : field.getAnnotations()) {
                if (!annotation.getType().equals("Lcom/google/gson/annotations/SerializedName;")) continue;
                for (var element : annotation.getElements()) {
                    if (element.getName().equals("value") && element.getValue() instanceof StringEncodedValue value
                            && value.getValue().equals(key)) return;
                }
            }
        }
        fail("Missing " + cls.getType() + "->" + name + " for " + key);
    }

    private static List<String> reads(ClassDef cls, String name, String... args) {
        for (Method method : cls.getMethods()) {
            if (name.equals(method.getName()) && STRING.equals(method.getReturnType())
                    && List.of(args).equals(method.getParameterTypes())) return references(method);
        }
        throw new AssertionError("Missing getter " + cls.getType() + "->" + name);
    }

    private static List<String> references(Method method) {
        List<String> references = new ArrayList<>();
        if (method.getImplementation() != null) {
            for (var instruction : method.getImplementation().getInstructions()) {
                if (instruction instanceof ReferenceInstruction ref) references.add(ref.getReference().toString());
            }
        }
        return references;
    }

    private static void assertOrder(List<String> references, String preferred, String fallback) {
        int primary = references.indexOf(COMMENT + "->" + preferred + "()" + STRING);
        int backup = references.indexOf(COMMENT + "->" + fallback + "()" + STRING);
        assertTrue(references.toString(), primary >= 0 && primary < references.indexOf("0")
                && references.indexOf("0") < backup);
    }
}
