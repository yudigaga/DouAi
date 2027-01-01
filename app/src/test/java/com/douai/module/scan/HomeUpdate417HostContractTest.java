package com.douai.module.scan;

import static com.douai.module.scan.CommentAiRecommendation417HostContractTest.contains;
import static com.douai.module.scan.CommentAiRecommendation417HostContractTest.read;
import static com.douai.module.scan.PlaybackReadingHostContractTest.field;
import static com.douai.module.scan.PlaybackReadingHostContractTest.method;
import static org.junit.Assert.*;
import static org.junit.Assume.assumeTrue;

import com.android.tools.smali.dexlib2.Opcode;
import com.android.tools.smali.dexlib2.iface.Method;
import com.android.tools.smali.dexlib2.iface.instruction.Instruction;
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction;
import com.android.tools.smali.dexlib2.iface.instruction.OffsetInstruction;
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction;

import java.io.File;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipFile;
import org.junit.Test;

public final class HomeUpdate417HostContractTest {
    private static final String HOME = "Lcom/ss/android/ugc/aweme/homepage/";
    private static final String SERVICE = HOME + "tab/data/service/HomeDataServiceImpl;";
    private static final String V2 = HOME + "tab/data/service/HomeDataServiceImplV2;";
    private static final String SOURCE = "LX/0geB;", BASE = "LX/0gci;", MODEL = HOME + "tab/data/model/HomeTopTabItem;";
    private static final String DRAG = HOME + "multitabs/ui/maintabconfig/DragType;";
    private static final String STR = "Ljava/lang/String;", LIST = "Ljava/util/List;";
    private static final String SHOWING = "LX/0geK;->LJJLIIIJLJLI()" + LIST;

