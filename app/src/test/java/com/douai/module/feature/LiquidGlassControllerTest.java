package com.douai.module.feature;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorManager;
import android.view.MotionEvent;
import android.view.TextureView;
import android.view.View;
import android.view.Gravity;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.RelativeLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import com.douai.module.config.HomeUiCustomizationSettings;
import com.douai.module.config.HomeUiIconFixtures;
import com.douai.module.config.LocalOptions;
import com.douai.module.scan.HostAdaptation;
import com.ss.android.ugc.aweme.view.CountingFrameLayout;
import com.ss.android.ugc.aweme.homepage.tab.top.ui.tabstrip.item.HomeTopTabItemViewNew;
import com.ss.android.ugc.aweme.homepage.tab.top.ui.titlebar.MainTitleBar;
import com.ss.android.ugc.aweme.homepage.topcorner.ui.TopCornerEntranceView;
import com.ss.android.ugc.aweme.homepage.tab.ui.bottom.BottomTab;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.annotation.LooperMode;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.shadows.ShadowChoreographer;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.shadows.ShadowSensor;
import org.robolectric.shadows.ShadowSensorManager;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.time.Duration;
import java.util.HashMap;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class) @Config(manifest=Config.NONE,sdk=35,qualifiers="mdpi")
@LooperMode(LooperMode.Mode.PAUSED)
public class LiquidGlassControllerTest {
    private static LocalOptions options(boolean on) {return options(on,false,"{}",false);}
    private static LocalOptions options(boolean on,boolean gravity,String icons,boolean hide) {
        Map<String,Object> values=new HashMap<>();values.put("theme_style",on?"liquid_glass":"original");
        values.put("theme_gravity_enabled",gravity);values.put(HomeUiCustomizationSettings.ICONS,icons);
        values.put(HomeUiCustomizationSettings.HIDE_LABELS,hide);return new LocalOptions(values);
    }
    @Test public void touchInvalidatesThePausedSampleEvenWhenNoCaptureRunsDuringTheGesture() throws Exception {
        Activity activity = Robolectric.buildActivity(Activity.class).setup().get();
        TextureView media = new TextureView(activity) {
            @Override public boolean isAvailable() { return true; }
            @Override public Bitmap getBitmap(Bitmap bitmap) { return bitmap; }
            @Override public android.graphics.Matrix getTransform(android.graphics.Matrix matrix) {
                matrix.reset();
                return matrix;
            }
        };
        activity.setContentView(media);
        View decor = activity.getWindow().getDecorView();
        layout(decor);
        try (LiquidGlassController controller = new LiquidGlassController(activity, options(true), null)) {
            controller.onActivityResumed(activity);
            ShadowLooper.shadowMainLooper().idle();
            LiquidGlassBackdrop backdrop = (LiquidGlassBackdrop) monitorField(monitor(controller, decor), "backdrop");
            backdrop.setSource(media);
            Object pause = new Object();
            backdrop.refresh(view -> pause);
            Bitmap held = backdrop.frame();
            assertNotNull(held);
            MotionEvent down = MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, 10, 700, 0);
            MotionEvent up = MotionEvent.obtain(0, 100, MotionEvent.ACTION_UP, 310, 700, 0);
            try {
                controller.onTouch(down);
                controller.onTouch(up);
            } finally { down.recycle(); up.recycle(); }
            ShadowLooper.shadowMainLooper().idle();
            org.robolectric.shadows.ShadowSystemClock.advanceBy(Duration.ofMillis(400));
            assertSame(held, backdrop.frame());
            backdrop.refresh(view -> pause);
            assertTrue(held.isRecycled());
            Bitmap updated = backdrop.frame();
            assertNotNull(updated);
            org.robolectric.shadows.ShadowSystemClock.advanceBy(Duration.ofMillis(400));
            backdrop.refresh(view -> pause);
            assertSame(updated, backdrop.frame());
        } finally { activity.finish(); }
    }

    @Test public void panelMaterialKeepsNativeGeometryAndRestoresItsBackground() {
        Activity activity=Robolectric.buildActivity(Activity.class).setup().get();
        FrameLayout root=new FrameLayout(activity),panel=new FrameLayout(activity);
        FrameLayout.LayoutParams params=new FrameLayout.LayoutParams(300,520);
        params.setMargins(12,24,8,6);
        root.addView(panel,params);
        Drawable original=new ColorDrawable(0xff21252d);
        panel.setBackground(original);
        panel.setPadding(2,3,4,5);
        panel.setClipToOutline(true);
        activity.setContentView(root);
        root.layout(0,0,360,800);
        panel.layout(12,24,312,544);
        original.setBounds(0,0,300,520);
        try(LiquidGlassBackdrop backdrop=new LiquidGlassBackdrop(root,null);
            LiquidGlassController.Binding binding=new LiquidGlassController.Binding(panel,false,backdrop)) {
            assertTrue(panel.getBackground() instanceof LiquidGlassDrawable);
            assertFalse(binding.refreshLayout(List.of(),16));
            assertEquals(300,params.width);
            assertEquals(520,params.height);
            assertEquals(12,params.leftMargin);
            assertEquals(24,params.topMargin);
            assertEquals(3,panel.getPaddingTop());
            assertTrue(panel.getClipToOutline());
            android.graphics.Outline outline=new android.graphics.Outline();
            panel.getBackground().setBounds(0,0,300,520);
            panel.getBackground().getOutline(outline);
            assertEquals(0f,outline.getRadius(),0f);
        }finally{
            assertSame(original,panel.getBackground());
            activity.finish();
        }
    }

    @Test public void commentSheetHidesOnlyTheHomeSearchCornerAndRestoresItsNativeOwner() {
        HostAdaptation.Profile previous=HostAdaptation.currentProfile();
        HostAdaptation.setCurrentProfile(HostAdaptation.PROFILE_417);
        Activity activity=Robolectric.buildActivity(Activity.class).setup().visible().get();
        try (LiquidGlassController controller=new LiquidGlassController(activity,options(true),null)) {
            FrameLayout container=new FrameLayout(activity);
            MainTitleBar bar=new MainTitleBar(activity);
            bar.setId(0x7f0a27c6);
            container.addView(bar,new FrameLayout.LayoutParams(-1,60));
            TopCornerEntranceView search=corner(activity,"homepage_right_search");
            TopCornerEntranceView menu=corner(activity,"homepage_left_sidebar");
            bar.addView(search,new FrameLayout.LayoutParams(48,48,Gravity.END));
            bar.addView(menu,new FrameLayout.LayoutParams(48,48,Gravity.START));
            FrameLayout sheet=new FrameLayout(activity);
            sheet.setId(0x7f0a41d5);
            container.addView(sheet,new FrameLayout.LayoutParams(-1,500,Gravity.BOTTOM));
            LinearLayout column=new LinearLayout(activity);
            column.setOrientation(LinearLayout.VERTICAL);column.setId(0x7f0a7087);
            sheet.addView(column,new FrameLayout.LayoutParams(-1,-1));
            FrameLayout mount=new FrameLayout(activity);mount.setId(0x7f0a41d6);
            column.addView(mount,new LinearLayout.LayoutParams(-1,0,1));
            View list=new com.ss.android.ugc.aweme.comment.widget.CommentRecyclerView(activity);
            list.setId(0x7f0a74f1);
            mount.addView(list,new FrameLayout.LayoutParams(-1,-1));
            TopCornerEntranceView panelSearch=corner(activity,"homepage_right_search");
            sheet.addView(panelSearch,new FrameLayout.LayoutParams(48,48));
            sheet.setBackground(new ColorDrawable(Color.WHITE));
            activity.setContentView(container);
            View decor=activity.getWindow().getDecorView();
            layout(decor);
            controller.onActivityResumed(activity);
            assertTrue(sheet.getBackground() instanceof LiquidGlassDrawable);
            assertEquals(View.INVISIBLE,search.getVisibility());
            assertFalse(search.isClickable());
            assertFalse(search.isEnabled());
            assertEquals(View.VISIBLE,panelSearch.getVisibility());
            assertTrue(panelSearch.isClickable());
            assertEquals(View.VISIBLE,menu.getVisibility());
            search.setVisibility(View.VISIBLE);
            search.setClickable(true);
            decor.getViewTreeObserver().dispatchOnPreDraw();
            assertEquals(View.INVISIBLE,search.getVisibility());
            assertFalse(search.isClickable());
            sheet.setAlpha(0f);
            decor.getViewTreeObserver().dispatchOnPreDraw();
            assertEquals(View.VISIBLE,search.getVisibility());
            assertTrue(search.isClickable());
            sheet.setAlpha(1f);
            decor.getViewTreeObserver().dispatchOnPreDraw();
            assertEquals(View.INVISIBLE,search.getVisibility());
            search.setVisibility(View.INVISIBLE);
            controller.nativeCornerVisibility(search);
            sheet.setTranslationY(500);
            decor.getViewTreeObserver().dispatchOnPreDraw();
            assertEquals(View.INVISIBLE,search.getVisibility());
            assertTrue(search.isClickable());
            assertTrue(search.isEnabled());
            search.setVisibility(View.VISIBLE);
            controller.nativeCornerVisibility(search);
            sheet.setTranslationY(0);
            decor.getViewTreeObserver().dispatchOnPreDraw();
            assertEquals(View.INVISIBLE,search.getVisibility());
            search.d="homepage_right_camera";
            decor.getViewTreeObserver().dispatchOnPreDraw();
            assertEquals(View.VISIBLE,search.getVisibility());
            search.d="homepage_right_search";
            decor.getViewTreeObserver().dispatchOnPreDraw();
            assertEquals(View.INVISIBLE,search.getVisibility());
            sheet.setVisibility(View.GONE);
            decor.getViewTreeObserver().dispatchOnPreDraw();
            assertEquals(View.VISIBLE,search.getVisibility());
            sheet.setVisibility(View.VISIBLE);
            decor.getViewTreeObserver().dispatchOnPreDraw();
            assertEquals(View.INVISIBLE,search.getVisibility());
            container.removeView(sheet);
            decor.getViewTreeObserver().dispatchOnPreDraw();
            assertEquals(View.VISIBLE,search.getVisibility());
            assertTrue(search.isClickable());
        } finally {activity.finish();HostAdaptation.setCurrentProfile(previous);}
    }

    @Test public void commentPageMasksTheCopiedHomeLoupeAndItsClickOwnerAcrossHostResets() {
        HostAdaptation.Profile previous=HostAdaptation.currentProfile();
        HostAdaptation.setCurrentProfile(HostAdaptation.PROFILE_417);
        Activity activity=Robolectric.buildActivity(Activity.class).setup().visible().get();
        List<String> logs=new ArrayList<>();
        try (LiquidGlassController controller=new LiquidGlassController(activity,options(true),logs::add)) {
            FrameLayout container=new FrameLayout(activity);
            MainTitleBar bar=new MainTitleBar(activity);
            bar.setId(0x7f0a27c6);
            container.addView(bar,new FrameLayout.LayoutParams(-1,60));
            TopCornerEntranceView search=corner(activity,"homepage_right_search");
            bar.addView(search,new FrameLayout.LayoutParams(48,48,Gravity.END));
            search.e.setImageDrawable(new ColorDrawable(Color.WHITE));
            FrameLayout page=new FrameLayout(activity);
            page.setId(0x7f0a1cfb);
            container.addView(page,new FrameLayout.LayoutParams(-1,-1));
            LinearLayout nested=new com.ss.android.ugc.aweme.comment.widget.CommentNestedLayout(activity);
            nested.setId(0x7f0a795e);
            page.addView(nested,new FrameLayout.LayoutParams(-1,500,Gravity.BOTTOM));
            FrameLayout sheet=new FrameLayout(activity);
            sheet.setId(0x7f0a41d5);
            sheet.setBackground(new ColorDrawable(Color.WHITE));
            nested.addView(sheet,new LinearLayout.LayoutParams(-1,-1));
            LinearLayout column=new LinearLayout(activity);
            column.setOrientation(LinearLayout.VERTICAL);
            column.setId(0x7f0a7087);
            sheet.addView(column,new FrameLayout.LayoutParams(-1,-1));
            FrameLayout header=new FrameLayout(activity);header.setId(0x7f0a28dd);
            column.addView(header,new LinearLayout.LayoutParams(-1,48));
            View pager=new com.ss.android.ugc.aweme.comment.widget.FixedCommentViewPager(activity);
            pager.setId(0x7f0a9d29);
            column.addView(pager,new LinearLayout.LayoutParams(-1,0,1));
            FrameLayout inPanel=commentSearch(header,search.e.getDrawable());
            FrameLayout loupe=commentSearch(page,search.e.getDrawable());
            activity.setContentView(container);
            View decor=activity.getWindow().getDecorView();
            layout(decor);
            controller.onActivityResumed(activity);
            assertTrue(sheet.getBackground() instanceof LiquidGlassDrawable);
            assertEquals(View.INVISIBLE,search.getVisibility());
            assertEquals(View.INVISIBLE,loupe.getVisibility());
            assertFalse(loupe.isEnabled());
            assertFalse(loupe.isClickable());
            assertEquals(View.VISIBLE,inPanel.getVisibility());
            assertTrue(inPanel.isClickable());
            ImageView copy=(ImageView)loupe.getChildAt(0);
            assertSame(search.e.getDrawable(),copy.getDrawable());
            loupe.setVisibility(View.VISIBLE);
            loupe.setEnabled(true);
            loupe.setClickable(true);
            decor.getViewTreeObserver().dispatchOnPreDraw();
            assertEquals(View.INVISIBLE,loupe.getVisibility());
            assertFalse(loupe.isClickable());
            sheet.setBackground(new ColorDrawable(Color.BLACK));
            decor.getViewTreeObserver().dispatchOnPreDraw();
            assertFalse("Replacing the sheet background must not reveal the loupe",loupe.isShown());
            assertFalse(loupe.isClickable());
            copy.setImageDrawable(new ColorDrawable(Color.WHITE));
            decor.getViewTreeObserver().dispatchOnPreDraw();
            assertEquals(View.VISIBLE,loupe.getVisibility());
            assertTrue(loupe.isClickable());
            search.e.setImageDrawable(copy.getDrawable());
            decor.getViewTreeObserver().dispatchOnPreDraw();
            assertEquals(View.INVISIBLE,loupe.getVisibility());
            sheet.setAlpha(0f);
            decor.getViewTreeObserver().dispatchOnPreDraw();
            assertEquals(View.VISIBLE,loupe.getVisibility());
            assertTrue(loupe.isClickable());
            assertTrue(loupe.isEnabled());
            sheet.setAlpha(1f);
            decor.getViewTreeObserver().dispatchOnPreDraw();
            assertEquals(View.INVISIBLE,loupe.getVisibility());
            assertEquals(1,logs.stream().filter(s->s.contains("comment_loupe=masked_shared_icon")).count());
            controller.setOptions(options(false));
            assertEquals(View.VISIBLE,loupe.getVisibility());
            assertTrue(loupe.isClickable());
            assertEquals(View.VISIBLE,search.getVisibility());
            assertTrue(search.isClickable());
        } finally {activity.finish();HostAdaptation.setCurrentProfile(previous);}
    }

    private static FrameLayout commentSearch(FrameLayout parent,Drawable drawable) {
        FrameLayout owner=new FrameLayout(parent.getContext());
        owner.setId(0x7f0a2483);
        owner.setClickable(true);
        ImageView icon=new ImageView(owner.getContext());
        icon.setId(0x7f0a2528);
        icon.setImageDrawable(drawable);
        owner.addView(icon,new FrameLayout.LayoutParams(32,32));
        parent.addView(owner,new FrameLayout.LayoutParams(56,48,Gravity.END));
        return owner;
    }

    @Test public void commentSearchMaskHonorsUserHidingAndNativeVisibilityChanges() {
        HostAdaptation.Profile previous=HostAdaptation.currentProfile();
        HostAdaptation.setCurrentProfile(HostAdaptation.PROFILE_417);
        Activity activity=Robolectric.buildActivity(Activity.class).setup().get();
        MainTitleBar bar=new MainTitleBar(activity);
        TopCornerEntranceView search=corner(activity,"homepage_right_search");
        bar.addView(search);
        activity.setContentView(bar);
        LocalOptions hidden=new LocalOptions(Map.of(HomeUiCustomizationSettings.HIDDEN_NAVIGATION,
                "[\"nav_top:homepage_right_search\"]"));
        try (HomeUiCustomization ui=new HomeUiCustomization(activity.getWindow().getDecorView(),options(true),null)) {
            ui.commentSheetVisible(true);
            assertEquals(View.INVISIBLE,search.getVisibility());
            ui.setOptions(hidden);
            assertEquals(View.GONE,search.getVisibility());
            ui.commentSheetVisible(false);
            assertEquals(View.GONE,search.getVisibility());
            ui.commentSheetVisible(true);
            ui.setOptions(options(true));
            assertEquals(View.INVISIBLE,search.getVisibility());
            search.setVisibility(View.GONE);
            ui.sync();
            ui.commentSheetVisible(false);
            assertEquals(View.GONE,search.getVisibility());
            search.setVisibility(View.VISIBLE);
            ui.commentSheetVisible(true);
            assertEquals(View.INVISIBLE,search.getVisibility());
        } finally {activity.finish();HostAdaptation.setCurrentProfile(previous);}
        assertEquals(View.VISIBLE,search.getVisibility());
        assertTrue(search.isClickable());
    }

    @Test public void commentTransitionsKeepAttachedSearchCornersThroughIncompleteDiscovery() {
        HostAdaptation.Profile previous=HostAdaptation.currentProfile();
        HostAdaptation.setCurrentProfile(HostAdaptation.PROFILE_417);
        Activity activity=Robolectric.buildActivity(Activity.class).setup().get();
        FrameLayout root=new FrameLayout(activity);
        MainTitleBar bar=new MainTitleBar(activity);
        TopCornerEntranceView search=corner(activity,"homepage_right_search");
        bar.addView(search);
        root.addView(bar);
        activity.setContentView(root);
        try(HomeUiCustomization ui=new HomeUiCustomization(root,options(true),null)) {
            ui.commentSheetVisible(true);
            assertEquals(View.INVISIBLE,search.getVisibility());
            FrameLayout branch=root;
            for(int i=0;i<42;i++) {
                FrameLayout child=new FrameLayout(activity);
                branch.addView(child,0);
                branch=child;
            }
            ui.refresh();
            ui.commentSheetVisible(false);
            assertEquals(View.VISIBLE,search.getVisibility());
            assertTrue(search.isClickable());
            ui.commentSheetVisible(true);
            assertEquals(View.INVISIBLE,search.getVisibility());
            root.removeView(bar);
            ui.sync();
            assertEquals(View.VISIBLE,search.getVisibility());
        } finally {activity.finish();HostAdaptation.setCurrentProfile(previous);}
    }

    private static TopCornerEntranceView corner(Activity activity,String id) {
        TopCornerEntranceView view=new TopCornerEntranceView(activity,id);
        view.e.setId(0x7f0ab9a0);
        view.setClickable(true);
        return view;
    }

    @Test public void nativeCommentSheetRethemesHostBackgroundUpdatesAndKeepsItsComposer() throws Exception {
        HostAdaptation.Profile previous=HostAdaptation.currentProfile();
        HostAdaptation.setCurrentProfile(HostAdaptation.PROFILE_413);
        Activity activity=Robolectric.buildActivity(Activity.class).setup().get();
        LiquidGlassController controller=new LiquidGlassController(activity,options(true),null);
        try {
            FrameLayout container=new FrameLayout(activity);
            FrameLayout sheet=new FrameLayout(activity);
            sheet.setId(0x7f0a4211);
            FrameLayout.LayoutParams sheetParams=new FrameLayout.LayoutParams(-1,500,Gravity.BOTTOM);
            container.addView(sheet,sheetParams);
            LinearLayout column=new LinearLayout(activity);
            column.setOrientation(LinearLayout.VERTICAL);column.setId(0x7f0a70f7);
            sheet.addView(column,new FrameLayout.LayoutParams(-1,-1));
            FrameLayout listMount=new FrameLayout(activity);listMount.setId(0x7f0a4212);
            column.addView(listMount,new LinearLayout.LayoutParams(-1,0,1));
            View list=new com.ss.android.ugc.aweme.comment.widget.CommentRecyclerView(activity);
            list.setId(0x7f0a74f1);
            listMount.addView(list,new FrameLayout.LayoutParams(-1,-1));
            FrameLayout composer=new FrameLayout(activity);composer.setId(0x7f0a567f);
            LinearLayout.LayoutParams composerParams=new LinearLayout.LayoutParams(-1,60);
            column.addView(composer,composerParams);
            EditText input=new EditText(activity);
            composer.addView(input,new FrameLayout.LayoutParams(-1,-1));
            Drawable hostSheet=new ColorDrawable(0xffeeeeee),hostComposer=new ColorDrawable(0xfffafafa);
            sheet.setBackground(hostSheet);composer.setBackground(hostComposer);
            Drawable editorBackground=input.getBackground();
            activity.setContentView(container);
            View decor=activity.getWindow().getDecorView();
            layout(decor);
            controller.onActivityResumed(activity);
            assertTrue(sheet.getBackground() instanceof LiquidGlassDrawable);
            assertTrue(composer.getBackground() instanceof LiquidGlassDrawable);
            assertSame(editorBackground,input.getBackground());
            assertSame(listMount,list.getParent());

            Object monitor=monitor(controller,decor);
            LiquidGlassCounters counts=(LiquidGlassCounters)monitorField(monitor,"counts");
            long before=counts.commentChecks;
            for(int i=0;i<10;i++)decor.getViewTreeObserver().dispatchOnPreDraw();
            assertEquals("Only the input wrapper can contain a covering row",before+10,counts.commentChecks);
            assertEquals(0L,counts.commentWrites);
            Drawable replacement=new ColorDrawable(0xff171717);
            sheet.setBackground(replacement);
            hostComposer=new ColorDrawable(0xfff5f5f5);
            composer.setBackground(hostComposer);
            decor.getViewTreeObserver().dispatchOnPreDraw();
            assertTrue(sheet.getBackground() instanceof LiquidGlassDrawable);
            assertEquals(500,sheetParams.height);
            assertEquals(60,composerParams.height);
            assertEquals(1,((List<?>)monitorField(monitor,"commentContainers")).size());
            controller.setOptions(options(false));
            assertTrue(((List<?>)monitorField(monitor,"commentContainers")).isEmpty());
            assertSame(replacement,sheet.getBackground());
            assertSame(hostComposer,composer.getBackground());
            assertSame(editorBackground,input.getBackground());
        }finally{
            controller.close();
            activity.finish();
            HostAdaptation.setCurrentProfile(previous);
        }
    }

    @Test public void enablingDecoratesOnlyNavigationAndDisablingRestoresItsLayoutAndHitState() {
        Activity a=Robolectric.buildActivity(Activity.class).setup().get();
        LiquidGlassController controller=new LiquidGlassController(a,options(false),null);
        try {
            FrameLayout root=new FrameLayout(a);MainTitleBar navigation=new MainTitleBar(a);
            FrameLayout.LayoutParams params=new FrameLayout.LayoutParams(-1,48);root.addView(navigation,params);
            Drawable original=new ColorDrawable(0xFF222222);navigation.setBackground(original);navigation.setPadding(3,4,5,6);
            navigation.setClickable(true);navigation.setAlpha(.65f);
            a.setContentView(root);layout(a.getWindow().getDecorView());controller.onActivityResumed(a);
            assertSame(original,navigation.getBackground());controller.setOptions(options(true));layout(a.getWindow().getDecorView());
            assertNotSame(original,navigation.getBackground());assertTrue(navigation.isClickable());
            assertEquals(.65f,navigation.getAlpha(),0);assertTrue(navigation.getHeight()>=64);
            assertTrue(navigation.getWidth()<root.getWidth());controller.setOptions(options(false));
            assertSame(original,navigation.getBackground());assertEquals(-1,params.width);assertEquals(48,params.height);
            assertEquals(3,navigation.getPaddingLeft());assertEquals(4,navigation.getPaddingTop());
            assertEquals(5,navigation.getPaddingRight());assertEquals(6,navigation.getPaddingBottom());
            assertEquals(View.VISIBLE,navigation.getVisibility());assertTrue(navigation.isClickable());
        } finally {controller.close();a.finish();}
    }
    @Test public void aMonitorRefreshWalksTheWindowTreeOnceAndPureScrollReusesIt() throws Exception {
        Activity a=Robolectric.buildActivity(Activity.class).setup().get();
        CountingFrameLayout root=new CountingFrameLayout(a);
        ScrollView scroll=new ScrollView(a);LinearLayout content=new LinearLayout(a);
        content.setOrientation(LinearLayout.VERTICAL);
        for(int i=0;i<14;i++)content.addView(new TextView(a),new LinearLayout.LayoutParams(-1,100));
        scroll.addView(content,new ScrollView.LayoutParams(-1,-2));
        root.addView(scroll,new FrameLayout.LayoutParams(-1,-1));a.setContentView(root);
        layout(a.getWindow().getDecorView());
        LiquidGlassController controller=new LiquidGlassController(a,options(true,true,"{}",false),null);
        try {
            root.resetChildCountReads();controller.onActivityResumed(a);
            root.resetChildCountReads();controller.onWindow(root);
            controller.onWindowClosed(a.getWindow().getDecorView());
            assertEquals("One collection reads the root's one child twice",2,root.childCountReads());

            Object monitor=monitor(controller,root);
            View firstRow=content.getChildAt(0),lastRow=content.getChildAt(9);
            ShadowLooper.shadowMainLooper().idleFor(Duration.ofMillis(120));
            layout(a.getWindow().getDecorView());invokeMonitor(monitor,"refresh");
            assertTrue(((java.util.Collection<?>)monitorField(monitor,"motionCandidates")).contains(firstRow));
            assertFalse(((java.util.Collection<?>)monitorField(monitor,"motionCandidates")).contains(lastRow));
            scroll.scrollTo(0,400);assertEquals(400,scroll.getScrollY());root.resetChildCountReads();
            invokeMonitor(monitor,"onScrollChanged");
            ShadowLooper.shadowMainLooper().idleFor(Duration.ofMillis(120));
            assertEquals("A scroll-only update reuses the discovered hierarchy",0,root.childCountReads());
            assertFalse("Clipped controls stop moving",((java.util.Collection<?>)monitorField(monitor,"motionCandidates")).contains(firstRow));
            assertTrue("Newly revealed controls can move",((java.util.Collection<?>)monitorField(monitor,"motionCandidates")).contains(lastRow));

            FrameLayout added=new FrameLayout(a);added.addView(new TextView(a),new FrameLayout.LayoutParams(-1,48));
            root.addView(added,new FrameLayout.LayoutParams(-1,80));
            root.resetChildCountReads();invokeMonitor(monitor,"refresh");
            assertEquals("A structural refresh performs one new collection",3,root.childCountReads());
        } finally {controller.close();a.finish();}
    }
    @Test @Config(sdk=32) public void compatibilityMaterialDoesNotQueueRecurringCapture() throws Exception {
        Activity activity=Robolectric.buildActivity(Activity.class).setup().get();
        FrameLayout root=new FrameLayout(activity);
        MainTitleBar navigation=new MainTitleBar(activity);
        Drawable original=new ColorDrawable(Color.BLACK);
        navigation.setBackground(original);
        root.addView(navigation,new FrameLayout.LayoutParams(-1,48));
        TextureView media=new TextureView(activity);
        root.addView(media,new FrameLayout.LayoutParams(-1,-1));
        activity.setContentView(root);
        View decor=activity.getWindow().getDecorView();
        layout(decor);
        List<String> observations=new ArrayList<>();
        try(LiquidGlassController controller=new LiquidGlassController(activity,options(true),observations::add)) {
            controller.onActivityResumed(activity);
            Object monitor=monitor(controller,decor);
            assertSame(media,monitorField(monitor,"source"));
            assertNotSame(original,navigation.getBackground());
            Runnable capture=(Runnable)monitorField(monitor,"capture");
            capture.run();
            android.os.Handler handler=(android.os.Handler)monitorField(controller,"main");
            assertFalse(handler.hasCallbacks(capture));
            assertEquals(1,observations.stream().filter(line->line.contains("backdrop=compat_api")).count());
        } finally {activity.finish();}
    }
    @Test public void disablingOrPausingReleasesEachWindowsCaptureAndScanCallbacks() throws Exception {
        Activity activity=Robolectric.buildActivity(Activity.class).setup().get();
        FrameLayout root=new FrameLayout(activity);
        MainTitleBar navigation=new MainTitleBar(activity);
        root.addView(navigation,new FrameLayout.LayoutParams(-1,48));
        root.addView(new TextureView(activity),new FrameLayout.LayoutParams(-1,-1));
        activity.setContentView(root);
        View decor=activity.getWindow().getDecorView();
        try(LiquidGlassController controller=new LiquidGlassController(activity,options(true),null)){
            android.os.Handler handler=(android.os.Handler)monitorField(controller,"main");
            for(int i=0;i<20;i++){
                layout(decor);
                controller.onActivityResumed(activity);
                controller.setOptions(options(true));
                Object monitor=monitor(controller,decor);
                invokeMonitor(monitor,"onScrollChanged");
                Runnable scan=(Runnable)monitorField(monitor,"scan");
                Runnable capture=(Runnable)monitorField(monitor,"capture");
                assertTrue(handler.hasCallbacks(scan));
                assertTrue(handler.hasCallbacks(capture));
                if(i%2==0)controller.setOptions(options(false));
                else controller.onActivityPaused(activity);
                assertNull(monitor(controller,decor));
                assertFalse(handler.hasCallbacks(capture));
                assertFalse(handler.hasCallbacks(scan));
            }
        } finally {activity.finish();}
    }
    @Test public void anIncompleteWindowSnapshotKeepsOwnedNavigationButReleasesDetachedMedia() throws Exception {
        Activity a=Robolectric.buildActivity(Activity.class).setup().get();
        FrameLayout root=new FrameLayout(a);MainTitleBar navigation=new MainTitleBar(a);
        Drawable original=new ColorDrawable(Color.BLACK);
        navigation.setBackground(original);root.addView(navigation,new FrameLayout.LayoutParams(-1,48));
        TextureView media=new TextureView(a);root.addView(media,new FrameLayout.LayoutParams(-1,-1));
        a.setContentView(root);layout(a.getWindow().getDecorView());
        LiquidGlassController controller=new LiquidGlassController(a,options(true,false,"{}",false),null);
        try {
            controller.onActivityResumed(a);assertNotSame(original,navigation.getBackground());
            Object monitor=monitor(controller,a.getWindow().getDecorView());
            assertSame(media,monitorField(monitor,"source"));
            root.removeView(media);
            for(int i=0;i<LiquidGlassTargets.MAX_NODES;i++)root.addView(new View(a));
            root.getViewTreeObserver().dispatchOnGlobalLayout();
            ShadowLooper.shadowMainLooper().idleFor(Duration.ofMillis(120));
            assertNotSame("An incomplete tree cannot discard an attached owned binding",original,navigation.getBackground());
            assertNull("An incomplete tree cannot reuse a detached capture source",monitorField(monitor,"source"));
        } finally {controller.close();a.finish();}
    }
    @Test public void aKnownBottomDockIsStyledBeforeItsFirstDrawAfterReveal() throws Exception {
        Activity a=Robolectric.buildActivity(Activity.class).setup().get();
        CountingFrameLayout root=new CountingFrameLayout(a);FrameLayout bottom=bottom(a);
        FrameLayout.LayoutParams params=new FrameLayout.LayoutParams(-1,48,Gravity.BOTTOM);
        Drawable nativeBackground=new ColorDrawable(Color.BLACK);
        RelativeLayout feed=new RelativeLayout(a),actions=new RelativeLayout(a);
        feed.setId(0x7f0a01db);actions.setId(0x7f0a4000);
        RelativeLayout.LayoutParams actionParams=new RelativeLayout.LayoutParams(80,48);
        actionParams.addRule(RelativeLayout.ALIGN_PARENT_BOTTOM);actionParams.addRule(RelativeLayout.CENTER_HORIZONTAL);
        feed.addView(actions,actionParams);root.addView(feed,new FrameLayout.LayoutParams(-1,-1));
        bottom.setBackground(nativeBackground);bottom.setVisibility(View.GONE);root.addView(bottom,params);
        a.setContentView(root);View decor=a.getWindow().getDecorView();layout(decor);
        LiquidGlassController controller=new LiquidGlassController(a,options(true),null);
        try {
            controller.onActivityResumed(a);
            assertSame(nativeBackground,bottom.getBackground());
            bottom.setVisibility(View.VISIBLE);layout(decor);
            root.resetChildCountReads();
            assertTrue("Do not present the native dock layout before the themed layout commits",
                    decor.getViewTreeObserver().dispatchOnPreDraw());
            assertNotSame("A known dock must not wait for the 100 ms discovery task",nativeBackground,bottom.getBackground());
            assertEquals("A reveal must reuse existing discovery",0,root.childCountReads());
            assertTrue(params.height>=72);
            layout(decor);
            assertTrue("The dock's final layout must reserve room before drawing the action group",
                    decor.getViewTreeObserver().dispatchOnPreDraw());
            assertTrue(actionParams.bottomMargin>0);
            layout(decor);
            assertFalse("Ready geometry may be drawn immediately",decor.getViewTreeObserver().dispatchOnPreDraw());
        } finally {controller.close();a.finish();}
    }
    @Test public void pendingFooterLayoutDoesNotPaintNewControlsAtTheirOldPosition() throws Exception {
        Activity a=Robolectric.buildActivity(Activity.class).setup().get();
        FrameLayout root=new FrameLayout(a),bottom=bottom(a);
        RelativeLayout feed=new RelativeLayout(a),actions=new RelativeLayout(a);
        Button unrelated=new Button(a);
        feed.setId(0x7f0a01db);actions.setId(0x7f0a4000);
        RelativeLayout.LayoutParams actionParams=new RelativeLayout.LayoutParams(80,48);
        actionParams.addRule(RelativeLayout.ALIGN_PARENT_BOTTOM);actionParams.addRule(RelativeLayout.CENTER_HORIZONTAL);
        actions.setVisibility(View.GONE);actions.setAlpha(.65f);
        feed.addView(actions,actionParams);feed.addView(unrelated,new RelativeLayout.LayoutParams(50,50));
        root.addView(feed,new FrameLayout.LayoutParams(-1,-1));
        bottom.setVisibility(View.GONE);root.addView(bottom,new FrameLayout.LayoutParams(-1,48,Gravity.BOTTOM));
        a.setContentView(root);View decor=a.getWindow().getDecorView();layout(decor);
        LiquidGlassController controller=new LiquidGlassController(a,options(true),null);
        try {
            controller.onActivityResumed(a);
            assertFalse(decor.getViewTreeObserver().dispatchOnPreDraw());
            actions.setVisibility(View.VISIBLE);bottom.setVisibility(View.VISIBLE);layout(decor);
            assertTrue(decor.getViewTreeObserver().dispatchOnPreDraw());
            layout(decor);
            actionParams.height=56;actions.requestLayout();
            assertFalse("A pending target alone must not cancel the window draw",decor.getViewTreeObserver().dispatchOnPreDraw());
            assertEquals("The group must not be drawn at its obsolete position",0f,actions.getTransitionAlpha(),0f);
            assertEquals(.65f,actions.getAlpha(),0f);
            assertEquals(1f,unrelated.getTransitionAlpha(),0f);
            assertEquals(View.VISIBLE,actions.getVisibility());
            layout(decor);
            assertTrue(decor.getViewTreeObserver().dispatchOnPreDraw());
            assertTrue(actionParams.bottomMargin>0);
            layout(decor);
            assertFalse(decor.getViewTreeObserver().dispatchOnPreDraw());
            assertEquals("The first stable layout exposes the group",1f,actions.getTransitionAlpha(),0f);
            assertEquals(.65f,actions.getAlpha(),0f);

            actions.setVisibility(View.GONE);bottom.setVisibility(View.GONE);layout(decor);
            for(int i=0;i<3;i++){decor.getViewTreeObserver().dispatchOnPreDraw();layout(decor);}
            actions.setVisibility(View.VISIBLE);bottom.setVisibility(View.VISIBLE);layout(decor);
            decor.getViewTreeObserver().dispatchOnPreDraw();layout(decor);
            actionParams.height=64;actions.requestLayout();
            decor.getViewTreeObserver().dispatchOnPreDraw();
            assertEquals(0f,actions.getTransitionAlpha(),0f);
            ShadowLooper.shadowMainLooper().idleFor(Duration.ofMillis(95));
            assertEquals("A stalled layout must not leave controls hidden",1f,actions.getTransitionAlpha(),0f);
        } finally {controller.close();a.finish();}
    }
    @Test public void aRevealedDockWithNewMediaIsNotStyledFromTheStaleInventory() throws Exception {
        Activity a=Robolectric.buildActivity(Activity.class).setup().get();
        FrameLayout root=new FrameLayout(a),bottom=bottom(a);
        Drawable nativeBackground=new ColorDrawable(Color.BLACK);
        bottom.setBackground(nativeBackground);bottom.setVisibility(View.GONE);
        root.addView(bottom,new FrameLayout.LayoutParams(-1,48,Gravity.BOTTOM));
        a.setContentView(root);View decor=a.getWindow().getDecorView();layout(decor);
        LiquidGlassController controller=new LiquidGlassController(a,options(true),null);
        try {
            controller.onActivityResumed(a);
            bottom.addView(new TextureView(a),new FrameLayout.LayoutParams(30,30));
            bottom.setVisibility(View.VISIBLE);layout(decor);
            assertFalse(decor.getViewTreeObserver().dispatchOnPreDraw());
            assertSame("The late media subtree must keep its native background",nativeBackground,bottom.getBackground());
        } finally {controller.close();a.finish();}
    }
    @Test public void hostOwnedBackgroundAndLayoutReplacementSurvivePauseAndClose() {
        Activity a=Robolectric.buildActivity(Activity.class).setup().get();
        LiquidGlassController controller=new LiquidGlassController(a,options(true),null);
        try {
            FrameLayout root=new FrameLayout(a);MainTitleBar navigation=new MainTitleBar(a);
            FrameLayout.LayoutParams params=new FrameLayout.LayoutParams(-1,48);root.addView(navigation,params);a.setContentView(root);
            layout(a.getWindow().getDecorView());controller.onActivityResumed(a);
            Drawable host=new ColorDrawable(0xFF123456);navigation.setBackground(host);
            params.height=100;params.rightMargin=9;navigation.setPadding(13,14,15,16);
            controller.onActivityPaused(a);controller.close();
            assertSame(host,navigation.getBackground());assertEquals(100,params.height);assertEquals(9,params.rightMargin);
            assertEquals(13,navigation.getPaddingLeft());assertEquals(14,navigation.getPaddingTop());
            assertEquals(15,navigation.getPaddingRight());assertEquals(16,navigation.getPaddingBottom());
        } finally {controller.close();a.finish();}
    }
    @Test public void knownNavigationInAnOpenWindowRestoresAndReattachesAfterPauseResume() {
        Activity a=Robolectric.buildActivity(Activity.class).setup().get();
        LiquidGlassController controller=new LiquidGlassController(a,options(true),null);
        android.app.Dialog dialog=new android.app.Dialog(a);
        try {
            controller.onActivityResumed(a);FrameLayout root=new FrameLayout(a);MainTitleBar navigation=new MainTitleBar(a);
            Drawable original=new ColorDrawable(0xFF222222);navigation.setBackground(original);
            root.addView(navigation,new FrameLayout.LayoutParams(-1,48));Button button=new Button(a);button.setText("分享");
            Drawable buttonBackground=button.getBackground();root.addView(button,new FrameLayout.LayoutParams(110,48));
            dialog.setContentView(root,new android.view.ViewGroup.LayoutParams(360,800));dialog.show();
            layout(dialog.getWindow().getDecorView());controller.onWindow(dialog.getWindow().getDecorView());
            assertNotSame(original,navigation.getBackground());assertSame(buttonBackground,button.getBackground());
            controller.onActivityPaused(a);assertSame(original,navigation.getBackground());
            controller.onActivityResumed(a);assertNotSame(original,navigation.getBackground());
            assertSame(buttonBackground,button.getBackground());
            controller.onWindowClosed(dialog.getWindow().getDecorView());assertSame(original,navigation.getBackground());
        } finally {controller.close();dialog.dismiss();a.finish();}
    }
    @Test @Config(sdk=35,qualifiers="w360dp-h800dp-mdpi")
    public void ordinaryControlsFollowNavigationWhileTheirMaterialAndTheInputStayNative() {
        ActivityController<Activity> lifecycle=Robolectric.buildActivity(Activity.class).setup();Activity a=lifecycle.get();
        ShadowSensorManager sensors=Shadow.extract((SensorManager)RuntimeEnvironment.getApplication().getSystemService(android.content.Context.SENSOR_SERVICE));
        Sensor gravity=ShadowSensor.newInstance(Sensor.TYPE_GRAVITY);sensors.addSensor(gravity);
        LiquidGlassController controller=new LiquidGlassController(a,options(true,true,"{}",false),null);
        try {
            FrameLayout root=new FrameLayout(a);MainTitleBar navigation=new MainTitleBar(a);
            root.addView(navigation,new FrameLayout.LayoutParams(-1,48));
            FrameLayout like=new FrameLayout(a);like.setId(0x7f0a30de);
            TextView description=new TextView(a);description.setText("视频描述");
            ImageView image=new ImageView(a);image.setClickable(true);
            View[] controls={like,new Button(a),new EditText(a),description,image};
            Drawable[] originals=new Drawable[controls.length];
            for(int i=0;i<controls.length;i++) {
                View control=controls[i];originals[i]=new ColorDrawable(Color.DKGRAY);control.setBackground(originals[i]);
                control.setTranslationX(7);control.setTranslationY(-3);
                FrameLayout.LayoutParams placement=new FrameLayout.LayoutParams(110,48);
                placement.leftMargin=30;placement.topMargin=120+i*90;root.addView(control,placement);
            }
            a.setContentView(root);lifecycle.visible().windowFocusChanged(true);
            ShadowChoreographer.setPaused(true);ShadowChoreographer.setFrameDelay(Duration.ofMillis(16));
            layout(a.getWindow().getDecorView());controller.onActivityResumed(a);
            SensorEvent sample=ShadowSensorManager.createSensorEvent(3);sample.sensor=gravity;sample.timestamp=100_000_000L;
            sample.values[2]=9.80665f;sensors.sendSensorEventToListeners(sample);
            sample=ShadowSensorManager.createSensorEvent(3);sample.sensor=gravity;sample.timestamp=200_000_000L;
            sample.values[0]=-9.80665f;sample.values[2]=9.80665f;sensors.sendSensorEventToListeners(sample);
            ShadowLooper.shadowMainLooper().idleFor(Duration.ofSeconds(2));
            assertTrue("The navigation must actually move to exercise controller target selection",navigation.getTranslationX()>0);
            for(int i=0;i<controls.length;i++) {
                assertSame("Only navigation receives glass material",originals[i],controls[i].getBackground());
                if(controls[i] instanceof android.widget.EditText || controls[i]==like) {
                    assertEquals(7f,controls[i].getTranslationX(),0);assertEquals(-3f,controls[i].getTranslationY(),0);
                }else assertTrue("Visible native controls follow the same tilt: "+controls[i].getClass().getSimpleName(),
                        controls[i].getTranslationX()>7);
            }
            controller.setOptions(options(false));assertEquals(0f,navigation.getTranslationX(),0);
            for(View control:controls){assertEquals(7f,control.getTranslationX(),0);assertEquals(-3f,control.getTranslationY(),0);}
        } finally {controller.close();a.finish();}
    }
    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void hotIconAndLabelOptionsKeepBusinessClicksAndRestoreTheOriginalNavigationPresentation() {
        Activity a=Robolectric.buildActivity(Activity.class).setup().get();
        TextView title=new TextView(a);title.setText("推荐");title.setTextSize(18);title.setIncludeFontPadding(true);
        float originalSize=title.getTextSize();AtomicInteger clicks=new AtomicInteger();title.setOnClickListener(v->clicks.incrementAndGet());
        Drawable originalIcon=new ColorDrawable(Color.RED);originalIcon.setBounds(0,0,4,4);
        title.setCompoundDrawables(null,originalIcon,null,null);title.setCompoundDrawablePadding(7);
        MainTitleBar navigation=new MainTitleBar(a);navigation.addView(new HomeTopTabItemViewNew(a,"homepage_hot",title));
        FrameLayout root=new FrameLayout(a);root.addView(navigation,new FrameLayout.LayoutParams(-1,48));
        ImageView feedLike=new ImageView(a);feedLike.setId(0x7f0a30ca);feedLike.setScaleType(ImageView.ScaleType.CENTER_CROP);
        Drawable originalFeed=new ColorDrawable(Color.MAGENTA);feedLike.setImageDrawable(originalFeed);
        FrameLayout.LayoutParams feedParams=new FrameLayout.LayoutParams(83,83,Gravity.BOTTOM|Gravity.RIGHT);
        root.addView(feedLike,feedParams);a.setContentView(root);
        Drawable background=new ColorDrawable(Color.BLACK);navigation.setBackground(background);layout(a.getWindow().getDecorView());
        String icons=HomeUiCustomizationSettings.putIcon("{}","nav_top:homepage_hot",HomeUiIconFixtures.webp(8,8,Color.BLUE));
        icons=HomeUiCustomizationSettings.putIcon(icons,"feed_like",HomeUiIconFixtures.webp(8,8,Color.GREEN));
        LiquidGlassController controller=new LiquidGlassController(a,options(false,false,icons,true),null);
        try {
            controller.onActivityResumed(a);assertSame(originalIcon,title.getCompoundDrawables()[1]);
            controller.setOptions(options(true,false,icons,true));layout(a.getWindow().getDecorView());
            Drawable imported=title.getCompoundDrawables()[1];assertNotSame(originalIcon,imported);
            Drawable feedImported=feedLike.getDrawable();assertNotSame(originalFeed,feedImported);
            assertEquals(24,feedImported.getIntrinsicWidth());assertEquals(ImageView.ScaleType.CENTER,feedLike.getScaleType());
            assertSame(feedParams,feedLike.getLayoutParams());assertEquals(83,feedParams.width);assertEquals(83,feedParams.height);
            assertEquals(0,title.getTextSize(),0);assertFalse(title.getIncludeFontPadding());
            assertEquals("推荐",title.getText().toString());assertTrue(title.performClick());assertEquals(1,clicks.get());
            controller.setOptions(options(true,false,icons,false));layout(a.getWindow().getDecorView());
            assertTrue(title.getTextSize()>0);assertTrue(title.getTextSize()<originalSize);
            assertSame(imported,title.getCompoundDrawables()[1]);
            controller.setOptions(options(false,false,icons,true));
            assertSame(background,navigation.getBackground());assertSame(originalIcon,title.getCompoundDrawables()[1]);
            assertSame(originalFeed,feedLike.getDrawable());assertEquals(ImageView.ScaleType.CENTER_CROP,feedLike.getScaleType());
            assertSame(feedParams,feedLike.getLayoutParams());assertEquals(83,feedParams.width);assertEquals(83,feedParams.height);
            assertEquals(originalSize,title.getTextSize(),0);assertEquals(7,title.getCompoundDrawablePadding());assertTrue(title.getIncludeFontPadding());
            controller.setOptions(options(true,false,icons,true));assertEquals(0,title.getTextSize(),0);
            controller.onActivityPaused(a);assertSame(originalIcon,title.getCompoundDrawables()[1]);assertEquals(originalSize,title.getTextSize(),0);
            assertSame(originalFeed,feedLike.getDrawable());assertEquals(ImageView.ScaleType.CENTER_CROP,feedLike.getScaleType());
            controller.onActivityResumed(a);assertEquals(0,title.getTextSize(),0);assertEquals("推荐",title.getText().toString());
            assertNotSame(originalFeed,feedLike.getDrawable());assertEquals(ImageView.ScaleType.CENTER,feedLike.getScaleType());
            controller.close();assertSame(originalIcon,title.getCompoundDrawables()[1]);assertEquals(originalSize,title.getTextSize(),0);
            assertSame(originalFeed,feedLike.getDrawable());assertEquals(ImageView.ScaleType.CENTER_CROP,feedLike.getScaleType());
            assertSame(feedParams,feedLike.getLayoutParams());
        } finally {controller.close();a.finish();}
    }
    @Test public void preDrawHostTextFailureReleasesTheNavigationWithoutEscapingIntoTheHost() {
        Activity a=Robolectric.buildActivity(Activity.class).setup().get();
        X.ThrowingLabel title=new X.ThrowingLabel(a);title.setText("推荐");title.setTextSize(18);
        MainTitleBar navigation=new MainTitleBar(a);navigation.addView(new HomeTopTabItemViewNew(a,"homepage_hot",title));
        Drawable original=new ColorDrawable(Color.BLACK);navigation.setBackground(original);
        FrameLayout root=new FrameLayout(a);root.addView(navigation,new FrameLayout.LayoutParams(-1,48));a.setContentView(root);
        layout(a.getWindow().getDecorView());List<String> messages=new ArrayList<>();
        LiquidGlassController controller=new LiquidGlassController(a,options(true),messages::add);
        try {
            controller.onActivityResumed(a);assertNotSame(original,navigation.getBackground());
            title.hostSizeThenRejectFurtherStyle();
            a.getWindow().getDecorView().getViewTreeObserver().dispatchOnPreDraw();
            assertSame("A failing host setter must release the navigation material",original,navigation.getBackground());
            assertEquals(20f,title.getTextSize(),0);
            assertTrue(messages.stream().anyMatch(message->message.contains("window_disabled=IllegalStateException")));
        } finally {controller.close();a.finish();}
    }
    @Test @Config(sdk=35,qualifiers="w360dp-h320dp-mdpi")
    public void aShortViewportKeepsRejectedBottomGlassStableUntilTheViewportChanges() throws Exception {
        Activity a=Robolectric.buildActivity(Activity.class).setup().get();
        FrameLayout root=new FrameLayout(a),bottom=bottom(a);
        FrameLayout.LayoutParams params=new FrameLayout.LayoutParams(-1,48,Gravity.BOTTOM);root.addView(bottom,params);
        Drawable original=new ColorDrawable(Color.BLACK);bottom.setBackground(original);a.setContentView(root);
        View decor=a.getWindow().getDecorView();layout(decor,360,320);
        int originalWrites=(Integer)bottom.getClass().getMethod("getBackgroundWrites").invoke(bottom);
        List<String> observations=new ArrayList<>();
        LiquidGlassController controller=new LiquidGlassController(a,options(true),observations::add);
        try {
            controller.onActivityResumed(a);assertNotSame(original,bottom.getBackground());
            for(int i=0;i<8;i++) {
                layout(decor,360,320);decor.getViewTreeObserver().dispatchOnPreDraw();
                decor.getViewTreeObserver().dispatchOnGlobalLayout();ShadowLooper.shadowMainLooper().idleFor(Duration.ofMillis(120));
                assertEquals("The real window keeps the short viewport throughout delayed scans",320,decor.getHeight());
            }
            layout(decor,360,320);decor.getViewTreeObserver().dispatchOnPreDraw();
            assertSame("A content-sized capsule that exceeds the viewport guard must fall back once",original,bottom.getBackground());
            assertEquals("Fallback restores the host LayoutParams height",48,params.height);
            layout(decor,360,320);
            assertEquals("The next layout measures the restored host height",48,bottom.getHeight());
            assertEquals("Repeated layout scans must not alternate apply/restore",originalWrites+2,
                    (int)(Integer)bottom.getClass().getMethod("getBackgroundWrites").invoke(bottom));
            RuntimeEnvironment.setQualifiers("w360dp-h800dp-mdpi");
            a.getWindow().setLayout(360,800);
            layout(decor,360,800);decor.getViewTreeObserver().dispatchOnGlobalLayout();
            ShadowLooper.shadowMainLooper().idleFor(Duration.ofMillis(120));
            assertEquals("WindowManager completes the larger viewport before scanning: "+observations,800,decor.getHeight());
            layout(decor,360,800);decor.getViewTreeObserver().dispatchOnPreDraw();
            decor.getViewTreeObserver().dispatchOnGlobalLayout();ShadowLooper.shadowMainLooper().idleFor(Duration.ofMillis(120));
            layout(decor,360,800);
            assertNotSame("A larger viewport may retry navigation glass: "+observations,original,bottom.getBackground());
            assertTrue(bottom.getHeight()>=72);
        } finally {controller.close();a.finish();}
    }
    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    public void bottomOwnerKeepsFiveClickableIconSlotsAndRestoresTheLatestHostSkin() throws Exception {
        Activity a=Robolectric.buildActivity(Activity.class).setup().get();
        FrameLayout root=new FrameLayout(a),bottom=bottom(a);
        FrameLayout.LayoutParams params=new FrameLayout.LayoutParams(-1,48,Gravity.BOTTOM);root.addView(bottom,params);
        ImageView background=new ImageView(a);background.setId(0x7f0a1435);
        Drawable skin=new ColorDrawable(Color.DKGRAY),image=new ColorDrawable(Color.GRAY);
        background.setBackground(skin);background.setImageDrawable(image);bottom.addView(background,new FrameLayout.LayoutParams(-1,-1));
        LinearLayout row=new LinearLayout(a);row.setId(0x7f0a7983);row.setOrientation(LinearLayout.HORIZONTAL);
        bottom.addView(row,new FrameLayout.LayoutParams(-1,-1));AtomicInteger clicks=new AtomicInteger();
        String icons="{}";String[] ids={"homepage_home","homepage_familiar","preview_publish","homepage_notification","homepage_profile"};
        for(int i=0;i<5;i++) {
            BottomTab tab=new BottomTab(a,ids[i],new String[]{"首页","朋友","发布","消息","我"}[i]);
            tab.getTabTitle().setTextSize(16);tab.getTabTitle().setLayoutParams(new FrameLayout.LayoutParams(-2,-2,Gravity.CENTER));
            tab.setOnClickListener(view->clicks.incrementAndGet());row.addView(tab,new LinearLayout.LayoutParams(0,-1,1));
            icons=HomeUiCustomizationSettings.putIcon(icons,"nav_bottom:"+ids[i],HomeUiIconFixtures.webp(8,8,Color.BLUE));
        }
        a.setContentView(root);layout(a.getWindow().getDecorView());
        assertEquals(Boolean.TRUE,LiquidGlassTargets.find(root).get(bottom));
        LiquidGlassController controller=new LiquidGlassController(a,options(true,false,icons,false),null);
        try {
            controller.onActivityResumed(a);layout(a.getWindow().getDecorView());
            assertNotNull(bottom.getBackground());assertTrue(bottom.getWidth()<root.getWidth());assertTrue(bottom.getHeight()>=72);
            assertNotSame(skin,background.getBackground());assertSame(image,background.getDrawable());
            int width=row.getChildAt(0).getWidth();
            for(int i=0;i<5;i++) {
                BottomTab tab=(BottomTab)row.getChildAt(i);TextView title=tab.getTabTitle();
                assertTrue(Math.abs(width-tab.getWidth())<=1);assertTrue(tab.performClick());
                assertNotNull(title.getCompoundDrawables()[1]);assertTrue(title.getTextSize()<=11);
                Rect bounds=new Rect(0,0,title.getWidth(),title.getHeight());bottom.offsetDescendantRectToMyCoords(title,bounds);
                assertTrue(bounds.left>=0 && bounds.top>=0 && bounds.right<=bottom.getWidth() && bounds.bottom<=bottom.getHeight());
            }
            assertEquals(5,clicks.get());Drawable latest=new ColorDrawable(Color.MAGENTA);background.setBackground(latest);
            a.getWindow().getDecorView().getViewTreeObserver().dispatchOnPreDraw();assertNotSame(latest,background.getBackground());
            controller.close();assertSame(latest,background.getBackground());assertSame(image,background.getDrawable());
            assertNull(bottom.getBackground());assertEquals(-1,params.width);assertEquals(48,params.height);
        } finally {controller.close();a.finish();}
    }
    @Test public void navigationSkinUsesBackgroundAndRespectsHostClearingIt() {
        Activity a=Robolectric.buildActivity(Activity.class).setup().get();
        try {
            ImageView image=new ImageView(a);Drawable skin=new ColorDrawable(0xFF222222),content=new ColorDrawable(0xFF555555);
            image.setBackground(skin);image.setImageDrawable(content);
            LiquidGlassController.NavigationBackground state=new LiquidGlassController.NavigationBackground(image);
            assertNotSame(skin,image.getBackground());assertSame(content,image.getDrawable());
            image.setBackground(null);state.sync();state.close();assertNull(image.getBackground());
            image.setBackground(skin);state=new LiquidGlassController.NavigationBackground(image);state.close();assertSame(skin,image.getBackground());
        } finally {a.finish();}
    }
    private static void layout(View root) {
        layout(root,360,800);
    }
    private static void layout(View root,int width,int height) {
        root.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height,View.MeasureSpec.EXACTLY));root.layout(0,0,width,height);
    }
    private static Object monitor(LiquidGlassController controller,View root) throws Exception {
        Field windows=LiquidGlassController.class.getDeclaredField("windows");windows.setAccessible(true);
        return ((Map<?,?>)windows.get(controller)).get(root);
    }
    private static void invokeMonitor(Object monitor,String callback) throws Exception {
        Method method=monitor.getClass().getDeclaredMethod(callback);method.setAccessible(true);method.invoke(monitor);
    }
    private static Object monitorField(Object monitor,String name) throws Exception {
        Field field=monitor.getClass().getDeclaredField(name);field.setAccessible(true);return field.get(monitor);
    }
    private static FrameLayout bottom(Activity a) throws Exception {
        return (FrameLayout)Class.forName("X.1JgG").getConstructor(android.content.Context.class).newInstance(a);
    }
}
