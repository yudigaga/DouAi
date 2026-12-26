package com.douai.module.scan;

import com.android.tools.smali.dexlib2.AnnotationVisibility;
import com.android.tools.smali.dexlib2.Opcodes;
import com.android.tools.smali.dexlib2.dexbacked.DexBackedDexFile;
import com.android.tools.smali.dexlib2.iface.Annotation;
import com.android.tools.smali.dexlib2.iface.ClassDef;
import com.android.tools.smali.dexlib2.iface.Method;
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction;
import com.android.tools.smali.dexlib2.iface.value.StringEncodedValue;

import org.junit.Test;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.util.List;
import java.util.Set;
import java.util.zip.ZipFile;

import static org.junit.Assert.*;
import static org.junit.Assume.assumeTrue;

public final class CommentEnhancementsHostContractTest {
    private static final String FACTORY = "Lcom/bytedance/retrofit2/RequestFactory;";
    private static final String COMMENT_API = "Lcom/ss/android/ugc/aweme/comment/api/CommentRealApi;";
    private static final String PUBLISH = "Lcom/ss/android/ugc/aweme/comment/data/publish/CommentPublishRequest;";

    @Test public void requestFactoryEncodesTheReflectedMethodAndOriginalArgumentArray() throws Exception {
        File file = original();
        try (ZipFile apk = new ZipFile(file); var rules = new FileInputStream(HostApkTestProfile.rulesFile(file))) {
            HostRule rule = HostRuleSet.parse(rules).getRules().stream()
                    .filter(r -> r.getId().equals("comment_request_factory")).findFirst().orElseThrow();
            assertEquals(FACTORY, rule.getClassDescriptor());
            Method create = method(dex(apk, 40), FACTORY, rule.getMethodName());
            assertEquals("toRequest", create.getName());
            assertEquals(List.of("Lcom/bytedance/retrofit2/ExpandCallback;", "[Ljava/lang/Object;"), create.getParameterTypes());
            assertEquals("(" + String.join("", create.getParameterTypes()) + ")" + create.getReturnType(),
                    rule.getMethodDescriptor());
            assertReference(create, FACTORY + "->relativeUrl:Ljava/lang/String;");
            assertReference(create, FACTORY + "->method:Ljava/lang/reflect/Method;");
            assertReference(create, "Lcom/bytedance/retrofit2/ParameterHandler;->apply("
                    + "Lcom/bytedance/retrofit2/RequestBuilder;Ljava/lang/Object;)V");
        }
    }

    @Test public void nativeCommentPublishersKeepDistinctRuntimeAnnotatedTextFields() throws Exception {
        try (ZipFile apk = new ZipFile(original())) {
            var dex = dex(apk, 21);
            checkPublish(dex, "LJII", "LJIIIIZZ", "/aweme/v1/comment/publish/", 3);
            checkPublish(dex, "LJIILL", "LJIJJLI", "/aweme/v1/comment/publish_evaluate/", 4);
        }
    }

    private static void checkPublish(DexBackedDexFile dex, String caller, String name, String path, int extras) {
        Method api = method(dex, COMMENT_API, name);
        assertReference(method(dex, PUBLISH, caller), api.toString());
        assertEquals(path, annotationValue(api.getAnnotations(), "Lretrofit2/http/POST;"));
        int text = -1, metadata = -1;
        for (int i = 0; i < api.getParameters().size(); i++) {
            var parameter = api.getParameters().get(i);
            String field = annotationValue(parameter.getAnnotations(), "Lretrofit2/http/Field;");
            if ("text".equals(field)) { assertEquals(-1, text); text = i; }
            if ("text_extra".equals(field)) { assertEquals(-1, metadata); metadata = i; }
        }
        assertEquals(1, text);
        assertEquals(extras, metadata);
        assertEquals("Ljava/lang/String;", api.getParameterTypes().get(text));
        assertEquals("Ljava/lang/String;", api.getParameterTypes().get(metadata));
    }

    private static String annotationValue(Set<? extends Annotation> annotations, String type) {
        for (Annotation annotation : annotations) {
            if (!type.equals(annotation.getType())) continue;
            assertEquals(AnnotationVisibility.RUNTIME, annotation.getVisibility());
            for (var field : annotation.getElements()) {
                if ("value".equals(field.getName())) return ((StringEncodedValue) field.getValue()).getValue();
            }
        }
        return null;
    }

    private static File original() throws Exception {
        String path = System.getenv("DOUAI_TEST_APK");
        assumeTrue(path != null);
        File apk = new File(path);
        assumeTrue(HostApkTestProfile.profile(apk) == HostAdaptation.PROFILE_417);
        return apk;
    }

    private static DexBackedDexFile dex(ZipFile apk, int index) throws Exception {
        try (var input = new BufferedInputStream(apk.getInputStream(apk.getEntry("classes" + index + ".dex")))) {
            return DexBackedDexFile.fromInputStream(Opcodes.getDefault(), input);
        }
    }

    private static Method method(DexBackedDexFile dex, String owner, String name) {
        for (ClassDef type : dex.getClasses()) {
            if (!owner.equals(type.getType())) continue;
            for (Method method : type.getMethods()) if (name.equals(method.getName())) return method;
        }
        throw new AssertionError(owner + "->" + name);
    }

    private static void assertReference(Method method, String target) {
        for (var instruction : method.getImplementation().getInstructions()) {
            if (instruction instanceof ReferenceInstruction ref && target.equals(ref.getReference().toString())) return;
        }
        fail(method.getName() + " no longer references " + target);
    }
}
