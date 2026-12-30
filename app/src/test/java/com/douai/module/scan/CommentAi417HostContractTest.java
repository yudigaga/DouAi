package com.douai.module.scan;

import static com.douai.module.scan.CommentAiRecommendation417HostContractTest.*;
import static com.douai.module.scan.PlaybackReadingHostContractTest.*;
import static org.junit.Assert.*;
import static org.junit.Assume.assumeTrue;

import com.android.tools.smali.dexlib2.iface.ClassDef;
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction;
import java.io.File;
import java.lang.reflect.Modifier;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipFile;
import org.junit.Test;

/** The scene on the composer and the network search_scene have different values in 41.7. */
public final class CommentAi417HostContractTest {
    private static final String APP = "Lcom/ss/android/ugc/aweme/";
    private static final String SERVICE = APP + "c2recommend/commentai/service/C2FeedCommentAiAnalysis";
    private static final String WRAPPER = APP + "comment/aianalysis/AIAnalysisWrapperFragmentV2;";
    private static final String PREFETCH = SERVICE + "SSEPrefetcherImpl;";
    private static final String ARCH = APP + "c2page/common/newarchitecture/";
    private static final String CONTEXT = ARCH + "context/IC2ArchContext;";
    private static final String SSE = ARCH + "ai/BaseSSEResponse;";
    private static final String COMP = APP + "c2page/impl/newarchitecture/C2ComposerImpl;";
    private static final String OWNER = "LX/0hnD;", PARAM = "LX/0hmv;", EVENT = "LX/0hmr;";
    private static final String STR = "Ljava/lang/String;", OBJ = "Ljava/lang/Object;";
    private static final String TEXT = APP + "search/ai/specificbiz/container/card/quick/text/";
    private static final String MSG = TEXT + "model/Message";
    private static final String GSON = "Lcom/google/gson/Gson;";

    @Test public void nativePanelPrefetchDefaultQueryAndManualQuestionUseTheCommentComposer() throws Exception {
        String path = System.getenv("DOUAI_TEST_APK");
        assumeTrue(path != null && HostApkTestProfile.profile(new File(path)) == HostAdaptation.PROFILE_417);
        try (ZipFile zip = new ZipFile(path)) {
            String service = SERVICE + "Service;";
            var entry = read(zip,21,WRAPPER,service);
            method(entry,WRAPPER,"h1","V","LX/0cdZ;","Z");
            method(entry,WRAPPER,"C1","V","Landroidx/fragment/app/FragmentActivity;",STR);
            method(entry,WRAPPER,"setUserVisibleHint","V","Z");
            method(entry,WRAPPER,"onDestroyView","V");
            method(entry,service,"LIZIZ","LX/16DO;","Landroidx/fragment/app/Fragment;",STR);
            containsInClass(entry.get(WRAPPER),APP+"ability/IC2FeedCommentAiAnalysisService;->LIZIZ(Landroidx/fragment/app/Fragment;"+STR+")LX/16DO;");
            containsInClass(entry.get(WRAPPER),
                    APP+"ability/IC2FeedCommentAiAnalysisSSEPrefetcher;->LIZ("+APP+"feed/model/Aweme;"+APP+"ability/CommentAiAnalysisSSEPrefetchParams;)V");
            String actions="LY/AObjectS821S0100000_22;";
            var c2=read(zip,23,PREFETCH,"LX/0iJa;","LX/0hnY;",COMP,actions,"LX/0iJN;");
            method(c2,PREFETCH,"cancel","V");
            method(c2,PREFETCH,"LIZIZ",PREFETCH);
            contains(method(c2,PREFETCH,"LIZ","V",APP+"feed/model/Aweme;",APP+"ability/CommentAiAnalysisSSEPrefetchParams;"),
                    "comment_ai_analysis_v2","conversation_id","conversation_rank");
            method(c2,COMP,"LIZLLL",OBJ,"Ljava/lang/Class;");
            contains(method(c2,"LX/0iJa;","LIZ",STR,CONTEXT),COMP+"->d:LX/0hnY;","LX/0hnY;->LIZIZ()"+STR);
            contains(method(c2,"LX/0hnY;","<clinit>","V"),"COMMENT_AI_ANALYSIS","comment_ai_analysis");
            contains(method(c2,"LX/0iJN;","<clinit>","V"),"comment_ai_analysis_first_default",
                    "trans_layer_panel_ask_ai_first_default","video_summary_button_first_default","player_top_right_first_default");
            containsInClass(c2.get(actions),"LX/0hm3;->v:"+STR, OWNER+"->LIZJ("+PARAM+")V");
            String controller=APP+"c2recommend/commentai/component/CommentAiFragmentStatusControllerComponent;";
            contains(method(read(zip,35,controller),controller,"LJJIII","V","LX/16F0;"),"LX/16EE;","LX/16ED;",
                    "LX/0iJN;->COMMENT_AI_ANALYSIS_FIRST_DEFAULT:LX/0iJN;");
        }
    }

