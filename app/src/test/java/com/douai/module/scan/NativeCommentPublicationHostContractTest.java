package com.douai.module.scan;

import com.android.tools.smali.dexlib2.Opcodes;
import com.android.tools.smali.dexlib2.dexbacked.DexBackedDexFile;
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction;
import com.android.tools.smali.dexlib2.iface.reference.StringReference;

import org.junit.BeforeClass;
import org.junit.Test;

import java.io.BufferedInputStream;
import java.io.File;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipFile;

import static org.junit.Assert.*;
import static org.junit.Assume.assumeTrue;

public final class NativeCommentPublicationHostContractTest {
    private static final String APP = "Lcom/ss/android/ugc/aweme/";
    private static final String C = APP + "comment/";
    private static final String PRESENTER = C + "commentinputmanager/presenter/PublishPresenter;";
    private static final String PUBLISH = C + "data/publish/CommentPublishRequest;";
    private static final String REQUEST = APP + "arch/request/Request;";
    private static final String COMMENT = C + "model/Comment;";
    private static final String RESPONSE = APP + "base/api/BaseResponse;";
    private static final String INPUT = C + "commentlist/inputmanager/CommentListInputManagerViewModel;";
    private static final String EDIT = C + "keyboard/refactor/inputbar/edit/BaseInputBarEditViewModel;";
    private static final String MODEL = "LX/0cgk;";
    private static final String STRING = "Ljava/lang/String;";
    private static final String CHECK = "LJIILLIIL(LX/0cgk;)Z";
    private static final String SUBMIT = "LJIJJ(LX/0cgk;)V";
    private static final String BUILD = "LJII(Ljava/lang/Object;)Lio/reactivex/Observable;";
    private static final String SUCCESS = "LJIJI(LX/0cgs;LX/0cgk;)V";
    private static final String FAIL = "LJ(Ljava/lang/Object;Ljava/lang/Throwable;)V";
    private static final Map<String,Set<String>> members = new HashMap<>();
    private static final Map<String,Set<String>> refs = new HashMap<>();

    @BeforeClass public static void readHost() throws Exception {
        String path=System.getenv("DOUAI_TEST_APK");
        assumeTrue(path!=null);
        File apk=new File(path);
        assumeTrue(HostApkTestProfile.profile(apk)==HostAdaptation.PROFILE_417);
        try(ZipFile zip=new ZipFile(apk)){
            read(zip,21,Set.of(PRESENTER,PUBLISH,REQUEST,COMMENT,INPUT,EDIT,MODEL,"LX/0ch8;","LX/0cgs;",
                    "LX/0cAP;","LX/0cSn;","LX/0cgO;","LX/0chp;","LX/0chq;","LX/0cUV;"));
            read(zip,40,Set.of(RESPONSE));
        }
    }

    private static void read(ZipFile apk,int index,Set<String> wanted) throws Exception {
        try(var input=new BufferedInputStream(apk.getInputStream(apk.getEntry("classes"+index+".dex")))){
            for(var type:DexBackedDexFile.fromInputStream(Opcodes.getDefault(),input).getClasses()){
                String owner=type.getType();
                if(!wanted.contains(owner))continue;
                Set<String> names=new HashSet<>();
                assertNull(members.put(owner,names));
                names.add(type.getSuperclass());
                for(var field:type.getFields())names.add(field.getName()+":"+field.getType());
                for(var method:type.getMethods()){
                    String signature=method.getName()+"("+String.join("",method.getParameterTypes())+")"+method.getReturnType();
                    names.add(signature);
                    if(method.getImplementation()==null || owner.equals(COMMENT) || owner.equals(RESPONSE))continue;
                    Set<String> targets=new HashSet<>();
                    for(var ins:method.getImplementation().getInstructions())if(ins instanceof ReferenceInstruction ref){
                        var value=ref.getReference();
                        targets.add(value instanceof StringReference s ? s.getString() : value.toString());
                    }
                    refs.put(owner+"->"+signature,targets);
                }
            }
        }
        for(String name:wanted) assertTrue(name,members.containsKey(name));
    }

    private static void require(String type,String... signatures) {
        for(String signature:signatures)assertTrue(type+"->"+signature,members.get(type).contains(signature));
    }

