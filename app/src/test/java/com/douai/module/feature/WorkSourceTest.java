package com.douai.module.feature;

import static org.junit.Assert.*;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public final class WorkSourceTest {
    public static final class Work {
        final String aid;
        final int type;
        Work forwardItem, duetOriginItem;
        String forwardItemId, duetOriginItemId, awemeTypeTags, repostFromGroupId;
        boolean deleted, prohibited;
        Work(String aid, int type) { this.aid = aid; this.type = type; }
        public String getAid() { return aid; }
        public int getAwemeType() { return type; }
        public boolean isDelete() { return deleted; }
        public boolean isProhibitedP() { return prohibited; }
        public String getFromGroupId() {
            if (type != 13) return aid;
            return forwardItem != null && forwardItem.aid != null ? forwardItem.aid : forwardItemId;
        }
    }

    public static final class Holder {
        Work original;
        public Work getOriginalAweme() { return original; }
    }

    @Test public void unwrappedFeedShowsTheImmediateRepostAndRechecksTheWrapperIdentity() {
        Holder holder = new Holder();
        Work clip = new Work("31", 51);
        clip.duetOriginItemId = "41";
        holder.original = new Work("21", 13);
        holder.original.forwardItem = clip;
        WorkSource source = WorkSource.selected(holder, clip, "31");
        assertEquals(new WorkSource("转发自", "31", "21"), source);
        assertEquals(source, WorkSource.selected(holder, holder.original, "21"));
        assertNull(WorkSource.selected(holder, clip, "32"));
        assertNull(WorkSource.selected(holder, new Work("31", 0), "31"));
        holder.original.forwardItemId = "55";
        assertNull(WorkSource.selected(holder, clip, "31"));
        holder.original = new Work("22", 13);
        holder.original.forwardItem = clip;
        assertNotEquals(source, WorkSource.selected(holder, clip, "31"));
        holder.original = new Work("31", 13);
        holder.original.forwardItem = clip;
        assertNull(WorkSource.selected(holder, clip, "31"));
        holder.original = clip;
        assertEquals(new WorkSource("合拍原作", "41", "31"), WorkSource.selected(holder, clip, "31"));
    }

    @Test public void forwardUsesOnlyTheImmediateExplicitSource() {
        Work row = new Work("21", 13);
        assertNull(WorkSource.from(row, "21"));
        row.forwardItemId = "31";
        assertEquals(new WorkSource("转发自", "31", "21"), WorkSource.from(row, "21"));
        row.forwardItem = new Work("31", 13);
        row.forwardItem.forwardItemId = "41";
        row.forwardItemId = null;
        assertEquals(new WorkSource("转发自", "31", "21"), WorkSource.from(row, "21"));
        row.forwardItemId = "41";
        assertNull(WorkSource.from(row, "21"));
        row.forwardItemId = "31";
        row.repostFromGroupId = "41";
        assertNull(WorkSource.from(row, "21"));
    }

    @Test public void explicitDuetTypeAndTaggedVideoSupportNestedAndDirectOrigins() {
        Work duet = new Work("21", 51);
        duet.duetOriginItem = new Work("31", 0);
        assertEquals(new WorkSource("合拍原作", "31", "21"), WorkSource.from(duet, "21"));
        duet.duetOriginItemId = "41";
        assertNull(WorkSource.from(duet, "21"));
        Work tagged = new Work("21", 0);
        tagged.duetOriginItemId = "31";
        assertNull(WorkSource.from(tagged, "21"));
        for (String tags : new String[]{"{\"is_duet\":1}", "{\"is_duet\":\"1\"}"}) {
            tagged.awemeTypeTags = tags;
            assertEquals(new WorkSource("合拍原作", "31", "21"), WorkSource.from(tagged, "21"));
        }
        for (String tags : new String[]{"{", "{}", "{\"is_duet\":true}", "{\"is_duet\":0}"}) {
            tagged.awemeTypeTags = tags;
            assertNull(WorkSource.from(tagged, "21"));
        }
    }

    @Test public void rejectsConflictingTypesAndForeignRelationships() {
        Work row = new Work("21", 13);
        row.forwardItemId = "31";
        row.awemeTypeTags = "{\"is_duet\":1}";
        assertNull(WorkSource.from(row, "21"));
        row.awemeTypeTags = null;
        row.duetOriginItemId = "31";
        assertNull(WorkSource.from(row, "21"));
        Work other = new Work("21", 68);
        other.duetOriginItemId = "31";
        other.awemeTypeTags = "{\"is_duet\":1}";
        assertNull(WorkSource.from(other, "21"));
        Work ordinary = new Work("21", 0);
        ordinary.forwardItemId = "31";
        assertNull(WorkSource.from(ordinary, "21"));
    }

    @Test public void staleInvalidSelfAndKnownUnavailableSourcesAreHidden() {
        Work row = new Work("21", 51);
        for (String id : new String[]{null, "", "0", "21", "031", "31?x", " 31", "1".repeat(25)}) {
            row.duetOriginItemId = id;
            assertNull(WorkSource.from(row, "21"));
        }
        row.duetOriginItemId = "31";
        assertNull(WorkSource.from(row, "41"));
        row.duetOriginItem = new Work("31", 0);
        row.duetOriginItem.deleted = true;
        assertNull(WorkSource.from(row, "21"));
        row.duetOriginItem.deleted = false;
        row.duetOriginItem.prohibited = true;
        assertNull(WorkSource.from(row, "21"));
        row.duetOriginItem = row;
        assertNull(WorkSource.from(row, "21"));
    }
}
