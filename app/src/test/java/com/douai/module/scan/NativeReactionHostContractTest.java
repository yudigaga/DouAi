package com.douai.module.scan;

import com.android.tools.smali.dexlib2.Opcodes;
import com.android.tools.smali.dexlib2.dexbacked.DexBackedDexFile;
import com.android.tools.smali.dexlib2.iface.ClassDef;
import com.android.tools.smali.dexlib2.iface.Method;
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction;
import org.junit.BeforeClass;
import org.junit.Test;

import java.io.BufferedInputStream;
import java.io.File;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipFile;

import static org.junit.Assert.*;
import static org.junit.Assume.assumeTrue;

/** Original 41.7 DEX contracts for the callbacks and their operation-specific fields. */
public final class NativeReactionHostContractTest {
    private static final String APP = "Lcom/ss/android/ugc/aweme/";
    private static final String AWEME = APP + "feed/model/Aweme;";
    private static final String VM = APP + "feed/quick/component/digg/DiggViewModel;";
    private static final String FEED = APP + "feed/quick/presenter/FeedDiggPresenter;";
    private static final String COMMENT = APP + "feed/quick/presenter/FeedCommentPresenter;";
    private static final String COLLECT_PRESENTER = APP + "collection/FeedCollectPresenterV2;";
    private static final String SHARE = APP + "feed/quick/presenter/FeedSharePresenter;";
    private static final String CLIENT = APP + "platform/collect/base/CollectClient;";
    private static final String DATA = APP + "platform/collect/imp/aweme/CollectDataAweme;";
    private static final String CLICK = "Lkotlin/jvm/internal/ALambdaS4715S0100000_45;";
    private static final String CONTINUATION = "Lkotlin/jvm/internal/ALambdaS10S2500000_45;";
    private static final String ERROR = "Lkotlin/jvm/internal/ARImplS4562S0100000_51;";
    private static final String FN = "Lkotlin/jvm/functions/Function2;";
    private static final String STRING = "Ljava/lang/String;";
    private static final String COLLECT = "LIZ(LX/1he4;Z" + STRING + "LX/1j0G;" + ERROR + ")Lkotlin/jvm/functions/Function0;";
    private static final Map<String, Set<String>> members = new HashMap<>();
    private static final Map<String, Set<String>> calls = new HashMap<>();

    @BeforeClass public static void scan() throws Exception {
        String path = System.getenv("DOUAI_TEST_APK");
        assumeTrue(path != null);
        File apk = new File(path);
        assumeTrue(HostApkTestProfile.profile(apk) == HostAdaptation.PROFILE_417);
        try (ZipFile zip = new ZipFile(apk)) {
            read(zip, 10, Set.of("Lcom/ss/ugc/aweme/LVideoBriefStruct;"));
            read(zip, 19, Set.of(APP + "feed/quick/presenter/FeedAsyncPresenter;"));
            read(zip, 21, Set.of("LX/0dvK;", COLLECT_PRESENTER, COMMENT, "LX/0dty;", "LX/0du3;",
                    "LX/0d6p;", "LX/0d6q;"));
            read(zip, 24, Set.of(AWEME));
            read(zip, 32, Set.of("LX/0z60;", "LX/0zyt;", "LX/0zO6;", "LX/0zVh;", DATA,
                    APP + "common/BasePresenter;", APP + "favorites/model/CollectsResponse;"));
            read(zip, 40, Set.of(APP + "base/api/BaseResponse;"));
            read(zip, 46, Set.of(VM, FEED, SHARE, "LX/1VPU;", "LX/1VfU;", CLICK, CONTINUATION,
                    "LX/1VQJ;", "LX/1VQM;", "LX/1VPx;", "LX/1VQI;",
                    "LX/1VQ0;", "LX/1VPw;", "LX/1VPR;", APP + "feed/quick/component/digg/icondigg/IconDiggPresenter;"));
            read(zip, 51, Set.of("LX/1gLS;"));
            read(zip, 52, Set.of(CLIENT, ERROR, "LX/1j0F;", "LX/1j0G;", "LY/ACListenerS212S0300000_51;"));
        }
    }

