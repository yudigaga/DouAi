package com.douai.module.scan;

import static com.douai.module.scan.CommentAiRecommendation417HostContractTest.contains;
import static com.douai.module.scan.CommentAiRecommendation417HostContractTest.read;
import static com.douai.module.scan.PlaybackReadingHostContractTest.field;
import static com.douai.module.scan.PlaybackReadingHostContractTest.method;
import static org.junit.Assert.*;
import static org.junit.Assume.assumeTrue;

import com.android.tools.smali.dexlib2.Opcode;
import com.android.tools.smali.dexlib2.iface.Method;
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction;
import com.android.tools.smali.dexlib2.iface.instruction.Instruction;
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction;
import com.android.tools.smali.dexlib2.iface.instruction.OffsetInstruction;
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction;
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction;
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction;
import com.douai.module.feature.HotUpdateHook;

import java.io.File;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipFile;
import org.junit.Test;

public final class HotUpdateResourceHostContractTest {
    private static final String HOME = "Lcom/ss/android/ugc/aweme/homepage/";
    private static final String INTERCEPTOR = HOME + "api/HomeDataRequestInterceptor;";
    private static final String SERVICE = HOME + "tab/data/service/HomeDataServiceImpl;";
    private static final String STR = "Ljava/lang/String;";
    private static final String ATOMIC = "Ljava/util/concurrent/atomic/AtomicBoolean;";
    private static final String COROUTINE = "Lkotlin/coroutines/jvm/internal/ASLambdaS";
    private static final String ADD = "Ljava/util/ArrayList;->add(Ljava/lang/Object;)Z";
    private static final String CONTINUATION = "Lkotlin/coroutines/Continuation;";
    private static final String OBJECT = "Ljava/lang/Object;";

    private record Gecko(int dex, String flow, String resource, String reason, String request, String deferred) {}
    private record Download(String queue, String worker, String error, String callbacks, String retry) {}
    private record Home(int dex, String gate, String fetch, String param) {}

