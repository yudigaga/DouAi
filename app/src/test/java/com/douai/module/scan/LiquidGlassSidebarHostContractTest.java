package com.douai.module.scan;

import com.android.tools.smali.dexlib2.Opcodes;
import com.android.tools.smali.dexlib2.dexbacked.DexBackedDexFile;
import com.android.tools.smali.dexlib2.iface.ClassDef;
import com.android.tools.smali.dexlib2.iface.Method;
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction;
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction;
import com.android.tools.smali.dexlib2.iface.reference.FieldReference;
import com.android.tools.smali.dexlib2.iface.reference.MethodReference;
import com.android.tools.smali.dexlib2.iface.reference.StringReference;

import java.io.BufferedInputStream;
import java.io.File;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.zip.ZipFile;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeTrue;

/** Verifies the sidebar anchor against the original 41.3 DEX and layout resources. */
public final class LiquidGlassSidebarHostContractTest {
    private static final String SIDEBAR = "Lcom/ss/android/ugc/aweme/sidebar/";
    private static final String OLD = SIDEBAR + "panel/home/HomeSideBarFragmentV2;";
    private static final String MANAGER = SIDEBAR + "panel/combine/HomeSideBarLogicManager;";
    private static final String LEFT = SIDEBAR + "panel/combine/HomeSideBarFragmentV2New;";
    private static final String RIGHT = SIDEBAR + "profilesidebar/panel/ProfileHomeSideBarFragment;";
    private static final String INITIALIZER = "Lkotlin/jvm/internal/ALambdaS4496S0100000_25;";
    private static final String SCROLL = SIDEBAR + "panel/ui/SideBarNestedScrollView;";
    private static final String VIEW = "Landroid/view/View;";
    private static final String LINEAR = "Landroid/widget/LinearLayout;";
    private static final int PANEL = 0x7f0a1dfc;
    private static final int SCROLL_FRAME = 0x7f0a7b60;
    private static final int SCROLL_VIEW = 0x7f0a7bdb;
    private static final int MODULE_LIST = 0x7f0a226b;

    @Test public void homeSidebarUsesKnownContentAndSideSpecificBackgrounds() throws Exception {
        String path = System.getenv("DOUAI_TEST_APK");
        assumeTrue(path != null && new File(path).isFile());
        File file = new File(path);
        assumeTrue(HostApkTestProfile.profile(file) == HostAdaptation.PROFILE_413);
        try (ZipFile apk = new ZipFile(file)) {
            Map<String, ClassDef> types = new HashMap<>();
            Set<String> required = Set.of(OLD, MANAGER, LEFT, RIGHT, INITIALIZER);
            try (var input = new BufferedInputStream(apk.getInputStream(apk.getEntry("classes19.dex")))) {
                for (var type : DexBackedDexFile.fromInputStream(Opcodes.getDefault(), input).getClasses()) {
                    if (required.contains(type.getType())) types.put(type.getType(), type);
                }
            }
            assertEquals(required, types.keySet());

            assertTrue(references(method(types.get(OLD), "onCreateView", 3),
                    invokes(VIEW, "setBackgroundColor")));
            Method combinedCreate = method(types.get(MANAGER), "LJIILJJIL", 2);
            assertTrue(references(combinedCreate, invokes(VIEW, "setBackgroundColor")));
            assertTrue(references(combinedCreate, field(MANAGER, "S", "Ljava/util/Map;")));
            Method leftCreate = method(types.get(LEFT), "onCreateView", 3);
            Method rightCreate = method(types.get(RIGHT), "onCreateView", 3);
            assertTrue(references(leftCreate, string("left_sidebar")));
            assertTrue(references(rightCreate, string("right_sidebar")));
            assertTrue(references(leftCreate, invokes(MANAGER, "LJIILJJIL")));
            assertTrue(references(rightCreate, invokes(MANAGER, "LJIILJJIL")));
            Method reparent = method(types.get(MANAGER), "LIZIZ", 1);
            assertTrue(references(reparent, field(MANAGER, "T", "Landroid/view/ViewGroup;")));
            assertTrue(references(reparent, field(MANAGER, "U", "Ljava/lang/String;")));
            assertTrue(references(reparent, string("left_sidebar")));
            assertTrue(references(reparent, string("right_sidebar")));

            boolean legacy = false, combined = false;
            for (Method init : types.get(INITIALIZER).getMethods()) {
                if (!literal(init, 0x7f0d169d) || !literal(init, MODULE_LIST) || !literal(init, SCROLL_VIEW)) continue;
                legacy |= literal(init, PANEL) && references(init, invokes(VIEW, "setBackgroundColor"))
                        && references(init, field(OLD, "D", LINEAR)) && references(init, field(OLD, "S", SCROLL));
                combined |= references(init, field(MANAGER, "j", LINEAR)) && references(init, field(MANAGER, "w", SCROLL));
            }
            assertTrue("Old and combined sidebars must keep the same inner layout", legacy && combined);

            Layout wrapper = layout(apk, "r/zjy.xml");
            assertTrue("Layout 0x7f0d169e still includes the inner 0x7f0d169d layout", wrapper.includesContent);
            Layout content = layout(apk, "r/zjx.xml");
            assertEquals(new Element(0, false), content.elements.get(PANEL));
            assertEquals(new Element(PANEL, false), content.elements.get(SCROLL_FRAME));
            assertEquals(new Element(SCROLL_FRAME, false), content.elements.get(SCROLL_VIEW));
            assertEquals(new Element(SCROLL_VIEW, false), content.elements.get(MODULE_LIST));
        }
    }

