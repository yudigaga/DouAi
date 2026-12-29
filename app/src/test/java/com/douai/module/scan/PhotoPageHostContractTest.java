package com.douai.module.scan;

import static org.junit.Assert.*;

import com.android.tools.smali.dexlib2.Opcodes;
import com.android.tools.smali.dexlib2.dexbacked.DexBackedDexFile;
import com.android.tools.smali.dexlib2.iface.ClassDef;
import com.android.tools.smali.dexlib2.iface.Method;
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction;
import java.io.BufferedInputStream;
import java.io.File;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipFile;
import org.junit.Assume;
import org.junit.Test;

public final class PhotoPageHostContractTest {
    @Test public void boundPhotoPagesExposeTheLogicalIndexDragStateAndImmediatePageCommand() throws Exception {
        String apk = System.getenv("DOUAI_TEST_APK");
        Assume.assumeNotNull(apk);
        HostAdaptation.Profile profile = HostApkTestProfile.profile(new File(apk));
        Assume.assumeTrue(HostAdaptation.is413Or417(profile));
        boolean newer = profile == HostAdaptation.PROFILE_417;
        String app = "Lcom/ss/android/ugc/aweme/", horizon = "Lcom/bytedance/android/horizon/";
        String holder = app + "feed/adapter/VideoViewHolder;", work = app + "feed/model/Aweme;";
        String image = "Lcom/ss/ugc/aweme/ImageUrlStruct;";
        String vm = "Lcom/bytedance/ies/ugc/aweme/photos/vm/IFeedSlidesPhotosVM;";
        String live = horizon + "vm/HorizonLiveData;", item = horizon + "viewmodel/HorizonItemViewModel;";
        String pager = horizon + "view/HorizonViewPager;", basePager = horizon + "view/HandyViewPager;";
        String control = newer ? "LX/10Uj;" : "LX/16VP;";
        String view = newer ? "LX/10U2;" : "LX/16UN;", base = newer ? "LX/10U3;" : "LX/16UO;";
        String params = newer ? "LX/10NS;" : "LX/16Ol;", clip = newer ? "LX/11hr;" : "LX/16Vf;";
        String page = newer ? "LX/10SZ;" : "LX/16Sv;", adapter = newer ? "LX/10U7;" : "LX/16UP;";
        String struct = "struct:" + horizon + "base/model/IHorizonStruct;";
        String bind = "instantiateItem(Landroid/view/ViewGroup;I)Ljava/lang/Object;";
        String release = "destroyItem(Landroid/view/ViewGroup;ILjava/lang/Object;)V";
        String select = newer ? "LJLL(IJZ)V" : "LLIIII(IJZ)V", drag = newer ? "gI()Z" : "PF()Z";
        Map<String, List<String>> contracts = Map.ofEntries(
                Map.entry(app + "detail/ui/DetailActivity;", List.of("dispatchTouchEvent(Landroid/view/MotionEvent;)Z")),
                Map.entry(holder, List.of("getAweme()" + work, "getFeedSlidesPhotosVM()" + vm)),
                Map.entry(work, List.of("getAid()Ljava/lang/String;", "getAd()Z", "isLive()Z", "images:Ljava/util/List;")),
                Map.entry(image, List.of("clipType:I", "livePhotoType:I", "video:" + app + "feed/model/Video;", "uri:Ljava/lang/String;")),
                Map.entry(vm, List.of("getCurrentHorizonView()" + live)),
                Map.entry(live, List.of("getValue()Ljava/lang/Object;")),
                Map.entry(base, List.of("getClipCount()I", "getCurrentPosition()I", "A:" + item, "C:" + pager,
                        "getCurrentViewHolder()" + page)),
                Map.entry(page, List.of("position:I", "originPos:I", struct)),
                Map.entry(adapter, List.of(bind, release)),
                Map.entry(view, List.of("I:" + params, select)),
                Map.entry(params, List.of("LJI:" + app + "horizon/api/ICommonHorizonView;", "LIZLLL:" + work, "LJ:Ljava/util/List;")),
                Map.entry(clip, List.of("aweme:" + work, "urlStruct:" + image)),
                Map.entry(item, List.of(drag, "getCurrentPosition()I")),
                Map.entry(pager, List.of()), Map.entry(control, List.of("getHorizonScrollState()I", "getActivePointerId()I")),
                Map.entry(basePager, List.of("getCurrentItem()I")));
        Map<String, ClassDef> classes = new HashMap<>();
        try (ZipFile zip = new ZipFile(apk)) {
            for (int dex : newer ? List.of(23, 24, 33, 43) : List.of(13, 19, 21, 30, 43)) {
                try (var stream = new BufferedInputStream(zip.getInputStream(zip.getEntry("classes" + dex + ".dex")))) {
                    for (ClassDef def : DexBackedDexFile.fromInputStream(Opcodes.getDefault(), stream).getClasses()) {
                        if (contracts.containsKey(def.getType())) classes.put(def.getType(), def);
                    }
                }
            }
        }
        assertEquals(contracts.keySet(), classes.keySet());
        assertEquals(base, classes.get(view).getSuperclass());
        assertEquals(control, classes.get(pager).getSuperclass());
        assertEquals(basePager, classes.get(control).getSuperclass());
        contracts.forEach((name, required) -> {
            ClassDef cls = classes.get(name);
            Set<String> members = new HashSet<>();
            for (var field : cls.getInstanceFields()) members.add(field.getName() + ":" + field.getType());
            for (Method method : cls.getVirtualMethods()) {
                String signature = method.getName() + "(" + String.join("", method.getParameterTypes()) + ")" + method.getReturnType();
                members.add(signature);
                if (name.equals(item) && signature.equals(drag)) {
                    assertTrue(references(method, "->hasDragByUser:"));
                } else if (name.equals(view) && signature.equals(select)) {
                    assertTrue(references(method, newer ? "->O(IJZZZ)V" : "->S(IJZZZ)V"));
                } else if (name.equals(adapter) && signature.equals(bind)) {
                    assertTrue(references(method, adapter + "->LJIIJ(I)I"));
                    for (String field : contracts.get(page)) assertTrue(references(method, page + "->" + field));
                } else if (name.equals(adapter) && signature.equals(release)) {
                    assertTrue(references(method, page + "->" + struct));
                }
            }
            for (String expected : required) assertTrue(name + "->" + expected, members.contains(expected));
        });
    }

    private static boolean references(Method method, String fragment) {
        for (var instruction : method.getImplementation().getInstructions()) {
            if (instruction instanceof ReferenceInstruction ref && ref.getReference().toString().contains(fragment)) return true;
        }
        return false;
    }
}
