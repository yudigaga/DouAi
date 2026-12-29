package com.douai.module.scan;

import com.android.tools.smali.dexlib2.Opcodes;
import com.android.tools.smali.dexlib2.dexbacked.DexBackedDexFile;
import com.android.tools.smali.dexlib2.iface.ClassDef;
import com.android.tools.smali.dexlib2.iface.Field;
import com.android.tools.smali.dexlib2.iface.Method;
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction;
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction;
import com.android.tools.smali.dexlib2.iface.reference.MethodReference;
import com.android.tools.smali.dexlib2.iface.value.StringEncodedValue;
import com.android.tools.smali.dexlib2.iface.value.ArrayEncodedValue;
import java.io.BufferedInputStream;
import java.io.File;
import java.util.*;
import java.util.zip.ZipFile;
import org.junit.Test;
import static org.junit.Assert.*;
import static org.junit.Assume.assumeTrue;

/** Verifies the exact 41 input APK; legacy versions are intentionally excluded by profile. */
public class PlaybackReadingHostContractTest {
    private static final String PREFIX="Lcom/ss/android/ugc/aweme/", U="Lcom/ss/ugc/aweme/",
            INFO=PREFIX+"video/IPlayerInfoProvider;",MAN=PREFIX+"video/IPlayerManager;",
            PANEL=PREFIX+"feed/panel/BaseListFragmentPanel;", DETAIL=PREFIX+"detail/panel/DetailFragmentPanel;",
            SIM="Lcom/ss/android/ugc/playerkit/simapicommon/model/SimVideoUrlModel;",
            WORK=PREFIX+"feed/model/Aweme;", CH=U+"ChapterInfo;", CL=U+"ClaInfo;", SUB=U+"SubtitleItem;",
            VH=PREFIX+"chapter/SearchChapterAdapter$SearchChapterViewHolder;",LIST="Ljava/util/List;",STR="Ljava/lang/String;";
    @Test public void selectionEligibilityUnitsAndReadingModelsMatchOriginalApk() throws Exception{
        String path=System.getenv("DOUAI_TEST_APK");assumeTrue(path!=null&&!path.isBlank());
        File apk=new File(path); assumeTrue(HostApkTestProfile.is410(apk));
        Set<String> wanted=new HashSet<>(List.of(INFO,MAN,PANEL,DETAIL,SIM,WORK,CH,CL,SUB,VH,"LX/0so0;","LX/0sS3;"));
        Map<String,ClassDef> types=new HashMap<>();
        try(ZipFile zip=new ZipFile(apk)){
            for(var e:HostApkTestProfile.dexEntries(zip)){
                try(var in=new BufferedInputStream(zip.getInputStream(e))){
                    for(ClassDef c:DexBackedDexFile.fromInputStream(Opcodes.getDefault(),in).getClasses()){
                        if(wanted.remove(c.getType()))types.put(c.getType(),com.android.tools.smali.dexlib2.immutable.ImmutableClassDef.of(c));
                    }
                }
                if(wanted.isEmpty())break;
            }
        }
        assertTrue(wanted.toString(),wanted.isEmpty());
        assertEquals(PANEL,types.get(DETAIL).getSuperclass());
        method(types,PANEL,"getCurrentViewHolderP",PREFIX+"feed/adapter/IFeedViewHolder;");
        method(types,PANEL,"LLJLL",MAN);method(types,MAN,"seek","V","F");
        method(types,INFO,"getCurrentPosition","J");method(types,INFO,"getDuration","J");
        method(types,INFO,"LJIILLIIL",SIM);field(types,SIM,"aid",STR);field(types,SIM,"sourceId",STR);
        method(types,"LX/0so0;","LIZIZ","Z",WORK);method(types,WORK,"isLive","Z");method(types,WORK,"getAd","Z");
        method(types,WORK,"getAwemeType","I");method(types,WORK,"getMoreChapterList",LIST);
        encoded(field(types,WORK,"claInfo",CL),"cla_info");encoded(field(types,CL,"list",LIST),"list");
        boolean hasItem=false;
        for(var a:field(types,CL,"list",LIST).getAnnotations())for(var el:a.getElements())
            if(el.getValue() instanceof ArrayEncodedValue values)for(var v:values.getValue())
                if(v instanceof StringEncodedValue s && s.getValue().equals(SUB))hasItem=true;
        assertTrue("cla_info.list must hold SubtitleItem",hasItem);
        for(String name:List.of("format","url","language"))encoded(field(types,SUB,name,STR),name);
        encoded(field(types,SUB,"expire","J"),"expire");
        encoded(field(types,CH,"timestamp","I"),"timestamp");encoded(field(types,CH,"desc",STR),"desc");
        encoded(field(types,CH,"keyWord",STR),"key_word");
        // Use the native user action, not just the existence of a method with a float argument.
        List<String> ops=new ArrayList<>();boolean hundred=false;
        for(var ins:method(types,VH,"I3","V").getImplementation().getInstructions()){
            if(ins instanceof NarrowLiteralInstruction n && n.getNarrowLiteral()==Float.floatToIntBits(100f))hundred=true;
            if(ins instanceof ReferenceInstruction r && r.getReference() instanceof MethodReference m)
                ops.add(m.getDefiningClass()+"->"+m.getName());
            else ops.add(ins.getOpcode().name());
        }
        assertTrue(hundred); int mul=ops.indexOf("MUL_FLOAT_2ADDR"),div=ops.indexOf("DIV_FLOAT_2ADDR");
        assertTrue(mul>=0 && mul<div && ops.indexOf(INFO+"->getDuration")>mul
                && ops.indexOf(MAN+"->seek")>div);
        boolean ms=false;for(var ins:method(types,"LX/0sS3;","LIZJ","I","I").getImplementation().getInstructions())
            if(ins instanceof NarrowLiteralInstruction n && n.getNarrowLiteral()==1000 && ins.getOpcode().name().startsWith("DIV_INT"))ms=true;
        assertTrue("chapter display converts milliseconds into seconds",ms);
    }

