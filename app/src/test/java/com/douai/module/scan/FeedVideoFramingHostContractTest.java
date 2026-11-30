package com.douai.module.scan;

import com.android.tools.smali.dexlib2.AccessFlags;
import com.android.tools.smali.dexlib2.Opcodes;
import com.android.tools.smali.dexlib2.dexbacked.DexBackedDexFile;
import com.android.tools.smali.dexlib2.iface.ClassDef;
import com.android.tools.smali.dexlib2.iface.Field;
import com.android.tools.smali.dexlib2.iface.Method;
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction;
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction;
import com.android.tools.smali.dexlib2.iface.reference.FieldReference;
import com.android.tools.smali.dexlib2.iface.reference.MethodReference;
import com.android.tools.smali.dexlib2.iface.reference.TypeReference;
import java.io.BufferedInputStream;
import java.io.File;
import java.util.List;
import java.util.zip.ZipFile;
import org.junit.Test;
import static org.junit.Assume.assumeTrue;
import static org.junit.Assert.*;

public final class FeedVideoFramingHostContractTest {
    @Test public void host413HasDistinctNativeBlackSpacesAndSelectedVideoRenderer() throws Exception {
        String path = System.getenv("DOUAI_TEST_APK");
        assumeTrue(path != null && new File(path).isFile());
        assumeTrue(HostApkTestProfile.profile(new File(path)) == HostAdaptation.PROFILE_413);
        String feed = "Lcom/ss/android/ugc/aweme/feed/";
        String view = "Landroid/view/View;";
        String panel = feed + "panel/BaseListFragmentPanel;";
        String bottom = feed + "ui/bottom/BottomSpace;";
        String player = feed + "adapter/IFeedPlayerView;";
        try (ZipFile apk = new ZipFile(path)) {
            Method spaces = method(type(apk, 30, panel), "LLLJL");
            assertEquals("V", spaces.getReturnType());
            assertTrue(spaces.getParameterTypes().isEmpty());
            assertTrue(fieldAccess(spaces, panel, "i", view, "IGET_OBJECT"));
            assertTrue(fieldAccess(spaces, panel, "j", bottom, "IGET_OBJECT"));
            assertTrue(calls(spaces, view, "setVisibility"));
            assertTrue(calls(spaces, bottom, "LIZIZ"));
            ClassDef bottomSpace = type(apk, 19, bottom);
            Method visibility = method(bottomSpace, "LIZIZ");
            assertEquals(java.util.List.of("I", "Ljava/lang/String;"), visibility.getParameterTypes());
            assertEquals("V", visibility.getReturnType());
            assertTrue(calls(visibility, view, "setVisibility"));
            assertTrue(calls(method(bottomSpace, "setVisibility"), bottom, "LIZIZ"));

            ClassDef holder = type(apk, 30, feed + "adapter/VideoViewHolder;");
            var params = java.util.stream.StreamSupport.stream(holder.getFields().spliterator(), false)
                    .filter(field -> field.getName().equals("A2")).findFirst().orElseThrow();
            assertEquals(feed + "model/VideoItemParams;", params.getType());
            assertEquals(player, method(holder, "getFeedPlayerView").getReturnType());
            Method renderer = method(type(apk, 24, feed + "ui/FeedVideoPlayerView;"), "getVideoView");
            assertEquals(view, renderer.getReturnType());
            assertTrue(calls(renderer, "LX/0umc;", "getView"));
            Method state = method(type(apk, 46, "LX/1agb;"), "LJJIJIIJIL");
            assertEquals(java.util.List.of("Ljava/lang/String;", "Z"), state.getParameterTypes());
            assertEquals("V", state.getReturnType());
        }
    }

