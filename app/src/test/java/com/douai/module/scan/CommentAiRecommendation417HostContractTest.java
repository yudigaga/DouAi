package com.douai.module.scan;

import static com.douai.module.scan.PlaybackReadingHostContractTest.field;
import static com.douai.module.scan.PlaybackReadingHostContractTest.method;
import static org.junit.Assert.*;
import static org.junit.Assume.assumeTrue;

import com.android.tools.smali.dexlib2.Opcodes;
import com.android.tools.smali.dexlib2.dexbacked.DexBackedDexFile;
import com.android.tools.smali.dexlib2.iface.ClassDef;
import com.android.tools.smali.dexlib2.iface.Method;
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction;
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction;
import java.io.BufferedInputStream;
import java.io.File;
import java.lang.reflect.Modifier;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipFile;
import org.junit.Test;

/** Native 41.7 query rows, related videos and scroll ownership. */
public final class CommentAiRecommendation417HostContractTest {
    private static final String APP = "Lcom/ss/android/ugc/aweme/";
    private static final String C2 = APP + "c2page/impl/newarchitecture/";
    private static final String COMPOSER = C2 + "C2ComposerImpl;";
    private static final String MODEL = APP + "c2page/common/newarchitecture/model/C2ArchModel;";
    private static final String ROW = C2 + "ai/model/C2QueryEndModel;";
    private static final String CARD = C2 + "ai/card/C2ArchEndQueryCard;";
    private static final String SEARCH = C2 + "ai/component/SearchAIComponent;";
    private static final String FEED = APP + "o/c2feed/core/C2Feed;";
    private static final String RECYCLER = "Landroidx/recyclerview/widget/RecyclerView;";
    private static final String REFRESH = "Lcom/scwang/smartrefresh/layout/SmartRefreshLayout;";
    private static final String NATIVE_REFRESH = APP + "o/c2feed/core/ui/C2MainHandlerSmartRefreshLayout;";
    private static final String STRING = "Ljava/lang/String;", OBJECT = "Ljava/lang/Object;";
    private static final String LIST = "Ljava/util/List;", MAP = "Ljava/util/Map;";
    private static final String WORK = APP + "feed/model/Aweme;";
    private static final String MANAGER = "LX/0hnD;", ROUND = "LX/0hn8;", PARAM = "LX/0hmv;";
    private static final String BRIDGE = "LX/0hno;";

    @Test public void endRowsBindTheNativeTextViewAndDispatchAQuestion() throws Exception {
        String path = System.getenv("DOUAI_TEST_APK");
        assumeTrue(path != null && HostApkTestProfile.profile(new File(path)) == HostAdaptation.PROFILE_417);
        try (ZipFile zip = new ZipFile(path)) {
            String related = "LX/0hm2;", bus = "LX/0hlv;", callback = "Lkotlin/coroutines/jvm/internal/ASLambdaS1699S0200000_22;";
            Map<String, ClassDef> types = read(zip, 23, ROW, CARD, "LX/0i6K;", "LX/0hlr;", MODEL,
                    MANAGER, PARAM, bus, related, callback, C2 + "ai/component/AiQueryStatusComponent;",
                    "LY/AObjectS347S0000000_22;", "LY/AObjectS821S0100000_22;");
            Method factory = method(types, "LX/0hlr;", "LIZIZ", MODEL, STRING);
            assertTrue(Modifier.isStatic(factory.getAccessFlags()));
            contains(factory, ROW + "->query:" + STRING, "LX/0i6X;->B:LX/0i6X;");
            field(types, MODEL, "rawData", OBJECT);
            contains(method(types, CARD, "LJJJJZ", "V", OBJECT), 0x7f0ac81a, ROW + "->LIZ()" + STRING);
            contains(method(types, CARD, "LJIJJLI", "LX/0hyV;", "Landroid/content/Context;", "Landroid/view/ViewGroup;"),
                    0x7f0d11dd);
            method(types, "LX/0i6K;", "LJIJI", "Landroid/view/View;", "I");
            containsInClass(types.get("LY/AObjectS347S0000000_22;"), CARD, ROW);
            assertTrue(Modifier.isStatic(method(types, bus, "LIZ", "V", "LX/0hlx;", "LX/1hQZ;").getAccessFlags()));
            assertTrue(types.get(related).getInterfaces().contains("LX/1hQZ;"));
            method(types, related, "<init>", "V", STRING, STRING, MAP, "Z", "LX/178v;", STRING, STRING, MAP, "I");
            contains(method(types, callback, "invokeSuspend", OBJECT, OBJECT), "comment_ai_analysis_rs", 124,
                    bus + "->LIZ(LX/0hlx;LX/1hQZ;)V", ROUND + "->B:I", ROUND + "->C:I",
                    LIST + "->subList(II)" + LIST,
                    APP + "c2page/common/context/IC2DataContext;->LJJIJIIJIL(" + LIST + ")Z");
            containsInClass(types.get(C2 + "ai/component/AiQueryStatusComponent;"), related, "LX/0hm3;");
            containsInClass(types.get("LY/AObjectS821S0100000_22;"),
                    related + "->v:" + STRING, "LX/0hm3;->v:" + STRING);
            method(types, PARAM, "<init>", "V", STRING, STRING, "Z", STRING, MAP,
                    "LX/178v;", "Z", "Z", LIST, STRING, MAP);
            contains(method(types, MANAGER, "LIZJ", "V", PARAM), MANAGER + "->LJIIJJI(" + PARAM + "Z)V");
            containsInClass(types.get("LY/AObjectS821S0100000_22;"),
                    MANAGER + "->LIZJ(" + PARAM + ")V", SEARCH + "->LJJIJIIJIL()" + MANAGER);
            String params = "Landroidx/constraintlayout/widget/ConstraintLayout$LayoutParams;";
            types = read(zip, 52, params);
            method(types, params, "<init>", "V", "I", "I");
            for (String anchor : new String[]{"startToStart", "endToEnd", "topToTop", "bottomToBottom"})
                assertTrue(Modifier.isPublic(field(types, params, anchor, "I").getAccessFlags()));
        }
    }

