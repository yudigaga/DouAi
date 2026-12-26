package com.douai.module.scan;

import static org.junit.Assert.*;
import com.android.tools.smali.dexlib2.Opcodes;
import com.android.tools.smali.dexlib2.dexbacked.DexBackedDexFile;
import com.android.tools.smali.dexlib2.iface.ClassDef;
import com.android.tools.smali.dexlib2.iface.Method;
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction;
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction;
import com.android.tools.smali.dexlib2.iface.reference.MethodReference;
import java.io.BufferedInputStream;
import java.io.File;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipFile;
import org.junit.Assume;
import org.junit.Test;

/** Original APK: the list presenter's own view resolves the action column after native binding. */
public class CommentToolsVisibleHostContractTest {
    @Test public void modernHostBindsImageSaveToTheNativeActionRow() throws Exception {
        String configured = System.getenv("DOUAI_TEST_APK");
        Assume.assumeNotNull(configured);
        File apk = new File(configured);
        HostAdaptation.Profile profile = HostApkTestProfile.profile(apk);
        Assume.assumeTrue(HostAdaptation.is413Or417(profile));
        boolean host417 = profile == HostAdaptation.PROFILE_417;
        String prefix = "Lcom/ss/android/ugc/aweme/comment/";
        String presenter = prefix + "ui/longpress/CommentLongPressVerListPresenter;";
        String item = prefix + "ui/longpress/CommentLongPressItemModel;";
        String row = prefix + "ui/longpress/CommentLongPressItemView;";
        String save = prefix + "manager/longclickaction/actions/SaveImageActionItem;";
        String rowClick = host417 ? "LY/ACListenerS182S0300000_20;" : "LY/ACListenerS94S0300000_22;";
        Set<String> wanted = Set.of(presenter, item, row, save, rowClick);
        Map<String, ClassDef> classes = new HashMap<>();
        try (ZipFile zip = new ZipFile(apk);
             var in = new BufferedInputStream(zip.getInputStream(zip.getEntry(host417 ? "classes21.dex" : "classes16.dex")))) {
            for (ClassDef c : DexBackedDexFile.fromInputStream(Opcodes.getDefault(), in).getClasses()) {
                if (wanted.contains(c.getType())) classes.put(c.getType(),c);
            }
        }
        assertEquals(wanted, classes.keySet());
        assertEquals(item, classes.get(save).getSuperclass());
        assertNotNull(method(classes.get(row), "getModel", item));
        assertNotNull(method(classes.get(save), host417 ? "LJJI" : "LJJII", "Z"));
        assertNotNull(method(classes.get(item), host417 ? "LJIJI" : "LJIJJLI", "Z"));
        assertNotNull(method(classes.get(save), host417 ? "LJJ" : "LJJIFFI", "V", "I"));
        assertTrue(references(method(classes.get(rowClick), "onClick", "V", "Landroid/view/View;"),
                item + (host417 ? "->LJJ(I)V" : "->LJJIFFI(I)V")));
        Method bind = method(classes.get(presenter), "onBind", "V", "Lcom/ss/android/ugc/aweme/kiwi/model/QModel;");
        boolean nativeColumn = false;
        for (var instruction : bind.getImplementation().getInstructions()) {
            if (instruction instanceof NarrowLiteralInstruction literal) {
                nativeColumn |= literal.getNarrowLiteral() == (host417 ? 0x7f0acf20 : 0x7f0acff6);
            }
        }
        assertTrue(nativeColumn);
    }

    private static Method method(ClassDef owner, String name, String result, String... args) {
        for (Method method : owner.getMethods()) {
            if (method.getName().equals(name) && method.getReturnType().equals(result)
                    && String.join("", args).equals(String.join("",method.getParameterTypes()))) return method;
        }
        throw new AssertionError(owner.getType() + " missing " + name + Arrays.toString(args) + result);
    }

    private static boolean references(Method method, String member) {
        for (var instruction : method.getImplementation().getInstructions()) {
            if (instruction instanceof ReferenceInstruction ref && member.equals(ref.getReference().toString())) return true;
        }
        return false;
    }

    @Test public void presenterAndPanelExposeVisibleListAndCurrentComment() throws Exception {
        String configured=System.getenv("DOUAI_TEST_APK");
        Assume.assumeNotNull(configured);
        File apk=new File(configured);
        Assume.assumeTrue(HostApkTestProfile.is410(apk));
        String prefix="Lcom/ss/android/ugc/aweme/", menu=prefix+"comment/ui/longpress/",
                presenter=menu+"CommentLongPressVerListPresenter;", root=menu+"CommentRootPanelModel;",
                panel=prefix+"sharer/panelmodel/base/PanelModel;", base=prefix+"sharer/panelmodel/model/ListPresenter;",
                q=prefix+"kiwi/model/QModel;", cp=prefix+"comment/model/Comment;";
        Set<String> pending=new HashSet<>(Arrays.asList(presenter,root,panel,"LX/11lG;"));
        try(ZipFile zip=new ZipFile(apk)){
            for(var e:HostApkTestProfile.dexEntries(zip)){
                try(var in=new BufferedInputStream(zip.getInputStream(e))){
                    for(ClassDef c:DexBackedDexFile.fromInputStream(Opcodes.getDefault(),in).getClasses()){
                        if(!pending.remove(c.getType()))continue;
                        if(c.getType().equals(presenter)){
                            assertEquals(base,c.getSuperclass()); boolean listId=false,superBind=false,lookup=false;
                            for(Method m:c.getMethods()){
                                if(!m.getName().equals("onBind") || !m.getReturnType().equals("V")
                                        || !m.getParameterTypes().equals(Arrays.asList(q)))continue;
                                for(var i:m.getImplementation().getInstructions()){
                                    if(i instanceof NarrowLiteralInstruction)
                                        listId|=((NarrowLiteralInstruction)i).getNarrowLiteral()==0x7f0ad256;
                                    if(!(i instanceof ReferenceInstruction))continue;
                                    var ref=((ReferenceInstruction)i).getReference();
                                    if(!(ref instanceof MethodReference))continue;
                                    MethodReference r=(MethodReference)ref;
                                    superBind|=base.equals(r.getDefiningClass()) && r.getName().equals("onBind");
                                    lookup|=r.getName().equals("getView") && r.getReturnType().equals("Landroid/view/View;");
                                }
                            }
                            assertTrue("Original action-list lookup changed",listId && superBind && lookup);
                            continue;
                        }
                        String field=c.getType().equals(root)?"comment":c.getType().equals(panel)?"m":"LJIIIIZZ";
                        String type=c.getType().equals(panel)?"LX/1M56;":cp;
                        if(c.getType().equals("LX/11lG;"))assertEquals("LX/1M56;",c.getSuperclass());
                        boolean found=false;
                        for(var f:c.getFields())found|=f.getName().equals(field) && f.getType().equals(type);
                        assertTrue(c.getType()+"."+field,found);
                    }
                }
                if(pending.isEmpty())break;
            }
        }
        assertTrue("Missing "+pending,pending.isEmpty());
    }
}