    @Test public void host413MapsTheHolderSurfaceToTheVideoEnginesChildSurface() throws Exception {
        String path = System.getenv("DOUAI_TEST_APK");
        assumeTrue(path != null && new File(path).isFile());
        assumeTrue(HostApkTestProfile.profile(new File(path)) == HostAdaptation.PROFILE_413);
        String renderer = "LX/1UGX;";
        String view = "LX/1UHI;";
        String surface = "Landroid/view/Surface;";
        String holder = "Landroid/view/SurfaceHolder;";
        String control = "Landroid/view/SurfaceControl;";
        String transaction = "Landroid/view/SurfaceControl$Transaction;";
        String registry = "LX/1U7Q;";
        String map = "Ljava/util/concurrent/ConcurrentHashMap;";
        String weakReference = "Ljava/lang/ref/WeakReference;";
        String container = "Lcom/ss/android/ugc/aweme/player/sdk/util/SurfaceControlContainer;";
        String engine = "Lcom/ss/android/ugc/aweme/player/sdk/impl/MTTVideoEngine;";
        String nativeSurfaceInfo = "LX/1U7e;";
        try (ZipFile apk = new ZipFile(path)) {
            DexBackedDexFile playerDex = dex(apk, 42);
            ClassDef outerRenderer = type(playerDex, renderer);
            Method outerSurface = method(outerRenderer, "getSurface");
            assertEquals(surface, outerSurface.getReturnType());
            assertEquals("Landroid/view/SurfaceView;", type(playerDex, view).getSuperclass());
            assertTrue(fieldAccess(method(outerRenderer, "getView"), renderer, "a", view, "IGET_OBJECT"));
            assertTrue(fieldAccess(outerSurface, renderer, "a", view, "IGET_OBJECT"));
            assertTrue(calls(outerSurface, "Lcom/GlobalProxyLancet;", "LJLIL"));
            assertTrue(calls(outerSurface, holder, "getSurface"));
            Method recordOuter = method(type(playerDex, "LX/1U7f;"), "LIZ");
            assertEquals(List.of(holder), recordOuter.getParameterTypes());
            assertTrue(calls(recordOuter, holder, "getSurface"));
            assertTrue(calls(recordOuter, "Landroid/view/SurfaceView;", "getSurfaceControl"));
            assertTrue(creates(recordOuter, nativeSurfaceInfo));

            ClassDef surfaceRegistry = type(playerDex, registry);
            Field lookupTable = field(surfaceRegistry, "LJFF", map);
            assertTrue(AccessFlags.STATIC.isSet(lookupTable.getAccessFlags()));
            assertTrue(AccessFlags.FINAL.isSet(lookupTable.getAccessFlags()));
            Method register = method(surfaceRegistry, "LIZIZ");
            assertEquals(List.of(surface, container), register.getParameterTypes());
            assertEquals("V", register.getReturnType());
            assertTrue(fieldAccess(register, registry, "LJFF", map, "SGET_OBJECT"));
            assertTrue(creates(register, weakReference));
            assertTrue(calls(register, weakReference, "<init>"));
            assertTrue(calls(register, map, "put"));
            Method resolve = method(surfaceRegistry, "LJI");
            assertEquals(List.of(surface), resolve.getParameterTypes());
            assertEquals(surface, resolve.getReturnType());
            assertTrue(fieldAccess(resolve, registry, "LJFF", map, "SGET_OBJECT"));
            assertTrue(calls(resolve, map, "get"));
            assertTrue(calls(resolve, "Ljava/lang/ref/Reference;", "get"));
            assertTrue(calls(resolve, container, "LIZLLL"));

            ClassDef child = type(playerDex, container);
            assertFalse(AccessFlags.STATIC.isSet(field(child, "mSurface", surface).getAccessFlags()));
            assertFalse(AccessFlags.STATIC.isSet(field(child, "LIZ", control).getAccessFlags()));
            for (String flag : List.of("LJ", "LJII")) {
                int access = field(child, flag, "Z").getAccessFlags();
                assertFalse(AccessFlags.STATIC.isSet(access));
                assertTrue(AccessFlags.VOLATILE.isSet(access));
            }
            Method childSurface = method(child, "LIZLLL");
            assertEquals(surface, childSurface.getReturnType());
            assertTrue(fieldAccess(childSurface, container, "mSurface", surface, "IGET_OBJECT"));
            assertTrue(fieldAccess(childSurface, container, "LIZIZ", control, "IGET_OBJECT"));
            Method reparent = method(child, "LIZ");
            assertTrue(fieldAccess(reparent, container, "LIZ", control, "IGET_OBJECT"));
            assertTrue(calls(reparent, transaction, "reparent"));
            assertTrue(fieldAccess(reparent, container, "LJ", "Z", "IPUT_BOOLEAN"));
            assertTrue(fieldAccess(reparent, container, "LJII", "Z", "IPUT_BOOLEAN"));

            Method bind = method(type(playerDex, engine), "setSurfaceHolder");
            assertEquals(List.of(holder), bind.getParameterTypes());
            assertTrue(calls(bind, holder, "getSurface"));
            assertTrue(fieldAccess(bind, engine, "G", container, "IGET_OBJECT"));
            assertTrue(calls(bind, registry, "LJ"));
            assertTrue(fieldAccess(bind, nativeSurfaceInfo, "LIZ", control, "IGET_OBJECT"));
            assertTrue(fieldAccess(bind, container, "LIZ", control, "IPUT_OBJECT"));
            assertTrue(calls(bind, registry, "LIZIZ"));
            assertTrue(calls(bind, container, "LIZLLL"));
            assertTrue(calls(bind, "Lcom/ss/ttvideoengine/TTVideoEngine;", "setSurface"));
        }
    }