    @Test public void geckoRefreshesBlockReasonBeforeEnqueuingResourceUpdates() throws Exception {
        String path = System.getenv("DOUAI_TEST_APK");
        assumeTrue(path != null && new File(path).isFile());
        HostAdaptation.Profile profile = HostApkTestProfile.profile(new File(path));
        Gecko host = switch (profile.versionName) {
            case "40.6.0" -> new Gecko(36, "1A4y", "1A5A", "1A5t", "LJ", "LX/19kZ;");
            case "40.8.0" -> new Gecko(37, "1EWa", "1EX5", "1EXc", "LJ", COROUTINE + "75S0200100_41;");
            case "41.0.0" -> new Gecko(32, "160H", "160t", "161d", "LJFF", COROUTINE + "88S0200100_37;");
            case "41.3.0" -> new Gecko(29, "154V", "154Q", "1551", "LJFF", COROUTINE + "93S0200100_34;");
            case "41.7.0" -> new Gecko(40, "1HQC", "1HPv", "1HQp", "LJFF", COROUTINE + "100S0200100_39;");
            default -> throw new AssertionError(profile.versionName);
        };
        assertArrayEquals(new String[]{"X." + host.flow(), "X." + host.resource(), "X." + host.reason()},
                HotUpdateHook.geckoClasses(profile));
        Download download = switch (profile.versionName) {
            case "40.6.0" -> new Download("0FWc", "1A59", "1A5P", "1A5U", "1A6J");
            case "40.8.0" -> new Download("1EXL", "1EX4", "1EXD", "1EWH", "1EWw");
            case "41.0.0" -> new Download("161S", "160s", "161G", "15yh", "160P");
            case "41.3.0" -> new Download("15wx", "153X", "153G", "153i", "151r");
            case "41.7.0" -> new Download("1HPr", "1HPb", "1HPa", "1HLm", "1HNd");
            default -> throw new AssertionError(profile.versionName);
        };
        assertArrayEquals(new String[]{"X." + download.worker(), "X." + download.error()},
                HotUpdateHook.geckoWorker(profile));
        String flow = "LX/" + host.flow() + ";";
        String model = "LX/" + host.resource() + ";";
        String reason = "LX/" + host.reason() + ";";
        String queue = "LX/" + download.queue() + ";";
        String worker = "LX/" + download.worker() + ";";
        String error = "LX/" + download.error() + ";";
        try (ZipFile apk = new ZipFile(path)) {
            var types = read(apk, host.dex(), flow, model, reason, host.deferred(), worker, error);
            types.putAll(read(apk, profile == HostAdaptation.PROFILE_406 ? 3 : host.dex(), queue));
            for (String type : List.of(flow, model, reason, worker, error)) {
                assertTrue(type, Modifier.isPublic(types.get(type).getAccessFlags()));
            }
            var block = field(types, model, "blockType", reason);
            for (var f : List.of(block, field(types, model, "LIZ", STR), field(types, model, "LIZIZ", STR),
                    field(types, model, "localVersion", "J"))) {
                assertTrue(f.toString(), Modifier.isPublic(f.getAccessFlags()));
                assertFalse(f.toString(), Modifier.isStatic(f.getAccessFlags()));
            }
            assertFalse(Modifier.isFinal(block.getAccessFlags()));
            var requestBlock = field(types, reason, "REQUEST_BLOCK", reason);
            assertTrue(Modifier.isPublic(requestBlock.getAccessFlags()));
            assertTrue(Modifier.isStatic(requestBlock.getAccessFlags()));
            var version = method(types, model, "LJIJJ", "J");
            var lookup = instructions(version);
            String metaVersion = "Lcom/bytedance/iesgurd/meta/PrepareMetaPackage;->"
                    + (profile == HostAdaptation.PROFILE_417 ? "v" : "LIZ") + ":J";
            assertTrue(indexOf(lookup, metaVersion) < indexOf(lookup, model + "->version:J"));
            var refresh = method(types, model, "LJJJJ", "V");
            var select = method(types, flow, "LIZ", "V", model);
            for (Method member : List.of(version, refresh, select)) {
                assertTrue(member.toString(), Modifier.isPublic(member.getAccessFlags()));
                assertFalse(member.toString(), Modifier.isStatic(member.getAccessFlags()));
            }
            var initial = refresh.getImplementation().getInstructions().iterator();
            var zero = initial.next();
            var reset = initial.next();
            assertEquals(Opcode.CONST_4, zero.getOpcode());
            assertEquals(0, ((NarrowLiteralInstruction) zero).getNarrowLiteral());
            assertEquals(Opcode.IPUT_OBJECT, reset.getOpcode());
            assertEquals(((OneRegisterInstruction) zero).getRegisterA(), ((TwoRegisterInstruction) reset).getRegisterA());
            assertEquals(block.toString(), reference(reset));
            contains(refresh, reason + "->LAZY_UPDATE:" + reason, reason + "->LOW_STORAGE:" + reason);

            var getter = method(types, model, "LIZIZ", reason);
            contains(getter, block.toString());
            List<Instruction> body = instructions(select);
            int check = indexOf(body, refresh.toString());
            assertEquals(getter.toString(), reference(body.get(check + 1)));
            assertEquals(Opcode.MOVE_RESULT_OBJECT, body.get(check + 2).getOpcode());
            int skip = branchTarget(body, check + 3, Opcode.IF_NEZ);
            int enqueue = indexOf(body, ADD);
            assertTrue(check + 3 < enqueue && enqueue < skip);
            assertEquals(Opcode.RETURN_VOID, body.get(skip).getOpcode());
            // Cleanup is handled by the surrounding response flow before selection for the update queue.
            var request = method(types, flow, host.request(), OBJECT, CONTINUATION);
            var steps = instructions(request);
            assertTrue(indexOf(steps, "clean wrong channel version, ") < indexOf(steps, select.toString()));
            contains(request, "update blocked: ", getter.toString());

            // Cold-start and late-registration checks run inside the delayed coroutine itself.
            var delayed = instructions(method(types, host.deferred(), "invokeSuspend", OBJECT, OBJECT));
            int deferredCheck = indexOf(delayed, refresh.toString());
            assertEquals(getter.toString(), reference(delayed.get(deferredCheck + 1)));
            assertEquals(Opcode.MOVE_RESULT_OBJECT, delayed.get(deferredCheck + 2).getOpcode());
            assertEquals(Opcode.IF_NEZ, delayed.get(deferredCheck + 3).getOpcode());
            assertTrue(((OffsetInstruction) delayed.get(deferredCheck + 3)).getCodeOffset() < 0);
            assertEquals(ADD, reference(delayed.get(deferredCheck + 4)));
            assertTrue(indexOf(delayed, "cold start delay finish: ") > deferredCheck + 4);

            var submit = method(types, queue, "LIZ", "V", "Ljava/util/List;", "Lcom/bytedance/iesgurd/base/ReqType;",
                    "Lcom/bytedance/iesgurd/IESGurdUpdateParams;");
            assertTrue(Modifier.isStatic(submit.getAccessFlags()));
            contains(request, submit.toString());
            assertTrue(indexOf(delayed, submit.toString()) > deferredCheck + 4);
            var dispatch = method(types, worker, "LJII", OBJECT, CONTINUATION);
            contains(method(types, queue, "LJFF", OBJECT, CONTINUATION), dispatch.toString());
            var start = method(types, worker, "LJI", "Z");
            var prepare = method(types, worker, "LIZ", "Z");
            var reject = method(types, worker, "LIZLLL", "V", model, error, STR);
            var queued = method(types, model, "LJI", "Z");
            var mark = method(types, model, "LJJIIJZLJL", "V");
            for (Method member : List.of(start, prepare, reject, queued, mark)) {
                assertTrue(member.toString(), Modifier.isPublic(member.getAccessFlags()));
                assertFalse(member.toString(), Modifier.isStatic(member.getAccessFlags()));
            }
            String inQueue = field(types, model, "inQueue", "Z").toString();
            // Retry permissions belong to the exact cached metadata object.
            assertEquals(OBJECT, types.get(model).getSuperclass());
            assertTrue(Modifier.isFinal(types.get(model).getAccessFlags()));
            for (var member : types.get(model).getMethods()) {
                assertFalse(member.getName().equals("equals") && member.getParameterTypes().equals(List.of(OBJECT)));
                assertFalse(member.getName().equals("hashCode") && member.getParameterTypes().isEmpty());
            }
            contains(queued, inQueue);
            var marking = instructions(mark);
            int write = indexOf(marking, inQueue);
            assertEquals(Opcode.IPUT_BOOLEAN, marking.get(write).getOpcode());
            assertEquals(1, ((NarrowLiteralInstruction) marking.get(write - 1)).getNarrowLiteral());
            if (profile == HostAdaptation.PROFILE_417) {
                var direct = read(apk, host.dex(), "LX/1HPs;", "LX/1HPw;", "LX/1HQ6;", "LX/1HQM;", "LX/1HQS;");
                String params = "Lcom/bytedance/iesgurd/IESGurdUpdateParams;";
                contains(method(direct, "LX/1HPs;", "LIZLLL", "V", "Lcom/bytedance/iesgurd/base/ReqType;", params), submit.toString());
                contains(method(direct, "LX/1HPw;", "LIZ", "V", "Ljava/util/List;", params), submit.toString());
                contains(method(direct, "LX/1HQS;", "LIZJ", "V"), submit.toString());
                for (var access : List.of(method(direct, "LX/1HQ6;", "LIZLLL", "Lkotlin/Pair;", "J", "J", STR, STR, "Z"),
                        method(direct, "LX/1HQM;", "LIZJ", "V", STR, STR))) {
                    var calls = instructions(access);
                    int readQueue = indexOf(calls, queued.toString());
                    assertEquals(Opcode.MOVE_RESULT, calls.get(readQueue + 1).getOpcode());
                    assertEquals(Opcode.IF_NEZ, calls.get(readQueue + 2).getOpcode());
                    assertEquals(mark.toString(), reference(calls.get(readQueue + 3)));
                    assertTrue(indexOf(calls, submit.toString()) > readQueue + 3);
                }
            }
            var item = field(types, worker, "LJ", model);
            assertTrue(Modifier.isPublic(item.getAccessFlags()));
            assertFalse(Modifier.isStatic(item.getAccessFlags()));
            var blocked = field(types, error, "BLOCKED", error);
            assertTrue(Modifier.isPublic(blocked.getAccessFlags()));
            assertTrue(Modifier.isStatic(blocked.getAccessFlags()));
            var downloadCall = method(types, worker, "LIZIZ", OBJECT, CONTINUATION);
            var pipeline = instructions(dispatch);
            assertTrue(indexOf(pipeline, start.toString()) < indexOf(pipeline, downloadCall.toString()));
            var gate = instructions(start);
            int directory = indexOf(gate, prepare.toString());
            assertTrue(indexOf(gate, worker + "->LJ(" + model + ")V") < directory);
            assertTrue(indexOf(gate, blocked.toString()) < directory);
            assertTrue(indexOf(gate, reject.toString()) < directory);
            assertEquals(Opcode.MOVE_RESULT, gate.get(directory + 1).getOpcode());
            assertTrue(branchTarget(gate, directory + 2, Opcode.IF_NEZ) > directory + 3);
            assertEquals(Opcode.RETURN, gate.get(directory + 3).getOpcode());
            contains(prepare, item.toString(), "delete updating dir failed, ");
            // The fallback also prepares a directory, outside the initial download decision.
            var retry = method(types, worker, "LJFF", OBJECT, "LX/" + download.retry() + ";", CONTINUATION);
            contains(retry, prepare.toString(), downloadCall.toString());
            var failure = method(types, worker, "LIZJ", "V", model, error, "Ljava/lang/Throwable;");
            contains(reject, failure.toString());
            contains(failure, "LX/" + download.callbacks() + ";->LIZIZ(" + STR + STR
                    + "Lcom/bytedance/iesgurd/IESGurdUpdateChannelInfo;)V");
        }
    }

