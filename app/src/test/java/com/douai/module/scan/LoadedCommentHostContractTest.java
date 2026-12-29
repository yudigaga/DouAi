package com.douai.module.scan;

import static org.junit.Assert.*;
import com.android.tools.smali.dexlib2.Opcodes;
import com.android.tools.smali.dexlib2.dexbacked.DexBackedDexFile;
import com.android.tools.smali.dexlib2.iface.ClassDef;
import com.android.tools.smali.dexlib2.iface.Field;
import com.android.tools.smali.dexlib2.iface.Method;
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction;
import com.android.tools.smali.dexlib2.iface.value.StringEncodedValue;
import java.io.*;
import java.util.*;
import java.util.zip.ZipFile;
import org.junit.*;

/** Checks both renderers in the original 41 APK and the wire name/type of existing ASR text. */
public class LoadedCommentHostContractTest {
    @Test public void modernKmpReadsTheBoundRenderedListAndUsesItsPageAndScrollActions() throws Exception {
        String apk = System.getenv("DOUAI_TEST_APK");
        Assume.assumeNotNull(apk);
        HostAdaptation.Profile profile = HostApkTestProfile.profile(new File(apk));
        Assume.assumeTrue(HostAdaptation.is413Or417(profile));
        boolean host417 = profile == HostAdaptation.PROFILE_417;
        String fragment = "Lcom/ss/android/ugc/aweme/comment/commentlist/kmp/KmpCommentListFragment;";
        String modelPackage = "Lcom/douyin/kmp/comment/comment/commentpanellist/list/";
        String panelVm = modelPackage + "KCmtListPanelViewModel;";
        String listVm = modelPackage + "KCmtListViewModel;";
        String bridge = host417 ? "LX/0MD0;" : "LX/0fe7;", delegate = host417 ? "LX/0MD4;" : "LX/0feU;", mounted = host417 ? "LY/AObjectS83S0210000_11;" : "LX/0g5t;";
        String manager = host417 ? "LX/0e8l;" : "LX/0fbs;", cell = host417 ? "LX/0MEI;" : "LX/0fc1;", row = host417 ? "LX/0e4y;" : "LX/0fB9;";
        String pager = host417 ? "LX/0M2D;" : "LX/0S1E;", proxy = host417 ? "LX/0M2E;" : "LX/0S1D;", pageState = host417 ? "LX/083f;" : "LX/06OZ;";
        String pagerVm = "Lcom/bytedance/kmp/klist/KListViewModel;";
        String lazy = "Lkotlin/Lazy;", list = "Ljava/util/List;", string = "Ljava/lang/String;";
        String scroll = "Landroidx/compose/foundation/lazy/LazyListState;";
        Set<String> wanted = Set.of(fragment, panelVm, listVm, bridge, delegate, mounted, manager, cell,
                row, pager, proxy, pagerVm, pageState, scroll);
        Map<String,ClassDef> classes=new HashMap<>();
        try (ZipFile zip = new ZipFile(apk)) {
            for (String dex : host417 ? List.of("classes5.dex", "classes12.dex", "classes21.dex", "classes39.dex")
                    : List.of("classes7.dex", "classes16.dex", "classes34.dex", "classes43.dex")) {
                try (var in = new BufferedInputStream(zip.getInputStream(zip.getEntry(dex)))) {
                    for (ClassDef cls : DexBackedDexFile.fromInputStream(Opcodes.getDefault(), in).getClasses()) {
                        if (wanted.contains(cls.getType())) classes.put(cls.getType(),
                                com.android.tools.smali.dexlib2.immutable.ImmutableClassDef.of(cls));
                    }
                }
            }
        }
        assertEquals(wanted,classes.keySet());
        assertTrue(hasField(classes.get(fragment),host417 ? "X" : "U",bridge));
        assertTrue(references(declared(classes.get(fragment),host417 ? "GJ" : "mK",string)).stream()
                .anyMatch(ref->ref.endsWith((host417 ? "->getGroupId()" : "->LJIIJ()")+string)));
        declared(classes.get(fragment),"isShowing","Z");
        declared(classes.get(fragment),host417 ? "oy" : "ut","V",host417 ? "LX/0cdZ;" : "LX/0fjv;");
        declared(classes.get(fragment),"onDismiss","V",string);
        for (String method : List.of("onShow","onResume","onPause","onDestroyView")) {
            declared(classes.get(fragment),method,"V");
        }
        assertTrue(hasField(classes.get(bridge),"LIZJ",host417 ? "LX/0MDC;" : "LX/0fBM;"));
        assertTrue(hasField(classes.get(delegate),"LIZIZ",lazy));
        assertTrue(hasField(classes.get(panelVm),"m",listVm));
        assertTrue(hasField(classes.get(panelVm),"D",host417 ? "LX/0MCk;" : "LX/0fBV;"));
        assertTrue(hasField(classes.get(listVm),host417 ? "H0" : "k0",manager));
        assertTrue(hasField(classes.get(listVm),"g",pager));
        Set<String> exposed=references(declared(classes.get(bridge),"LIZJ",list));
        assertTrue(exposed.contains(panelVm+(host417 ? "->D:LX/0MCk;" : "->D:LX/0fBV;")));
        assertTrue(exposed.contains(manager+"->LIZLLL()"+list));
        boolean bound=false;
        for (Method method : classes.get(mounted).getMethods()) {
            if (method.getImplementation()==null) continue;
            Set<String> uses=references(method);
            bound |= host417
                    ? uses.contains(listVm+"->gI()"+manager) && uses.contains(panelVm+"->YH("+manager+")V")
                    : uses.contains(listVm+"->k0:"+manager) && uses.contains(panelVm+"->D:LX/0fBV;");
        }
        assertTrue("Compose must bind the view model's actual row manager",bound);
        declared(classes.get(listVm),host417 ? "pI" : "UF",scroll);
        assertTrue(references(declared(classes.get(scroll),"LIZJ","V","I","I")).contains(scroll+"->LIZLLL(IIZ)V"));
        assertTrue(classes.get(cell).getInterfaces().contains(row));
        for (String flag : List.of("u","z")) assertTrue(hasField(classes.get(cell),flag,"Z"));
        declared(classes.get(row),"getComment","Lcom/ss/android/ugc/aweme/comment/model/Comment;");
        declared(classes.get(manager),"LJIIIZ","V",list);
        declared(classes.get(manager),"LIZ","V","I",host417 ? "LX/0cEm;" : "LX/0fGC;");
        declared(classes.get(manager),"LIZIZ","V","I",list);
        declared(classes.get(manager),"LJIIIIZZ","V","I");
        declared(classes.get(manager),"LJIIJ","V",host417 ? "LX/0cEm;" : "LX/0fGC;");
        declared(classes.get(manager),"LJIIJJI","V","I",host417 ? "LX/0cEm;" : "LX/0fGC;");
        assertTrue(hasField(classes.get(proxy),"b",pager));
        assertTrue(references(declared(classes.get(proxy),"hasMore","Z")).contains(pager+"->hasMore()Z"));
        assertTrue(references(declared(classes.get(proxy),host417 ? "kp" : "tn","V")).contains(pager+(host417 ? "->kp()V" : "->tn()V")));
        assertTrue(hasField(classes.get(pagerVm),"f","Lkotlinx/coroutines/flow/MutableStateFlow;"));
        assertTrue(hasField(classes.get(pageState),host417 ? "C" : "LJ",host417 ? "LX/083X;" : "LX/06OV;"));
        assertTrue(hasField(classes.get(pageState),host417 ? "B" : "LIZLLL",host417 ? "LX/083i;" : "LX/06Oq;"));
        Set<String> loadNext=references(declared(classes.get(pagerVm),host417 ? "kp" : "tn","V"));
        assertTrue(loadNext.contains(host417 ? "LX/083X;->IDLE:LX/083X;" : "LX/06OV;->IDLE:LX/06OV;"));
        assertTrue(loadNext.contains(host417 ? "LX/083X;->LOAD_MORE:LX/083X;" : "LX/06OV;->LOAD_MORE:LX/06OV;"));
    }