    @Test public void ordinaryFeedAdaptsTheSurfaceReturnedByThePlayerAndReadsEncodedVideoDimensions() throws Exception {
        String path=System.getenv("DOUAI_TEST_APK"); assumeTrue(path!=null && new File(path).isFile());
        assumeTrue(HostApkTestProfile.is410(new File(path)));
        String root="Lcom/ss/android/ugc/aweme/feed/", player=root+"adapter/IFeedPlayerView;", video=root+"model/Video;";
        try (ZipFile apk=new ZipFile(path)) {
            ClassDef holder=type(apk,25,root+"adapter/VideoViewHolder;");
            assertEquals(player,method(holder,"getFeedPlayerView").getReturnType());
            assertTrue(calls(method(holder,"LJJZ"),player,"getVideoView"));
            Method surface=method(type(apk,2,root+"ui/FeedVideoPlayerView;"),"getVideoView");
            assertEquals("Landroid/view/View;",surface.getReturnType());
            assertTrue(calls(surface,"LX/0HBK;","getView"));
            Method nativeSize=method(type(apk,25,"LX/0tTc;"),"LJIIZILJ");
            boolean readsWidth=false,readsHeight=false;
            for(var i:nativeSize.getImplementation().getInstructions()) if(i instanceof ReferenceInstruction r
                    && r.getReference() instanceof FieldReference f && video.equals(f.getDefiningClass()) && "I".equals(f.getType())) {
                readsWidth|=f.getName().equals("t");readsHeight|=f.getName().equals("s");
            }
            assertTrue(readsWidth&&readsHeight);
            ClassDef state=type(apk,52,"LX/1h9V;");boolean setter=false;
            for(var m:state.getMethods()) if(m.getName().equals("LJJIJIIJIL")
                    && m.getParameterTypes().equals(java.util.List.of("Ljava/lang/String;","Z")) && "V".equals(m.getReturnType())) setter=true;
            assertTrue(setter);
        }
    }

    @Test public void verticalColouringBuildsSeparateBitmapBandsFromNativeVideoLayoutEdges() throws Exception {
        String path=System.getenv("DOUAI_TEST_APK"); assumeTrue(path!=null && new File(path).isFile());
        assumeTrue(HostApkTestProfile.is410(new File(path)));
        String feed="Lcom/ss/android/ugc/aweme/feed/";
        String group="Landroid/view/ViewGroup;", view="Landroid/view/View;", image="Landroid/widget/ImageView;";
        String presenter=feed+"quick/presenter/FeedFreeSpaceColouringPresenter;";
        String colouring=feed+"ui/colouring/VerticalVideoColouring;";
        String local=feed+"ui/colouring/VerticalVideoLocalColouring;";
        try (ZipFile apk=new ZipFile(path)) {
            Method feedLayer=method(type(apk,7,"LX/0PGt;"),"LIZ");
            assertTrue(creates(feedLayer,"Lcom/ss/android/ugc/aweme/view/MeasureOnceCheckDrawChildRelativeLayout;"));
            assertTrue(literal(feedLayer,0x7f0a3ffa));
            assertTrue(literal(feedLayer,0x7f0a3fac));
            Method lazyViews=method(type(apk,7,"LY/AgS530S0000000_14;"),"inflate$6");
            assertTrue(creates(lazyViews,"Landroid/widget/FrameLayout;"));
            assertTrue(literal(lazyViews,0x7f0a3fac));
            ClassDef p=type(apk,25,presenter);
            Method init=method(p,"<init>");
            assertTrue("Presenter resolves the dedicated full-size colouring container",literal(init,0x7f0a3fac));
            assertTrue(fieldAccess(init,presenter,"coverContainer",group,"IPUT_OBJECT"));
            assertTrue(calls(method(p,"LLLL"),local,"<init>"));
            assertEquals(colouring,type(apk,25,local).getSuperclass());
            ClassDef owner=type(apk,56,colouring);
            for (String[] edge:new String[][]{{"LIZLLL","getTop"},{"LIZJ","getBottom"}}) {
                Method paint=method(owner,edge[0]);
                assertTrue("Band height uses the raw renderer edge: "+edge[0],calls(paint,view,edge[1]));
                assertTrue(calls(paint,view,"getWidth"));
                assertTrue("The band is a plain, separate ImageView: "+edge[0],creates(paint,image));
                assertTrue(calls(paint,image,"setImageDrawable"));
                assertTrue(calls(paint,image,"setScaleType"));
                assertTrue(fieldAccess(paint,"Landroid/widget/FrameLayout$LayoutParams;","gravity","I","IPUT"));
                assertTrue(literal(paint,"getTop".equals(edge[1])?0x31:0x51));
                assertTrue(fieldAccess(paint,colouring,"d",group,"IGET_OBJECT"));
                assertTrue(calls(paint,group,"addView"));
            }
        }
    }

