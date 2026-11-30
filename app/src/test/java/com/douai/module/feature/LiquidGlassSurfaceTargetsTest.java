package com.douai.module.feature;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.view.SurfaceView;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.RelativeLayout;
import android.widget.TextView;
import androidx.constraintlayout.widget.ConstraintLayout;
import com.bytedance.ies.dmt.ui.widget.tablayout.DmtTabLayout;
import com.bytedance.lighten.loader.SmartImageView;
import com.douai.module.scan.HostAdaptation;
import com.ss.android.ugc.aweme.discover.widget.BannerViewPager;
import com.ss.android.ugc.aweme.profile.model.User;
import com.ss.android.ugc.aweme.profile.ui.ProfileBannerLayout;
import com.ss.android.ugc.aweme.profile.widgets.NoticeConstraintLayout;
import java.util.Map;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(manifest = Config.NONE, sdk = 35)
public class LiquidGlassSurfaceTargetsTest {
    private static final int SELF_PROFILE_NAVIGATION = 0x7f0ab955;
    private static final int OTHER_PROFILE_NAVIGATION = 0x7f0ace79;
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

    @Test public void selfProfileUsesStationaryTitleBackgroundCardAndTabs() {
        assertProfileSurfaces(new ProfileFixture(activity, SELF_PROFILE_NAVIGATION));
    }

    @Test public void otherProfileUsesStationaryTitleBackgroundCardAndTabs() {
        assertProfileSurfaces(new ProfileFixture(activity, OTHER_PROFILE_NAVIGATION));
    }

    @Test public void profileCardAndTabIdsOutsideANativeProfileAreIgnored() {
        FrameLayout root = new FrameLayout(activity);
        NoticeConstraintLayout unrelatedPanel = new NoticeConstraintLayout(activity);
        unrelatedPanel.setId(0x7f0a942c);
        View unrelatedCard = new View(activity);
        unrelatedCard.setId(0x7f0a8688);
        unrelatedPanel.addView(unrelatedCard, new FrameLayout.LayoutParams(-1, 112));
        DmtTabLayout unrelatedTabs = new DmtTabLayout(activity);
        unrelatedTabs.setId(0x7f0a9455);
        unrelatedPanel.addView(unrelatedTabs, new FrameLayout.LayoutParams(-1, 48));
        root.addView(unrelatedPanel, new FrameLayout.LayoutParams(-1, 112));
        show(root);

        assertTrue(LiquidGlassTargets.find(root).isEmpty());
    }

    @Test public void douyin410DoesNotApplyThe413ProfileContract() {
        HostAdaptation.setCurrentProfile(HostAdaptation.PROFILE_410);
        ProfileFixture fixture = new ProfileFixture(activity, SELF_PROFILE_NAVIGATION);
        show(fixture.root);

        assertTrue(LiquidGlassTargets.find(fixture.root).isEmpty());
    }

    @Test public void profileCardAndTabsCanReadTheNativeUnderlyingTone() {
        ProfileFixture fixture = new ProfileFixture(activity, OTHER_PROFILE_NAVIGATION);
        ColorDrawable nativeTone = new ColorDrawable(Color.WHITE);
        fixture.coverFallback.setBackground(nativeTone);

        assertSame(nativeTone, LiquidGlassProfileSurfaces.toneBackground(fixture.cardBackground));
        assertSame(nativeTone, LiquidGlassProfileSurfaces.toneBackground(fixture.tabs));
        assertNull(LiquidGlassProfileSurfaces.toneBackground(fixture.titleBackground));
    }

    @Test public void profileToneUsesTheNativeForegroundContainers() {
        ProfileFixture fixture = new ProfileFixture(activity, SELF_PROFILE_NAVIGATION);

        assertSame(fixture.primaryDetails, LiquidGlassProfileSurfaces.foregroundScope(fixture.cardBackground));
        assertSame(fixture.tabs, LiquidGlassProfileSurfaces.foregroundScope(fixture.tabs));
        assertSame(fixture.titleBackground.getParent(), LiquidGlassProfileSurfaces.foregroundScope(fixture.titleBackground));
        assertNull(LiquidGlassProfileSurfaces.foregroundScope(fixture.coverFallback));
    }