    @Test public void homeRenderGateUsesTheHostsAbortAndCompletionPath() throws Exception {
        String path = System.getenv("DOUAI_TEST_APK");
        assumeTrue(path != null && new File(path).isFile());
        HostAdaptation.Profile profile = HostApkTestProfile.profile(new File(path));
        Home host = switch (profile.versionName) {
            case "40.6.0" -> new Home(37, "Hd", "LJJIII", "LX/1C5X;");
            case "40.8.0" -> new Home(40, "se", "LJJIII", "LX/1KEM;");
            case "41.0.0" -> new Home(39, "sf", "LJIILIIL", "LX/1JbS;");
            case "41.3.0" -> new Home(19, "Ne", "LJIILIIL", "LX/0lXz;");
            case "41.7.0" -> new Home(23, "sg", "LJIILIIL", "LX/0h8c;");
            default -> throw new AssertionError(profile.versionName);
        };
        assertEquals(host.gate(), HotUpdateHook.homeInterceptor(profile));
        assertArrayEquals(new String[]{host.fetch(), host.param().substring(1, host.param().length() - 1).replace('/', '.')},
                HotUpdateHook.homeRequest(profile));
        try (ZipFile apk = new ZipFile(path)) {
            var types = read(apk, host.dex(), INTERCEPTOR, SERVICE);
            var gate = method(types, INTERCEPTOR, host.gate(), "Z");
            assertTrue(Modifier.isPublic(gate.getAccessFlags()));
            assertFalse(Modifier.isStatic(gate.getAccessFlags()));
            var busy = field(types, SERVICE, "LJ", ATOMIC);
            assertTrue(Modifier.isPublic(busy.getAccessFlags()));
            assertFalse(Modifier.isStatic(busy.getAccessFlags()));
            var setBusy = method(types, SERVICE, "LJJIIZI", "V", "Z");
            assertTrue(Modifier.isPublic(setBusy.getAccessFlags()));
            assertFalse(Modifier.isStatic(setBusy.getAccessFlags()));
            contains(setBusy, busy.toString(), ATOMIC + "->set(Z)V");
            var fetch = method(types, SERVICE, host.fetch(), "V", host.param());
            assertTrue(Modifier.isPublic(fetch.getAccessFlags()));
            assertFalse(Modifier.isStatic(fetch.getAccessFlags()));
            var body = instructions(fetch);
            int test = indexOf(body, gate.toString());
            int set = indexOf(body, setBusy.toString());
            int read = indexOf(body, busy.toString());
            assertTrue(read < set && set < test);
            assertEquals(ATOMIC + "->get()Z", reference(body.get(read + 1)));
            assertEquals(1, ((NarrowLiteralInstruction) body.get(set - 1)).getNarrowLiteral());
            assertEquals(((OneRegisterInstruction) body.get(set - 1)).getRegisterA(),
                    ((FiveRegisterInstruction) body.get(set)).getRegisterD());
            assertEquals(Opcode.MOVE_RESULT, body.get(test + 1).getOpcode());
            assertTrue(branchTarget(body, test + 2, Opcode.IF_EQZ) > test + 6);
            assertEquals("fetchData, interceptRenderRequest render request, abort request.", reference(body.get(test + 3)));
            assertEquals(SERVICE + "->LJ(" + STR + ")V", reference(body.get(test + 5)));
            assertEquals(Opcode.RETURN_VOID, body.get(test + 6).getOpcode());
        }
    }

    private static List<Instruction> instructions(Method method) {
        List<Instruction> result = new ArrayList<>();
        method.getImplementation().getInstructions().forEach(result::add);
        return result;
    }

    private static String reference(Instruction instruction) {
        return instruction instanceof ReferenceInstruction ref ? ref.getReference().toString() : "";
    }

    private static int branchTarget(List<Instruction> body, int branch, Opcode expected) {
        var jump = body.get(branch);
        assertEquals(expected, jump.getOpcode());
        assertEquals(((OneRegisterInstruction) body.get(branch - 1)).getRegisterA(),
                ((OneRegisterInstruction) jump).getRegisterA());
        int offset = ((OffsetInstruction) jump).getCodeOffset();
        int i = branch;
        while (offset > 0) offset -= body.get(i++).getCodeUnits();
        assertEquals(0, offset);
        return i;
    }

    private static int indexOf(List<Instruction> instructions, String expected) {
        for (int i = 0; i < instructions.size(); i++) if (expected.equals(reference(instructions.get(i)))) return i;
        throw new AssertionError("Missing reference " + expected);
    }
}
