package com.douai.module.scan;

import com.android.tools.smali.dexlib2.Opcodes;
import com.android.tools.smali.dexlib2.dexbacked.DexBackedDexFile;
import com.android.tools.smali.dexlib2.iface.ClassDef;
import com.android.tools.smali.dexlib2.iface.Method;
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction;
import com.android.tools.smali.dexlib2.iface.reference.Reference;
import com.android.tools.smali.dexlib2.iface.reference.StringReference;
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef;

import org.junit.Assume;
import org.junit.BeforeClass;
import org.junit.Test;

import java.io.BufferedInputStream;
import java.io.File;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipFile;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public final class CommentAi413HostContractTest {
    private static final String ENTRY =
            "Lcom/ss/android/ugc/aweme/c2recommend/commentai/service/C2FeedCommentAiAnalysisService;";
    private static final String WRAPPER = "Lcom/ss/android/ugc/aweme/comment/aianalysis/AIAnalysisWrapperFragmentV2;";
    private static final String TEXT = "Lcom/ss/android/ugc/aweme/search/ai/specificbiz/container/card/quick/text/";
    private static final String TEXT_TYPE = TEXT + "SearchAiTextDataType;";
    private static final String TEXT_RENDERER = TEXT + "AiStreamTextCardFactory;";
    private static final String START = "LX/0O4r;";
    private static final String BODY = "LX/0O6V;";
    private static final String FINISH = "LX/0O6k;";
    private static final String MANAGER = "LX/0O6Z;";
    private static final String SESSION = "LX/0O6d;";
    private static final String QUERY = "LX/0O5f;";
    private static final String EVENT = "LX/0O6P;";
    private static final String CONTINUATION = "Lkotlin/coroutines/Continuation;";
    private static final String STRING = "Ljava/lang/String;";
    private static final Map<String, ClassDef> TYPES = new HashMap<>();

    @BeforeClass public static void readOriginal413() throws Exception {
        String path = System.getenv("DOUAI_TEST_APK");
        Assume.assumeNotNull(path);
        File apk = new File(path);
        Assume.assumeTrue(HostApkTestProfile.profile(apk) == HostAdaptation.PROFILE_413);
        Map<String, Set<String>> dexTypes = Map.of(
                "classes5.dex", Set.of(ENTRY, START, BODY, FINISH, MANAGER, SESSION, QUERY, EVENT, "LX/0O8M;", "LX/0O6M;"),
                "classes12.dex", Set.of(TEXT_TYPE),
                "classes16.dex", Set.of(WRAPPER),
                "classes21.dex", Set.of(TEXT_RENDERER));
        try (ZipFile archive = new ZipFile(apk)) {
            for (var dex : dexTypes.entrySet()) {
                Set<String> wanted = new HashSet<>(dex.getValue());
                try (var input = new BufferedInputStream(archive.getInputStream(archive.getEntry(dex.getKey())))) {
                    for (ClassDef type : DexBackedDexFile.fromInputStream(Opcodes.getDefault(), input).getClasses()) {
                        if (wanted.remove(type.getType())) TYPES.put(type.getType(), ImmutableClassDef.of(type));
                        if (wanted.isEmpty()) break;
                    }
                }
                assertTrue(dex.getKey() + " is missing " + wanted, wanted.isEmpty());
            }
        }
    }

    @Test public void originalEntryBuildsTheCommentAiComposerAndExposesItsLifecycle() {
        Method create = method(ENTRY, "LIZ", "LX/0q2m;", "Landroidx/fragment/app/Fragment;", STRING);
        assertReference(create, "LX/0O5N;->COMMENT_AI_ANALYSIS:LX/0O5N;");
        assertReference(create, "LX/0NqZ;->LIZ(LX/0O5N;Lkotlin/jvm/functions/Function3;)"
                + "Lcom/ss/android/ugc/aweme/c2page/common/newarchitecture/assemble/IC2Composer;");
        method(WRAPPER, "LLLJ", "V", "LX/0fjv;", "Z");
        method(WRAPPER, "I1", "V", "Landroidx/fragment/app/FragmentActivity;", STRING);
        method(WRAPPER, "setUserVisibleHint", "V", "Z");
        assertReference(method(WRAPPER, "onDestroyView", "V"),
                "Landroidx/viewpager/widget/ViewPager;->removeOnPageChangeListener"
                        + "(Landroidx/viewpager/widget/ViewPager$OnPageChangeListener;)V");
    }

    @Test public void originalRequestUsesACoroutineSessionAndInlinedStreamEventConstruction() {
        assertReference(method(MANAGER, "LIZIZ", "V", QUERY), MANAGER + "->LJIIIIZZ(" + QUERY + ")V");
        assertReference(method(MANAGER, "LJIIIIZZ", "V", QUERY), SESSION);
        assertReference(method(MANAGER, "LIZ", "V"), SESSION + "->LIZJ()V");
        assertReference(method(SESSION, "LIZ", "V", EVENT),
                "Lkotlinx/coroutines/channels/SendChannel;->trySend-JP2dKIU(Ljava/lang/Object;)Ljava/lang/Object;");
        method(SESSION, "LJFF", "Ljava/lang/Object;", CONTINUATION);

        for (String event : new String[]{START, BODY, FINISH}) {
            assertTrue(event, TYPES.get(event).getInterfaces().contains(EVENT));
            for (Method declared : TYPES.get(event).getMethods()) {
                assertFalse(event + " declares " + declared, "<init>".equals(declared.getName()));
            }
            method(event, "getConversationId", STRING);
            method(event, "LIZ", "I");
        }
        Method transport = method("LX/0O8M;", "invokeSuspend", "Ljava/lang/Object;", "Ljava/lang/Object;");
        assertReference(transport, BODY);
        assertReference(transport, FINISH);
        assertReference(transport, BODY + "->LIZJ:LX/0O6M;");
        assertReference(transport, BODY + "->LIZLLL:" + STRING);
        assertReference(transport, FINISH + "->LIZLLL:" + STRING);
        assertReference(transport, "Ljava/lang/Object;-><init>()V");
    }

    @Test public void originalRetainsTheTextCardAndDataTypeIds() {
        assertString(method(TEXT_TYPE, "getType", STRING), "999670");
        assertString(method(TEXT_RENDERER, "getCardType", STRING), "737614");
    }

    private static Method method(String owner, String name, String result, String... args) {
        for (Method method : TYPES.get(owner).getMethods()) {
            if (name.equals(method.getName()) && result.equals(method.getReturnType())
                    && method.getParameterTypes().equals(Arrays.asList(args))) return method;
        }
        throw new AssertionError("Missing method " + owner + name + Arrays.toString(args));
    }

    private static Iterable<Reference> references(Method method) {
        Set<Reference> found = new HashSet<>();
        for (var instruction : method.getImplementation().getInstructions()) {
            if (instruction instanceof ReferenceInstruction reference) found.add(reference.getReference());
        }
        return found;
    }

    private static void assertReference(Method method, String descriptor) {
        for (Reference value : references(method)) if (descriptor.equals(value.toString())) return;
        fail(method + " must reference " + descriptor);
    }

    private static void assertString(Method method, String text) {
        for (Reference value : references(method)) {
            if (value instanceof StringReference string && text.equals(string.getString())) return;
        }
        fail(method + " must contain " + text);
    }
}