    @Test public void bothPanelKindsOwnTheirComposerAndPrefetchCanBeCancelledPerWork() throws Exception {
        String path = System.getenv("DOUAI_TEST_APK");
        assumeTrue(path != null && HostApkTestProfile.profile(new File(path)) == HostAdaptation.PROFILE_417);
        try (ZipFile zip = new ZipFile(path)) {
            String gallery = "Lcom/bytedance/ies/ugc/aweme/photos/detail/flow/page/viewpager/tab/AiAnalysisContainerFragment;";
            String params = APP + "ability/CommentAiAnalysisSSEPrefetchParams;";
            String page = "LX/16DO;", config = "LX/0cdZ;", adapter = "LX/0dG0;";
            var outer = read(zip,21,WRAPPER,gallery,params,config);
            field(outer,WRAPPER,"h",adapter);
            field(outer,gallery,"d",adapter);
            method(outer,params,"CT",STR);
            method(outer,config,"LJJLIIIJJI",APP+"feed/model/Aweme;");
            contains(method(outer,gallery,"kJ","V",STR),adapter+"->setUserVisibleHint(Z)V");
            contains(method(outer,gallery,"onDestroyView","V"),
                    adapter+"->C1(Landroidx/fragment/app/FragmentActivity;"+STR+")V");
            var pages = read(zip,35,page);
            exposed(pages,page,"d",ARCH+"assemble/IC2Composer;");
            method(pages,page,"setUserVisibleHint","V","Z");
            method(pages,page,"C1","V","Landroidx/fragment/app/FragmentActivity;",STR);
            contains(method(pages,page,"h1","V",config,"Z"),config+"->LJJLIIIJJI()"+APP+"feed/model/Aweme;");
            var c2=read(zip,23,"LX/0hqc;",COMP,"LX/0hnY;");
            exposed(c2,COMP,"d","LX/0hnY;");
            exposed(c2,"LX/0hnY;","COMMENT_AI_ANALYSIS","LX/0hnY;");
            var scoped=method(c2,"LX/0hqc;","LIZ","V",STR);
            assertTrue(Modifier.isStatic(scoped.getAccessFlags()));
            contains(scoped,"Ljava/util/concurrent/ConcurrentHashMap;->remove("+OBJ+")"+OBJ);
        }
    }