    @Test public void host413BuildsSeparateNativeColourBandsInItsDedicatedOverlay() throws Exception {
        String path = System.getenv("DOUAI_TEST_APK");
        assumeTrue(path != null && new File(path).isFile());
        assumeTrue(HostApkTestProfile.profile(new File(path)) == HostAdaptation.PROFILE_413);
        String feed = "Lcom/ss/android/ugc/aweme/feed/";
        String view = "Landroid/view/View;";
        String group = "Landroid/view/ViewGroup;";
        String image = "Landroid/widget/ImageView;";
        String presenter = feed + "quick/presenter/FeedFreeSpaceColouringPresenter;";
        String colouring = feed + "ui/colouring/VerticalVideoColouring;";
        try (ZipFile apk = new ZipFile(path)) {
            Method overlay = method(type(apk, 23, "LX/055J;"), "LIZ");
            assertTrue(creates(overlay, "Lcom/ss/android/ugc/aweme/view/MeasureOnceCheckDrawChildRelativeLayout;"));
            assertTrue(literal(overlay, 0x7f0a3f3c));
            assertTrue(literal(overlay, 0x7f0a3eed));
            Method inflate = method(type(apk, 23, "LY/AgS546S0000000_2;"), "inflate$6");
            assertTrue(creates(inflate, "Landroid/widget/FrameLayout;"));
            assertTrue(literal(inflate, 0x7f0a3eed));
            Method bind = method(type(apk, 30, feed + "quick/uimodule/FeedRootModule;"), "LJIIIZ");
            assertTrue(literal(bind, 0x7f0a3eed));
            assertTrue(fieldAccess(bind, presenter, "coverContainer", group, "IPUT_OBJECT"));
            ClassDef painter = type(apk, 21, colouring);
            for (String[] edge : new String[][]{{"LIZLLL", "getTop"}, {"LIZJ", "getBottom"}}) {
                Method paint = method(painter, edge[0]);
                assertTrue(calls(paint, view, edge[1]));
                assertTrue(creates(paint, image));
                assertTrue(calls(paint, image, "setImageDrawable"));
                assertTrue(calls(paint, group, "addView"));
            }
        }
    }

