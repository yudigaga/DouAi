package com.douai.module.feature;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;

import androidx.constraintlayout.widget.ConstraintLayout;

import com.bytedance.ies.dmt.ui.widget.DmtTextView;
import com.ss.android.ugc.aweme.comment.widget.CommentMentionEditText;
import com.ss.android.ugc.aweme.comment.widget.CommentRecyclerView;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, manifest = Config.NONE)
public final class LiquidGlassCommentSurfacesTest {
    @Test public void onlyComposerContainersParticipateInBackgroundReconciliation() {
        var profile=com.douai.module.scan.HostAdaptation.currentProfile();
        try {
            com.douai.module.scan.HostAdaptation.setCurrentProfile(com.douai.module.scan.HostAdaptation.PROFILE_417);
            FrameLayout frame=new FrameLayout(RuntimeEnvironment.getApplication());
            for(int id:new int[]{0x7f0a2448,0x7f0a5617}){
                frame.setId(id);
                assertTrue(LiquidGlassCommentSurfaces.canContainCoveringRow(frame));
            }
            for(int id:new int[]{0x7f0a41d5,0x7f0a24be,0x7f0a3c84}){
                frame.setId(id);
                assertFalse(LiquidGlassCommentSurfaces.canContainCoveringRow(frame));
            }
        } finally { com.douai.module.scan.HostAdaptation.setCurrentProfile(profile); }
    }

    @Test public void paintsDirectLegacyIdleRowWithoutChangingItsInputView() {
        Composer composer = new Composer(false, false);

        assertTrue(LiquidGlassCommentSurfaces.matches(composer.wrapper, true));
        assertTrue(LiquidGlassCommentSurfaces.matches(composer.row, true));
        assertFalse(LiquidGlassCommentSurfaces.matches(composer.edit, true));
        assertFalse(LiquidGlassCommentSurfaces.matches(composer.row, false));
    }

    @Test public void paintsBothNativePathsForTheV2CapsuleAndItsIndependentRow() {
        Composer direct = new Composer(true, false);
        Composer preinflated = new Composer(true, true);

        assertTrue(LiquidGlassCommentSurfaces.matches(direct.row, true));
        assertTrue(LiquidGlassCommentSurfaces.matches(direct.capsule, true));
        assertTrue(LiquidGlassCommentSurfaces.matches(preinflated.row, true));
        assertTrue(LiquidGlassCommentSurfaces.matches(preinflated.capsule, true));
        assertTrue(LiquidGlassCommentSurfaces.matches(preinflated.mount, true));
        assertFalse(LiquidGlassCommentSurfaces.matches(preinflated.edit, true));
    }

    @Test public void rejectsIndependentKeyboardComposerAndUnexpectedPreinflateLayout() {
        Composer composer = new Composer(true, true);
        composer.wrapper.removeView(composer.mount);
        FrameLayout keyboard = new FrameLayout(composer.context);
        keyboard.setId(0x7f0a853f);
        keyboard.addView(composer.mount);

        assertFalse(LiquidGlassCommentSurfaces.matches(composer.mount, true));
        assertFalse(LiquidGlassCommentSurfaces.matches(composer.row, true));
        assertFalse(LiquidGlassCommentSurfaces.matches(composer.capsule, true));

        keyboard.removeView(composer.mount);
        composer.wrapper.addView(composer.mount);
        composer.row.removeView(composer.capsule);
        composer.capsule.removeView(composer.edit);
        composer.row.addView(composer.edit);
        assertFalse(LiquidGlassCommentSurfaces.matches(composer.row, true));
        assertFalse(LiquidGlassCommentSurfaces.matches(composer.mount, true));
    }

    @Test public void paintsNativeExternalPlaceholderAndItsSeparatePlainViewCapsule() {
        Composer composer = new Composer(false, false);
        ConstraintLayout placeholder = new ConstraintLayout(composer.context);
        View capsule = new View(composer.context);
        DmtTextView label = new DmtTextView(composer.context);
        placeholder.setId(0x7f0a3cb4);
        capsule.setId(0x7f0a3cb6);
        label.setId(0x7f0a3cb7);
        composer.wrapper.removeView(composer.row);
        composer.wrapper.addView(placeholder);
        placeholder.addView(capsule);
        placeholder.addView(label);

        assertTrue(LiquidGlassCommentSurfaces.matches(placeholder, true));
        assertTrue(LiquidGlassCommentSurfaces.matches(capsule, true));
        assertFalse(LiquidGlassCommentSurfaces.matches(label, true));
        composer.wrapper.layout(0, 0, 720, 110);
        placeholder.layout(0, 0, 720, 110);
        assertSame(placeholder, LiquidGlassCommentSurfaces.coveringRow(composer.wrapper,
                new ColorDrawable(Color.WHITE)));

        placeholder.removeView(label);
        assertFalse(LiquidGlassCommentSurfaces.matches(placeholder, true));
        assertFalse(LiquidGlassCommentSurfaces.matches(capsule, true));
        assertNull(LiquidGlassCommentSurfaces.coveringRow(composer.wrapper, new ColorDrawable(Color.WHITE)));
    }

