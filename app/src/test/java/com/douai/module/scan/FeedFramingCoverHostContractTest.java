package com.douai.module.scan;

import com.android.tools.smali.dexlib2.Opcode;
import com.android.tools.smali.dexlib2.Opcodes;
import com.android.tools.smali.dexlib2.dexbacked.DexBackedDexFile;
import com.android.tools.smali.dexlib2.iface.ClassDef;
import com.android.tools.smali.dexlib2.iface.Method;
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction;
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction;
import com.android.tools.smali.dexlib2.iface.reference.FieldReference;
import com.android.tools.smali.dexlib2.iface.reference.MethodReference;
import com.android.tools.smali.dexlib2.iface.reference.TypeReference;
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef;
import java.io.BufferedInputStream;
import java.io.File;
import java.util.zip.ZipFile;
import org.junit.Test;
import static org.junit.Assert.*;
import static org.junit.Assume.assumeTrue;

public final class FeedFramingCoverHostContractTest {
    @Test public void supportedHostsBindThePrimaryImageLoadAndPlaybackHideToTheNativeCover() throws Exception {
        String path = System.getenv("DOUAI_TEST_APK");
        assumeTrue(path != null && new File(path).isFile());
        HostAdaptation.Profile profile = HostApkTestProfile.profile(new File(path));
        assumeTrue(HostAdaptation.is413Or417(profile));
        boolean host417 = profile == HostAdaptation.PROFILE_417;
        int dex = host417 ? 33 : 30;
        String complete = host417 ? "LLLLLL" : "LLLLLIL";
        String feed = "Lcom/ss/android/ugc/aweme/feed/";
        String presenter = feed + "quick/presenter/FeedCoverPresenter;";
        String params = feed + "model/VideoItemParams;";
        String cover = feed + "widget/CoverImageView;";
        String observer = presenter.substring(0, presenter.length() - 1) + "$observeVM$5;";
        String listener = host417 ? "LX/10wE;" : "LX/16CC;";
        String alternate = host417 ? "LX/10wF;" : "LX/16CE;";
        String weak = "Ljava/lang/ref/WeakReference;";
        try (ZipFile apk = new ZipFile(path)) {
            ClassDef p = type(apk, dex, presenter);
            Method bind = method(p, "onBindSafe");
            assertTrue(field(bind, presenter, "mAweme", feed + "model/Aweme;", Opcode.IPUT_OBJECT));
            assertTrue(field(bind, presenter, "mCoverView", cover, Opcode.IPUT_OBJECT));
            assertTrue(calls(bind, params, "getAweme"));
            assertTrue(literal(bind, 0x7f0a257b));
            Method load = method(p, host417 ? "LLLL" : "LLLJ");
            assertTrue(creates(load, listener));
            assertTrue(field(load, listener, "a", weak, Opcode.IPUT_OBJECT));
            assertTrue(field(load, listener, "d", weak, Opcode.IPUT_OBJECT));
            assertTrue(calls(load, "Lcom/bytedance/lighten/core/LightenImageRequestBuilder;", "display"));
            ClassDef completion = type(apk, dex, listener);
            assertTrue(calls(method(completion, "onComplete"), presenter, complete));
            assertTrue(field(method(p, complete), params, "isVideoCoverLoaded", "Z", Opcode.IPUT_BOOLEAN));
            assertTrue(calls(method(completion, "onFailed"), presenter, host417 ? "LLLLLIL" : "LLLLJ"));
            assertFalse(calls(method(type(apk, dex, alternate), "onComplete"), presenter, complete));
            Method hide = method(type(apk, dex, observer), "onChanged");
            assertTrue(field(hide, observer, "a", presenter, Opcode.IGET_OBJECT));
            assertTrue(field(hide, params, "forceDismissCover", "Z", Opcode.IGET_BOOLEAN));
            assertTrue(calls(hide, "Landroid/widget/ImageView;", "setVisibility"));
        }
    }