    @Test public void videoModelsUseTheSameDecorationAndAppendCallsAsTheC2Feed() throws Exception {
        String path = System.getenv("DOUAI_TEST_APK");
        assumeTrue(path != null && HostApkTestProfile.profile(new File(path)) == HostAdaptation.PROFILE_417);
        try (ZipFile zip = new ZipFile(path)) {
            String data = APP + "c2page/common/context/IC2DataContext;";
            String placeholder = APP + "c2recommend/commentai/component/CommentAiPlaceHolderComponent;";
            Map<String, ClassDef> types = read(zip, 23, COMPOSER, MODEL, data, MANAGER, "LX/0hmN;", "LX/0hm5;",
                    ROUND, "LX/0hj1;", "LX/0hye;", "LX/0hls;", "LX/0hmq;", BRIDGE, "LY/AObjectS821S0100000_22;",
                    placeholder, "LX/0hn6;", "LX/0i42;");
            field(types, MANAGER, "LIZ", "LX/0hmN;");
            field(types, MANAGER, "LIZIZ", APP + "c2page/common/newarchitecture/context/IC2ArchContext;");
            field(types, "LX/0hmN;", "LIZIZ", "LX/0hm5;");
            field(types, "LX/0hm5;", "A", ROUND);
            field(types, ROUND, "v", STRING);
            field(types, ROUND, "z", "I");
            field(types, ROUND, "E", STRING);
            field(types, ROUND, "G", "Z");
            contains(method(types, ROUND, "toString", STRING), ROUND + "->B:I", ROUND + "->C:I");
            method(types, COMPOSER, "LIZLLL", OBJECT, "Ljava/lang/Class;");
            method(types, COMPOSER, "LJIIIIZZ", data);
            method(types, MODEL, "LIZIZ", OBJECT, STRING);
            contains(method(types, placeholder, "LJJIII", "V"), "first_blank_card", MODEL + "->LJIJJLI(" + OBJECT + STRING + ")V");
            containsInClass(types.get("LX/0hn6;"), ROUND + "->G:Z", "LX/0hn6;->LJI(LX/0hrf;" + ROUND + ")Lkotlin/Unit;");
            containsInClass(types.get("LX/0hn6;"), ROUND + "->E:" + STRING, "search_id");
            contains(method(types, "LX/0i42;", "LIZ", "Z", "I", LIST), "LX/0i43;->BeforeAdd:LX/0i43;");
            assertTrue(types.get(data).getInterfaces().contains(LIST));
            method(types, COMPOSER, "LJFF", "LX/0hj1;");
            method(types, "LX/0hj1;", "LLIZLLLIL", "I");
            assertTrue(Modifier.isStatic(method(types, "LX/0hls;", "LIZ", "V", WORK, ROUND, STRING, "J", "I", "I", MAP).getAccessFlags()));
            assertTrue(Modifier.isStatic(method(types, "LX/0hye;", "LIZIZ", LIST, "Ljava/util/Collection;").getAccessFlags()));
            contains(method(types, "LX/0hmq;", "LIZ", OBJECT, "LX/0hgJ;", "LX/0hj0;", "Lkotlin/coroutines/Continuation;"),
                    ROUND + "->G:Z", ROUND + "->E:" + STRING, "LX/0hj1;->LLIZLLLIL()I",
                    "LX/0hls;->LIZ(" + WORK + ROUND + STRING + "JII" + MAP + ")V");
            containsInClass(types.get("LY/AObjectS821S0100000_22;"), "LX/0hye;->LIZIZ(Ljava/util/Collection;)" + LIST,
                    COMPOSER + "->LJIIIIZZ()" + data, BRIDGE + "->LJIIJJI()V");
            field(read(zip, 24, WORK), WORK, "aid", STRING);
        }
    }