    @Test public void profileIdentityFollowsTheBoundNativeUserOnTheSameRoot() {
        ProfileFixture self = new ProfileFixture(activity, SELF_PROFILE_NAVIGATION);
        ProfileFixture other = new ProfileFixture(activity, OTHER_PROFILE_NAVIGATION);
        View selfOwner = LiquidGlassProfileSurfaces.profileOwner(self.cardBackground);
        View otherOwner = LiquidGlassProfileSurfaces.profileOwner(other.cardBackground);
        assertNotNull(selfOwner);
        assertNotNull(otherOwner);
        assertNull(LiquidGlassProfileSurfaces.profileBinding(selfOwner));

        User ownUser = new User();
        User firstOtherUser = new User();
        self.banner.bind(ownUser);
        other.banner.bind(firstOtherUser);
        assertSame(ownUser, LiquidGlassProfileSurfaces.profileBinding(selfOwner));
        assertSame(firstOtherUser, LiquidGlassProfileSurfaces.profileBinding(otherOwner));

        User secondOtherUser = new User();
        other.banner.bind(secondOtherUser);
        assertSame(secondOtherUser, LiquidGlassProfileSurfaces.profileBinding(otherOwner));
        assertSame(ownUser, LiquidGlassProfileSurfaces.profileBinding(selfOwner));
        other.banner.bind(null);
        assertNull(LiquidGlassProfileSurfaces.profileBinding(otherOwner));
        assertNull(LiquidGlassProfileSurfaces.profileBinding(self.root));

        HostAdaptation.setCurrentProfile(HostAdaptation.PROFILE_410);
        assertNull(LiquidGlassProfileSurfaces.profileBinding(selfOwner));
    }

    @Test public void onlyNativeCoverImageHoldersCanProvideAProfileBackdrop() throws ReflectiveOperationException {
        ProfileFixture self = new ProfileFixture(activity, SELF_PROFILE_NAVIGATION);
        SmartImageView direct = new SmartImageView(activity);
        direct.setTag(hostHolder("X.12jf"));
        self.bannerPager.addView(direct);
        SmartImageView unrelatedPageItem = new SmartImageView(activity);
        self.bannerPager.addView(unrelatedPageItem);

        ProfileFixture other = new ProfileFixture(activity, OTHER_PROFILE_NAVIGATION);
        FrameLayout holder = new FrameLayout(activity);
        holder.setTag(hostHolder("X.12je"));
        other.bannerPager.addView(holder);
        FrameLayout coverRegion = new FrameLayout(activity);
        coverRegion.setId(0x7f0a85d1);
        holder.addView(coverRegion);
        SmartImageView inflated = new SmartImageView(activity);
        inflated.setId(0x7f0a860d);
        coverRegion.addView(inflated);

        self.coverGradient.setBackground((Drawable) hostHolder("X.12jo"));
        other.coverGradient.setBackground((Drawable) hostHolder("X.12jo"));
        assertTrue(LiquidGlassProfileSurfaces.isBackdropImage(direct));
        assertTrue(LiquidGlassProfileSurfaces.isBackdropImage(inflated));
        assertSame(self.coverGradient, LiquidGlassProfileSurfaces.gradientForImage(direct));
        assertSame(other.coverGradient, LiquidGlassProfileSurfaces.gradientForImage(inflated));
        assertFalse(LiquidGlassProfileSurfaces.isBackdropImage(other.bannerPager));
        assertFalse(LiquidGlassProfileSurfaces.isBackdropImage(holder));
        assertFalse(LiquidGlassProfileSurfaces.isBackdropImage(coverRegion));
        assertFalse(LiquidGlassProfileSurfaces.isBackdropImage(unrelatedPageItem));

        coverRegion.removeView(inflated);
        ImageView unrelatedImage = new ImageView(activity);
        unrelatedImage.setId(0x7f0a860d);
        coverRegion.addView(unrelatedImage);
        assertFalse(LiquidGlassProfileSurfaces.isBackdropImage(unrelatedImage));
        assertFalse(LiquidGlassProfileSurfaces.isBackdropImage(inflated));
        assertNull(LiquidGlassProfileSurfaces.gradientForImage(inflated));

        HostAdaptation.setCurrentProfile(HostAdaptation.PROFILE_410);
        assertFalse(LiquidGlassProfileSurfaces.isBackdropImage(direct));
    }