    private static void uses(String owner,String method,String... expected) {
        Set<String> references=refs.get(owner+"->"+method);
        assertNotNull(owner+"->"+method,references);
        for(String target:expected)assertTrue(owner+"->"+method+" missing "+target,references.contains(target));
    }

    @Test public void sendIconAndKeyboardSupplyTheInputPresenterWithTheSelectedRequest() {
        String click="LJIILIIL(LX/0ch8;)V";
        require(PRESENTER,"f:"+PUBLISH,click);
        require("LX/0ch8;","B:"+STRING);
        uses(INPUT,"eD(Ljava/lang/CharSequence;Ljava/util/List;LX/0chG;)V","send_icon","LX/0cgO;->LJJI(LX/0ch8;)V");
        uses(EDIT,"eI(LX/0KSG;)V","keyboard_send");
        uses("LX/0cgO;","LJJI(LX/0ch8;)V",PRESENTER+"->LJIJJ(LX/0ch8;)V");
        uses(PRESENTER,"LJIJJ(LX/0ch8;)V",PRESENTER+"->"+click);
        uses(PRESENTER,click,"LX/0ch8;->B:"+STRING,PRESENTER+"->f:"+PUBLISH,PUBLISH+"->LJIJJLI(LX/0cgk;)V");
        uses(PUBLISH,"LJIJJLI(LX/0cgk;)V",PUBLISH+"->"+CHECK);
    }

    @Test public void uploadAndDirectPublishUseTheSameModelAndNetworkFactory() {
        require(PUBLISH,CHECK,SUBMIT,BUILD);
        require(MODEL,"n:"+STRING,"p:"+COMMENT,"LIZIZ()"+STRING,"LIZ()"+MODEL);
        uses(PUBLISH,CHECK,"sendRequestWithFakeComment",PUBLISH+"->"+SUBMIT);
        uses("LX/0chp;","onNotify(IJLcom/ss/bduploader/BDVideoInfo;)V",PUBLISH+"->"+SUBMIT);
        uses("LX/0chq;","onNotify(IJLcom/ss/bduploader/BDImageXInfo;)V",PUBLISH+"->"+SUBMIT);
        uses(PUBLISH,SUBMIT,REQUEST+"->LIZLLL(Ljava/lang/Object;Z)Z");
        uses(REQUEST,"LIZLLL(Ljava/lang/Object;Z)Z",REQUEST+"->"+BUILD);
        String root="LJ("+COMMENT+MODEL+")"+STRING,direct="LJFF("+COMMENT+MODEL+")"+STRING;
        require("LX/0cSn;",root,direct);
        uses(PUBLISH,BUILD,MODEL+"->LIZIZ()"+STRING,"LX/0cSn;->"+root,"LX/0cSn;->"+direct);
    }

    @Test public void originalModelAndAcknowledgedCommentSurviveTheResponseBridge() {
        require(PUBLISH,SUCCESS,FAIL);
        uses(PUBLISH,"LIZ(Ljava/lang/Object;Ljava/lang/Object;)V",PUBLISH+"->"+SUCCESS);
        uses(PUBLISH,FAIL,PUBLISH+"->LJIJ(Ljava/lang/Exception;)V");
        uses(PUBLISH,SUCCESS,"LX/0cgs;->comment:"+COMMENT);
        require("LX/0cgs;","LX/0cAP;","comment:"+COMMENT);
        require("LX/0cAP;",RESPONSE);
        require(RESPONSE,"status_code:I");
        require(COMMENT,"awemeId:"+STRING,"cid:"+STRING,"replyId:"+STRING,"replyToReplyId:"+STRING);
    }

    @Test public void retryReadsTheFailedRowsCachedModelAndDispatchesOnThePresentersRequest() {
        String retry="LJIJJLI("+COMMENT+")V";
        String lookup="LJIILLIIL("+COMMENT+")LX/0chP;";
        String submit="LIZLLL(Ljava/lang/Object;Z)Z";
        uses(PRESENTER,retry,"retryToPublish","LX/0cUV;->"+lookup,PRESENTER+"->f:"+PUBLISH,REQUEST+"->"+submit);
        uses("LX/0cUV;",lookup,COMMENT+"->LLIILZL()"+STRING,"LX/0cUZ;->B:LX/0chP;","LX/0cUX;->B:LX/0chP;");
        uses(PUBLISH,submit,REQUEST+"->"+submit);
        uses(REQUEST,submit,REQUEST+"->"+BUILD);
    }
}
