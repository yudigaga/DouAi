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
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipFile;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeTrue;

/** Verifies the comment sheet separately from its replaceable native list fragment. */
public final class LiquidGlassCommentsHostContractTest {
    private static final String COMMENT = "com.ss.android.ugc.aweme.comment.";
    private static final String NESTED = COMMENT + "widget.CommentNestedLayout";
    private static final String RECYCLER = COMMENT + "widget.CommentRecyclerView";
    private static final String PAGER = COMMENT + "widget.FixedCommentViewPager";
    private static final String VIEW = "Landroid/view/View;";
    private static final int VIEW_RECYCLER = 0x7f0a74f1;

    @Test public void originalLayoutsKeepTheSheetAndListAsSeparateSurfaces() throws Exception {
        File original = originalApk();
        HostAdaptation.Profile profile = HostApkTestProfile.profile(original);
        boolean is417 = profile == HostAdaptation.PROFILE_417;
        boolean current = HostAdaptation.is413Or417(profile);
        assumeTrue(current || profile == HostAdaptation.PROFILE_410);
        try (ZipFile apk = new ZipFile(original)) {
            int sheet = is417 ? 0x7f0a41d5 : current ? 0x7f0a4211 : 0x7f0a42dc;
            int content = is417 ? 0x7f0a7087 : current ? 0x7f0a70f7 : 0x7f0a7204;
            int nested = 0x7f0a795e;
            int outer = 0x7f0a1cfb;
            int header = current ? 0x7f0a28dd : 0x7f0a2973;
            int pager = is417 ? 0x7f0a9d29 : current ? 0x7f0a9d99 : 0x7f0a9ef4;
            Map<Integer, Node> page = layout(apk, is417 ? "r/wks.xml" : current ? "r/wq0.xml" : "r/wuw.xml");
            assertEquals(new Node("FrameLayout", 0, 0), page.get(outer));
            assertEquals(new Node("View", outer, 0x7f060261), page.get(0x7f0a552a));
            assertEquals(new Node(NESTED, outer, 0), page.get(nested));
            assertEquals(new Node("FrameLayout", nested, is417 ? 0x7f080ae7 : current ? 0x7f080abd : 0x7f080ac9),
                    page.get(sheet));
            assertEquals(new Node("LinearLayout", sheet, 0), page.get(content));
            assertEquals(new Node("FrameLayout", content, 0), page.get(header));
            assertEquals(new Node(PAGER, content, 0), page.get(pager));
            if (is417) {
                assertEquals(new Node("FrameLayout", outer, 0), page.get(0x7f0a2483));
                assertEquals(new Node("ImageView", 0x7f0a2483, 0), page.get(0x7f0a2528));
            }

            int listContainer = is417 ? 0x7f0a41d6 : current ? 0x7f0a4212 : 0x7f0a42dd;
            int input = is417 ? 0x7f0a5617 : current ? 0x7f0a567f : 0x7f0a5735;
            Map<Integer, Node> list = layout(apk, is417 ? "r/wkr.xml" : current ? "r/wqz.xml" : "r/wuv.xml");
            assertEquals(new Node("FrameLayout", 0, 0), list.get(sheet));
            assertEquals(new Node("LinearLayout", sheet, 0), list.get(content));
            assertEquals(new Node("FrameLayout", content, 0), list.get(listContainer));
            assertEquals(new Node(RECYCLER, listContainer, 0x7f061597), list.get(VIEW_RECYCLER));
            assertEquals(new Node("FrameLayout", content, is417 ? 0x7f080aeb : current ? 0x7f080ac2 : 0x7f080acd),
                    list.get(input));
        }
    }