    @Test public void defaultProfileBackdropUsesItsExactGradientAndBannerBase() throws ReflectiveOperationException {
        ProfileFixture self = new ProfileFixture(activity, SELF_PROFILE_NAVIGATION);
        ProfileFixture other = new ProfileFixture(activity, OTHER_PROFILE_NAVIGATION);
        self.coverGradient.setBackground((Drawable) hostHolder("X.12jo"));
        other.coverGradient.setBackground((Drawable) hostHolder("X.12jo"));
        ColorDrawable selfBase = new ColorDrawable(Color.WHITE);
        ColorDrawable otherBase = new ColorDrawable(0x26ffffff);
        self.banner.setBackground(selfBase);
        other.banner.setBackground(otherBase);

        assertTrue(LiquidGlassProfileSurfaces.isBackdropGradient(self.coverGradient));
        assertTrue(LiquidGlassProfileSurfaces.isBackdropGradient(other.coverGradient));
        assertSame(selfBase, LiquidGlassProfileSurfaces.backdropBase(self.coverGradient));
        assertSame(otherBase, LiquidGlassProfileSurfaces.backdropBase(other.coverGradient));

        FrameLayout videoFragment = new FrameLayout(activity);
        other.cover.addView(videoFragment);
        videoFragment.addView(new SurfaceView(activity));
        View unrelated = new View(activity);
        unrelated.setId(0x7f0a938f);
        unrelated.setBackground((Drawable) hostHolder("X.12jo"));
        videoFragment.addView(unrelated);
        assertFalse(LiquidGlassProfileSurfaces.isBackdropGradient(unrelated));
        assertNull(LiquidGlassProfileSurfaces.backdropBase(unrelated));

        self.coverGradient.setBackgroundColor(Color.MAGENTA);
        assertFalse(LiquidGlassProfileSurfaces.isBackdropGradient(self.coverGradient));
        HostAdaptation.setCurrentProfile(HostAdaptation.PROFILE_410);
        assertFalse(LiquidGlassProfileSurfaces.isBackdropGradient(other.coverGradient));
    }

    @Test @org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
    public void bothProfilePagesPublishTheNativeGradientWithAFlatCover() throws ReflectiveOperationException {
        for(int navigationId:new int[]{SELF_PROFILE_NAVIGATION,OTHER_PROFILE_NAVIGATION}){
            ProfileFixture fixture=new ProfileFixture(activity,navigationId);
            fixture.banner.setBackgroundColor(Color.WHITE);
            Drawable gradient=(Drawable)hostHolder("X.12jo");
            fixture.coverGradient.setBackground(gradient);
            SmartImageView photo=new SmartImageView(activity);
            photo.setTag(hostHolder("X.12jf"));
            ColorDrawable flat=new ColorDrawable(Color.WHITE);
            photo.setImageDrawable(flat);
            fixture.bannerPager.addView(photo,new FrameLayout.LayoutParams(360,220));
            show(fixture.root);
            photo.layout(0,0,360,220);
            flat.setBounds(0,0,360,220);
            gradient.setBounds(0,0,360,220);
            try(LiquidGlassBackdrop backdrop=new LiquidGlassBackdrop(fixture.root,ignored->{})){
                backdrop.setSource(photo);
                backdrop.refresh();
                android.graphics.Bitmap texture=backdrop.frame();
                assertNotNull(texture);
                assertTrue(backdrop.isProfileGradientSample());
                assertFalse(backdrop.isScreenMapped());
                int x=texture.getWidth()/2;
                assertNotEquals(texture.getPixel(x,8),texture.getPixel(x,texture.getHeight()-8));
                backdrop.setSource(fixture.cover);
                backdrop.refresh();
                assertNull(backdrop.frame());
            }
        }
    }

    private static Object hostHolder(String className) throws ReflectiveOperationException {
        return Class.forName(className).getConstructor().newInstance();
    }

    private void assertProfileSurfaces(ProfileFixture fixture) {
        show(fixture.root);
        Map<View, Boolean> targets = LiquidGlassTargets.find(fixture.root);

        assertEquals(Map.of(fixture.titleBackground, false, fixture.cardBackground, false, fixture.tabs, false), targets);
        assertEquals(0.65f, fixture.titleBackground.getAlpha(), 0f);
        assertFalse(LiquidGlassTargets.movable(fixture.titleBackground));
        assertFalse(LiquidGlassTargets.movable(fixture.cardBackground));
        assertFalse(LiquidGlassTargets.movable(fixture.tabs));
    }

    private void show(FrameLayout root) {
        activity.setContentView(root);
        root.measure(View.MeasureSpec.makeMeasureSpec(360, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY));
        root.layout(0, 0, 360, 800);
    }

    private static final class ProfileFixture {
        final FrameLayout root;
        final View titleBackground;
        final View coverFallback;
        final View cardBackground;
        final LinearLayout primaryDetails;
        final DmtTabLayout tabs;
        final BannerViewPager bannerPager;
        final FrameLayout cover;
        final ProfileBannerLayout banner;
        final View coverGradient;