    @Test public void modernHostUsesTheNativeRecyclerAndCommentRowContract() throws Exception {
        String apk = System.getenv("DOUAI_TEST_APK");
        Assume.assumeNotNull(apk);
        HostAdaptation.Profile profile = HostApkTestProfile.profile(new File(apk));
        Assume.assumeTrue(HostAdaptation.is413Or417(profile));
        boolean host417 = profile == HostAdaptation.PROFILE_417;
        String commentRoot = "Lcom/ss/android/ugc/aweme/comment/";
        String fragment = commentRoot + "ui/CommentListFragment;";
        String adapter = commentRoot + "adapter/CommentAdapter;";
        String renderer = commentRoot + "commentlist/listcontainer/commentlist/refactor/CommentListRecyclerUiModule;";
        String row = host417 ? "LX/0e4y;" : "LX/0fB9;";
        String comment = commentRoot + "model/Comment;";
        String span = "Lcom/ss/android/ugc/aweme/model/TextExtraStruct;";
        String timer = commentRoot + "adapter/vh/components/spans/CommentTimeCommentSpanDelegate;";
        String audio = commentRoot + "model/CommentAudioStruct;";
        String page = commentRoot + "model/CommentItemList;";
        String fetch = commentRoot + "commentlist/listcontainer/commentlist/CommentListDataFetchHelper;";
        String fetchState = host417 ? "LX/0cTw;" : "LX/0fVq;", registry = host417 ? "LX/0cOD;" : "LX/0fR3;";
        String request = "Lcom/ss/android/ugc/aweme/arch/request/Request;";
        String pageRequest = commentRoot + "data/list/CommentListPageNetRequest;";
        String list = "Ljava/util/List;", string = "Ljava/lang/String;";
        String recycler = "Landroidx/recyclerview/widget/RecyclerView;";
        String accountService = "Lcom/ss/android/ugc/aweme/account/AccountProxyService;";
        String accountUser = "Lcom/ss/android/ugc/aweme/account/service/IAccountUserService;";
        String author = "Lcom/ss/android/ugc/aweme/profile/model/User;";
        Set<String> wanted = new HashSet<>(List.of(fragment, adapter, renderer, row, comment, span, timer, audio, accountService,
                accountUser, page, fetch, fetchState, registry, request));
        if (host417) wanted.add(author);
        Map<String, ClassDef> classes = new HashMap<>();
        try (ZipFile zip = new ZipFile(apk)) {
            for (String dex : host417 ? List.of("classes11.dex", "classes21.dex", "classes27.dex")
                    : List.of("classes16.dex", "classes18.dex")) {
                try (var in = new BufferedInputStream(zip.getInputStream(zip.getEntry(dex)))) {
                    for (ClassDef cls : DexBackedDexFile.fromInputStream(Opcodes.getDefault(), in).getClasses())
                        if (wanted.contains(cls.getType())) classes.put(cls.getType(),
                                com.android.tools.smali.dexlib2.immutable.ImmutableClassDef.of(cls));
                }
            }
        }
        assertEquals(wanted, classes.keySet());
        Method display = declared(classes.get(fragment), host417 ? "LLLFZ" : "LLLIIII", recycler);
        assertTrue(references(display).stream().anyMatch(ref -> ref.endsWith(":" + recycler)));
        declared(classes.get(fragment), "getAwemeId", string);
        declared(classes.get(fragment), "isShowing", "Z");
        for (String lifecycle : List.of("onShow", "onResume", "onPause", "onDestroyView"))
            declared(classes.get(fragment), lifecycle, "V");
        declared(classes.get(fragment), "onDismiss", "V", string);
        assertTrue(references(declared(classes.get(adapter), "getData", list))
                .contains("Lcom/ss/android/ugc/aweme/common/adapter/BaseAdapter;->x:" + list));
        assertTrue(references(declared(classes.get(adapter), "getBasicItemViewType", "I", "I"))
                .contains(list + "->get(I)Ljava/lang/Object;"));
        declared(classes.get(adapter), "LJLIL", "Z");
        assertTrue(references(declared(classes.get(adapter), "setShowFooter", "V", "Z"))
                .contains(commentRoot + "adapter/BaseCommentAdapter;->LJLIL()Z"));
        assertTrue(references(declared(classes.get(adapter), "LJLJI", "V", host417 ? "LX/0cEm;" : "LX/0fGC;"))
                .contains(row + "->getComment()" + comment));
        declared(classes.get(row), "getComment", comment);
        for (String property : List.of("cid", "awemeId", "text", "rootCommentId", "replyId"))
            assertTrue(property, hasField(classes.get(comment), property, string));
        assertEquals("textExtra", wireField(classes.get(comment), "text_extra", list));
        for (String property : List.of("type", "start", "end"))
            assertEquals(property, wireField(classes.get(span), property, "I"));
        var typeCode = declared(classes.get(timer), "type", "I").getImplementation().getInstructions().iterator();
        assertEquals(18, ((NarrowLiteralInstruction) typeCode.next()).getNarrowLiteral());
        assertEquals(com.android.tools.smali.dexlib2.Opcode.RETURN, typeCode.next().getOpcode());
        assertTrue(hasField(classes.get(renderer), "g", "Landroidx/fragment/app/Fragment;"));
        assertTrue(references(declared(classes.get(renderer), host417 ? "LJJL" : "LJJJJLL", "V", list, "Z"))
                .contains(renderer + "->g:Landroidx/fragment/app/Fragment;"));
        assertTrue(references(declared(classes.get(renderer), host417 ? "LJJJLIIL" : "LJJJJL", "V", list, "Z"))
                .stream().anyMatch(ref -> ref.equals(comment + "->getAwemeId()" + string)));
        assertTrue(references(declared(classes.get(comment), host417 ? "LLD" : "LLIIII", audio))
                .contains(comment + "->" + wireField(classes.get(comment), "comment_audio", audio) + ":" + audio));
        assertTrue(references(declared(classes.get(audio), "LIZJ", string))
                .contains(audio + "->" + wireField(classes.get(audio), "asr_text", string) + ":" + string));
        assertTrue(references(declared(classes.get(audio), "LIZLLL", "Z"))
                .contains(audio + "->" + wireField(classes.get(audio), "block_asr_show", "Z") + ":Z"));
        declared(classes.get(registry), "LIZ", "Lcom/ss/android/ugc/aweme/arch/ability/ICmtAbility;",
                "Ljava/lang/Class;", "Landroidx/lifecycle/LifecycleOwner;");
        assertTrue(hasField(classes.get(fetch), "b", "Landroidx/fragment/app/Fragment;"));
        assertTrue(hasField(classes.get(fetchState), "LIZ", pageRequest));
        assertTrue(hasField(classes.get(page), "hasMore", "Z"));
        declared(classes.get(fetch), "LJIIIIZZ", string);
        declared(classes.get(fetch), "LJIIJ", fetchState);
        assertTrue(references(declared(classes.get(fetch), "getData", page)).contains(fetch+"->LJIIJ()"+fetchState));
        assertTrue(references(declared(classes.get(fetch), "loadMore", "V")).contains(page+"->hasMore:Z"));
        declared(classes.get(request), "LJIIIZ", "Z");
        declared(classes.get(accountService), "userService", accountUser);
        declared(classes.get(accountUser), "getCurUserId", string);
        if (host417) {
            declared(classes.get(accountUser), "isLogin", "Z");
            declared(classes.get(accountUser), "getCurSecUserId", string);
            assertTrue(hasField(classes.get(comment), "user", author));
            declared(classes.get(author), "getUid", string);
            declared(classes.get(author), "getNickname", string);
            for (String name : List.of("replyToReplyId", "replyToUserId", "replyToUserName", "replyToReplyCommentText"))
                assertTrue(name, hasField(classes.get(comment), name, string));
        }
    }

