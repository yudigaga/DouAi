package com.douai.module.scan;

import com.android.tools.smali.dexlib2.Opcodes;
import com.android.tools.smali.dexlib2.dexbacked.DexBackedDexFile;
import com.android.tools.smali.dexlib2.iface.ClassDef;
import com.android.tools.smali.dexlib2.iface.Method;
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction;
import com.android.tools.smali.dexlib2.iface.reference.StringReference;
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef;
import org.junit.BeforeClass;
import org.junit.Test;

import java.io.BufferedInputStream;
import java.io.File;
import java.lang.reflect.Modifier;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipFile;

import static com.douai.module.scan.PlaybackReadingHostContractTest.field;
import static com.douai.module.scan.PlaybackReadingHostContractTest.encoded;
import static com.douai.module.scan.PlaybackReadingHostContractTest.method;
import static org.junit.Assert.*;
import static org.junit.Assume.assumeTrue;

/** 41.7's own conversation lookup and its coroutine and serialization contracts. */
public final class NativeDanmakuDetailsHostContractTest {
    private static final String STRING = "Ljava/lang/String;";
    private static final String OBJECT = "Ljava/lang/Object;";
    private static final String CONTINUATION = "Lkotlin/coroutines/Continuation;";
    private static final String INTRINSICS = "Lkotlin/coroutines/intrinsics/IntrinsicsKt__IntrinsicsKt;";
    private static final String JOB = "Lkotlinx/coroutines/Job;";
    private static final String COMPLETABLE = "Lkotlinx/coroutines/CompletableJob;";
    private static final Map<String, ClassDef> types = new HashMap<>();

    @BeforeClass public static void readHost() throws Exception {
        String path = System.getenv("DOUAI_TEST_APK");
        assumeTrue(path != null && !path.isBlank());
        File apk = new File(path);
        assumeTrue(HostApkTestProfile.profile(apk) == HostAdaptation.PROFILE_417);
        try (ZipFile zip = new ZipFile(apk)) {
            read(zip, 3, CONTINUATION);
            read(zip, 12, "LX/0Kkg;", "LX/0Ksm;", "LX/0Ksk;", "LX/0Ksh;");
            read(zip, 24, "Lcom/ss/android/ugc/aweme/socialnotice/utils/NoticeConstantsHelper;");
            read(zip, 26, "LX/0nuz;");
            read(zip, 27, INTRINSICS);
            read(zip, 39, COMPLETABLE);
            read(zip, 40, "Lkotlin/ResultKt;");
            read(zip, 46, "LX/1VVh;", "LX/1VVH;", "LX/1VN1;", "LX/1UnA;", "LX/1Vaw;",
                    "Lcom/ss/android/ugc/aweme/socialnotice/bean/BaseNotice;");
            read(zip, 50, JOB, "Lkotlinx/coroutines/JobKt;", "LX/1e9E;", "LX/1e9D;", "LX/1e9J;");
        }
    }

    private static void read(ZipFile zip, int dex, String... names) throws Exception {
        Set<String> missing = new HashSet<>(Set.of(names));
        try (var input = new BufferedInputStream(zip.getInputStream(zip.getEntry("classes" + dex + ".dex")))) {
            for (ClassDef type : DexBackedDexFile.fromInputStream(Opcodes.getDefault(), input).getClasses()) {
                if (missing.remove(type.getType())) types.put(type.getType(), ImmutableClassDef.of(type));
                if (missing.isEmpty()) break;
            }
        }
        assertTrue(missing.toString(), missing.isEmpty());
    }

    @Test public void conversationReadsBothIdsWithTheNativeBatchLookup() {
        assertTrue(Modifier.isStatic(field(types, "LX/0Kkg;", "LIZ", "LX/0Kkg;").getAccessFlags()));
        Method lookup = method(types, "LX/0Kkg;", "LIZJ", OBJECT, STRING, "Ljava/util/Collection;", CONTINUATION);
        assertFalse(Modifier.isStatic(lookup.getAccessFlags()));
        assertTrue(references(lookup).containsAll(Set.of("item_id", "danmaku_ids", "/aweme/v1/danmaku/mget_by_ids/")));
        Set<String> caller = references(method(types, "LX/1e9J;", "LIZIZ", OBJECT, CONTINUATION));
        assertTrue(caller.contains("LX/0Kkg;->LIZJ(" + STRING + "Ljava/util/Collection;" + CONTINUATION + ")" + OBJECT));
        assertTrue(caller.contains("LX/0Ksm;->LJFF:Ljava/util/List;"));
        assertTrue(caller.contains("LX/1e9E;->v:" + STRING));
    }

