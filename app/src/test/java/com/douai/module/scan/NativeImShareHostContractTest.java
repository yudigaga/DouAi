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
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipFile;

import static org.junit.Assert.*;
import static org.junit.Assume.assumeTrue;

public final class NativeImShareHostContractTest {
    private static final String APP = "Lcom/ss/android/ugc/aweme/";
    private static final String IM = "Lcom/bytedance/im/core/model/";
    private static final String MSG = IM + "Message;", CONV = IM + "Conversation;", ERROR = IM + "IMError;";
    private static final String PANEL = APP + "im/sdk/share/panel/SharePanelWidget;";
    private static final String SEND = "LY/Ad8S510S0300000_45;";
    private static final String PKG = APP + "sharer/ui/SharePackage;";
    private static final String CONTENT = APP + "im/sdk/chat/model/ShareAwemeContent;";
    private static final String RECEIVER = APP + "im/service/model/IMContact;";
    private static final String CALLBACK = APP + "im/service/share/callback/IImShareCallback;";
    private static final String HANDLER = "Lcom/bytedance/im/core/internal/link/handler/sendmsg/SendMsgHandler;";
    private static final String STR = "Ljava/lang/String;", LIST = "Ljava/util/List;";
    private static final String PIPE = "(Ljava/lang/Object;LX/1V30;)Lio/reactivex/Observable;";
    private static final String HEAD = APP + "im/sdk/share/panel/";
    private static final String AVATAR = APP + "base/ui/AvatarImageView;";
    private static final String VIEW_MODEL = HEAD + "viewmodel/SharePanelViewModel;";
    private static final String CONTACT_USER = APP + "im/service/model/IMUser;";
    private static final String CHAT = "Lcom/bytedance/ies/im/core/api/client/ConversationModel$Companion;";
    private static final Map<String, Set<String>> members = new HashMap<>();
    private static final Map<String, Set<String>> calls = new HashMap<>();

    @BeforeClass public static void readOriginalDex() throws Exception {
        String path = System.getenv("DOUAI_TEST_APK");
        assumeTrue(path != null);
        File apk = new File(path);
        assumeTrue(HostApkTestProfile.profile(apk) == HostAdaptation.PROFILE_417);
        try (ZipFile zip = new ZipFile(apk)) {
            read(zip, 13, Set.of(HEAD + "viewholder/SharePanelHeadViewHolder;", HEAD + "viewholder/BaseSharePanelViewHolder;",
                    HEAD + "adapter/v2/viewholder/SharePanelHeadViewHolder;", HEAD + "adapter/v2/viewholder/BaseSharePanelViewHolder;",
                    VIEW_MODEL));
            read(zip, 24, Set.of(MSG, CHAT, HANDLER, "LX/0jHI;", "LX/0jIS;", "LX/0jBQ;", "LX/0jBR;", "LX/0jBF;"));
            read(zip, 27, Set.of(CONTACT_USER));
            read(zip, 30, Set.of(CONTENT, APP + "im/sdk/chat/model/SharePictureContent;"));
            read(zip, 31, Set.of(PKG, "LX/0y6l;", "LY/AkS1296S0200000_30;", "LX/0xtm;",
                    APP + "shareplatform/ui/ShareChannelPresenter;", APP + "shareplatform/root/ShareChannelModel;",
                    APP + "sharer/panelmodel/base/ChannelPresenter;", APP + "sharePlatformApi/ChannelKey;"));
            read(zip, 41, Set.of("LX/1Kh9;"));
            read(zip, 46, Set.of(PANEL, SEND, "LX/1V3Q;", "LX/1W2l;", "LX/1V38;", "LX/1V30;", "LX/1V3B;",
                    "LX/1V2z;", "LX/1Vze;", "LX/1W4x;", "LX/1W4y;", APP + "utils/ACListenerS618S0100000_45;"));
        }
    }

    @Test public void bothShareAvatarBindersResolveAnImUserAndTheActualSharePackage() {
        has(MSG, "sender:J");
        has(VIEW_MODEL, "f:" + PKG);
        has(CONTACT_USER, "uid:" + STR, "getUidS()" + STR);
        uses(CONTACT_USER + "->getUidS()" + STR, CONTACT_USER + "->uid:" + STR);
        has(CHAT, "LIZIZ(" + STR + ")" + STR);
        for (boolean modern : List.of(false, true)) {
            String parent = HEAD + (modern ? "adapter/v2/" : "") + "viewholder/";
            String holder = parent + "SharePanelHeadViewHolder;";
            String base = parent + "BaseSharePanelViewHolder;";
            String bind = (modern ? "B3" : "A3") + "(" + RECEIVER + ")V";
            has(base, (modern ? "b:" : "d:") + RECEIVER, (modern ? "d:" : "a:") + VIEW_MODEL);
            has(holder, base, bind, "f:" + AVATAR);
            uses(holder + "->" + bind, CHAT + "->LIZIZ(" + STR + ")" + STR);
        }
    }