    private static String wireField(ClassDef cls, String wireName, String type) {
        for (Field field : cls.getFields()) {
            if (!type.equals(field.getType())) continue;
            for (var annotation : field.getAnnotations()) {
                if (!"Lcom/google/gson/annotations/SerializedName;".equals(annotation.getType())) continue;
                for (var element : annotation.getElements()) {
                    if (element.getName().equals("value") && element.getValue() instanceof StringEncodedValue name
                            && wireName.equals(name.getValue())) return field.getName();
                }
            }
        }
        throw new AssertionError(cls.getType() + " missing wire field " + wireName);
    }

    private static boolean hasField(ClassDef cls, String name, String type) {
        for (Field field : cls.getFields()) if (name.equals(field.getName()) && type.equals(field.getType())) return true;
        return false;
    }

    private static Method declared(ClassDef cls, String name, String result, String... parameters) {
        for (Method method : cls.getMethods()) if (name.equals(method.getName()) && result.equals(method.getReturnType())
                && String.join("", parameters).equals(String.join("", method.getParameterTypes()))) return method;
        throw new AssertionError(cls.getType() + " missing " + name + Arrays.toString(parameters) + result);
    }

    private static Set<String> references(Method method) {
        Set<String> values = new HashSet<>();
        assertNotNull(method.getImplementation());
        for (var instruction : method.getImplementation().getInstructions()) {
            if (instruction instanceof com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction ref)
                values.add(ref.getReference().toString());
        }
        return values;
    }