    @Test public void nativeRequestCancelsTheComposerRefreshAndClearsSkeletonsBeforeTransport() throws Exception {
        String path = System.getenv("DOUAI_TEST_APK");
        assumeTrue(path != null && HostApkTestProfile.profile(new File(path)) == HostAdaptation.PROFILE_417);
        try (ZipFile zip = new ZipFile(path)) {
            String search = APP + "c2page/impl/newarchitecture/ai/component/SearchAIComponent;";
            String flow = "LX/0hj1;", cards = "LX/0hme;", clear = "LX/0hlu;";
            var types = read(zip,23,OWNER,COMP,flow,search,clear);
            var request = method(types,OWNER,"LIZJ","V",PARAM);
            var initialize = method(types,OWNER,"LJIIJJI","V",PARAM,"Z");
            var composerFlow = method(types,COMP,"LJFF",flow);
            var cancel = method(types,flow,"LLLIILIL","V");
            var component = method(types,OWNER,"LJI",search);
            var controller = method(types,search,"LJJIIJZLJL",cards);
            var constructor = method(types,clear,"<init>","V",cards,"Z");
            for (var member : List.of(composerFlow,cancel,component,controller,constructor)) {
                assertTrue(member.toString(), Modifier.isPublic(member.getAccessFlags()));
                assertFalse(member.toString(), Modifier.isStatic(member.getAccessFlags()));
            }
            assertTrue(types.get(clear).getInterfaces().contains("Ljava/lang/Runnable;"));
            contains(method(types,clear,"run","V"),"clearSkeletonCard","LX/0hno;->LJIIJJI()V");
            var ordered = List.of(initialize.toString(),composerFlow.toString(),cancel.toString(),component.toString(),
                    controller.toString(),constructor.toString(),
                    APP+"base/utils/ThreadUtils;->postOrDirectOnUiThread(Ljava/lang/Runnable;)V",
                    "ai_flower_stream_request_param");
            int next = 0;
            for (var instruction : request.getImplementation().getInstructions()) {
                if (instruction instanceof ReferenceInstruction ref && ordered.get(next).equals(ref.getReference().toString())) {
                    if (++next == ordered.size()) break;
                }
            }
            assertEquals("Unmatched native request sequence " + ordered.subList(next,ordered.size()), ordered.size(), next);
        }
    }

    @Test public void sessionInitializationAndNativeTransportShareTheSameRound() throws Exception {
        String path = System.getenv("DOUAI_TEST_APK");
        assumeTrue(path != null && HostApkTestProfile.profile(new File(path)) == HostAdaptation.PROFILE_417);
        try (ZipFile zip = new ZipFile(path)) {
            var map=read(zip,23,OWNER,PARAM,"LX/0hmN;","LX/0hm5;","LX/0hn8;","LX/0hnG;","LX/0hnF;",
                    "LX/0hqW;","LX/0hnV;","LX/0hnJ;","LX/0hnC;","LX/0hnL;","LX/0hmq;","LX/0hqU;");
            field(map,OWNER,"LIZIZ",CONTEXT);
            field(map,OWNER,"LIZ","LX/0hmN;");
            field(map,"LX/0hmN;","LIZIZ","LX/0hm5;");
            exposed(map,"LX/0hm5;","A","LX/0hn8;");
            field(map,"LX/0hm5;","v",STR);
            exposed(map,"LX/0hn8;","A",PARAM);
            exposed(map,"LX/0hn8;","v",STR);
            exposed(map,"LX/0hn8;","z","I");
            for(String name:new String[]{"v","z","J"}) exposed(map,PARAM,name,STR);
            exposed(map,PARAM,"K","I");
            exposed(map,PARAM,"C","Ljava/util/Map;");
            exposed(map,PARAM,"D","LX/178v;");
            exposed(map,PARAM,"A","Z");
            contains(method(map,OWNER,"LIZJ","V",PARAM),OWNER+"->LJIIJJI("+PARAM+"Z)V");
            contains(method(map,OWNER,"LJIIJJI","V",PARAM,"Z"),OWNER+"->LIZ()V",PARAM+"->J:"+STR,PARAM+"->K:I",
                    PARAM+"->A:Z","LX/0hn8;->z:I");
            contains(method(map,OWNER,"LIZ","V"),OWNER+"->LIZIZ()V");
            method(map,OWNER,"LIZIZ","V");
            method(map,OWNER,"LJIILLIIL","V");
            containsInClass(map.get("LX/0hmq;"),OWNER+"->LJIIL("+EVENT+PARAM+"Z)V");
            contains(method(map,OWNER,"LJIIL","V",EVENT,PARAM,"Z"),"LX/0hn8;->CT("+EVENT+")V",
                    "LX/0hm5;->A:LX/0hn8;","LX/0hnR;->LIZIZ:"+STR);
            method(map,"LX/0hnG;","<init>","V","I",PARAM,STR);
            method(map,"LX/0hnJ;","<init>","V",STR,"I");
            method(map,"LX/0hnV;","<init>","V",STR,"I","Ljava/lang/Throwable;","LX/0hnC;",STR,SSE);
            exposed(map,"LX/0hnC;","TryCatch","LX/0hnC;");
            exposed(map,"LX/0hnL;","AI_CARD","LX/0hnL;");
            for(String evt:new String[]{"LX/0hnG;","LX/0hnF;","LX/0hqW;","LX/0hnV;","LX/0hnJ;"}){
                assertTrue(map.get(evt).getInterfaces().contains(EVENT));
                exposed(map,evt,"v",STR);
                exposed(map,evt,"z","I");
            }
            exposed(map,"LX/0hnF;","A","LX/0hnL;");
            exposed(map,"LX/0hnF;","B",STR);
            containsInClass(map.get("LX/0hqU;"),"LX/0hnF;->A:LX/0hnL;","LX/0hnF;->B:"+STR,"LX/0hqW;->v:"+STR);
        }
    }