    @Test public void original413ExposesTheDecodedPhotoSeparatelyFromItsDraweeLayers() throws Exception {
        String path = System.getenv("DOUAI_TEST_APK");
        assumeTrue(path != null && new File(path).isFile());
        assumeTrue(HostApkTestProfile.profile(new File(path)) == HostAdaptation.PROFILE_413);
        String cover = "Lcom/ss/android/ugc/aweme/feed/widget/CoverImageView;";
        String smart = "Lcom/bytedance/lighten/loader/SmartImageView;";
        String hierarchy = "Lcom/facebook/drawee/generic/GenericDraweeHierarchy;";
        String forwarding = "Lcom/facebook/drawee/drawable/ForwardingDrawable;";
        String factory = "Lcom/facebook/drawee/backends/pipeline/DefaultDrawableFactory;";
        try (ZipFile apk = new ZipFile(path)) {
            assertEquals(smart, type(apk, 23, cover).getSuperclass());
            assertEquals("Lcom/facebook/drawee/view/SimpleDraweeView;", type(apk, 33, smart).getSuperclass());
            assertEquals(forwarding, type(apk, 33, "LX/1DB1;").getSuperclass());
            Method setImage = method(type(apk, 33, hierarchy), "setImage");
            assertTrue(field(setImage, hierarchy, "LJI", forwarding, Opcode.IGET_OBJECT));
            assertTrue(calls(setImage, forwarding, "LIZJ"));
            Method getPhoto = method(type(apk, 33, forwarding), "getCurrent");
            assertTrue(field(getPhoto, forwarding, "a", "Landroid/graphics/drawable/Drawable;", Opcode.IGET_OBJECT));
            Method decode = method(type(apk, 33, factory), "LIZJ");
            assertTrue(creates(decode, "Landroid/graphics/drawable/BitmapDrawable;"));
            assertTrue(calls(decode, "Lcom/facebook/imagepipeline/image/CloseableBitmap;", "getUnderlyingBitmap"));
        }
    }

    private static ClassDef type(ZipFile apk, int dex, String descriptor) throws Exception {
        try (var input = new BufferedInputStream(apk.getInputStream(apk.getEntry("classes" + dex + ".dex")))) {
            for (var type : DexBackedDexFile.fromInputStream(Opcodes.getDefault(), input).getClasses()) {
                if (descriptor.equals(type.getType())) return ImmutableClassDef.of(type);
            }
        }
        throw new AssertionError(descriptor);
    }

    private static Method method(ClassDef owner, String name) {
        for (Method value : owner.getMethods()) if (value.getName().equals(name)) return value;
        throw new AssertionError(owner.getType() + "->" + name);
    }

    private static boolean calls(Method method, String owner, String name) {
        for (var instruction : method.getImplementation().getInstructions()) {
            if (instruction instanceof ReferenceInstruction ref && ref.getReference() instanceof MethodReference call
                    && call.getDefiningClass().equals(owner) && call.getName().equals(name)) return true;
        }
        return false;
    }

    private static boolean creates(Method method, String descriptor) {
        for (var instruction : method.getImplementation().getInstructions()) {
            if (instruction.getOpcode() == Opcode.NEW_INSTANCE && instruction instanceof ReferenceInstruction ref
                    && ref.getReference() instanceof TypeReference type && type.getType().equals(descriptor)) return true;
        }
        return false;
    }

    private static boolean field(Method method, String owner, String name, String type, Opcode opcode) {
        for (var instruction : method.getImplementation().getInstructions()) {
            if (instruction.getOpcode() == opcode && instruction instanceof ReferenceInstruction ref
                    && ref.getReference() instanceof FieldReference field && field.getDefiningClass().equals(owner)
                    && field.getName().equals(name) && field.getType().equals(type)) return true;
        }
        return false;
    }

    private static boolean literal(Method method, int value) {
        for (var instruction : method.getImplementation().getInstructions()) {
            if (instruction instanceof NarrowLiteralInstruction literal && literal.getNarrowLiteral() == value) return true;
        }
        return false;
    }
}