    private static void read(ZipFile zip, int number, Set<String> wanted) throws Exception {
        try (var input = new BufferedInputStream(zip.getInputStream(zip.getEntry("classes" + number + ".dex")))) {
            for (ClassDef type : DexBackedDexFile.fromInputStream(Opcodes.getDefault(), input).getClasses()) {
                String owner = type.getType();
                if (!wanted.contains(owner)) continue;
                Set<String> names = new HashSet<>();
                names.add(type.getSuperclass());
                for (var field : type.getFields()) names.add(field.getName() + ":" + field.getType());
                for (Method method : type.getMethods()) {
                    String name = method.getName() + "(" + String.join("", method.getParameterTypes()) + ")" + method.getReturnType();
                    names.add(name);
                    if (method.getImplementation() == null || !(owner.startsWith("LX/") || owner.equals(FEED)
                            || owner.equals(COMMENT) || owner.equals(COLLECT_PRESENTER) || owner.equals(SHARE)
                            || owner.equals(CONTINUATION) || owner.equals(VM))) continue;
                    Set<String> references = new HashSet<>();
                    for (var ins : method.getImplementation().getInstructions())
                        if (ins instanceof ReferenceInstruction ref) references.add(ref.getReference().toString());
                    calls.put(owner + "->" + name, references);
                }
                assertNull(members.put(owner, names));
            }
        }
        for (String owner : wanted) assertTrue(owner, members.containsKey(owner));
    }

    private static void require(String type, String... signatures) {
        for (String signature : signatures) assertTrue(type + "->" + signature, members.get(type).contains(signature));
    }

    @Test public void modelRequestsHaveSeparatePositiveAndNegativeCallbacks() {
        String fn0 = "Lkotlin/jvm/functions/Function0;";
        String gate = "XH(Landroid/app/Activity;" + AWEME + STRING + fn0 + fn0 + ")V";
        String like = "WH(Landroid/app/Activity;" + STRING + FN + ")V";
        String unlike = "eI(Landroidx/fragment/app/FragmentActivity;" + STRING + CLICK + ")V";
        require(VM, "b:" + AWEME, like, unlike, gate);
        for (String entry : Set.of(like, unlike))
            assertTrue(calls.get(VM + "->" + entry).contains(VM + "->" + gate));
        require(CONTINUATION, "$t:I", "l2:Ljava/lang/Object;", "l3:Ljava/lang/Object;", "l4:Ljava/lang/Object;",
                "s1:" + STRING, "invoke()Ljava/lang/Object;");
        assertTrue(calls.get(CONTINUATION + "->invoke()Ljava/lang/Object;").contains(
                "LX/1VPx;->LIZ(" + AWEME + "LX/1VQ0;" + STRING + "LX/1VQ1;)V"));
        require(CLICK, "$t:I", "l0:Ljava/lang/Object;");
        require("LX/1VQ0;", "DIGG:LX/1VQ0;", "UNDIGG:LX/1VQ0;");
        require("LX/1VPx;", "LIZ(" + AWEME + "LX/1VQ0;" + STRING + "LX/1VQ1;)V");
        require("LX/1VQI;", "onSuccess(Ljava/lang/Object;)V", "a:" + VM, "d:" + STRING, "e:" + FN,
                "f:" + AWEME, "g:Ljava/lang/Exception;");
        String yes = "LIZ(" + AWEME + "LX/1VQ0;)V";
        String no = "LIZIZ(" + AWEME + "LX/1VQ0;Ljava/lang/Exception;)V";
        for (String type : Set.of("LX/1VQJ;", "LX/1VQM;")) {
            require(type, yes, no, "LIZ:" + VM, "LIZLLL:" + STRING, "LJ:" + FN);
            assertTrue(calls.get(type + "->" + yes).contains("LX/1VQN;->LJI(" + AWEME + "LX/1VQ0;)V"));
        }
        assertTrue(calls.get("LX/1VPw;->l2(Landroidx/core/util/Pair;)V").contains("LX/1VQ1;->" + yes));
        assertTrue(calls.get("LX/1VPw;->W3(Ljava/lang/Exception;)V").contains("LX/1VQ1;->" + no));
    }

    @Test public void presenterDoubleTapUsesThePairCallback() {
        require(APP + "feed/quick/presenter/FeedAsyncPresenter;", "h:" + AWEME);
        String entry = "LJJJJZ(" + AWEME + STRING + ")V", send = "LJJJLL(I" + STRING + AWEME + ")V";
        require(APP + "common/BasePresenter;", "LJII()Z", "mView:LX/1VzE;");
        require("LX/0zVh;", "onSuccess()V", "onFailed(Ljava/lang/Exception;)V");
        require(FEED, "D:LX/0zVh;", "LJJJ(" + AWEME + ")V", entry, send, "l2(Landroidx/core/util/Pair;)V",
                "W3(Ljava/lang/Exception;)V", "onEventDoDiggUpdateCmdEvent(LX/0YBX;)V");
        assertTrue(calls.get("LX/1VPR;->run()V").contains(FEED + "->" + entry));
        assertTrue(calls.get(FEED + "->" + entry).contains(FEED + "->" + send));
    }

