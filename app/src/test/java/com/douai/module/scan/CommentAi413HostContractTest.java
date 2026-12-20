package com.douai.module.scan;

import com.android.tools.smali.dexlib2.Opcodes;
import com.android.tools.smali.dexlib2.dexbacked.DexBackedDexFile;
import com.android.tools.smali.dexlib2.iface.ClassDef;
import com.android.tools.smali.dexlib2.iface.Method;
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction;
import com.android.tools.smali.dexlib2.iface.instruction.Instruction;
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction;
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction;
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
import static org.junit.Assert.assertNotNull;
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
    private static final String ARCH =
            "Lcom/ss/android/ugc/aweme/c2page/common/newarchitecture/context/IC2ArchContext;";
    private static final String COMPOSER =
            "Lcom/ss/android/ugc/aweme/c2page/impl/newarchitecture/C2ComposerImpl;";
    private static final String SEARCH_COMPONENT =
            "Lcom/ss/android/ugc/aweme/c2page/impl/newarchitecture/ai/component/SearchAIComponent;";
    private static final String STATUS =
            "Lcom/ss/android/ugc/aweme/c2page/impl/newarchitecture/ai/component/AiQueryStatusComponent;";
    private static final String PANEL_STATUS =
            "Lcom/ss/android/ugc/aweme/c2recommend/commentai/component/CommentAiFragmentStatusControllerComponent;";
    private static final String PANEL_ADAPTER = "LX/0q2m;";
    private static final String QUERY_OBSERVER = "LY/AObjectS780S0100000_12;";
    private static final String SCENES = "LX/0O5N;";
    private static final String SCENE_LOOKUP = "LX/0Oti;";
    private static final String FRAGMENT = "Landroidx/fragment/app/Fragment;";
    private static final String FRAGMENT_ACTIVITY = "Landroidx/fragment/app/FragmentActivity;";
    private static final String AWEME = "Lcom/ss/android/ugc/aweme/feed/model/Aweme;";
    private static final String OBJECT = "Ljava/lang/Object;";
    private static final String CONTINUATION = "Lkotlin/coroutines/Continuation;";
    private static final String STRING = "Ljava/lang/String;";
    private static final Map<String, ClassDef> TYPES = new HashMap<>();

    @BeforeClass public static void readOriginal413() throws Exception {
        String path = System.getenv("DOUAI_TEST_APK");
        Assume.assumeNotNull(path);
        File apk = new File(path);
        Assume.assumeTrue(HostApkTestProfile.profile(apk) == HostAdaptation.PROFILE_413);
        Map<String, Set<String>> dexTypes = Map.of(
                "classes5.dex", Set.of(ENTRY, START, BODY, FINISH, MANAGER, SESSION, QUERY, EVENT,
                        "LX/0O8M;", "LX/0O6M;", SCENES, SCENE_LOOKUP, COMPOSER, STATUS, QUERY_OBSERVER),
                "classes12.dex", Set.of(TEXT_TYPE),
                "classes16.dex", Set.of(WRAPPER),
                "classes19.dex", Set.of(AWEME),
                "classes21.dex", Set.of(TEXT_RENDERER, PANEL_ADAPTER, PANEL_STATUS),
                "classes48.dex", Set.of(FRAGMENT));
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

    @Test public void originalAnalysisPageInflatesTheWrapperAndMountsItsChildInTheContentSlot() throws Exception {
        int rootId = 0x7f0a117c;
        int contentId = 0x7f0a117b;
        try (ZipFile apk = new ZipFile(System.getenv("DOUAI_TEST_APK"))) {
            var layout = LiquidGlassCommentsHostContractTest.layout(apk, "r/wo9.xml");
            assertEquals(Set.of(rootId, contentId), layout.keySet());
            assertEquals(new LiquidGlassCommentsHostContractTest.Node("FrameLayout", 0, 0), layout.get(rootId));
            assertEquals(new LiquidGlassCommentsHostContractTest.Node("FrameLayout", rootId, 0), layout.get(contentId));
        }

        Method inflate = method(WRAPPER, "onCreateView", "Landroid/view/View;",
                "Landroid/view/LayoutInflater;", "Landroid/view/ViewGroup;", "Landroid/os/Bundle;");
        assertLayoutIdArgument(inflate, 0x7f0d0494,
                "Lcom/GlobalProxyLancet;->H(ILandroid/view/LayoutInflater;Landroid/view/ViewGroup;Z)"
                        + "Landroid/view/View;", true);
        Method mount = method(WRAPPER, "ZJ", "Z");
        String manager = "Landroidx/fragment/app/FragmentManager;";
        String transaction = "Landroidx/fragment/app/FragmentTransaction;";
        assertReference(mount, FRAGMENT + "->getChildFragmentManager()" + manager);
        assertReference(mount, manager + "->beginTransaction()" + transaction);
        assertReference(mount, PANEL_ADAPTER + "->getFragment()" + FRAGMENT);
        assertLayoutIdArgument(mount, contentId, transaction + "->add(I" + FRAGMENT + STRING + ")" + transaction,
                false);
        assertReference(mount, transaction + "->commitNowAllowingStateLoss()V");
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

    @Test public void commentPanelDefaultRequestReachesTheVisibleAnalysisHook() {
        Method panelVisibility = method(PANEL_ADAPTER, "setUserVisibleHint", "V", "Z");
        assertReference(panelVisibility, FRAGMENT + "->setUserVisibleHint(Z)V");
        assertReference(panelVisibility, "LX/0q2t;->LIZ:LX/0q2t;");
        Method attachStatus = method(PANEL_STATUS, "LJJIFFI", "V", "Landroid/view/View;", "Landroid/os/Bundle;");
        assertReference(attachStatus, "LX/0q2t;");
        Method defaultRequest = method(PANEL_STATUS, "LJJIIZ", "V", "LX/0q2x;");
        assertString(defaultRequest, "comment_ai_analysis_first_default");
        assertReference(defaultRequest, "LX/0O5d;-><init>(Ljava/lang/String;Ljava/lang/String;Ljava/util/Map;"
                + "ZLX/0O6A;Ljava/lang/String;Ljava/lang/String;I)V");
        Method attachQuery = method(STATUS, "LJJIFFI", "V", "Landroid/view/View;", "Landroid/os/Bundle;");
        assertReference(attachQuery, "LX/0O5d;");
        assertReference(attachQuery, "LX/0O5h;");
        assertReference(attachQuery, QUERY_OBSERVER + "-><init>(Ljava/lang/Object;I)V");
        Method queryObserver = method(QUERY_OBSERVER, "invoke$3", OBJECT, QUERY_OBSERVER, OBJECT);
        assertReference(queryObserver, "LX/0O5d;->LIZIZ:" + STRING);
        assertReference(queryObserver, "LX/0O5h;->LIZIZ:" + STRING);
        assertReference(queryObserver, QUERY + "->LIZ:" + STRING);
        assertReference(queryObserver, SEARCH_COMPONENT + "->LJJIJL()" + MANAGER);
        assertReference(queryObserver, MANAGER + "->LIZIZ(" + QUERY + ")V");
    }

    @Test public void analysisRequestUsesTheCurrentComposerSceneWorkAndFragment() {
        assertField(MANAGER, "LIZIZ", ARCH);
        assertField(QUERY, "LIZ", STRING);
        assertString(method(SCENES, "<clinit>", "V"), "comment_ai_analysis");
        Method scene = method(SCENE_LOOKUP, "LIZ", STRING, ARCH);
        assertReference(scene, COMPOSER + "->d:" + SCENES);
        assertReference(scene, SCENES + "->LIZIZ()" + STRING);
        method(COMPOSER, "LIZJ", OBJECT, "Ljava/lang/Class;");
        method(COMPOSER, "LJIIL", FRAGMENT);
        method(AWEME, "getAid", STRING);
        method(FRAGMENT, "getActivity", FRAGMENT_ACTIVITY);
        method(FRAGMENT, "getView", "Landroid/view/View;");
        method(FRAGMENT, "isResumed", "Z");
        method(FRAGMENT, "getParentFragment", FRAGMENT);
        assertReference(method(PANEL_ADAPTER, "getFragment", FRAGMENT), COMPOSER + "->LJIIL()" + FRAGMENT);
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

    private static void assertField(String owner, String name, String type) {
        for (var field : TYPES.get(owner).getFields()) {
            if (name.equals(field.getName()) && type.equals(field.getType())) return;
        }
        fail("Missing field " + owner + "->" + name + ":" + type);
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

    private static void assertLayoutIdArgument(Method method, int id, String descriptor, boolean staticCall) {
        Instruction previous = null;
        assertNotNull(method.toString(), method.getImplementation());
        for (Instruction instruction : method.getImplementation().getInstructions()) {
            if (instruction instanceof ReferenceInstruction call && descriptor.equals(call.getReference().toString())
                    && instruction instanceof FiveRegisterInstruction args
                    && previous instanceof NarrowLiteralInstruction literal && literal.getNarrowLiteral() == id
                    && previous.getOpcode().name().startsWith("CONST")
                    && previous instanceof OneRegisterInstruction destination
                    && destination.getRegisterA() == (staticCall ? args.getRegisterC() : args.getRegisterD())) return;
            previous = instruction;
        }
        fail(method + " must pass " + Integer.toHexString(id) + " to " + descriptor);
    }
}
