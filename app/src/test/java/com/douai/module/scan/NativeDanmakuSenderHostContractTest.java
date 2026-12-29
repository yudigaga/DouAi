package com.douai.module.scan;

import com.android.tools.smali.dexlib2.Opcodes;
import com.android.tools.smali.dexlib2.dexbacked.DexBackedDexFile;
import com.android.tools.smali.dexlib2.iface.Annotation;
import com.android.tools.smali.dexlib2.iface.ClassDef;
import com.android.tools.smali.dexlib2.iface.Method;
import com.android.tools.smali.dexlib2.iface.value.StringEncodedValue;
import org.junit.Test;

import java.io.BufferedInputStream;
import java.io.File;
import java.lang.reflect.Modifier;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipFile;

import static com.douai.module.scan.PlaybackReadingHostContractTest.encoded;
import static com.douai.module.scan.PlaybackReadingHostContractTest.field;
import static com.douai.module.scan.PlaybackReadingHostContractTest.method;
import static org.junit.Assert.*;
import static org.junit.Assume.assumeTrue;

/** 41.7 Retrofit field order and response contracts for native video danmaku replies. */
public final class NativeDanmakuSenderHostContractTest {
    private static final String APP = "Lcom/ss/android/ugc/aweme/";
    private static final String WORK = APP + "feed/model/Aweme;";
    private static final String VIDEO = APP + "feed/model/Video;";
    private static final String CONTROL = "Lcom/ss/ugc/aweme/DanmakuControlStruct;";
    private static final String MODEL = APP + "feed/danmaku/model/";
    private static final String BASE = APP + "base/api/BaseResponse;";
    private static final String PERMISSION = MODEL + "DanmakuPrivilegeResp;";
    private static final String RECEIPT = MODEL + "SendDanmakuResp;";
    private static final String DAN_BASE = MODEL + "BaseDanmakuResp;";
    private static final String API = "LX/1Pba;";
    private static final String STRING = "Ljava/lang/String;";
    private static final String INTEGER = "Ljava/lang/Integer;";
    private static final String SINGLE = "Lio/reactivex/Single;";
    private static final String SCHEDULER = "Lio/reactivex/Scheduler;";
    private static final String CALLBACK = "Lio/reactivex/functions/Consumer;";
    private static final String DISPOSABLE = "Lio/reactivex/disposables/Disposable;";

    @Test public void nativeTextReplyUsesParentDanmakuAndReturnsANewDanmakuId() throws Exception {
        String path = System.getenv("DOUAI_TEST_APK");
        assumeTrue(path != null && HostApkTestProfile.profile(new File(path)) == HostAdaptation.PROFILE_417);
        try (ZipFile zip = new ZipFile(path)) {
            Map<String, ClassDef> types = read(zip, 10, VIDEO, "LX/0I2o;");
            field(types, VIDEO, "x", "I");
            assertTrue(Modifier.isStatic(method(types, "LX/0I2o;", "LIZ", "LX/0zy0;", WORK).getAccessFlags()));

            types = read(zip, 24, WORK, CONTROL, PERMISSION);
            method(types, WORK, "getAid", STRING);
            method(types, WORK, "getAuthorUid", STRING);
            method(types, WORK, "getAd", "Z");
            method(types, WORK, "getVideo", VIDEO);
            field(types, WORK, "danmakuControl", CONTROL);
            field(types, CONTROL, "enableDanmaku", "Z");
            field(types, CONTROL, "isPostDenied", "Z");
            assertEquals(BASE, types.get(PERMISSION).getSuperclass());
            encoded(field(types, PERMISSION, "isDenied", "Z"), "is_denied");

            types = read(zip, 40, BASE);
            field(types, BASE, "status_code", "I");
            field(types, BASE, "error_code", "I");
            types = read(zip, 43, API, "LX/1Pyd;", DAN_BASE);
            assertEquals(BASE, types.get(DAN_BASE).getSuperclass());
            assertTrue(Modifier.isStatic(method(types, "LX/1Pyd;", "LIZ", API).getAccessFlags()));
            Method check = method(types, API, "getDanmakuPrivilege", SINGLE, STRING, STRING, STRING);
            assertEquals("/aweme/v1/danmaku/privilege/check_post/", wire(check.getAnnotations(), "GET"));
            fields(check, "Query", "aweme_id", "highlight_item_id", "highlight_auth_token");
            Method send = method(types, API, "LJFF", SINGLE, STRING, "J", "J", "Ljava/lang/CharSequence;",
                    STRING, INTEGER, INTEGER, INTEGER, STRING, STRING, "I", "Z", STRING, STRING, "I",
                    STRING, "J", "J", STRING, STRING);
            assertEquals("/aweme/v1/danmaku/post_v2/", wire(send.getAnnotations(), "POST"));
            fields(send, "Field", "item_id", "input_offset_time", "offset_time", "text", "user_id",
                    "bonus_scene_id", "pendant_id", "pendant_material_id", "enter_from", "previous_page",
                    "ad_type", "author_danmaku", "highlight_item_id", "highlight_auth_token", "highlight_type",
                    "parent_danmaku_id", "time_from_video_to_cmt", "time_from_input_to_send", "paste_edit_method",
                    "text_extra");

            types = read(zip, 44, "Lio/reactivex/schedulers/Schedulers;");
            assertTrue(Modifier.isStatic(method(types, "Lio/reactivex/schedulers/Schedulers;", "io", SCHEDULER).getAccessFlags()));
            method(read(zip, 47, CALLBACK), CALLBACK, "accept", "V", "Ljava/lang/Object;");
            types = read(zip, 50, RECEIPT);
            assertEquals(DAN_BASE, types.get(RECEIPT).getSuperclass());
            encoded(field(types, RECEIPT, "danmaKuId", STRING), "danmaku_id");
            types = read(zip, 52, SINGLE);
            method(types, SINGLE, "subscribeOn", SINGLE, SCHEDULER);
            method(types, SINGLE, "subscribe", DISPOSABLE, CALLBACK, CALLBACK);
            method(read(zip, 53, DISPOSABLE), DISPOSABLE, "dispose", "V");
        }
    }

    private static Map<String, ClassDef> read(ZipFile zip, int number, String... names) throws Exception {
        Set<String> wanted = Set.of(names);
        Map<String, ClassDef> found = new HashMap<>();
        try (var input = new BufferedInputStream(zip.getInputStream(zip.getEntry("classes" + number + ".dex")))) {
            for (ClassDef type : DexBackedDexFile.fromInputStream(Opcodes.getDefault(), input).getClasses()) {
                if (wanted.contains(type.getType())) found.put(type.getType(), type);
                if (found.size() == wanted.size()) break;
            }
        }
        assertEquals(wanted, found.keySet());
        return found;
    }

    private static void fields(Method method, String kind, String... expected) {
        assertEquals(expected.length, method.getParameters().size());
        for (int i = 0; i < expected.length; i++)
            assertEquals(expected[i], wire(method.getParameters().get(i).getAnnotations(), kind));
    }

    private static String wire(Set<? extends Annotation> annotations, String name) {
        for (Annotation annotation : annotations) {
            if (!annotation.getType().equals("Lretrofit2/http/" + name + ";")) continue;
            for (var entry : annotation.getElements())
                if (entry.getName().equals("value") && entry.getValue() instanceof StringEncodedValue s) return s.getValue();
        }
        throw new AssertionError("Missing Retrofit annotation " + name);
    }
}