    @Test public void supportedHostsReadTheCurrentMediaAndSeekUsingTheNativePercentage() throws Exception {
        String path = System.getenv("DOUAI_TEST_APK");
        assumeTrue(path != null && !path.isBlank());
        File apk = new File(path);
        HostAdaptation.Profile profile = HostApkTestProfile.profile(apk);
        assumeTrue(HostAdaptation.is413Or417(profile));
        boolean host417 = profile == HostAdaptation.PROFILE_417;
        String eligibility = host417 ? "LX/10fr;" : "LX/0ufE;";
        String point = U + "ChapterPoint;", data = U + "ChapterData;", video = PREFIX + "feed/model/Video;";
        String markers = host417 ? "LX/0I8n;" : "LX/0ued;", auto = host417 ? "LX/114b;" : "LX/0gm0;";
        Set<String> wanted = new HashSet<>(List.of(INFO, MAN, PANEL, SIM, VH, eligibility, WORK, CH, point,
                CL, SUB, data, video, markers, auto));
        Map<String, ClassDef> types = new HashMap<>();
        try (ZipFile zip = new ZipFile(apk)) {
            for (String dex : host417 ? List.of("classes10.dex", "classes24.dex", "classes33.dex", "classes35.dex")
                    : List.of("classes13.dex", "classes16.dex", "classes19.dex", "classes24.dex",
                    "classes30.dex", "classes39.dex", "classes42.dex")) {
                try (var in = new BufferedInputStream(zip.getInputStream(zip.getEntry(dex)))) {
                    for (ClassDef type : DexBackedDexFile.fromInputStream(Opcodes.getDefault(), in).getClasses()) {
                        if (wanted.remove(type.getType())) types.put(type.getType(), type);
                    }
                }
            }
        }
        assertTrue(wanted.toString(), wanted.isEmpty());
        method(types, PANEL, "getCurrentViewHolderP", PREFIX + "feed/adapter/IFeedViewHolder;");
        method(types, PANEL, host417 ? "LLJJL" : "LLJJJJLIIL", MAN);
        method(types, INFO, host417 ? "LJJJJLI" : "LJJJJZ", SIM);
        field(types, SIM, "aid", STR);
        field(types, SIM, "sourceId", STR);
        method(types, INFO, "getCurrentPosition", "J");
        method(types, INFO, "getDuration", "J");
        method(types, MAN, "seek", "V", "F");
        method(types, eligibility, "LIZIZ", "Z", WORK);
        method(types, WORK, "getMoreChapterList", LIST);
        encoded(field(types, WORK, "claInfo", CL), "cla_info");
        encoded(field(types, CL, "list", LIST), "list");
        for (String name : List.of("format", "url", "language")) {
            encoded(field(types, SUB, name, STR), name);
        }
        encoded(field(types, SUB, "expire", "J"), "expire");
        encoded(field(types, CH, "timestamp", "I"), "timestamp");
        encoded(field(types, CH, "desc", STR), "desc");
        encoded(field(types, CH, "keyWord", STR), "key_word");
        field(types, WORK, "duration", "Ljava/lang/Integer;");
        method(types, WORK, "getVideo", video);
        encoded(field(types, video, "x", "I"), "duration");
        encoded(field(types, WORK, "chapterData", data), "chapter_data");
        encoded(field(types, data, "adChapterIndexList", LIST), "ad_chapter_index_list");
        encoded(field(types, data, "adChapterAutoSkipIndexList", LIST), "ad_chapter_auto_skip_index_list");
        field(types, CH, "addByClient", "Z");
        assertTrue(references(method(types, CH, "LIZ", "Z")).contains(CH + "->addByClient:Z"));
        Set<String> mapping = references(method(types, markers, "LIZ", host417 ? "LX/0I8o;" : "LX/0uee;", WORK));
        assertTrue(mapping.contains(data + "->adChapterIndexList:" + LIST));
        assertTrue(mapping.contains(WORK + "->getMoreChapterList()" + LIST));
        assertTrue(mapping.contains(CH + "->LIZ()Z"));
        assertTrue(mapping.contains(CH + "->timestamp:I"));
        assertTrue(mapping.contains(video + "->x:I"));
        assertTrue(references(method(types, auto, "LIZIZ", host417 ? "LX/114g;" : "LX/0gm1;", "I", WORK))
                .contains(data + "->adChapterAutoSkipIndexList:" + LIST));
        encoded(field(types, CH, "detail", STR), "detail");
        Field points = field(types, CH, "points", LIST);
        encoded(points, "points");
        boolean hasPoint = false;
        for (var annotation : points.getAnnotations()) for (var element : annotation.getElements())
            if (element.getValue() instanceof ArrayEncodedValue values) for (var value : values.getValue())
                if (value instanceof StringEncodedValue text && point.equals(text.getValue())) hasPoint = true;
        assertTrue("ChapterInfo.points must hold ChapterPoint", hasPoint);
        encoded(field(types, point, "desc", STR), "desc");
        encoded(field(types, point, "detail", STR), "detail");

        boolean hundred = false;
        List<String> ops = new ArrayList<>();
        for (var ins : method(types, VH, "A3", "V").getImplementation().getInstructions()) {
            if (ins instanceof NarrowLiteralInstruction n && n.getNarrowLiteral() == Float.floatToIntBits(100f)) hundred = true;
            if (ins instanceof ReferenceInstruction r && r.getReference() instanceof MethodReference m) {
                ops.add(m.getDefiningClass() + "->" + m.getName());
            } else ops.add(ins.getOpcode().name());
        }
        int multiply = ops.indexOf("MUL_FLOAT_2ADDR");
        int duration = ops.indexOf(INFO + "->getDuration");
        int divide = ops.indexOf("DIV_FLOAT_2ADDR");
        int seek = ops.indexOf(MAN + "->seek");
        assertTrue(hundred && multiply >= 0 && duration > multiply && divide > duration && seek > divide);
    }

    private static Set<String> references(Method method) {
        Set<String> values = new HashSet<>();
        for (var instruction : method.getImplementation().getInstructions())
            if (instruction instanceof ReferenceInstruction ref) values.add(ref.getReference().toString());
        return values;
    }

    static Method method(Map<String,ClassDef> types,String owner,String name,String result,String... args){
        for(var m:types.get(owner).getMethods())if(m.getName().equals(name)&&m.getReturnType().equals(result)
                &&m.getParameterTypes().equals(Arrays.asList(args)))return m;
        throw new AssertionError(owner+"->"+name);
    }
    static Field field(Map<String,ClassDef> types,String owner,String name,String type){
        for(var f:types.get(owner).getFields())if(name.equals(f.getName())&&type.equals(f.getType()))return f;
        throw new AssertionError(owner+"->"+name);
    }
    static void encoded(Field f,String wire){
        for(var a:f.getAnnotations())if(a.getType().equals("Lcom/google/gson/annotations/SerializedName;"))
            for(var e:a.getElements())if(e.getName().equals("value")&&e.getValue() instanceof StringEncodedValue s
                    &&s.getValue().equals(wire))return;
        throw new AssertionError("Missing wire name "+wire+" on "+f.getName());
    }
}
