package com.douai.module.feature;

import static org.junit.Assert.*;

import com.douai.module.scan.HostAdaptation;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

public final class PhotoPageAccessTest {
    private final HostAdaptation.Profile previous = HostAdaptation.currentProfile();

    @Before public void useCurrentHost() { HostAdaptation.setCurrentProfile(HostAdaptation.PROFILE_417); }
    @After public void restoreHost() { HostAdaptation.setCurrentProfile(previous); }

    public static final class Image {
        int clipType = 2, livePhotoType;
        Object video;
        String uri;
        Image(String value) { uri = value; }
    }

    public static final class Work {
        final List<Image> images = new ArrayList<>(List.of(new Image("first"), new Image("second"), new Image("third")));
        String id = "123";
        boolean ad, live;
        public String getAid() { return id; }
        public boolean getAd() { return ad; }
        public boolean isLive() { return live; }
    }

    private record Clip(Work aweme, Image urlStruct) { }
    private record Visible(int originPos, int position, Clip struct) { }

    public static final class Params {
        Viewer LJI;
        Work LIZLLL;
        final List<Clip> LJ = new ArrayList<>();
    }

    public static final class Pager {
        int raw, scroll, pointer = -1;
        public int getHorizonScrollState() { return scroll; }
        public int getCurrentItem() { return raw; }
        public int getActivePointerId() { return pointer; }
    }

    public static final class Viewer {
        final Pager C = new Pager();
        final Params I = new Params();
        final Viewer A = this;
        int logical, calls;
        Visible stale;
        boolean dragged;
        String command;
        Viewer(Work work) {
            I.LJI = this;
            I.LIZLLL = work;
            for (Image image : work.images) I.LJ.add(new Clip(work, image));
        }
        public int getCurrentPosition() { return logical; }
        public int getClipCount() { return I.LJ.size(); }
        public Visible getCurrentViewHolder() {
            return stale != null ? stale : new Visible(C.raw, logical, I.LJ.get(logical));
        }
        public boolean gI() { return dragged; }
        public boolean PF() { return dragged; }
        public void LJLL(int at, long delay, boolean smooth) { record("LJLL", at, delay, smooth); }
        public void LLIIII(int at, long delay, boolean smooth) { record("LLIIII", at, delay, smooth); }
        private void record(String name, int at, long delay, boolean smooth) {
            calls++;
            command = name + " " + at + " " + delay + " " + smooth;
        }
    }

    public static final class Holder {
        final Work work = new Work();
        final Viewer view = new Viewer(work);
        boolean replace;
        int reads;
        public Work getAweme() { return work; }
        public Holder getFeedSlidesPhotosVM() { return this; }
        public Holder getCurrentHorizonView() { return this; }
        public Viewer getValue() { return replace && ++reads > 1 ? new Viewer(work) : view; }
        PhotoPageAccess.Page read() { return PhotoPageAccess.read(this, work); }
        boolean select(PhotoPageAccess.Page page) { return PhotoPageAccess.select(this, work, page); }
    }

    private static PhotoPageAccess.Page bookmark() {
        Holder holder = new Holder();
        holder.view.C.raw = 11;
        holder.view.logical = 2;
        return holder.read();
    }

    @Test public void usesLogicalPageAndDispatchesOncePerRequestWithNoDelayedAnimation() {
        PhotoPageAccess.Page page = bookmark();
        assertEquals(2, page.index());
        assertEquals(3, page.count());
        assertTrue(page.identity().matches("[0-9a-f]{64}"));
        for (var profile : List.of(HostAdaptation.PROFILE_413, HostAdaptation.PROFILE_417)) {
            HostAdaptation.setCurrentProfile(profile);
            Holder target = new Holder();
            assertTrue(target.select(page));
            assertEquals((profile == HostAdaptation.PROFILE_417 ? "LJLL" : "LLIIII") + " 2 0 false", target.view.command);
            assertEquals(0, target.read().index());
            target.view.C.raw = target.view.logical = 2;
            assertEquals(page, target.read());
            assertTrue(target.select(page));
            assertEquals(1, target.view.calls);
        }
    }

