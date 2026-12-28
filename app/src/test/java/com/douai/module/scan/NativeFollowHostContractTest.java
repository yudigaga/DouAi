package com.douai.module.scan;

import com.android.tools.smali.dexlib2.Opcodes;
import com.android.tools.smali.dexlib2.dexbacked.DexBackedDexFile;
import com.android.tools.smali.dexlib2.iface.ClassDef;
import com.android.tools.smali.dexlib2.iface.Method;
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction;
import org.junit.Test;

import java.io.BufferedInputStream;
import java.io.File;
import java.util.HashSet;
import java.util.Set;
import java.util.zip.ZipFile;

import static org.junit.Assert.*;
import static org.junit.Assume.assumeTrue;

public final class NativeFollowHostContractTest {
    private static final String APP = "Lcom/ss/android/ugc/aweme/";
    private static final String FEED = APP + "feed/";
    private static final String AVATAR = FEED + "quick/presenter/FeedAvatarPresenter";
    private static final String PANEL = FEED + "panel/BaseListFragmentPanel;";
    private static final String EVENT = FEED + "event/VideoEvent;";
    private static final String ITEM = FEED + "model/Aweme;";
    private static final String USER = APP + "profile/model/User;";
    private static final String STATUS = APP + "profile/model/FollowStatus;";
    private static final String STRING = "Ljava/lang/String;";
    private static final String CENTER = APP + "arch/widgets/base/DataCenter;";
    private static final String SEND = "LJIIJJI(LX/0pcl;)Z";
    private static final String POST = "aI(Ljava/lang/Object;" + STRING + ")V";
    private static final String CANCEL = "LLZZJLIL(" + ITEM + STRING + STRING + "Ljava/util/Map;LX/0n39;Ljava/lang/Boolean;)V";

    @Test public void feedRequestsReachTheTypedPresenterAndOnlySuccessfulResultsCarryStatus() throws Exception {
        String path = System.getenv("DOUAI_TEST_APK");
        assumeTrue(path != null);
        File apk = new File(path);
        assumeTrue(HostApkTestProfile.profile(apk) == HostAdaptation.PROFILE_417);
        try (ZipFile zip = new ZipFile(apk)) {
            check(zip,19,FEED+"quick/presenter/FeedAsyncPresenter;","h:"+ITEM,"m:"+CENTER);
            check(zip,24,ITEM,"getAid()"+STRING,"author:"+USER,"getIsAdAweme()Z");
            check(zip,26,"LX/0n39;","LIZ:"+ITEM,"LIZIZ:"+STRING,"LIZJ:"+STRING);
            check(zip,27,USER,"getUid()"+STRING,"getSecUid()"+STRING);
            check(zip,27,STATUS,"LJLZ()"+STRING,"LJLLLL()"+STRING,"LJLJLJ()"+STRING,"getFollowStatus()I","LJZL()Z");
            check(zip,27,"LX/0pcl;","LIZ:"+STRING,"LIZIZ:"+STRING,"LIZJ:I","LJI:"+STRING,
                    "LJII:"+STRING,"LJIIIIZZ:"+ITEM,"LJIIIZ:"+STRING);
            check(zip,27,"LX/0pcg;",SEND,"g:LX/0pcl;","onSuccess()V","onFailed(Ljava/lang/Exception;)V",
                    "onSuccess()V=>LX/0pcQ;->LJI("+STATUS+")V",
                    "onFailed(Ljava/lang/Exception;)V=>LX/0pcQ;->LJJIIJZLJL(Ljava/lang/Exception;)V");
            check(zip,31,APP+"common/BaseModel;","getData()Ljava/lang/Object;");
            check(zip,32,APP+"common/BasePresenter;","mView:LX/1VzE;","mModel:"+APP+"common/BaseModel;");
            check(zip,33,CENTER,POST);
            check(zip,33,EVENT,"type:I","from:"+STRING,"param:Ljava/lang/Object;","followFromAvatar:Z","enterMethod:"+STRING);
            check(zip,33,PANEL,"H:LX/1VzA;","getEventType()"+STRING,"LLLLIIIILLL("+EVENT+")V=>LX/0pcg;->"+SEND,
                    CANCEL+"=>LX/0pcg;->"+SEND);
            check(zip,33,"LX/11yN;","a:"+PANEL,"b:"+ITEM,"d:"+STRING,"e:"+EVENT,"h:"+STRING,
                    "onResultOK()V=>LX/0pcg;->"+SEND,"onResultCancelled(Landroid/os/Bundle;)V");
            check(zip,40,APP+"base/api/BaseResponse;","status_code:I");
            check(zip,44,FEED+"panel/FullFeedFragmentPanel;","onMaskLayerCancelFollowEvent(LX/0n39;)V=>"+PANEL+"->"+CANCEL);
            check(zip,46,AVATAR+";","C:Landroid/widget/RelativeLayout;","LJJLIIIJ(Landroid/view/View;)V=>"+AVATAR
                    +";->LJJLIIIJJI("+STRING+")Z","LJJLIIIJJI("+STRING+")Z=>"+CENTER+"->"+POST);
            check(zip,46,AVATAR+"$observeVM$8;","a:"+AVATAR+";","LIZ(Ljava/lang/Object;)V=>"+CENTER+"->"+POST);
        }
    }

    private DexBackedDexFile current;
    private int currentDex;

    private void check(ZipFile zip, int dex, String type, String... required) throws Exception {
        Set<String> missing = new HashSet<>(Set.of(required));
        if (currentDex != dex) {
            try (var in = new BufferedInputStream(zip.getInputStream(zip.getEntry("classes"+dex+".dex")))) {
                current = DexBackedDexFile.fromInputStream(Opcodes.getDefault(),in);
                currentDex = dex;
            }
        }
        for (ClassDef owner : current.getClasses()) {
            if (!type.equals(owner.getType())) continue;
            for (var field : owner.getFields()) missing.remove(field.getName()+":"+field.getType());
            for (Method method : owner.getMethods()) {
                String signature = method.getName()+"("+String.join("",method.getParameterTypes())+")"+method.getReturnType();
                missing.remove(signature);
                if (method.getImplementation() == null || missing.stream().noneMatch(s -> s.startsWith(signature+"=>"))) continue;
                for (var instruction : method.getImplementation().getInstructions()) {
                    if (instruction instanceof ReferenceInstruction ref)
                        missing.remove(signature+"=>"+ref.getReference().toString());
                }
            }
            break;
        }
        assertTrue(type+" missing "+missing,missing.isEmpty());
    }
}