    @Test public void leftHandExpansionUsesSeparateParentBindings() {
        require("LX/0dty;", "LIZ()Z");
        assertTrue(calls.get("LX/0du3;->LIZ(Landroid/view/View;)V").contains("LX/0ZFz;->LIZJ()I"));
        Map<String, String> parents = Map.of(FEED, "LX/1VPU;", COMMENT, "LX/0d6p;",
                COLLECT_PRESENTER, "LX/0d6q;", SHARE, "LX/1VfU;");
        parents.forEach((presenter, binding) -> {
            String constructor = binding + "-><init>(ZLandroid/view/View;" + presenter + ")V";
            assertTrue(presenter, calls.entrySet().stream().anyMatch(e -> e.getKey().startsWith(presenter + "->")
                    && e.getValue().contains("LX/0dty;->LIZ()Z") && e.getValue().contains(constructor)));
            require(binding, "a:Z", "b:Landroid/view/View;", "run()V");
            Set<String> refs = calls.get(binding + "->run()V");
            assertTrue(binding, refs.contains("Landroid/view/View;->setClickable(Z)V"));
            assertTrue(binding, refs.contains("Landroid/view/View;->setLongClickable(Z)V"));
        });
    }

    @Test public void workCollectionKeepsOriginalIdentityAndSeparateCallbacks() {
        require("LY/ACListenerS212S0300000_51;", "onClick(Landroid/view/View;)V", "$t:I",
                "l0:Ljava/lang/Object;", "l2:Ljava/lang/Object;");
        require("LX/0dvK;", "LJIIIZ:" + AWEME);
        require("LX/0dvK;", "LX/1gLS;", "onBind()V", "rootView()Landroid/view/View;",
                "LJII()Lcom/airbnb/lottie/LottieAnimationView;");
        require("LX/1gLS;", "LJI:Ljava/lang/Boolean;", "LIZIZ(Z)V", "LIZJ(Z)V");
        assertTrue(calls.get("LX/1gLS;->LIZIZ(Z)V").contains("Ljava/lang/Boolean;->FALSE:Ljava/lang/Boolean;"));
        assertTrue(calls.get("LX/1gLS;->LIZJ(Z)V").contains("Ljava/lang/Boolean;->TRUE:Ljava/lang/Boolean;"));
        require(AWEME, "aid:" + STRING, "seriesHighlight:Lcom/ss/ugc/aweme/SeriesHighlight;",
                "lvideoBrief:Lcom/ss/ugc/aweme/LVideoBriefStruct;");
        require("Lcom/ss/ugc/aweme/LVideoBriefStruct;", "highLightInfo:Lcom/ss/ugc/aweme/LVideoHighLight;");
        require(CLIENT, "LJIIJ:LX/1he4;", "LJIILIIL:" + STRING);
        require(DATA, "id()" + STRING, "aweme:" + AWEME);
        require("LX/1j0F;", "LIZIZ(LX/1he4;" + STRING + "Z)V", "LIZLLL:" + FN);
        require("LX/1j0G;", "a:LX/1j0F;", "b:LX/1he4;");
        require(ERROR, "l0:Ljava/lang/Object;");
        require("LX/0zO6;", "LX/1j0F;", COLLECT);
        require("LX/0z60;", "accept(Ljava/lang/Object;)V", "d:Z", "b:" + FN);
        require("LX/0zyt;", "accept(Ljava/lang/Object;)V", "a:" + FN);
        require(APP + "favorites/model/CollectsResponse;", APP + "base/api/BaseResponse;");
        require(APP + "base/api/BaseResponse;", "status_code:I");
        Set<String> refs = calls.get("LX/0zO6;->" + COLLECT);
        assertTrue(refs.contains("LX/0z60;-><init>(LX/1j0G;ZZ)V"));
        assertTrue(refs.contains("LX/0zyt;-><init>(Z" + ERROR + ")V"));
    }
}