    private static void exposed(Map<String,ClassDef> types,String owner,String name,String descriptor){
        assertTrue(owner+name, Modifier.isPublic(field(types,owner,name,descriptor).getAccessFlags()));
    }

    @Test public void nativeDecoderReadsTheCommandAndNestedTextSpans() throws Exception {
        String path = System.getenv("DOUAI_TEST_APK");
        assumeTrue(path != null && HostApkTestProfile.profile(new File(path)) == HostAdaptation.PROFILE_417);
        try (ZipFile zip = new ZipFile(path)) {
            String token="Lcom/google/gson/reflect/TypeToken;",holder=APP+"utils/GsonHolder;";
            var parser=read(zip,40,holder,GSON,token,"LX/1InM;","LX/1Img;","Lcom/google/gson/GsonBuilder;");
            method(parser,holder,"LIZIZ",APP+"utils/GsonProvider;");
            method(parser,GSON,"newBuilder","Lcom/google/gson/GsonBuilder;");
            method(parser,GSON,"fromJson",OBJ,STR,"Ljava/lang/Class;");
            field(parser,GSON,"constructorConstructor","LX/1InM;");
            method(parser,token,"get",token,"Ljava/lang/Class;");
            method(parser,"LX/1InM;","LIZ","LX/1Img;",token);
            method(parser,"LX/1Img;","LIZ",OBJ);
            String factory="Lcom/ss/ugc/android/cachalot/common/CachalotBusinessDataItemTypeAdapterFactory;";
            method(read(zip,22,factory),factory,"<init>","V");
            String dataType=TEXT+"SearchAiTextDataType;";
            var data=read(zip,2,dataType);
            method(data,dataType,"LIZ",dataType);
            contains(method(data,dataType,"getType",STR),"999670");
            String cards=TEXT+"AiStreamTextCardFactory;", command=APP+"search/ai/specificbiz/bizmodule/chat/data/AiStreamCommand";
            String viewModel=APP+"search/ai/specificbiz/bizmodule/content/stream/SearchAiContentStreamViewModel;";
            var types=read(zip,35,cards,MSG+";",MSG+"$Display;","LX/15GH;","LX/15Cp;",viewModel,
                    command+";",command+"Data;",TEXT+"model/AiTextModel;");
            method(types,cards,"LIZLLL",cards);
            contains(method(types,cards,"getCardType",STR),"737614");
            containsInClass(types.get(viewModel),"LX/0hnR;->LIZIZ:"+STR, command+"Data;");
            field(types,command+"Data;","data","Ljava/util/concurrent/CopyOnWriteArrayList;");
            field(types,command+";","display","Lcom/google/gson/JsonObject;");
            field(types,command+";","containerInfo",APP+"discover/ui/feedcontainer/SearchFeedModel;");
            field(types,TEXT+"model/AiTextModel;","cardData",TEXT+"model/CardData;");
            encoded(field(types,MSG+";","v",MSG+"$Display;"),"display");
            encoded(field(types,MSG+"$Display;","z","Ljava/util/List;"),"generation_spans");
            encoded(field(types,"LX/15GH;","K","LX/15Cp;"),"text");
            encoded(field(types,"LX/15Cp;","v",STR),"content");
        }
    }
}