    @Test public void bindsExactPanelAndComposerHostsInTheirOwnLifecycles() throws Exception {
        File original = originalApk();
        HostAdaptation.Profile profile = HostApkTestProfile.profile(original);
        assumeTrue(HostAdaptation.is413Or417(profile));
        boolean is417 = profile == HostAdaptation.PROFILE_417;
        String inflate = is417 ? "jJ" : "RJ";
        String bind = is417 ? "kJ" : "SJ";
        String page = descriptor(COMMENT + "ui.CommentListPageFragment");
        String list = descriptor(COMMENT + "ui.CommentListFragment");
        String pageLifecycle = descriptor(COMMENT + "arch.LifecycleDispatchFragment");
        String listLifecycle = descriptor(COMMENT + "arch.LifecycleDispatchAmeBaseFragment");
        String pageModule = descriptor(COMMENT + "ui.page.CommentPageModule");
        String headerModule = descriptor(COMMENT + "ui.page.header.CommentPageHeaderModule");
        String inputModule = descriptor(COMMENT + "commentlist.inputcontainer.CommentInputContainerUiModule");
        String loupe = descriptor("com.ss.android.ugc.aweme.search.entrance.siyuzhanghao.comment.component.CommentPageSearchModule");
        Set<String> wanted = new HashSet<>(Set.of(page, list, pageLifecycle, listLifecycle, pageModule,
                headerModule, inputModule, descriptor(NESTED), descriptor(RECYCLER)));
        if (is417) wanted.addAll(Set.of(loupe, "LX/0cug;"));
        Map<String, ClassDef> types = new HashMap<>();
        try (ZipFile apk = new ZipFile(original);
             var input = new BufferedInputStream(apk.getInputStream(apk.getEntry(is417 ? "classes21.dex" : "classes16.dex")))) {
            for (ClassDef type : DexBackedDexFile.fromInputStream(Opcodes.getDefault(), input).getClasses()) {
                if (wanted.contains(type.getType())) types.put(type.getType(), type);
            }
        }
        assertEquals(wanted, types.keySet());
        if (is417) {
            assertLoupe(types.get(loupe));
            assertReferences(method(types.get("LX/0cug;"), "onEventReceive", "V", "LX/0KSG;"),
                    "LJJIJL", "LJJIL", "setVisibility", "setAlpha");
            assertFeedSearchSource(original);
        }
        assertEquals(pageLifecycle, types.get(page).getSuperclass());
        assertEquals(listLifecycle, types.get(list).getSuperclass());
        assertEquals("Landroid/widget/LinearLayout;", types.get(descriptor(NESTED)).getSuperclass());
        assertEquals("Lcom/ss/android/ugc/aweme/views/FpsRecyclerView;", types.get(descriptor(RECYCLER)).getSuperclass());
        assertInflates(types.get(page), inflate, is417 ? 0x7f0d04c8 : 0x7f0d04db);
        assertInflates(types.get(list), inflate, is417 ? 0x7f0d04c7 : 0x7f0d04da);
        assertViewDispatch(types.get(pageLifecycle), bind);
        assertViewDispatch(types.get(listLifecycle), bind);
        assertNotNull(method(types.get(page), bind, "V", VIEW).getImplementation());
        assertNotNull(method(types.get(page), "onDestroyView", "V").getImplementation());
        assertTrue(hasLiteral(method(types.get(list), bind, "V", VIEW), VIEW_RECYCLER));
        assertNotNull(method(types.get(list), "onDestroyView", "V").getImplementation());
        assertTrue(hasLiteral(method(types.get(pageModule), "LJJIIZ", "V", VIEW), is417 ? 0x7f0a41d5 : 0x7f0a4211));
        assertTrue(hasLiteral(method(types.get(headerModule), "LJJIIZ", "V", VIEW), 0x7f0a28dd));
        assertTrue(hasLiteral(method(types.get(inputModule), "LJJIIZ", "V", VIEW), is417 ? 0x7f0a5617 : 0x7f0a567f));
    }

    private static void assertFeedSearchSource(File original) throws Exception {
        String corner = descriptor("com.ss.android.ugc.aweme.homepage.topcorner.ui.TopCornerEntranceView");
        String component = descriptor("com.ss.android.ugc.aweme.homepage.topcorner.MFTopCornerComponent");
        Set<String> needed = new HashSet<>(Set.of(corner, component, "LX/1hpE;", "LX/1hpd;"));
        try (ZipFile apk = new ZipFile(original);
             var input = new BufferedInputStream(apk.getInputStream(apk.getEntry("classes23.dex")))) {
            for (ClassDef type : DexBackedDexFile.fromInputStream(Opcodes.getDefault(), input).getClasses()) {
                if (!needed.remove(type.getType())) continue;
                if (type.getType().equals(component)) {
                    assertReferences(method(type, "LLIIIILZ", VIEW, "Ljava/lang/String;"), "getView");
                } else {
                    assertEquals("Landroid/widget/FrameLayout;", type.getSuperclass());
                    assertReferences(method(type, "setVisibility", "V", "I"), "setVisibility");
                    assertNotNull(method(type, "getView", VIEW));
                }
            }
        }
        try (ZipFile apk = new ZipFile(original);
             var input = new BufferedInputStream(apk.getInputStream(apk.getEntry("classes52.dex")))) {
            for (ClassDef type : DexBackedDexFile.fromInputStream(Opcodes.getDefault(), input).getClasses()) {
                if (!needed.remove(type.getType())) continue;
                if (type.getType().equals("LX/1hpE;")) {
                    assertReferences(method(type, "LJIILJJIL", VIEW), "LLIIIILZ");
                    continue;
                }
                assertTrue(type.getInterfaces().contains("LX/0czI;"));
                assertReferences(method(type, "Sa", "Ljava/lang/String;"), "feed");
                assertReferences(method(type, "q7", VIEW), "LJIIIZ");
                assertReferences(method(type, "fe", VIEW), "LJIIIIZZ");
                assertReferences(method(type, "LJIIIZ", VIEW), "LJIILJJIL");
                Method visibility = method(type, "LJI", "V");
                assertReferences(visibility, "LJIIIZ", "setVisibility");
                assertTrue(hasLiteral(visibility, 4));
            }
        }
        assertTrue("Missing native feed search source " + needed, needed.isEmpty());
    }