    @Test public void receivedDanmakuUseTheReadOnlyNoticeRequestWithBothTimeCursors() {
        String api = "LX/1Vaw;", integer = "Ljava/lang/Integer;";
        assertTrue(Modifier.isStatic(field(types, "LX/1UnA;", "b", api).getAccessFlags()));
        Method fetch = method(types, api, "fetchNotice", "Lcom/google/common/util/concurrent/ListenableFuture;",
                "J", "J", "I", "I", integer, "I", integer, integer, "I", STRING, STRING, STRING, "I",
                STRING, "I", STRING, "I", "I", STRING, "I", "I", integer, "I");
        String[] keys = {"max_time", "min_time", "count", "notice_group", "top_group", "is_mark_read"};
        for (int i = 0; i < keys.length; i++) {
            String expected = keys[i];
            assertTrue(expected, fetch.getParameters().get(i).getAnnotations().stream()
                    .filter(a -> "Lretrofit2/http/Query;".equals(a.getType()))
                    .flatMap(a -> a.getElements().stream())
                    .anyMatch(e -> e.getValue() instanceof com.android.tools.smali.dexlib2.iface.value.StringEncodedValue v
                            && expected.equals(v.getValue())));
        }
        Method groups = method(types, "Lcom/ss/android/ugc/aweme/socialnotice/utils/NoticeConstantsHelper;",
                "LIZIZ", "I", "I");
        assertTrue(containsNumber(groups, 520));
    }

    @Test public void receivedNoticesIdentifyBothSidesOfTheVideoConversation() {
        String notice = "Lcom/ss/android/ugc/aweme/socialnotice/bean/BaseNotice;";
        encoded(field(types, notice, "interactiveGeneralNoticeStruct", "LX/1VVh;"), "interactive_notice");
        encoded(field(types, notice, "awemeId", STRING), "aweme_id");
        encoded(field(types, notice, "diggNotice", "Lcom/ss/android/ugc/aweme/socialnotice/bean/DiggNotice;"), "digg");
        encoded(field(types, "LX/1VVh;", "B", "I"), "is_deleted");
        encoded(field(types, "LX/1VVh;", "g", "Ljava/util/List;"), "from_user");
        encoded(field(types, "LX/1VVh;", "G", "LX/1VVH;"), "danmaku_info");
        encoded(field(types, "LX/1VVh;", "r", STRING), "cell_schema");
        encoded(field(types, "LX/1VVh;", "s", STRING), "sub_content_schema");
        encoded(field(types, "LX/1VVh;", "t", STRING), "cover_schema");
        encoded(field(types, "LX/1VVH;", "a", STRING), "danmaku_id");
        encoded(field(types, "LX/1VVH;", "d", "I"), "status");
        encoded(field(types, "LX/0nuz;", "b", STRING), "danmaku_id");
        encoded(field(types, "LX/0nuz;", "g", STRING), "parent_danmaku_id");
        Method group = method(types, "LX/1VN1;", "LIZ", STRING, "I");
        assertTrue(references(group).containsAll(Set.of("danmaku", "danmaku_from_me")));
        assertTrue(containsNumber(group, 520));
    }

    private static boolean containsNumber(Method method, int value) {
        for (var ins : method.getImplementation().getInstructions()) {
            if (ins instanceof com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction literal
                    && literal.getNarrowLiteral() == value) return true;
        }
        return false;
    }

    @Test public void runtimeCanCompleteOrCancelAnIndependentHostJob() {
        method(types, CONTINUATION, "getContext", "Lkotlin/coroutines/CoroutineContext;");
        method(types, CONTINUATION, "resumeWith", "V", OBJECT);
        method(types, INTRINSICS, "getCOROUTINE_SUSPENDED", OBJECT);
        method(types, "Lkotlin/ResultKt;", "throwOnFailure", "V", OBJECT);
        method(types, "Lkotlinx/coroutines/JobKt;", "Job", COMPLETABLE, JOB);
        method(types, COMPLETABLE, "complete", "Z");
        method(types, JOB, "cancel", "V", "Ljava/util/concurrent/CancellationException;");
    }

    @Test public void nativeStatusAndDanmakuFieldsMatchTheSerializers() {
        assertEquals("LX/0Ksk;", types.get("LX/0Ksm;").getSuperclass());
        field(types, "LX/0Ksk;", "LIZIZ", "I");
        field(types, "LX/0Ksk;", "LIZJ", "I");
        field(types, "LX/0Ksm;", "LJFF", "Ljava/util/List;");
        assertTrue(references(method(types, "LX/0Ksh;", "<clinit>", "V"))
                .containsAll(Set.of("status_code", "error_code", "danmakus")));
        assertTrue(references(method(types, "LX/1e9D;", "<clinit>", "V"))
                .containsAll(Set.of("danmaku_id", "item_id", "user_id", "offset_time", "text", "status", "is_ad")));
        for (String name : Set.of("v", "z", "A", "C")) field(types, "LX/1e9E;", name, STRING);
        field(types, "LX/1e9E;", "B", "J");
        field(types, "LX/1e9E;", "D", "I");
        field(types, "LX/1e9E;", "N", "Z");
    }

    private static Set<String> references(Method method) {
        Set<String> result = new HashSet<>();
        for (var ins : method.getImplementation().getInstructions()) {
            if (ins instanceof ReferenceInstruction ref) {
                result.add(ref.getReference() instanceof StringReference string
                        ? string.getString() : ref.getReference().toString());
            }
        }
        return result;
    }
}