    private static void read(ZipFile zip, int dex, Set<String> needed) throws Exception {
        try (var input = new BufferedInputStream(zip.getInputStream(zip.getEntry("classes" + dex + ".dex")))) {
            for (var type : DexBackedDexFile.fromInputStream(Opcodes.getDefault(), input).getClasses()) {
                String owner = type.getType();
                if (!needed.contains(owner)) continue;
                Set<String> signatures = new HashSet<>();
                signatures.add(type.getSuperclass());
                for (var field : type.getFields()) signatures.add(field.getName() + ":" + field.getType());
                for (var method : type.getMethods()) {
                    String name = method.getName() + "(" + String.join("", method.getParameterTypes()) + ")" + method.getReturnType();
                    signatures.add(name);
                    if (method.getImplementation() == null) continue;
                    Set<String> references = new HashSet<>();
                    for (var instruction : method.getImplementation().getInstructions()) {
                        if (instruction instanceof ReferenceInstruction ref)
                            references.add(ref.getReference() instanceof StringReference text ? text.getString() : ref.getReference().toString());
                    }
                    calls.put(owner + "->" + name, references);
                }
                assertNull(members.put(owner, signatures));
            }
        }
        for (String owner : needed) assertTrue(owner, members.containsKey(owner));
    }

    private static void has(String type, String... signatures) {
        for (String name : signatures) assertTrue(type + "->" + name, members.get(type).contains(name));
    }

    private static void uses(String method, String... references) {
        assertNotNull(method, calls.get(method));
        for (String ref : references) assertTrue(method + " references " + ref, calls.get(method).contains(ref));
    }

    @Test public void externalChannelClickHoldsTheBoundWorkBeforeSdkHandoff() {
        String model = APP + "shareplatform/root/ShareChannelModel;";
        String presenter = APP + "shareplatform/ui/ShareChannelPresenter;";
        String base = APP + "sharer/panelmodel/base/ChannelPresenter;";
        String callback = "LY/AkS1296S0200000_30;";
        String channel = APP + "sharePlatformApi/ChannelKey;";
        has(base, "model:" + APP + "sharer/panelmodel/base/ChannelModel;");
        has(model, "q:LX/0xu4;", "LJJ()" + PKG);
        has("LX/0xtm;", "LJIIIZ()" + APP + "feed/model/Aweme;");
        has(channel, "getValue()" + STR);
        uses(channel + "-><clinit>()V", "copy", "token", "weixin", "weixin_moments", "qq", "qzone", "weibo");
        has(callback, "$t:I", "l0:Ljava/lang/Object;", "l1:Ljava/lang/Object;");
        uses(presenter + "->onBind(" + APP + "kiwi/model/QModel;)V", callback + "-><init>(Ljava/lang/Object;Ljava/lang/Object;I)V");
        uses(callback + "->LIZ()V", model + "->LJJ()" + PKG, base + "->LLLJL()Z",
                APP + "sharer/panelmodel/base/ChannelModel;->LJIIIIZZ()LX/0xrz;");
    }

    @Test public void manualSendPassesThePanelAndSelectionThroughThePermissionCheck() {
        String confirm = "LJIIIIZZ(" + LIST + ")V";
        has(PANEL, "b:LX/1V3Q;", confirm);
        has("LX/1V3Q;", "LX/1W2l;");
        has("LX/1W2l;", "LIZ:" + PKG);
        uses(APP + "utils/ACListenerS618S0100000_45;->doClick(Landroid/view/View;)V", PANEL + "->LJ()V");
        uses(PANEL + "->LJ()V", "chat_head", PANEL + "->" + confirm);
        uses(PANEL + "->" + confirm, "LY/AObjectS159S0300000_45;-><init>(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;I)V");
        uses(PANEL + "->LJIILLIIL(" + PANEL + LIST + "Lkotlin/jvm/internal/Ref$ObjectRef;)Lkotlin/Unit;",
                SEND + "-><init>(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;I)V");
        has(SEND, "$t:I", "l0:Ljava/lang/Object;", "l1:Ljava/lang/Object;", "sendMsg()V");
        String submit = "LX/1V2z;->LJFF(" + LIST + STR + PKG + APP + "im/sdk/chat/model/BaseContent;" + CALLBACK
                + APP + "sharer/ui/ITipParams;)Z";
        uses(SEND + "->sendMsg()V", PANEL + "->b:LX/1V3Q;", submit);
        uses(submit, "Ljava/util/UUID;->randomUUID()Ljava/util/UUID;", "LX/1Kh9;->LJIILL:" + STR,
                "LX/1V30;->z:" + STR, "LX/1V38;->LIZ" + PIPE);
    }