    @Test public void expandedLoupeTouchDelegatesCheckTheTargetVisibility() throws Exception {
        File original = originalApk();
        assumeTrue(HostApkTestProfile.profile(original) == HostAdaptation.PROFILE_417);
        Set<String> delegates = new HashSet<>(Set.of("LX/1500;", "LX/14zz;"));
        try (ZipFile apk = new ZipFile(original);
             var input = new BufferedInputStream(apk.getInputStream(apk.getEntry("classes35.dex")))) {
            for (ClassDef type : DexBackedDexFile.fromInputStream(Opcodes.getDefault(), input).getClasses()) {
                if (!delegates.remove(type.getType())) continue;
                assertEquals("Landroid/view/TouchDelegate;", type.getSuperclass());
                assertReferences(method(type, "onTouchEvent", "Z", "Landroid/view/MotionEvent;"),
                        "LIZIZ:" + VIEW, "isShown");
            }
        }
        assertTrue("Missing native touch delegates " + delegates, delegates.isEmpty());
    }

    private static void assertLoupe(ClassDef module) {
        Method bind = method(module, "LJJIIZ", "V", VIEW);
        assertTrue(hasLiteral(bind, 0x7f0a2483));
        assertTrue(hasLiteral(bind, 0x7f0a2528));
        assertReferences(bind, "e:Landroid/widget/FrameLayout;", "f:Landroid/widget/ImageView;", "g:Ljava/lang/String;",
                "Sa", "LJJIJL", "setVisibility", "LJJIJIIJIL");
        assertReferences(method(module, "LJJIJL", "Z"), "half_screen_top_loupe", "shouldBlockSearchEntrance");
        assertReferences(method(module, "LJJIIZI", "LX/0czG;", "LX/0czI;"), "q7", "fe", "getDrawable");
        assertReferences(method(module, "LJJIJIIJIL", "V", "LX/0czG;"), "setImageDrawable", "getParent");
    }

    private static void assertReferences(Method method, String... names) {
        Set<String> missing = new HashSet<>(List.of(names));
        for (var instruction : method.getImplementation().getInstructions()) {
            if (!(instruction instanceof ReferenceInstruction reference)) continue;
            var target = reference.getReference();
            if (target instanceof FieldReference field && field.getDefiningClass().equals(method.getDefiningClass()))
                missing.remove(field.getName() + ":" + field.getType());
            if (target instanceof MethodReference call) missing.remove(call.getName());
            if (target instanceof StringReference literal) missing.remove(literal.getString());
        }
        assertTrue(method.getName() + " missing " + missing, missing.isEmpty());
    }

    private static File originalApk() {
        String path = System.getenv("DOUAI_TEST_APK");
        assumeTrue(path != null && new File(path).isFile());
        return new File(path);
    }

    private static String descriptor(String binaryName) {
        return "L" + binaryName.replace('.', '/') + ";";
    }

    private static void assertInflates(ClassDef type, String inflate, int layout) {
        assertTrue(hasLiteral(method(type, inflate, VIEW, "Landroid/view/LayoutInflater;",
                "Landroid/view/ViewGroup;", "Landroid/os/Bundle;"), layout));
    }

    private static void assertViewDispatch(ClassDef lifecycle, String bind) {
        Method created = method(lifecycle, "onViewCreated", "V", VIEW, "Landroid/os/Bundle;");
        for (var instruction : created.getImplementation().getInstructions()) {
            if (instruction instanceof ReferenceInstruction reference
                    && reference.getReference() instanceof MethodReference invoke
                    && lifecycle.getType().equals(invoke.getDefiningClass())
                    && bind.equals(invoke.getName()) && "V".equals(invoke.getReturnType())
                    && List.of(VIEW).equals(invoke.getParameterTypes())) return;
        }
        throw new AssertionError(lifecycle.getType() + " no longer dispatches native " + bind + "(View)");
    }