    private static Method method(ClassDef type, String name, int arguments) {
        for (Method method : type.getMethods()) {
            if (name.equals(method.getName()) && method.getParameterTypes().size() == arguments) return method;
        }
        throw new AssertionError("Missing " + type.getType() + "->" + name);
    }

    private static Predicate<Object> invokes(String owner, String name) {
        return value -> value instanceof MethodReference reference && owner.equals(reference.getDefiningClass())
                && name.equals(reference.getName());
    }

    private static Predicate<Object> field(String owner, String name, String type) {
        return value -> value instanceof FieldReference reference && owner.equals(reference.getDefiningClass())
                && name.equals(reference.getName()) && type.equals(reference.getType());
    }

    private static Predicate<Object> string(String literal) {
        return value -> value instanceof StringReference reference && literal.equals(reference.getString());
    }

    private static boolean references(Method method, Predicate<Object> match) {
        if (method.getImplementation() == null) return false;
        for (var instruction : method.getImplementation().getInstructions()) {
            if (instruction instanceof ReferenceInstruction reference && match.test(reference.getReference())) return true;
        }
        return false;
    }

    private static boolean literal(Method method, int value) {
        if (method.getImplementation() == null) return false;
        for (var instruction : method.getImplementation().getInstructions()) {
            if (instruction instanceof NarrowLiteralInstruction literal && instruction.getOpcode().name().startsWith("CONST")
                    && literal.getNarrowLiteral() == value) return true;
        }
        return false;
    }

    private record Element(int parent, boolean background) { }
    private record Layout(Map<Integer, Element> elements, boolean includesContent) { }

    /** Reads just the resource-mapped Android ID/background attributes and parent edges from AXML. */
    private static Layout layout(ZipFile apk, String entryName) throws Exception {
        var entry = apk.getEntry(entryName);
        assertNotNull(entryName, entry);
        ByteBuffer xml;
        try (var input = apk.getInputStream(entry)) {
            xml = ByteBuffer.wrap(input.readAllBytes()).order(ByteOrder.LITTLE_ENDIAN);
        }
        assertEquals("Android binary XML", 3, u16(xml, 0));
        int[] resourceIds = {};
        boolean includesContent = false;
        Map<Integer, Element> elements = new HashMap<>();
        ArrayDeque<Integer> parents = new ArrayDeque<>();
        for (int offset = u16(xml, 2); offset < xml.capacity(); ) {
            int kind = u16(xml, offset), header = u16(xml, offset + 2), size = xml.getInt(offset + 4);
            assertTrue("Invalid XML chunk", header >= 8 && size >= header && size <= xml.capacity() - offset);
            int data = offset + header;
            if (kind == 0x0180) {
                resourceIds = new int[(size - header) / 4];
                for (int index = 0; index < resourceIds.length; index++) resourceIds[index] = xml.getInt(data + index * 4);
            } else if (kind == 0x0102) {
                int start = u16(xml, data + 8), stride = u16(xml, data + 10), count = u16(xml, data + 12);
                int id = 0;
                boolean background = false;
                for (int index = 0; index < count; index++) {
                    int attr = data + start + index * stride;
                    int name = xml.getInt(attr + 4), value = xml.getInt(attr + 16);
                    int resource = name >= 0 && name < resourceIds.length ? resourceIds[name] : 0;
                    includesContent |= xml.get(attr + 15) == 1 && value == 0x7f0d169d;
                    if (resource == 0x010100d0) id = value;
                    if (resource == 0x010100d4) background = true;
                }
                if (id != 0) elements.put(id, new Element(parents.isEmpty() ? 0 : parents.peek(), background));
                parents.push(id);
            } else if (kind == 0x0103) parents.pop();
            offset += size;
        }
        return new Layout(elements, includesContent);
    }

    private static int u16(ByteBuffer buffer, int index) { return buffer.getShort(index) & 0xffff; }
}