    @Test public void sessionSurvivesPerContactCopiesAndCanBeLookedUpFromTheMessageUuid() {
        has("LX/1V30;", "A:" + PKG, "C:" + LIST, "z:" + STR);
        has("LX/1V38;", "LIZ" + PIPE);
        uses("LX/1Vze;->LJII(LX/1V30;" + RECEIVER + PKG + ")LX/1Kh9;", "LX/1Kh9;->LIZIZ(LX/1KhA;)V");
        uses("LX/1Kh9;->LIZIZ(LX/1KhA;)V", "LX/1Kh9;->LJIILL:" + STR);
        uses("LX/0jIS;->LIZ(" + MSG + "LX/1KhA;)V", MSG + "->getUuid()" + STR, "LX/0jIS;->LIZLLL:Lkotlin/Lazy;");
        uses("LX/0jHI;->LIZ(" + MSG + ")LX/1KhA;", MSG + "->getUuid()" + STR, "LX/0jIS;->LIZLLL:Lkotlin/Lazy;");
        uses("LX/1V3B;->LJI(" + MSG + ")" + STR, "LX/0jHI;->LIZ(" + MSG + ")LX/1KhA;", "LX/1Kh9;->LJIILL:" + STR);
    }

    @Test public void ordinaryAndMixedPanelsUseSeparatePerRecipientResults() {
        has("LX/1W4y;", "d:" + PKG, "e:" + RECEIVER);
        has("LX/1W4x;", "a:LX/1V30;", "b:" + PKG, "d:" + RECEIVER);
        uses("LX/1Vze;->LIZLLL" + PIPE, "LX/1W4y;-><init>(" + LIST + "LX/1VfT;" + PKG + RECEIVER + LIST + ")V",
                "LX/1W4x;-><init>(LX/1V30;" + PKG + RECEIVER + "LX/1VfT;Ljava/util/concurrent/atomic/AtomicBoolean;" + STR + ")V",
                "LX/0NoK;->LJFF(LX/0jBS;)V");
        String success = "LIZLLL(" + CONV + MSG + ")V", failure = "LIZ(" + CONV + MSG + ERROR + ")V";
        uses("LX/0jBQ;->LJ(" + CONV + "Z)V", "LX/0jBS;->LIZJ(" + CONV + MSG + ")V");
        uses("LX/0jBR;->run()V", "LX/0jBS;->" + success);
        uses("LX/0jBF;->run()V", "LX/0jBS;->" + failure);
        for (String callback : Set.of("LX/1W4x;", "LX/1W4y;")) {
            has(callback, "LIZJ(" + CONV + MSG + ")V");
            uses(callback + "->" + success, CALLBACK + "->onSendMessageSuccess(" + CONV + MSG + PKG + ")V");
            uses(callback + "->" + failure, CALLBACK + "->onSendMessageFailed(" + CONV + MSG + ERROR + PKG + ")V");
        }
    }

    @Test public void workIdentityAndServerReceiptAreDistinctFromLocalSuccess() {
        has(PKG, "itemType:" + STR, "extras:Landroid/os/Bundle;");
        has(CONTENT, "itemId:" + STR);
        has(APP + "im/sdk/chat/model/SharePictureContent;", CONTENT);
        uses("LX/0y6l;->LJ(" + APP + "feed/model/Aweme;Landroid/content/Context;I" + STR + STR + "Landroid/os/Bundle;)LX/0xsN;",
                "aid", "item_id_string", "a:share_item_id");
        uses(CONTENT + "->LJJJJJL(" + PKG + ")" + CONTENT, "item_id_string", CONTENT + "->itemId:" + STR);
        has(MSG, "uuid:" + STR, "contentObj:Ljava/lang/Object;", "msgId:J", "msgStatus:I", "conversationType:I", "conversationId:" + STR,
                "localExt:Ljava/util/concurrent/ConcurrentHashMap;");
        uses(HANDLER + "->T1(LX/0is7;LX/0ibm;)V", "s:send_response_extra_code", "LX/0jBw;->SEND_SUCCEED:LX/0jBw;",
                "LX/0jBw;->CHECK_MSG_NOT_PASS_BUT_SELF_VISIBLE:LX/0jBw;",
                "Lcom/bytedance/im/core/proto/SendMessageResponseBody;->server_message_id:Ljava/lang/Long;",
                MSG + "->setMsgId(J)V");
    }
}
