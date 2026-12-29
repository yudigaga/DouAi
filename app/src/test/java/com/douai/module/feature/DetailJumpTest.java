package com.douai.module.feature;

import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.Test;
import static org.junit.Assert.*;
import static com.douai.module.feature.DetailJump.Step.*;

public class DetailJumpTest {
    @Test public void aSavedLoopMustFitTheLoadedWorkIncludingItsEnd() {
        Object player = new Object();
        var request = new DetailJump("1",3,"22",57000,60000,null,()->true,0);
        assertEquals(UNCONFIRMED,request.video(new PlaybackPositionAccess.Snapshot("22",0,59999,player),10));
        assertEquals(MOVE,request.video(new PlaybackPositionAccess.Snapshot("22",0,60000,player),20));
        var shortRange = new DetailJump("1",3,"22",57000,57999,null,()->true,0);
        assertEquals(UNCONFIRMED,shortRange.video(new PlaybackPositionAccess.Snapshot("22",0,60000,player),30));
    }
    private static PhotoPageAccess.Page page(int i, String identity) {
        return new PhotoPageAccess.Page(i, 5, identity);
    }

    private static DetailJump album(String identity) {
        return new DetailJump("1", 3, "22", -1, page(2, identity), () -> true, 0);
    }

    @Test public void onlyOnePageChangeAndReadbackMustConfirmTheSamePhoto() {
        var request = album("ordered");
        var holder = new Object();
        assertEquals(WAIT, request.picture(holder, null, 20));
        assertEquals(MOVE, request.picture(holder, page(0,"ordered"), 50));
        assertEquals(WAIT, request.picture(holder, page(0,"ordered"), 200));
        assertEquals(UNCONFIRMED, request.picture(new Object(), page(2,"ordered"), 300));
        assertEquals(REACHED, request.picture(holder, page(2,"ordered"), 400));
    }

    @Test public void aChangedAlbumOrAnotherSelectionMustNeverBeOverridden() {
        Object holder = new Object();
        assertEquals(UNCONFIRMED, album("").picture(holder, page(0,""), 0));
        assertEquals(UNCONFIRMED, album("abc").picture(holder, page(0,"bac"), 0));
        assertEquals(UNCONFIRMED, album("abc").picture(holder, new PhotoPageAccess.Page(0,4,"abc"), 0));
        assertEquals(UNCONFIRMED, album("abc").picture(holder, page(1,"abc"), 0));
        assertEquals(REACHED, album("abc").picture(holder, page(2,"abc"), 0));
        assertEquals(UNCONFIRMED, album("abc").picture(holder, null, BookmarkJump.TTL));
        var request = album("abc");
        assertEquals(MOVE, request.picture(holder, page(0,"abc"), 100));
        assertEquals(UNCONFIRMED, request.picture(holder, page(0,"abc"), 1300));
        assertEquals(UNCONFIRMED, request.picture(holder, page(2,"abc"), 1301));
    }

    @Test public void filteredQueryAndAccountMustRemainCurrent() {
        AtomicBoolean active = new AtomicBoolean(true);
        var request = new DetailJump("1",3,"22",42000,null,active::get,0);
        assertTrue(request.current("1",3));
        assertTrue(request.sameRoute("1",3,"22",100));
        assertFalse(request.sameRoute("1",3,"23",100));
        assertFalse(request.sameRoute("1",4,"22",100));
        assertFalse(request.sameRoute("1",3,"22",BookmarkJump.TTL));
        assertFalse(request.current("2",3));
        assertFalse(request.current("1",4));
        active.set(false);
        assertFalse(request.current("1",3));
    }

    @Test public void searchSeeksOnceAndNeverClampsAnInvalidPointOntoAnotherFrame() {
        var request = new DetailJump("1",3,"22",42000,null,() -> true,0);
        Object player = new Object();
        var before = new PlaybackPositionAccess.Snapshot("22",0,60000,player);
        assertEquals(WAIT, request.video(null,0));
        assertEquals(UNCONFIRMED, request.video(new PlaybackPositionAccess.Snapshot("23",0,60000,player),10));
        assertEquals(UNCONFIRMED, request.video(new PlaybackPositionAccess.Snapshot("22",0,42000,player),15));
        assertEquals(MOVE,request.video(before,20));
        assertFalse(request.sameRoute("1",3,"22",21));
        assertEquals(WAIT,request.video(before,150));
        assertEquals(UNCONFIRMED,request.video(new PlaybackPositionAccess.Snapshot("22",42000,60000,new Object()),200));
        assertEquals(REACHED,request.video(new PlaybackPositionAccess.Snapshot("22",42500,60000,player),250));
        assertEquals(UNCONFIRMED,request.video(new PlaybackPositionAccess.Snapshot("22",42500,60000,player),1220));
    }
}