    @Test public void serverTabOrderFeedsPagerWhileEditingUsesCompleteMetadata() throws Exception {
        String path = System.getenv("DOUAI_TEST_APK");
        assumeTrue(path != null && HostApkTestProfile.profile(new File(path)) == HostAdaptation.PROFILE_417);
        String component = HOME + "tab/top/MFTopTabComponent;";
        String verifier = HOME + "tab/data/verify/spi/TabTypeIdVerify;";
        try (ZipFile apk = new ZipFile(path)) {
            var types = read(apk, 23, SOURCE, BASE, MODEL, DRAG, "LX/0gdf;", "LX/0geV;", "LX/0geJ;", component,
                    SERVICE, V2, "LX/0geU;", "LX/0geo;", verifier);
            for (String type : List.of(SOURCE, BASE, MODEL, "LX/0gdf;", "LX/0geV;", SERVICE, V2))
                assertTrue(type, Modifier.isPublic(types.get(type).getAccessFlags()));
            contains(method(types, "LX/0geo;", "LIZIZ", "LX/0geK;"), SOURCE + "->LIZ:" + SOURCE);
            Method order = method(types, SOURCE, "LJJLIIIJLJLI", LIST);
            assertTrue(Modifier.isPublic(order.getAccessFlags()));
            contains(order, SOURCE + "->LJ:" + LIST, SOURCE + "->LJIIZILJ()" + LIST, SOURCE + "->LIZJ()" + LIST,
                    MODEL + "->LJIIZILJ()Z", BASE + "->LJI()Z", BASE + "->LIZLLL()" + STR);
            contains(method(types, SOURCE, "LJIIZILJ", LIST), SOURCE + "->LJIILJJIL()" + LIST);
            contains(method(types, SOURCE, "LJIIL", LIST), "homepage_home", "LX/0geT;->LJFF()" + LIST);
            contains(method(types, SOURCE, "LJIIIIZZ", MODEL, STR), SOURCE + "->LJIIL()" + LIST);
            contains(method(types, SOURCE, "LJIIJ", LIST), SOURCE + "->LJIIJJI()" + LIST);
            contains(method(types, SOURCE, "LJIIJJI", LIST), "LX/0geu;->ET()" + LIST,
                    "Lkotlin/collections/CollectionsKt__CollectionsKt;->emptyList()" + LIST);
            contains(method(types, SOURCE, "LJ", STR, STR), "LX/0geU;->LIZ(LX/0gch;)" + STR);
            contains(method(types, SOURCE, "LJJIJIIJI", STR, STR, "Z"), "LX/0geU;->LIZIZ(LX/0gch;Z)" + STR);
            contains(method(types, "LX/0geU;", "LIZ", STR, "LX/0gch;"), "LX/0geT;->LIZJ()" + STR,
                    "LX/0geT;->LJFF()" + LIST, BASE + "->LIZLLL()" + STR);
            contains(method(types, "LX/0geU;", "LIZIZ", STR, "LX/0gch;", "Z"), "LX/0geT;->LIZLLL()" + STR);
            assertEquals(BASE, types.get(MODEL).getSuperclass());
            contains(method(types, BASE, "LIZLLL", STR), BASE + "->tabId:" + STR);
            contains(method(types, BASE, "LJ", STR), BASE + "->tabTitle:" + STR);
            contains(method(types, BASE, "LJFF", STR), BASE + "->tabType:" + STR);
            contains(method(types, BASE, "LJI", "Z"), BASE + "->isUsable:Z");
            contains(method(types, MODEL, "LJIIZILJ", "Z"), MODEL + "->LIZJ:Z");
            contains(method(types, MODEL, "LJIILL", "LX/0gdf;"), MODEL + "->LIZLLL:LX/0gdf;");
            contains(method(types, "LX/0gdf;", "LIZJ", "LX/0geV;"), "LX/0gdf;->LIZ:LX/0geV;");
            contains(method(types, "LX/0geV;", "LIZ", LIST), "LX/0geV;->LIZ:" + LIST);
            contains(method(types, verifier, "LIZ", "LX/0gev;", "LX/0gdi;", "Z"), "xtab_container",
                    BASE + "->LJFF()" + STR, "LX/0geV;->LIZ()" + LIST, "Ljava/util/Collection;->isEmpty()Z");
            contains(method(types, MODEL, "LJIILJJIL", DRAG), DRAG + "->FIXED:" + DRAG,
                    DRAG + "->FREE:" + DRAG, DRAG + "->LIMITED:" + DRAG);
            contains(method(types, component, "LLFII", "V", "Landroid/os/Bundle;"), SHOWING,
                    "LX/0geK;->LJIIIIZZ(" + STR + ")" + MODEL);
            contains(method(types, "LX/0geJ;", "LIZ", LIST), "LX/0geK;->LJI()" + LIST, "LX/0geK;->LIZJ()" + LIST);
            for (String type : List.of(SERVICE, V2)) {
                var body = instructions(method(types, type, type.equals(V2) ? "LJIILLIIL" : "LJIILL", "V", "LX/0gdi;", LIST));
                int read = index(body, SHOWING);
                assertTrue(read < index(body, SOURCE + "->LJIJ(" + LIST + LIST + ")V"));
                assertEquals(1L, body.stream().filter(i -> reference(i).equals(SHOWING)).count());
            }
        }
    }