    @Test public void pagingIsScopedToTheManagerOwnedRecyclerAndItsLoadMoreCallback() throws Exception {
        String path = System.getenv("DOUAI_TEST_APK");
        assumeTrue(path != null && HostApkTestProfile.profile(new File(path)) == HostAdaptation.PROFILE_417);
        try (ZipFile zip = new ZipFile(path)) {
            Map<String, ClassDef> types = read(zip, 23, COMPOSER, MANAGER, SEARCH, FEED, NATIVE_REFRESH,
                    "LX/0hoA;", "LX/0hzt;", BRIDGE);
            method(types, MANAGER, "LJI", SEARCH);
            field(types, COMPOSER, "o", "LX/0hoA;");
            field(types, "LX/0hoA;", "LIZ", "LX/0uyr;");
            assertTrue(types.get(BRIDGE).getInterfaces().contains("LX/0uyr;"));
            field(types, BRIDGE, "LIZ", FEED);
            method(types, BRIDGE, "LJIIJJI", "V");
            contains(method(types, SEARCH, "LJJIJIIJI", RECYCLER), BRIDGE + "->LJI()" + RECYCLER);
            contains(method(types, BRIDGE, "LJI", RECYCLER), FEED + "->f:" + RECYCLER);
            field(types, FEED, "g", NATIVE_REFRESH);
            assertEquals(REFRESH, types.get(NATIVE_REFRESH).getSuperclass());
            contains(method(types, "LX/0hzt;", "Sp", "V"), "LX/0hzt;->a:" + FEED, FEED + "->v:Z", "LX/0i03;->LJII()V");
            types = read(zip, 43, RECYCLER);
            contains(method(types, RECYCLER, "setScrollState", "V", "I"), RECYCLER + "->dispatchOnScrollStateChanged(I)V");
            method(types, RECYCLER, "dispatchOnScrollStateChanged", "V", "I");
            method(types, RECYCLER, "dispatchOnScrolled", "V", "I", "I");
            method(types, RECYCLER, "onTouchEvent", "Z", "Landroid/view/MotionEvent;");
            for (String attribute : new String[]{"Range", "Offset", "Extent"})
                method(types, RECYCLER, "computeVerticalScroll" + attribute, "I");
            contains(method(read(zip, 52, REFRESH), REFRESH, "setEnableLoadMore",
                    "Lcom/scwang/smartrefresh/layout/api/RefreshLayout;", "Z"), REFRESH + "->C:Z", REFRESH + "->V:Z");
        }
    }

    static Map<String,ClassDef> read(ZipFile zip, int n, String... names) throws Exception {
        Set<String> wanted = Set.of(names);
        Map<String, ClassDef> result = new HashMap<>();
        try (var stream = new BufferedInputStream(zip.getInputStream(zip.getEntry("classes" + n + ".dex")))) {
            for (ClassDef type : DexBackedDexFile.fromInputStream(Opcodes.getDefault(), stream).getClasses()) {
                if (wanted.contains(type.getType())) result.put(type.getType(), type);
            }
        }
        assertEquals(wanted, result.keySet());
        return result;
    }

    static void containsInClass(ClassDef owner, String... expected) {
        for (Method m : owner.getMethods()) {
            if (m.getImplementation() != null && references(m).containsAll(java.util.List.of(expected))) return;
        }
        fail(owner.getType() + " does not make the expected calls together");
    }

    static void contains(Method method, Object... expected) {
        Set<Object> refs = references(method);
        for (Object reference : expected) assertTrue(method + " missing " + reference, refs.contains(reference));
    }

    private static Set<Object> references(Method method) {
        Set<Object> refs = new HashSet<>();
        for (var instruction : method.getImplementation().getInstructions()) {
            if (instruction instanceof NarrowLiteralInstruction n) refs.add(n.getNarrowLiteral());
            if (instruction instanceof ReferenceInstruction r) refs.add(r.getReference().toString());
        }
        return refs;
    }
}
