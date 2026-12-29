package com.douai.module.ui;

import android.view.View;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.douai.module.analytics.LocalAnalytics;
import com.douai.module.analytics.PortraitEvidence;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=35,qualifiers="w360dp-h460dp-notnight-mdpi")
public class InteractionViewsTest {
    private static final String TAG="analytics.interaction.";
    private final LocalAnalytics store=LocalAnalytics.get(RuntimeEnvironment.getApplication());
    private final List<String> questions=new ArrayList<>();
    private LinearLayout root;
    private PortraitEvidence evidence;

    @Before public void setup(){
        store.clear();store.setEnabled(true);
        for(String key:List.of("like","collect","follow","comment","share_im","share_out"))store.reactionAvailable(key);
        for(int i=0;i<12;i++){
            String id="work-"+i;
            String topic=i<3?"摄影":"长话题名称用于验证窄屏是否能完整展开"+i;
            store.beginVisit(store.generation(),id,"image","author-"+i,"作者", List.of(topic),false,0,"manual");
            if(i==0){
                store.beginReaction(id,"like",true,"manual").success(id);
                store.beginPublication(id,false,"manual").success(id,"one");
                store.beginPublication(id,false,"manual").success(id,"two");
                store.beginPublication(id,true,"automatic").success(id,"three");
                for(int j=0;j<3;j++)
                    store.beginImShare(id,"manual","session").success(id,"target-"+j);
                store.externalShareIntent(id,"copy","manual");
            }
            if(i==2)store.beginReaction(id,"like",true,"automatic").success(id);
        }
        evidence=store.snapshot(7).portrait.evidence;
        render(false);
    }

    @After public void close(){
        store.detachReactions();store.setEnabled(false);store.clear();store.close();
        RuntimeEnvironment.setFontScale(1f);
    }

    private void render(boolean interest){
        root=new LinearLayout(RuntimeEnvironment.getApplication());
        root.setOrientation(LinearLayout.VERTICAL);
        PortraitReportViews.Host host=new PortraitReportViews.Host(){
            @Override public LinearLayout section(String title){return root;}
            @Override public void analysis(LinearLayout section,String key){}
            @Override public void question(LinearLayout section,String title,String fact){questions.add(fact);}
        };
        PortraitStoryViews view=new PortraitStoryViews(root.getContext(),evidence,host);
        if(interest)view.exposure(root);else view.actions(root);
    }

    @Test public void countsSourcesAndTargetsStayDistinct(){
        assertTrue(text("manual.like").startsWith("1 部"));
        assertTrue(text("manual.comment").startsWith("2 条"));
        assertTrue(text("manual.reply").startsWith("0 条"));
        assertTrue(text("manual.share_im").startsWith("1 次"));
        assertTrue(text("manual.share_target").startsWith("3 个"));
        click("manual.share_out");
        assertTrue(questions.get(0).contains("渠道"));
        click("tab.1");
        assertEquals("1",text("sources.like.1"));
        assertEquals("1",text("sources.reply.1"));
        assertEquals("2",text("sources.comment.0"));
        click("tab.0");
        assertTrue(text("manual.comment").startsWith("2 条"));
    }

    @Test public void matrixShowsOneHitPerVisitAndRetainsItsRowWhenSwitchingColumnsAndMode(){
        click("tab.2");
        assertTrue(text("cell.0.0").startsWith("1"));
        click("group.1");
        assertTrue(text("cell.0.3").startsWith("1"));
        click("cell.0.3");
        assertTrue(view("cell.0.3").isSelected());
        assertTrue(questions.get(0),questions.get(0).contains("1/3 段")&&questions.get(0).contains("0/9 段"));
        click("unit.1");
        assertTrue(view("cell.0.3").isSelected());
        click("group.0");click("group.1");
        assertTrue(view("cell.0.3").isSelected());
        click("mode");
        assertTrue(text("cell.0.3").contains("1/3 段"));
        click("next");
        assertNotNull(view("cell.8.3"));
        click("previous");
        assertTrue(view("cell.0.3").isSelected());
    }

    @Test public void exposureComparesOccurrencesAndManualVisitDenominators(){
        render(true);
        click("exposure.3.0");
        click("exposure.row.0");
        assertTrue(questions.get(0).contains("1/3 段"));
        assertEquals(3,evidence.interactions.exposureTopics.get(0).exposures);
    }

    @Test public void narrowLargeTypeRetainsAReadableListAndTouchTargets(){
        RuntimeEnvironment.setQualifiers("w320dp-h460dp-night-mdpi");
        RuntimeEnvironment.setFontScale(2f);
        render(false);
        click("tab.2");
        root.measure(View.MeasureSpec.makeMeasureSpec(260,View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED));
        root.layout(0,0,260,root.getMeasuredHeight());
        assertTrue(view("cell.0.0").getHeight()>=48);
        assertTrue(view("cell.0.0").getPaddingLeft() >= 8);
        assertTrue(view("cell.0.0").getPaddingRight() >= 8);
        assertTrue(text("cell.0.0").contains("1/3 段"));
        assertTrue(view("cell.0.0").getContentDescription().toString().contains("摄影"));
        assertTrue(view("tab.2").isSelected());
        assertFalse(text("cell.0.1").contains("NaN"));
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void inspectAllInteractionSurfacesAtPhoneWidth() throws Exception {
        File target=new File("build/reports/portrait-preview");
        Files.createDirectories(target.toPath());
        for(boolean dark:new boolean[]{false,true}){
            RuntimeEnvironment.setQualifiers("w360dp-h740dp-"+(dark?"night":"notnight")+"-mdpi");
            RuntimeEnvironment.setFontScale(1f);
            render(false);
            for(int index=0;index<3;index++){
                click("tab."+index);
                if(index==2)click("cell.0.0");
                capture(target,(new String[]{"manual","sources","matrix"})[index],dark);
            }
            render(true);
            capture(target,"exposure",dark);
        }
    }

    private void capture(File dir,String name,boolean dark) throws Exception {
        root.setPadding(16,12,16,12);
        root.setBackgroundColor(dark?0xff141f2a:0xffffffff);
        root.measure(View.MeasureSpec.makeMeasureSpec(360,View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED));
        root.layout(0,0,360,root.getMeasuredHeight());
        if(name.equals("manual"))assertTrue(view("manual.share_out").getHeight()>=48);
        var image=Bitmap.createBitmap(360,root.getHeight(),Bitmap.Config.ARGB_8888);
        try(var stream=new FileOutputStream(new File(dir,"interaction-"+name+"-"+(dark?"dark":"light")+".png"))){
            root.draw(new Canvas(image));
            assertTrue(image.compress(Bitmap.CompressFormat.PNG,100,stream));
        }finally{image.recycle();}
    }

    private View view(String id){
        View result=root.findViewWithTag(TAG+id);
        assertNotNull(id,result);return result;
    }

    private String text(String id){return ((TextView)view(id)).getText().toString();}
    private void click(String id){assertTrue(id,view(id).performClick());}
}