    @Test public void staleOrRecycledVisibleClipCannotConfirmAPageOrTriggerAMove() {
        for (var profile : List.of(HostAdaptation.PROFILE_413, HostAdaptation.PROFILE_417)) {
            HostAdaptation.setCurrentProfile(profile);
            Holder target = new Holder();
            PhotoPageAccess.Page page = bookmark();
            Clip first = target.view.I.LJ.get(0);
            for (Visible stale : List.of(new Visible(0, 0, null), new Visible(0, 0, target.view.I.LJ.get(1)),
                    new Visible(0, 1, first), new Visible(3, 0, first))) {
                target.view.stale = stale;
                assertNull(target.read());
                assertFalse(target.select(page));
            }
            assertEquals(0, target.view.calls);
            target.view.stale = new Visible(0, 0, first);
            assertTrue(target.select(page));
            target.view.C.raw = target.view.logical = 2;
            assertNull(target.read());
            target.view.stale = null;
            assertEquals(page, target.read());
        }
    }

    @Test public void changedGalleryAndAmbiguousMediaCannotTriggerAnAutomaticMove() {
        PhotoPageAccess.Page page = bookmark();
        Holder target = new Holder();
        target.work.id = "456";
        assertFalse(target.select(page));
        target.work.id = "123";
        Collections.swap(target.work.images, 0, 1);
        assertEquals("", target.read().identity());
        Collections.swap(target.view.I.LJ, 0, 1);
        assertNotEquals(page.identity(), target.read().identity());
        assertFalse(target.select(page));
        for (int i = 0; i < 5; i++) {
            Holder sample = new Holder();
            Image image = sample.work.images.get(1);
            switch (i) {
                case 0 -> image.uri = "";
                case 1 -> image.uri = "third";
                case 2 -> image.livePhotoType = 1;
                case 3 -> image.clipType = 5;
                case 4 -> image.video = new Object();
            }
            assertEquals("", sample.read().identity());
            assertFalse(sample.select(page));
            assertFalse(sample.select(new PhotoPageAccess.Page(1, 3, "")));
            assertEquals(0, sample.view.calls);
        }
        assertFalse(target.select(new PhotoPageAccess.Page(3, 3, target.read().identity())));
        assertFalse(target.select(new PhotoPageAccess.Page(1, 2, target.read().identity())));
        assertEquals(0, target.view.calls);
    }

    @Test public void abortsOnHolderReusePageChangesOrTouchEvenIfTheUserReturnedToTheFirstPage() {
        PhotoPageAccess.Page page = bookmark();
        Holder target = new Holder();
        assertNull(PhotoPageAccess.read(target, new Work()));
        target.view.I.LIZLLL = new Work();
        assertNull(target.read());
        target.view.I.LIZLLL = target.work;
        target.view.I.LJI = new Viewer(target.work);
        assertNull(target.read());
        target.view.I.LJI = target.view;
        target.view.C.scroll = 1;
        assertNull(target.read());
        target.view.C.scroll = 0;
        target.view.C.raw = 1;
        assertNull(target.read());
        target.view.logical = 1;
        assertFalse(target.select(page));
        target.view.C.raw = target.view.logical = 0;
        target.view.C.pointer = 0;
        assertFalse(target.select(page));
        target.view.C.pointer = -1;
        target.view.dragged = true;
        assertFalse(target.select(page));
        target.view.dragged = false;
        target.replace = true;
        assertFalse(target.select(page));
        assertEquals(0, target.view.calls);
    }

    @Test public void refusesAdsLiveAndUnverifiedHosts() {
        Holder holder = new Holder();
        holder.work.ad = true;
        assertNull(holder.read());
        holder.work.ad = false;
        holder.work.live = true;
        assertNull(holder.read());
        holder.work.live = false;
        PhotoPageAccess.Page page = bookmark();
        HostAdaptation.setCurrentProfile(HostAdaptation.PROFILE_410);
        assertNull(holder.read());
        assertFalse(holder.select(page));
    }
}
