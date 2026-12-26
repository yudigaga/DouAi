package com.douai.module.feature;

import android.app.Activity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.GridLayout;
import android.widget.LinearLayout;

import androidx.constraintlayout.widget.ConstraintLayout;
import androidx.core.widget.NestedScrollView;

import com.douai.module.scan.HostAdaptation;
import com.ss.android.ugc.aweme.notification.sidebar.view.SideBarNoticeContentView;
import com.ss.android.ugc.aweme.sidebar.panel.ui.template.cell.CardModuleView;
import com.ss.android.ugc.aweme.sidebar.panel.ui.SideBarNestedScrollView;
import com.ss.android.ugc.aweme.sidebar.profilesidebar.panel.ui.ProfileSideBarFrameLayout;
import com.ss.android.ugc.aweme.sidebar.profilesidebar.panel.ui.ProfileSideBarNestedScrollView;
import com.ss.android.ugc.aweme.sidebar.profilesidebar.panel.ui.ProfileSideBarStretchScrollView;
import com.ss.android.ugc.aweme.views.RoundedFrameLayout;
import com.ss.android.ugc.aweme.views.RoundedLinearLayout;

import java.util.Map;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(manifest = Config.NONE, sdk = 35)
public final class LiquidGlassSidebarTargetsTest {
    private Activity activity;
    private HostAdaptation.Profile previousProfile;

    @Before public void setUp() {
        activity = Robolectric.buildActivity(Activity.class).setup().get();
        previousProfile = HostAdaptation.currentProfile();
        HostAdaptation.setCurrentProfile(HostAdaptation.PROFILE_413);
    }

    @After public void tearDown() {
        HostAdaptation.setCurrentProfile(previousProfile);
        activity.finish();
    }

    @Test public void exact413SidebarSelectsOnlyTheStationaryContentBackground() {
        Fixture fixture = new Fixture(new SideBarNestedScrollView(activity));
        show(fixture.root);

        assertEquals(Map.of(fixture.panel, false), LiquidGlassTargets.find(fixture.root));
        assertFalse(LiquidGlassTargets.movable(fixture.panel));
    }

    @Test public void douyin417RequiresTheNewFrameAndGridWithinTheVerifiedSidebar() {
        HostAdaptation.setCurrentProfile(HostAdaptation.PROFILE_417);
        Fixture fixture = new Fixture(new SideBarNestedScrollView(activity));
        RoundedLinearLayout card = gridCard();
        fixture.modules.addView(card, new LinearLayout.LayoutParams(-1, 80));
        show(fixture.root);
        assertTrue(LiquidGlassTargets.find(fixture.root).isEmpty());
        ((View) fixture.scroll.getParent()).setId(0x7f0a7b16);
        assertEquals(Map.of(fixture.panel, false), LiquidGlassTargets.find(fixture.root));
        card.getChildAt(0).setId(0x7f0a1a27);
        assertEquals(Map.of(fixture.panel, false, card, false), LiquidGlassTargets.find(fixture.root));
    }

    @Test public void matchingIdOnAnOrdinaryScrollViewDoesNotSelectThePanel() {
        Fixture fixture = new Fixture(new NestedScrollView(activity));
        show(fixture.root);

        assertTrue(LiquidGlassTargets.find(fixture.root).isEmpty());
    }

    @Test public void correctNativeScrollViewWithoutTheDirectModuleListDoesNotSelectThePanel() {
        Fixture fixture = new Fixture(new SideBarNestedScrollView(activity));
        fixture.scroll.removeView(fixture.modules);
        FrameLayout extra = new FrameLayout(activity);
        extra.addView(fixture.modules, new FrameLayout.LayoutParams(-1, 160));
        fixture.scroll.addView(extra, new FrameLayout.LayoutParams(-1, -2));
        show(fixture.root);

        assertTrue(LiquidGlassTargets.find(fixture.root).isEmpty());
    }

    @Test public void olderProfileDoesNotUseThe413SidebarShape() {
        HostAdaptation.setCurrentProfile(HostAdaptation.PROFILE_410);
        Fixture fixture = new Fixture(new SideBarNestedScrollView(activity));
        show(fixture.root);

        assertTrue(LiquidGlassTargets.find(fixture.root).isEmpty());
    }

    @Test public void roundedGridCardRequiresTheVerifiedModuleListParent() {
        Fixture fixture = new Fixture(new SideBarNestedScrollView(activity));
        RoundedLinearLayout card = gridCard();
        fixture.modules.addView(card, new LinearLayout.LayoutParams(-1, 80));
        fixture.root.addView(gridCard(), new FrameLayout.LayoutParams(-1, 80));
        show(fixture.root);

        assertEquals(Map.of(fixture.panel, false, card, false), LiquidGlassTargets.find(fixture.root));
    }

    @Test public void noticeCardMatchesTheColoredShellAndRejectsAnUnrelatedCustomCard() {
        Fixture fixture = new Fixture(new SideBarNestedScrollView(activity));
        RoundedFrameLayout notification = noticeCard(true);
        fixture.modules.addView(notification, new LinearLayout.LayoutParams(-1, 80));
        fixture.modules.addView(noticeCard(false), new LinearLayout.LayoutParams(-1, 80));
        show(fixture.root);

        assertEquals(Map.of(fixture.panel, false, notification, false), LiquidGlassTargets.find(fixture.root));
    }