        ProfileFixture(Activity activity, int navigationId) {
            root = new FrameLayout(activity);
            FrameLayout profile = new FrameLayout(activity);
            root.addView(profile, new FrameLayout.LayoutParams(-1, -1));

            cover = new FrameLayout(activity);
            cover.setId(0x7f0a938e);
            profile.addView(cover, new FrameLayout.LayoutParams(-1, 220));
            ConstraintLayout bannerMount = new ConstraintLayout(activity);
            bannerMount.setId(0x7f0a2b3a);
            cover.addView(bannerMount, new FrameLayout.LayoutParams(-1, -1));
            banner = new ProfileBannerLayout(activity);
            banner.setId(0x7f0a938b);
            bannerMount.addView(banner, new ConstraintLayout.LayoutParams(-1, -1));
            FrameLayout bannerContent = new FrameLayout(activity);
            banner.addView(bannerContent, new FrameLayout.LayoutParams(-1, -1));
            bannerPager = new BannerViewPager(activity);
            bannerPager.setId(0x7f0a938c);
            bannerContent.addView(bannerPager, new FrameLayout.LayoutParams(-1, -1));
            coverGradient = new View(activity);
            coverGradient.setId(0x7f0a938f);
            bannerContent.addView(coverGradient, new FrameLayout.LayoutParams(-1, -1));

            LinearLayout scrollHost = new LinearLayout(activity);
            scrollHost.setId(0x7f0a7032);
            profile.addView(scrollHost, new FrameLayout.LayoutParams(-1, -1));
            FrameLayout scroll = new FrameLayout(activity);
            scroll.setId(0x7f0aa102);
            scrollHost.addView(scroll, new LinearLayout.LayoutParams(-1, -1));
            FrameLayout scrollHead = new FrameLayout(activity);
            scroll.addView(scrollHead, new FrameLayout.LayoutParams(-1, 432));
            NoticeConstraintLayout header = new NoticeConstraintLayout(activity);
            header.setId(0x7f0a942c);
            scrollHead.addView(header, new FrameLayout.LayoutParams(-1, -1));
            coverFallback = new View(activity);
            coverFallback.setId(0x7f0a8687);
            header.addView(coverFallback, new FrameLayout.LayoutParams(-1, -1));
            cardBackground = new View(activity);
            cardBackground.setId(0x7f0a8688);
            FrameLayout.LayoutParams cardPosition = new FrameLayout.LayoutParams(-1, 288);
            cardPosition.topMargin = 144;
            header.addView(cardBackground, cardPosition);
            primaryDetails = new LinearLayout(activity);
            primaryDetails.setId(0x7f0a8695);
            FrameLayout.LayoutParams detailsPosition = new FrameLayout.LayoutParams(-1, 144);
            detailsPosition.topMargin = 144;
            header.addView(primaryDetails, detailsPosition);
            LinearLayout profileEntries = new LinearLayout(activity);
            profileEntries.setId(0x7f0a8681);
            FrameLayout.LayoutParams entriesPosition = new FrameLayout.LayoutParams(-1, 96);
            entriesPosition.topMargin = 288;
            header.addView(profileEntries, entriesPosition);
            tabs = new DmtTabLayout(activity);
            tabs.setId(0x7f0a9455);
            FrameLayout.LayoutParams tabPosition = new FrameLayout.LayoutParams(-1, 48);
            tabPosition.topMargin = 384;
            header.addView(tabs, tabPosition);

            RelativeLayout navigation = new RelativeLayout(activity);
            navigation.setId(navigationId);
            profile.addView(navigation, new FrameLayout.LayoutParams(-1, 80));
            FrameLayout statusBar = new FrameLayout(activity);
            statusBar.setId(0x7f0aae60);
            navigation.addView(statusBar, new RelativeLayout.LayoutParams(-1, 24));
            RelativeLayout titleBar = new RelativeLayout(activity);
            titleBar.setId(0x7f0a8f6c);
            RelativeLayout.LayoutParams titlePosition = new RelativeLayout.LayoutParams(-1, 56);
            titlePosition.topMargin = 24;
            navigation.addView(titleBar, titlePosition);
            titleBackground = new View(activity);
            titleBackground.setId(0x7f0ab8d7);
            titleBackground.setAlpha(0.65f);
            titleBar.addView(titleBackground, new RelativeLayout.LayoutParams(-1, -1));
            TextView title = new TextView(activity);
            title.setText("个人主页");
            titleBar.addView(title, new RelativeLayout.LayoutParams(-2, -1));
        }
    }
}