    @Test public void host413LandscapeColourUsesTheDedicatedBackgroundImageInTheCardRoot() throws Exception {
        String path = System.getenv("DOUAI_TEST_APK");
        assumeTrue(path != null && new File(path).isFile());
        assumeTrue(HostApkTestProfile.profile(new File(path)) == HostAdaptation.PROFILE_413);
        String feed = "Lcom/ss/android/ugc/aweme/feed/";
        String image = "Landroid/widget/ImageView;";
        String view = "Landroid/view/View;";
        String group = "Landroid/view/ViewGroup;";
        String basePlayer = feed + "ui/BaseFeedPlayerView;";
        String player = feed + "ui/FeedVideoPlayerView;";
        String presenter = feed + "quick/presenter/FeedFreeSpaceColouringPresenter;";
        String horizontal = "LX/0q3X;";
        try (ZipFile apk = new ZipFile(path)) {
            Method root = method(type(apk, 23, "LX/056X;"), "LIZ");
            assertTrue(creates(root, "Lcom/ss/android/ugc/aweme/ad/feed/VideoViewHolderRootView;"));
            assertTrue(literal(root, 0x7f0ad2c7));
            assertTrue(literal(root, 0x7f0a3efe));
            assertTrue(literal(root, 0x52));
            assertTrue(calls(root, group, "addView"));
            assertFalse(literal(root, 0x7f0a3eed));

            Method inflate = method(type(apk, 23, "LY/AgS546S0000000_2;"), "inflate$0");
            assertTrue(literal(inflate, 0x7f0a3efe));
            assertTrue(creates(inflate, "Landroidx/appcompat/widget/AppCompatImageView;"));
            assertTrue(fieldAccess(inflate, "Landroid/widget/ImageView$ScaleType;", "CENTER_CROP",
                    "Landroid/widget/ImageView$ScaleType;", "SGET_OBJECT"));
            assertTrue(calls(inflate, image, "setScaleType"));

            ClassDef nativePresenter = type(apk, 21, presenter);
            Method bind = method(nativePresenter, "onBindSafe");
            assertTrue(calls(bind, basePlayer, "LJII"));
            assertTrue(literal(bind, 0x7f0a3efe));
            assertTrue(fieldAccess(bind, presenter, "bgContainer", image, "IPUT_OBJECT"));
            Method selectPainter = method(nativePresenter, "LLLJ");
            assertTrue(fieldAccess(selectPainter, presenter, "bgContainer", image, "IGET_OBJECT"));
            assertTrue(creates(selectPainter, feed + "ui/colouring/HorizontalVideoLocalColouring;"));
            assertTrue(creates(selectPainter, "LX/0q3Y;"));
            Method paint = method(type(apk, 21, horizontal), "LJ");
            assertTrue(fieldAccess(paint, horizontal, "d", image, "IGET_OBJECT"));
            assertTrue(calls(paint, view, "setBackgroundColor"));
            Method colorCallback = method(type(apk, 21, "Lkotlin/jvm/internal/ALambdaS1820S0200000_27;"), "invoke");
            assertTrue(calls(colorCallback, horizontal, "LJ"));

            ClassDef nativePlayer = type(apk, 24, player);
            assertEquals(basePlayer, nativePlayer.getSuperclass());
            Method preferredBackground = method(nativePlayer, "LJII");
            assertEquals(image, preferredBackground.getReturnType());
            assertTrue(calls(preferredBackground, "LX/0umc;", "LJJII"));
            assertTrue(literal(method(nativePlayer, "LJIIJ"), 0x7f0a3efe));
            ClassDef wrapper = type(apk, 24, "LX/0umf;");
            assertTrue(calls(method(wrapper, "LJJII"), "LX/0umc;", "LJJII"));
            Method choose = method(wrapper, "LJIILJJIL");
            assertTrue(creates(choose, "LX/0umh;"));
            assertTrue(creates(choose, "LX/1UGX;"));
            for (ClassDef renderer : java.util.List.of(type(apk, 24, "LX/0umh;"), type(apk, 42, "LX/1UGX;"))) {
                Method background = method(renderer, "LJJII");
                assertEquals(image, background.getReturnType());
                assertEquals(2, java.util.stream.StreamSupport.stream(
                        background.getImplementation().getInstructions().spliterator(), false).count());
                assertTrue(literal(background, 0));
            }
        }
    }

    private static ClassDef type(ZipFile zip,int n,String name)throws Exception {
        return type(dex(zip,n),name);
    }
    private static DexBackedDexFile dex(ZipFile zip,int n)throws Exception {
        try(var in=new BufferedInputStream(zip.getInputStream(zip.getEntry("classes"+n+".dex")))){
            return DexBackedDexFile.fromInputStream(Opcodes.getDefault(),in);
        }
    }
    private static ClassDef type(DexBackedDexFile dex,String name) {
        for(ClassDef c:dex.getClasses())if(name.equals(c.getType()))return c;
        throw new AssertionError(name);
    }
    private static Field field(ClassDef owner,String name,String type) {
        for(Field field:owner.getFields())if(name.equals(field.getName()) && type.equals(field.getType()))return field;
        throw new AssertionError(owner.getType()+"."+name+":"+type);
    }
    private static Method method(ClassDef c,String name){for(Method m:c.getMethods())if(name.equals(m.getName()))return m;throw new AssertionError(name);}
    private static boolean calls(Method m,String owner,String name){
        for(var i:m.getImplementation().getInstructions())if(i instanceof ReferenceInstruction r && r.getReference() instanceof MethodReference f
                && owner.equals(f.getDefiningClass()) && name.equals(f.getName()))return true;
        return false;
    }
    private static boolean literal(Method method,int value) {
        for(var instruction:method.getImplementation().getInstructions())
            if(instruction instanceof NarrowLiteralInstruction n && n.getNarrowLiteral()==value) return true;
        return false;
    }
    private static boolean creates(Method method,String type) {
        for(var instruction:method.getImplementation().getInstructions())
            if(instruction.getOpcode().name().equals("NEW_INSTANCE") && instruction instanceof ReferenceInstruction r
                    && r.getReference() instanceof TypeReference reference && reference.getType().equals(type)) return true;
        return false;
    }
    private static boolean fieldAccess(Method method,String owner,String name,String type,String opcode) {
        for(var instruction:method.getImplementation().getInstructions())
            if(instruction.getOpcode().name().equals(opcode) && instruction instanceof ReferenceInstruction r
                    && r.getReference() instanceof FieldReference f && f.getDefiningClass().equals(owner)
                    && f.getName().equals(name) && f.getType().equals(type)) return true;
        return false;
    }
}