    @Test public void opaqueModuleWrapperExposesOnlyOwnedCardBackgrounds() {
        Fixture fixture = new Fixture(new SideBarNestedScrollView(activity));
        RoundedLinearLayout nativeCard = gridCard();
        fixture.modules.addView(nativeCard, new LinearLayout.LayoutParams(-1, -2));
        HomeSidebarModuleHook.Binding binding = HomeSidebarModuleHook.Binding.attach(nativeCard, false, (id, owner) -> { });
        assertSame(binding.module, LiquidGlassSidebarSurfaces.modulePanel(binding.view()));
        assertSame(nativeCard, LiquidGlassSidebarSurfaces.moduleNativePanel(binding.view()));
        fixture.modules.removeView(binding.view());
        fixture.root.addView(binding.view(), new FrameLayout.LayoutParams(-1, -2));

        assertNull(LiquidGlassSidebarSurfaces.modulePanel(binding.view()));
        assertNull(LiquidGlassSidebarSurfaces.moduleNativePanel(binding.view()));
    }

    @Test public void standaloneProfileSidebarUsesItsOwnVerifiedRoot() {
        FrameLayout root = new FrameLayout(activity);
        ConstraintLayout profile = new ConstraintLayout(activity);
        root.addView(profile, new FrameLayout.LayoutParams(-1, -1));
        FrameLayout frame = new ProfileSideBarFrameLayout(activity);
        frame.setId(0x7f0a7b60);
        profile.addView(frame, new ConstraintLayout.LayoutParams(-1, -1));
        LinearLayout bottom = new LinearLayout(activity);
        bottom.setId(0x7f0a1646);
        profile.addView(bottom, new ConstraintLayout.LayoutParams(-1, 20));
        ProfileSideBarStretchScrollView stretch = new ProfileSideBarStretchScrollView(activity);
        stretch.setId(0x7f0a74bc);
        frame.addView(stretch, new FrameLayout.LayoutParams(-1, -1));
        LinearLayout stretchList = new LinearLayout(activity);
        stretchList.setId(0x7f0a7b5d);
        stretch.addView(stretchList, new FrameLayout.LayoutParams(-1, 100));
        ProfileSideBarNestedScrollView nested = new ProfileSideBarNestedScrollView(activity);
        nested.setId(0x7f0a7ba9);
        frame.addView(nested, new FrameLayout.LayoutParams(-1, -1));
        LinearLayout nestedList = new LinearLayout(activity);
        nestedList.setId(0x7f0a7ba5);
        nested.addView(nestedList, new FrameLayout.LayoutParams(-1, 160));
        show(root);

        assertEquals(Map.of(profile, false), LiquidGlassTargets.find(root));
        frame.removeView(nested);
        assertTrue(LiquidGlassTargets.find(root).isEmpty());
    }

    private RoundedLinearLayout gridCard() {
        RoundedLinearLayout card = new RoundedLinearLayout(activity);
        card.setTag("grid_list");
        GridLayout grid = new GridLayout(activity);
        grid.setId(0x7f0a1a35);
        card.addView(grid);
        return card;
    }

    private RoundedFrameLayout noticeCard(boolean verifiedContent) {
        RoundedFrameLayout background = new RoundedFrameLayout(activity);
        background.setTag("custom_view_module");
        CardModuleView card = new CardModuleView(activity);
        card.addView(verifiedContent ? new SideBarNoticeContentView(activity) : new LinearLayout(activity));
        background.addView(card);
        return background;
    }

    private void show(FrameLayout root) {
        activity.setContentView(root);
        root.measure(View.MeasureSpec.makeMeasureSpec(360, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY));
        root.layout(0, 0, 360, 800);
    }

    private final class Fixture {
        final FrameLayout root = new FrameLayout(activity);
        final LinearLayout panel = new LinearLayout(activity);
        final LinearLayout modules = new LinearLayout(activity);
        final NestedScrollView scroll;

        Fixture(NestedScrollView scroll) {
            this.scroll = scroll;
            View closeScrim = new View(activity);
            closeScrim.setTag("home_sidebar");
            root.addView(closeScrim, new FrameLayout.LayoutParams(-1, -1));
            FrameLayout outer = new FrameLayout(activity);
            root.addView(outer, new FrameLayout.LayoutParams(-1, -1));
            panel.setId(0x7f0a1dfc);
            panel.setOrientation(LinearLayout.VERTICAL);
            outer.addView(panel, new FrameLayout.LayoutParams(-1, -1));
            FrameLayout content = new FrameLayout(activity);
            content.setId(0x7f0a7b60);
            panel.addView(content, new LinearLayout.LayoutParams(-1, -1));
            scroll.setId(0x7f0a7bdb);
            content.addView(scroll, new FrameLayout.LayoutParams(-1, -1));
            modules.setId(0x7f0a226b);
            scroll.addView(modules, new FrameLayout.LayoutParams(-1, 160));
        }
    }
}