    @Test public void coincidentV2RowCoversBothPlainBackgroundsUntilItStopsFillingTheMount() {
        Composer composer = new Composer(true, true);
        ColorDrawable originalWrapper = new ColorDrawable(Color.WHITE);
        GradientDrawable originalMount = new GradientDrawable();
        originalMount.setColor(Color.WHITE);
        composer.wrapper.layout(0, 0, 720, 110);
        composer.mount.layout(0, 0, 720, 110);
        composer.row.layout(0, 0, 720, 110);

        assertSame(composer.row, LiquidGlassCommentSurfaces.coveringRow(composer.wrapper, originalWrapper));
        assertSame(composer.row, LiquidGlassCommentSurfaces.coveringRow(composer.mount, originalMount));

        composer.row.setVisibility(View.INVISIBLE);
        assertNull(LiquidGlassCommentSurfaces.coveringRow(composer.wrapper, originalWrapper));
        assertNull(LiquidGlassCommentSurfaces.coveringRow(composer.mount, originalMount));

        composer.row.setVisibility(View.VISIBLE);
        composer.row.setTranslationY(1);
        assertNull(LiquidGlassCommentSurfaces.coveringRow(composer.mount, originalMount));

        composer.row.setTranslationY(0);
        composer.row.layout(0, 0, 720, 109);
        assertNull(LiquidGlassCommentSurfaces.coveringRow(composer.wrapper, originalWrapper));
        assertNull(LiquidGlassCommentSurfaces.coveringRow(composer.mount, originalMount));
    }

    @Test public void directIdleRowKeepsRoundedOrClippedOriginalBackgrounds() {
        Composer composer = new Composer(false, false);
        ColorDrawable flat = new ColorDrawable(Color.WHITE);
        GradientDrawable rounded = new GradientDrawable();
        rounded.setColor(Color.WHITE);
        rounded.setCornerRadius(10);
        composer.wrapper.layout(0, 0, 720, 110);
        composer.row.layout(0, 0, 720, 110);

        assertSame(composer.row, LiquidGlassCommentSurfaces.coveringRow(composer.wrapper, flat));
        assertNull(LiquidGlassCommentSurfaces.coveringRow(composer.wrapper, rounded));

        composer.wrapper.setPadding(0, 5, 0, 0);
        assertNull(LiquidGlassCommentSurfaces.coveringRow(composer.wrapper, flat));
    }

    private static final class Composer {
        final Context context = RuntimeEnvironment.getApplication();
        final FrameLayout wrapper = new FrameLayout(context);
        final FrameLayout mount = new FrameLayout(context);
        final ConstraintLayout row = new ConstraintLayout(context);
        final ConstraintLayout capsule = new ConstraintLayout(context);
        final CommentMentionEditText edit = new CommentMentionEditText(context);

        Composer(boolean v2, boolean preinflated) {
            FrameLayout root = new FrameLayout(context);
            LinearLayout column = new LinearLayout(context);
            FrameLayout listContainer = new FrameLayout(context);
            View list = new CommentRecyclerView(context);
            root.setId(0x7f0a4211);
            column.setId(0x7f0a70f7);
            listContainer.setId(0x7f0a4212);
            list.setId(0x7f0a74f1);
            root.addView(column);
            column.addView(listContainer);
            listContainer.addView(list);
            wrapper.setId(0x7f0a567f);
            mount.setId(0x7f0a2443);
            row.setId(0x7f0a24ba);
            capsule.setId(0x7f0a16b5);
            edit.setId(0x7f0a2459);
            column.addView(wrapper);
            if (preinflated) {
                wrapper.addView(mount);
                mount.addView(row);
            } else {
                wrapper.addView(row);
            }
            if (v2) {
                row.addView(capsule);
                capsule.addView(edit);
            } else {
                row.addView(edit);
            }
        }
    }
}