    @Test public void pinnedReadingPathsAreAvailableInTheOriginalDex() throws Exception {
        String apk=System.getenv("DOUAI_TEST_APK");Assume.assumeNotNull(apk);
        Assume.assumeTrue(HostApkTestProfile.is410(new File(apk)));
        String c="Lcom/ss/android/ugc/aweme/comment/", str="Ljava/lang/String;",list="Ljava/util/List;";
        String nativePanel=c+"ui/CommentListFragment;", kmpPanel=c+"commentlist/kmp/KmpCommentListFragment;",
                render=c+"commentlist/listcontainer/commentlist/refactor/CommentListRecyclerUiModule;",
                comment=c+"model/Comment;", audio=c+"model/CommentAudioStruct;",
                adapter=c+"adapter/CommentAdapter;", lvm="Lcom/douyin/kmp/comment/comment/commentpanellist/list/KCmtListViewModel;",
                pvm="Lcom/douyin/kmp/comment/comment/commentpanellist/list/KCmtListPanelViewModel;",
                lazy="Lkotlin/Lazy;", state="Landroidx/compose/foundation/lazy/LazyListState;",rv="Landroidx/recyclerview/widget/RecyclerView;";
        Map<String,List<String>> methods=new HashMap<>(), fields=new HashMap<>();
        for(String f:new String[]{nativePanel,kmpPanel}) {
            methods.put(f,new ArrayList<>(Arrays.asList("onShow()V","onResume()V","onPause()V","isShowing()Z","pk(LX/11ue;)V","onDismiss("+str+")V","onDestroyView()V")));
        }
        methods.get(nativePanel).add("getAwemeId()"+str);methods.get(nativePanel).add("LLLILZLLLI()"+rv);
        methods.get(kmpPanel).add("zM()"+str);
        methods.put(render,Arrays.asList("LJI(LX/13RB;)V","LJJJJZI("+list+"Z)V","LJJJJLI("+list+"Z)V"));
        methods.put(adapter,Arrays.asList("getData()"+list,"LJZ()Z"));
        String fetch=c+"commentlist/listcontainer/commentlist/CommentListDataFetchHelper;",page=c+"model/CommentItemList;";
        methods.put(fetch,List.of("loadMore()V","getData()"+page,"LJIIIZ()"+str,"LJIIJJI()LX/11oW;"));
        fields.put(fetch,List.of("b:Landroidx/fragment/app/Fragment;"));fields.put(page,List.of("hasMore:Z"));
        fields.put("LX/11oW;",List.of("LIZ:"+c+"data/list/CommentListPageNetRequest;"));
        methods.put("LX/11gi;",List.of("LIZ(Ljava/lang/Class;Landroidx/lifecycle/LifecycleOwner;)Lcom/ss/android/ugc/aweme/arch/ability/ICmtAbility;"));
        methods.put("Lcom/ss/android/ugc/aweme/arch/request/Request;",List.of("LJIIIZ()Z"));
        methods.put("LX/0MZo;",List.of("Wl()V","hasMore()Z"));fields.put("LX/0MZn;",List.of("b:LX/0MZo;"));
        fields.put("Lcom/bytedance/kmp/klist/KListViewModel;",List.of("f:Lkotlinx/coroutines/flow/MutableStateFlow;"));
        fields.put("LX/0MLM;",List.of("LJ:LX/0MfB;"));
        methods.put("LX/13Tl;",Arrays.asList("getComment()"+comment));
        methods.put("LX/0Mey;",Arrays.asList("LJIIJJI("+list+")V"));
        methods.put("LX/0Mh4;",Arrays.asList("LIZ(LX/0Lzw;)V"));
        methods.put("LX/0Mff;",Arrays.asList("LIZLLL()"+list));
        methods.put(lvm,Arrays.asList("YD()"+state));
        methods.put(state,Arrays.asList("LIZLLL(II)V"));
        methods.put(rv,Arrays.asList("getAdapter()Landroidx/recyclerview/widget/RecyclerView$Adapter;","scrollToPosition(I)V"));
        methods.put(lazy,Arrays.asList("isInitialized()Z","getValue()Ljava/lang/Object;"));
        fields.put(render,Arrays.asList("g:Landroidx/fragment/app/Fragment;"));
        fields.put(kmpPanel,Arrays.asList("U:LX/0MbR;"));
        fields.put("LX/0MbR;",Arrays.asList("LIZJ:LX/0Mbd;"));fields.put("LX/0MbU;",Arrays.asList("LIZIZ:"+lazy));
        fields.put(pvm,Arrays.asList("l:"+lvm));fields.put(lvm,Arrays.asList("M:LX/0Mff;"));
        fields.put("LX/0Mff;",Arrays.asList("LIZJ:LX/0MAN;"));fields.put("LX/0Mh4;",Arrays.asList("LIZIZ:LX/0Mbe;"));
        fields.put("LX/0MXK;",Arrays.asList("u:Z","z:Z"));
        String user="Lcom/ss/android/ugc/aweme/profile/model/User;",aweme="Lcom/ss/android/ugc/aweme/feed/model/Aweme;";
        fields.put(comment,Arrays.asList("cid:"+str,"awemeId:"+str,"text:"+str,"rootCommentId:"+str,"replyId:"+str,
                "imageList:"+list,"videoList:"+list,"user:"+user,"diggCount:I","createTime:J","isAuthorDigged:Z",
                "replyToReplyId:"+str,"replyToUserId:"+str,"replyToUserName:"+str,"replyToReplyCommentText:"+str,"awemeOfFavoriteComment:"+aweme));
        methods.put(user,List.of("getUid()"+str,"getNickname()"+str));
        methods.put(aweme,List.of("getAid()"+str,"getAuthorUid()"+str));
        Set<String> wanted=new HashSet<>(methods.keySet());wanted.addAll(fields.keySet());wanted.add(audio);wanted.add("LX/0MhE;");
        try(ZipFile zip=new ZipFile(apk)){
            for(var e:HostApkTestProfile.dexEntries(zip)){
                try(var in=new BufferedInputStream(zip.getInputStream(e))){
                    for(ClassDef d:DexBackedDexFile.fromInputStream(Opcodes.getDefault(),in).getClasses()){
                        String name=d.getType();if(!wanted.remove(name))continue;
                        Set<String> signatures=new HashSet<>();
                        for(Method m:d.getMethods()) signatures.add(m.getName()+"("+String.join("",m.getParameterTypes())+")"+m.getReturnType());
                        for(String s:methods.getOrDefault(name,Collections.emptyList())) assertTrue(name+s,signatures.contains(s));
                        Set<String> fs=new HashSet<>();
                        boolean mapped=false;
                        for(Field f:d.getFields()){
                            fs.add(f.getName()+":"+f.getType());
                            if((name.equals(comment)&&f.getType().equals(audio)) || (name.equals(audio)&&f.getType().equals(str))){
                                for(var a:f.getAnnotations())if(a.getType().equals("Lcom/google/gson/annotations/SerializedName;"))
                                    for(var v:a.getElements())if(v.getName().equals("value") && v.getValue() instanceof StringEncodedValue)
                                        mapped |= (name.equals(comment)?"comment_audio":"asr_text").equals(((StringEncodedValue)v.getValue()).getValue());
                            }
                        }
                        for(String s:fields.getOrDefault(name,Collections.emptyList())) assertTrue(name+s,fs.contains(s));
                        if(name.equals(comment)||name.equals(audio))assertTrue(name+" missing mapped speech field",mapped);
                    }
                }
                if(wanted.isEmpty())break;
            }
        }
        assertTrue("Missing "+wanted,wanted.isEmpty());
    }
}