    private static Method method(ClassDef type, String name, String returns, String... params) {
        for (Method candidate : type.getMethods()) {
            if (name.equals(candidate.getName()) && returns.equals(candidate.getReturnType())
                    && List.of(params).equals(candidate.getParameterTypes())) return candidate;
        }
        throw new AssertionError(type.getType() + " missing " + name + List.of(params));
    }

    private static boolean hasLiteral(Method method, int expected) {
        for (var instruction : method.getImplementation().getInstructions()) {
            if (instruction instanceof NarrowLiteralInstruction literal && literal.getNarrowLiteral() == expected
                    && instruction.getOpcode().name().startsWith("CONST")) return true;
        }
        return false;
    }

    private record Node(String tag, int parent, int background) { }

    private static Map<Integer, Node> layout(ZipFile apk, String path) throws Exception {
        var entry = apk.getEntry(path);
        assertNotNull(path, entry);
        ByteBuffer xml;
        try (var input = apk.getInputStream(entry)) {
            xml = ByteBuffer.wrap(input.readAllBytes()).order(ByteOrder.LITTLE_ENDIAN);
        }
        assertEquals("Android binary XML", 0x0003, u16(xml, 0));
        String[] names = {};
        int[] resourceIds = {};
        Map<Integer, Node> nodes = new HashMap<>();
        ArrayDeque<Integer> parents = new ArrayDeque<>();
        for (int offset = u16(xml, 2); offset < xml.limit(); ) {
            int kind = u16(xml, offset);
            int header = u16(xml, offset + 2);
            int size = xml.getInt(offset + 4);
            assertTrue("Invalid binary XML chunk", header >= 8 && size >= header && size <= xml.limit() - offset);
            int data = offset + header;
            if (kind == 0x0001) {
                names = strings(xml, offset, data);
            } else if (kind == 0x0180) {
                resourceIds = new int[(size - header) / 4];
                for (int index = 0; index < resourceIds.length; index++) resourceIds[index] = xml.getInt(data + 4 * index);
            } else if (kind == 0x0102) {
                int id = 0;
                int background = 0;
                int start = data + u16(xml, data + 8);
                int stride = u16(xml, data + 10);
                int count = u16(xml, data + 12);
                for (int index = 0; index < count; index++) {
                    int at = start + index * stride;
                    int name = xml.getInt(at + 4);
                    if (name < 0 || name >= resourceIds.length || xml.get(at + 15) != 1) continue;
                    if (resourceIds[name] == 0x010100d0) id = xml.getInt(at + 16);
                    if (resourceIds[name] == 0x010100d4) background = xml.getInt(at + 16);
                }
                if (id != 0) nodes.put(id, new Node(names[xml.getInt(data + 4)],
                        parents.isEmpty() ? 0 : parents.peek(), background));
                parents.push(id);
            } else if (kind == 0x0103) {
                parents.pop();
            }
            offset += size;
        }
        return nodes;
    }

    private static String[] strings(ByteBuffer xml, int chunk, int offsets) {
        String[] names = new String[xml.getInt(chunk + 8)];
        boolean utf8 = (xml.getInt(chunk + 16) & 0x100) != 0;
        int start = chunk + xml.getInt(chunk + 20);
        for (int index = 0; index < names.length; index++) {
            int at = start + xml.getInt(offsets + 4 * index);
            ByteBuffer value = xml.duplicate().order(ByteOrder.LITTLE_ENDIAN);
            value.position(at);
            int length = utf8 ? utf8Length(value) : value.getShort() & 0xffff;
            if (utf8) length = utf8Length(value);
            else if ((length & 0x8000) != 0) length = ((length & 0x7fff) << 16) | (value.getShort() & 0xffff);
            byte[] bytes = new byte[utf8 ? length : length * 2];
            value.get(bytes);
            names[index] = new String(bytes, utf8 ? StandardCharsets.UTF_8 : StandardCharsets.UTF_16LE);
        }
        return names;
    }

    private static int utf8Length(ByteBuffer string) {
        int first = string.get() & 0xff;
        return (first & 0x80) == 0 ? first : ((first & 0x7f) << 8) | (string.get() & 0xff);
    }

    private static int u16(ByteBuffer xml, int at) {
        return xml.getShort(at) & 0xffff;
    }
}