    @Test public void combinedHomeRequestEntersSharedGateWithBusyFlagAndAbortsWithNull() throws Exception {
        String path = System.getenv("DOUAI_TEST_APK");
        assumeTrue(path != null && HostApkTestProfile.profile(new File(path)) == HostAdaptation.PROFILE_417);
        String api = HOME + "api/HomeDataService;", gate = HOME + "api/HomeDataRequestInterceptor;";
        String atomic = "Ljava/util/concurrent/atomic/AtomicBoolean;";
        try (ZipFile apk = new ZipFile(path)) {
            var types = read(apk, 23, V2, api, gate, "LX/0geJ;", "LX/0geo;");
            contains(method(types, api, "<clinit>", "V"), "LX/0h9A;->LIZJ()Z", V2 + "->LIZ()" + V2, SERVICE + "->LIZ()" + SERVICE);
            var field = field(types, V2, "LIZJ", atomic);
            assertTrue(Modifier.isPublic(field.getAccessFlags()));
            assertFalse(Modifier.isStatic(field.getAccessFlags()));
            var release = method(types, V2, "LJJIIZI", "V", "Z");
            contains(release, field.toString(), atomic + "->set(Z)V");
            var fetch = method(types, V2, "LIZLLL", "Lkotlin/Pair;", "LX/0h8c;", "Z");
            for (Method entry : List.of(release, fetch)) {
                assertTrue(Modifier.isPublic(entry.getAccessFlags()));
                assertFalse(Modifier.isStatic(entry.getAccessFlags()));
            }
            var prepare = method(types, "LX/0geJ;", "LIZIZ", "LX/0geX;", STR);
            var load = method(types, "LX/0geo;", "LJIIJJI", "V", "Z", "Lkotlin/jvm/functions/Function2;");
            contains(prepare, "LX/0geo;->LIZ:LX/0geo;", "LX/0geK;->LJI()" + LIST);
            contains(method(types, "LX/0geo;", "<clinit>", "V"), load.toString());
            contains(load, gate + "->sg()Z", SOURCE + "->LIZIZ:LX/0gdi;");
            contains(method(types, V2, "LJII", "LX/0h8I;", "LX/0h8t;"), "home_tab", load.toString(), fetch.toString());
            contains(method(types, V2, "LJJIJ", "V", "LX/0h8c;", "Z"), "home_tab", fetch.toString());
            contains(method(types, V2, "LJJIJIIJI", "Z", "Ljava/lang/Long;", STR, STR, STR), "home_tab", fetch.toString());
            var body = instructions(fetch);
            int busy = index(body, field.toString());
            int missingTimestamp = index(body, "LX/0h8c;->C:Ljava/lang/Long;") + 1;
            assertTrue(missingTimestamp < busy);
            assertEquals(Opcode.IF_EQZ, body.get(missingTimestamp).getOpcode());
            assertEquals(prepare.toString(), reference(body.get(branchTarget(body, missingTimestamp))));
            int set = index(body, release.toString());
            int check = index(body, method(types, gate, "sg", "Z").toString());
            assertTrue(busy < set && set < check);
            assertEquals(atomic + "->get()Z", reference(body.get(busy + 1)));
            assertEquals(1, ((NarrowLiteralInstruction) body.get(set - 1)).getNarrowLiteral());
            assertEquals(Opcode.MOVE_RESULT, body.get(check + 1).getOpcode());
            assertEquals(Opcode.IF_EQZ, body.get(check + 2).getOpcode());
            assertEquals(V2 + "->LJFF(" + STR + STR + ")V", reference(body.get(check + 6)));
            int cursor = branchTarget(body, check + 7);
            assertEquals(0, ((NarrowLiteralInstruction) body.get(cursor)).getNarrowLiteral());
            assertEquals(Opcode.RETURN_OBJECT, body.get(cursor + 1).getOpcode());
        }
    }

    private static int branchTarget(List<Instruction> body, int cursor) {
        int offset = ((OffsetInstruction) body.get(cursor)).getCodeOffset();
        if (offset < 0) {
            while (offset < 0) offset += body.get(--cursor).getCodeUnits();
        } else {
            while (offset > 0) offset -= body.get(cursor++).getCodeUnits();
        }
        assertEquals(0, offset);
        return cursor;
    }

    private static List<Instruction> instructions(Method method) {
        List<Instruction> result = new ArrayList<>();
        method.getImplementation().getInstructions().forEach(result::add);
        return result;
    }

    private static String reference(Instruction instruction) {
        return instruction instanceof ReferenceInstruction ref ? ref.getReference().toString() : "";
    }

    private static int index(List<Instruction> instructions, String expected) {
        for (int i = 0; i < instructions.size(); i++) if (expected.equals(reference(instructions.get(i)))) return i;
        throw new AssertionError("Missing reference " + expected);
    }
}
