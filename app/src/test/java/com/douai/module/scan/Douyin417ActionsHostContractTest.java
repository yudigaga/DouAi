package com.douai.module.scan;

import com.android.tools.smali.dexlib2.Opcodes;
import com.android.tools.smali.dexlib2.dexbacked.DexBackedDexFile;
import com.android.tools.smali.dexlib2.iface.ClassDef;
import com.android.tools.smali.dexlib2.iface.Method;
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction;
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef;

import org.junit.BeforeClass;
import org.junit.Test;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipFile;

import static org.junit.Assert.*;
import static org.junit.Assume.assumeTrue;

public final class Douyin417ActionsHostContractTest {
    private static final Map<String, ClassDef> TYPES = new HashMap<>();
    private static final Map<String, HostRule> RULES = new HashMap<>();

    @BeforeClass public static void readActions() throws Exception {
        String configured = System.getenv("DOUAI_TEST_APK");
        assumeTrue(configured != null);
        File apk = new File(configured);
        assumeTrue(HostApkTestProfile.profile(apk) == HostAdaptation.PROFILE_417);
        Set<String> ids = Set.of("digg_core_presenter_bind", "digg_view_model_like", "digg_view_model_state",
                "adv_ui_publish_attach", "adv_profile_render", "adv_profile_own", "adv_profile_root", "adv_profile_number");
        try (FileInputStream input = new FileInputStream(HostApkTestProfile.rulesFile(apk))) {
            for (HostRule rule : HostRuleSet.parse(input).getRules()) {
                if (ids.contains(rule.getId())) RULES.put(rule.getId(), rule);
            }
        }
        assertEquals(ids, RULES.keySet());
        try (ZipFile archive = new ZipFile(apk)) {
            for (int index : List.of(27, 32, 46, 51)) {
                try (var input = new BufferedInputStream(archive.getInputStream(archive.getEntry("classes" + index + ".dex")))) {
                    for (ClassDef type : DexBackedDexFile.fromInputStream(Opcodes.getDefault(), input).getClasses()) {
                        for (HostRule rule : RULES.values()) {
                            if (type.getType().equals(rule.getClassDescriptor())) {
                                TYPES.put(rule.getId(), ImmutableClassDef.of(type));
                            }
                        }
                    }
                }
            }
        }
        assertEquals(ids, TYPES.keySet());
    }

    @Test public void presenterBindsTheSameViewModelThatChecksLoginBeforeLiking() {
        String getter = HostResourceProfile.diggViewModelGetter(HostAdaptation.PROFILE_417);
        ClassDef presenter = TYPES.get("digg_core_presenter_bind");
        String model = TYPES.get("digg_view_model_state").getType();
        assertEquals(model, TYPES.get("digg_view_model_like").getType());
        assertReference("digg_core_presenter_bind", presenter.getSuperclass() + "->" + getter + "()" + model);
        assertReference("digg_view_model_like", model + "->b:Lcom/ss/android/ugc/aweme/feed/model/Aweme;");
        assertReference("digg_view_model_like", "Lcom/ss/android/ugc/aweme/account/service/IAccountUserService;->isLogin()Z");
    }

    @Test public void publishButtonIsTheNativeBottomTabWithAnAttachCallback() {
        assertEquals("Lcom/ss/android/ugc/aweme/homepage/tab/ui/bottom/BottomTab;",
                TYPES.get("adv_ui_publish_attach").getSuperclass());
        assertEquals("onAttachedToWindow", target("adv_ui_publish_attach").getName());
    }

    @Test public void ownProfileUsesDynamicNumberViewsDistinctFromLabels() {
        String area = TYPES.get("adv_profile_render").getType();
        assertEquals(TYPES.get("adv_profile_own").getType(), TYPES.get("adv_profile_render").getSuperclass());
        assertReference("adv_profile_own", "Lcom/ss/android/ugc/aweme/profile/panda/core/PandaZoo;->a:Z");
        assertReference("adv_profile_root", area + "->e:Landroid/view/ViewGroup;");
        assertReference("adv_profile_render", area + "->i:Ljava/util/concurrent/ConcurrentHashMap;");
        assertReference("adv_profile_render", "Lcom/ss/android/ugc/aweme/profile/model/ProfileCountItem;->LJ()Ljava/lang/Integer;");
        String item = TYPES.get("adv_profile_number").getType();
        assertReference("adv_profile_render", item + "->setNumber(Ljava/lang/CharSequence;)V");
        assertReference("adv_profile_number", item + "->e:Landroid/widget/TextView;");
    }

    private static Method target(String id) {
        HostRule rule = RULES.get(id);
        for (Method method : TYPES.get(id).getMethods()) {
            String descriptor = "(" + String.join("", method.getParameterTypes()) + ")" + method.getReturnType();
            if (descriptor.equals(rule.getMethodDescriptor()) && method.getName().equals(rule.getMethodName())) {
                assertNotNull(id, method.getImplementation());
                return method;
            }
        }
        throw new AssertionError("Missing original action " + id);
    }

    private static void assertReference(String id, String expected) {
        for (var instruction : target(id).getImplementation().getInstructions()) {
            if (instruction instanceof ReferenceInstruction ref && expected.equals(ref.getReference().toString())) return;
        }
        fail(id + " missing " + expected);
    }
}
