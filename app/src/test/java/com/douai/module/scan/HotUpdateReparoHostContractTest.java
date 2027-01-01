package com.douai.module.scan;

import static com.douai.module.scan.CommentAiRecommendation417HostContractTest.contains;
import static com.douai.module.scan.CommentAiRecommendation417HostContractTest.read;
import static com.douai.module.scan.PlaybackReadingHostContractTest.field;
import static com.douai.module.scan.PlaybackReadingHostContractTest.method;
import static org.junit.Assert.*;
import static org.junit.Assume.assumeTrue;

import com.android.tools.smali.dexlib2.Opcode;
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction;
import com.douai.module.feature.HotUpdateHook;

import java.io.File;
import java.lang.reflect.Modifier;
import java.util.List;
import java.util.zip.ZipFile;
import org.junit.Test;

public final class HotUpdateReparoHostContractTest {
    private static final String INFO = "Lcom/bytedance/reparo/model/PatchFetchInfo;";
    private static final String STRING = "Ljava/lang/String;";
    private static final String LIST = "Ljava/util/List;";
    private static final String ARRAY = "Ljava/util/ArrayList;";

    private record Binding(int dex, String manager, String callback, String task) {}

    @Test public void newPatchSelectionFollowsRevocationsAndFeedsAnArrayListToTheDownloader() throws Exception {
        String path = System.getenv("DOUAI_TEST_APK");
        assumeTrue(path != null && new File(path).isFile());
        HostAdaptation.Profile profile = HostApkTestProfile.profile(new File(path));
        Binding host = switch (profile.versionName) {
            case "40.6.0" -> new Binding(53, "X.09qo", "LX/09qp;", "X.09qn");
            case "40.8.0" -> new Binding(54, "X.0B6P", "LX/0B6R;", "X.0B6O");
            case "41.0.0" -> new Binding(41, "X.1NLY", "LX/1NLa;", "X.1NM0");
            case "41.3.0" -> new Binding(52, "X.0C3k", "LX/0C3m;", "X.0C3j");
            case "41.7.0" -> new Binding(7, "X.0BNI", "LX/0BNM;", "X.0BNJ");
            default -> throw new AssertionError(profile.versionName);
        };
        assertEquals(host.manager(), HotUpdateHook.reparoManager(profile));
        assertEquals(host.task(), HotUpdateHook.reparoTask(profile));
        String manager = "L" + host.manager().replace('.', '/') + ";";
        String task = "L" + host.task().replace('.', '/') + ";";
        try (ZipFile apk = new ZipFile(path)) {
            var types = read(apk, host.dex(), manager, host.callback(), INFO, task);
            assertTrue(Modifier.isPublic(types.get(INFO).getAccessFlags()));
            for (String name : List.of("hostAppVersion", "patchName", "name", "patchId", "versionCode", "md5")) {
                String type = name.equals("patchId") || name.equals("versionCode") ? "I" : STRING;
                int access = field(types, INFO, name, type).getAccessFlags();
                assertTrue(name, Modifier.isPublic(access));
                assertFalse(name, Modifier.isStatic(access));
            }
            var revoke = method(types, manager, "LJI", "V", LIST);
            var candidates = method(types, manager, "LJ", LIST, LIST);
            assertTrue(Modifier.isStatic(revoke.getAccessFlags()));
            assertTrue(Modifier.isPublic(candidates.getAccessFlags()));
            assertFalse(Modifier.isStatic(candidates.getAccessFlags()));
            var checksum = method(types, INFO, "LIZLLL", STRING);
            contains(checksum, INFO + "->md5:" + STRING);
            contains(candidates, INFO, INFO + "->LIZJ()" + STRING, checksum.toString(), ARRAY + "->add(Ljava/lang/Object;)Z");
            var callback = method(types, host.callback(), "LIZIZ", "V", LIST);
            var order = List.of(revoke.toString(), candidates.toString(), ARRAY, ARRAY + "->iterator()Ljava/util/Iterator;",
                    INFO, task, "Ljava/util/concurrent/ScheduledExecutorService;->execute(Ljava/lang/Runnable;)V");
            int next = 0;
            for (var instruction : callback.getImplementation().getInstructions()) {
                if (!(instruction instanceof ReferenceInstruction ref)) continue;
                if (!order.get(next).equals(ref.getReference().toString())) continue;
                if (next == 2 || next == 4) assertEquals(Opcode.CHECK_CAST, instruction.getOpcode());
                if (next == 5) assertEquals(Opcode.NEW_INSTANCE, instruction.getOpcode());
                if (++next == order.size()) break;
            }
            assertEquals(order.subList(next, order.size()).toString(), order.size(), next);
            assertTrue(Modifier.isPublic(types.get(task).getAccessFlags()));
            assertTrue(types.get(task).getInterfaces().contains("Ljava/lang/Runnable;"));
            var queued = field(types, task, "a", INFO);
            var run = method(types, task, "run", "V");
            assertTrue(Modifier.isPublic(queued.getAccessFlags()));
            assertFalse(Modifier.isStatic(queued.getAccessFlags()));
            assertTrue(Modifier.isPublic(run.getAccessFlags()));
            assertFalse(Modifier.isStatic(run.getAccessFlags()));
            var download = method(types, task, "LIZ", "V");
            contains(run, download.toString());
            contains(download, queued.toString(), checksum.toString(), INFO + "->LJFF()" + STRING,
                    "Lokhttp3/Call;->execute()Lokhttp3/Response;");
        }
    }
}
