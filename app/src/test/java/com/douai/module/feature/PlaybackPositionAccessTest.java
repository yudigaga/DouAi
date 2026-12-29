package com.douai.module.feature;

import com.douai.module.scan.HostAdaptation;

import static org.junit.Assert.*;
import org.junit.Test;

public class PlaybackPositionAccessTest {
    @Test public void commentReadbackNeedsTheSameMediaAndAnObservedPosition() {
        var player = new Object();
        var before = new PlaybackPositionAccess.Snapshot("310", 0, 90000, player);
        assertFalse(PlaybackPositionAccess.confirmed(before, null, 42000));
        assertFalse(PlaybackPositionAccess.confirmed(before, before, 42000));
        assertFalse(PlaybackPositionAccess.confirmed(before,
                new PlaybackPositionAccess.Snapshot("310", 42000, 90000, new Object()), 42000));
        assertFalse(PlaybackPositionAccess.confirmed(before,
                new PlaybackPositionAccess.Snapshot("311", 42000, 90000, player), 42000));
        assertTrue(PlaybackPositionAccess.confirmed(before,
                new PlaybackPositionAccess.Snapshot("310", 42550, 90000, player), 42000));
    }
    @Test public void chapterNavigationRequiresTheSamePlayerAndAnInBoundsTime() {
        Object player = new Object();
        var initial = new PlaybackPositionAccess.Snapshot("11",500,30000,player);
        var current = new PlaybackPositionAccess.Snapshot("11",750,20000,player);
        assertTrue(PlaybackPositionAccess.readingTarget(initial,current,0));
        assertTrue(PlaybackPositionAccess.readingTarget(initial,current,19999));
        assertFalse(PlaybackPositionAccess.readingTarget(initial,current,20000));
        assertFalse(PlaybackPositionAccess.readingTarget(initial,current,-1));
        assertFalse(PlaybackPositionAccess.readingTarget(initial,null,1200));
        assertFalse(PlaybackPositionAccess.readingTarget(initial,
                new PlaybackPositionAccess.Snapshot("12",200,30000,player),1200));
        assertFalse(PlaybackPositionAccess.readingTarget(initial,
                new PlaybackPositionAccess.Snapshot("11",200,30000,new Object()),1200));
    }
    @Test public void nativeFloatPercentPreservesTheInclusiveStartAndExclusiveEndOfACue() {
        long boundary = PlaybackPositionAccess.fromPercent(PlaybackPositionAccess.percent(8000,60000),60000);
        assertEquals(8000,boundary);
        var player = new Object();
        var at = new PlaybackPositionAccess.Snapshot("22",0,60000,player);
        var loop = new PlaybackLoopController();
        assertTrue(loop.subtitle("1",at,8000,9500));
        loop.onExplicitSeek("1","22",boundary);
        assertTrue(loop.isSubtitleFor("1","22",player));
        assertTrue(loop.subtitle("1",at,6000,8000));
        loop.onExplicitSeek("1","22",boundary);
        assertFalse(loop.configured());
    }
    @Test public void profiles413And417OnlyOfferGestureSeekOnDoubleTap() throws Exception {
        var allows = FeedGestureToolsHook.class.getMethod("supportsGestureSeek", HostAdaptation.Profile.class, String.class);
        assertEquals(true, allows.invoke(null, HostAdaptation.PROFILE_413, "double_tap"));
        assertEquals(false, allows.invoke(null, HostAdaptation.PROFILE_413, "long_press"));
        assertEquals(true, allows.invoke(null, HostAdaptation.PROFILE_417, "double_tap"));
        assertEquals(false, allows.invoke(null, HostAdaptation.PROFILE_417, "long_press"));
        assertEquals(true, allows.invoke(null, HostAdaptation.PROFILE_410, "long_press"));
        assertEquals(false, allows.invoke(null, HostAdaptation.PROFILE_408, "double_tap"));
    }

    @Test public void seekUsesPercentAndClampsWithoutReachingNextCard() throws Exception {
        Fake player = new Fake();
        PlaybackPositionAccess.Snapshot p = new PlaybackPositionAccess.Snapshot("10",12_000,30_000,player);
        assertTrue(PlaybackPositionAccess.seek(p,p,2_000, Fake.class.getMethod("seek",float.class)));
        assertEquals(6.6667, player.last, .001);
        assertEquals(0f,PlaybackPositionAccess.percent(-8000,30000),0);
        assertTrue(PlaybackPositionAccess.percent(50000,30000)<100f);
        assertFalse(PlaybackPositionAccess.seek(p,new PlaybackPositionAccess.Snapshot("11",0,30000,player),
                1000,Fake.class.getMethod("seek",float.class)));
        assertFalse(PlaybackPositionAccess.seek(p,new PlaybackPositionAccess.Snapshot("10",0,30000,new Fake()),
                1000,Fake.class.getMethod("seek",float.class)));
        assertFalse(PlaybackPositionAccess.seek(p,null,1000,Fake.class.getMethod("seek",float.class)));
        assertEquals(1,player.calls);
        assertTrue(Float.isNaN(PlaybackPositionAccess.percent(10,0)));
    }
    public static class Fake { int calls; float last; public void seek(float percent){calls++;last=percent;} }
}
